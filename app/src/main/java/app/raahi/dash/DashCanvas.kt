package app.raahi.dash

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch

/**
 * Puts Raahi's picture into the dash's video encoder, on a thread of its own: [fps] times a second,
 * and at once after [hurry]. A video encoder only takes pictures drawn by the GPU, so the bitmap
 * goes up as a texture and is drawn across the whole frame.
 */
object DashCanvas {
    const val W = 528; const val H = 304

    private val thread = HandlerThread("raahi-dash-canvas").apply { start() }
    private val h = Handler(thread.looper)

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var config: EGLConfig? = null
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var idle: EGLSurface = EGL14.EGL_NO_SURFACE
    private var dash: EGLSurface = EGL14.EGL_NO_SURFACE
    private var texture = 0; private var program = 0
    private val quad = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private var lastDraw = 0L; private var t0 = 0L

    /** Draws the next picture. Called on this class's own thread. */
    @Volatile var picture: (() -> Bitmap?)? = null
    @Volatile var fps = 4

    /** The rider just pressed something: show the answer now instead of on the next tick. */
    fun hurry() { h.post { soon() } }

    /** Where to draw, or null to stop. Waits, so the caller can release the encoder's surface as soon as this returns. */
    fun target(out: Surface?) {
        val done = CountDownLatch(1)
        h.post {
            h.removeCallbacks(tick); h.removeCallbacks(late)
            runCatching {
                if (dash != EGL14.EGL_NO_SURFACE) { current(idle); EGL14.eglDestroySurface(display, dash); dash = EGL14.EGL_NO_SURFACE }
                if (out != null) {
                    setUp()
                    dash = EGL14.eglCreateWindowSurface(display, config, out, intArrayOf(EGL14.EGL_NONE), 0)
                    t0 = System.nanoTime(); h.post(tick)
                }
            }
            done.countDown()
        }
        done.await()
    }

    private val tick = object : Runnable { override fun run() { draw(); h.postDelayed(this, 1000L / fps) } }
    private val late = Runnable { draw() }

    /** Draws now, or as soon as 70 ms have passed since the last picture: the dash can't take them closer together. */
    private fun soon() {
        h.removeCallbacks(late)
        val wait = lastDraw + 70 - System.currentTimeMillis()
        if (wait <= 0) draw() else h.postDelayed(late, wait)
    }

    private fun setUp() {
        if (context != EGL14.EGL_NO_CONTEXT) return
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        EGL14.eglInitialize(display, IntArray(2), 0, IntArray(2), 1)
        val found = arrayOfNulls<EGLConfig>(1)
        EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            0x3142 /* EGL_RECORDABLE_ANDROID */, 1, EGL14.EGL_NONE), 0, found, 0, 1, IntArray(1), 0)
        config = found[0]
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        idle = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        current(idle)
        val name = IntArray(1); GLES20.glGenTextures(1, name, 0); texture = name[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        fun shader(type: Int, src: String) = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it) }
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, shader(GLES20.GL_VERTEX_SHADER, "attribute vec2 p; attribute vec2 c; varying vec2 v; void main(){ gl_Position = vec4(p, 0.0, 1.0); v = c; }"))
        GLES20.glAttachShader(program, shader(GLES20.GL_FRAGMENT_SHADER, "precision mediump float; varying vec2 v; uniform sampler2D s; void main(){ gl_FragColor = texture2D(s, v); }"))
        GLES20.glLinkProgram(program)
        // corners as x, y on the frame and then on the bitmap, whose first row is its top
        quad.put(floatArrayOf(-1f, 1f, 0f, 0f, 1f, 1f, 1f, 0f, -1f, -1f, 0f, 1f, 1f, -1f, 1f, 1f))
    }

    private fun draw() {
        if (dash == EGL14.EGL_NO_SURFACE) return
        lastDraw = System.currentTimeMillis()
        val next = runCatching { picture?.invoke() }.getOrNull() ?: return
        current(dash); GLES20.glViewport(0, 0, W, H)
        GLES20.glUseProgram(program); GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, next, 0)
        val p = GLES20.glGetAttribLocation(program, "p"); val c = GLES20.glGetAttribLocation(program, "c")
        quad.position(0); GLES20.glVertexAttribPointer(p, 2, GLES20.GL_FLOAT, false, 16, quad); GLES20.glEnableVertexAttribArray(p)
        quad.position(2); GLES20.glVertexAttribPointer(c, 2, GLES20.GL_FLOAT, false, 16, quad); GLES20.glEnableVertexAttribArray(c)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        EGLExt.eglPresentationTimeANDROID(display, dash, System.nanoTime() - t0)
        EGL14.eglSwapBuffers(display, dash)
    }

    private fun current(s: EGLSurface) { EGL14.eglMakeCurrent(display, s, s, context) }
}
