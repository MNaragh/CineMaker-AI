package com.cinemaker.ai

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLU
import android.opengl.GLUtils
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.sin

/**
 * Interactive 2.5D relief mesh: the source photo is textured over a grid displaced
 * by the neural relative-depth map. The moving perspective camera reveals parallax.
 */
class DepthMeshSurfaceView(
    context: Context,
    private val photo: Bitmap,
    private val depthMap: Bitmap
) : GLSurfaceView(context) {
    init {
        setEGLContextClientVersion(2)
        preserveEGLContextOnPause = true
        setRenderer(DepthMeshRenderer(photo, depthMap))
        renderMode = RENDERMODE_CONTINUOUSLY
    }
}

private class DepthMeshRenderer(
    private val photo: Bitmap,
    private val depthMap: Bitmap
) : GLSurfaceView.Renderer {
    private val grid = 96
    private lateinit var vertexBuffer: FloatBuffer
    private lateinit var indexBuffer: ShortBuffer
    private var indexCount = 0
    private var program = 0
    private var textureId = 0
    private var positionHandle = 0
    private var uvHandle = 0
    private var matrixHandle = 0
    private var textureHandle = 0
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val model = FloatArray(16)
    private val viewModel = FloatArray(16)
    private val mvp = FloatArray(16)
    private var angle = -12f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.035f, 0.04f, 0.055f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        val vertexShader = """
            attribute vec3 aPosition;
            attribute vec2 aTexCoord;
            uniform mat4 uMvp;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = uMvp * vec4(aPosition, 1.0);
                vTexCoord = aTexCoord;
            }
        """.trimIndent()
        val fragmentShader = """
            precision mediump float;
            varying vec2 vTexCoord;
            uniform sampler2D uTexture;
            void main() {
                gl_FragColor = texture2D(uTexture, vTexCoord);
            }
        """.trimIndent()
        program = createProgram(vertexShader, fragmentShader)
        positionHandle = GLES20.glGetAttribLocation(program, "aPosition")
        uvHandle = GLES20.glGetAttribLocation(program, "aTexCoord")
        matrixHandle = GLES20.glGetUniformLocation(program, "uMvp")
        textureHandle = GLES20.glGetUniformLocation(program, "uTexture")
        buildMesh()
        textureId = createTexture(photo)
    }

    private fun buildMesh() {
        val depthPixels = IntArray(depthMap.width * depthMap.height)
        depthMap.getPixels(depthPixels, 0, depthMap.width, 0, 0, depthMap.width, depthMap.height)
        val aspect = (photo.height.toFloat() / photo.width.toFloat()).coerceIn(0.45f, 2.2f)
        val vertices = FloatArray((grid + 1) * (grid + 1) * 5)
        var v = 0
        for (row in 0..grid) {
            val fy = row.toFloat() / grid
            for (col in 0..grid) {
                val fx = col.toFloat() / grid
                val dx = (fx * (depthMap.width - 1)).toInt().coerceIn(0, depthMap.width - 1)
                val dy = (fy * (depthMap.height - 1)).toInt().coerceIn(0, depthMap.height - 1)
                val pixel = depthPixels[dy * depthMap.width + dx]
                val luminance = ((pixel shr 24) and 0xFF).let { alpha ->
                    if (alpha > 0) alpha else ((pixel shr 16) and 0xFF)
                } / 255f
                val relief = (luminance - 0.5f) * 0.72f
                vertices[v++] = fx * 2f - 1f
                vertices[v++] = (1f - fy * 2f) * aspect
                vertices[v++] = relief
                vertices[v++] = fx
                vertices[v++] = 1f - fy
            }
        }
        val indices = ShortArray(grid * grid * 6)
        var k = 0
        val rowSize = grid + 1
        for (row in 0 until grid) {
            for (col in 0 until grid) {
                val a = row * rowSize + col
                val b = a + rowSize
                val c = a + 1
                val d = b + 1
                indices[k++] = a.toShort()
                indices[k++] = b.toShort()
                indices[k++] = c.toShort()
                indices[k++] = c.toShort()
                indices[k++] = b.toShort()
                indices[k++] = d.toShort()
            }
        }
        indexCount = indices.size
        vertexBuffer = ByteBuffer.allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(vertices); position(0) }
        indexBuffer = ByteBuffer.allocateDirect(indices.size * 2)
            .order(ByteOrder.nativeOrder()).asShortBuffer().apply { put(indices); position(0) }
    }

    private fun createTexture(bitmap: Bitmap): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        return ids[0]
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        Matrix.perspectiveM(projection, 0, 43f, width.toFloat() / height.coerceAtLeast(1), 0.1f, 20f)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        angle += 0.22f
        val radians = Math.toRadians(angle.toDouble())
        val cameraX = sin(radians).toFloat() * 0.42f
        Matrix.setLookAtM(view, 0, cameraX, 0.12f, 3.25f, 0f, 0f, 0f, 0f, 1f, 0f)
        Matrix.setIdentityM(model, 0)
        Matrix.rotateM(model, 0, sin(radians).toFloat() * 13f, 0f, 1f, 0f)
        Matrix.multiplyMM(viewModel, 0, view, 0, model, 0)
        Matrix.multiplyMM(mvp, 0, projection, 0, viewModel, 0)

        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(matrixHandle, 1, false, mvp, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glUniform1i(textureHandle, 0)

        vertexBuffer.position(0)
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 20, vertexBuffer)
        vertexBuffer.position(3)
        GLES20.glEnableVertexAttribArray(uvHandle)
        GLES20.glVertexAttribPointer(uvHandle, 2, GLES20.GL_FLOAT, false, 20, vertexBuffer)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, indexCount, GLES20.GL_UNSIGNED_SHORT, indexBuffer)
        GLES20.glDisableVertexAttribArray(positionHandle)
        GLES20.glDisableVertexAttribArray(uvHandle)
    }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vertex = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        return GLES20.glCreateProgram().also { p ->
            GLES20.glAttachShader(p, vertex)
            GLES20.glAttachShader(p, fragment)
            GLES20.glLinkProgram(p)
            val status = IntArray(1)
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, status, 0)
            check(status[0] == GLES20.GL_TRUE) { "پیوند شیدر سه‌بعدی ناموفق بود." }
            GLES20.glDeleteShader(vertex)
            GLES20.glDeleteShader(fragment)
        }
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        check(status[0] == GLES20.GL_TRUE) { GLES20.glGetShaderInfoLog(shader) }
        return shader
    }
}
