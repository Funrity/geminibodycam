package com.bodycam.mobile

import android.opengl.GLES30
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class MaterialTextures(
    val albedoTex: Int,
    val normalTex: Int,
    val roughTex: Int
)

object ProceduralTextures {

    private const val TEX_SIZE = 256

    fun createConcreteWall(): MaterialTextures = generateMaterial { x, y ->
        val u = x / TEX_SIZE.toFloat()
        val v = y / TEX_SIZE.toFloat()

        val coarse = fbm(u * 6f, v * 6f, 11)
        val medium = fbm(u * 18f, v * 18f, 37)
        val fine = valueNoise(u * 64f, v * 64f, 91)

        val seamV = if (x % 128 < 2) 0.35f else 1.0f
        val seamH = if (y % 64 < 2) 0.45f else 1.0f
        val seam = min(seamV, seamH)

        val streak = fbm(u * 22f, v * 3.5f, 131)
        val grime = clamp01((streak - 0.42f) * 1.4f) * (1.0f - v * 0.55f)

        val crackField = abs(fbm(u * 10f + 3.1f, v * 10f + 1.7f, 211) - 0.5f)
        val crack = if (crackField < 0.013f) 0.42f else 1.0f

        var base = 0.36f + coarse * 0.16f + medium * 0.09f + (fine - 0.5f) * 0.07f
        base *= seam * crack
        base *= (1.0f - grime * 0.35f)

        val r = clamp01(base * 0.98f)
        val g = clamp01(base * 0.99f)
        val b = clamp01(base * 0.95f)
        val height = clamp01(coarse * 0.45f + medium * 0.35f + fine * 0.2f) * seam * crack
        val rough = clamp01(0.76f + (1.0f - medium) * 0.18f - grime * 0.12f)
        Sample(r, g, b, height, rough)
    }

    fun createWetFloor(): MaterialTextures = generateMaterial { x, y ->
        val u = x / TEX_SIZE.toFloat()
        val v = y / TEX_SIZE.toFloat()

        val macro = fbm(u * 5f, v * 5f, 53)
        val grit = fbm(u * 24f, v * 24f, 79)
        val fine = valueNoise(u * 72f, v * 72f, 107)

        val tileJoint = if (x % 128 < 3 || y % 128 < 3) 0.38f else 1.0f
        val puddleMask = clamp01((0.46f - macro) * 5.2f)

        var base = (0.20f + macro * 0.11f + grit * 0.07f + (fine - 0.5f) * 0.05f) * tileJoint
        base *= (1.0f - puddleMask * 0.42f)

        val r = clamp01(base * 0.95f)
        val g = clamp01(base * 0.98f)
        val b = clamp01(base * 1.03f)
        val rawH = (grit * 0.6f + fine * 0.4f) * tileJoint
        val height = lerp(rawH, 0.5f, puddleMask * 0.92f)
        val rough = lerp(0.84f - grit * 0.14f, 0.11f, puddleMask)
        Sample(r, g, b, height, clamp01(rough))
    }

    fun createRustedMetal(): MaterialTextures = generateMaterial { x, y ->
        val u = x / TEX_SIZE.toFloat()
        val v = y / TEX_SIZE.toFloat()

        val rib = 0.5f + 0.5f * sin(u * 6.2831853f * 10.0f)
        val wear = fbm(u * 8f, v * 8f, 163)
        val fine = fbm(u * 28f, v * 28f, 199)
        val rustMask = clamp01((wear - 0.48f) * 3.1f)

        val paintR = 0.17f + fine * 0.06f
        val paintG = 0.21f + fine * 0.06f
        val paintB = 0.23f + fine * 0.07f

        val rustR = 0.30f + fine * 0.14f
        val rustG = 0.14f + fine * 0.06f
        val rustB = 0.07f + fine * 0.03f

        val shade = 0.82f + rib * 0.18f
        val r = clamp01(lerp(paintR, rustR, rustMask) * shade)
        val g = clamp01(lerp(paintG, rustG, rustMask) * shade)
        val b = clamp01(lerp(paintB, rustB, rustMask) * shade)
        val height = clamp01(rib * 0.72f + fine * 0.28f)
        val rough = clamp01(lerp(0.36f, 0.90f, rustMask))
        Sample(r, g, b, height, rough)
    }

    fun createGunmetal(): MaterialTextures = generateMaterial { x, y ->
        val u = x / TEX_SIZE.toFloat()
        val v = y / TEX_SIZE.toFloat()

        val brushed = valueNoise(u * 90f, v * 12f, 241)
        val stipple = valueNoise(u * 64f, v * 64f, 283)
        val base = 0.11f + brushed * 0.045f + stipple * 0.025f

        Sample(
            r = clamp01(base * 0.96f),
            g = clamp01(base * 0.99f),
            b = clamp01(base * 1.05f),
            height = clamp01(brushed * 0.5f + stipple * 0.5f),
            rough = clamp01(0.30f + stipple * 0.24f)
        )
    }

