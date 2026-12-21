package com.chencohen.ptt.filmtest

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The camera's 1080p output, drawn twice by the GPU: on the screen and into the live encoder. So the camera has two
 * outputs only (this and the original's encoder): three and four stalled the S25's front camera in push-to-video.
 * When the camera can give this output only in HDR ([hdr]), the shader turns it into an ordinary picture.
 */
class LivePicture {
    private val thread = HandlerThread("film-live-picture").apply { start() }
    private val handler = Handler(thread.looper)
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var config: EGLConfig? = null
    private var idle: EGLSurface = EGL14.EGL_NO_SURFACE
    private var screen: Target? = null
    private var encoder: Target? = null
    private var texture = 0
    private var program = 0
    private lateinit var camera: SurfaceTexture
    private var lastEncodedNs = 0L
    private val st = FloatArray(16)
    private val turn = FloatArray(16)
    private val matrix = FloatArray(16)

    /** What the camera draws into. */
    lateinit var input: Surface
        private set

    /** The camera's pictures come as HLG HDR and are turned into ordinary ones here. */
    @Volatile var hdr = false

    /** How the screen is turned (Surface.ROTATION_*), so both pictures are upright. */
    @Volatile var rotation = Surface.ROTATION_0

    /** Pictures given to the live encoder since it was set. */
    @Volatile var encoded = 0
        private set

    private class Target(val surface: EGLSurface, val width: Int, val height: Int)

    init {
        await { setUp() }
    }

    fun setScreen(surface: Surface?, width: Int, height: Int) = await {
        screen?.let { drop(it) }
        screen = surface?.let { Target(window(it), width, height) }
    }

    /** From the next picture on, [surface] (the live encoder's) gets at most 30 a second; null: stops. */
    fun setEncoder(surface: Surface?, width: Int, height: Int) = await {
        encoder?.let { drop(it) }
        encoded = 0
        lastEncodedNs = 0
        encoder = surface?.let { Target(window(it), width, height) }
    }

    fun release() {
        await {
            input.release()
            camera.release()
            listOfNotNull(screen, encoder).forEach { drop(it) }
            screen = null
            encoder = null
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, idle)
            EGL14.eglDestroyContext(display, context)
            EGL14.eglReleaseThread()
            EGL14.eglTerminate(display)
        }
        thread.quitSafely()
    }

    private fun await(work: () -> Unit) {
        val done = CountDownLatch(1)
        var failed: Throwable? = null
        val taken = handler.post {
            try {
                work()
            } catch (e: Throwable) {
                failed = e
            }
            done.countDown()
        }
        // Released already: the screen's surface may go after it.
        if (!taken) return
        check(done.await(3, TimeUnit.SECONDS)) { "the picture's thread is stuck" }
        failed?.let { throw it }
    }

    private fun setUp() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "no EGL" }
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val wanted = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE,
        )
        check(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, count, 0) && count[0] > 0) { "no EGL config" }
        config = configs[0]
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        idle = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        current(idle)
        program = program()
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        texture = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        camera = SurfaceTexture(texture).apply {
            setDefaultBufferSize(WIDTH, HEIGHT)
            setOnFrameAvailableListener({ draw() }, handler)
        }
        input = Surface(camera)
    }

    private fun current(surface: EGLSurface) = EGL14.eglMakeCurrent(display, surface, surface, context)

    private fun window(surface: Surface): EGLSurface {
        val made = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(made != null && made != EGL14.EGL_NO_SURFACE) { "no surface to draw on" }
        return made
    }

    private fun drop(target: Target) {
        current(idle)
        EGL14.eglDestroySurface(display, target.surface)
    }

    private fun draw() {
        current(idle)
        runCatching { camera.updateTexImage() }.onFailure { Log.w(TAG, "a picture was lost", it); return }
        camera.getTransformMatrix(st)
        // The camera's matrix shows the picture upright for a phone held upright; a phone on its side needs it turned.
        Matrix.setIdentityM(turn, 0)
        Matrix.translateM(turn, 0, 0.5f, 0.5f, 0f)
        Matrix.rotateM(turn, 0, -90f * rotation, 0f, 0f, 1f)
        Matrix.translateM(turn, 0, -0.5f, -0.5f, 0f)
        Matrix.multiplyMM(matrix, 0, st, 0, turn, 0)
        screen?.let { t ->
            if (current(t.surface)) {
                paint(t)
                EGL14.eglSwapBuffers(display, t.surface)
            }
        }
        val at = camera.timestamp
        encoder?.let { t ->
            if (at - lastEncodedNs >= LIVE_FRAME_NS && current(t.surface)) {
                lastEncodedNs = at
                paint(t)
                EGLExt.eglPresentationTimeANDROID(display, t.surface, at)
                EGL14.eglSwapBuffers(display, t.surface)
                encoded++
            }
        }
    }

    private fun paint(t: Target) {
        GLES20.glViewport(0, 0, t.width, t.height)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "picture"), 0)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "hdr"), if (hdr) 1f else 0f)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "matrix"), 1, false, matrix, 0)
        val place = GLES20.glGetAttribLocation(program, "place")
        GLES20.glEnableVertexAttribArray(place)
        GLES20.glVertexAttribPointer(place, 2, GLES20.GL_FLOAT, false, 0, CORNERS)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun program(): Int {
        fun shader(type: Int, text: String): Int {
            val id = GLES20.glCreateShader(type)
            GLES20.glShaderSource(id, text)
            GLES20.glCompileShader(id)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "shader: " + GLES20.glGetShaderInfoLog(id) }
            return id
        }
        val id = GLES20.glCreateProgram()
        GLES20.glAttachShader(id, shader(GLES20.GL_VERTEX_SHADER, VERTEX))
        GLES20.glAttachShader(id, shader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT))
        GLES20.glLinkProgram(id)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "program: " + GLES20.glGetProgramInfoLog(id) }
        return id
    }

    companion object {
        /** As the camera gives it (its sensor lies on its side); what is sent is upright. */
        const val WIDTH = 1920
        const val HEIGHT = 1080
        private const val TAG = "FilmTest"

        /** 30 pictures a second at most, with room for the camera's own jitter. */
        private const val LIVE_FRAME_NS = 1_000_000_000L / 30 - 6_000_000L

        private val CORNERS = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

        private const val VERTEX = """
            attribute vec2 place;
            uniform mat4 matrix;
            varying vec2 at;
            void main() {
                gl_Position = vec4(place, 0.0, 1.0);
                at = (matrix * vec4(place * 0.5 + 0.5, 0.0, 1.0)).xy;
            }"""

        // HLG (ITU-R BT.2100) to an ordinary BT.709 picture: the curve undone, the scene's light as a 1000 nit screen
        // shows it, 203 nits taken as white, what is brighter rolled off softly, then the narrower colours.
        private const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision highp float;
            uniform samplerExternalOES picture;
            uniform float hdr;
            varying vec2 at;
            vec3 light(vec3 e) {
                vec3 low = e * e / 3.0;
                vec3 high = (exp((e - 0.55991073) / 0.17883277) + 0.28466892) / 12.0;
                return mix(low, high, step(0.5, e));
            }
            void main() {
                vec3 c = texture2D(picture, at).rgb;
                if (hdr > 0.5) {
                    vec3 l = light(clamp(c, 0.0, 1.0));
                    float y = max(dot(l, vec3(0.2627, 0.6780, 0.0593)), 0.0001);
                    l *= pow(y, 0.2) / 0.203;
                    float m = max(max(l.r, l.g), max(l.b, 0.0001));
                    if (m > 0.7) l *= (0.7 + 0.3 * (1.0 - exp(-(m - 0.7) / 0.3))) / m;
                    c = vec3(
                        dot(l, vec3(1.6605, -0.5876, -0.0728)),
                        dot(l, vec3(-0.1246, 1.1329, -0.0083)),
                        dot(l, vec3(-0.0182, -0.1006, 1.1187)));
                    c = pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2));
                }
                gl_FragColor = vec4(c, 1.0);
            }"""
    }
}
