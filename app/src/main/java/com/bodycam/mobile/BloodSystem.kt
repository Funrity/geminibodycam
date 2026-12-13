package com.bodycam.mobile

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

enum class ParticleKind { BLOOD_DROP, BLOOD_MIST, SPARK }

class VfxParticle(
    var x: Float = 0f, var y: Float = 0f, var z: Float = 0f,
    var vx: Float = 0f, var vy: Float = 0f, var vz: Float = 0f,
    var r: Float = 0.4f, var g: Float = 0.02f, var b: Float = 0.02f, var a: Float = 1f,
    var size: Float = 0.06f,
    var life: Float = 0f,
    var maxLife: Float = 1f,
    var kind: ParticleKind = ParticleKind.BLOOD_DROP,
    var leavesDecal: Boolean = false
)

class BloodDecal(
    val x: Float, val y: Float, val z: Float,
    val nx: Float, val ny: Float, val nz: Float,
    val rotation: Float,
    var currentRadius: Float,
    val targetRadius: Float,
    val growRate: Float,
    var age: Float = 0f,
    val isPool: Boolean = false
)

class BrassCasing(
    var x: Float, var y: Float, var z: Float,
    var vx: Float, var vy: Float, var vz: Float,
    var yaw: Float, var pitch: Float,
    var vYaw: Float, var vPitch: Float,
    var life: Float = 3.2f,
    var clinked: Boolean = false
)

class BloodSystem {

    companion object {
        private const val MAX_PARTICLES = 420
        private const val MAX_DECALS = 150
        private const val MAX_CASINGS = 28
    }

    private val particles = Array(MAX_PARTICLES) { VfxParticle() }
    private var nextParticleIdx = 0

    val decals = ArrayList<BloodDecal>(MAX_DECALS)
    val casings = ArrayList<BrassCasing>(MAX_CASINGS)

    // GPU buffers for particles & decals
    private var particleVao = 0
    private var particleVbo = 0
    private val particleFloats = FloatArray(MAX_PARTICLES * 8) // pos(3), color(4), size(1)
    private val particleByteBuf: ByteBuffer = ByteBuffer.allocateDirect(MAX_PARTICLES * 8 * 4)
        .order(ByteOrder.nativeOrder())

    private var decalVao = 0
    private var decalVbo = 0
    private var bloodSplatterTex = 0
    private val decalModel = FloatArray(16)

    // Rain streak pool for Night Courtyard
    private val rainX = FloatArray(140)
    private val rainY = FloatArray(140)
    private val rainZ = FloatArray(140)
    private var rainInit = false

    fun initGL() {
        bloodSplatterTex = ProceduralTextures.createBloodSplatterTexture()

        // Dynamic particle VBO
        val pVaos = IntArray(1); val pVbos = IntArray(1)
        GLES30.glGenVertexArrays(1, pVaos, 0)
        GLES30.glGenBuffers(1, pVbos, 0)
        particleVao = pVaos[0]; particleVbo = pVbos[0]

        GLES30.glBindVertexArray(particleVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, particleVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, MAX_PARTICLES * 8 * 4, null, GLES30.GL_DYNAMIC_DRAW)
        val pStride = 8 * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, pStride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, pStride, 3 * 4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, pStride, 7 * 4)
        GLES30.glBindVertexArray(0)

        // Unit blood decal quad lying in local XZ plane with normal +Y
        val quad = floatArrayOf(
            -1f, 0f, -1f,  0f, 1f, 0f,  0f, 0f,
             1f, 0f, -1f,  0f, 1f, 0f,  1f, 0f,
             1f, 0f,  1f,  0f, 1f, 0f,  1f, 1f,
            -1f, 0f, -1f,  0f, 1f, 0f,  0f, 0f,
             1f, 0f,  1f,  0f, 1f, 0f,  1f, 1f,
            -1f, 0f,  1f,  0f, 1f, 0f,  0f, 1f
        )
        val dVaos = IntArray(1); val dVbos = IntArray(1)
        GLES30.glGenVertexArrays(1, dVaos, 0)
        GLES30.glGenBuffers(1, dVbos, 0)
        decalVao = dVaos[0]; decalVbo = dVbos[0]

