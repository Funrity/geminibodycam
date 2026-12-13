package com.bodycam.mobile

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

data class EnemyHitResult(
    val enemyIndex: Int,
    val isHeadshot: Boolean,
    val dist: Float,
    val impactJoint: Int,
    val hx: Float,
    val hy: Float,
    val hz: Float,
    val isDeadRagdoll: Boolean
)

class EnemyActor(
    var x: Float,
    var z: Float,
    var yaw: Float,
    var hp: Int = 100,
    var alive: Boolean = true,
    var fireCooldown: Float = 1.6f,
    var alertTimer: Float = 0f,
    var strafeDir: Float = 1f,
    var strafeTimer: Float = 2.0f,
    var walkPhase: Float = 0f,
    var walkAmount: Float = 0f,
    var muzzleFlashTimer: Float = 0f,
    var hitFlashTimer: Float = 0f,
    var hitFlinch: Float = 0f,
    val ragdoll: RagdollBody = RagdollBody()
)

data class EnemyMeshes(
    val headBalaclavaMesh: MeshBuffer,
    val headHelmetMesh: MeshBuffer,
    val visorMesh: MeshBuffer,
    val torsoClothMesh: MeshBuffer,
    val torsoGearMesh: MeshBuffer,
    val upperArmMesh: MeshBuffer,
    val forearmMesh: MeshBuffer,
    val thighMesh: MeshBuffer,
    val shinClothMesh: MeshBuffer,
    val shinGearMesh: MeshBuffer,
    val rifleMetalMesh: MeshBuffer,
    val riflePolyMesh: MeshBuffer,
    val flashMesh: MeshBuffer
)

class EnemySystem {

    val enemies = mutableListOf<EnemyActor>()
    var waveNumber: Int = 1
        private set

