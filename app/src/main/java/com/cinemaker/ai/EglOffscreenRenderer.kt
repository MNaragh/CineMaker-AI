package com.cinemaker.ai

import android.view.Surface
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.EGLExt
import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.tan

/**
 * Minimal off-screen GLES2 renderer targeting a MediaCodec input Surface.
 *
 * The supplied Surface remains owned by the caller. This class owns only its EGL
 * display/context/window-surface and GL objects. Call renderFrame serially from
 * one thread, then close() on that same thread.
 *
 * This is a renderer feasibility component, not a single-image 3D reconstruction
 * or a complete replacement for StillImageVideoExporter.
 */
class EglOffscreenRenderer(
    private val encoderInputSurface: Surface,
    private val width: Int,
    private val height: Int
) : AutoCloseable {
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0
    private var vertexBuffer: FloatBuffer? = null
    private var positionLocation = -1
    private var colorLocation = -1
    private var mvpLocation = -1
    private var closed = false

    init {
        require(width > 0 && height > 0) { "Render dimensions must be positive." }
        require(encoderInputSurface.isValid) { "MediaCodec input Surface is not valid." }
        try {
            initializeEgl()
            initializeGl()
        } catch (failure: Throwable) {
            close()
            throw failure
        }
    }

    /** Draws one deterministic perspective 3D frame and submits its presentation timestamp. */
    fun renderFrame(presentationTimeNs: Long, rotationDegrees: Float = 0f) {
        check(!closed) { "Renderer is closed." }
        require(presentationTimeNs >= 0L) { "Presentation timestamp cannot be negative." }
        checkEgl(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context), "eglMakeCurrent")

        GLES20.glViewport(0, 0, width, height)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glClearColor(0.035f, 0.045f, 0.075f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        val projection = Matrix4.perspective(48f, width.toFloat() / height, 0.1f, 30f)
        val view = Matrix4.lookAt(0f, 1.15f, 5.2f, 0f, 0f, 0f, 0f, 1f, 0f)
        val model = Matrix4.multiply(Matrix4.rotationY(rotationDegrees), Matrix4.rotationX(-12f))
        val mvp = Matrix4.multiply(Matrix4.multiply(projection, view), model)

        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(mvpLocation, 1, false, mvp, 0)
        GLES20.glEnableVertexAttribArray(positionLocation)
        GLES20.glEnableVertexAttribArray(colorLocation)
        val vertices = vertexBuffer ?: error("Renderer vertex data is unavailable.")
        vertices.position(0)
        GLES20.glVertexAttribPointer(positionLocation, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, vertices)
        vertices.position(3)
        GLES20.glVertexAttribPointer(colorLocation, 3, GLES20.GL_FLOAT, false, STRIDE_BYTES, vertices)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, VERTEX_COUNT)
        GLES20.glDisableVertexAttribArray(positionLocation)
        GLES20.glDisableVertexAttribArray(colorLocation)
        GLES20.glUseProgram(0)

        checkGl("draw frame")
        checkEgl(EGLExt.eglPresentationTimeANDROID(display, eglSurface, presentationTimeNs), "eglPresentationTimeANDROID")
        checkEgl(EGL14.eglSwapBuffers(display, eglSurface), "eglSwapBuffers")
    }

    private fun initializeEgl() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY) { "Unable to acquire EGL display." }
        val versions = IntArray(2)
        checkEgl(EGL14.eglInitialize(display, versions, 0, versions, 1), "eglInitialize")

        val recordableAndroid = 0x3142
        val configAttributes = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 16,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            recordableAndroid, 1,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        checkEgl(EGL14.eglChooseConfig(display, configAttributes, 0, configs, 0, 1, count, 0), "eglChooseConfig")
        check(count[0] > 0 && configs[0] != null) { "No recordable EGL configuration supports the requested depth buffer." }

        val contextAttributes = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, contextAttributes, 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "Unable to create GLES2 context: 0x${Integer.toHexString(EGL14.eglGetError())}" }
        eglSurface = EGL14.eglCreateWindowSurface(display, configs[0], encoderInputSurface, intArrayOf(EGL14.EGL_NONE), 0)
        check(eglSurface != EGL14.EGL_NO_SURFACE) { "Unable to create EGL window surface: 0x${Integer.toHexString(EGL14.eglGetError())}" }
        checkEgl(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context), "eglMakeCurrent")
    }

    private fun initializeGl() {
        val vertexShader = """
            attribute vec3 aPosition;
            attribute vec3 aColor;
            uniform mat4 uMvp;
            varying vec3 vColor;
            void main() {
                gl_Position = uMvp * vec4(aPosition, 1.0);
                vColor = aColor;
            }
        """.trimIndent()
        val fragmentShader = """
            precision mediump float;
            varying vec3 vColor;
            void main() { gl_FragColor = vec4(vColor, 1.0); }
        """.trimIndent()
        var vertex = 0
        var fragment = 0
        try {
            vertex = compileShader(GLES20.GL_VERTEX_SHADER, vertexShader)
            fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentShader)
            program = GLES20.glCreateProgram()
            check(program != 0) { "Unable to create GL program." }
            GLES20.glAttachShader(program, vertex)
            GLES20.glAttachShader(program, fragment)
            GLES20.glLinkProgram(program)
            val linkStatus = IntArray(1)
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
            check(linkStatus[0] == GLES20.GL_TRUE) { "GL program link failed: ${GLES20.glGetProgramInfoLog(program)}" }
        } finally {
            if (vertex != 0) GLES20.glDeleteShader(vertex)
            if (fragment != 0) GLES20.glDeleteShader(fragment)
        }

        positionLocation = GLES20.glGetAttribLocation(program, "aPosition")
        colorLocation = GLES20.glGetAttribLocation(program, "aColor")
        mvpLocation = GLES20.glGetUniformLocation(program, "uMvp")
        check(positionLocation >= 0 && colorLocation >= 0 && mvpLocation >= 0) { "Required shader inputs were optimized out or unavailable." }

        vertexBuffer = ByteBuffer.allocateDirect(CUBE_VERTICES.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(CUBE_VERTICES)
                position(0)
            }
        checkGl("initialize GL")
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        check(shader != 0) { "Unable to allocate GL shader." }
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] != GLES20.GL_TRUE) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            error("GL shader compilation failed: $log")
        }
        return shader
    }

    private fun checkGl(operation: String) {
        val errorCode = GLES20.glGetError()
        check(errorCode == GLES20.GL_NO_ERROR) {
            "$operation failed with GL error 0x${Integer.toHexString(errorCode)}."
        }
    }

    private fun checkEgl(success: Boolean, operation: String) {
        check(success) { "$operation failed with EGL error 0x${Integer.toHexString(EGL14.eglGetError())}." }
    }

    override fun close() {
        if (closed) return
        closed = true
        if (display != EGL14.EGL_NO_DISPLAY) {
            // GL objects must be deleted while their owning context is current.
            if (context != EGL14.EGL_NO_CONTEXT && eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)
                if (program != 0) GLES20.glDeleteProgram(program)
            }
            // Unbind before destroying the EGL surface/context to avoid leaving a
            // destroyed surface current on drivers with strict EGL validation.
            EGL14.eglMakeCurrent(
                display,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_CONTEXT
            )
            if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
        }
        vertexBuffer = null
        program = 0
        eglSurface = EGL14.EGL_NO_SURFACE
        context = EGL14.EGL_NO_CONTEXT
        display = EGL14.EGL_NO_DISPLAY
    }

    companion object {
        private const val FLOATS_PER_VERTEX = 6
        private const val STRIDE_BYTES = FLOATS_PER_VERTEX * 4
        private const val VERTEX_COUNT = 36

        // Interleaved position + face color, 12 triangles covering all six cube faces.
        private val CUBE_VERTICES = floatArrayOf(
            // front
            -1f,-1f, 1f, 0.95f,0.28f,0.20f,  1f,-1f, 1f, 0.95f,0.28f,0.20f,  1f, 1f, 1f, 0.95f,0.28f,0.20f,
            -1f,-1f, 1f, 0.95f,0.28f,0.20f,  1f, 1f, 1f, 0.95f,0.28f,0.20f, -1f, 1f, 1f, 0.95f,0.28f,0.20f,
            // back
            1f,-1f,-1f, 0.20f,0.62f,0.95f, -1f,-1f,-1f, 0.20f,0.62f,0.95f, -1f,1f,-1f, 0.20f,0.62f,0.95f,
            1f,-1f,-1f, 0.20f,0.62f,0.95f, -1f,1f,-1f, 0.20f,0.62f,0.95f, 1f,1f,-1f, 0.20f,0.62f,0.95f,
            // left
            -1f,-1f,-1f, 0.25f,0.82f,0.58f, -1f,-1f,1f, 0.25f,0.82f,0.58f, -1f,1f,1f, 0.25f,0.82f,0.58f,
            -1f,-1f,-1f, 0.25f,0.82f,0.58f, -1f,1f,1f, 0.25f,0.82f,0.58f, -1f,1f,-1f, 0.25f,0.82f,0.58f,
            // right
            1f,-1f,1f, 0.95f,0.72f,0.22f, 1f,-1f,-1f, 0.95f,0.72f,0.22f, 1f,1f,-1f, 0.95f,0.72f,0.22f,
            1f,-1f,1f, 0.95f,0.72f,0.22f, 1f,1f,-1f, 0.95f,0.72f,0.22f, 1f,1f,1f, 0.95f,0.72f,0.22f,
            // top
            -1f,1f,1f, 0.72f,0.42f,0.96f, 1f,1f,1f, 0.72f,0.42f,0.96f, 1f,1f,-1f, 0.72f,0.42f,0.96f,
            -1f,1f,1f, 0.72f,0.42f,0.96f, 1f,1f,-1f, 0.72f,0.42f,0.96f, -1f,1f,-1f, 0.72f,0.42f,0.96f,
            // bottom
            -1f,-1f,-1f, 0.18f,0.72f,0.88f, 1f,-1f,-1f, 0.18f,0.72f,0.88f, 1f,-1f,1f, 0.18f,0.72f,0.88f,
            -1f,-1f,-1f, 0.18f,0.72f,0.88f, 1f,-1f,1f, 0.18f,0.72f,0.88f, -1f,-1f,1f, 0.18f,0.72f,0.88f
        )
    }
}

