package com.bodycam.mobile

import android.opengl.GLES30
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class MaterialTextures(
    val albedoTex: Int,
    val normalTex: Int,
    val roughTex: Int
) {
    fun release() {
        GLES30.glDeleteTextures(3, intArrayOf(albedoTex, normalTex, roughTex), 0)
    }
}

object ProceduralTextures {

    @Volatile var texSize: Int = 256

    fun createConcreteWall(): MaterialTextures = generateMaterial { x, y ->
        val u = x / texSize.toFloat()
        val v = y / texSize.toFloat()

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

        var base = 0.35f + coarse * 0.16f + medium * 0.09f + (fine - 0.5f) * 0.07f
        base *= seam * crack
        base *= (1.0f - grime * 0.35f)

        val height = clamp01(coarse * 0.45f + medium * 0.35f + fine * 0.2f) * seam * crack
        val rough = clamp01(0.76f + (1.0f - medium) * 0.18f - grime * 0.12f)
        Sample(clamp01(base * 0.98f), clamp01(base * 0.99f), clamp01(base * 0.95f), height, rough)
    }

    fun createWetFloor(): MaterialTextures = generateMaterial { x, y ->
        val u = x / texSize.toFloat()
        val v = y / texSize.toFloat()

        val macro = fbm(u * 5f, v * 5f, 53)
        val grit = fbm(u * 24f, v * 24f, 79)
        val fine = valueNoise(u * 72f, v * 72f, 107)

        val tileJoint = if (x % 128 < 3 || y % 128 < 3) 0.38f else 1.0f
        val puddleMask = clamp01((0.46f - macro) * 5.2f)

        var base = (0.19f + macro * 0.11f + grit * 0.07f + (fine - 0.5f) * 0.05f) * tileJoint
        base *= (1.0f - puddleMask * 0.42f)

        val rawH = (grit * 0.6f + fine * 0.4f) * tileJoint
        val height = lerp(rawH, 0.5f, puddleMask * 0.92f)
        val rough = lerp(0.84f - grit * 0.14f, 0.10f, puddleMask)
        Sample(clamp01(base * 0.95f), clamp01(base * 0.98f), clamp01(base * 1.03f), height, clamp01(rough))
    }

    fun createWetAsphalt(): MaterialTextures = generateMaterial { x, y ->
        val u = x / texSize.toFloat()
        val v = y / texSize.toFloat()

        val macro = fbm(u * 4.5f, v * 4.5f, 401)
        val agg = valueNoise(u * 96f, v * 96f, 433)
        val grit = fbm(u * 28f, v * 28f, 461)
        val puddle = clamp01((0.48f - macro) * 5.5f)

        var base = 0.09f + macro * 0.06f + grit * 0.05f + (agg - 0.5f) * 0.06f
        base *= (1.0f - puddle * 0.45f)

        val rawH = clamp01(agg * 0.55f + grit * 0.45f)
        val height = lerp(rawH, 0.5f, puddle * 0.95f)
        val rough = lerp(0.86f, 0.08f, puddle)
        Sample(clamp01(base * 0.94f), clamp01(base * 0.96f), clamp01(base * 1.04f), height, clamp01(rough))
    }

    fun createSubwayTile(): MaterialTextures = generateMaterial { x, y ->
        val u = x / texSize.toFloat()
        val v = y / texSize.toFloat()

        val grime = fbm(u * 7f, v * 7f, 503)
        val stain = fbm(u * 18f, v * 4f, 521)
        val groutX = (x % 32) < 2
        val groutY = (y % 16) < 2
        val isGrout = groutX || groutY

        val tileTint = hash2(x / 32, y / 16, 541) * 0.07f
        val dirt = clamp01((stain - 0.44f) * 1.7f) * (1.0f - v * 0.4f)

        if (isGrout) {
            val g = 0.12f + grime * 0.06f
            Sample(g, g, g * 0.95f, 0.18f, 0.92f)
        } else {
            val base = (0.40f + tileTint - dirt * 0.22f - grime * 0.08f).coerceIn(0.10f, 0.58f)
            val r = clamp01(base * 0.88f)
            val g = clamp01(base * 0.96f)
            val b = clamp01(base * 0.92f)
            val rough = clamp01(0.24f + dirt * 0.55f)
            Sample(r, g, b, 0.78f - dirt * 0.1f, rough)
        }
    }