    /**
     * Builds high-detail articulated procedural meshes in normalized bone space:
     * - Torso runs along +Y from y=0 (PELVIS) to y=1 (CHEST)
     * - Head runs along +Y from y=0 (CHEST/neck base) to y=1 (HEAD crown)
     * - Limbs run along +Y from y=0 (proximal joint) to y=1 (distal joint)
     * - Rifle built along +Z (barrel forward) centered near trigger/receiver
     */
    fun buildEnemyMeshes(): EnemyMeshes {
        // 1. HEAD: Balaclava skull + neck + Ops-Core FAST helmet + ComTac headsets + NVG goggles
        val headBal = MeshAccumulator()
        val headHel = MeshAccumulator()
        val visor = MeshAccumulator()

        // Neck & balaclava head
        headBal.addCylinder(0f, 0.05f, 0f, 0f, 0.45f, 0f, 0.068f, 0.062f, 10)
        headBal.addEllipsoid(0f, 0.72f, 0.01f, 0.095f, 0.125f, 0.108f, 8, 12)

        // Ops-Core FAST tactical ballistic helmet shell (slightly wider/higher than skull)
        headHel.addEllipsoid(0f, 0.80f, -0.008f, 0.114f, 0.112f, 0.126f, 8, 12)
        // Side ARC accessory rails + rear counterweight pouch
        headHel.addBox(-0.122f, 0.74f, -0.05f, -0.106f, 0.82f, 0.06f, 4f)
        headHel.addBox(0.106f, 0.74f, -0.05f, 0.122f, 0.82f, 0.06f, 4f)
        headHel.addBox(-0.055f, 0.70f, -0.140f, 0.055f, 0.82f, -0.105f, 4f)
        // ComTac tactical earpro earcups
        headHel.addEllipsoid(-0.116f, 0.68f, 0.0f, 0.026f, 0.048f, 0.042f, 6, 8)
        headHel.addEllipsoid(0.116f, 0.68f, 0.0f, 0.026f, 0.048f, 0.042f, 6, 8)
        // Front NVG shroud mount + binocular NVG tubes
        headHel.addBox(-0.032f, 0.84f, 0.108f, 0.032f, 0.91f, 0.145f, 4f)
        headHel.addCylinder(-0.034f, 0.86f, 0.12f, -0.034f, 0.84f, 0.185f, 0.018f, 0.017f, 8)
        headHel.addCylinder(0.034f, 0.86f, 0.12f, 0.034f, 0.84f, 0.185f, 0.018f, 0.017f, 8)

        // Glowing green-tinted panoramic NVG lenses
        visor.addCylinder(-0.034f, 0.84f, 0.182f, -0.034f, 0.84f, 0.194f, 0.015f, 0.015f, 8)
        visor.addCylinder(0.034f, 0.84f, 0.182f, 0.034f, 0.84f, 0.194f, 0.015f, 0.015f, 8)

        // 2. TORSO (y=0 PELVIS -> y=1 CHEST, scaled to ~0.46m by BoneMatrixUtil)
        val tCloth = MeshAccumulator()
        val tGear = MeshAccumulator()

        // Tapered abdominal/chest combat shirt + contoured shoulders
        tCloth.addCylinder(0f, 0.0f, 0f, 0f, 1.04f, 0f, 0.155f, 0.185f, 12, uvScale = 2.0f)
        tCloth.addEllipsoid(0f, 0.96f, 0f, 0.245f, 0.14f, 0.135f, 6, 12)
        // Pelvis/waist block
        tCloth.addEllipsoid(0f, 0.02f, 0f, 0.185f, 0.15f, 0.135f, 6, 10)

        // JPC Tactical Plate Carrier (front & back armored plates + cummerbund)
        tGear.addBox(-0.17f, 0.28f, 0.105f, 0.17f, 0.96f, 0.185f, 3.0f)
        tGear.addBox(-0.17f, 0.28f, -0.185f, 0.17f, 0.96f, -0.105f, 3.0f)
        tGear.addBox(-0.205f, 0.26f, -0.13f, -0.145f, 0.62f, 0.13f, 3.0f)
        tGear.addBox(0.145f, 0.26f, -0.13f, 0.205f, 0.62f, 0.13f, 3.0f)
        // Shoulder pads
        tGear.addBox(-0.185f, 0.95f, -0.09f, -0.095f, 1.07f, 0.09f, 3.0f)
        tGear.addBox(0.095f, 0.95f, -0.09f, 0.185f, 1.07f, 0.09f, 3.0f)
        // 3 Front AR-15 Magazine Pouches on chest rig
        for (mi in -1..1) {
            val mx = mi * 0.095f
            tGear.addBox(mx - 0.038f, 0.30f, 0.182f, mx + 0.038f, 0.64f, 0.225f, 4.0f)
        }
        // Admin pouch & tactical radio + whip antenna on back
        tGear.addBox(-0.11f, 0.68f, 0.182f, 0.11f, 0.88f, 0.212f, 4.0f)
        tGear.addBox(-0.15f, 0.32f, -0.235f, 0.15f, 0.88f, -0.180f, 3.0f) // Hydration pack
        tGear.addCylinder(-0.13f, 0.88f, -0.205f, -0.14f, 1.48f, -0.22f, 0.008f, 0.004f, 6) // Radio whip antenna
        // Battle belt & drop holsters
        tGear.addCylinder(0f, -0.02f, 0f, 0f, 0.14f, 0f, 0.195f, 0.195f, 12, uvScale = 3.0f)

        // 3. UPPER ARM (y=0 SHOULDER -> y=1 ELBOW)
        val uArm = MeshAccumulator()
        uArm.addEllipsoid(0f, 0.04f, 0f, 0.072f, 0.085f, 0.072f, 6, 8)
        uArm.addCylinder(0f, 0.0f, 0f, 0f, 1.0f, 0f, 0.068f, 0.056f, 10, uvScale = 2.5f)
        uArm.addEllipsoid(0f, 0.98f, 0f, 0.058f, 0.07f, 0.058f, 5, 8)

        // 4. FOREARM + GLOVED HAND (y=0 ELBOW -> y=1 HAND)
        val fArm = MeshAccumulator()
        fArm.addCylinder(0f, 0.0f, 0f, 0f, 0.82f, 0f, 0.056f, 0.044f, 10, uvScale = 2.5f)
        fArm.addEllipsoid(0f, 0.96f, 0f, 0.046f, 0.095f, 0.052f, 6, 8) // Gloved hand

        // 5. THIGH (y=0 HIP -> y=1 KNEE)
        val thigh = MeshAccumulator()
        thigh.addEllipsoid(0f, 0.04f, 0f, 0.095f, 0.11f, 0.095f, 6, 10)
        thigh.addCylinder(0f, 0.0f, 0f, 0f, 1.0f, 0f, 0.094f, 0.074f, 10, uvScale = 2.2f)
        // Tactical thigh cargo pocket
        thigh.addBox(-0.102f, 0.34f, -0.045f, 0.102f, 0.64f, 0.045f, 3.0f)

        // 6. SHIN + CRYE KNEE PAD + COMBAT BOOT (y=0 KNEE -> y=1 FOOT)
        val shinC = MeshAccumulator()
        val shinG = MeshAccumulator()
        shinC.addCylinder(0f, 0.0f, 0f, 0f, 0.78f, 0f, 0.074f, 0.056f, 10, uvScale = 2.2f)
        // Molded Crye knee pad cap
        shinG.addEllipsoid(0f, 0.05f, 0.068f, 0.062f, 0.095f, 0.036f, 6, 8)
        // Combat boot ankle + treaded sole + toe box extending forward (+Z)
        shinG.addCylinder(0f, 0.74f, 0f, 0f, 1.02f, 0f, 0.060f, 0.064f, 10)
        shinG.addBox(-0.058f, 0.92f, -0.075f, 0.058f, 1.06f, 0.165f, 3.0f)

        // 7. ENEMY CARBINE RIFLE (built along +Z forward)
        val rMetal = MeshAccumulator()
        val rPoly = MeshAccumulator()
        val rFlash = MeshAccumulator()

        // Receiver & barrel (+Z forward)
        rMetal.addBox(-0.022f, -0.035f, -0.06f, 0.022f, 0.035f, 0.22f, 4f)
        rMetal.addCylinder(0f, 0.008f, 0.22f, 0f, 0.008f, 0.66f, 0.014f, 0.012f, 10)
        rMetal.addCylinder(0f, 0.008f, 0.66f, 0f, 0.008f, 0.78f, 0.020f, 0.020f, 10) // Suppressor
        // Optic on top
        rMetal.addBox(-0.020f, 0.035f, 0.02f, 0.020f, 0.085f, 0.14f, 4f)
        // Polymer handguard, curved magazine, grip & stock
        rPoly.addBox(-0.026f, -0.024f, 0.22f, 0.026f, 0.032f, 0.50f, 4f)
        rPoly.addBox(-0.015f, -0.185f, 0.11f, 0.015f, -0.032f, 0.185f, 4f)
        rPoly.addCylinder(0f, -0.032f, 0.01f, 0f, -0.135f, -0.025f, 0.016f, 0.018f, 8)
        rPoly.addBox(-0.022f, -0.042f, -0.28f, 0.022f, 0.028f, -0.06f, 4f)

        // Enemy muzzle flash star at tip (+Z = 0.80)
        rFlash.addCylinder(0f, 0.008f, 0.78f, 0f, 0.008f, 0.98f, 0.038f, 0.005f, 8)
        rFlash.addCylinder(-0.09f, 0.008f, 0.80f, 0.09f, 0.008f, 0.80f, 0.014f, 0.014f, 6)
        rFlash.addCylinder(0f, -0.082f, 0.80f, 0f, 0.098f, 0.80f, 0.014f, 0.014f, 6)

        return EnemyMeshes(
            headBalaclavaMesh = headBal.build(),
            headHelmetMesh = headHel.build(),
            visorMesh = visor.build(),
            torsoClothMesh = tCloth.build(),
            torsoGearMesh = tGear.build(),
            upperArmMesh = uArm.build(),
            forearmMesh = fArm.build(),
            thighMesh = thigh.build(),
            shinClothMesh = shinC.build(),
            shinGearMesh = shinG.build(),
            rifleMetalMesh = rMetal.build(),
            riflePolyMesh = rPoly.build(),
            flashMesh = rFlash.build()
        )
    }

