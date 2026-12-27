/*
 * VM Player own HEVC software decoder (v4.0, hardened v4.0.1).
 * JNI bridge over FFmpeg libavcodec HEVC decoder + libswscale
 * RGBA conversion. FFmpeg is LGPL-2.1-or-later in this build
 * (no GPL/nonfree components enabled); see licenses/.
 * This file is part of VM Player.
 *
 * v4.0.1 prepare-timeout hardening. On the user's phone v4.0
 * sat in STATE_BUFFERING until the 8s prepare watchdog fired:
 * no first frame, no error. The v4.0 native path had three
 * ways to silently produce zero frames forever:
 *  1. avcodec_send_packet returning EAGAIN (frame-threading
 *     queue full) DROPPED the packet - lose the keyframe or a
 *     parameter set that way and nothing ever decodes.
 *  2. Only one receive_frame per input packet, so any frame
 *     backlog (B-frame reorder + frame threading) starved the
 *     renderer while inputs kept being consumed as "skipped".
 *  3. No parser: samples were handed to the decoder raw, so
 *     any access-unit boundary surprise was fatal-silently.
 * Now: samples go through the HEVC parser, packets are retained
 * and resent after draining on EAGAIN, decoded frames queue
 * (bounded) and are returned one per call, and counters are
 * exposed for diagnostics instead of failing silently.
 */
#include <jni.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <stdlib.h>
#include <string.h>

#include "libavcodec/avcodec.h"
#include "libavutil/frame.h"
#include "libavutil/imgutils.h"
#include "libavutil/mem.h"
#include "libswscale/swscale.h"

#define FRAME_QUEUE_MAX 16

typedef struct {
    AVCodecContext *ctx;
    AVCodecParserContext *parser;
    AVPacket *pkt;
    AVFrame *frame;                 /* scratch receive frame */
    AVFrame *queue[FRAME_QUEUE_MAX];/* decoded, waiting to take */
    int qHead, qCount;
    struct SwsContext *sws;
    int swsW, swsH, swsFmt, swsDstFmt;
    int eos;                        /* drain mode after null packet */
    long statPackets, statFrames, statEagain, statErrors;
    long statLateDropped;
    long statLastErr;
} HevcDec;

/* v4.2.0: output NV12 (Y + interleaved UV, 1.5 bytes/px) for
 * GPU YUV->RGB conversion, instead of packed RGBA (4 bytes/px)
 * plus a full-frame memcpy blit. Host benchmark on a 1920x808
 * Main10 sample: decode+RGBA 73fps, decode+NV12 91fps, and the
 * blit copy disappears entirely. RGBA remains as fallback when
 * the GL path is unavailable on a device. */
#define VM_OUT_NV12 0
#define VM_OUT_RGBA 1

