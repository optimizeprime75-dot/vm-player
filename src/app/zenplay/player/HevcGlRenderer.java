package app.zenplay.player;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * GPU rendering for the Built-in HEVC software decoder (v4.2.0).
 *
 * Before: FFmpeg swscale converted every frame to RGBA on the
 * CPU (1920x808x4 = 6.2MB) and a memcpy blit copied it again
 * into the window - two full-frame CPU passes per frame, which
 * is exactly where weak phones fell behind (rendered=8, then
 * buffering). Now the decoder outputs NV12 (2.3MB, the cheapest
 * swscale target measured) and this renderer uploads Y + UV
 * textures and lets the GPU do YUV->RGB in a fragment shader,
 * the same approach VLC/MX use. No per-frame allocations:
 * textures and buffers are reused, sizes only reallocate on a
 * resolution change.
 *
 * All methods run on the ExoPlayer playback thread (render +
 * onDisabled), so the EGL context stays thread-affine.
 * Any failure returns false and the caller falls back to the
 * old RGBA blit path for subsequent frames.
 */
final class HevcGlRenderer {
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface eglSurface = EGL14.EGL_NO_SURFACE;
    private EGLConfig config = null;
    private Surface boundSurface = null;
    private int program = 0;
    private int texY = 0, texUv = 0;
    private int texW = 0, texH = 0;
    private int aPos = -1, aTex = -1, uY = -1, uUv = -1;
    private int uMatrix = -1, uOffset = -1;
    private boolean failed = false;
    String lastError = null;

    // Fullscreen quad: position + texcoord (V flipped for GL).
    private static final float[] QUAD = {
            -1f, -1f, 0f, 1f,
             1f, -1f, 1f, 1f,
            -1f,  1f, 0f, 0f,
             1f,  1f, 1f, 0f,
    };
    private final FloatBuffer quadBuf;