    fun spawnWave(wave: Int, spawnPoints: List<Pair<Float, Float>>) {
        waveNumber = wave
        enemies.clear()
        val count = minOf(spawnPoints.size, 5 + wave)
        for (i in 0 until count) {
            val (sx, sz) = spawnPoints[i]
            val actor = EnemyActor(
                x = sx,
                z = sz,
                yaw = Random.nextFloat() * 6.283f,
                hp = 100,
                fireCooldown = 1.1f + Random.nextFloat() * 1.4f,
                strafeDir = if (i % 2 == 0) 1f else -1f
            )
            actor.ragdoll.poseFromLiving(actor.x, actor.z, actor.yaw, 0f, 0f, 0f)
            enemies.add(actor)
        }
    }

    fun aliveCount(): Int = enemies.count { it.alive }

    fun alertAllNear(px: Float, pz: Float, radius: Float) {
        for (e in enemies) {
            if (!e.alive) continue
            val dx = px - e.x
            val dz = pz - e.z
            if (dx * dx + dz * dz < radius * radius) {
                e.alertTimer = 9.0f
            }
        }
    }

    /**
     * Raycasts BOTH living enemies (head/torso/legs) AND dead ragdolls (for post-mortem physics + blood).
     */
    fun raycastAll(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        maxDist: Float
    ): EnemyHitResult? {
        var best: EnemyHitResult? = null
        var bestDist = maxDist

        for (i in enemies.indices) {
            val e = enemies[i]
            if (e.alive) {
                // Head hitbox
                val headBox = AABB(e.x - 0.17f, 1.48f, e.z - 0.17f, e.x + 0.17f, 1.84f, e.z + 0.17f)
                val headHit = headBox.rayIntersect(ox, oy, oz, dx, dy, dz, bestDist)
                if (headHit != null && headHit < bestDist) {
                    bestDist = headHit
                    best = EnemyHitResult(
                        enemyIndex = i, isHeadshot = true, dist = headHit,
                        impactJoint = JointId.HEAD,
                        hx = ox + dx * headHit, hy = oy + dy * headHit, hz = oz + dz * headHit,
                        isDeadRagdoll = false
                    )
                    continue
                }

                // Torso hitbox
                val torsoBox = AABB(e.x - 0.27f, 0.85f, e.z - 0.27f, e.x + 0.27f, 1.48f, e.z + 0.27f)
                val torsoHit = torsoBox.rayIntersect(ox, oy, oz, dx, dy, dz, bestDist)
                if (torsoHit != null && torsoHit < bestDist) {
                    bestDist = torsoHit
                    val hy = oy + dy * torsoHit
                    val joint = if (hy > 1.18f) JointId.CHEST else JointId.PELVIS
                    best = EnemyHitResult(
                        enemyIndex = i, isHeadshot = false, dist = torsoHit,
                        impactJoint = joint,
                        hx = ox + dx * torsoHit, hy = hy, hz = oz + dz * torsoHit,
                        isDeadRagdoll = false
                    )
                    continue
                }

                // Legs hitbox
                val legsBox = AABB(e.x - 0.24f, 0.0f, e.z - 0.24f, e.x + 0.24f, 0.85f, e.z + 0.24f)
                val legHit = legsBox.rayIntersect(ox, oy, oz, dx, dy, dz, bestDist)
                if (legHit != null && legHit < bestDist) {
                    bestDist = legHit
                    best = EnemyHitResult(
                        enemyIndex = i, isHeadshot = false, dist = legHit,
                        impactJoint = if (Random.nextBoolean()) JointId.KNEE_L else JointId.KNEE_R,
                        hx = ox + dx * legHit, hy = oy + dy * legHit, hz = oz + dz * legHit,
                        isDeadRagdoll = false
                    )
                }
            } else {
                // Allow shooting fallen ragdolls to kick limbs & spray blood!
                val rHit = e.ragdoll.raycastRagdoll(ox, oy, oz, dx, dy, dz, bestDist)
                if (rHit != null && rHit.second < bestDist) {
                    bestDist = rHit.second
                    val joint = rHit.first
                    best = EnemyHitResult(
                        enemyIndex = i, isHeadshot = (joint == JointId.HEAD), dist = rHit.second,
                        impactJoint = joint,
                        hx = ox + dx * rHit.second, hy = oy + dy * rHit.second, hz = oz + dz * rHit.second,
                        isDeadRagdoll = true
                    )
                }
            }
        }
        return best
    }