    fun createOfficePlaster(): MaterialTextures = generateMaterial { x, y ->
        val u = x / texSize.toFloat()
        val v = y / texSize.toFloat()

        val wear = fbm(u * 8f, v * 8f, 601)
        val fine = valueNoise(u * 64f, v * 64f, 619)
        val peel = clamp01((wear - 0.58f) * 3.8f)

        // Beige-gray weathered drywall with peeling patches
        val wallR = 0.44f - wear * 0.09f + (fine - 0.5f) * 0.04f
        val wallG = 0.42f - wear * 0.09f + (fine - 0.5f) * 0.04f
        val wallB = 0.37f - wear * 0.08f + (fine - 0.5f) * 0.04f

        val rawR = 0.26f + fine * 0.06f
        val rawG = 0.25f + fine * 0.06f
        val rawB = 0.24f + fine * 0.05f

        val baseR = lerp(wallR, rawR, peel)
        val baseG = lerp(wallG, rawG, peel)
        val baseB = lerp(wallB, rawB, peel)
        val h = lerp(0.65f + fine * 0.1f, 0.35f + fine * 0.2f, peel)
        val rough = lerp(0.74f, 0.92f, peel)
        Sample(clamp01(baseR), clamp01(baseG), clamp01(baseB), h, rough)
    }

    fun createRustedMetal(): MaterialTextures = generateMaterial { x, y ->
        val u = x / texSize.toFloat()
        val v = y / texSize.toFloat()

        val rib = 0.5f + 0.5f * sin(u * 6.2831853f * 10.0f)
        val wear = fbm(u * 8f, v * 8f, 163)
        val fine = fbm(u * 28f, v * 28f, 199)
        val rustMask = clamp01((wear - 0.48f) * 3.1f)

        val paintR = 0.17f + fine * 0.06f
        val paintG = 0.21f + fine * 0.06f
        val paintB = 0.23f + fine * 0.07f

        val rustR = 0.32f + fine * 0.14f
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
        val u = x / texSize.toFloat()
        val v = y / texSize.toFloat()

        val brushed = valueNoise(u * 90f, v * 12f, 241)
        val stipple = valueNoise(u * 64f, v * 64f, 283)
        val base = 0.11f + brushed * 0.045f + stipple * 0.025f

        Sample(
            r = clamp01(base * 0.96f),
            g = clamp01(base * 0.99f),
            b = clamp01(base * 1.06f),
            height = clamp01(brushed * 0.5f + stipple * 0.5f),
            rough = clamp01(0.28f + stipple * 0.22f)
        )
    }

    fun createPolymer(): MaterialTextures = generateMaterial { x, y ->
        val u = x / texSize.toFloat()
        val v = y / texSize.toFloat()
        val grain = valueNoise(u * 96f, v * 96f, 701)
        val base = 0.075f + grain * 0.03f
        Sample(base, base * 0.98f, base * 0.94f, 0.45f + grain * 0.25f, 0.68f + grain * 0.14f)
    }

    fun createTacticalCloth(): MaterialTextures = generateMaterial { x, y ->
        val u = x / texSize.toFloat()
        val v = y / texSize.toFloat()

        val camo1 = fbm(u * 6f, v * 6f, 311)
        val camo2 = fbm(u * 13f + 2.3f, v * 13f + 1.1f, 337)
        val weave = ((x % 3 == 0) xor (y % 3 == 0))
        val weaveF = if (weave) 0.022f else -0.015f

        // Realistic dark olive / charcoal multicam tactical uniform
        val r: Float
        val g: Float
        val b: Float
        when {
            camo1 > 0.56f -> { r = 0.16f; g = 0.17f; b = 0.13f }
            camo2 > 0.52f -> { r = 0.11f; g = 0.12f; b = 0.10f }
            else -> { r = 0.08f; g = 0.085f; b = 0.082f }
        }
        Sample(
            clamp01(r + weaveF),
            clamp01(g + weaveF),
            clamp01(b + weaveF),
            clamp01(0.5f + weaveF * 7f + camo2 * 0.18f),
            0.88f
        )
    }

    fun createTacticalGear(): MaterialTextures = generateMaterial { x, y ->
        val u = x / texSize.toFloat()
        val v = y / texSize.toFloat()
        val nylon = valueNoise(u * 80f, v * 80f, 359)
        val molle = if ((y % 24) < 5) 0.84f else 1.0f
        // Coyote/dark-ranger cordura vest & helmet
        val base = (0.14f + nylon * 0.035f) * molle
        Sample(
            clamp01(base * 1.04f),
            clamp01(base * 1.01f),
            clamp01(base * 0.88f),
            clamp01(0.55f * molle + nylon * 0.2f),
            0.76f
        )
    }