static int convert_frame(HevcDec *d, AVFrame *f,
                         uint8_t *out, int outCap, jlong *meta,
                         int outFormat) {
    int w = f->width, h = f->height;
    if (w <= 0 || h <= 0) return -1;
    meta[0] = w;
    meta[1] = h;
    meta[2] = f->best_effort_timestamp;
    int dstFmt = outFormat == VM_OUT_RGBA ? AV_PIX_FMT_RGBA
                                          : AV_PIX_FMT_NV12;
    int64_t need = outFormat == VM_OUT_RGBA
            ? (int64_t) w * h * 4
            : (int64_t) w * h * 3 / 2;
    if (need > outCap) return -2;
    if (!d->sws || d->swsW != w || d->swsH != h || d->swsFmt != f->format
            || d->swsDstFmt != dstFmt) {
        if (d->sws) sws_freeContext(d->sws);
        /* Same-size format conversion: FAST_BILINEAR is enough
         * (no scaling happens) and cheaper than BILINEAR. */
        d->sws = sws_getContext(w, h, f->format, w, h, dstFmt,
                                SWS_FAST_BILINEAR, NULL, NULL, NULL);
        if (!d->sws) return -1;
        const int *coeffs = NULL;
        if (f->colorspace == AVCOL_SPC_BT2020_NCL ||
            f->colorspace == AVCOL_SPC_BT2020_CL) {
            coeffs = sws_getCoefficients(SWS_CS_BT2020);
        } else if (f->colorspace == AVCOL_SPC_BT709 || w >= 1280) {
            coeffs = sws_getCoefficients(SWS_CS_ITU709);
        } else {
            coeffs = sws_getCoefficients(SWS_CS_ITU601);
        }
        int srcRange = (f->color_range == AVCOL_RANGE_JPEG) ? 1 : 0;
        /* NV12 keeps the stream range/colorspace for the GPU
         * shader; RGBA fallback converts to full-range RGB. */
        if (dstFmt == AV_PIX_FMT_RGBA) {
            sws_setColorspaceDetails(d->sws, coeffs, srcRange,
                                     coeffs, 1, 0, 1 << 16, 1 << 16);
        } else {
            sws_setColorspaceDetails(d->sws, coeffs, srcRange,
                                     coeffs, srcRange, 0,
                                     1 << 16, 1 << 16);
        }
        d->swsW = w; d->swsH = h; d->swsFmt = f->format;
        d->swsDstFmt = dstFmt;
    }
    if (dstFmt == AV_PIX_FMT_RGBA) {
        uint8_t *dst[4] = { out, NULL, NULL, NULL };
        int dstStride[4] = { w * 4, 0, 0, 0 };
        sws_scale(d->sws, (const uint8_t *const *) f->data, f->linesize,
                  0, h, dst, dstStride);
        /* v4.2.4 black-screen guard: force alpha opaque.
         * Main10 has no alpha plane; if swscale leaves alpha
         * 0 on some build/device, an RGBA_8888 surface blends
         * the whole picture transparent over the black root -
         * audio plays, screen black. Never trust it. */
        for (size_t i = 3; i < (size_t) w * h * 4; i += 4) {
            out[i] = 255;
        }
    } else {
        uint8_t *dst[4] = { out, out + (size_t) w * h, NULL, NULL };
        int dstStride[4] = { w, w, 0, 0 };
        sws_scale(d->sws, (const uint8_t *const *) f->data, f->linesize,
                  0, h, dst, dstStride);
    }
    return 1;
}

static void queue_clear(HevcDec *d) {
    for (int i = 0; i < d->qCount; i++) {
        int idx = (d->qHead + i) % FRAME_QUEUE_MAX;
        av_frame_unref(d->queue[idx]);
    }
    d->qHead = 0;
    d->qCount = 0;
}

/* Receive every frame the decoder currently has into the queue. */
static void drain_frames(HevcDec *d) {
    while (d->qCount < FRAME_QUEUE_MAX) {
        int rr = avcodec_receive_frame(d->ctx, d->frame);
        if (rr == AVERROR(EAGAIN) || rr == AVERROR_EOF) return;
        if (rr < 0) {
            d->statErrors++;
            d->statLastErr = rr;
            return;
        }
        int idx = (d->qHead + d->qCount) % FRAME_QUEUE_MAX;
        av_frame_move_ref(d->queue[idx], d->frame);
        d->qCount++;
        d->statFrames++;
    }
}

/*
 * Send one packet, retaining it across EAGAIN: drain frames,
 * then resend the SAME packet. Dropping it (v4.0) could lose
 * the keyframe and leave the decoder producing nothing.
 */
static void send_packet_retained(HevcDec *d, AVPacket *pkt) {
    for (int attempt = 0; attempt < 64; attempt++) {
        int sr = avcodec_send_packet(d->ctx, pkt);
        if (sr == 0) {
            d->statPackets++;
            return;
        }
        if (sr == AVERROR(EAGAIN)) {
            d->statEagain++;
            int before = d->qCount;
            drain_frames(d);
            if (d->qCount == before && d->qCount >= FRAME_QUEUE_MAX) {
                /* Queue full of untaken frames; Java takes one
                 * per decode call, so this packet waits in the
                 * parser output only if we keep it - we cannot.
                 * Drop the oldest queued frame instead of the
                 * packet: a late frame is worth less than the
                 * reference chain. */
                av_frame_unref(d->queue[d->qHead]);
                d->qHead = (d->qHead + 1) % FRAME_QUEUE_MAX;
                d->qCount--;
                drain_frames(d);
            }
            continue;
        }
        /* Corrupt access unit: skip it, keep playing. The next
         * keyframe resyncs; erroring out would push the whole
         * video to Power for one bad packet. Counted, not silent. */
        d->statErrors++;
        d->statLastErr = sr;
        return;
    }
    d->statErrors++;
    d->statLastErr = AVERROR(EAGAIN);
}

