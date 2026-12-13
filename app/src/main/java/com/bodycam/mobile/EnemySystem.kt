package com.bodycam.mobile

import android.content.Context
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

enum class FactionKit(
    val glbFile: String,
    val headUsesSkin: Boolean,
    val clothTint: FloatArray,
    val gearTint: FloatArray,
    val visorTint: FloatArray,
    val visorGlowing: Boolean
) {
    SWAT_HEAVY("models/faction_swat.glb", false, floatArrayOf(0.55f, 0.62f, 0.78f), floatArrayOf(0.45f, 0.48f, 0.56f), floatArrayOf(0.28f, 0.48f, 0.65f), false),
    SCAVENGER("models/faction_scavenger.glb", true, floatArrayOf(0.88f, 0.82f, 0.70f), floatArrayOf(0.75f, 0.66f, 0.52f), floatArrayOf(0.1f, 0.1f, 0.1f), false),
    NIGHT_OPS("models/faction_nightops.glb", false, floatArrayOf(0.42f, 0.45f, 0.48f), floatArrayOf(0.38f, 0.40f, 0.44f), floatArrayOf(0.20f, 0.92f, 0.48f), true),
    CBRN_HAZMAT("models/faction_cbrn.glb", false, floatArrayOf(0.95f, 0.86f, 0.52f), floatArrayOf(0.45f, 0.48f, 0.45f), floatArrayOf(0.72f, 0.64f, 0.22f), false),
    PMC_CONTRACTOR("models/faction_pmc.glb", true, floatArrayOf(0.78f, 0.76f, 0.72f), floatArrayOf(0.96f, 0.84f, 0.64f), floatArrayOf(0.35f, 0.35f, 0.38f), false),
    MILITIA_WOODLAND("models/faction_militia.glb", true, floatArrayOf(0.62f, 0.76f, 0.55f), floatArrayOf(0.72f, 0.64f, 0.48f), floatArrayOf(0.15f, 0.15f, 0.15f), false)
}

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
    val faction: FactionKit,
    val heightScale: Float = 1.0f,
    val buildScale: Float = 1.0f,
    val clothVariantTint: Float = 1.0f,
    var hp: Int = 100,
    var alive: Boolean = true,
    var fireCooldown: Float = 1.6f,
    var alertTimer: Float = 0f,
    var strafeDir: Float = 1f,
    var strafeTimer: Float = 2.0f,
    var walkPhase: Float = 0f,
    var walkAmount: Float = 0f,
    var muzzleFlashTimer: Float = 0f,
    var hitFlinch: Float = 0f,
    var woundJoint: Int = -1,
    var woundRadius: Float = 0f,
    val ragdoll: RagdollBody = RagdollBody()
)

data class FactionMeshSet(
    val headFaceOrMaskMesh: MeshBuffer,
    val headUsesSkin: Boolean,
    val headGearMesh: MeshBuffer,
    val visorMesh: MeshBuffer,
    val torsoClothMesh: MeshBuffer,
    val torsoGearMesh: MeshBuffer
)

