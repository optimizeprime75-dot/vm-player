/*
 * VM Player own HEVC software decoder (v4.0).
 * JNI bridge over FFmpeg libavcodec HEVC decoder + libswscale
 * RGBA conversion. FFmpeg is LGPL-2.1-or-later in this build
 * (no GPL/nonfree components enabled); see licenses/.
 * This file is part of VM Player.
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

typedef struct {
    AVCodecContext *ctx;
    AVPacket *pkt;
    AVFrame *frame;       /* decoded frame waiting to be taken */
    AVFrame *pending;     /* frame held when output was too small */
    struct SwsContext *sws;
    int swsW, swsH, swsFmt;
    int eos;              /* drain mode after null packet */
} HevcDec;

static int convert_to_rgba(HevcDec *d, AVFrame *f,
                           uint8_t *out, int outCap, jlong *meta) {
    int w = f->width, h = f->height;
    if (w <= 0 || h <= 0) return -1;
    meta[0] = w;
    meta[1] = h;
    meta[2] = f->best_effort_timestamp;
    if ((int64_t) w * h * 4 > outCap) return -2;
    if (!d->sws || d->swsW != w || d->swsH != h || d->swsFmt != f->format) {
        if (d->sws) sws_freeContext(d->sws);
        d->sws = sws_getContext(w, h, f->format, w, h, AV_PIX_FMT_RGBA,
                                SWS_BILINEAR, NULL, NULL, NULL);
        if (!d->sws) return -1;
        /* Respect the stream colorspace so colors do not wash out
         * or crack: BT.709 for HD, BT.2020 for HDR-tagged, limited
         * range unless the frame says full. */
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
        sws_setColorspaceDetails(d->sws, coeffs, srcRange,
                                 coeffs, 1, 0, 1 << 16, 1 << 16);
        d->swsW = w; d->swsH = h; d->swsFmt = f->format;
    }
    uint8_t *dst[4] = { out, NULL, NULL, NULL };
    int dstStride[4] = { w * 4, 0, 0, 0 };
    sws_scale(d->sws, (const uint8_t *const *) f->data, f->linesize,
              0, h, dst, dstStride);
    return 1;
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
    d->pending = av_frame_alloc();
    if (!d->ctx || !d->pkt || !d->frame || !d->pending) goto fail;
    d->ctx->thread_count = threads > 0 ? threads : 4;
    d->ctx->thread_type = FF_THREAD_FRAME | FF_THREAD_SLICE;
    /* Smoothness first: never skip loop filtering or IDCT (that
     * is what makes the picture break up); late frames are
     * dropped whole by the renderer instead. */
    d->ctx->skip_loop_filter = AVDISCARD_NONE;
    d->ctx->skip_idct = AVDISCARD_NONE;
    d->ctx->skip_frame = AVDISCARD_NONE;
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
    if (d->ctx) avcodec_free_context(&d->ctx);
    if (d->pkt) av_packet_free(&d->pkt);
    if (d->frame) av_frame_free(&d->frame);
    if (d->pending) av_frame_free(&d->pending);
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
    avcodec_free_context(&d->ctx);
    av_packet_free(&d->pkt);
    av_frame_free(&d->frame);
    av_frame_free(&d->pending);
    free(d);
}

JNIEXPORT void JNICALL
Java_app_zenplay_player_HevcNative_flush(JNIEnv *env, jclass cls,
                                         jlong handle) {
    (void) env; (void) cls;
    HevcDec *d = (HevcDec *) (intptr_t) handle;
    if (!d) return;
    avcodec_flush_buffers(d->ctx);
    av_frame_unref(d->pending);
    d->eos = 0;
}

JNIEXPORT jint JNICALL
Java_app_zenplay_player_HevcNative_decode(JNIEnv *env, jclass cls,
                                          jlong handle, jobject in,
                                          jint inLen, jlong ptsUs,
                                          jobject outRgba, jint outCap,
                                          jlongArray metaArr) {
    (void) cls;
    HevcDec *d = (HevcDec *) (intptr_t) handle;
    if (!d) return -1;
    jlong meta[3] = {0, 0, ptsUs};
    uint8_t *out = outRgba ? (*env)->GetDirectBufferAddress(env, outRgba)
                           : NULL;
    if (!out) return -1;

    /* A frame held from a too-small output buffer goes first. */
    if (d->pending->width > 0) {
        int r = convert_to_rgba(d, d->pending, out, outCap, meta);
        if (r == 1) av_frame_unref(d->pending);
        (*env)->SetLongArrayRegion(env, metaArr, 0, 3, meta);
        return r;
    }

    if (in && inLen > 0) {
        uint8_t *inPtr = (*env)->GetDirectBufferAddress(env, in);
        if (!inPtr) {
            /* Heap buffer fallback (should not happen: direct). */
            return -1;
        }
        av_packet_unref(d->pkt);
        if (av_new_packet(d->pkt, inLen) < 0) return -1;
        memcpy(d->pkt->data, inPtr, inLen);
        d->pkt->pts = ptsUs;
        d->pkt->dts = ptsUs;
        int sr = avcodec_send_packet(d->ctx, d->pkt);
        av_packet_unref(d->pkt);
        if (sr < 0 && sr != AVERROR(EAGAIN)) {
            /* Corrupt access unit: skip it, keep playing. The
             * next keyframe resyncs; erroring out would push the
             * whole video to Power for one bad packet. */
            return 0;
        }
    } else if (!d->eos) {
        d->eos = 1;
        avcodec_send_packet(d->ctx, NULL);
    }

    int rr = avcodec_receive_frame(d->ctx, d->frame);
    if (rr == AVERROR(EAGAIN) || rr == AVERROR_EOF) return 0;
    if (rr < 0) return 0; /* skip broken frame, stay smooth */
    int r = convert_to_rgba(d, d->frame, out, outCap, meta);
    if (r == -2) {
        av_frame_move_ref(d->pending, d->frame);
    } else {
        av_frame_unref(d->frame);
    }
    (*env)->SetLongArrayRegion(env, metaArr, 0, 3, meta);
    return r;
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
    ANativeWindow_setBuffersGeometry(win, width, height,
                                     WINDOW_FORMAT_RGBA_8888);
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