JNIEXPORT jlong JNICALL
Java_app_zenplay_player_HevcNative_create(JNIEnv *env, jclass cls,
                                          jbyteArray csd, jint threads) {
    (void) cls;
    const AVCodec *codec = avcodec_find_decoder(AV_CODEC_ID_HEVC);
    if (!codec) return 0;
    HevcDec *d = calloc(1, sizeof(HevcDec));
    if (!d) return 0;
    d->ctx = avcodec_alloc_context3(codec);
    d->pkt = av_packet_alloc();
    d->frame = av_frame_alloc();
    d->parser = av_parser_init(AV_CODEC_ID_HEVC);
    int queueOk = 1;
    for (int i = 0; i < FRAME_QUEUE_MAX; i++) {
        d->queue[i] = av_frame_alloc();
        if (!d->queue[i]) queueOk = 0;
    }
    if (!d->ctx || !d->pkt || !d->frame || !d->parser || !queueOk) goto fail;
    d->ctx->thread_count = threads > 0 ? threads : 4;
    /* Frame threading only. FRAME|SLICE together (v4.0) is not
     * a combination the HEVC decoder schedules well. */
    d->ctx->thread_type = FF_THREAD_FRAME;
    /* Smoothness first: never skip loop filtering or IDCT (that
     * is what makes the picture break up); late frames are
     * dropped whole by the renderer instead. */
    d->ctx->skip_loop_filter = AVDISCARD_NONE;
    d->ctx->skip_idct = AVDISCARD_NONE;
    /* Never AVDISCARD_NONREF (v4.2.3): it starved the decoder
     * on device (1206 of 1213 packets discarded). */
    d->ctx->skip_frame = AVDISCARD_NONE;
    d->ctx->pkt_timebase = (AVRational) {1, 1000000};
    if (csd) {
        jsize len = (*env)->GetArrayLength(env, csd);
        if (len > 0) {
            d->ctx->extradata = av_mallocz(len + AV_INPUT_BUFFER_PADDING_SIZE);
            if (d->ctx->extradata) {
                (*env)->GetByteArrayRegion(env, csd, 0, len,
                                           (jbyte *) d->ctx->extradata);
                d->ctx->extradata_size = len;
            }
        }
    }
    if (avcodec_open2(d->ctx, codec, NULL) < 0) goto fail;
    return (jlong) (intptr_t) d;
fail:
    if (d->parser) av_parser_close(d->parser);
    if (d->ctx) avcodec_free_context(&d->ctx);
    if (d->pkt) av_packet_free(&d->pkt);
    if (d->frame) av_frame_free(&d->frame);
    for (int i = 0; i < FRAME_QUEUE_MAX; i++) {
        if (d->queue[i]) av_frame_free(&d->queue[i]);
    }
    free(d);
    return 0;
}

JNIEXPORT void JNICALL
Java_app_zenplay_player_HevcNative_destroy(JNIEnv *env, jclass cls,
                                           jlong handle) {
    (void) env; (void) cls;
    HevcDec *d = (HevcDec *) (intptr_t) handle;
    if (!d) return;
    if (d->sws) sws_freeContext(d->sws);
    if (d->parser) av_parser_close(d->parser);
    avcodec_free_context(&d->ctx);
    av_packet_free(&d->pkt);
    av_frame_free(&d->frame);
    for (int i = 0; i < FRAME_QUEUE_MAX; i++) {
        av_frame_free(&d->queue[i]);
    }
    free(d);
}