    HevcGlRenderer() {
        quadBuf = ByteBuffer.allocateDirect(QUAD.length * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        quadBuf.put(QUAD).position(0);
    }

    private static final String VERT =
            "attribute vec2 aPos;\n"
            + "attribute vec2 aTex;\n"
            + "varying vec2 vTex;\n"
            + "void main() { vTex = aTex; gl_Position = vec4(aPos, 0.0, 1.0); }\n";

    // NV12: Y in LUMINANCE, interleaved UV in LUMINANCE_ALPHA
    // (r = U, a = V). Matrix/offset carry BT.601/709/2020 and
    // limited/full range, set per stream.
    private static final String FRAG =
            "precision mediump float;\n"
            + "varying vec2 vTex;\n"
            + "uniform sampler2D uY;\n"
            + "uniform sampler2D uUv;\n"
            + "uniform mat3 uMatrix;\n"
            + "uniform vec3 uOffset;\n"
            + "void main() {\n"
            + "  float y = texture2D(uY, vTex).r;\n"
            + "  vec2 uv = texture2D(uUv, vTex).ra;\n"
            + "  vec3 yuv = vec3(y, uv.x, uv.y) + uOffset;\n"
            + "  gl_FragColor = vec4(uMatrix * yuv, 1.0);\n"
            + "}\n";

    /** colorSpace: 0=BT601, 1=BT709, 2=BT2020. */
    boolean render(ByteBuffer nv12, int width, int height,
                   Surface surface, long ptsUs,
                   int colorSpace, boolean fullRange) {
        if (failed || nv12 == null || surface == null
                || !surface.isValid() || width <= 0 || height <= 0) {
            return false;
        }
        try {
            if (!ensureEgl(surface)) return false;
            if (!EGL14.eglMakeCurrent(display, eglSurface,
                    eglSurface, context)) {
                return fail("eglMakeCurrent " + EGL14.eglGetError());
            }
            if (program == 0 && !buildProgram()) return false;

            int[] wh = new int[1];
            EGL14.eglQuerySurface(display, eglSurface,
                    EGL14.EGL_WIDTH, wh, 0);
            int viewW = wh[0];
            EGL14.eglQuerySurface(display, eglSurface,
                    EGL14.EGL_HEIGHT, wh, 0);
            int viewH = wh[0];
            if (viewW <= 0 || viewH <= 0) return false;
            GLES20.glViewport(0, 0, viewW, viewH);

            uploadTextures(nv12, width, height);

            GLES20.glUseProgram(program);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texY);
            GLES20.glUniform1i(uY, 0);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texUv);
            GLES20.glUniform1i(uUv, 1);
            float[] m = matrix(colorSpace, fullRange);
            GLES20.glUniformMatrix3fv(uMatrix, 1, false, m, 0);
            float[] off = offset(fullRange);
            GLES20.glUniform3f(uOffset, off[0], off[1], off[2]);

            quadBuf.position(0);
            GLES20.glEnableVertexAttribArray(aPos);
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT,
                    false, 16, quadBuf);
            quadBuf.position(2);
            GLES20.glEnableVertexAttribArray(aTex);
            GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT,
                    false, 16, quadBuf);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            GLES20.glDisableVertexAttribArray(aPos);
            GLES20.glDisableVertexAttribArray(aTex);

            // v4.2.1: NO eglPresentationTimeANDROID here.
            // That API expects a CLOCK_MONOTONIC timestamp, but
            // ptsUs is a MEDIA timestamp - feeding it made
            // SurfaceFlinger hold frames for a wrong-clock time
            // and eglSwapBuffers block on a full queue: picture
            // froze while audio (separate renderer) played on.
            // ExoPlayer already calls render at the right time;
            // swap immediately.
            if (!EGL14.eglSwapBuffers(display, eglSurface)) {
                // Surface died mid-swap (rotate/PiP): rebuild next
                // frame instead of failing the whole GL path.
                destroyEglSurface();
                boundSurface = null;
                return true;
            }
            return true;
        } catch (Throwable t) {
            return fail(String.valueOf(t));
        }
    }

    private void uploadTextures(ByteBuffer nv12, int width, int height) {
        int ySize = width * height;
        int uvW = width / 2, uvH = height / 2;
        boolean realloc = texY == 0 || texW != width || texH != height;
        if (realloc) {
            if (texY != 0) {
                GLES20.glDeleteTextures(2, new int[]{texY, texUv}, 0);
            }
            int[] tex = new int[2];
            GLES20.glGenTextures(2, tex, 0);
            texY = tex[0];
            texUv = tex[1];
            texW = width;
            texH = height;
        }
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);

        ByteBuffer yBuf = nv12.duplicate();
        yBuf.position(0);
        yBuf.limit(ySize);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texY);
        if (realloc) {
            setTexParams();
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0,
                    GLES20.GL_LUMINANCE, width, height, 0,
                    GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, yBuf);
        } else {
            GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0,
                    width, height, GLES20.GL_LUMINANCE,
                    GLES20.GL_UNSIGNED_BYTE, yBuf);
        }

        ByteBuffer uvBuf = nv12.duplicate();
        uvBuf.position(ySize);
        uvBuf.limit(ySize + uvW * uvH * 2);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texUv);
        if (realloc) {
            setTexParams();
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0,
                    GLES20.GL_LUMINANCE_ALPHA, uvW, uvH, 0,
                    GLES20.GL_LUMINANCE_ALPHA,
                    GLES20.GL_UNSIGNED_BYTE, uvBuf);
        } else {
            GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0,
                    uvW, uvH, GLES20.GL_LUMINANCE_ALPHA,
                    GLES20.GL_UNSIGNED_BYTE, uvBuf);
        }
    }

    private void setTexParams() {
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
    }

    private boolean ensureEgl(Surface surface) {
        if (display == EGL14.EGL_NO_DISPLAY) {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (display == EGL14.EGL_NO_DISPLAY) {
                return fail("no EGL display");
            }
            int[] version = new int[2];
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
                return fail("eglInitialize");
            }
            int[] attribs = {
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                    EGL14.EGL_NONE
            };
            EGLConfig[] configs = new EGLConfig[1];
            int[] num = new int[1];
            if (!EGL14.eglChooseConfig(display, attribs, 0,
                    configs, 0, 1, num, 0) || num[0] == 0) {
                return fail("eglChooseConfig");
            }
            config = configs[0];
            int[] ctxAttribs = {
                    EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE
            };
            context = EGL14.eglCreateContext(display, config,
                    EGL14.EGL_NO_CONTEXT, ctxAttribs, 0);
            if (context == EGL14.EGL_NO_CONTEXT) {
                return fail("eglCreateContext");
            }
        }
        if (boundSurface != surface
                || eglSurface == EGL14.EGL_NO_SURFACE) {
            destroyEglSurface();
            int[] surfAttribs = {EGL14.EGL_NONE};
            eglSurface = EGL14.eglCreateWindowSurface(display, config,
                    surface, surfAttribs, 0);
            if (eglSurface == EGL14.EGL_NO_SURFACE) {
                return fail("eglCreateWindowSurface "
                        + EGL14.eglGetError());
            }
            boundSurface = surface;
        }
        return true;
    }

    private boolean buildProgram() {
        int vs = compile(GLES20.GL_VERTEX_SHADER, VERT);
        int fs = compile(GLES20.GL_FRAGMENT_SHADER, FRAG);
        if (vs == 0 || fs == 0) return fail("shader compile");
        program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, vs);
        GLES20.glAttachShader(program, fs);
        GLES20.glLinkProgram(program);
        int[] status = new int[1];
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0);
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        if (status[0] == 0) {
            program = 0;
            return fail("program link");
        }
        aPos = GLES20.glGetAttribLocation(program, "aPos");
        aTex = GLES20.glGetAttribLocation(program, "aTex");
        uY = GLES20.glGetUniformLocation(program, "uY");
        uUv = GLES20.glGetUniformLocation(program, "uUv");
        uMatrix = GLES20.glGetUniformLocation(program, "uMatrix");
        uOffset = GLES20.glGetUniformLocation(program, "uOffset");
        return aPos >= 0 && aTex >= 0 && uY >= 0 && uUv >= 0;
    }

    private int compile(int type, String src) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, src);
        GLES20.glCompileShader(shader);
        int[] status = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0);
        if (status[0] == 0) {
            GLES20.glDeleteShader(shader);
            return 0;
        }
        return shader;
    }

    // YUV->RGB matrices, column-major for glUniformMatrix3fv.
    private static float[] matrix(int colorSpace, boolean fullRange) {
        float kr, kb;
        if (colorSpace == 2) { kr = 0.2627f; kb = 0.0593f; }
        else if (colorSpace == 1) { kr = 0.2126f; kb = 0.0722f; }
        else { kr = 0.299f; kb = 0.114f; }
        float kg = 1f - kr - kb;
        float yScale = fullRange ? 1f : 255f / 219f;
        float uvScale = fullRange ? 1f : 255f / 224f;
        float rV = 2f * (1f - kr) * uvScale;
        float gU = -2f * kb * (1f - kb) / kg * uvScale;
        float gV = -2f * kr * (1f - kr) / kg * uvScale;
        float bU = 2f * (1f - kb) * uvScale;
        return new float[]{
                yScale, yScale, yScale,
                0f, gU, bU,
                rV, gV, 0f,
        };
    }

    private static float[] offset(boolean fullRange) {
        if (fullRange) return new float[]{0f, -0.5f, -0.5f};
        return new float[]{-16f / 255f, -128f / 255f, -128f / 255f};
    }

    private boolean fail(String why) {
        failed = true;
        lastError = why;
        return false;
    }

    boolean isFailed() { return failed; }

    private void destroyEglSurface() {
        if (display != EGL14.EGL_NO_DISPLAY
                && eglSurface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglDestroySurface(display, eglSurface);
        }
        eglSurface = EGL14.EGL_NO_SURFACE;
    }

    void release() {
        try {
            if (display != EGL14.EGL_NO_DISPLAY) {
                if (context != EGL14.EGL_NO_CONTEXT) {
                    EGL14.eglMakeCurrent(display, eglSurface,
                            eglSurface, context);
                    if (program != 0) GLES20.glDeleteProgram(program);
                    if (texY != 0) {
                        GLES20.glDeleteTextures(2,
                                new int[]{texY, texUv}, 0);
                    }
                }
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                destroyEglSurface();
                if (context != EGL14.EGL_NO_CONTEXT) {
                    EGL14.eglDestroyContext(display, context);
                }
                EGL14.eglTerminate(display);
            }
        } catch (Throwable ignored) {}
        display = EGL14.EGL_NO_DISPLAY;
        context = EGL14.EGL_NO_CONTEXT;
        eglSurface = EGL14.EGL_NO_SURFACE;
        boundSurface = null;
        program = 0;
        texY = 0;
        texUv = 0;
        texW = 0;
        texH = 0;
    }
}
