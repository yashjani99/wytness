package com.wytness.app.capture

import android.graphics.SurfaceTexture
import android.opengl.*
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Draws every camera frame to the video encoder, and to the on-screen preview when there is one.
 * The preview can come and go without the camera or encoder noticing.
 */
class GlPipe(private val encoder: Surface, private val outW: Int, private val outH: Int, private val onError: (Throwable) -> Unit, private val onFrame: () -> Unit) {
    private val thread = HandlerThread("gl").apply { start() }
    private val handler = Handler(thread.looper)
    private var display = EGL14.EGL_NO_DISPLAY
    private var context = EGL14.EGL_NO_CONTEXT
    private lateinit var config: EGLConfig
    private var encoderEgl = EGL14.EGL_NO_SURFACE
    private var previewEgl = EGL14.EGL_NO_SURFACE
    private var previewW = 0; private var previewH = 0
    private var texture: SurfaceTexture? = null
    private var program = 0
    private val matrix = FloatArray(16)
    private var clockOffset: Long? = null
    private var lastNs = 0L
    private var released = false

    init { handler.post { runCatching { setup() }.onFailure { released = true; onError(it) } } }

    /** Gives the camera a place to put frames. */
    fun cameraSurface(w: Int, h: Int, ready: (Surface, release: () -> Unit) -> Unit) = handler.post {
        if (released) return@post
        texture?.setOnFrameAvailableListener(null)
        val tex = IntArray(1).also { GLES20.glGenTextures(1, it, 0) }[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
        for (p in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, p, GLES20.GL_LINEAR)
        val st = SurfaceTexture(tex).apply { setDefaultBufferSize(w, h); setOnFrameAvailableListener({ draw(it) }, handler) }
        texture = st; clockOffset = null
        val s = Surface(st)
        ready(s) { s.release(); st.release() }
    }

    fun setPreview(surface: Surface?, w: Int = 0, h: Int = 0) {
        val done = CountDownLatch(1)
        val posted = handler.post {
            if (!released) {
                if (previewEgl != EGL14.EGL_NO_SURFACE) { current(encoderEgl); EGL14.eglDestroySurface(display, previewEgl); previewEgl = EGL14.EGL_NO_SURFACE }
                if (surface != null && surface.isValid) { previewEgl = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0); previewW = w; previewH = h }
            }
            done.countDown()
        }
        // A screen surface dies as soon as we return, so wait until the GL thread has let go of it.
        if (surface == null && posted) done.await(500, TimeUnit.MILLISECONDS)
    }

    private fun current(s: EGLSurface) = EGL14.eglMakeCurrent(display, s, s, context)

    private fun setup() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(EGL14.eglInitialize(display, IntArray(1), 0, IntArray(1), 0)) { "graphics unavailable" }
        val configs = arrayOfNulls<EGLConfig>(1)
        EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, 0x3142 /* recordable */, 1, EGL14.EGL_NONE), 0, configs, 0, 1, IntArray(1), 0)
        config = checkNotNull(configs[0]) { "graphics unavailable" }
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        encoderEgl = EGL14.eglCreateWindowSurface(display, config, encoder, intArrayOf(EGL14.EGL_NONE), 0)
        check(current(encoderEgl)) { "graphics unavailable" }
        program = GLES20.glCreateProgram()
        for ((type, src) in listOf(
            GLES20.GL_VERTEX_SHADER to "attribute vec2 p;uniform mat4 m;varying vec2 t;void main(){gl_Position=vec4(p,0.,1.);t=(m*vec4(p*.5+.5,0.,1.)).xy;}",
            GLES20.GL_FRAGMENT_SHADER to "#extension GL_OES_EGL_image_external : require\nprecision mediump float;uniform samplerExternalOES s;varying vec2 t;void main(){gl_FragColor=texture2D(s,t);}",
        )) GLES20.glAttachShader(program, GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it) })
        GLES20.glLinkProgram(program)
        check(IntArray(1).also { GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, it, 0) }[0] == 1) { "graphics unavailable" }
        GLES20.glUseProgram(program)
        val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).apply { position(0) }
        val p = GLES20.glGetAttribLocation(program, "p")
        GLES20.glEnableVertexAttribArray(p); GLES20.glVertexAttribPointer(p, 2, GLES20.GL_FLOAT, false, 0, quad)
    }

    private fun draw(st: SurfaceTexture) {
        if (released || st !== texture || st.isReleased) return
        current(encoderEgl)
        st.updateTexImage(); st.getTransformMatrix(matrix)
        // Phones time camera frames with one of two clocks; bring both to the clock used for sound.
        val offset = clockOffset ?: run {
            val mono = System.nanoTime(); val boot = SystemClock.elapsedRealtimeNanos()
            (if (abs(boot - st.timestamp) < abs(mono - st.timestamp)) mono - boot else 0L).also { clockOffset = it }
        }
        val ns = st.timestamp + offset
        if (ns <= lastNs) return
        lastNs = ns
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "m"), 1, false, matrix, 0)
        GLES20.glViewport(0, 0, outW, outH)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        EGLExt.eglPresentationTimeANDROID(display, encoderEgl, ns)
        EGL14.eglSwapBuffers(display, encoderEgl)
        onFrame()
        if (previewEgl != EGL14.EGL_NO_SURFACE && current(previewEgl)) {
            EGL14.eglSwapInterval(display, 0)
            val scale = maxOf(previewW / outW.toFloat(), previewH / outH.toFloat())
            val w = (outW * scale).toInt(); val h = (outH * scale).toInt()
            GLES20.glViewport((previewW - w) / 2, (previewH - h) / 2, w, h)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            EGL14.eglSwapBuffers(display, previewEgl)
        }
    }

    fun release() {
        val done = CountDownLatch(1)
        handler.post {
            released = true
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            for (s in listOf(encoderEgl, previewEgl)) if (s != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, s)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread(); done.countDown()
        }
        done.await(2, TimeUnit.SECONDS); thread.quitSafely()
    }
}
