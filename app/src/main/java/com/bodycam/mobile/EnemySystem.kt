package com.bodycam.mobile

import android.content.Context
import kotlin.math.PI
import kotlin.math.abs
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

enum class AiState {
    PATROL,
    IDLE,
    ALERT,
    COMBAT,
    SEEK_COVER,
    TAKE_COVER,
    PEEK,
    RELOAD,
    SEARCH,
    RETREAT,
    DEAD
}

/**
 * Distinct aggressive & tactical combat roles:
 * - RUSHER / AGGRESSIVE: pushes angles, flanks hard, engages immediately on sight, short cover pauses
 * - TACTICAL: uses validated cover-and-peek, suppresses while moving, flanks when player hides
 * - CAUTIOUS: holds strong cover angles, peeks cleanly for sharp bursts, falls back when wounded
 */
enum class AiPersonality(
    val coverPreference: Float,
    val pushThresholdSec: Float,
    val retreatHpThreshold: Int,
    val coverWaitSec: Float,
    val peekDurationScale: Float,
    val moveSpeedMult: Float
) {
    AGGRESSIVE(coverPreference = 0.58f, pushThresholdSec = 2.4f, retreatHpThreshold = 18, coverWaitSec = 0.75f, peekDurationScale = 1.25f, moveSpeedMult = 1.16f),
    TACTICAL(coverPreference = 0.85f, pushThresholdSec = 4.0f, retreatHpThreshold = 30, coverWaitSec = 1.05f, peekDurationScale = 1.05f, moveSpeedMult = 1.04f),
    CAUTIOUS(coverPreference = 0.94f, pushThresholdSec = 6.0f, retreatHpThreshold = 42, coverWaitSec = 1.35f, peekDurationScale = 0.90f, moveSpeedMult = 0.96f)
}

class CoverPoint(
    val x: Float,
    val z: Float,
    val normalX: Float,
    val normalZ: Float,
    val isLowCover: Boolean,
    val peekX: Float,
    val peekZ: Float,
    val leanDir: Float,
    var occupiedById: Int = -1
)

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

data class EnemyShotEvent(
    val startX: Float, val startY: Float, val startZ: Float,
    val endX: Float, val endY: Float, val endZ: Float,
    val hitPlayer: Boolean,
    val hitWall: Boolean,
    val wallNx: Float = 0f, val wallNy: Float = 1f, val wallNz: Float = 0f
)

