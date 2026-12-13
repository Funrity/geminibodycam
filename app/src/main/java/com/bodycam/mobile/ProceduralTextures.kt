package com.bodycam.mobile

import android.opengl.GLES30
import java.nio.ByteBuffer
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

    // --- PRESERVED HIGH-QUALITY ENVIRONMENT TEXTURES ---
    fun createConcreteWall(): MaterialTextures = generateMaterial(normalStrength = 3.2f) { x, y ->
        val u = x / texSize.toFloat(); val v = y / texSize.toFloat()
        val coarse = fbm(u * 6f, v * 6f, 11)
        val medium = fbm(u * 18f, v * 18f, 37)
        val fine = valueNoise(u * 64f, v * 64f, 91)
        val seamV = if (x % max(2, texSize / 2) < 2) 0.35f else 1.0f
        val seamH = if (y % max(2, texSize / 4) < 2) 0.45f else 1.0f
        val seam = min(seamV, seamH)
        val streak = fbm(u * 22f, v * 3.5f, 131)
        val grime = clamp01((streak - 0.42f) * 1.4f) * (1.0f - v * 0.55f)
        val crackField = abs(fbm(u * 10f + 3.1f, v * 10f + 1.7f, 211) - 0.5f)
        val crack = if (crackField < 0.013f) 0.42f else 1.0f
        var base = 0.35f + coarse * 0.16f + medium * 0.09f + (fine - 0.5f) * 0.07f
        base *= seam * crack * (1.0f - grime * 0.35f)
        val height = clamp01(coarse * 0.45f + medium * 0.35f + fine * 0.2f) * seam * crack
        val rough = clamp01(0.76f + (1.0f - medium) * 0.18f - grime * 0.12f)
        Sample(clamp01(base * 0.98f), clamp01(base * 0.99f), clamp01(base * 0.95f), height, rough)
    }

    fun createWetFloor(): MaterialTextures = generateMaterial(normalStrength = 3.0f) { x, y ->
        val u = x / texSize.toFloat(); val v = y / texSize.toFloat()
        val macro = fbm(u * 5f, v * 5f, 53)
        val grit = fbm(u * 24f, v * 24f, 79)
        val fine = valueNoise(u * 72f, v * 72f, 107)
        val tileStep = max(4, texSize / 2)
        val tileJoint = if (x % tileStep < 3 || y % tileStep < 3) 0.38f else 1.0f
        val puddleMask = clamp01((0.46f - macro) * 5.2f)
        var base = (0.19f + macro * 0.11f + grit * 0.07f + (fine - 0.5f) * 0.05f) * tileJoint
        base *= (1.0f - puddleMask * 0.42f)
        val rawH = (grit * 0.6f + fine * 0.4f) * tileJoint
        val height = lerp(rawH, 0.5f, puddleMask * 0.92f)
        val rough = lerp(0.84f - grit * 0.14f, 0.10f, puddleMask)
        Sample(clamp01(base * 0.95f), clamp01(base * 0.98f), clamp01(base * 1.03f), height, clamp01(rough))
    }

    fun createWetAsphalt(): MaterialTextures = generateMaterial(normalStrength = 3.0f) { x, y ->
        val u = x / texSize.toFloat(); val v = y / texSize.toFloat()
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

    fun createSubwayTile(): MaterialTextures = generateMaterial(normalStrength = 3.0f) { x, y ->
        val u = x / texSize.toFloat(); val v = y / texSize.toFloat()
        val grime = fbm(u * 7f, v * 7f, 503)
        val stain = fbm(u * 18f, v * 4f, 521)
        val tx = max(4, texSize / 8); val ty = max(2, texSize / 16)
        val isGrout = (x % tx) < 2 || (y % ty) < 2
        val tileTint = hash2(x / tx, y / ty, 541) * 0.07f
        val dirt = clamp01((stain - 0.44f) * 1.7f) * (1.0f - v * 0.4f)
        if (isGrout) {
            val g = 0.12f + grime * 0.06f
            Sample(g, g, g * 0.95f, 0.18f, 0.92f)
        } else {
            val base = (0.40f + tileTint - dirt * 0.22f - grime * 0.08f).coerceIn(0.10f, 0.58f)
            Sample(clamp01(base * 0.88f), clamp01(base * 0.96f), clamp01(base * 0.92f), 0.78f - dirt * 0.1f, clamp01(0.24f + dirt * 0.55f))
        }
    }

    fun createOfficePlaster(): MaterialTextures = generateMaterial(normalStrength = 2.6f) { x, y ->
        val u = x / texSize.toFloat(); val v = y / texSize.toFloat()
        val wear = fbm(u * 8f, v * 8f, 601)
        val fine = valueNoise(u * 64f, v * 64f, 619)
        val peel = clamp01((wear - 0.58f) * 3.8f)
        val wallR = 0.44f - wear * 0.09f + (fine - 0.5f) * 0.04f
        val wallG = 0.42f - wear * 0.09f + (fine - 0.5f) * 0.04f
        val wallB = 0.37f - wear * 0.08f + (fine - 0.5f) * 0.04f
        val raw = 0.25f + fine * 0.06f
        Sample(clamp01(lerp(wallR, raw, peel)), clamp01(lerp(wallG, raw, peel)), clamp01(lerp(wallB, raw * 0.96f, peel)), lerp(0.65f, 0.35f, peel), lerp(0.76f, 0.92f, peel))
    }

    fun createBrickWall(): MaterialTextures = generateMaterial(normalStrength = 3.2f) { x, y ->
        val u = x / texSize.toFloat(); val v = y / texSize.toFloat()
        val rowH = max(4, texSize / 16)
        val colW = max(8, texSize / 8)
        val row = y / rowH
        val offsetX = (x + (if (row % 2 == 1) colW / 2 else 0)) % texSize
        val isMortar = (y % rowH) < 2 || (offsetX % colW) < 2
        val grime = fbm(u * 9f, v * 9f, 751)
        if (isMortar) {
            val m = 0.16f + grime * 0.06f
            Sample(m, m * 0.98f, m * 0.94f, 0.22f, 0.92f)
        } else {
            val varTint = hash2(offsetX / colW, row, 769)
            val r = (0.28f + varTint * 0.14f - grime * 0.10f).coerceIn(0.10f, 0.48f)
            val g = (0.14f + varTint * 0.06f - grime * 0.06f).coerceIn(0.06f, 0.26f)
            val b = (0.11f + varTint * 0.05f - grime * 0.05f).coerceIn(0.05f, 0.22f)
            Sample(r, g, b, 0.72f + grime * 0.12f, 0.84f)
        }
    }

    fun createHospitalTile(): MaterialTextures = generateMaterial(normalStrength = 2.4f) { x, y ->
        val u = x / texSize.toFloat(); val v = y / texSize.toFloat()
        val step = max(6, texSize / 8)
        val isGrout = (x % step) < 2 || (y % step) < 2
        val dirt = fbm(u * 10f, v * 5f, 809)
        if (isGrout) {
            Sample(0.16f, 0.18f, 0.17f, 0.24f, 0.90f)
        } else {
            val base = (0.50f - dirt * 0.16f).coerceIn(0.20f, 0.56f)
            Sample(base * 0.86f, base * 0.98f, base * 0.94f, 0.76f, clamp01(0.28f + dirt * 0.40f))
        }
    }

    fun createRustedMetal(): MaterialTextures = generateMaterial(normalStrength = 2.6f) { x, y ->
        val u = x / texSize.toFloat(); val v = y / texSize.toFloat()
        val rib = 0.5f + 0.5f * sin(u * 6.2831853f * 10.0f)
        val wear = fbm(u * 8f, v * 8f, 163)
        val fine = fbm(u * 28f, v * 28f, 199)
        val rustMask = clamp01((wear - 0.48f) * 3.1f)
        val shade = 0.82f + rib * 0.18f
        val r = clamp01(lerp(0.17f + fine * 0.06f, 0.32f + fine * 0.14f, rustMask) * shade)
        val g = clamp01(lerp(0.21f + fine * 0.06f, 0.14f + fine * 0.06f, rustMask) * shade)
        val b = clamp01(lerp(0.23f + fine * 0.07f, 0.07f + fine * 0.03f, rustMask) * shade)
        Sample(r, g, b, clamp01(rib * 0.72f + fine * 0.28f), clamp01(lerp(0.42f, 0.90f, rustMask)))
    }

    // --- FIXED CLEAN SMOOTH WEAPON MATERIALS (NO MORE GLITTER/SPARKLING PIXELS!) ---
    fun createGunmetal(): MaterialTextures = generateMaterial(normalStrength = 0.65f) { x, y ->
        val u = x / texSize.toFloat(); val v = y / texSize.toFloat()
        // Smooth horizontal anodized brush grain + subtle edge wear scratches
        val brushed = fbm(u * 4f, v * 26f, 241)
        val wear = fbm(u * 7f, v * 7f, 257)
        val scratch = if (abs(fbm(u * 18f, v * 3f, 269) - 0.5f) < 0.012f) 0.06f else 0f
        val base = 0.13f + brushed * 0.04f + scratch + (wear - 0.5f) * 0.025f
        Sample(
            r = clamp01(base * 0.96f),
            g = clamp01(base * 0.99f),
            b = clamp01(base * 1.05f),
            height = clamp01(0.48f + brushed * 0.16f + scratch * 2f),
            rough = clamp01(0.40f + wear * 0.18f - scratch * 1.5f)
        )
    }

    fun createPolymer(): MaterialTextures = generateMaterial(normalStrength = 0.55f) { x, y ->
        val u = x / texSize.toFloat(); val v = y / texSize.toFloat()
        val grain = fbm(u * 16f, v * 16f, 701)
        val base = 0.085f + grain * 0.032f
        Sample(base, base * 0.99f, base * 0.97f, 0.48f + grain * 0.12f, 0.72f + grain * 0.12f)
    }

    fun createWood(): MaterialTextures = generateMaterial(normalStrength = 1.4f) { x, y ->
        val u = x / texSize.toFloat(); val v = y / texSize.toFloat()
        val grain = sin((u * 18f + fbm(u * 6f, v * 14f, 641) * 3.5f) * 3.1415f) * 0.5f + 0.5f
        val r = 0.28f + grain * 0.14f
        val g = 0.14f + grain * 0.07f
        val b = 0.06f + grain * 0.03f
        Sample(clamp01(r), clamp01(g), clamp01(b), 0.45f + grain * 0.25f, 0.62f + grain * 0.18f)
    }

    fun createSkin(): MaterialTextures = generateMaterial(normalStrength = 0.5f) { x, y ->
        val u = x / texSize.toFloat(); val v = y / texSize.toFloat()
        val pore = fbm(u * 14f, v * 14f, 677)
        val r = 0.52f + (pore - 0.5f) * 0.06f
        val g = 0.38f + (pore - 0.5f) * 0.05f
        val b = 0.30f + (pore - 0.5f) * 0.04f
        Sample(clamp01(r), clamp01(g), clamp01(b), 0.5f + pore * 0.08f, 0.68f)
    }

    fun createTacticalCloth(): MaterialTextures = generateMaterial(normalStrength = 1.8f) { x, y ->
        val u = x / texSize.toFloat(); val v = y / texSize.toFloat()
        // Realistic fabric folds & ripstop weave
        val folds = fbm(u * 5f, v * 11f, 311)
        val camo = fbm(u * 8f + 2.1f, v * 8f + 1.3f, 337)
        val weave = if ((x % 3 == 0) xor (y % 3 == 0)) 0.018f else -0.012f
        val shade = 0.78f + folds * 0.34f
        val base = when {
            camo > 0.56f -> 0.19f
            camo > 0.42f -> 0.14f
            else -> 0.10f
        } * shade
        Sample(clamp01(base + weave), clamp01(base * 1.03f + weave), clamp01(base * 0.96f + weave), clamp01(folds * 0.7f + 0.15f), 0.88f)
    }

    fun createTacticalGear(): MaterialTextures = generateMaterial(normalStrength = 1.9f) { x, y ->
        val u = x / texSize.toFloat(); val v = y / texSize.toFloat()
        val nylon = fbm(u * 18f, v * 18f, 359)
        val molle = if ((y % max(6, texSize / 10)) < 4) 0.82f else 1.0f
        val base = (0.17f + nylon * 0.04f) * molle
        Sample(clamp01(base * 1.04f), clamp01(base * 1.01f), clamp01(base * 0.92f), clamp01(0.55f * molle + nylon * 0.2f), 0.76f)
    }

    /**
     * Generates 3 distinct organic blood decal textures so splatters never repeat identically:
     * 0 = Ragged arterial pool with irregular creeping lobes
     * 1 = Directional high-velocity wall exit splatter with long streaks
     * 2 = Fine scattered arterial spray & micro-droplets
     */
    fun createBloodDecalVariant(variant: Int): Int {
        val sz = 256
        val rgba = ByteArray(sz * sz * 4)
        val seed = 881 + variant * 137

        for (y in 0 until sz) {
            val v = y / sz.toFloat()
            val dy = v - 0.5f
            for (x in 0 until sz) {
                val u = x / sz.toFloat()
                val dx = u - 0.5f
                val dist = sqrt(dx * dx + dy * dy)
                val angle = atan2(dy, dx)
                val noise = fbm(u * 7.5f, v * 7.5f, seed)
                val fine = fbm(u * 20f, v * 20f, seed + 29)

                var alpha = 0f
                var thickness = 0f

                when (variant) {
                    0 -> {
                        // Irregular creeping blood pool
                        val lobes = 0.075f * sin(angle * 5f + 0.4f) + 0.055f * cos(angle * 9f - 1.1f) + 0.03f * sin(angle * 15f)
                        val lim = 0.30f + lobes + (noise - 0.5f) * 0.18f
                        alpha = clamp01((lim - dist) * 16.0f)
                        thickness = clamp01((0.32f - dist) * 2.6f + noise * 0.4f) * alpha
                    }
                    1 -> {
                        // Directional exit-wound splatter stretched along X with drips
                        val stretchX = dx * 0.72f
                        val stretchY = dy * 1.35f
                        val d2 = sqrt(stretchX * stretchX + stretchY * stretchY)
                        val rays = 0.09f * sin(angle * 11f + 1.2f) + 0.06f * cos(angle * 19f)
                        val lim = 0.24f + rays + (noise - 0.5f) * 0.22f
                        alpha = clamp01((lim - d2) * 18.0f)
                        // Add scattered streak droplets
                        if (d2 in 0.22f..0.46f && fine > 0.64f) {
                            alpha = max(alpha, clamp01((fine - 0.64f) * 7.0f) * (1f - d2 * 1.8f))
                        }
                        thickness = clamp01((0.26f - d2) * 3.0f + fine * 0.3f) * alpha
                    }
                    else -> {
                        // Scattered mist & fine droplet spatter
                        val lim = 0.16f + (noise - 0.5f) * 0.18f
                        alpha = clamp01((lim - dist) * 15.0f)
                        if (dist < 0.46f && fine > 0.60f) {
                            alpha = max(alpha, clamp01((fine - 0.60f) * 6.5f) * smoothstep(0.47f, 0.15f, dist))
                        }
                        thickness = clamp01(0.45f * alpha + fine * 0.35f) * alpha
                    }
                }

                val o = (y * sz + x) * 4
                rgba[o] = toByte(thickness)
                rgba[o + 1] = toByte(thickness * 0.15f)
                rgba[o + 2] = toByte(thickness * 0.15f)
                rgba[o + 3] = toByte(alpha)
            }
        }
        return uploadRgba(rgba, sz, clamp = true)
    }

    /**
     * Generates a soft wispy organic cloud/droplet texture for particles (eliminates round white bubbles!).
     */
    fun createWispyParticleTexture(): Int {
        val sz = 64
        val rgba = ByteArray(sz * sz * 4)
        for (y in 0 until sz) {
            val v = y / sz.toFloat()
            val dy = v - 0.5f
            for (x in 0 until sz) {
                val u = x / sz.toFloat()
                val dx = u - 0.5f
                val dist = sqrt(dx * dx + dy * dy)
                val wisp = fbm(u * 5.5f, v * 5.5f, 991)
                val radial = smoothstep(0.50f, 0.08f, dist)
                val alpha = clamp01(radial * (0.45f + wisp * 0.85f) - 0.12f)
                val o = (y * sz + x) * 4
                rgba[o] = 255.toByte(); rgba[o + 1] = 255.toByte(); rgba[o + 2] = 255.toByte()
                rgba[o + 3] = toByte(alpha)
            }
        }
        return uploadRgba(rgba, sz, clamp = true)
    }

    private data class Sample(val r: Float, val g: Float, val b: Float, val height: Float, val rough: Float)

    private fun generateMaterial(normalStrength: Float, sampler: (Int, Int) -> Sample): MaterialTextures {
        val sz = texSize
        val count = sz * sz
        val albedoBytes = ByteArray(count * 4)
        val roughBytes = ByteArray(count * 4)
        val heights = FloatArray(count)

        for (y in 0 until sz) {
            for (x in 0 until sz) {
                val idx = y * sz + x
                val s = sampler(x, y)
                heights[idx] = s.height
                val o = idx * 4
                albedoBytes[o] = toByte(s.r); albedoBytes[o + 1] = toByte(s.g); albedoBytes[o + 2] = toByte(s.b); albedoBytes[o + 3] = 255.toByte()
                val rb = toByte(s.rough)
                roughBytes[o] = rb; roughBytes[o + 1] = rb; roughBytes[o + 2] = rb; roughBytes[o + 3] = 255.toByte()
            }
        }

        val normalBytes = ByteArray(count * 4)
        for (y in 0 until sz) {
            val ym = (y - 1 + sz) % sz
            val yp = (y + 1) % sz
            for (x in 0 until sz) {
                val xm = (x - 1 + sz) % sz
                val xp = (x + 1) % sz
                val dx = (heights[ym * sz + xp] + 2f * heights[y * sz + xp] + heights[yp * sz + xp]) -
                    (heights[ym * sz + xm] + 2f * heights[y * sz + xm] + heights[yp * sz + xm])
                val dy = (heights[yp * sz + xm] + 2f * heights[yp * sz + x] + heights[yp * sz + xp]) -
                    (heights[ym * sz + xm] + 2f * heights[ym * sz + x] + heights[ym * sz + xp])
                var nx = -dx * normalStrength; var ny = -dy * normalStrength; var nz = 1.0f
                val invLen = 1.0f / sqrt(nx * nx + ny * ny + nz * nz)
                nx *= invLen; ny *= invLen; nz *= invLen
                val o = (y * sz + x) * 4
                normalBytes[o] = toByte(nx * 0.5f + 0.5f)
                normalBytes[o + 1] = toByte(ny * 0.5f + 0.5f)
                normalBytes[o + 2] = toByte(nz * 0.5f + 0.5f)
                normalBytes[o + 3] = 255.toByte()
            }
        }

        return MaterialTextures(
            albedoTex = uploadRgba(albedoBytes, sz, clamp = false),
            normalTex = uploadRgba(normalBytes, sz, clamp = false),
            roughTex = uploadRgba(roughBytes, sz, clamp = false)
        )
    }

    private fun uploadRgba(rgba: ByteArray, sz: Int, clamp: Boolean): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val texId = ids[0]
        val wrap = if (clamp) GLES30.GL_CLAMP_TO_EDGE else GLES30.GL_REPEAT
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrap)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrap)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        val buf = ByteBuffer.allocateDirect(rgba.size)
        buf.put(rgba); buf.position(0)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, sz, sz, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buf)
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
        val ix = floor(x).toInt(); val iy = floor(y).toInt()
        val fx = x - ix; val fy = y - iy
        val sx = fx * fx * (3f - 2f * fx); val sy = fy * fy * (3f - 2f * fy)
        val nx0 = lerp(hash2(ix, iy, seed), hash2(ix + 1, iy, seed), sx)
        val nx1 = lerp(hash2(ix, iy + 1, seed), hash2(ix + 1, iy + 1, seed), sx)
        return lerp(nx0, nx1, sy)
    }

    private fun fbm(x: Float, y: Float, seed: Int): Float {
        var sum = 0f; var amp = 0.5f; var freq = 1f
        for (i in 0 until 4) {
            sum += valueNoise(x * freq, y * freq, seed + i * 19) * amp
            freq *= 2.02f; amp *= 0.5f
        }
        return sum
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = clamp01((x - edge0) / (edge1 - edge0))
        return t * t * (3f - 2f * t)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
    private fun clamp01(v: Float): Float = max(0f, min(1f, v))
    private fun toByte(v: Float): Byte = (clamp01(v) * 255f).toInt().toByte()
}
