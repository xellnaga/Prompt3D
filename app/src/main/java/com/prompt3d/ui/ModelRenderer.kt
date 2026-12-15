package com.prompt3d.ui

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.prompt3d.data.Stl
import com.prompt3d.data.Triangle
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** 외부 라이브러리 없이 STL 삼각형을 그리는 최소 OpenGL ES 2.0 렌더러. */
class ModelRenderer : GLSurfaceView.Renderer {

    private var vertexBuffer: FloatBuffer? = null
    private var vertexCount = 0
    private var program = 0

    private val projection = FloatArray(16)
    private val viewM = FloatArray(16)
    private val modelM = FloatArray(16)
    private val tempM = FloatArray(16)
    private val mvp = FloatArray(16)

    private var centerX = 0f
    private var centerY = 0f
    private var centerZ = 0f
    private var fitScale = 1f

    var angleX = 25f
    var angleY = -35f
    var distance = 3.2f

    fun setTriangles(tris: List<Triangle>) {
        val b = Stl.bounds(tris)
        centerX = (b[0] + b[3]) / 2f
        centerY = (b[1] + b[4]) / 2f
        centerZ = (b[2] + b[5]) / 2f
        val maxDim = maxOf(b[3] - b[0], b[4] - b[1], b[5] - b[2]).coerceAtLeast(0.001f)
        fitScale = 2f / maxDim

        val data = FloatArray(tris.size * 9 * 2)
        var i = 0
        for (t in tris) {
            for (k in 0 until 9 step 3) {
                data[i++] = t.v[k]
                data[i++] = t.v[k + 1]
                data[i++] = t.v[k + 2]
                data[i++] = t.nx
                data[i++] = t.ny
                data[i++] = t.nz
            }
        }
        vertexCount = tris.size * 3
        vertexBuffer = ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(data)
                position(0)
            }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.10f, 0.10f, 0.12f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        program = linkProgram(VERTEX_SHADER, FRAGMENT_SHADER)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        val aspect = width.toFloat() / height.coerceAtLeast(1)
        Matrix.perspectiveM(projection, 0, 45f, aspect, 0.01f, 100f)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val vb = vertexBuffer ?: return
        if (vertexCount == 0 || program == 0) return

        Matrix.setLookAtM(viewM, 0, 0f, 0f, distance, 0f, 0f, 0f, 0f, 1f, 0f)
        Matrix.setIdentityM(modelM, 0)
        Matrix.rotateM(modelM, 0, angleX, 1f, 0f, 0f)
        Matrix.rotateM(modelM, 0, angleY, 0f, 1f, 0f)
        Matrix.scaleM(modelM, 0, fitScale, fitScale, fitScale)
        Matrix.translateM(modelM, 0, -centerX, -centerY, -centerZ)
        Matrix.multiplyMM(tempM, 0, projection, 0, viewM, 0)
        Matrix.multiplyMM(mvp, 0, tempM, 0, modelM, 0)

        GLES20.glUseProgram(program)
        val mvpLoc = GLES20.glGetUniformLocation(program, "uMVP")
        GLES20.glUniformMatrix4fv(mvpLoc, 1, false, mvp, 0)

        val posLoc = GLES20.glGetAttribLocation(program, "aPos")
        val normLoc = GLES20.glGetAttribLocation(program, "aNormal")
        val stride = 6 * 4

        vb.position(0)
        GLES20.glEnableVertexAttribArray(posLoc)
        GLES20.glVertexAttribPointer(posLoc, 3, GLES20.GL_FLOAT, false, stride, vb)
        vb.position(3)
        GLES20.glEnableVertexAttribArray(normLoc)
        GLES20.glVertexAttribPointer(normLoc, 3, GLES20.GL_FLOAT, false, stride, vb)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)

        GLES20.glDisableVertexAttribArray(posLoc)
        GLES20.glDisableVertexAttribArray(normLoc)
    }

    private fun linkProgram(vsSrc: String, fsSrc: String): Int {
        fun compile(type: Int, src: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, src)
            GLES20.glCompileShader(shader)
            val status = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                val log = GLES20.glGetShaderInfoLog(shader)
                GLES20.glDeleteShader(shader)
                throw RuntimeException("셰이더 컴파일 실패: $log")
            }
            return shader
        }

        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, compile(GLES20.GL_VERTEX_SHADER, vsSrc))
        GLES20.glAttachShader(p, compile(GLES20.GL_FRAGMENT_SHADER, fsSrc))
        GLES20.glLinkProgram(p)
        val status = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            throw RuntimeException("프로그램 링크 실패: ${GLES20.glGetProgramInfoLog(p)}")
        }
        return p
    }

    companion object {
        private const val VERTEX_SHADER = """
            uniform mat4 uMVP;
            attribute vec4 aPos;
            attribute vec3 aNormal;
            varying vec3 vNormal;
            void main() {
                gl_Position = uMVP * aPos;
                vNormal = aNormal;
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            varying vec3 vNormal;
            void main() {
                vec3 n = normalize(vNormal);
                float diff = max(dot(n, normalize(vec3(0.4, 0.8, 0.6))), 0.0);
                vec3 base = vec3(1.0, 0.82, 0.15);
                gl_FragColor = vec4(base * (0.35 + 0.65 * diff), 1.0);
            }
        """
    }
}