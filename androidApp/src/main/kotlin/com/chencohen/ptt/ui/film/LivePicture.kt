package com.chencohen.ptt.ui.film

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
import com.chencohen.ptt.film.WholeFilm
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The camera's 1080p output, drawn twice by the GPU: on the screen and into the live encoder. So the camera has two
 * outputs only (this and the original's encoder): three and four stalled the S25's front camera in push-to-video.
 *
 * In HDR ([deep]) the camera's HLG picture goes into the live encoder as it is, 10 bits a colour, and to a screen that
 * shows HDR ([vivid]); any other screen gets it turned into an ordinary picture.
 */
class LivePicture {
    private val thread = HandlerThread("film-live-picture").apply { start() }
    private val handler = Handler(thread.looper)
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var config: EGLConfig? = null
    private var idle: EGLSurface = EGL14.EGL_NO_SURFACE
    private var screen: Target? = null
    private var screenSurface: Surface? = null
    private var encoder: Target? = null
    private var original: Target? = null
    private var originalTurn = 0
    private var texture = 0
    private var program = 0
    private lateinit var camera: SurfaceTexture
    private var lastEncodedNs = 0L
    private val st = FloatArray(16)
    private val turn = FloatArray(16)
    private val matrix = FloatArray(16)
    private val seen = FloatArray(16)

    /** What the camera draws into. */
    lateinit var input: Surface
        private set

    /** The camera's pictures come as HLG HDR. */
    private var hdr = false

    /** The live encoder gets them so too; else they are made ordinary for it. */
    private var deep = false

    /** The phone's screen shows HDR: it gets the picture as the films do (hen, 2026-12-22: "can the video displayed be accurate?"). Set before [setScreen]. */
    @Volatile var vivid = false

    /** How the screen is turned (Surface.ROTATION_*), so both pictures are upright. */
    @Volatile var rotation = Surface.ROTATION_0

    /** The pictures are the front camera's: the phone's turn counts the other way, and the screen shows them as a mirror does. */
    @Volatile var front = false

    /**
     * The original's encoder takes what is drawn as full range, while the camera's own pictures in the same film are limited: drawn
     * so that they come out limited too, and the film is one throughout.
     */
    @Volatile var squeezed = false

    /** The live encoder gets no pictures while this is on: the live film is paused. */
    @Volatile var hushed = false

    /** The size of the camera's pictures: the screen shows all of them, a film of another shape their middle ([WholeFilm.part]). */
    private var wide = WIDTH
    private var high = HEIGHT

    /** Pictures given to the live encoder since it was set. */
    @Volatile var encoded = 0
        private set

    /** [hlg]: it is told that what is drawn is HLG. */
    private class Target(val surface: EGLSurface, val width: Int, val height: Int, val hlg: Boolean = false)

    init {
        await {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val version = IntArray(2)
            check(EGL14.eglInitialize(display, version, 0, version, 1)) { "no EGL" }
            setUp()
            camera = SurfaceTexture(texture).apply {
                setDefaultBufferSize(WIDTH, HEIGHT)
                setOnFrameAvailableListener({ draw() }, handler)
            }
            input = Surface(camera)
        }
    }

    /**
     * What the camera gives from now on ([hdr]: HLG), and whether the live encoder, set after this, takes it so
     * ([deep]). 10 bits need another EGL context: the camera's surface and the screen move over to it.
     */
    fun light(hdr: Boolean, deep: Boolean) = await {
        this.hdr = hdr
        if (deep == this.deep) return@await
        this.deep = deep
        val shown = screen
        listOfNotNull(screen, encoder, original).forEach { drop(it) }
        screen = null
        encoder = null
        original = null
        current(idle)
        camera.detachFromGLContext()
        tearDown()
        setUp()
        camera.attachToGLContext(texture)
        val surface = screenSurface
        if (shown != null && surface != null && surface.isValid) screen = seenOn(surface, shown.width, shown.height)
    }

    /** How large the camera's pictures come: 1080p or so, or 4K while the original is drawn from them too. */
    fun size(width: Int, height: Int) = await {
        wide = width
        high = height
        camera.setDefaultBufferSize(width, height)
    }

    /**
     * The original's encoder, for a camera that lies otherwise than the one the film began with: its pictures can't go
     * straight in, so they are drawn, lying so that turned by [turn], as the file says, they are upright. Null: no more. [width] and [height] are the film's.
     */
    fun setOriginal(surface: Surface?, turn: Int = 0, width: Int = 2 * WIDTH, height: Int = 2 * HEIGHT) = await {
        original?.let { drop(it) }
        original = null
        originalTurn = turn
        original = surface?.let { Target(window(it, hlg = deep), width, height) }
    }

    fun setScreen(surface: Surface?, width: Int, height: Int) = await {
        screen?.let { drop(it) }
        screen = null
        screenSurface = surface
        screen = surface?.let { seenOn(it, width, height) }
    }

    private fun seenOn(surface: Surface, width: Int, height: Int): Target {
        val hlg = deep && vivid && knowsHlg()
        Log.i(TAG, "the screen gets ${if (hlg) "the HDR picture as it is" else "an ordinary picture"}")
        return Target(window(surface, hlg), width, height, hlg)
    }

    /** From the next picture on, [surface] (the live encoder's) gets at most 30 a second; null: stops. */
    fun setEncoder(surface: Surface?, width: Int, height: Int) = await {
        encoder?.let { drop(it) }
        encoder = null
        encoded = 0
        lastEncodedNs = 0
        encoder = surface?.let { Target(window(it, hlg = deep), width, height) }
    }

    fun release() {
        await {
            input.release()
            camera.release()
            listOfNotNull(screen, encoder, original).forEach { drop(it) }
            screen = null
            encoder = null
            original = null
            tearDown()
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

    private fun tearDown() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, idle)
        EGL14.eglDestroyContext(display, context)
    }

    private fun setUp() {
        val bits = if (deep) 10 else 8
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val wanted = intArrayOf(
            EGL14.EGL_RED_SIZE, bits, EGL14.EGL_GREEN_SIZE, bits, EGL14.EGL_BLUE_SIZE, bits, EGL14.EGL_ALPHA_SIZE, if (deep) 2 else 0,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE,
        )
        check(EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, count, 0) && count[0] > 0) { "no EGL config of $bits bits" }
        config = configs[0]
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        idle = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        check(current(idle)) { "no EGL context" }
        // Reading HDR as the camera's own YUV, as Media3 does: the driver's own turn into RGB may lose the 10 bits.
        val yuv = deep && GLES20.glGetString(GLES20.GL_EXTENSIONS)?.contains("GL_EXT_YUV_target") == true
        Log.i(TAG, "live picture: $bits bits${if (yuv) ", read as YUV" else ""}")
        program = program(yuv)
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        texture = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun current(surface: EGLSurface) = EGL14.eglMakeCurrent(display, surface, surface, context)

    private fun knowsHlg() = EGL14.eglQueryString(display, EGL14.EGL_EXTENSIONS)?.contains("EGL_EXT_gl_colorspace_bt2020_hlg") == true

    /** [hlg]: what is drawn is said to be HLG in BT.2020 colours, so the encoder takes it as it is. */
    private fun window(surface: Surface, hlg: Boolean = false): EGLSurface {
        val named = hlg && knowsHlg()
        if (hlg) Log.i(TAG, "a surface in HDR, its colours ${if (named) "named" else "not named: the encoder's own setting is all"}")
        val how = if (named) intArrayOf(EGL_GL_COLORSPACE, EGL_GL_COLORSPACE_BT2020_HLG, EGL14.EGL_NONE) else intArrayOf(EGL14.EGL_NONE)
        val made = EGL14.eglCreateWindowSurface(display, config, surface, how, 0)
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
        Matrix.rotateM(turn, 0, (if (front) 90f else -90f) * rotation, 0f, 0f, 1f)
        Matrix.translateM(turn, 0, -0.5f, -0.5f, 0f)
        Matrix.multiplyMM(matrix, 0, st, 0, turn, 0)
        screen?.let { t ->
            if (current(t.surface)) {
                if (front) {
                    Matrix.translateM(seen, 0, matrix, 0, 1f, 0f, 0f)
                    Matrix.scaleM(seen, 0, -1f, 1f, 1f)
                }
                paint(t, ordinary = !t.hlg, if (front) seen else matrix)
                EGL14.eglSwapBuffers(display, t.surface)
            }
        }
        val at = camera.timestamp
        original?.let { t ->
            if (current(t.surface)) {
                Matrix.translateM(seen, 0, matrix, 0, 0.5f, 0.5f, 0f)
                Matrix.rotateM(seen, 0, -originalTurn.toFloat(), 0f, 0f, 1f)
                Matrix.translateM(seen, 0, -0.5f, -0.5f, 0f)
                part(t)
                paint(t, ordinary = !deep, seen, squeezed)
                EGLExt.eglPresentationTimeANDROID(display, t.surface, at)
                EGL14.eglSwapBuffers(display, t.surface)
            }
        }
        encoder?.let { t ->
            if (!hushed && at - lastEncodedNs >= LIVE_FRAME_NS && current(t.surface)) {
                lastEncodedNs = at
                matrix.copyInto(seen)
                part(t)
                paint(t, ordinary = !deep, seen)
                EGLExt.eglPresentationTimeANDROID(display, t.surface, at)
                EGL14.eglSwapBuffers(display, t.surface)
                encoded++
            }
        }
    }

    /** [seen] shows [t], a film, only the part of the picture that has its shape. */
    private fun part(t: Target) {
        val (long, short) = WholeFilm.part(wide, high, t.width, t.height)
        if (long == 1f && short == 1f) return
        val upright = t.height > t.width
        Matrix.translateM(seen, 0, 0.5f, 0.5f, 0f)
        Matrix.scaleM(seen, 0, if (upright) short else long, if (upright) long else short, 1f)
        Matrix.translateM(seen, 0, -0.5f, -0.5f, 0f)
    }

    /** [ordinary]: an HDR picture is made an ordinary one. */
    private fun paint(t: Target, ordinary: Boolean, matrix: FloatArray, squeezed: Boolean = false) {
        GLES20.glViewport(0, 0, t.width, t.height)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "picture"), 0)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "hdr"), if (hdr && ordinary) 1f else 0f)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "squeezed"), if (!squeezed) 0f else if (ordinary) 1f else 2f)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "matrix"), 1, false, matrix, 0)
        val place = GLES20.glGetAttribLocation(program, "place")
        GLES20.glEnableVertexAttribArray(place)
        GLES20.glVertexAttribPointer(place, 2, GLES20.GL_FLOAT, false, 0, CORNERS)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun program(yuv: Boolean): Int {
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
        GLES20.glAttachShader(id, shader(GLES20.GL_FRAGMENT_SHADER, (if (yuv) READ_YUV else READ_RGB) + FRAGMENT))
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

        // EGL_KHR_gl_colorspace and EGL_EXT_gl_colorspace_bt2020_hlg, which Android's classes don't name.
        private const val EGL_GL_COLORSPACE = 0x309D
        private const val EGL_GL_COLORSPACE_BT2020_HLG = 0x3540

        private const val VERTEX = """#version 300 es
            in vec2 place;
            uniform mat4 matrix;
            out vec2 at;
            void main() {
                gl_Position = vec4(place, 0.0, 1.0);
                at = (matrix * vec4(place * 0.5 + 0.5, 0.0, 1.0)).xy;
            }"""

        private const val READ_RGB = """#version 300 es
            #extension GL_OES_EGL_image_external_essl3 : require
            precision highp float;
            uniform samplerExternalOES picture;
            vec3 read(vec2 p) { return texture(picture, p).rgb; }"""

        // BT.2020 YUV in limited range, as HLG video is.
        private const val READ_YUV = """#version 300 es
            #extension GL_OES_EGL_image_external_essl3 : require
            #extension GL_EXT_YUV_target : require
            precision highp float;
            uniform __samplerExternal2DY2YEXT picture;
            const mat3 toRgb = mat3(1.1689, 1.1689, 1.1689, 0.0, -0.1881, 2.1502, 1.6853, -0.6530, 0.0);
            vec3 read(vec2 p) { return clamp(toRgb * (texture(picture, p).xyz - vec3(0.0625, 0.5, 0.5)), 0.0, 1.0); }"""

        // HLG (ITU-R BT.2100) to an ordinary BT.709 picture: the curve undone, the scene's light as a 1000 nit screen
        // shows it, 203 nits taken as white, what is brighter rolled off softly, then the narrower colours.
        private const val FRAGMENT = """
            uniform float hdr;
            uniform float squeezed;
            in vec2 at;
            out vec4 shown;
            vec3 light(vec3 e) {
                vec3 low = e * e / 3.0;
                vec3 high = (exp((e - 0.55991073) / 0.17883277) + 0.28466892) / 12.0;
                return mix(low, high, step(0.5, e));
            }
            void main() {
                vec3 c = read(at);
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
                // Full range's black, white and colours moved to where the limited range has them (64 to 940, the colours 896 wide, of 1023).
                if (squeezed > 0.5) {
                    float y = dot(c, squeezed > 1.5 ? vec3(0.2627, 0.6780, 0.0593) : vec3(0.2126, 0.7152, 0.0722));
                    c = (64.0 + 876.0 * y + 896.0 * (c - y)) / 1023.0;
                }
                shown = vec4(c, 1.0);
            }"""
    }
}