    /**
     * Generates a high-detail organic blood splatter RGBA texture:
     * R = blood thickness (for dark core vs red edge shading)
     * A = irregular splatter alpha mask with radial streaks & satellite droplets
     */
    fun createBloodSplatterTexture(): Int {
        val sz = 256
        val rgba = ByteArray(sz * sz * 4)

        // Deterministic satellite droplets around main splatter
        val dropX = floatArrayOf(0.22f, 0.78f, 0.30f, 0.74f, 0.19f, 0.83f, 0.42f, 0.62f, 0.25f, 0.71f)
        val dropY = floatArrayOf(0.28f, 0.25f, 0.76f, 0.72f, 0.56f, 0.51f, 0.17f, 0.84f, 0.68f, 0.37f)
        val dropR = floatArrayOf(0.055f, 0.048f, 0.062f, 0.050f, 0.038f, 0.042f, 0.035f, 0.044f, 0.032f, 0.036f)

        for (y in 0 until sz) {
            val v = y / sz.toFloat()
            val dy = v - 0.5f
            for (x in 0 until sz) {
                val u = x / sz.toFloat()
                val dx = u - 0.5f
                val dist = sqrt(dx * dx + dy * dy)
                val angle = atan2(dy, dx)

                // Irregular radial splatter lobes + fbm edge breakup
                val rays = 0.065f * sin(angle * 7f + 0.5f) +
                    0.045f * cos(angle * 13f - 1.2f) +
                    0.030f * sin(angle * 19f + 2.4f)
                val noise = fbm(u * 7.5f, v * 7.5f, 881)
                val radialLimit = 0.28f + rays + (noise - 0.5f) * 0.16f

                var alpha = clamp01((radialLimit - dist) * 14.0f)

                // Add satellite droplets
                for (d in dropX.indices) {
                    val ddx = u - dropX[d]
                    val ddy = v - dropY[d]
                    val dd = sqrt(ddx * ddx + ddy * ddy)
                    val da = clamp01((dropR[d] + (noise - 0.5f) * 0.02f - dd) * 26.0f)
                    if (da > alpha) alpha = da
                }

                // Thickness stronger near center and inside heavy blobs
                val thickness = clamp01((0.30f - dist) * 2.8f + noise * 0.35f) * alpha

                val o = (y * sz + x) * 4
                rgba[o] = toByte(thickness)
                rgba[o + 1] = toByte(thickness * 0.2f)
                rgba[o + 2] = toByte(thickness * 0.2f)
                rgba[o + 3] = toByte(alpha)
            }
        }

        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val texId = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)

        val buf = ByteBuffer.allocateDirect(rgba.size)
        buf.put(rgba)
        buf.position(0)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, sz, sz, 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf
        )
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        return texId
    }

    private data class Sample(
        val r: Float,
        val g: Float,
        val b: Float,
        val height: Float,
        val rough: Float
    )

    private fun generateMaterial(sampler: (Int, Int) -> Sample): MaterialTextures {
        val count = texSize * texSize
        val albedoBytes = ByteArray(count * 4)
        val roughBytes = ByteArray(count * 4)
        val heights = FloatArray(count)

        for (y in 0 until texSize) {
            for (x in 0 until texSize) {
                val idx = y * texSize + x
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
        for (y in 0 until texSize) {
            val ym = (y - 1 + texSize) % texSize
            val yp = (y + 1) % texSize
            for (x in 0 until texSize) {
                val xm = (x - 1 + texSize) % texSize
                val xp = (x + 1) % texSize

                val tl = heights[ym * texSize + xm]
                val t = heights[ym * texSize + x]
                val tr = heights[ym * texSize + xp]
                val l = heights[y * texSize + xm]
                val r = heights[y * texSize + xp]
                val bl = heights[yp * texSize + xm]
                val b = heights[yp * texSize + x]
                val br = heights[yp * texSize + xp]

                val dx = (tr + 2f * r + br) - (tl + 2f * l + bl)
                val dy = (bl + 2f * b + br) - (tl + 2f * t + tr)

                var nx = -dx * strength
                var ny = -dy * strength
                var nz = 1.0f
                val invLen = 1.0f / sqrt(nx * nx + ny * ny + nz * nz)
                nx *= invLen
                ny *= invLen
                nz *= invLen

                val o = (y * texSize + x) * 4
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
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, texSize, texSize, 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf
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