JNIEXPORT void JNICALL
Java_app_zenplay_player_HevcNative_flush(JNIEnv *env, jclass cls,
                                         jlong handle) {
    (void) env; (void) cls;
    HevcDec *d = (HevcDec *) (intptr_t) handle;
    if (!d) return;
    avcodec_flush_buffers(d->ctx);
    if (d->parser) {
        av_parser_close(d->parser);
        d->parser = av_parser_init(AV_CODEC_ID_HEVC);
    }
    queue_clear(d);
    d->eos = 0;
}

JNIEXPORT jint JNICALL
Java_app_zenplay_player_HevcNative_decode(JNIEnv *env, jclass cls,
                                          jlong handle, jobject in,
                                          jint inLen, jlong ptsUs,
                                          jobject outBuf, jint outCap,
                                          jlongArray metaArr,
                                          jint outFormat,
                                          jlong dropBeforePtsUs) {
    (void) cls;
    HevcDec *d = (HevcDec *) (intptr_t) handle;
    if (!d) return -1;
    jlong meta[4] = {0, 0, ptsUs, 0};
    uint8_t *out = outBuf ? (*env)->GetDirectBufferAddress(env, outBuf)
                           : NULL;
    if (!out) return -1;

    if (in && inLen > 0) {
        uint8_t *inPtr = (*env)->GetDirectBufferAddress(env, in);
        if (!inPtr) {
            d->statErrors++;
            return -1;
        }
        /* Through the parser: correct access-unit boundaries
         * and parameter-set handling whatever the container
         * handed us, instead of raw packet guesswork. */
        const uint8_t *p = inPtr;
        int remaining = inLen;
        int guard = 0;
        while (remaining > 0 && guard++ < 64) {
            uint8_t *pktData = NULL;
            int pktSize = 0;
            int consumed = av_parser_parse2(
                    d->parser, d->ctx, &pktData, &pktSize,
                    p, remaining, ptsUs, ptsUs, 0);
            if (consumed < 0) {
                d->statErrors++;
                d->statLastErr = consumed;
                break;
            }
            if (pktSize > 0 && pktData) {
                av_packet_unref(d->pkt);
                if (av_new_packet(d->pkt, pktSize) < 0) break;
                memcpy(d->pkt->data, pktData, pktSize);
                d->pkt->pts = d->parser->pts != AV_NOPTS_VALUE
                        ? d->parser->pts : ptsUs;
                d->pkt->dts = d->parser->dts != AV_NOPTS_VALUE
                        ? d->parser->dts : ptsUs;
                send_packet_retained(d, d->pkt);
                av_packet_unref(d->pkt);
            }
            if (consumed == 0) break;
            p += consumed;
            remaining -= consumed;
        }
        drain_frames(d);
    } else if (!d->eos) {
        d->eos = 1;
        /* Flush the parser first so a trailing access unit is
         * not lost, then drain the decoder. */
        uint8_t *pktData = NULL;
        int pktSize = 0;
        av_parser_parse2(d->parser, d->ctx, &pktData, &pktSize,
                         NULL, 0, ptsUs, ptsUs, 0);
        if (pktSize > 0 && pktData) {
            av_packet_unref(d->pkt);
            if (av_new_packet(d->pkt, pktSize) == 0) {
                memcpy(d->pkt->data, pktData, pktSize);
                d->pkt->pts = ptsUs;
                d->pkt->dts = ptsUs;
                send_packet_retained(d, d->pkt);
                av_packet_unref(d->pkt);
            }
        }
        avcodec_send_packet(d->ctx, NULL);
        drain_frames(d);
    } else {
        drain_frames(d);
    }

    /* v4.2.0 late-frame drop BEFORE conversion: frames the
     * renderer has already passed are discarded from the queue
     * without paying swscale/GPU-upload for them. Audio sync
     * wins; picture catches up silently (VLC behaviour). */
    if (dropBeforePtsUs > 0) {
        while (d->qCount > 1) {
            AVFrame *head = d->queue[d->qHead];
            if (head->best_effort_timestamp == AV_NOPTS_VALUE
                    || head->best_effort_timestamp >= dropBeforePtsUs) {
                break;
            }
            av_frame_unref(head);
            d->qHead = (d->qHead + 1) % FRAME_QUEUE_MAX;
            d->qCount--;
            d->statLateDropped++;
        }
    }
    if (d->qCount == 0) {
        meta[3] = d->statLateDropped;
        (*env)->SetLongArrayRegion(env, metaArr, 0, 4, meta);
        return 0;
    }
    AVFrame *f = d->queue[d->qHead];
    int r = convert_frame(d, f, out, outCap, meta, outFormat);
    if (r == 1) {
        av_frame_unref(f);
        d->qHead = (d->qHead + 1) % FRAME_QUEUE_MAX;
        d->qCount--;
    }
    /* r == -2: frame stays queued; Java grows the buffer and
     * calls again with no input, which returns it above. */
    meta[3] = d->statLateDropped;
    (*env)->SetLongArrayRegion(env, metaArr, 0, 4, meta);
    return r;
}