data class EnemyMeshes(
    val factionSets: Map<FactionKit, FactionMeshSet>,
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
    var currentSector: Int = 1
        private set
    var totalSectors: Int = 3
        private set

    /**
     * Loads all high-poly sculpted soldier limbs and all 6 faction kits directly from .glb assets!
     */
    fun loadEnemyMeshes(context: Context): EnemyMeshes {
        val factionMap = HashMap<FactionKit, FactionMeshSet>()
        for (kit in FactionKit.values()) {
            val fm = GlbLoader.loadNamedMeshes(context, kit.glbFile)
            fun req(k: String): MeshBuffer = fm[k] ?: error("Missing '$k' in ${kit.glbFile}")
            factionMap[kit] = FactionMeshSet(
                headFaceOrMaskMesh = req("head_face"),
                headUsesSkin = kit.headUsesSkin,
                headGearMesh = req("head_gear"),
                visorMesh = req("visor"),
                torsoClothMesh = req("torso_cloth"),
                torsoGearMesh = req("torso_gear")
            )
        }

        val lm = GlbLoader.loadNamedMeshes(context, "models/soldier_limbs.glb")
        fun reqL(k: String): MeshBuffer = lm[k] ?: error("Missing '$k' in models/soldier_limbs.glb")

        return EnemyMeshes(
            factionSets = factionMap,
            upperArmMesh = reqL("upper_arm"),
            forearmMesh = reqL("forearm"),
            thighMesh = reqL("thigh"),
            shinClothMesh = reqL("shin_cloth"),
            shinGearMesh = reqL("shin_gear"),
            rifleMetalMesh = reqL("rifle_metal"),
            riflePolyMesh = reqL("rifle_poly"),
            flashMesh = reqL("rifle_flash")
        )
    }

    fun startMapOperation(
        sectors: List<List<Pair<Float, Float>>>,
        primaryFaction: FactionKit,
        secondaryFaction: FactionKit,
        colliders: List<AABB>,
        playerX: Float,
        playerZ: Float
    ) {
        totalSectors = sectors.size.coerceAtLeast(1)
        currentSector = 1
        enemies.clear()
        spawnSectorSquad(sectors[0], primaryFaction, secondaryFaction, colliders, playerX, playerZ)
    }

    fun advanceToSector(
        sectorIndex: Int,
        spawnPoints: List<Pair<Float, Float>>,
        primaryFaction: FactionKit,
        secondaryFaction: FactionKit,
        colliders: List<AABB>,
        playerX: Float,
        playerZ: Float
    ) {
        currentSector = sectorIndex + 1
        while (enemies.size > 14) {
            val deadIdx = enemies.indexOfFirst { !it.alive }
            if (deadIdx >= 0) enemies.removeAt(deadIdx) else break
        }
        spawnSectorSquad(spawnPoints, primaryFaction, secondaryFaction, colliders, playerX, playerZ)
    }

    /**
     * Audited Safe-Spawn Validator: guarantees ZERO enemies spawn inside walls, pillars,
     * shelves, containers, cars, doors, overlapping each other, or right on top of the player!
     */
    private fun findSafeSpawn(
        rawX: Float,
        rawZ: Float,
        colliders: List<AABB>,
        playerX: Float,
        playerZ: Float
    ): Pair<Float, Float>? {
        fun isClear(tx: Float, tz: Float): Boolean {
            // Check 0.72m full-body clearance against every collider
            if (collidesPoint(tx, tz, 0.72f, colliders)) return false
            // Never spawn right on top of player (< 5.0m)
            val pdx = tx - playerX; val pdz = tz - playerZ
            if (pdx * pdx + pdz * pdz < 25.0f) return false
            // Never overlap another living enemy (< 2.2m)
            for (other in enemies) {
                if (!other.alive) continue
                val edx = tx - other.x; val edz = tz - other.z
                if (edx * edx + edz * edz < 4.84f) return false
            }
            return true
        }

        if (isClear(rawX, rawZ)) return rawX to rawZ

        // Spiral search outward in concentric rings up to 6m to find a guaranteed-valid clear floor tile
        for (ring in 1..8) {
            val r = ring * 0.75f
            val steps = 8 + ring * 4
            for (s in 0 until steps) {
                val ang = (2.0 * Math.PI * s / steps).toFloat()
                val tx = rawX + cos(ang) * r
                val tz = rawZ + sin(ang) * r
                if (isClear(tx, tz)) return tx to tz
            }
        }
        return null
    }

    private fun spawnSectorSquad(
        spawnPoints: List<Pair<Float, Float>>,
        primaryFaction: FactionKit,
        secondaryFaction: FactionKit,
        colliders: List<AABB>,
        playerX: Float,
        playerZ: Float
    ) {
        for (i in spawnPoints.indices) {
            val (rawX, rawZ) = spawnPoints[i]
            val safe = findSafeSpawn(rawX, rawZ, colliders, playerX, playerZ) ?: continue
            val (sx, sz) = safe

            val kit = if (i % 3 == 2) secondaryFaction else primaryFaction
            val hScale = 0.94f + Random.nextFloat() * 0.14f
            val bScale = 0.92f + Random.nextFloat() * 0.16f
            val shade = 0.88f + Random.nextFloat() * 0.24f

            val actor = EnemyActor(
                x = sx,
                z = sz,
                yaw = Random.nextFloat() * 6.283f,
                faction = kit,
                heightScale = hScale,
                buildScale = bScale,
                clothVariantTint = shade,
                hp = if (kit == FactionKit.SWAT_HEAVY) 125 else 100,
                fireCooldown = 1.0f + Random.nextFloat() * 1.4f,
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
            val dx = px - e.x; val dz = pz - e.z
            if (dx * dx + dz * dz < radius * radius) e.alertTimer = 10.0f
        }
    }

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
                val headBox = AABB(e.x - 0.17f, 1.48f, e.z - 0.17f, e.x + 0.17f, 1.86f, e.z + 0.17f)
                val headHit = headBox.rayIntersect(ox, oy, oz, dx, dy, dz, bestDist)
                if (headHit != null && headHit < bestDist) {
                    bestDist = headHit
                    best = EnemyHitResult(i, true, headHit, JointId.HEAD, ox + dx * headHit, oy + dy * headHit, oz + dz * headHit, false)
                    continue
                }

                val torsoBox = AABB(e.x - 0.28f, 0.85f, e.z - 0.28f, e.x + 0.28f, 1.48f, e.z + 0.28f)
                val torsoHit = torsoBox.rayIntersect(ox, oy, oz, dx, dy, dz, bestDist)
                if (torsoHit != null && torsoHit < bestDist) {
                    bestDist = torsoHit
                    val hy = oy + dy * torsoHit
                    val joint = if (hy > 1.18f) JointId.CHEST else JointId.PELVIS
                    best = EnemyHitResult(i, false, torsoHit, joint, ox + dx * torsoHit, hy, oz + dz * torsoHit, false)
                    continue
                }

                val legsBox = AABB(e.x - 0.24f, 0.0f, e.z - 0.24f, e.x + 0.24f, 0.85f, e.z + 0.24f)
                val legHit = legsBox.rayIntersect(ox, oy, oz, dx, dy, dz, bestDist)
                if (legHit != null && legHit < bestDist) {
                    bestDist = legHit
                    best = EnemyHitResult(i, false, legHit, if (Random.nextBoolean()) JointId.KNEE_L else JointId.KNEE_R, ox + dx * legHit, oy + dy * legHit, oz + dz * legHit, false)
                }
            } else {
                val rHit = e.ragdoll.raycastRagdoll(ox, oy, oz, dx, dy, dz, bestDist)
                if (rHit != null && rHit.second < bestDist) {
                    bestDist = rHit.second
                    val joint = rHit.first
                    best = EnemyHitResult(i, joint == JointId.HEAD, rHit.second, joint, ox + dx * rHit.second, oy + dy * rHit.second, oz + dz * rHit.second, true)
                }
            }
        }
        return best
    }

    fun applyHit(
        hit: EnemyHitResult,
        bulletDx: Float, bulletDy: Float, bulletDz: Float,
        baseDamage: Int,
        ragdollForce: Float
    ): Boolean {
        val e = enemies.getOrNull(hit.enemyIndex) ?: return false

        // Localized bullet wound right at the struck joint (max ~0.16m radius — NEVER turns body red!)
        e.woundJoint = hit.impactJoint
        e.woundRadius = min(0.17f, max(e.woundRadius, if (hit.isHeadshot) 0.11f else 0.14f))

        if (hit.isDeadRagdoll) {
            e.ragdoll.applyImpulse(hit.impactJoint, bulletDx * ragdollForce, bulletDy * ragdollForce + 1.2f, bulletDz * ragdollForce)
            return false
        }

        if (!e.alive) return false
        val dmg = when {
            hit.isHeadshot -> baseDamage * 3
            hit.impactJoint == JointId.KNEE_L || hit.impactJoint == JointId.KNEE_R -> (baseDamage * 0.72f).toInt()
            else -> baseDamage
        }
        e.hp -= dmg
        e.hitFlinch = 1.0f
        e.alertTimer = 12.0f

        if (e.hp <= 0) {
            e.alive = false
            e.ragdoll.poseFromLiving(e.x, e.z, e.yaw, e.walkPhase, e.walkAmount, 0f)
            val forceScale = (ragdollForce / 4.4f).coerceIn(0.8f, 2.2f)
            e.ragdoll.activateRagdoll(
                impactJoint = hit.impactJoint,
                bulletDirX = bulletDx * forceScale,
                bulletDirY = bulletDy * forceScale,
                bulletDirZ = bulletDz * forceScale,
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
                    onRifleBounce = { rx, rz -> onRifleClatter(rx, rz) }
                )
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

            val hasLOS = dist < 30.0f && !isBlocked(e.x, eyeY, e.z, dirX, dy, dirZ, dist - 0.5f, colliders)

            if (hasLOS) e.alertTimer = 7.5f
            else if (e.alertTimer > 0f) e.alertTimer -= dt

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

                val moveSpeed = if (hasLOS) 1.20f else 1.95f
                val mx = if (hasLOS) -dirZ * e.strafeDir * moveSpeed else dirX * moveSpeed
                val mz = if (hasLOS) dirX * e.strafeDir * moveSpeed else dirZ * moveSpeed

                val prevX = e.x; val prevZ = e.z
                val nextX = e.x + mx * dt
                val nextZ = e.z + mz * dt
                if (!collidesPoint(nextX, e.z, 0.52f, colliders)) e.x = nextX
                if (!collidesPoint(e.x, nextZ, 0.52f, colliders)) e.z = nextZ
                movedSpeed = sqrt((e.x - prevX) * (e.x - prevX) + (e.z - prevZ) * (e.z - prevZ)) / dt

                if (hasLOS) {
                    e.fireCooldown -= dt
                    if (e.fireCooldown <= 0f) {
                        e.fireCooldown = 0.85f + Random.nextFloat() * 1.05f
                        e.muzzleFlashTimer = 0.08f
                        val hitChance = (0.31f - dist * 0.010f).coerceIn(0.07f, 0.28f)
                        val didHit = Random.nextFloat() < hitChance
                        val gunX = e.x + sin(e.yaw) * 0.72f
                        val gunZ = e.z + cos(e.yaw) * 0.72f
                        onEnemyFired(gunX, 1.28f, gunZ, didHit)
                    }
                }
            }

            val targetWalk = (movedSpeed / 1.4f).coerceIn(0f, 1f)
            e.walkAmount += (targetWalk - e.walkAmount) * min(1f, dt * 10f)
            if (movedSpeed > 0.05f) {
                e.walkPhase += movedSpeed * dt * 4.2f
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
            if (x + r > c.minX && x - r < c.maxX && z + r > c.minZ && z - r < c.maxZ) return true
        }
        return false
    }
}
