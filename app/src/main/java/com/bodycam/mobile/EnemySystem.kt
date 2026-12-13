package com.bodycam.mobile

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

data class EnemyActor(
    var x: Float,
    var z: Float,
    var yaw: Float,
    var hp: Int = 100,
    var alive: Boolean = true,
    var fallProgress: Float = 0f,
    var fireCooldown: Float = 1.6f,
    var alertTimer: Float = 0f,
    var strafeDir: Float = 1f,
    var strafeTimer: Float = 2.0f,
    var muzzleFlashTimer: Float = 0f,
    var hitFlashTimer: Float = 0f
)

data class EnemyMeshes(
    val bodyMesh: MeshBuffer,
    val visorMesh: MeshBuffer
)

class EnemySystem {

    val enemies = mutableListOf<EnemyActor>()
    var waveNumber: Int = 1
        private set

    fun buildEnemyMeshes(): EnemyMeshes {
        val acc = MeshAccumulator()
        val visor = MeshAccumulator()

        acc.addBox(-0.20f, 0.00f, -0.10f, -0.04f, 0.86f, 0.10f, 2.5f)
        acc.addBox(0.04f, 0.00f, -0.10f, 0.20f, 0.86f, 0.10f, 2.5f)
        acc.addBox(-0.24f, 0.86f, -0.15f, 0.24f, 1.48f, 0.15f, 2.5f)
        acc.addBox(-0.34f, 1.08f, -0.08f, -0.22f, 1.44f, 0.36f, 2.5f)
        acc.addBox(0.22f, 1.08f, -0.08f, 0.34f, 1.44f, 0.36f, 2.5f)
        acc.addBox(-0.04f, 1.18f, 0.16f, 0.04f, 1.28f, 0.72f, 3.0f)
        acc.addBox(-0.13f, 1.50f, -0.13f, 0.13f, 1.78f, 0.13f, 2.5f)

        visor.addBox(-0.09f, 1.60f, 0.13f, 0.09f, 1.66f, 0.15f, 1.0f)

        return EnemyMeshes(acc.build(), visor.build())
    }

    fun spawnWave(wave: Int) {
        waveNumber = wave
        enemies.clear()
        val spawns = listOf(
            -12.5f to -4.8f,
            -6.2f to -11.5f,
            1.8f to -9.5f,
            9.5f to -4.5f,
            13.2f to 2.5f,
            -4.5f to 1.8f,
            6.5f to -12.5f,
            -12.8f to 2.2f
        )
        val count = minOf(spawns.size, 5 + wave)
        for (i in 0 until count) {
            val (sx, sz) = spawns[i]
            enemies.add(
                EnemyActor(
                    x = sx,
                    z = sz,
                    yaw = Random.nextFloat() * 6.283f,
                    hp = 100,
                    fireCooldown = 1.1f + Random.nextFloat() * 1.4f,
                    strafeDir = if (i % 2 == 0) 1f else -1f
                )
            )
        }
    }

    fun aliveCount(): Int = enemies.count { it.alive }

    fun alertAllNear(px: Float, pz: Float, radius: Float) {
        for (e in enemies) {
            if (!e.alive) continue
            val dx = px - e.x
            val dz = pz - e.z
            if (dx * dx + dz * dz < radius * radius) {
                e.alertTimer = 8.0f
            }
        }
    }

    fun raycastEnemies(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        maxDist: Float
    ): Triple<Int, Boolean, Float>? {
        var bestIdx = -1
        var bestDist = maxDist
        var bestHead = false

        for (i in enemies.indices) {
            val e = enemies[i]
            if (!e.alive) continue

            val headBox = AABB(e.x - 0.18f, 1.48f, e.z - 0.18f, e.x + 0.18f, 1.84f, e.z + 0.18f)
            val headHit = headBox.rayIntersect(ox, oy, oz, dx, dy, dz, bestDist)
            if (headHit != null && headHit < bestDist) {
                bestDist = headHit
                bestIdx = i
                bestHead = true
                continue
            }

            val bodyBox = AABB(e.x - 0.30f, 0.0f, e.z - 0.30f, e.x + 0.30f, 1.48f, e.z + 0.30f)
            val bodyHit = bodyBox.rayIntersect(ox, oy, oz, dx, dy, dz, bestDist)
            if (bodyHit != null && bodyHit < bestDist) {
                bestDist = bodyHit
                bestIdx = i
                bestHead = false
            }
        }

        return if (bestIdx >= 0) Triple(bestIdx, bestHead, bestDist) else null
    }

