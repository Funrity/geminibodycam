package com.bodycam.mobile

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 6 genuinely distinct 3D faction kits (different helmets, masks, vests, packs & silhouettes).
 */
enum class FactionKit(
    val clothTint: FloatArray,
    val gearTint: FloatArray,
    val visorTint: FloatArray,
    val visorGlowing: Boolean
) {
    SWAT_HEAVY(floatArrayOf(0.55f, 0.62f, 0.78f), floatArrayOf(0.45f, 0.48f, 0.56f), floatArrayOf(0.28f, 0.48f, 0.65f), false),
    SCAVENGER(floatArrayOf(0.88f, 0.82f, 0.70f), floatArrayOf(0.75f, 0.66f, 0.52f), floatArrayOf(0.1f, 0.1f, 0.1f), false),
    NIGHT_OPS(floatArrayOf(0.42f, 0.45f, 0.48f), floatArrayOf(0.38f, 0.40f, 0.44f), floatArrayOf(0.20f, 0.92f, 0.48f), true),
    CBRN_HAZMAT(floatArrayOf(0.95f, 0.86f, 0.52f), floatArrayOf(0.45f, 0.48f, 0.45f), floatArrayOf(0.72f, 0.64f, 0.22f), false),
    PMC_CONTRACTOR(floatArrayOf(0.78f, 0.76f, 0.72f), floatArrayOf(0.96f, 0.84f, 0.64f), floatArrayOf(0.35f, 0.35f, 0.38f), false),
    MILITIA_WOODLAND(floatArrayOf(0.62f, 0.76f, 0.55f), floatArrayOf(0.72f, 0.64f, 0.48f), floatArrayOf(0.15f, 0.15f, 0.15f), false)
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
    var hitFlashTimer: Float = 0f,
    var hitFlinch: Float = 0f,
    var bloodStain: Float = 0f,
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

    fun buildEnemyMeshes(): EnemyMeshes {
        val factionMap = HashMap<FactionKit, FactionMeshSet>()
        for (kit in FactionKit.values()) {
            factionMap[kit] = buildFactionKitMeshes(kit)
        }

        // Anatomical tapered limbs shared across skeletons (scaled per soldier buildScale!)
        val uArm = MeshAccumulator()
        uArm.addEllipsoid(0f, 0.04f, 0f, 0.072f, 0.085f, 0.072f, 6, 8)
        uArm.addCylinder(0f, 0.0f, 0f, 0f, 1.0f, 0f, 0.068f, 0.055f, 10, uvScale = 2.5f)
        uArm.addEllipsoid(0f, 0.98f, 0f, 0.056f, 0.068f, 0.056f, 5, 8)

        val fArm = MeshAccumulator()
        fArm.addCylinder(0f, 0.0f, 0f, 0f, 0.82f, 0f, 0.055f, 0.042f, 10, uvScale = 2.5f)
        fArm.addEllipsoid(0f, 0.96f, 0f, 0.044f, 0.092f, 0.050f, 6, 8)

        val thigh = MeshAccumulator()
        thigh.addEllipsoid(0f, 0.04f, 0f, 0.095f, 0.11f, 0.095f, 6, 10)
        thigh.addCylinder(0f, 0.0f, 0f, 0f, 1.0f, 0f, 0.094f, 0.072f, 10, uvScale = 2.2f)
        thigh.addBox(-0.102f, 0.34f, -0.045f, 0.102f, 0.64f, 0.045f, 3.0f)

        val shinC = MeshAccumulator()
        val shinG = MeshAccumulator()
        shinC.addCylinder(0f, 0.0f, 0f, 0f, 0.78f, 0f, 0.072f, 0.054f, 10, uvScale = 2.2f)
        shinG.addEllipsoid(0f, 0.05f, 0.068f, 0.060f, 0.092f, 0.036f, 6, 8)
        shinG.addCylinder(0f, 0.74f, 0f, 0f, 1.02f, 0f, 0.058f, 0.062f, 10)
        shinG.addBox(-0.056f, 0.92f, -0.075f, 0.056f, 1.06f, 0.165f, 3.0f)

        // Detailed enemy carbine
        val rMetal = MeshAccumulator()
        val rPoly = MeshAccumulator()
        val rFlash = MeshAccumulator()
        rMetal.addBox(-0.022f, -0.035f, -0.06f, 0.022f, 0.035f, 0.22f, 3.5f)
        rMetal.addCylinder(0f, 0.008f, 0.22f, 0f, 0.008f, 0.66f, 0.014f, 0.012f, 10)
        rMetal.addCylinder(0f, 0.008f, 0.66f, 0f, 0.008f, 0.78f, 0.020f, 0.020f, 10)
        rMetal.addBox(-0.020f, 0.035f, 0.02f, 0.020f, 0.085f, 0.14f, 3.5f)
        rPoly.addBox(-0.026f, -0.024f, 0.22f, 0.026f, 0.032f, 0.50f, 3.5f)
        rPoly.addBox(-0.015f, -0.185f, 0.11f, 0.015f, -0.032f, 0.185f, 3.5f)
        rPoly.addCylinder(0f, -0.032f, 0.01f, 0f, -0.135f, -0.025f, 0.016f, 0.018f, 8)
        rPoly.addBox(-0.022f, -0.042f, -0.28f, 0.022f, 0.028f, -0.06f, 3.5f)

        rFlash.addCylinder(0f, 0.008f, 0.78f, 0f, 0.008f, 0.98f, 0.038f, 0.005f, 8)
        rFlash.addCylinder(-0.09f, 0.008f, 0.80f, 0.09f, 0.008f, 0.80f, 0.014f, 0.014f, 6)
        rFlash.addCylinder(0f, -0.082f, 0.80f, 0f, 0.098f, 0.80f, 0.014f, 0.014f, 6)

        return EnemyMeshes(
            factionSets = factionMap,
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

    private fun buildFactionKitMeshes(kit: FactionKit): FactionMeshSet {
        val face = MeshAccumulator()
        val headGear = MeshAccumulator()
        val visor = MeshAccumulator()
        val tCloth = MeshAccumulator()
        val tGear = MeshAccumulator()

        // Base sculpted human head & neck + jaw/nose structure
        face.addCylinder(0f, 0.05f, 0f, 0f, 0.45f, 0f, 0.066f, 0.060f, 10)
        face.addEllipsoid(0f, 0.72f, 0.01f, 0.094f, 0.125f, 0.106f, 8, 12)
        face.addEllipsoid(0f, 0.62f, 0.045f, 0.062f, 0.068f, 0.072f, 6, 8) // Sculpted jaw/chin

        // Base human torso + pelvis
        tCloth.addCylinder(0f, 0.0f, 0f, 0f, 1.04f, 0f, 0.155f, 0.185f, 12, uvScale = 2.0f)
        tCloth.addEllipsoid(0f, 0.96f, 0f, 0.245f, 0.14f, 0.135f, 6, 12)
        tCloth.addEllipsoid(0f, 0.02f, 0f, 0.185f, 0.15f, 0.135f, 6, 10)
        tGear.addCylinder(0f, -0.02f, 0f, 0f, 0.14f, 0f, 0.195f, 0.195f, 12, uvScale = 3.0f)

        var usesSkin = false

        when (kit) {
            FactionKit.SWAT_HEAVY -> {
                // Heavy Altyn / Riot ballistic helmet + wrap-around armored face shield + shoulder pauldrons
                headGear.addEllipsoid(0f, 0.80f, -0.005f, 0.122f, 0.120f, 0.132f, 8, 12)
                headGear.addBox(-0.125f, 0.62f, 0.04f, 0.125f, 0.78f, 0.148f, 3f) // Armored visor frame
                visor.addBox(-0.095f, 0.68f, 0.142f, 0.095f, 0.75f, 0.154f, 1f)   // Armored eye slit
                // Heavy full-coverage SWAT vest + neck collar + bulky shoulder pauldrons
                tGear.addBox(-0.20f, 0.18f, 0.105f, 0.20f, 1.00f, 0.215f, 3.0f)
                tGear.addBox(-0.20f, 0.18f, -0.215f, 0.20f, 1.00f, -0.105f, 3.0f)
                tGear.addCylinder(0f, 0.98f, 0f, 0f, 1.15f, 0f, 0.15f, 0.13f, 10) // Armored gorget collar
                tGear.addEllipsoid(-0.26f, 0.94f, 0f, 0.085f, 0.13f, 0.11f, 6, 8)  // Left pauldron
                tGear.addEllipsoid(0.26f, 0.94f, 0f, 0.085f, 0.13f, 0.11f, 6, 8)   // Right pauldron
                for (mi in -1..1) tGear.addBox(mi * 0.10f - 0.04f, 0.26f, 0.21f, mi * 0.10f + 0.04f, 0.62f, 0.255f, 4f)
            }

            FactionKit.SCAVENGER -> {
                // Knit beanie + exposed face/skin + light chest rig + civilian hiking backpack
                usesSkin = true
                headGear.addEllipsoid(0f, 0.84f, -0.01f, 0.104f, 0.095f, 0.114f, 6, 10) // Knit beanie
                headGear.addBox(-0.09f, 0.56f, 0.06f, 0.09f, 0.67f, 0.115f, 3f) // Lower bandana/mask
                visor.addBox(-0.01f, 0.72f, 0.09f, 0.01f, 0.73f, 0.095f, 1f)
                // Lightweight chest rig + bulky canvas rucksack on back
                tGear.addBox(-0.15f, 0.42f, 0.13f, 0.15f, 0.76f, 0.195f, 3.5f)
                tGear.addBox(-0.18f, 0.22f, -0.34f, 0.18f, 0.96f, -0.15f, 2.5f) // Large backpack
                tGear.addCylinder(0f, 0.98f, -0.25f, 0f, 0.98f, -0.25f, 0.06f, 0.06f, 6)
            }

            FactionKit.NIGHT_OPS -> {
                // Ops-Core FAST helmet + GPNVG-18 Panoramic 4-tube Night Vision Goggles!
                headGear.addEllipsoid(0f, 0.80f, -0.008f, 0.114f, 0.112f, 0.126f, 8, 12)
                headGear.addEllipsoid(-0.116f, 0.68f, 0f, 0.026f, 0.048f, 0.042f, 6, 8)
                headGear.addEllipsoid(0.116f, 0.68f, 0f, 0.026f, 0.048f, 0.042f, 6, 8)
                headGear.addBox(-0.055f, 0.70f, -0.145f, 0.055f, 0.82f, -0.105f, 4f) // Counterweight battery
                // 4 panoramic NVG tubes!
                for (nx in listOf(-0.068f, -0.024f, 0.024f, 0.068f)) {
                    headGear.addCylinder(nx, 0.82f, 0.11f, nx, 0.80f, 0.195f, 0.016f, 0.015f, 8)
                    visor.addCylinder(nx, 0.80f, 0.192f, nx, 0.80f, 0.202f, 0.013f, 0.013f, 8)
                }
                // Sleek JPC plate carrier + radio whip antenna
                tGear.addBox(-0.17f, 0.28f, 0.105f, 0.17f, 0.96f, 0.185f, 3.0f)
                tGear.addBox(-0.17f, 0.28f, -0.185f, 0.17f, 0.96f, -0.105f, 3.0f)
                tGear.addCylinder(-0.13f, 0.88f, -0.205f, -0.14f, 1.52f, -0.22f, 0.008f, 0.004f, 6)
                for (mi in -1..1) tGear.addBox(mi * 0.095f - 0.038f, 0.30f, 0.182f, mi * 0.095f + 0.038f, 0.64f, 0.225f, 4f)
            }

            FactionKit.CBRN_HAZMAT -> {
                // Hooded CBRN suit + dual-canister gas mask + twin back oxygen tanks!
                headGear.addEllipsoid(0f, 0.76f, -0.01f, 0.124f, 0.136f, 0.134f, 8, 10) // Hazmat hood
                headGear.addCylinder(0f, 0.62f, 0.08f, 0f, 0.56f, 0.175f, 0.044f, 0.032f, 10) // Gas mask snout
                headGear.addCylinder(-0.045f, 0.58f, 0.12f, -0.105f, 0.54f, 0.155f, 0.034f, 0.034f, 10) // Left filter canister
                headGear.addCylinder(0.045f, 0.58f, 0.12f, 0.105f, 0.54f, 0.155f, 0.034f, 0.034f, 10)  // Right filter canister
                visor.addBox(-0.075f, 0.69f, 0.115f, 0.075f, 0.77f, 0.138f, 1f) // Gas mask panoramic lens
                // Twin oxygen respirator cylinders on back + light chest harness
                tGear.addCylinder(-0.085f, 0.28f, -0.24f, -0.085f, 0.96f, -0.24f, 0.068f, 0.068f, 10)
                tGear.addCylinder(0.085f, 0.28f, -0.24f, 0.085f, 0.96f, -0.24f, 0.068f, 0.068f, 10)
                tGear.addBox(-0.15f, 0.34f, 0.12f, 0.15f, 0.86f, 0.18f, 3.0f)
            }

            FactionKit.PMC_CONTRACTOR -> {
                // Tactical baseball cap + ComTac headset + ballistic sunglasses + shemagh neck scarf
                usesSkin = true
                headGear.addEllipsoid(0f, 0.82f, -0.005f, 0.104f, 0.085f, 0.112f, 6, 10) // Cap crown
                headGear.addBox(-0.082f, 0.77f, 0.075f, 0.082f, 0.80f, 0.185f, 4f)       // Cap brim!
                headGear.addEllipsoid(-0.106f, 0.68f, 0f, 0.025f, 0.046f, 0.040f, 6, 8)  // ComTac L
                headGear.addEllipsoid(0.106f, 0.68f, 0f, 0.025f, 0.046f, 0.040f, 6, 8)   // ComTac R
                visor.addBox(-0.072f, 0.70f, 0.102f, 0.072f, 0.745f, 0.118f, 1f)         // Tactical eyewear
                // Shemagh scarf + coyote plate carrier
                tGear.addCylinder(0f, 0.96f, 0f, 0f, 1.12f, 0f, 0.135f, 0.120f, 10)
                tGear.addBox(-0.165f, 0.30f, 0.11f, 0.165f, 0.92f, 0.185f, 3.0f)
                tGear.addBox(-0.165f, 0.30f, -0.185f, 0.165f, 0.92f, -0.11f, 3.0f)
                for (mi in -1..1) tGear.addBox(mi * 0.09f - 0.036f, 0.32f, 0.182f, mi * 0.09f + 0.036f, 0.64f, 0.222f, 4f)
            }

            FactionKit.MILITIA_WOODLAND -> {
                // Wide-brim woodland boonie hat + exposed face + Smersh harness + field pack
                usesSkin = true
                headGear.addCylinder(0f, 0.78f, 0f, 0f, 0.88f, 0f, 0.102f, 0.096f, 10)   // Boonie crown
                headGear.addCylinder(0f, 0.77f, 0f, 0f, 0.79f, 0f, 0.185f, 0.175f, 14)   // Wide brim!
                visor.addBox(-0.01f, 0.72f, 0.09f, 0.01f, 0.73f, 0.095f, 1f)
                // Waist pouches + shoulder harness + field pack
                tGear.addBox(-0.22f, 0.12f, 0.08f, -0.10f, 0.44f, 0.21f, 3.5f)
                tGear.addBox(0.10f, 0.12f, 0.08f, 0.22f, 0.44f, 0.21f, 3.5f)
                tGear.addBox(-0.17f, 0.26f, -0.30f, 0.17f, 0.88f, -0.14f, 3.0f)
            }
        }

        return FactionMeshSet(
            headFaceOrMaskMesh = face.build(),
            headUsesSkin = usesSkin,
            headGearMesh = headGear.build(),
            visorMesh = visor.build(),
            torsoClothMesh = tCloth.build(),
            torsoGearMesh = tGear.build()
        )
    }

    fun startMapOperation(sectors: List<List<Pair<Float, Float>>>, primaryFaction: FactionKit, secondaryFaction: FactionKit) {
        totalSectors = sectors.size.coerceAtLeast(1)
        currentSector = 1
        enemies.clear()
        spawnSectorSquad(sectors[0], primaryFaction, secondaryFaction)
    }

    fun advanceToSector(sectorIndex: Int, spawnPoints: List<Pair<Float, Float>>, primaryFaction: FactionKit, secondaryFaction: FactionKit) {
        currentSector = sectorIndex + 1
        // Keep up to 12 fallen ragdoll bodies on the map for gritty battlefield persistence!
        while (enemies.size > 12) {
            val deadIdx = enemies.indexOfFirst { !it.alive }
            if (deadIdx >= 0) enemies.removeAt(deadIdx) else break
        }
        spawnSectorSquad(spawnPoints, primaryFaction, secondaryFaction)
    }

    private fun spawnSectorSquad(
        spawnPoints: List<Pair<Float, Float>>,
        primaryFaction: FactionKit,
        secondaryFaction: FactionKit
    ) {
        for (i in spawnPoints.indices) {
            val (sx, sz) = spawnPoints[i]
            val kit = if (i % 3 == 2) secondaryFaction else primaryFaction
            val hScale = 0.94f + Random.nextFloat() * 0.14f // Realistic height diversity
            val bScale = 0.92f + Random.nextFloat() * 0.18f // Realistic shoulder/torso build diversity
            val shade = 0.86f + Random.nextFloat() * 0.26f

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
            if (dx * dx + dz * dz < radius * radius) {
                e.alertTimer = 10.0f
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

        if (hit.isDeadRagdoll) {
            e.bloodStain = min(1.0f, e.bloodStain + 0.22f)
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
        e.bloodStain = min(1.0f, e.bloodStain + (if (hit.isHeadshot) 0.65f else 0.38f))
        e.hitFlashTimer = 0.14f
        e.hitFlinch = 1.0f
        e.alertTimer = 12.0f

        if (e.hp <= 0) {
            e.alive = false
            e.bloodStain = min(1.0f, e.bloodStain + 0.35f)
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
                if (!collidesPoint(nextX, e.z, 0.42f, colliders)) e.x = nextX
                if (!collidesPoint(e.x, nextZ, 0.42f, colliders)) e.z = nextZ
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

            // Foot-planted stride phase locked directly to ground distance traveled (prevents foot sliding!)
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