    fun createTacticalGear(): MaterialTextures = generateMaterial { x, y ->
        val u = x / TEX_SIZE.toFloat()
        val v = y / TEX_SIZE.toFloat()

        val camo = fbm(u * 7f, v * 7f, 311)
        val weave = ((x % 4 < 2) xor (y % 4 < 2))
        val weaveF = if (weave) 0.03f else -0.02f

        val dark = if (camo > 0.54f) 0.14f else if (camo > 0.40f) 0.10f else 0.07f
        val r = clamp01(dark + weaveF)
        val g = clamp01(dark * 1.06f + weaveF)
        val b = clamp01(dark * 0.96f + weaveF)
        val height = clamp01(0.5f + weaveF * 6f + camo * 0.2f)
        Sample(r, g, b, height, 0.86f)
    }

    private data class Sample(
        val r: Float,
        val g: Float,
        val b: Float,
        val height: Float,
        val rough: Float
    )

    private fun generateMaterial(sampler: (Int, Int) -> Sample): MaterialTextures {
        val count = TEX_SIZE * TEX_SIZE
        val albedoBytes = ByteArray(count * 4)
        val roughBytes = ByteArray(count * 4)
        val heights = FloatArray(count)

        for (y in 0 until TEX_SIZE) {
            for (x in 0 until TEX_SIZE) {
                val idx = y * TEX_SIZE + x
                val s = sampler(x, y)
                heights[idx] = s.height

                val o = idx * 4
                albedoBytes[o] = toByte(s.r)
                albedoBytes[o + 1] = toByte(s.g)
                albedoBytes[o + 2] = toByte(s.b)
                albedoBytes[o + 3] = 255.toByte()

                val rb = toByte(s.rough)
                roughBytes[o] = rb
                roughBytes[o + 1] = rb
                roughBytes[o + 2] = rb
                roughBytes[o + 3] = 255.toByte()
            }
        }

        val normalBytes = ByteArray(count * 4)
        val strength = 3.2f
        for (y in 0 until TEX_SIZE) {
            val ym = (y - 1 + TEX_SIZE) % TEX_SIZE
            val yp = (y + 1) % TEX_SIZE
            for (x in 0 until TEX_SIZE) {
                val xm = (x - 1 + TEX_SIZE) % TEX_SIZE
                val xp = (x + 1) % TEX_SIZE

                val tl = heights[ym * TEX_SIZE + xm]
                val t = heights[ym * TEX_SIZE + x]
                val tr = heights[ym * TEX_SIZE + xp]
                val l = heights[y * TEX_SIZE + xm]
                val r = heights[y * TEX_SIZE + xp]
                val bl = heights[yp * TEX_SIZE + xm]
                val b = heights[yp * TEX_SIZE + x]
                val br = heights[yp * TEX_SIZE + xp]

                val dx = (tr + 2f * r + br) - (tl + 2f * l + bl)
                val dy = (bl + 2f * b + br) - (tl + 2f * t + tr)

                var nx = -dx * strength
                var ny = -dy * strength
                var nz = 1.0f
                val invLen = 1.0f / sqrt(nx * nx + ny * ny + nz * nz)
                nx *= invLen
                ny *= invLen
                nz *= invLen

                val o = (y * TEX_SIZE + x) * 4
                normalBytes[o] = toByte(nx * 0.5f + 0.5f)
                normalBytes[o + 1] = toByte(ny * 0.5f + 0.5f)
                normalBytes[o + 2] = toByte(nz * 0.5f + 0.5f)
                normalBytes[o + 3] = 255.toByte()
            }
        }

        return MaterialTextures(
            albedoTex = uploadTexture(albedoBytes),
            normalTex = uploadTexture(normalBytes),
            roughTex = uploadTexture(roughBytes)
        )
    }

    private fun uploadTexture(rgba: ByteArray): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val texId = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)

        val buf = ByteBuffer.allocateDirect(rgba.size)
        buf.put(rgba)
        buf.position(0)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            GLES30.GL_RGBA8,
            TEX_SIZE,
            TEX_SIZE,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            buf
        )
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        return texId
    }

    private fun hash2(ix: Int, iy: Int, seed: Int): Float {
        var n = ix * 374761393 + iy * 668265263 + seed * 1442695041
        n = (n xor (n ushr 13)) * 1274126177
        n = n xor (n ushr 16)
        return (n and 0x7fffffff) / 2147483647.0f
    }

    private fun valueNoise(x: Float, y: Float, seed: Int): Float {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val fx = x - ix
        val fy = y - iy
        val sx = fx * fx * (3f - 2f * fx)
        val sy = fy * fy * (3f - 2f * fy)

        val n00 = hash2(ix, iy, seed)
        val n10 = hash2(ix + 1, iy, seed)
        val n01 = hash2(ix, iy + 1, seed)
        val n11 = hash2(ix + 1, iy + 1, seed)

        val nx0 = lerp(n00, n10, sx)
        val nx1 = lerp(n01, n11, sx)
        return lerp(nx0, nx1, sy)
    }

    private fun fbm(x: Float, y: Float, seed: Int): Float {
        var sum = 0f
        var amp = 0.5f
        var freq = 1f
        for (i in 0 until 4) {
            sum += valueNoise(x * freq, y * freq, seed + i * 19) * amp
            freq *= 2.02f
            amp *= 0.5f
        }
        return sum
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
    private fun clamp01(v: Float): Float = max(0f, min(1f, v))
    private fun toByte(v: Float): Byte = (clamp01(v) * 255f).toInt().toByte()
}