/** Small column-major matrix helper used by the renderer and independently testable. */
internal object Matrix4 {
    fun perspective(fovDegrees: Float, aspect: Float, near: Float, far: Float): FloatArray {
        require(fovDegrees > 0f && fovDegrees < 180f) { "Field of view must be between 0 and 180 degrees." }
        require(aspect > 0f && near > 0f && far > near) { "Invalid perspective frustum." }
        val f = (1.0 / tan(Math.toRadians((fovDegrees / 2f).toDouble()))).toFloat()
        return floatArrayOf(
            f/aspect,0f,0f,0f,
            0f,f,0f,0f,
            0f,0f,(far+near)/(near-far),-1f,
            0f,0f,(2f*far*near)/(near-far),0f
        )
    }

    fun lookAt(
        eyeX: Float, eyeY: Float, eyeZ: Float,
        centerX: Float, centerY: Float, centerZ: Float,
        upX: Float, upY: Float, upZ: Float
    ): FloatArray {
        val fx = centerX-eyeX; val fy = centerY-eyeY; val fz = centerZ-eyeZ
        val fl = length(fx,fy,fz)
        require(fl > 0f) { "Eye and target must differ." }
        val fnx=fx/fl; val fny=fy/fl; val fnz=fz/fl
        var sx=fny*upZ-fnz*upY; var sy=fnz*upX-fnx*upZ; var sz=fnx*upY-fny*upX
        val sl=length(sx,sy,sz)
        require(sl > 0f) { "Up vector must not be parallel to view direction." }
        sx/=sl; sy/=sl; sz/=sl
        val ux=sy*fnz-sz*fny; val uy=sz*fnx-sx*fnz; val uz=sx*fny-sy*fnx
        // OpenGL consumes column-major matrices. Keep the camera basis vectors
        // in columns, with the eye translation in the final column.
        return floatArrayOf(
            sx,ux,-fnx,0f,
            sy,uy,-fny,0f,
            sz,uz,-fnz,0f,
            -(sx*eyeX+sy*eyeY+sz*eyeZ),
            -(ux*eyeX+uy*eyeY+uz*eyeZ),
            fnx*eyeX+fny*eyeY+fnz*eyeZ,1f
        )
    }

    fun rotationX(degrees: Float): FloatArray {
        val r=Math.toRadians(degrees.toDouble()).toFloat(); val c=kotlin.math.cos(r); val s=kotlin.math.sin(r)
        return floatArrayOf(1f,0f,0f,0f, 0f,c,s,0f, 0f,-s,c,0f, 0f,0f,0f,1f)
    }

    fun rotationY(degrees: Float): FloatArray {
        val r=Math.toRadians(degrees.toDouble()).toFloat(); val c=kotlin.math.cos(r); val s=kotlin.math.sin(r)
        return floatArrayOf(c,0f,-s,0f, 0f,1f,0f,0f, s,0f,c,0f, 0f,0f,0f,1f)
    }

    fun multiply(left: FloatArray, right: FloatArray): FloatArray {
        require(left.size == 16 && right.size == 16)
        val out=FloatArray(16)
        for (col in 0..3) for (row in 0..3) {
            var sum=0f
            for (k in 0..3) sum += left[k*4+row] * right[col*4+k]
            out[col*4+row]=sum
        }
        return out
    }

    private fun length(x: Float,y: Float,z: Float)=kotlin.math.sqrt(x*x+y*y+z*z)
}
