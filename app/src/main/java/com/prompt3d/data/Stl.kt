package com.prompt3d.data

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

data class Triangle(val nx: Float, val ny: Float, val nz: Float, val v: FloatArray)

/** 바이너리/ASCII STL 읽기·쓰기와 간단한 축척 변형. */
object Stl {

    fun read(file: File): List<Triangle> {
        val bytes = file.readBytes()
        require(bytes.size >= 15) { "STL 파일이 너무 작습니다" }
        val head = String(bytes, 0, 5, Charsets.US_ASCII)
        if (head == "solid" && !looksBinary(bytes)) {
            return readAscii(String(bytes, Charsets.US_ASCII))
        }
        require(bytes.size >= 84) { "STL 파일이 너무 작습니다" }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(80)
        val count = buf.int
        require(count in 0..10_000_000) { "잘못된 STL 삼각형 수: $count" }
        val tris = ArrayList<Triangle>(count)
        repeat(count) {
            val nx = buf.float; val ny = buf.float; val nz = buf.float
            val verts = FloatArray(9) { buf.float }
            buf.short
            tris.add(Triangle(nx, ny, nz, verts))
        }
        return tris
    }

    private fun looksBinary(bytes: ByteArray): Boolean {
        if (bytes.size < 84) return false
        val count = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(80)
        return count in 0..10_000_000 && 84L + 50L * count == bytes.size.toLong()
    }

    private fun readAscii(text: String): List<Triangle> {
        val tris = mutableListOf<Triangle>()
        val verts = mutableListOf<Float>()
        var nx = 0f; var ny = 0f; var nz = 0f
        for (line in text.lineSequence()) {
            val t = line.trim()
            when {
                t.startsWith("facet normal") -> {
                    val p = t.split(Regex("\\s+"))
                    if (p.size >= 5) {
                        nx = p[2].toFloatOrNull() ?: 0f
                        ny = p[3].toFloatOrNull() ?: 0f
                        nz = p[4].toFloatOrNull() ?: 0f
                    }
                }
                t.startsWith("vertex") -> {
                    val p = t.split(Regex("\\s+"))
                    if (p.size >= 4) {
                        verts.add(p[1].toFloatOrNull() ?: 0f)
                        verts.add(p[2].toFloatOrNull() ?: 0f)
                        verts.add(p[3].toFloatOrNull() ?: 0f)
                    }
                }
                t.startsWith("endfacet") -> {
                    if (verts.size >= 9) tris.add(Triangle(nx, ny, nz, verts.toFloatArray()))
                    verts.clear()
                }
            }
        }
        require(tris.isNotEmpty()) { "ASCII STL 파싱 실패" }
        return tris
    }

    fun write(file: File, tris: List<Triangle>) {
        val buf = ByteBuffer.allocate(84 + tris.size * 50).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(ByteArray(80))
        buf.putInt(tris.size)
        for (t in tris) {
            buf.putFloat(t.nx); buf.putFloat(t.ny); buf.putFloat(t.nz)
            for (f in t.v) buf.putFloat(f)
            buf.putShort(0)
        }
        file.writeBytes(buf.array())
    }

    fun transform(tris: List<Triangle>, sx: Float, sy: Float, sz: Float): List<Triangle> =
        tris.map { t ->
            val out = FloatArray(9)
            for (i in 0 until 9 step 3) {
                out[i] = t.v[i] * sx
                out[i + 1] = t.v[i + 1] * sy
                out[i + 2] = t.v[i + 2] * sz
            }
            val n = normal(out)
            Triangle(n[0], n[1], n[2], out)
        }

    private fun normal(v: FloatArray): FloatArray {
        val ax = v[3] - v[0]; val ay = v[4] - v[1]; val az = v[5] - v[2]
        val bx = v[6] - v[0]; val by = v[7] - v[1]; val bz = v[8] - v[2]
        var nx = ay * bz - az * by
        var ny = az * bx - ax * bz
        var nz = ax * by - ay * bx
        val len = sqrt((nx * nx + ny * ny + nz * nz).toDouble()).toFloat()
        if (len > 1e-8f) { nx /= len; ny /= len; nz /= len }
        return floatArrayOf(nx, ny, nz)
    }

    /** minX, minY, minZ, maxX, maxY, maxZ */
    fun bounds(tris: List<Triangle>): FloatArray {
        val b = floatArrayOf(
            Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE,
            -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE
        )
        for (t in tris) {
            for (i in 0 until 9 step 3) {
                val x = t.v[i]; val y = t.v[i + 1]; val z = t.v[i + 2]
                if (x < b[0]) b[0] = x; if (y < b[1]) b[1] = y; if (z < b[2]) b[2] = z
                if (x > b[3]) b[3] = x; if (y > b[4]) b[4] = y; if (z > b[5]) b[5] = z
            }
        }
        return b
    }
}