/* v4.2.3: skip-non-reference REMOVED. Device diag v4.2.2
 * (inputs=1213, frames=7, skipped=1206, skipNonRef=true)
 * proved AVDISCARD_NONREF discards ~99% of packets on the
 * user's Main10 stream - decoder starved, rendered=1, then
 * "buffering too long". skip_frame stays AVDISCARD_NONE for
 * the life of the decoder; late frames are dropped only at
 * the render queue (dropBeforePtsUs above, latest kept). */

JNIEXPORT void JNICALL
Java_app_zenplay_player_HevcNative_stats(JNIEnv *env, jclass cls,
                                         jlong handle, jlongArray outArr) {
    (void) cls;
    HevcDec *d = (HevcDec *) (intptr_t) handle;
    jlong s[6] = {0, 0, 0, 0, 0, 0};
    if (d) {
        s[0] = d->statPackets;
        s[1] = d->statFrames;
        s[2] = d->statEagain;
        s[3] = d->statErrors;
        s[4] = d->statLastErr;
        s[5] = d->qCount;
    }
    (*env)->SetLongArrayRegion(env, outArr, 0, 6, s);
}

JNIEXPORT jboolean JNICALL
Java_app_zenplay_player_HevcNative_blit(JNIEnv *env, jclass cls,
                                        jobject rgba, jint width,
                                        jint height, jobject surface) {
    (void) cls;
    if (!rgba || !surface || width <= 0 || height <= 0) return JNI_FALSE;
    uint8_t *src = (*env)->GetDirectBufferAddress(env, rgba);
    if (!src) return JNI_FALSE;
    ANativeWindow *win = ANativeWindow_fromSurface(env, surface);
    if (!win) return JNI_FALSE;
    /* v4.2.4: RGBX (alpha ignored by compositor, cannot blend
     * to transparent black) and geometry only on change -
     * calling setBuffersGeometry every frame reallocates the
     * buffer queue on some drivers and posted frames can stay
     * black. Cache per window+size. */
    static ANativeWindow *lastWin = NULL;
    static int lastW = 0, lastH = 0;
    if (win != lastWin || width != lastW || height != lastH) {
        ANativeWindow_setBuffersGeometry(win, width, height,
                                         WINDOW_FORMAT_RGBX_8888);
        lastWin = win; lastW = width; lastH = height;
    }
    ANativeWindow_Buffer buf;
    if (ANativeWindow_lock(win, &buf, NULL) != 0) {
        ANativeWindow_release(win);
        return JNI_FALSE;
    }
    int copyW = width < buf.width ? width : buf.width;
    int copyH = height < buf.height ? height : buf.height;
    uint8_t *dst = (uint8_t *) buf.bits;
    for (int y = 0; y < copyH; y++) {
        memcpy(dst + (size_t) y * buf.stride * 4,
               src + (size_t) y * width * 4,
               (size_t) copyW * 4);
    }
    ANativeWindow_unlockAndPost(win);
    ANativeWindow_release(win);
    return JNI_TRUE;
}