    /**
     * Applies damage or ragdoll bullet impulse. Returns true if this shot killed the enemy.
     */
    fun applyHit(
        hit: EnemyHitResult,
        bulletDx: Float,
        bulletDy: Float,
        bulletDz: Float
    ): Boolean {
        val e = enemies.getOrNull(hit.enemyIndex) ?: return false

        if (hit.isDeadRagdoll) {
            // Post-mortem ballistic kick to the exact ragdoll limb
            e.ragdoll.applyImpulse(hit.impactJoint, bulletDx * 4.8f, bulletDy * 4.8f + 1.3f, bulletDz * 4.8f)
            return false
        }

        if (!e.alive) return false
        val dmg = when {
            hit.isHeadshot -> 100
            hit.impactJoint == JointId.KNEE_L || hit.impactJoint == JointId.KNEE_R -> 32
            else -> 46
        }
        e.hp -= dmg
        e.hitFlashTimer = 0.16f
        e.hitFlinch = 1.0f
        e.alertTimer = 10.0f

        if (e.hp <= 0) {
            e.alive = false
            e.ragdoll.poseFromLiving(e.x, e.z, e.yaw, e.walkPhase, e.walkAmount, 0f)
            e.ragdoll.activateRagdoll(
                impactJoint = hit.impactJoint,
                bulletDirX = bulletDx,
                bulletDirY = bulletDy,
                bulletDirZ = bulletDz,
                isHeadshot = hit.isHeadshot,
                yaw = e.yaw
            )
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
        onEnemyFired: (ex: Float, ey: Float, ez: Float, hitPlayer: Boolean) -> Unit,
        onBodyHitFloor: (x: Float, z: Float, isHeadshot: Boolean) -> Unit,
        onRifleClatter: (x: Float, z: Float) -> Unit
    ) {
        for (e in enemies) {
            if (e.muzzleFlashTimer > 0f) e.muzzleFlashTimer = max(0f, e.muzzleFlashTimer - dt)
            if (e.hitFlashTimer > 0f) e.hitFlashTimer = max(0f, e.hitFlashTimer - dt)
            if (e.hitFlinch > 0f) e.hitFlinch = max(0f, e.hitFlinch - dt * 4.5f)

            if (!e.alive) {
                e.ragdoll.update(
                    dt = dt,
                    colliders = colliders,
                    onBodyImpactFloor = { bx, bz, _ ->
                        if (!e.ragdoll.poolSpawned) {
                            e.ragdoll.poolSpawned = true
                            onBodyHitFloor(bx, bz, e.hp <= -20)
                        }
                    },
                    onRifleBounce = { rx, rz ->
                        onRifleClatter(rx, rz)
                    }
                )
                // Fallback pool spawn if corpse settled slowly on a crate/wall
                if (!e.ragdoll.poolSpawned && e.ragdoll.age > 0.75f) {
                    e.ragdoll.poolSpawned = true
                    onBodyHitFloor(e.ragdoll.px[JointId.CHEST], e.ragdoll.pz[JointId.CHEST], true)
                }
                continue
            }

            val toPx = playerX - e.x
            val toPz = playerZ - e.z
            val dist = sqrt(toPx * toPx + toPz * toPz)
            if (dist < 0.001f) continue

            val dirX = toPx / dist
            val dirZ = toPz / dist
            val eyeY = 1.56f
            val dy = (playerY - eyeY) / dist

            val hasLOS = dist < 26.0f && !isBlocked(e.x, eyeY, e.z, dirX, dy, dirZ, dist - 0.5f, colliders)

            if (hasLOS) {
                e.alertTimer = 6.5f
            } else if (e.alertTimer > 0f) {
                e.alertTimer -= dt
            }

            var movedSpeed = 0f
            if (e.alertTimer > 0f) {
                val targetYaw = atan2(toPx, toPz)
                var diff = targetYaw - e.yaw
                while (diff > Math.PI) diff -= (2.0 * Math.PI).toFloat()
                while (diff < -Math.PI) diff += (2.0 * Math.PI).toFloat()
                e.yaw += diff * min(1f, dt * 6.5f)

                e.strafeTimer -= dt
                if (e.strafeTimer <= 0f) {
                    e.strafeTimer = 1.5f + Random.nextFloat() * 1.9f
                    e.strafeDir = -e.strafeDir
                }

                val moveSpeed = if (hasLOS) 1.20f else 1.90f
                val mx = if (hasLOS) -dirZ * e.strafeDir * moveSpeed else dirX * moveSpeed
                val mz = if (hasLOS) dirX * e.strafeDir * moveSpeed else dirZ * moveSpeed

                val prevX = e.x; val prevZ = e.z
                val nextX = e.x + mx * dt
                val nextZ = e.z + mz * dt
                if (!collidesPoint(nextX, e.z, 0.42f, colliders)) e.x = nextX
                if (!collidesPoint(e.x, nextZ, 0.42f, colliders)) e.z = nextZ
                movedSpeed = sqrt((e.x - prevX) * (e.x - prevX) + (e.z - prevZ) * (e.z - prevZ)) / dt

                if (hasLOS) {
                    e.fireCooldown -= dt
                    if (e.fireCooldown <= 0f) {
                        e.fireCooldown = 0.85f + Random.nextFloat() * 1.05f
                        e.muzzleFlashTimer = 0.08f
                        val hitChance = (0.32f - dist * 0.011f).coerceIn(0.08f, 0.30f)
                        val didHit = Random.nextFloat() < hitChance
                        val gunX = e.x + sin(e.yaw) * 0.72f
                        val gunZ = e.z + cos(e.yaw) * 0.72f
                        onEnemyFired(gunX, 1.28f, gunZ, didHit)
                    }
                }
            }

            // Smooth procedural walk cycle for articulated legs
            val targetWalk = (movedSpeed / 1.5f).coerceIn(0f, 1f)
            e.walkAmount += (targetWalk - e.walkAmount) * min(1f, dt * 9f)
            if (e.walkAmount > 0.05f) {
                e.walkPhase += dt * (4.5f + movedSpeed * 2.8f)
            }
            e.ragdoll.poseFromLiving(e.x, e.z, e.yaw, e.walkPhase, e.walkAmount, e.hitFlinch)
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
