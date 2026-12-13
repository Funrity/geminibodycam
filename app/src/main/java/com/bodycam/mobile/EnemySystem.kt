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
    var hitFlashTimer: Float = 0f,
    var walkPhase: Float = 0f,
    var walkAmount: Float = 0f
)

data class EnemyMeshes(
    val clothMesh: MeshBuffer,     // форма: торс, руки
    val gearMesh: MeshBuffer,      // разгрузка, каска, перчатки, балаклава
    val legClothMesh: MeshBuffer,  // штаны (анимируются, начало координат в бедре)
    val legGearMesh: MeshBuffer,   // наколенники и ботинки
    val rifleMetalMesh: MeshBuffer,
    val riflePolyMesh: MeshBuffer,
    val visorMesh: MeshBuffer,
    val flashMesh: MeshBuffer
)

class EnemySystem {

    val enemies = mutableListOf<EnemyActor>()
    var waveNumber: Int = 1
        private set

    fun buildEnemyMeshes(): EnemyMeshes {
        val cloth = MeshAccumulator()
        val gear = MeshAccumulator()
        val legCloth = MeshAccumulator()
        val legGear = MeshAccumulator()
        val rifleMetal = MeshAccumulator()
        val riflePoly = MeshAccumulator()
        val visor = MeshAccumulator()
        val flash = MeshAccumulator()

        // ---------- торс ----------
        cloth.addEllipsoid(0f, 0.98f, 0f, 0.175f, 0.10f, 0.115f, 14, 8, 2.5f)
        cloth.addEllipsoid(0f, 1.20f, 0f, 0.185f, 0.20f, 0.115f, 16, 9, 2.5f)
        cloth.addEllipsoid(0f, 1.34f, 0f, 0.200f, 0.14f, 0.120f, 16, 9, 2.5f)
        cloth.addCylinder(0f, 1.46f, 0f, 0f, 1.58f, 0f, 0.054f, 0.050f, 12, 2.5f)
        cloth.addEllipsoid(0.225f, 1.40f, 0f, 0.072f, 0.072f, 0.072f, 10, 7, 2.5f)
        cloth.addEllipsoid(-0.225f, 1.40f, 0f, 0.072f, 0.072f, 0.072f, 10, 7, 2.5f)

        // ---------- руки: правая на рукояти, левая на цевье ----------
        // (плечо, локоть, запястье)
        addArm(cloth, gear, 0.225f, 1.40f, 0.0f, 0.270f, 1.13f, 0.0f, 0.100f, 1.225f, 0.115f)
        addArm(cloth, gear, -0.225f, 1.40f, 0.0f, -0.190f, 1.15f, 0.190f, 0.040f, 1.255f, 0.370f)
        // кисти в перчатках
        gear.addEllipsoid(0.088f, 1.208f, 0.125f, 0.040f, 0.048f, 0.040f, 10, 7, 3f)
        gear.addEllipsoid(0.070f, 1.255f, 0.398f, 0.046f, 0.040f, 0.056f, 10, 7, 3f)
        for (k in 0 until 4) {
            val z = 0.350f + k * 0.026f
            gear.addCylinder(0.020f, 1.240f, z, 0.075f, 1.222f, z, 0.0095f, 0.0090f, 8, 3f)
            gear.addCylinder(0.075f, 1.222f, z, 0.105f, 1.262f, z, 0.0090f, 0.0085f, 8, 3f)
        }

        // ---------- голова, каска, очки ----------
        gear.addEllipsoid(0f, 1.665f, 0.010f, 0.088f, 0.108f, 0.100f, 14, 9, 3f)
        gear.addEllipsoid(0f, 1.722f, -0.005f, 0.124f, 0.090f, 0.142f, 16, 9, 2.5f)
        gear.addSolidBox(-0.032f, 1.746f, 0.128f, 0.032f, 1.802f, 0.178f, 3f)
        gear.addSolidBox(0.118f, 1.700f, -0.035f, 0.136f, 1.740f, 0.070f, 3f)
        gear.addSolidBox(-0.136f, 1.700f, -0.035f, -0.118f, 1.740f, 0.070f, 3f)
        gear.addSolidBox(-0.088f, 1.654f, 0.086f, 0.088f, 1.702f, 0.120f, 3f)
        gear.addCylinder(0f, 1.560f, -0.010f, 0f, 1.600f, 0.0f, 0.062f, 0.060f, 12, 2.5f)

        visor.addCylinder(-0.040f, 1.678f, 0.119f, -0.040f, 1.678f, 0.134f, 0.024f, 0.022f, 12, 1f)
        visor.addCylinder(0.040f, 1.678f, 0.119f, 0.040f, 1.678f, 0.134f, 0.024f, 0.022f, 12, 1f)

        // ---------- плитоноска, подсумки, рюкзак, рация ----------
        gear.addPrism(0f, 1.33f, 0.112f, 0f, 1.33f, 0.152f, 0.300f, 0.270f, 0.290f, 0.255f, 0f, 1f, 0f, 3f)
        gear.addPrism(0f, 1.33f, -0.112f, 0f, 1.33f, -0.152f, 0.300f, 0.270f, 0.290f, 0.255f, 0f, 1f, 0f, 3f)
        gear.addSolidBox(-0.212f, 1.035f, -0.138f, 0.212f, 1.165f, 0.138f, 3f)
        for (sx in floatArrayOf(-1f, 1f)) {
            gear.addPrism(sx * 0.120f, 1.488f, 0.100f, sx * 0.120f, 1.488f, -0.100f, 0.062f, 0.024f, 0.062f, 0.024f, 0f, 1f, 0f, 3f)
        }
        for (px in floatArrayOf(-0.100f, 0f, 0.100f)) {
            gear.addSolidBox(px - 0.042f, 1.060f, 0.118f, px + 0.042f, 1.190f, 0.172f, 3f)
            gear.addSolidBox(px - 0.036f, 1.172f, 0.168f, px + 0.036f, 1.192f, 0.178f, 3f)
        }
        gear.addSolidBox(-0.150f, 1.150f, -0.270f, 0.150f, 1.440f, -0.142f, 3f)
        gear.addCylinder(-0.150f, 1.105f, -0.215f, 0.150f, 1.105f, -0.215f, 0.052f, 0.052f, 12, 3f)
        gear.addSolidBox(-0.190f, 1.380f, -0.100f, -0.130f, 1.470f, -0.040f, 3f)
        gear.addCylinder(-0.170f, 1.470f, -0.070f, -0.178f, 1.750f, -0.095f, 0.0045f, 0.0025f, 6, 1f)
        gear.addSolidBox(-0.060f, 0.940f, 0.108f, 0.060f, 0.990f, 0.140f, 3f)

        // ---------- ноги (начало координат в бедре, ниже по -Y) ----------
        legCloth.addCylinder(0f, 0f, 0f, 0f, -0.43f, 0.02f, 0.088f, 0.068f, 12, 2.5f)
        legCloth.addEllipsoid(0f, -0.43f, 0.02f, 0.069f, 0.069f, 0.069f, 10, 7, 2.5f)
        legCloth.addCylinder(0f, -0.43f, 0.02f, 0f, -0.80f, 0.0f, 0.068f, 0.050f, 12, 2.5f)
        legCloth.addSolidBox(0.062f, -0.30f, -0.045f, 0.098f, -0.16f, 0.060f, 3f)
        legCloth.addSolidBox(-0.098f, -0.30f, -0.045f, -0.062f, -0.16f, 0.060f, 3f)

        legGear.addEllipsoid(0f, -0.43f, 0.068f, 0.060f, 0.078f, 0.040f, 10, 7, 3f)
        legGear.addCylinder(0f, -0.76f, 0f, 0f, -0.90f, 0f, 0.056f, 0.060f, 12, 3f)
        legGear.addPrism(0f, -0.885f, -0.055f, 0f, -0.885f, 0.150f, 0.088f, 0.070f, 0.078f, 0.060f, 0f, 1f, 0f, 3f)
        legGear.addEllipsoid(0f, -0.880f, 0.140f, 0.042f, 0.032f, 0.040f, 10, 6, 3f)
        legGear.addSolidBox(-0.046f, -0.920f, -0.075f, 0.046f, -0.903f, 0.176f, 3f)

        // ---------- винтовка (то же ружьё, что у игрока, зеркально по Z) ----------
        val xf = MeshTransform(0.8f, 0.8f, -0.8f, 0.08f, 1.262f, 0.17f)
        rifleMetal.setTransform(xf)
        riflePoly.setTransform(xf)
        flash.setTransform(xf)
        RifleBuilder.addCarbine(rifleMetal, riflePoly, riflePoly, null, null)
        RifleBuilder.addMuzzleFlash(flash)

        return EnemyMeshes(
            clothMesh = cloth.build(),
            gearMesh = gear.build(),
            legClothMesh = legCloth.build(),
            legGearMesh = legGear.build(),
            rifleMetalMesh = rifleMetal.build(),
            riflePolyMesh = riflePoly.build(),
            visorMesh = visor.build(),
            flashMesh = flash.build()
        )
    }