    fun applyDamage(index: Int, headshot: Boolean): Boolean {
        val e = enemies.getOrNull(index) ?: return false
        if (!e.alive) return false
        e.hp -= if (headshot) 100 else 45
        e.hitFlashTimer = 0.15f
        e.alertTimer = 10.0f
        if (e.hp <= 0) {
            e.alive = false
            return true
        }
        return false
    }

    fun update(
        dt: Float,
        playerX: Float,
        playerY: Float,
        playerZ: Float,
        colliders: List<AABB>,
        onEnemyFired: (ex: Float, ey: Float, ez: Float, hitPlayer: Boolean) -> Unit
    ) {
        for (e in enemies) {
            if (e.muzzleFlashTimer > 0f) e.muzzleFlashTimer = maxOf(0f, e.muzzleFlashTimer - dt)
            if (e.hitFlashTimer > 0f) e.hitFlashTimer = maxOf(0f, e.hitFlashTimer - dt)

            if (!e.alive) {
                if (e.fallProgress < 1f) {
                    e.fallProgress = minOf(1f, e.fallProgress + dt * 3.4f)
                }
                continue
            }

            val toPx = playerX - e.x
            val toPz = playerZ - e.z
            val dist = sqrt(toPx * toPx + toPz * toPz)
            if (dist < 0.001f) continue

            val dirX = toPx / dist
            val dirZ = toPz / dist
            val eyeY = 1.55f
            val dy = (playerY - eyeY) / dist

            val hasLOS = dist < 24.0f && !isBlocked(e.x, eyeY, e.z, dirX, dy, dirZ, dist - 0.5f, colliders)

            if (hasLOS) {
                e.alertTimer = 6.0f
            } else if (e.alertTimer > 0f) {
                e.alertTimer -= dt
            }

            if (e.alertTimer > 0f) {
                val targetYaw = atan2(toPx, toPz)
                var diff = targetYaw - e.yaw
                while (diff > Math.PI) diff -= (2.0 * Math.PI).toFloat()
                while (diff < -Math.PI) diff += (2.0 * Math.PI).toFloat()
                e.yaw += diff * minOf(1f, dt * 6.0f)

                e.strafeTimer -= dt
                if (e.strafeTimer <= 0f) {
                    e.strafeTimer = 1.6f + Random.nextFloat() * 1.8f
                    e.strafeDir = -e.strafeDir
                }

                val moveSpeed = if (hasLOS) 1.15f else 1.85f
                val mx = if (hasLOS) -dirZ * e.strafeDir * moveSpeed else dirX * moveSpeed
                val mz = if (hasLOS) dirX * e.strafeDir * moveSpeed else dirZ * moveSpeed

                val nextX = e.x + mx * dt
                val nextZ = e.z + mz * dt
                if (!collidesPoint(nextX, e.z, 0.42f, colliders)) e.x = nextX
                if (!collidesPoint(e.x, nextZ, 0.42f, colliders)) e.z = nextZ

                if (hasLOS) {
                    e.fireCooldown -= dt
                    if (e.fireCooldown <= 0f) {
                        e.fireCooldown = 0.85f + Random.nextFloat() * 1.05f
                        e.muzzleFlashTimer = 0.08f
                        val hitChance = (0.34f - dist * 0.012f).coerceIn(0.08f, 0.32f)
                        val didHit = Random.nextFloat() < hitChance
                        val gunX = e.x + sin(e.yaw) * 0.65f
                        val gunZ = e.z + cos(e.yaw) * 0.65f
                        onEnemyFired(gunX, 1.28f, gunZ, didHit)
                    }
                }
            }
        }
    }

    private fun isBlocked(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        dist: Float,
        colliders: List<AABB>
    ): Boolean {
        for (c in colliders) {
            if (c.rayIntersect(ox, oy, oz, dx, dy, dz, dist) != null) return true
        }
        return false
    }

    private fun collidesPoint(x: Float, z: Float, r: Float, colliders: List<AABB>): Boolean {
        for (c in colliders) {
            if (c.maxY < 0.2f || c.minY > 1.75f) continue
            if (x + r > c.minX && x - r < c.maxX && z + r > c.minZ && z - r < c.maxZ) {
                return true
            }
        }
        return false
    }
}