        GLES30.glBindVertexArray(decalVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, decalVbo)
        val qBuf = ByteBuffer.allocateDirect(quad.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        qBuf.put(quad); qBuf.position(0)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * 4, qBuf, GLES30.GL_STATIC_DRAW)

        val dStride = 8 * 4
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, dStride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, dStride, 3 * 4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, dStride, 6 * 4)
        GLES30.glBindVertexArray(0)
    }

    fun clearAll() {
        for (p in particles) p.life = 0f
        decals.clear()
        casings.clear()
    }

    private fun allocParticle(): VfxParticle {
        val p = particles[nextParticleIdx]
        nextParticleIdx = (nextParticleIdx + 1) % MAX_PARTICLES
        return p
    }

    /**
     * Spawns realistic arterial blood spray, fine red mist, and instant exit-wound wall splatter behind target.
     */
    fun spawnBloodBurst(
        hx: Float, hy: Float, hz: Float,
        bulletDx: Float, bulletDy: Float, bulletDz: Float,
        isHeadshot: Boolean,
        colliders: List<AABB>
    ) {
        val dropCount = if (isHeadshot) 34 else 20
        val mistCount = if (isHeadshot) 12 else 6

        // Arterial droplets flying mostly through exit wound + slight back-spatter
        for (i in 0 until dropCount) {
            val p = allocParticle()
            val forward = i < (dropCount * 3 / 4)
            val dirSign = if (forward) 1f else -0.45f
            val speed = (if (isHeadshot) 3.8f else 2.6f) * (0.45f + Random.nextFloat() * 0.95f)
            val spread = if (isHeadshot) 0.58f else 0.44f

            p.x = hx + (Random.nextFloat() - 0.5f) * 0.08f
            p.y = hy + (Random.nextFloat() - 0.5f) * 0.08f
            p.z = hz + (Random.nextFloat() - 0.5f) * 0.08f
            p.vx = (bulletDx * dirSign + (Random.nextFloat() - 0.5f) * spread) * speed
            p.vy = (bulletDy * dirSign + 0.18f + Random.nextFloat() * 0.55f) * speed
            p.vz = (bulletDz * dirSign + (Random.nextFloat() - 0.5f) * spread) * speed

            // Dark realistic crimson arterial tone (never neon red!)
            val shade = 0.72f + Random.nextFloat() * 0.35f
            p.r = 0.28f * shade
            p.g = 0.012f * shade
            p.b = 0.014f * shade
            p.a = 0.94f
            p.size = (if (isHeadshot) 0.048f else 0.038f) * (0.65f + Random.nextFloat() * 0.85f)
            p.maxLife = 0.65f + Random.nextFloat() * 0.65f
            p.life = p.maxLife
            p.kind = ParticleKind.BLOOD_DROP
            p.leavesDecal = (i % 3 == 0)
        }

        // Fine pink/crimson vaporized arterial mist puff
        for (i in 0 until mistCount) {
            val p = allocParticle()
            p.x = hx + (Random.nextFloat() - 0.5f) * 0.12f
            p.y = hy + (Random.nextFloat() - 0.5f) * 0.12f
            p.z = hz + (Random.nextFloat() - 0.5f) * 0.12f
            p.vx = (bulletDx * 0.7f + (Random.nextFloat() - 0.5f) * 0.6f) * 1.1f
            p.vy = 0.25f + Random.nextFloat() * 0.5f
            p.vz = (bulletDz * 0.7f + (Random.nextFloat() - 0.5f) * 0.6f) * 1.1f
            p.r = 0.24f
            p.g = 0.018f
            p.b = 0.020f
            p.a = 0.52f
            p.size = if (isHeadshot) 0.19f else 0.13f
            p.maxLife = 0.42f + Random.nextFloat() * 0.25f
            p.life = p.maxLife
            p.kind = ParticleKind.BLOOD_MIST
            p.leavesDecal = false
        }

        // Instant high-velocity exit-wound blood splatter on any wall/pillar within 3.6m behind enemy!
        var bestHit: AABB.RayHit? = null
        var bestDist = 3.6f
        for (c in colliders) {
            val hit = c.rayIntersectWithNormal(hx, hy, hz, bulletDx, bulletDy, bulletDz, bestDist)
            if (hit != null && hit.dist < bestDist) {
                bestDist = hit.dist
                bestHit = hit
            }
        }
        bestHit?.let { h ->
            val sx = hx + bulletDx * h.dist
            val sy = hy + bulletDy * h.dist
            val sz = hz + bulletDz * h.dist
            val r = (if (isHeadshot) 0.68f else 0.46f) * (0.85f + Random.nextFloat() * 0.35f)
            addDecal(sx, sy, sz, h.nx, h.ny, h.nz, startR = r * 0.7f, targetR = r, growRate = 1.6f, isPool = false)
        }
    }

    /**
     * Spawns a glossy expanding arterial blood pool beneath a fallen ragdoll on the floor.
     */
    fun spawnBloodPool(x: Float, z: Float, isHeadshot: Boolean) {
        val targetR = (if (isHeadshot) 0.92f else 0.72f) * (0.85f + Random.nextFloat() * 0.3f)
        addDecal(
            x = x + (Random.nextFloat() - 0.5f) * 0.12f,
            y = 0.0f,
            z = z + (Random.nextFloat() - 0.5f) * 0.12f,
            nx = 0f, ny = 1f, nz = 0f,
            startR = 0.14f,
            targetR = targetR,
            growRate = 0.14f,
            isPool = true
        )
    }

    /**
     * Spawns concrete dust & bright ricochet sparks when bullets strike walls or metal crates.
     */
    fun spawnWallSparks(hx: Float, hy: Float, hz: Float, nx: Float, ny: Float, nz: Float) {
        for (i in 0 until 12) {
            val p = allocParticle()
            val isHotSpark = i < 6
            val spd = if (isHotSpark) (2.8f + Random.nextFloat() * 3.5f) else (0.9f + Random.nextFloat() * 1.4f)
            p.x = hx + nx * 0.02f
            p.y = hy + ny * 0.02f
            p.z = hz + nz * 0.02f
            p.vx = (nx + (Random.nextFloat() - 0.5f) * 0.9f) * spd
            p.vy = (ny + 0.25f + Random.nextFloat() * 0.6f) * spd
            p.vz = (nz + (Random.nextFloat() - 0.5f) * 0.9f) * spd
            if (isHotSpark) {
                p.r = 1.0f; p.g = 0.74f; p.b = 0.28f; p.a = 0.95f
                p.size = 0.024f
                p.maxLife = 0.24f + Random.nextFloat() * 0.18f
            } else {
                p.r = 0.45f; p.g = 0.44f; p.b = 0.42f; p.a = 0.48f
                p.size = 0.11f
                p.maxLife = 0.45f + Random.nextFloat() * 0.30f
            }
            p.life = p.maxLife
            p.kind = ParticleKind.SPARK
            p.leavesDecal = false
        }
    }

    /**
     * Ejects a 3D brass shell casing from the weapon's ejection port.
     */
    fun spawnBrassCasing(
        ex: Float, ey: Float, ez: Float,
        rightX: Float, rightZ: Float,
        fwdX: Float, fwdZ: Float,
        yaw: Float
    ) {
        if (casings.size >= MAX_CASINGS) casings.removeAt(0)
        val spd = 1.9f + Random.nextFloat() * 0.7f
        casings.add(
            BrassCasing(
                x = ex, y = ey, z = ez,
                vx = rightX * spd - fwdX * 0.35f + (Random.nextFloat() - 0.5f) * 0.4f,
                vy = 1.15f + Random.nextFloat() * 0.55f,
                vz = rightZ * spd - fwdZ * 0.35f + (Random.nextFloat() - 0.5f) * 0.4f,
                yaw = yaw,
                pitch = Random.nextFloat() * 3.14f,
                vYaw = 10f + Random.nextFloat() * 14f,
                vPitch = 14f + Random.nextFloat() * 16f
            )
        )
    }

    private fun addDecal(
        x: Float, y: Float, z: Float,
        nx: Float, ny: Float, nz: Float,
        startR: Float, targetR: Float, growRate: Float,
        isPool: Boolean
    ) {
        if (decals.size >= MAX_DECALS) {
            // Prefer removing oldest non-pool splatter first
            val idx = decals.indexOfFirst { !it.isPool }.let { if (it >= 0) it else 0 }
            decals.removeAt(idx)
        }
        // Slight layered height offset avoids Z-fighting between overlapping decals & floor
        val offset = 0.008f + (decals.size % 12) * 0.0007f
        decals.add(
            BloodDecal(
                x = x + nx * offset,
                y = y + ny * offset,
                z = z + nz * offset,
                nx = nx, ny = ny, nz = nz,
                rotation = Random.nextFloat() * (2f * PI.toFloat()),
                currentRadius = startR,
                targetRadius = targetR,
                growRate = growRate,
                age = 0f,
                isPool = isPool
            )
        )
    }

    fun update(
        dt: Float,
        colliders: List<AABB>,
        onCasingBounce: () -> Unit
    ) {
        // 1. Update blood & spark particles
        for (p in particles) {
            if (p.life <= 0f) continue
            p.life -= dt
            if (p.life <= 0f) continue

            val prevX = p.x; val prevY = p.y; val prevZ = p.z
            when (p.kind) {
                ParticleKind.BLOOD_DROP -> {
                    p.vy -= 11.2f * dt
                    p.vx *= (1f - 0.8f * dt)
                    p.vz *= (1f - 0.8f * dt)
                }
                ParticleKind.BLOOD_MIST -> {
                    p.vy -= 1.2f * dt
                    p.vx *= (1f - 3.6f * dt)
                    p.vz *= (1f - 3.6f * dt)
                    p.size += dt * 0.16f
                }
                ParticleKind.SPARK -> {
                    p.vy -= 9.5f * dt
                    p.vx *= (1f - 2.2f * dt)
                    p.vz *= (1f - 2.2f * dt)
                }
            }

            p.x += p.vx * dt
            p.y += p.vy * dt
            p.z += p.vz * dt

            // Floor splatter impact
            if (p.y <= 0.01f) {
                if (p.kind == ParticleKind.BLOOD_DROP && p.leavesDecal) {
                    val r = 0.14f + Random.nextFloat() * 0.20f
                    addDecal(p.x, 0f, p.z, 0f, 1f, 0f, r * 0.8f, r, 1.5f, isPool = false)
                }
                p.life = 0f
                continue
            }

            // Wall splatter impact for blood droplets
            if (p.kind == ParticleKind.BLOOD_DROP && p.leavesDecal) {
                val dx = p.x - prevX; val dy = p.y - prevY; val dz = p.z - prevZ
                val segLen = sqrt(dx * dx + dy * dy + dz * dz)
                if (segLen > 0.001f) {
                    for (c in colliders) {
                        val hit = c.rayIntersectWithNormal(prevX, prevY, prevZ, dx / segLen, dy / segLen, dz / segLen, segLen)
                        if (hit != null) {
                            val r = 0.15f + Random.nextFloat() * 0.18f
                            addDecal(
                                prevX + dx / segLen * hit.dist,
                                prevY + dy / segLen * hit.dist,
                                prevZ + dz / segLen * hit.dist,
                                hit.nx, hit.ny, hit.nz,
                                r * 0.8f, r, 1.5f, isPool = false
                            )
                            p.life = 0f
                            break
                        }
                    }
                }
            }
        }

        // 2. Smoothly grow blood pools & age splatters
        for (d in decals) {
            d.age += dt
            if (d.currentRadius < d.targetRadius) {
                d.currentRadius = min(d.targetRadius, d.currentRadius + d.growRate * dt)
            }
        }

        // 3. Update ejecting brass shell casings
        val cIter = casings.iterator()
        while (cIter.hasNext()) {
            val c = cIter.next()
            c.life -= dt
            if (c.life <= 0f) {
                cIter.remove()
                continue
            }
            c.vy -= 12.0f * dt
            c.x += c.vx * dt
            c.y += c.vy * dt
            c.z += c.vz * dt
            c.yaw += c.vYaw * dt
            c.pitch += c.vPitch * dt

            if (c.y < 0.015f) {
                c.y = 0.015f
                if (!c.clinked) {
                    c.clinked = true
                    onCasingBounce()
                }
                if (abs(c.vy) > 0.45f) {
                    c.vy = -c.vy * 0.36f
                    c.vx *= 0.65f
                    c.vz *= 0.65f
                    c.vYaw *= 0.6f
                    c.vPitch *= 0.6f
                } else {
                    c.vy = 0f
                    c.vx *= 0.80f
                    c.vz *= 0.80f
                    c.vYaw *= 0.7f
                    c.vPitch = 0f
                }
            }
        }
    }

    fun renderDecals(
        decalProgram: Int,
        viewProj: FloatArray,
        camX: Float, camY: Float, camZ: Float,
        flashPosX: Float, flashPosY: Float, flashPosZ: Float,
        flashDirX: Float, flashDirY: Float, flashDirZ: Float,
        flashEnabled: Boolean,
        fogColor: FloatArray,
        fogDensity: Float
    ) {
        if (decals.isEmpty()) return

        GLES30.glUseProgram(decalProgram)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloodSplatterTex)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(decalProgram, "uBloodTex"), 0)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(decalProgram, "uViewProj"), 1, false, viewProj, 0)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(decalProgram, "uCamPos"), camX, camY, camZ)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(decalProgram, "uFlashPos"), flashPosX, flashPosY, flashPosZ)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(decalProgram, "uFlashDir"), flashDirX, flashDirY, flashDirZ)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(decalProgram, "uFlashEnabled"), if (flashEnabled) 1f else 0f)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(decalProgram, "uFogColor"), fogColor[0], fogColor[1], fogColor[2])
        GLES30.glUniform1f(GLES30.glGetUniformLocation(decalProgram, "uFogDensity"), fogDensity)

        val locModel = GLES30.glGetUniformLocation(decalProgram, "uModel")
        val locWet = GLES30.glGetUniformLocation(decalProgram, "uWetness")
        val locOpacity = GLES30.glGetUniformLocation(decalProgram, "uOpacity")

        GLES30.glBindVertexArray(decalVao)

        for (d in decals) {
            buildDecalMatrix(decalModel, d)
            GLES30.glUniformMatrix4fv(locModel, 1, false, decalModel, 0)
            // Fresh blood gleams wetly, slowly coagulating slightly over ~35s
            val wet = (1.0f - (d.age / 45f)).coerceIn(0.35f, 1.0f)
            GLES30.glUniform1f(locWet, if (d.isPool) max(0.65f, wet) else wet)
            GLES30.glUniform1f(locOpacity, if (d.isPool) 0.94f else 0.88f)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
        }

        GLES30.glBindVertexArray(0)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun buildDecalMatrix(out: FloatArray, d: BloodDecal) {
        // Local +Y maps to surface normal (nx, ny, nz)
        val nyx = d.nx; val nyy = d.ny; val nyz = d.nz
        val refX = if (abs(nyy) < 0.9f) 0f else 1f
        val refY = if (abs(nyy) < 0.9f) 1f else 0f
        val refZ = 0f

        var tx = refY * nyz - refZ * nyy
        var ty = refZ * nyx - refX * nyz
        var tz = refX * nyy - refY * nyx
        val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-5f)
        tx /= tLen; ty /= tLen; tz /= tLen

        val bx = nyy * tz - nyz * ty
        val by = nyz * tx - nyx * tz
        val bz = nyx * ty - nyy * tx

        val c = cos(d.rotation)
        val s = sin(d.rotation)
        val rx = (tx * c + bx * s) * d.currentRadius
        val ry = (ty * c + by * s) * d.currentRadius
        val rz = (tz * c + bz * s) * d.currentRadius

        val fx = (-tx * s + bx * c) * d.currentRadius
        val fy = (-ty * s + by * c) * d.currentRadius
        val fz = (-tz * s + bz * c) * d.currentRadius

        out[0] = rx; out[1] = ry; out[2] = rz; out[3] = 0f
        out[4] = nyx; out[5] = nyy; out[6] = nyz; out[7] = 0f
        out[8] = fx; out[9] = fy; out[10] = fz; out[11] = 0f
        out[12] = d.x; out[13] = d.y; out[14] = d.z; out[15] = 1f
    }

    fun renderParticles(
        particleProgram: Int,
        viewProj: FloatArray,
        camX: Float, camY: Float, camZ: Float
    ) {
        var count = 0
        for (p in particles) {
            if (p.life <= 0f) continue
            val t = (p.life / p.maxLife).coerceIn(0f, 1f)
            val o = count * 8
            particleFloats[o] = p.x
            particleFloats[o + 1] = p.y
            particleFloats[o + 2] = p.z
            particleFloats[o + 3] = p.r
            particleFloats[o + 4] = p.g
            particleFloats[o + 5] = p.b
            particleFloats[o + 6] = p.a * t
            particleFloats[o + 7] = p.size
            count++
        }
        if (count == 0) return

        GLES30.glUseProgram(particleProgram)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)

        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(particleProgram, "uViewProj"), 1, false, viewProj, 0)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(particleProgram, "uCamPos"), camX, camY, camZ)

        val fBuf = particleByteBuf.asFloatBuffer()
        fBuf.position(0)
        fBuf.put(particleFloats, 0, count * 8)
        fBuf.position(0)

        GLES30.glBindVertexArray(particleVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, particleVbo)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, count * 8 * 4, fBuf)
        GLES30.glDrawArrays(GLES30.GL_POINTS, 0, count)
        GLES30.glBindVertexArray(0)

        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    /**
     * Renders atmospheric falling night rain streaks around the camera on the Night Courtyard map.
     */
    fun updateAndRenderRain(
        dt: Float,
        unlitProgram: Int,
        lineVao: Int,
        lineVbo: Int,
        camX: Float, camY: Float, camZ: Float
    ) {
        if (!rainInit) {
            rainInit = true
            for (i in rainX.indices) {
                rainX[i] = camX + (Random.nextFloat() - 0.5f) * 20f
                rainY[i] = Random.nextFloat() * 7.0f
                rainZ[i] = camZ + (Random.nextFloat() - 0.5f) * 20f
            }
        }
        GLES30.glUniform4f(GLES30.glGetUniformLocation(unlitProgram, "uColor"), 0.58f, 0.66f, 0.78f, 0.24f)
        val seg = FloatArray(6)
        val buf = ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder()).asFloatBuffer()

        GLES30.glBindVertexArray(lineVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, lineVbo)
        GLES30.glLineWidth(1.5f)

        for (i in rainX.indices) {
            rainY[i] -= 13.5f * dt
            rainX[i] -= 1.4f * dt
            if (rainY[i] < 0f || abs(rainX[i] - camX) > 11f || abs(rainZ[i] - camZ) > 11f) {
                rainX[i] = camX + (Random.nextFloat() - 0.5f) * 20f
                rainY[i] = camY + 3.5f + Random.nextFloat() * 3.5f
                rainZ[i] = camZ + (Random.nextFloat() - 0.5f) * 20f
            }
            seg[0] = rainX[i]; seg[1] = rainY[i]; seg[2] = rainZ[i]
            seg[3] = rainX[i] + 0.04f; seg[4] = rainY[i] + 0.36f; seg[5] = rainZ[i]
            buf.position(0); buf.put(seg); buf.position(0)
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, 24, buf)
            GLES30.glDrawArrays(GLES30.GL_LINES, 0, 2)
        }
    }
}