class EnemyActor(
    val id: Int,
    var x: Float,
    var z: Float,
    var yaw: Float,
    val faction: FactionKit,
    val personality: AiPersonality,
    val heightScale: Float = 1.0f,
    val buildScale: Float = 1.0f,
    val clothVariantTint: Float = 1.0f,
    var hp: Int = 100,
    var alive: Boolean = true,

    var state: AiState = AiState.PATROL,
    var stateTimer: Float = 0f,
    var aiThinkTimer: Float = 0f,
    var stuckTimer: Float = 0f,
    var coverIndex: Int = -1,
    var coverSwitchCooldown: Float = 0f,
    var targetX: Float = x,
    var targetZ: Float = z,
    val homeX: Float = x,
    val homeZ: Float = z,
    var lastKnownX: Float = x,
    var lastKnownZ: Float = z,
    var hasLastKnown: Boolean = false,
    var hasDirectSight: Boolean = false,
    var sightReactionTimer: Float = 0f,
    var timeSinceSeenPlayer: Float = 99f,
    var failedPeekShots: Int = 0,

    var magAmmo: Int = 26,
    var burstRemaining: Int = 0,
    var fireCooldown: Float = 0.6f,
    var reloadTimer: Float = 0f,
    var strafeDir: Float = 1f,
    var strafeSwapTimer: Float = 1.6f,
    var crouchBlend: Float = 0f,
    var peekLean: Float = 0f,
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
    private val coverPoints = ArrayList<CoverPoint>(256)
    private var nextActorId = 1

    var currentSector: Int = 1
        private set
    var totalSectors: Int = 3
        private set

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

    fun buildCoverNetwork(colliders: List<AABB>) {
        coverPoints.clear()
        val pad = 0.72f

        fun tryAddCover(
            x: Float, z: Float, nx: Float, nz: Float,
            isLow: Boolean, px: Float, pz: Float, leanDir: Float
        ) {
            if (coverPoints.size >= 260) return
            if (collidesPoint(x, z, 0.50f, colliders)) return
            for (existing in coverPoints) {
                val dx = existing.x - x; val dz = existing.z - z
                if (dx * dx + dz * dz < 1.6f) return
            }
            val peekClear = !collidesPoint(px, pz, 0.46f, colliders)
            val finalPx = if (peekClear) px else x
            val finalPz = if (peekClear) pz else z
            coverPoints.add(CoverPoint(x, z, nx, nz, isLow, finalPx, finalPz, leanDir))
        }

        for (c in colliders) {
            if (c.minY > 0.35f || c.maxY < 0.85f) continue
            val w = c.maxX - c.minX
            val d = c.maxZ - c.minZ
            if (w > 32f || d > 32f) continue

            val isLow = c.maxY <= 1.60f
            val midX = (c.minX + c.maxX) * 0.5f
            val midZ = (c.minZ + c.maxZ) * 0.5f

            if (isLow) {
                if (w >= 0.8f) {
                    tryAddCover(midX, c.minZ - pad, 0f, -1f, true, midX, c.minZ - pad, 0f)
                    tryAddCover(midX, c.maxZ + pad, 0f, 1f, true, midX, c.maxZ + pad, 0f)
                }
                if (d >= 0.8f) {
                    tryAddCover(c.minX - pad, midZ, -1f, 0f, true, c.minX - pad, midZ, 0f)
                    tryAddCover(c.maxX + pad, midZ, 1f, 0f, true, c.maxX + pad, midZ, 0f)
                }
            } else {
                // Tall cover corners: step well clear of the edge (1.05m) so rifle barrel actually clears the wall on peek!
                val edgeOff = 0.22f
                val peekStep = 1.05f
                tryAddCover(c.minX + edgeOff, c.minZ - pad, 0f, -1f, false, c.minX - peekStep, c.minZ - pad, -1f)
                tryAddCover(c.maxX - edgeOff, c.minZ - pad, 0f, -1f, false, c.maxX + peekStep, c.minZ - pad, 1f)
                tryAddCover(c.minX + edgeOff, c.maxZ + pad, 0f, 1f, false, c.minX - peekStep, c.maxZ + pad, 1f)
                tryAddCover(c.maxX - edgeOff, c.maxZ + pad, 0f, 1f, false, c.maxX + peekStep, c.maxZ + pad, -1f)
                tryAddCover(c.minX - pad, c.minZ + edgeOff, -1f, 0f, false, c.minX - pad, c.minZ - peekStep, 1f)
                tryAddCover(c.minX - pad, c.maxZ - edgeOff, -1f, 0f, false, c.minX - pad, c.maxZ + peekStep, -1f)
                tryAddCover(c.maxX + pad, c.minZ + edgeOff, 1f, 0f, false, c.maxX + pad, c.minZ - peekStep, -1f)
                tryAddCover(c.maxX + pad, c.maxZ - edgeOff, 1f, 0f, false, c.maxX + pad, c.maxZ + peekStep, 1f)
            }
        }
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
        buildCoverNetwork(colliders)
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

    private fun findSafeSpawn(
        rawX: Float, rawZ: Float,
        colliders: List<AABB>,
        playerX: Float, playerZ: Float
    ): Pair<Float, Float>? {
        fun isClear(tx: Float, tz: Float): Boolean {
            if (collidesPoint(tx, tz, 0.72f, colliders)) return false
            val pdx = tx - playerX; val pdz = tz - playerZ
            if (pdx * pdx + pdz * pdz < 25.0f) return false
            for (other in enemies) {
                if (!other.alive) continue
                val edx = tx - other.x; val edz = tz - other.z
                if (edx * edx + edz * edz < 4.84f) return false
            }
            return true
        }
        if (isClear(rawX, rawZ)) return rawX to rawZ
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
        // Weighted toward AGGRESSIVE & TACTICAL soldiers for intense Bodycam firefights
        val roles = arrayOf(AiPersonality.AGGRESSIVE, AiPersonality.TACTICAL, AiPersonality.AGGRESSIVE, AiPersonality.CAUTIOUS)
        for (i in spawnPoints.indices) {
            val (rawX, rawZ) = spawnPoints[i]
            val safe = findSafeSpawn(rawX, rawZ, colliders, playerX, playerZ) ?: continue
            val (sx, sz) = safe

            val kit = if (i % 3 == 2) secondaryFaction else primaryFaction
            val personality = roles[i % roles.size]

            val actor = EnemyActor(
                id = nextActorId++,
                x = sx, z = sz,
                yaw = atan2(playerX - sx, playerZ - sz) + (Random.nextFloat() - 0.5f) * 1.4f,
                faction = kit,
                personality = personality,
                heightScale = 0.94f + Random.nextFloat() * 0.14f,
                buildScale = 0.92f + Random.nextFloat() * 0.16f,
                clothVariantTint = 0.88f + Random.nextFloat() * 0.24f,
                hp = if (kit == FactionKit.SWAT_HEAVY) 125 else 100,
                state = if (i % 3 == 0) AiState.IDLE else AiState.PATROL,
                stateTimer = 1.2f + Random.nextFloat() * 2.5f,
                fireCooldown = 0.35f + Random.nextFloat() * 0.45f,
                strafeDir = if (i % 2 == 0) 1f else -1f
            )
            pickPatrolTarget(actor, colliders)
            actor.ragdoll.poseFromLiving(actor.x, actor.z, actor.yaw, 0f, 0f, 0f)
            enemies.add(actor)
        }
    }

    fun aliveCount(): Int = enemies.count { it.alive }

    /**
     * Hearing & Squad Callout system: alerts nearby NPCs toward sound origin (±1.2m fuzz)
     * without granting wallhack vision.
     */
    fun notifySound(sx: Float, sz: Float, radius: Float) {
        val r2 = radius * radius
        for (e in enemies) {
            if (!e.alive) continue
            val dx = sx - e.x; val dz = sz - e.z
            if (dx * dx + dz * dz <= r2) {
                if (!e.hasDirectSight) {
                    e.lastKnownX = sx + (Random.nextFloat() - 0.5f) * 2.4f
                    e.lastKnownZ = sz + (Random.nextFloat() - 0.5f) * 2.4f
                    e.hasLastKnown = true
                }
                if (e.state == AiState.PATROL || e.state == AiState.IDLE) {
                    e.state = AiState.ALERT
                    e.stateTimer = 0.65f + Random.nextFloat() * 0.55f
                }
            }
        }
    }

    private fun alertNearbySquadmates(spotter: EnemyActor, px: Float, pz: Float) {
        for (ally in enemies) {
            if (!ally.alive || ally.id == spotter.id) continue
            val dx = ally.x - spotter.x; val dz = ally.z - spotter.z
            if (dx * dx + dz * dz <= 144f) { // 12m radio/shout range
                if (!ally.hasDirectSight) {
                    ally.lastKnownX = px + (Random.nextFloat() - 0.5f) * 2.2f
                    ally.lastKnownZ = pz + (Random.nextFloat() - 0.5f) * 2.2f
                    ally.hasLastKnown = true
                    if (ally.state == AiState.PATROL || ally.state == AiState.IDLE) {
                        ally.state = AiState.ALERT
                        ally.stateTimer = 0.55f
                    }
                }
            }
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
                val headY = e.ragdoll.py[JointId.HEAD]
                val headX = e.ragdoll.px[JointId.HEAD]
                val headZ = e.ragdoll.pz[JointId.HEAD]
                val headBox = AABB(headX - 0.17f, headY - 0.16f, headZ - 0.17f, headX + 0.17f, headY + 0.18f, headZ + 0.17f)
                val headHit = headBox.rayIntersect(ox, oy, oz, dx, dy, dz, bestDist)
                if (headHit != null && headHit < bestDist) {
                    bestDist = headHit
                    best = EnemyHitResult(i, true, headHit, JointId.HEAD, ox + dx * headHit, oy + dy * headHit, oz + dz * headHit, false)
                    continue
                }

                val chestX = e.ragdoll.px[JointId.CHEST]
                val chestZ = e.ragdoll.pz[JointId.CHEST]
                val pelvisY = e.ragdoll.py[JointId.PELVIS]
                val torsoBox = AABB(chestX - 0.27f, pelvisY - 0.08f, chestZ - 0.27f, chestX + 0.27f, headY - 0.15f, chestZ + 0.27f)
                val torsoHit = torsoBox.rayIntersect(ox, oy, oz, dx, dy, dz, bestDist)
                if (torsoHit != null && torsoHit < bestDist) {
                    bestDist = torsoHit
                    val hy = oy + dy * torsoHit
                    val joint = if (hy > pelvisY + 0.22f) JointId.CHEST else JointId.PELVIS
                    best = EnemyHitResult(i, false, torsoHit, joint, ox + dx * torsoHit, hy, oz + dz * torsoHit, false)
                    continue
                }

                val legsBox = AABB(e.x - 0.25f, 0.0f, e.z - 0.25f, e.x + 0.25f, pelvisY, e.z + 0.25f)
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
        ragdollForce: Float,
        playerX: Float,
        playerZ: Float
    ): Boolean {
        val e = enemies.getOrNull(hit.enemyIndex) ?: return false

        e.woundJoint = hit.impactJoint
        e.woundRadius = min(0.16f, max(e.woundRadius, if (hit.isHeadshot) 0.11f else 0.14f))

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
        e.lastKnownX = playerX
        e.lastKnownZ = playerZ
        e.hasLastKnown = true
        e.sightReactionTimer = max(e.sightReactionTimer, 0.25f) // Getting shot triggers instant combat adrenaline!
        alertNearbySquadmates(e, playerX, playerZ)

        if (e.hp <= 0) {
            e.alive = false
            e.state = AiState.DEAD
            releaseCover(e)
            e.ragdoll.poseFromLiving(e.x, e.z, e.yaw, e.walkPhase, e.walkAmount, 0f, e.crouchBlend, e.peekLean, 0f)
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
        } else {
            val dist = sqrt((playerX - e.x) * (playerX - e.x) + (playerZ - e.z) * (playerZ - e.z))
            if (dist < 6.0f) {
                // Close range hit: immediately snap-fight back instead of running away!
                releaseCover(e)
                e.state = AiState.COMBAT
                e.stateTimer = 2.6f
                e.burstRemaining = 4
            } else if (e.hp <= e.personality.retreatHpThreshold) {
                e.state = AiState.RETREAT
                e.stateTimer = 2.2f
            } else if (e.state != AiState.TAKE_COVER && e.state != AiState.RELOAD) {
                e.state = AiState.SEEK_COVER
                e.stateTimer = 0f
            }
        }
        return false
    }

    private fun releaseCover(e: EnemyActor) {
        if (e.coverIndex in coverPoints.indices) {
            if (coverPoints[e.coverIndex].occupiedById == e.id) {
                coverPoints[e.coverIndex].occupiedById = -1
            }
        }
        e.coverIndex = -1
    }

    private fun isCoverSafeFrom(
        pt: CoverPoint,
        playerX: Float, playerY: Float, playerZ: Float,
        occluders: List<AABB>
    ): Boolean {
        val coverCheckY = if (pt.isLowCover) 0.88f else 1.45f
        return isSegmentBlocked(pt.x, coverCheckY, pt.z, playerX, playerY, playerZ, occluders)
    }

    /**
     * Verifies that when the soldier pops up / steps out from this cover point,
     * they will ACTUALLY have a clean firing lane at the player!
     */
    private fun canPeekShootFrom(
        pt: CoverPoint,
        playerX: Float, playerY: Float, playerZ: Float,
        occluders: List<AABB>
    ): Boolean {
        val px = if (pt.isLowCover) pt.x else pt.peekX
        val pz = if (pt.isLowCover) pt.z else pt.peekZ
        val py = 1.44f
        if (isPointInsideAny(px, py, pz, occluders)) return false
        return !isSegmentBlocked(px, py, pz, playerX, playerY - 0.12f, playerZ, occluders)
    }

    private fun findBestCover(
        e: EnemyActor,
        playerX: Float, playerY: Float, playerZ: Float,
        occluders: List<AABB>,
        preferFarther: Boolean
    ): Int {
        var bestIdx = -1
        var bestScore = Float.NEGATIVE_INFINITY

        for (i in coverPoints.indices) {
            val pt = coverPoints[i]
            if (pt.occupiedById != -1 && pt.occupiedById != e.id) continue

            val distToNpc = sqrt((pt.x - e.x) * (pt.x - e.x) + (pt.z - e.z) * (pt.z - e.z))
            if (distToNpc > 15.0f) continue

            val distToPlayer = sqrt((pt.x - playerX) * (pt.x - playerX) + (pt.z - playerZ) * (pt.z - playerZ))
            if (distToPlayer < 4.5f || distToPlayer > 26f) continue

            if (!isCoverSafeFrom(pt, playerX, playerY, playerZ, occluders)) continue

            // Huge bonus if this cover also gives a valid clean peek shot!
            val hasPeekShot = canPeekShootFrom(pt, playerX, playerY, playerZ, occluders)
            if (!preferFarther && !hasPeekShot) continue

            var score = -distToNpc * 1.45f + (if (hasPeekShot) 4.0f else 0f)
            if (preferFarther) {
                score += distToPlayer * 1.2f
            } else {
                val idealDist = if (e.personality == AiPersonality.AGGRESSIVE) 8.0f else 12.0f
                score -= abs(distToPlayer - idealDist) * 0.40f
            }
            if (score > bestScore) {
                bestScore = score
                bestIdx = i
            }
        }
        return bestIdx
    }

    private fun pickPatrolTarget(e: EnemyActor, colliders: List<AABB>) {
        for (attempt in 0 until 8) {
            val ang = Random.nextFloat() * (2f * PI.toFloat())
            val dist = 3.0f + Random.nextFloat() * 5.5f
            val tx = e.homeX + cos(ang) * dist
            val tz = e.homeZ + sin(ang) * dist
            if (!collidesPoint(tx, tz, 0.55f, colliders)) {
                e.targetX = tx
                e.targetZ = tz
                return
            }
        }
        e.targetX = e.homeX
        e.targetZ = e.homeZ
    }

    /**
     * Strict 3D Vision Check (zero wallhack, fast close-range awareness):
     * - Within 4.2m with unobstructed LOS, soldier instantly notices player's presence even peripherally
     * - Beyond 4.2m, enforces realistic forward FOV cone
     * - Strictly occluded by EVERY wall, pillar, door, floor slab, stair & roof!
     */
    private fun canSeePlayer(
        e: EnemyActor,
        playerX: Float, playerY: Float, playerZ: Float,
        occluders: List<AABB>
    ): Boolean {
        val eyeX = e.ragdoll.px[JointId.HEAD]
        val eyeY = e.ragdoll.py[JointId.HEAD]
        val eyeZ = e.ragdoll.pz[JointId.HEAD]

        val dx = playerX - eyeX
        val dy = playerY - eyeY
        val dz = playerZ - eyeZ
        val dist = sqrt(dx * dx + dy * dy + dz * dz)
        if (dist > 30f || dist < 0.05f) return false

        // Beyond 4.2m, check forward vision cone (within 4.2m, peripheral/close proximity detects player if LOS is clear!)
        if (dist > 4.2f) {
            val horizDist = sqrt(dx * dx + dz * dz).coerceAtLeast(0.01f)
            val fwdX = sin(e.yaw); val fwdZ = cos(e.yaw)
            val dot = (fwdX * dx + fwdZ * dz) / horizDist
            val minDot = when (e.state) {
                AiState.PATROL, AiState.IDLE -> 0.32f      // ~142 deg FOV
                AiState.ALERT, AiState.SEARCH -> 0.05f     // ~174 deg scanning FOV
                else -> -0.25f                             // Active combat awareness
            }
            if (dot < minDot) return false
        }

        if (isPointInsideAny(eyeX, eyeY, eyeZ, occluders)) return false

        // Strict wall/floor/door occlusion check (eye-to-eye or eye-to-chest)
        val eyeClear = !isSegmentBlocked(eyeX, eyeY, eyeZ, playerX, playerY, playerZ, occluders)
        if (eyeClear) return true
        return !isSegmentBlocked(eyeX, eyeY, eyeZ, playerX, playerY - 0.35f, playerZ, occluders)
    }

    /**
     * Improved obstacle-avoiding movement steering with multi-angle wall detour
     * so NPCs smoothly navigate around corners, crates & columns without getting stuck.
     */
    private fun steerToward(
        e: EnemyActor,
        goalX: Float, goalZ: Float,
        speed: Float, dt: Float,
        colliders: List<AABB>,
        faceMovement: Boolean
    ): Float {
        val dx = goalX - e.x
        val dz = goalZ - e.z
        val dist = sqrt(dx * dx + dz * dz)
        if (dist < 0.15f) {
            e.stuckTimer = 0f
            return 0f
        }

        var dirX = dx / dist
        var dirZ = dz / dist

        // Keep squadmates nicely spaced so they never clump together
        for (other in enemies) {
            if (!other.alive || other.id == e.id) continue
            val ax = e.x - other.x; val az = e.z - other.z
            val aDistSq = ax * ax + az * az
            if (aDistSq in 0.001f..2.56f) {
                val aDist = sqrt(aDistSq)
                val push = (1.6f - aDist) * 0.90f
                dirX += (ax / aDist) * push
                dirZ += (az / aDist) * push
            }
        }

        val len = sqrt(dirX * dirX + dirZ * dirZ).coerceAtLeast(0.01f)
        dirX /= len; dirZ /= len

        val prevX = e.x; val prevZ = e.z
        val step = min(dist, speed * e.personality.moveSpeedMult * dt)

        // Try direct movement first (axis-sliding), then detour angles (±45°, ±85°) if blocked!
        val nx = e.x + dirX * step
        val nz = e.z + dirZ * step
        val movedX = !collidesPoint(nx, e.z, 0.48f, colliders)
        val movedZ = !collidesPoint(e.x, nz, 0.48f, colliders)
        if (movedX) e.x = nx
        if (movedZ) e.z = nz

        if (!movedX || !movedZ) {
            val actual1 = sqrt((e.x - prevX) * (e.x - prevX) + (e.z - prevZ) * (e.z - prevZ))
            if (actual1 < step * 0.35f) {
                val baseAng = atan2(dirZ, dirX)
                val s = e.strafeDir
                val angles = floatArrayOf(s * 0.78f, -s * 0.78f, s * 1.45f, -s * 1.45f)
                for (off in angles) {
                    val tx = prevX + cos(baseAng + off) * step
                    val tz = prevZ + sin(baseAng + off) * step
                    if (!collidesPoint(tx, tz, 0.48f, colliders)) {
                        e.x = tx; e.z = tz
                        break
                    }
                }
            }
        }

        val actualDist = sqrt((e.x - prevX) * (e.x - prevX) + (e.z - prevZ) * (e.z - prevZ))
        if (actualDist < step * 0.25f) {
            e.stuckTimer += dt
        } else {
            e.stuckTimer = max(0f, e.stuckTimer - dt * 2f)
        }

        if (faceMovement && actualDist > 0.005f) {
            turnToward(e, atan2(e.x - prevX, e.z - prevZ), dt * 8.0f)
        }
        return actualDist / dt
    }

    private fun turnToward(e: EnemyActor, targetYaw: Float, rate: Float) {
        var diff = targetYaw - e.yaw
        while (diff > PI) diff -= (2.0 * PI).toFloat()
        while (diff < -PI) diff += (2.0 * PI).toFloat()
        e.yaw += diff * min(1f, rate)
    }

    /**
     * Fires a physically raycasted bullet from the enemy's gun muzzle.
     * Aggressive & lethal at close/medium range, while strictly honoring EVERY wall & occluder!
     */
    private fun tryFireBurst(
        e: EnemyActor,
        playerX: Float, playerY: Float, playerZ: Float,
        playerSpeed: Float,
        movedSpeed: Float,
        occluders: List<AABB>,
        onEnemyFired: (EnemyShotEvent) -> Unit
    ): Boolean {
        if (e.fireCooldown > 0f) return false

        val distSq = (playerX - e.x) * (playerX - e.x) + (playerZ - e.z) * (playerZ - e.z)
        // Fast CQB reflex (0.12s when < 6m, 0.22s at medium/long range)
        val requiredReaction = if (distSq < 36f) 0.12f else 0.22f
        if (e.sightReactionTimer < requiredReaction) return false

        if (e.magAmmo <= 0) {
            e.state = AiState.RELOAD
            e.reloadTimer = 1.95f
            return false
        }

        // 1. Live LOS verification right at firing instant (zero stale cache!)
        if (!canSeePlayer(e, playerX, playerY, playerZ, occluders)) {
            e.hasDirectSight = false
            e.sightReactionTimer = 0f
            return false
        }

        // Require soldier to be roughly aiming toward the player before pulling trigger
        val desiredYaw = atan2(playerX - e.x, playerZ - e.z)
        var yawErr = desiredYaw - e.yaw
        while (yawErr > PI) yawErr -= (2.0 * PI).toFloat()
        while (yawErr < -PI) yawErr += (2.0 * PI).toFloat()
        if (abs(yawErr) > 0.55f) return false

        // 2. Compute exact barrel muzzle and verify it is NOT clipped into a wall
        val chestX = e.ragdoll.px[JointId.CHEST]
        val chestY = e.ragdoll.py[JointId.CHEST]
        val chestZ = e.ragdoll.pz[JointId.CHEST]
        val gx = e.ragdoll.px[JointId.HAND_R] + sin(e.yaw) * 0.45f
        val gy = e.ragdoll.py[JointId.HAND_R] + 0.06f
        val gz = e.ragdoll.pz[JointId.HAND_R] + cos(e.yaw) * 0.45f

        if (isPointInsideAny(gx, gy, gz, occluders)) return false
        if (isSegmentBlocked(chestX, chestY, chestZ, gx, gy, gz, occluders)) return false

        // 3. Check firing lane to player chest first, then exposed head (if player is peeking over low cover)
        val chestTargetY = playerY - 0.18f
        val headTargetY = playerY - 0.03f
        val aimY = when {
            !isSegmentBlocked(gx, gy, gz, playerX, chestTargetY, playerZ, occluders) -> chestTargetY
            !isSegmentBlocked(gx, gy, gz, playerX, headTargetY, playerZ, occluders) -> headTargetY
            else -> return false // Strictly blocked by solid wall/cover — NEVER shoot through wall!
        }

        // 4. Fire aggressive punchy burst!
        e.magAmmo--
        e.burstRemaining = max(0, e.burstRemaining - 1)
        val isCqb = distSq < 36f
        e.fireCooldown = when {
            e.burstRemaining > 0 -> (if (isCqb) 0.11f else 0.13f) + Random.nextFloat() * 0.05f
            isCqb -> 0.38f + Random.nextFloat() * 0.25f
            else -> 0.55f + Random.nextFloat() * 0.35f
        }
        e.muzzleFlashTimer = 0.08f

        val toPx = playerX - gx
        val toPy = aimY - gy
        val toPz = playerZ - gz
        val distToPlayer = sqrt(toPx * toPx + toPy * toPy + toPz * toPz).coerceAtLeast(0.1f)

        // Realistic lethal close-range accuracy scaling down smoothly with distance & movement
        val baseAcc = if (distToPlayer < 4.5f) 0.54f else 0.40f
        val distPenalty = distToPlayer * 0.011f
        val movePenalty = movedSpeed * 0.045f + playerSpeed * 0.025f
        val hitChance = (baseAcc - distPenalty - movePenalty).coerceIn(0.06f, 0.52f)
        var didHit = Random.nextFloat() < hitChance

        var targetX = playerX
        var targetY = aimY
        var targetZ = playerZ
        if (!didHit) {
            val spreadScale = (0.45f + distToPlayer * 0.040f).coerceAtMost(1.65f)
            targetX += (Random.nextFloat() - 0.5f) * 2f * spreadScale
            targetY += (Random.nextFloat() - 0.5f) * 0.95f
            targetZ += (Random.nextFloat() - 0.5f) * 2f * spreadScale
        }

        val bdx = targetX - gx; val bdy = targetY - gy; val bdz = targetZ - gz
        val bLen = sqrt(bdx * bdx + bdy * bdy + bdz * bdz).coerceAtLeast(0.01f)
        val ux = bdx / bLen; val uy = bdy / bLen; val uz = bdz / bLen
        val traceMaxDist = if (didHit) distToPlayer else (distToPlayer + 14f)

        var wallHit: AABB.RayHit? = null
        var bestWallDist = traceMaxDist
        for (c in occluders) {
            val h = c.rayIntersectWithNormal(gx, gy, gz, ux, uy, uz, bestWallDist)
            if (h != null && h.dist < bestWallDist) {
                bestWallDist = h.dist
                wallHit = h
            }
        }

        if (wallHit != null && wallHit.dist < distToPlayer - 0.15f) {
            didHit = false
        }

        val finalDist = if (didHit) distToPlayer else bestWallDist
        onEnemyFired(
            EnemyShotEvent(
                startX = gx, startY = gy, startZ = gz,
                endX = gx + ux * finalDist, endY = gy + uy * finalDist, endZ = gz + uz * finalDist,
                hitPlayer = didHit,
                hitWall = (!didHit && wallHit != null),
                wallNx = wallHit?.nx ?: 0f,
                wallNy = wallHit?.ny ?: 1f,
                wallNz = wallHit?.nz ?: 0f
            )
        )
        return true
    }

    fun update(
        dt: Float,
        playerX: Float,
        playerY: Float,
        playerZ: Float,
        playerSpeed: Float,
        colliders: List<AABB>,
        occluders: List<AABB>,
        onEnemyFired: (EnemyShotEvent) -> Unit,
        onBodyHitFloor: (x: Float, z: Float, isHeadshot: Boolean) -> Unit,
        onRifleClatter: (x: Float, z: Float) -> Unit
    ) {
        for (e in enemies) {
            if (e.muzzleFlashTimer > 0f) e.muzzleFlashTimer = max(0f, e.muzzleFlashTimer - dt)
            if (e.hitFlinch > 0f) e.hitFlinch = max(0f, e.hitFlinch - dt * 4.5f)
            if (e.fireCooldown > 0f) e.fireCooldown = max(0f, e.fireCooldown - dt)
            if (e.coverSwitchCooldown > 0f) e.coverSwitchCooldown = max(0f, e.coverSwitchCooldown - dt)

            if (!e.alive || e.state == AiState.DEAD) {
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

            val distToPlayer = sqrt((playerX - e.x) * (playerX - e.x) + (playerZ - e.z) * (playerZ - e.z))

            // Instant think at close range (< 8m), throttled only for far NPCs (> 26m)
            e.aiThinkTimer -= dt
            val shouldThink = e.aiThinkTimer <= 0f || distToPlayer < 7.5f
            if (shouldThink) {
                e.aiThinkTimer = if (distToPlayer > 26f) 0.14f else 0.04f
                val prevSight = e.hasDirectSight
                e.hasDirectSight = canSeePlayer(e, playerX, playerY, playerZ, occluders)
                if (e.hasDirectSight && !prevSight) {
                    alertNearbySquadmates(e, playerX, playerZ)
                }
            }

            val seesPlayer = e.hasDirectSight
            if (seesPlayer) {
                e.lastKnownX = playerX
                e.lastKnownZ = playerZ
                e.hasLastKnown = true
                e.timeSinceSeenPlayer = 0f
                e.sightReactionTimer = min(2.0f, e.sightReactionTimer + dt)
            } else {
                e.timeSinceSeenPlayer += dt
                e.sightReactionTimer = max(0f, e.sightReactionTimer - dt * 1.8f)
            }

            // CLOSE-QUARTERS EMERGENCY OVERRIDE:
            // If player rushes within 5.5m with unobstructed LOS, soldier NEVER ignores them or runs away blindly —
            // they snap-engage immediately in aggressive CQB COMBAT!
            if (seesPlayer && distToPlayer < 5.5f && e.state != AiState.COMBAT && e.state != AiState.RELOAD) {
                releaseCover(e)
                e.state = AiState.COMBAT
                e.stateTimer = 2.6f
                if (e.burstRemaining <= 0) e.burstRemaining = 3 + Random.nextInt(3)
            }

            var targetCrouch = 0f
            var targetLean = 0f
            var reloadDip = 0f
            var movedSpeed = 0f
            e.stateTimer -= dt

            when (e.state) {
                AiState.PATROL -> {
                    movedSpeed = steerToward(e, e.targetX, e.targetZ, 1.55f, dt, colliders, faceMovement = true)
                    if (seesPlayer) {
                        enterEngagement(e, distToPlayer)
                    } else if (e.stuckTimer > 0.8f || sqrt((e.targetX - e.x) * (e.targetX - e.x) + (e.targetZ - e.z) * (e.targetZ - e.z)) < 0.6f || e.stateTimer <= 0f) {
                        e.stuckTimer = 0f
                        e.state = AiState.IDLE
                        e.stateTimer = 1.4f + Random.nextFloat() * 1.8f
                    }
                }

                AiState.IDLE -> {
                    e.yaw += sin(e.stateTimer * 1.6f) * dt * 0.65f
                    if (seesPlayer) {
                        enterEngagement(e, distToPlayer)
                    } else if (e.stateTimer <= 0f) {
                        pickPatrolTarget(e, colliders)
                        e.state = AiState.PATROL
                        e.stateTimer = 4.5f + Random.nextFloat() * 3.5f
                    }
                }

                AiState.ALERT -> {
                    turnToward(e, atan2(e.lastKnownX - e.x, e.lastKnownZ - e.z), dt * 11.0f)
                    if (seesPlayer) {
                        enterEngagement(e, distToPlayer)
                    } else if (e.stateTimer <= 0f) {
                        e.state = AiState.SEARCH
                        e.stateTimer = 7.5f
                    }
                }

                AiState.SEEK_COVER -> {
                    if (e.coverIndex !in coverPoints.indices) {
                        val best = findBestCover(e, playerX, playerY, playerZ, occluders, preferFarther = false)
                        if (best >= 0) {
                            e.coverIndex = best
                            coverPoints[best].occupiedById = e.id
                            e.stuckTimer = 0f
                        } else {
                            e.state = AiState.COMBAT
                            e.stateTimer = 2.6f
                        }
                    }
                    if (e.coverIndex in coverPoints.indices) {
                        val cp = coverPoints[e.coverIndex]
                        // Run to cover while keeping weapon raised toward player & firing suppressive bursts!
                        movedSpeed = steerToward(e, cp.x, cp.z, 3.25f, dt, colliders, faceMovement = !seesPlayer)
                        if (seesPlayer) {
                            turnToward(e, atan2(playerX - e.x, playerZ - e.z), dt * 12.0f)
                            if (e.burstRemaining <= 0) e.burstRemaining = 2 + Random.nextInt(2)
                            tryFireBurst(e, playerX, playerY, playerZ, playerSpeed, movedSpeed, occluders, onEnemyFired)
                        }
                        val dCov = sqrt((cp.x - e.x) * (cp.x - e.x) + (cp.z - e.z) * (cp.z - e.z))
                        if (dCov < 0.55f) {
                            e.stuckTimer = 0f
                            e.failedPeekShots = 0
                            e.state = AiState.TAKE_COVER
                            e.stateTimer = e.personality.coverWaitSec + Random.nextFloat() * 0.7f
                        } else if (e.stuckTimer > 0.85f || e.stateTimer < -3.2f) {
                            // Never get stuck on geometry — switch straight to aggressive combat!
                            releaseCover(e)
                            e.stuckTimer = 0f
                            e.coverSwitchCooldown = 2.5f
                            e.state = AiState.COMBAT
                            e.stateTimer = 2.8f
                        }
                    }
                }

                AiState.TAKE_COVER -> {
                    val cp = coverPoints.getOrNull(e.coverIndex)
                    if (cp == null) {
                        e.state = AiState.COMBAT
                        e.stateTimer = 2.0f
                    } else {
                        targetCrouch = if (cp.isLowCover) 1.0f else 0.20f
                        turnToward(e, atan2(e.lastKnownX - e.x, e.lastKnownZ - e.z), dt * 8.0f)
                        // Pre-charge tactical alertness behind cover so peeking fires fast!
                        e.sightReactionTimer = max(e.sightReactionTimer, 0.16f)

                        if (shouldThink && !isCoverSafeFrom(cp, playerX, playerY, playerZ, occluders)) {
                            releaseCover(e)
                            if (e.hp <= e.personality.retreatHpThreshold) {
                                e.state = AiState.RETREAT
                                e.stateTimer = 2.0f
                            } else {
                                e.state = AiState.COMBAT
                                e.stateTimer = 2.2f
                            }
                        } else if (e.magAmmo <= 4) {
                            e.state = AiState.RELOAD
                            e.reloadTimer = 1.95f
                        } else if (e.timeSinceSeenPlayer > e.personality.pushThresholdSec) {
                            // Player is hiding — actively push & flank their last known position!
                            releaseCover(e)
                            e.state = AiState.SEARCH
                            e.stateTimer = 8.0f
                        } else if (e.stateTimer <= 0f) {
                            e.state = AiState.PEEK
                            e.burstRemaining = 3 + Random.nextInt(3)
                            e.stateTimer = (1.35f + Random.nextFloat() * 0.75f) * e.personality.peekDurationScale
                        }
                    }
                }

                AiState.PEEK -> {
                    val cp = coverPoints.getOrNull(e.coverIndex)
                    if (cp == null) {
                        e.state = AiState.COMBAT
                        e.stateTimer = 2.0f
                    } else {
                        if (cp.isLowCover) {
                            targetCrouch = 0.0f
                            targetLean = 0.0f
                        } else {
                            targetCrouch = 0.10f
                            targetLean = cp.leanDir
                            movedSpeed = steerToward(e, cp.peekX, cp.peekZ, 2.8f, dt, colliders, faceMovement = false)
                        }
                        turnToward(e, atan2(e.lastKnownX - e.x, e.lastKnownZ - e.z), dt * 13.0f)

                        val readyToShoot = if (cp.isLowCover) (e.crouchBlend < 0.40f) else (abs(e.peekLean) > 0.35f)
                        if (seesPlayer && readyToShoot) {
                            val fired = tryFireBurst(e, playerX, playerY, playerZ, playerSpeed, movedSpeed, occluders, onEnemyFired)
                            if (fired) e.failedPeekShots = 0
                        } else if (readyToShoot && !seesPlayer && e.stateTimer < 0.75f) {
                            // Peek angle has no shot on player — abandon useless cover and flank/push!
                            e.failedPeekShots++
                            if (e.failedPeekShots >= 2) {
                                releaseCover(e)
                                e.state = AiState.SEARCH
                                e.stateTimer = 6.5f
                            }
                        }

                        if (e.magAmmo <= 0) {
                            e.state = AiState.RELOAD
                            e.reloadTimer = 1.95f
                        } else if (e.stateTimer <= 0f || e.burstRemaining <= 0) {
                            e.state = AiState.TAKE_COVER
                            e.stateTimer = e.personality.coverWaitSec + Random.nextFloat() * 0.75f
                        }
                    }
                }

                AiState.COMBAT -> {
                    turnToward(e, atan2(e.lastKnownX - e.x, e.lastKnownZ - e.z), dt * 15.0f)
                    if (seesPlayer) {
                        e.strafeSwapTimer -= dt
                        if (e.strafeSwapTimer <= 0f) {
                            e.strafeSwapTimer = 1.1f + Random.nextFloat() * 1.4f
                            e.strafeDir = -e.strafeDir
                        }

                        val toPx = playerX - e.x; val toPz = playerZ - e.z
                        val d = sqrt(toPx * toPx + toPz * toPz).coerceAtLeast(0.1f)
                        val nx = toPx / d; val nz = toPz / d
                        val sx = -nz * e.strafeDir; val sz = nx * e.strafeDir

                        // Dynamic aggressive CQB positioning:
                        // - Too close (< 2.5m): backpedal + strafe so rifle clears cleanly while shooting
                        // - Mid-far (> 9m) & AGGRESSIVE: push forward at an angle to close distance!
                        // - Ideal range: aggressive lateral strafe
                        val radialPush = when {
                            d < 2.6f -> -1.4f
                            d > 8.5f && e.personality == AiPersonality.AGGRESSIVE -> 1.5f
                            d > 14.0f -> 1.2f
                            else -> 0.2f
                        }
                        val goalX = e.x + sx * 2.2f + nx * radialPush
                        val goalZ = e.z + sz * 2.2f + nz * radialPush
                        movedSpeed = steerToward(e, goalX, goalZ, 2.25f, dt, colliders, faceMovement = false)

                        if (e.burstRemaining <= 0) e.burstRemaining = 3 + Random.nextInt(3)
                        tryFireBurst(e, playerX, playerY, playerZ, playerSpeed, movedSpeed, occluders, onEnemyFired)

                        // After firing a solid burst at medium range (> 6.5m), dip into tactical cover
                        if (distToPlayer > 6.5f && e.stateTimer <= 0f && e.coverSwitchCooldown <= 0f && Random.nextFloat() < e.personality.coverPreference) {
                            e.state = AiState.SEEK_COVER
                            e.stateTimer = 0f
                        }
                    } else {
                        // Lost sight -> aggressively push/flank toward last known position!
                        e.state = AiState.SEARCH
                        e.stateTimer = 8.0f
                    }
                }

                AiState.RELOAD -> {
                    targetCrouch = 1.0f
                    val cp = coverPoints.getOrNull(e.coverIndex)
                    if (cp != null) {
                        steerToward(e, cp.x, cp.z, 2.2f, dt, colliders, faceMovement = false)
                    } else if (seesPlayer) {
                        // Back away while reloading in open
                        val ax = e.x - playerX; val az = e.z - playerZ
                        val d = sqrt(ax * ax + az * az).coerceAtLeast(0.1f)
                        movedSpeed = steerToward(e, e.x + (ax / d) * 2.5f, e.z + (az / d) * 2.5f, 1.8f, dt, colliders, faceMovement = false)
                    }
                    e.reloadTimer -= dt
                    reloadDip = sin(((1.95f - e.reloadTimer) / 1.95f).coerceIn(0f, 1f) * PI.toFloat())
                    if (e.reloadTimer <= 0f) {
                        e.magAmmo = 26
                        e.burstRemaining = 4
                        e.state = if (distToPlayer < 6.5f || e.coverIndex !in coverPoints.indices) AiState.COMBAT else AiState.TAKE_COVER
                        e.stateTimer = 0.45f
                    }
                }

                AiState.SEARCH -> {
                    if (seesPlayer) {
                        enterEngagement(e, distToPlayer)
                    } else {
                        // Flanking offset while pushing toward player's last known position
                        val toLx = e.lastKnownX - e.x; val toLz = e.lastKnownZ - e.z
                        val dLast = sqrt(toLx * toLx + toLz * toLz).coerceAtLeast(0.1f)
                        val flankOff = if (dLast > 4.0f) e.strafeDir * 1.8f else 0f
                        val goalX = e.lastKnownX + (-toLz / dLast) * flankOff
                        val goalZ = e.lastKnownZ + (toLx / dLast) * flankOff

                        movedSpeed = steerToward(e, goalX, goalZ, 2.65f, dt, colliders, faceMovement = true)
                        if (dLast < 1.5f || e.stuckTimer > 1.2f || e.stateTimer <= 0f) {
                            e.stuckTimer = 0f
                            e.hasLastKnown = false
                            pickPatrolTarget(e, colliders)
                            e.state = AiState.PATROL
                            e.stateTimer = 4.0f
                        }
                    }
                }

                AiState.RETREAT -> {
                    releaseCover(e)
                    val farCover = findBestCover(e, playerX, playerY, playerZ, occluders, preferFarther = true)
                    if (farCover >= 0) {
                        e.coverIndex = farCover
                        coverPoints[farCover].occupiedById = e.id
                        e.state = AiState.SEEK_COVER
                        e.stateTimer = 0f
                    } else {
                        val ax = e.x - playerX; val az = e.z - playerZ
                        val d = sqrt(ax * ax + az * az).coerceAtLeast(0.1f)
                        movedSpeed = steerToward(e, e.x + (ax / d) * 4f, e.z + (az / d) * 4f, 3.1f, dt, colliders, faceMovement = !seesPlayer)
                        if (seesPlayer) {
                            turnToward(e, atan2(playerX - e.x, playerZ - e.z), dt * 12f)
                            tryFireBurst(e, playerX, playerY, playerZ, playerSpeed, movedSpeed, occluders, onEnemyFired)
                        }
                        if (e.stateTimer <= 0f) {
                            e.state = AiState.COMBAT
                            e.stateTimer = 2.0f
                        }
                    }
                }

                AiState.DEAD -> Unit
            }

            e.crouchBlend += (targetCrouch - e.crouchBlend) * min(1f, dt * 10.0f)
            e.peekLean += (targetLean - e.peekLean) * min(1f, dt * 10.0f)

            val targetWalk = (movedSpeed / 1.5f).coerceIn(0f, 1f)
            e.walkAmount += (targetWalk - e.walkAmount) * min(1f, dt * 10f)
            if (movedSpeed > 0.05f) {
                e.walkPhase += movedSpeed * dt * 4.2f
            }

            e.ragdoll.poseFromLiving(
                x = e.x, z = e.z, yaw = e.yaw,
                walkPhase = e.walkPhase, walkAmount = e.walkAmount,
                hitFlinch = e.hitFlinch,
                crouchBlend = e.crouchBlend,
                peekLean = e.peekLean,
                reloadDip = reloadDip
            )
        }
    }

    /**
     * Decides aggressive combat vs tactical cover on first visual contact:
     * - Close (< 7m) or AGGRESSIVE rusher: fight IMMEDIATELY in COMBAT!
     * - Medium/long range with tactical cover preference: move to cover while laying suppressive fire!
     */
    private fun enterEngagement(e: EnemyActor, distToPlayer: Float) {
        e.stuckTimer = 0f
        if (distToPlayer < 7.0f || e.coverSwitchCooldown > 0f || Random.nextFloat() > e.personality.coverPreference) {
            e.state = AiState.COMBAT
            e.stateTimer = 1.8f + Random.nextFloat() * 1.4f
            e.burstRemaining = 3 + Random.nextInt(3)
        } else {
            e.state = AiState.SEEK_COVER
            e.stateTimer = 0f
            e.burstRemaining = 2 + Random.nextInt(2)
        }
    }

    private fun isSegmentBlocked(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        occluders: List<AABB>
    ): Boolean {
        val dx = x1 - x0; val dy = y1 - y0; val dz = z1 - z0
        val dist = sqrt(dx * dx + dy * dy + dz * dz)
        if (dist < 0.02f) return false
        val inv = 1f / dist
        val ux = dx * inv; val uy = dy * inv; val uz = dz * inv
        val checkDist = max(0.01f, dist - 0.06f)
        for (c in occluders) {
            if (c.intersectsSegment(x0, y0, z0, ux, uy, uz, checkDist)) return true
        }
        return false
    }

    private fun isPointInsideAny(x: Float, y: Float, z: Float, occluders: List<AABB>): Boolean {
        for (c in occluders) {
            if (c.containsPoint(x, y, z, pad = 0.02f)) return true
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