    private fun addArm(
        sleeve: MeshAccumulator, pad: MeshAccumulator,
        sx: Float, sy: Float, sz: Float,
        ex: Float, ey: Float, ez: Float,
        wx: Float, wy: Float, wz: Float
    ) {
        sleeve.addCylinder(sx, sy, sz, ex, ey, ez, 0.060f, 0.050f, 12, 2.5f)
        sleeve.addEllipsoid(ex, ey, ez, 0.052f, 0.052f, 0.052f, 10, 7, 2.5f)
        sleeve.addCylinder(ex, ey, ez, wx, wy, wz, 0.050f, 0.037f, 12, 2.5f)
        pad.addEllipsoid(ex, ey, ez, 0.046f, 0.050f, 0.046f, 8, 6, 3f)
        pad.addCylinder(wx, wy, wz, wx + (wx - ex) * 0.12f, wy + (wy - ey) * 0.12f, wz + (wz - ez) * 0.12f, 0.040f, 0.038f, 10, 3f)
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

            if (e.alertTimer <= 0f) {
                e.walkAmount = maxOf(0f, e.walkAmount - dt * 6f)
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

                e.walkAmount = minOf(1f, e.walkAmount + dt * 6f)
                e.walkPhase += dt * moveSpeed * 3.4f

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
