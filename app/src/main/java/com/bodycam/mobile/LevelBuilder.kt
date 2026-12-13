package com.bodycam.mobile

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class MapId(val shortName: String, val displayName: String, val subtitle: String) {
    WAREHOUSE("WAREHOUSE", "SEC-01 // ABANDONED WAREHOUSE", "INDUSTRIAL STORAGE & CATWALK"),
    SUBWAY("SUBWAY", "SEC-02 // METRO TUNNEL", "UNDERGROUND PLATFORM & RAILS"),
    OFFICE("OFFICE", "SEC-03 // DERELICT OFFICE", "CQB CORRIDORS & SERVER WING"),
    COURTYARD("YARD NIGHT", "SEC-04 // NIGHT COURTYARD", "RAINY COMPOUND & LOADING BAY");

    fun next(): MapId {
        val all = values()
        return all[(ordinal + 1) % all.size]
    }
}

enum class FloorStyle { WET_CONCRETE, WET_ASPHALT }
enum class WallStyle { CONCRETE, SUBWAY_TILE, OFFICE_PLASTER }
enum class SurfaceType { CONCRETE, METAL, ASPHALT, OFFICE }

/**
 * Walkable elevated platform or stair ramp.
 */
data class FloorZone(
    val minX: Float, val maxX: Float,
    val minZ: Float, val maxZ: Float,
    val yStart: Float, val yEnd: Float,
    val rampAxis: Int = 0, // 0=flat (uses yStart), 1=ramp along X, 2=ramp along Z
    val surface: SurfaceType = SurfaceType.METAL
) {
    fun sampleHeight(x: Float, z: Float): Float? {
        if (x < minX || x > maxX || z < minZ || z > maxZ) return null
        return when (rampAxis) {
            1 -> {
                val t = ((x - minX) / (maxX - minX).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
                yStart + (yEnd - yStart) * t
            }
            2 -> {
                val t = ((z - minZ) / (maxZ - minZ).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
                yStart + (yEnd - yStart) * t
            }
            else -> yStart
        }
    }
}

/**
 * Interactive sliding steel tactical door (opened/closed with USE button).
 */
class InteractiveDoor(
    val closedX: Float, val closedY: Float, val closedZ: Float,
    val halfW: Float, val height: Float, val halfD: Float,
    val slideDx: Float, val slideDz: Float,
    var isOpen: Boolean = false,
    var openProgress: Float = 0f
) {
    fun currentCollider(): AABB {
        val cx = closedX + slideDx * openProgress
        val cz = closedZ + slideDz * openProgress
        return AABB(cx - halfW, closedY, cz - halfD, cx + halfW, closedY + height, cz + halfD)
    }

    fun centerX(): Float = closedX + slideDx * openProgress
    fun centerZ(): Float = closedZ + slideDz * openProgress
}

/**
 * Shootable destructible glass partition or crate!
 */
class BreakableProp(
    val box: AABB,
    val isGlass: Boolean = true,
    var hp: Int = 25,
    var broken: Boolean = false
)

data class LevelGeometry(
    val mapId: MapId,
    val floorStyle: FloorStyle,
    val wallStyle: WallStyle,
    val baseSurface: SurfaceType,
    val isOutdoor: Boolean,
    val floorMesh: MeshBuffer,
    val wallMesh: MeshBuffer,
    val metalMesh: MeshBuffer,
    val lampEmissiveMesh: MeshBuffer,
    val doorUnitMesh: MeshBuffer,
    val colliders: List<AABB>,
    val floorZones: List<FloorZone>,
    val doors: List<InteractiveDoor>,
    val breakables: List<BreakableProp>,
    val lightPositions: FloatArray,
    val lightBaseColors: FloatArray,
    val lightCount: Int,
    val flickerLightIndex: Int,
    val skyColor: FloatArray,
    val groundColor: FloatArray,
    val fogColor: FloatArray,
    val fogDensity: Float,
    val ceilingHeight: Float,
    val hasRain: Boolean,
    val playerSpawnX: Float,
    val playerSpawnZ: Float,
    val playerSpawnYaw: Float,
    val enemySpawns: List<Pair<Float, Float>>
) {
    fun release() {
        floorMesh.release()
        wallMesh.release()
        metalMesh.release()
        lampEmissiveMesh.release()
        doorUnitMesh.release()
    }
}

object LevelBuilder {

    fun build(mapId: MapId): LevelGeometry = when (mapId) {
        MapId.WAREHOUSE -> buildWarehouse()
        MapId.SUBWAY -> buildSubway()
        MapId.OFFICE -> buildOffice()
        MapId.COURTYARD -> buildNightCourtyard()
    }

    private fun buildUnitCubeMesh(): MeshBuffer {
        val acc = MeshAccumulator()
        acc.addBox(-1f, 0f, -1f, 1f, 1f, 1f, 0.5f)
        return acc.build()
    }

    // --------------------------------------------------------------------------
    // MAP 1: EXPANDED ABANDONED WAREHOUSE + ELEVATED STEEL CATWALK + STAIRS + DOORS
    // --------------------------------------------------------------------------
    private fun buildWarehouse(): LevelGeometry {
        val floor = MeshAccumulator()
        val walls = MeshAccumulator()
        val metal = MeshAccumulator()
        val lamps = MeshAccumulator()
        val colliders = mutableListOf<AABB>()
        val zones = mutableListOf<FloorZone>()
        val doors = mutableListOf<InteractiveDoor>()
        val breakables = mutableListOf<BreakableProp>()

        fun wallBox(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, col: Boolean = true) {
            walls.addBox(x0, y0, z0, x1, y1, z1, 0.36f)
            if (col) colliders.add(AABB(x0, y0, z0, x1, y1, z1))
        }

        fun metalBox(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, col: Boolean = true) {
            metal.addBox(x0, y0, z0, x1, y1, z1, 0.45f)
            if (col) colliders.add(AABB(x0, y0, z0, x1, y1, z1))
        }

        fun barrier(cx: Float, cz: Float, len: Float, alongX: Boolean) {
            val h = 1.18f; val bw = 0.36f; val tw = 0.14f
            walls.addJerseyBarrier(cx, cz, len, h, bw, tw, alongX)
            if (alongX) colliders.add(AABB(cx - len * 0.5f, 0f, cz - bw, cx + len * 0.5f, h, cz + bw))
            else colliders.add(AABB(cx - bw, 0f, cz - len * 0.5f, cx + bw, h, cz + len * 0.5f))
        }

        fun drum(cx: Float, cz: Float) {
            metal.addOilDrum(cx, 0f, cz, 0.31f, 0.92f)
            colliders.add(AABB(cx - 0.34f, 0f, cz - 0.34f, cx + 0.34f, 0.94f, cz + 0.34f))
        }

        val halfX = 20.0f
        val halfZ = 20.0f
        val ceilH = 5.4f

        floor.addQuad(
            -halfX, 0f, halfZ, 0f, 0f,
            halfX, 0f, halfZ, 15f, 0f,
            halfX, 0f, -halfZ, 15f, 15f,
            -halfX, 0f, -halfZ, 0f, 15f,
            0f, 1f, 0f, 1f, 0f, 0f
        )
        walls.addQuad(
            -halfX, ceilH, -halfZ, 0f, 0f,
            halfX, ceilH, -halfZ, 12f, 0f,
            halfX, ceilH, halfZ, 12f, 12f,
            -halfX, ceilH, halfZ, 0f, 12f,
            0f, -1f, 0f, 1f, 0f, 0f
        )

        // Outer perimeter
        wallBox(-halfX - 0.6f, 0f, -halfZ, -halfX, ceilH, halfZ)
        wallBox(halfX, 0f, -halfZ, halfX + 0.6f, ceilH, halfZ)
        wallBox(-halfX, 0f, -halfZ - 0.6f, halfX, ceilH, -halfZ)
        wallBox(-halfX, 0f, halfZ, halfX, ceilH, halfZ + 0.6f)

        // Overhead concrete trusses & pipes
        for (zBeam in listOf(-13f, -5.5f, 2.5f, 10.5f)) {
            wallBox(-halfX, 4.9f, zBeam - 0.30f, halfX, ceilH, zBeam + 0.30f, col = false)
            metal.addCylinder(-halfX, 4.75f, zBeam + 0.4f, halfX, 4.75f, zBeam + 0.4f, 0.06f, 0.06f, 8)
        }

        // Columns
        for ((px, pz) in listOf(-10f to -9f, 10f to -9f, -10f to 6f, 10f to 6f, 0f to -11f)) {
            wallBox(px - 0.52f, 0f, pz - 0.52f, px + 0.52f, ceilH, pz + 0.52f)
            wallBox(px - 0.64f, 0f, pz - 0.64f, px + 0.64f, 0.42f, pz + 0.64f, col = false)
        }

        // Security office room in SW corner with interactive door & breakable observation glass!
        wallBox(-20.0f, 0f, 2.0f, -13.5f, 3.6f, 2.5f)
        wallBox(-11.0f, 0f, 2.0f, -7.0f, 3.6f, 2.5f)
        wallBox(-13.5f, 2.45f, 2.0f, -11.0f, 3.6f, 2.5f, col = false)
        // Interactive sliding steel door in doorway [-13.5, -11.0]
        doors.add(InteractiveDoor(-12.25f, 0f, 2.25f, 1.25f, 2.45f, 0.14f, slideDx = -2.2f, slideDz = 0f))

        // East partition with breakable glass window & second interactive door
        wallBox(5.5f, 0f, -2.2f, 9.2f, 3.6f, -1.7f)
        wallBox(11.8f, 0f, -2.2f, 20.0f, 3.6f, -1.7f)
        wallBox(9.2f, 2.45f, -2.2f, 11.8f, 3.6f, -1.7f, col = false)
        doors.add(InteractiveDoor(10.5f, 0f, -1.95f, 1.28f, 2.45f, 0.14f, slideDx = 2.3f, slideDz = 0f))

        // Breakable observation glass pane in central bunker booth
        wallBox(-4.5f, 0f, -2.2f, -1.5f, 1.05f, -1.7f)
        wallBox(-4.5f, 2.35f, -2.2f, -1.5f, 3.6f, -1.7f, col = false)
        breakables.add(BreakableProp(AABB(-4.45f, 1.05f, -2.02f, -1.55f, 2.35f, -1.88f), isGlass = true, hp = 20))

        // ELEVATED STEEL CATWALK & WALKABLE STAIRS along North wall (Y = 2.15m)
        // Ramp/stairs on West side: Z from -12.0 to -16.0 rises from 0.0 -> 2.15m
        val steps = 8
        for (s in 0 until steps) {
            val t0 = s / steps.toFloat()
            val t1 = (s + 1) / steps.toFloat()
            val z0 = -12.0f - t0 * 4.2f
            val z1 = -12.0f - t1 * 4.2f
            val yTop = t1 * 2.15f
            metalBox(-16.8f, 0f, z1, -14.2f, yTop, z0, col = false)
        }
        zones.add(FloorZone(-16.8f, -14.2f, -16.2f, -12.0f, yStart = 2.15f, yEnd = 0.0f, rampAxis = 2, surface = SurfaceType.METAL))

        // Catwalk deck along Z in [-19.4, -16.2], X in [-16.8, 12.0] at Y = 2.15m
        metalBox(-16.8f, 1.98f, -19.4f, 12.0f, 2.15f, -16.2f, col = false)
        // Low railing bars along catwalk front
        metalBox(-14.2f, 2.15f, -16.35f, 12.0f, 2.95f, -16.22f, col = false)
        zones.add(FloorZone(-16.8f, 12.0f, -19.4f, -16.2f, yStart = 2.15f, yEnd = 2.15f, rampAxis = 0, surface = SurfaceType.METAL))

        // Tactical cover
        barrier(-0.6f, 5.8f, 4.8f, alongX = true)
        barrier(-4.2f, -7.2f, 4.4f, alongX = true)
        barrier(5.2f, -7.6f, 4.4f, alongX = true)
        wallBox(4.8f, 0f, 3.2f, 5.45f, 2.15f, 7.6f)

        metalBox(-17.2f, 0f, 8.8f, -14.0f, 2.65f, 15.8f)
        metalBox(13.2f, 0f, -14.8f, 16.5f, 2.65f, -8.2f)
        metalBox(-1.4f, 0f, -0.5f, 0.8f, 1.45f, 1.6f)
        metalBox(-0.8f, 1.45f, -0.2f, 0.5f, 2.35f, 1.1f)
        metalBox(8.2f, 0f, 9.6f, 10.4f, 1.35f, 11.6f)

        drum(-5.2f, 8.8f); drum(-5.9f, 9.2f); drum(-5.5f, 9.8f)
        drum(3.4f, 1.2f); drum(4.1f, 0.8f)
        drum(-11.4f, -5.2f); drum(-12.1f, -4.8f)

        val lightPos = floatArrayOf(
            -8.5f, 5.05f, 8.5f,
            8.5f, 5.05f, 6.5f,
            -8.0f, 5.05f, -9.5f,
            8.0f, 5.05f, -10.5f,
            0.0f, 5.05f, -17.5f,
            0f, 0f, 0f
        )
        val lightCol = floatArrayOf(
            3.5f, 3.7f, 3.9f,
            3.2f, 3.4f, 3.5f,
            3.7f, 3.8f, 3.5f,
            2.9f, 3.1f, 3.3f,
            3.2f, 2.5f, 1.6f,
            0f, 0f, 0f
        )

        for (i in 0 until 5) {
            val lx = lightPos[i * 3]; val ly = lightPos[i * 3 + 1]; val lz = lightPos[i * 3 + 2]
            metalBox(lx - 0.9f, ly + 0.05f, lz - 0.22f, lx + 0.9f, ly + 0.22f, lz + 0.22f, col = false)
            lamps.addBox(lx - 0.8f, ly - 0.04f, lz - 0.14f, lx + 0.8f, ly + 0.05f, lz + 0.14f, 1f)
        }

        return LevelGeometry(
            mapId = MapId.WAREHOUSE,
            floorStyle = FloorStyle.WET_CONCRETE,
            wallStyle = WallStyle.CONCRETE,
            baseSurface = SurfaceType.CONCRETE,
            isOutdoor = false,
            floorMesh = floor.build(),
            wallMesh = walls.build(),
            metalMesh = metal.build(),
            lampEmissiveMesh = lamps.build(),
            doorUnitMesh = buildUnitCubeMesh(),
            colliders = colliders,
            floorZones = zones,
            doors = doors,
            breakables = breakables,
            lightPositions = lightPos,
            lightBaseColors = lightCol,
            lightCount = 5,
            flickerLightIndex = 2,
            skyColor = floatArrayOf(0.11f, 0.13f, 0.16f),
            groundColor = floatArrayOf(0.045f, 0.048f, 0.052f),
            fogColor = floatArrayOf(0.050f, 0.056f, 0.064f),
            fogDensity = 0.036f,
            ceilingHeight = ceilH,
            hasRain = false,
            playerSpawnX = 0.0f,
            playerSpawnZ = 16.2f,
            playerSpawnYaw = 0.0f,
            enemySpawns = listOf(
                -15.0f to -5.5f, -7.2f to -13.5f, 2.2f to -11.5f, 11.5f to -5.5f,
                15.5f to 3.2f, -5.5f to 2.8f, 8.0f to -14.5f, -15.5f to 5.5f
            )
        )
    }

    // --------------------------------------------------------------------------
    // MAP 2: EXPANDED METRO TUNNEL + SIDE MAINTENANCE CORRIDOR + TRAIN CAR
    // --------------------------------------------------------------------------
    private fun buildSubway(): LevelGeometry {
        val floor = MeshAccumulator()
        val walls = MeshAccumulator()
        val metal = MeshAccumulator()
        val lamps = MeshAccumulator()
        val colliders = mutableListOf<AABB>()
        val zones = mutableListOf<FloorZone>()
        val doors = mutableListOf<InteractiveDoor>()
        val breakables = mutableListOf<BreakableProp>()

        fun tileWall(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, col: Boolean = true) {
            walls.addBox(x0, y0, z0, x1, y1, z1, 0.55f)
            if (col) colliders.add(AABB(x0, y0, z0, x1, y1, z1))
        }

        fun metalProp(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, col: Boolean = true) {
            metal.addBox(x0, y0, z0, x1, y1, z1, 0.5f)
            if (col) colliders.add(AABB(x0, y0, z0, x1, y1, z1))
        }

        val halfX = 11.5f
        val halfZ = 26.0f
        val ceilH = 4.4f

        floor.addQuad(
            -halfX, 0f, halfZ, 0f, 0f,
            halfX, 0f, halfZ, 10f, 0f,
            halfX, 0f, -halfZ, 10f, 22f,
            -halfX, 0f, -halfZ, 0f, 22f,
            0f, 1f, 0f, 1f, 0f, 0f
        )

        val archSteps = 6
        for (i in 0 until archSteps) {
            val a0 = (PI * i / archSteps).toFloat()
            val a1 = (PI * (i + 1) / archSteps).toFloat()
            val x0 = -cos(a0) * halfX
            val y0 = 2.7f + sin(a0) * (ceilH - 2.7f)
            val x1 = -cos(a1) * halfX
            val y1 = 2.7f + sin(a1) * (ceilH - 2.7f)
            walls.addFlatQuad(
                x0, y0, -halfZ, 0f, 0f,
                x1, y1, -halfZ, 3f, 0f,
                x1, y1, halfZ, 3f, 20f,
                x0, y0, halfZ, 0f, 20f
            )
        }

        tileWall(-halfX - 0.6f, 0f, -halfZ, -halfX, 3.0f, halfZ)
        tileWall(halfX, 0f, -halfZ, halfX + 0.6f, 3.0f, halfZ)
        tileWall(-halfX, 0f, -halfZ - 0.6f, halfX, ceilH, -halfZ)
        tileWall(-halfX, 0f, halfZ, halfX, ceilH, halfZ + 0.6f)

        // Side maintenance corridor wall on West side (alternate flanking route!) with 2 interactive doors
        tileWall(-7.2f, 0f, -26.0f, -6.7f, ceilH, -12.0f)
        tileWall(-7.2f, 0f, -9.4f, -6.7f, ceilH, 8.0f)
        tileWall(-7.2f, 0f, 10.6f, -6.7f, ceilH, 26.0f)
        tileWall(-7.2f, 2.45f, -12.0f, -6.7f, ceilH, -9.4f, col = false)
        tileWall(-7.2f, 2.45f, 8.0f, -6.7f, ceilH, 10.6f, col = false)
        doors.add(InteractiveDoor(-6.95f, 0f, 9.3f, 0.14f, 2.45f, 1.28f, slideDx = 0f, slideDz = 2.3f))
        doors.add(InteractiveDoor(-6.95f, 0f, -10.7f, 0.14f, 2.45f, 1.28f, slideDx = 0f, slideDz = -2.3f))

        for (zRib in listOf(-20f, -13f, -6f, 1f, 8f, 15f, 21f)) {
            metal.addCylinder(-halfX + 0.1f, 0f, zRib, -halfX + 0.1f, 2.8f, zRib, 0.16f, 0.16f, 8)
            metal.addCylinder(halfX - 0.1f, 0f, zRib, halfX - 0.1f, 2.8f, zRib, 0.16f, 0.16f, 8)
        }
        metal.addCylinder(-5.8f, 3.55f, -halfZ, -5.8f, 3.55f, halfZ, 0.11f, 0.11f, 10)
        metal.addCylinder(6.8f, 3.55f, -halfZ, 6.8f, 3.55f, halfZ, 0.11f, 0.11f, 10)

        // Rails
        metal.addCylinder(6.4f, 0.05f, -halfZ, 6.4f, 0.05f, halfZ, 0.045f, 0.045f, 6)
        metal.addCylinder(8.2f, 0.05f, -halfZ, 8.2f, 0.05f, halfZ, 0.045f, 0.045f, 6)

        for (zc in listOf(-17f, -9f, -1f, 7f, 15f)) {
            tileWall(-2.8f, 0f, zc - 0.45f, -1.9f, ceilH, zc + 0.45f)
            tileWall(2.8f, 0f, zc - 0.45f, 3.7f, ceilH, zc + 0.45f)
        }

        // Stalled metro train car
        metalProp(5.2f, 0.25f, -17.5f, 9.6f, 3.05f, -4.0f)

        // Jersey barriers & ticket booth with breakable glass
        walls.addJerseyBarrier(0.2f, 12.5f, 4.0f, 1.15f, 0.34f, 0.14f, true)
        colliders.add(AABB(-1.8f, 0f, 12.15f, 2.2f, 1.15f, 12.85f))
        walls.addJerseyBarrier(0.0f, -3.5f, 3.8f, 1.15f, 0.34f, 0.14f, true)
        colliders.add(AABB(-1.9f, 0f, -3.85f, 1.9f, 1.15f, -3.15f))
        walls.addJerseyBarrier(-4.8f, -14.0f, 3.6f, 1.15f, 0.34f, 0.14f, true)
        colliders.add(AABB(-6.6f, 0f, -14.35f, -3.0f, 1.15f, -13.65f))

        metalProp(-1.6f, 0f, -18.8f, 1.6f, 1.55f, -17.2f)
        breakables.add(BreakableProp(AABB(-1.55f, 1.55f, -18.08f, 1.55f, 2.55f, -17.92f), isGlass = true, hp = 20))

        metal.addOilDrum(6.6f, 0f, 5.5f); colliders.add(AABB(6.26f, 0f, 5.16f, 6.94f, 0.94f, 5.84f))
        metal.addOilDrum(7.3f, 0f, 6.1f); colliders.add(AABB(6.96f, 0f, 5.76f, 7.64f, 0.94f, 6.44f))

        val lightPos = floatArrayOf(
            0.0f, 4.0f, 18.0f,
            0.0f, 4.0f, 6.0f,
            0.0f, 4.0f, -5.5f,
            -9.2f, 3.5f, 0.0f,
            0.0f, 4.0f, -17.5f,
            5.5f, 3.8f, 11.0f
        )
        val lightCol = floatArrayOf(
            2.5f, 3.5f, 3.2f,
            3.9f, 1.7f, 0.7f,
            2.3f, 3.4f, 3.1f,
            3.4f, 1.3f, 0.6f,
            2.4f, 3.2f, 3.0f,
            2.5f, 3.2f, 2.9f
        )
        for (i in 0 until 6) {
            val lx = lightPos[i * 3]; val ly = lightPos[i * 3 + 1]; val lz = lightPos[i * 3 + 2]
            lamps.addBox(lx - 0.7f, ly - 0.05f, lz - 0.14f, lx + 0.7f, ly + 0.06f, lz + 0.14f, 1f)
        }

        return LevelGeometry(
            mapId = MapId.SUBWAY,
            floorStyle = FloorStyle.WET_CONCRETE,
            wallStyle = WallStyle.SUBWAY_TILE,
            baseSurface = SurfaceType.CONCRETE,
            isOutdoor = false,
            floorMesh = floor.build(),
            wallMesh = walls.build(),
            metalMesh = metal.build(),
            lampEmissiveMesh = lamps.build(),
            doorUnitMesh = buildUnitCubeMesh(),
            colliders = colliders,
            floorZones = zones,
            doors = doors,
            breakables = breakables,
            lightPositions = lightPos,
            lightBaseColors = lightCol,
            lightCount = 6,
            flickerLightIndex = 3,
            skyColor = floatArrayOf(0.06f, 0.10f, 0.10f),
            groundColor = floatArrayOf(0.03f, 0.04f, 0.04f),
            fogColor = floatArrayOf(0.024f, 0.036f, 0.038f),
            fogDensity = 0.048f,
            ceilingHeight = ceilH,
            hasRain = false,
            playerSpawnX = 0.0f,
            playerSpawnZ = 22.5f,
            playerSpawnYaw = 0.0f,
            enemySpawns = listOf(
                -9.2f to 4.0f, 6.2f to 7.5f, -0.5f to -0.5f, -9.2f to -8.0f,
                1.2f to -11.5f, -4.5f to -19.5f, 2.0f to -21.5f, 4.8f to 0.5f
            )
        )
    }

    // --------------------------------------------------------------------------
    // MAP 3: EXPANDED DERELICT OFFICE FLOOR (Multi-Room CQB + Breakable Glass + Doors)
    // --------------------------------------------------------------------------
    private fun buildOffice(): LevelGeometry {
        val floor = MeshAccumulator()
        val walls = MeshAccumulator()
        val metal = MeshAccumulator()
        val lamps = MeshAccumulator()
        val colliders = mutableListOf<AABB>()
        val zones = mutableListOf<FloorZone>()
        val doors = mutableListOf<InteractiveDoor>()
        val breakables = mutableListOf<BreakableProp>()

        fun plasterWall(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, col: Boolean = true) {
            walls.addBox(x0, y0, z0, x1, y1, z1, 0.45f)
            if (col) colliders.add(AABB(x0, y0, z0, x1, y1, z1))
        }

        fun furniture(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, col: Boolean = true) {
            metal.addBox(x0, y0, z0, x1, y1, z1, 0.6f)
            if (col) colliders.add(AABB(x0, y0, z0, x1, y1, z1))
        }

        fun officeDesk(cx: Float, cz: Float, alongX: Boolean) {
            val hx = if (alongX) 1.05f else 0.48f
            val hz = if (alongX) 0.48f else 1.05f
            furniture(cx - hx, 0.74f, cz - hz, cx + hx, 0.82f, cz + hz, col = false)
            furniture(cx - hx + 0.05f, 0f, cz - hz + 0.05f, cx - hx + 0.35f, 0.74f, cz + hz - 0.05f, col = false)
            furniture(cx + hx - 0.35f, 0f, cz - hz + 0.05f, cx + hx - 0.05f, 0.74f, cz + hz - 0.05f, col = false)
            furniture(cx - 0.28f, 0.82f, cz - 0.06f, cx + 0.28f, 1.18f, cz + 0.06f, col = false)
            colliders.add(AABB(cx - hx, 0f, cz - hz, cx + hx, 0.85f, cz + hz))
        }

        val halfW = 17.5f
        val ceilH = 3.35f

        floor.addQuad(
            -halfW, 0f, halfW, 0f, 0f,
            halfW, 0f, halfW, 14f, 0f,
            halfW, 0f, -halfW, 14f, 14f,
            -halfW, 0f, -halfW, 0f, 14f,
            0f, 1f, 0f, 1f, 0f, 0f
        )
        walls.addQuad(
            -halfW, ceilH, -halfW, 0f, 0f,
            halfW, ceilH, -halfW, 12f, 0f,
            halfW, ceilH, halfW, 12f, 12f,
            -halfW, ceilH, halfW, 0f, 12f,
            0f, -1f, 0f, 1f, 0f, 0f
        )

        plasterWall(-halfW - 0.5f, 0f, -halfW, -halfW, ceilH, halfW)
        plasterWall(halfW, 0f, -halfW, halfW + 0.5f, ceilH, halfW)
        plasterWall(-halfW, 0f, -halfW - 0.5f, halfW, ceilH, -halfW)
        plasterWall(-halfW, 0f, halfW, halfW, ceilH, halfW + 0.5f)

        // Left office wing wall with doorway + conference room breakable glass
        plasterWall(-4.6f, 0f, -17.5f, -4.2f, ceilH, -11.0f)
        plasterWall(-4.6f, 0f, -8.5f, -4.2f, ceilH, 2.0f)
        plasterWall(-4.6f, 0f, 4.6f, -4.2f, ceilH, 12.5f)
        plasterWall(-4.6f, 2.35f, -11.0f, -4.2f, ceilH, -8.5f, col = false)
        plasterWall(-4.6f, 2.35f, 2.0f, -4.2f, ceilH, 4.6f, col = false)
        doors.add(InteractiveDoor(-4.4f, 0f, 3.3f, 0.14f, 2.35f, 1.25f, slideDx = 0f, slideDz = 2.2f))

        // Left wing room divider with breakable glass window
        plasterWall(-17.5f, 0f, -4.2f, -11.5f, ceilH, -3.8f)
        plasterWall(-8.8f, 0f, -4.2f, -4.6f, 1.0f, -3.8f)
        breakables.add(BreakableProp(AABB(-8.75f, 1.0f, -4.08f, -4.65f, 2.4f, -3.92f), isGlass = true, hp = 20))

        // Right office wing wall with interactive door
        plasterWall(4.2f, 0f, -17.5f, 4.6f, ceilH, -9.5f)
        plasterWall(4.2f, 0f, -7.0f, 4.6f, ceilH, 3.0f)
        plasterWall(4.2f, 0f, 5.6f, 4.6f, ceilH, 12.5f)
        plasterWall(4.2f, 2.35f, -9.5f, 4.6f, ceilH, -7.0f, col = false)
        plasterWall(4.2f, 2.35f, 3.0f, 4.6f, ceilH, 5.6f, col = false)
        doors.add(InteractiveDoor(4.4f, 0f, -8.25f, 0.14f, 2.35f, 1.25f, slideDx = 0f, slideDz = -2.2f))

        plasterWall(4.6f, 0f, -1.9f, 9.8f, ceilH, -1.5f)
        plasterWall(12.2f, 0f, -1.9f, 17.5f, ceilH, -1.5f)
        plasterWall(9.8f, 2.35f, -1.9f, 12.2f, ceilH, -1.5f, col = false)

        // Reception counter
        plasterWall(-2.0f, 0f, 6.2f, 2.0f, 1.15f, 6.9f)

        officeDesk(-10.5f, 7.2f, true)
        officeDesk(-10.5f, 1.8f, true)
        officeDesk(-11.2f, -10.5f, true)
        officeDesk(10.5f, 7.4f, true)
        officeDesk(10.5f, -7.8f, false)

        // Server racks
        furniture(-1.4f, 0f, -5.2f, 1.4f, 2.3f, -4.2f)
        furniture(-1.4f, 0f, -11.2f, 1.4f, 2.3f, -10.2f)
        furniture(14.2f, 0f, -14.2f, 16.0f, 2.3f, -11.2f)
        furniture(-16.0f, 0f, -14.8f, -14.0f, 2.3f, -12.0f)

        val lightPos = floatArrayOf(
            0.0f, 3.20f, 9.5f,
            0.0f, 3.20f, -7.5f,
            -10.5f, 3.20f, 5.0f,
            -10.5f, 3.20f, -10.0f,
            10.5f, 3.20f, 6.0f,
            10.5f, 3.20f, -9.0f
        )
        val lightCol = floatArrayOf(
            3.2f, 3.0f, 2.6f,
            2.9f, 2.8f, 2.5f,
            2.7f, 2.9f, 3.0f,
            3.5f, 1.6f, 1.1f,
            2.8f, 2.9f, 2.6f,
            2.5f, 2.7f, 3.0f
        )
        for (i in 0 until 6) {
            val lx = lightPos[i * 3]; val ly = lightPos[i * 3 + 1]; val lz = lightPos[i * 3 + 2]
            lamps.addBox(lx - 0.65f, ly - 0.02f, lz - 0.35f, lx + 0.65f, ly + 0.04f, lz + 0.35f, 1f)
        }

        return LevelGeometry(
            mapId = MapId.OFFICE,
            floorStyle = FloorStyle.WET_CONCRETE,
            wallStyle = WallStyle.OFFICE_PLASTER,
            baseSurface = SurfaceType.OFFICE,
            isOutdoor = false,
            floorMesh = floor.build(),
            wallMesh = walls.build(),
            metalMesh = metal.build(),
            lampEmissiveMesh = lamps.build(),
            doorUnitMesh = buildUnitCubeMesh(),
            colliders = colliders,
            floorZones = zones,
            doors = doors,
            breakables = breakables,
            lightPositions = lightPos,
            lightBaseColors = lightCol,
            lightCount = 6,
            flickerLightIndex = 3,
            skyColor = floatArrayOf(0.09f, 0.095f, 0.105f),
            groundColor = floatArrayOf(0.045f, 0.042f, 0.040f),
            fogColor = floatArrayOf(0.045f, 0.046f, 0.048f),
            fogDensity = 0.042f,
            ceilingHeight = ceilH,
            hasRain = false,
            playerSpawnX = 0.0f,
            playerSpawnZ = 14.8f,
            playerSpawnYaw = 0.0f,
            enemySpawns = listOf(
                -10.2f to 4.8f, 10.2f to 4.8f, -0.4f to -1.5f, -10.5f to -8.5f,
                10.5f to -6.8f, 0.5f to -14.2f, -12.0f to -13.5f, 11.8f to -13.5f
            )
        )
    }

    // --------------------------------------------------------------------------
    // MAP 4: EXPANDED NIGHT COURTYARD + LOADING DOCK RAMP + GUARDHOUSE + RAIN
    // --------------------------------------------------------------------------
    private fun buildNightCourtyard(): LevelGeometry {
        val floor = MeshAccumulator()
        val walls = MeshAccumulator()
        val metal = MeshAccumulator()
        val lamps = MeshAccumulator()
        val colliders = mutableListOf<AABB>()
        val zones = mutableListOf<FloorZone>()
        val doors = mutableListOf<InteractiveDoor>()
        val breakables = mutableListOf<BreakableProp>()

        fun wallBox(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, col: Boolean = true) {
            walls.addBox(x0, y0, z0, x1, y1, z1, 0.35f)
            if (col) colliders.add(AABB(x0, y0, z0, x1, y1, z1))
        }

        fun parkedVan(cx: Float, cz: Float, alongZ: Boolean) {
            if (alongZ) {
                metal.addBox(cx - 1.05f, 0.38f, cz - 2.65f, cx + 1.05f, 1.32f, cz + 2.65f, 0.5f)
                metal.addBox(cx - 1.00f, 1.32f, cz - 2.55f, cx + 1.00f, 2.28f, cz + 1.25f, 0.5f)
                metal.addBox(cx - 0.96f, 1.32f, cz + 1.25f, cx + 0.96f, 1.98f, cz + 1.75f, 0.5f)
                for (wz in listOf(cz - 1.65f, cz + 1.65f)) {
                    metal.addCylinder(cx - 1.12f, 0.38f, wz, cx - 0.85f, 0.38f, wz, 0.38f, 0.38f, 12)
                    metal.addCylinder(cx + 0.85f, 0.38f, wz, cx + 1.12f, 0.38f, wz, 0.38f, 0.38f, 12)
                }
                lamps.addBox(cx - 0.85f, 0.78f, cz + 2.64f, cx - 0.55f, 0.96f, cz + 2.70f, 1f)
                lamps.addBox(cx + 0.55f, 0.78f, cz + 2.64f, cx + 0.85f, 0.96f, cz + 2.70f, 1f)
                colliders.add(AABB(cx - 1.12f, 0f, cz - 2.70f, cx + 1.12f, 2.30f, cz + 2.70f))
            } else {
                metal.addBox(cx - 2.65f, 0.38f, cz - 1.05f, cx + 2.65f, 1.32f, cz + 1.05f, 0.5f)
                metal.addBox(cx - 2.55f, 1.32f, cz - 1.00f, cx + 1.25f, 2.28f, cz + 1.00f, 0.5f)
                metal.addBox(cx + 1.25f, 1.32f, cz - 0.96f, cx + 1.75f, 1.98f, cz + 0.96f, 0.5f)
                for (wx in listOf(cx - 1.65f, cx + 1.65f)) {
                    metal.addCylinder(wx, 0.38f, cz - 1.12f, wx, 0.38f, cz - 0.85f, 0.38f, 0.38f, 12)
                    metal.addCylinder(wx, 0.38f, cz + 0.85f, wx, 0.38f, cz + 1.12f, 0.38f, 0.38f, 12)
                }
                lamps.addBox(cx + 2.64f, 0.78f, cz - 0.85f, cx + 2.70f, 0.96f, cz - 0.55f, 1f)
                lamps.addBox(cx + 2.64f, 0.78f, cz + 0.55f, cx + 2.70f, 0.96f, cz + 0.85f, 1f)
                colliders.add(AABB(cx - 2.70f, 0f, cz - 1.12f, cx + 2.70f, 2.30f, cz + 1.12f))
            }
        }

        fun streetLamp(px: Float, pz: Float, armDx: Float) {
            metal.addCylinder(px, 0f, pz, px, 5.8f, pz, 0.11f, 0.07f, 10)
            metal.addCylinder(px, 5.75f, pz, px + armDx, 5.95f, pz, 0.055f, 0.045f, 8)
            lamps.addBox(px + armDx - 0.28f, 5.82f, pz - 0.14f, px + armDx + 0.28f, 5.94f, pz + 0.14f, 1f)
            colliders.add(AABB(px - 0.18f, 0f, pz - 0.18f, px + 0.18f, 5.8f, pz + 0.18f))
        }

        val halfW = 22.0f
        val wallH = 5.4f

        floor.addQuad(
            -halfW, 0f, halfW, 0f, 0f,
            halfW, 0f, halfW, 18f, 0f,
            halfW, 0f, -halfW, 18f, 18f,
            -halfW, 0f, -halfW, 0f, 18f,
            0f, 1f, 0f, 1f, 0f, 0f
        )

        wallBox(-halfW - 0.6f, 0f, -halfW, -halfW, wallH, halfW)
        wallBox(halfW, 0f, -halfW, halfW + 0.6f, wallH, halfW)
        wallBox(-halfW, 0f, -halfW - 0.6f, halfW, wallH, -halfW)
        wallBox(-halfW, 0f, halfW, halfW, wallH, halfW + 0.6f)

        // Elevated concrete loading dock on North side (Y = 1.25m) with walkable ramp!
        wallBox(-14.0f, 0f, -21.8f, 14.0f, 1.25f, -16.8f, col = false)
        zones.add(FloorZone(-14.0f, 14.0f, -21.8f, -16.8f, 1.25f, 1.25f, 0, SurfaceType.CONCRETE))
        // Loading dock ramp on East side
        for (s in 0 until 6) {
            val t0 = s / 6f; val t1 = (s + 1) / 6f
            wallBox(14.0f + t0 * 3.8f, 0f, -20.5f, 14.0f + t1 * 3.8f, (1f - t0) * 1.25f, -17.0f, col = false)
        }
        zones.add(FloorZone(14.0f, 17.8f, -20.5f, -17.0f, 1.25f, 0.0f, 1, SurfaceType.CONCRETE))

        // Walk-in Guardhouse with interactive door & breakable window
        wallBox(-15.5f, 0f, -3.5f, -15.1f, 3.2f, 3.5f)
        wallBox(-15.5f, 0f, -3.5f, -9.5f, 3.2f, -3.1f)
        wallBox(-15.5f, 0f, 3.1f, -9.5f, 3.2f, 3.5f)
        wallBox(-9.9f, 0f, -3.5f, -9.5f, 1.05f, 0.5f)
        breakables.add(BreakableProp(AABB(-9.78f, 1.05f, -3.05f, -9.62f, 2.35f, 0.45f), isGlass = true, hp = 20))
        wallBox(-9.9f, 2.35f, -3.5f, -9.5f, 3.2f, 3.5f, col = false)
        doors.add(InteractiveDoor(-9.7f, 0f, 1.8f, 0.14f, 2.35f, 1.25f, slideDx = 0f, slideDz = 2.2f))

        parkedVan(-7.0f, 10.5f, alongZ = true)
        parkedVan(7.8f, 3.2f, alongZ = true)
        parkedVan(-1.5f, -10.8f, alongZ = false)

        walls.addJerseyBarrier(0.5f, 7.2f, 4.4f, 1.18f, 0.36f, 0.14f, true)
        colliders.add(AABB(-1.7f, 0f, 6.84f, 2.7f, 1.18f, 7.56f))
        walls.addJerseyBarrier(-3.5f, -1.8f, 4.2f, 1.18f, 0.36f, 0.14f, false)
        colliders.add(AABB(-3.86f, 0f, -3.9f, -3.14f, 1.18f, 0.3f))
        walls.addJerseyBarrier(10.0f, -9.5f, 4.6f, 1.18f, 0.36f, 0.14f, true)
        colliders.add(AABB(7.7f, 0f, -9.86f, 12.3f, 1.18f, -9.14f))

        metal.addBox(14.2f, 0f, 10.5f, 17.4f, 1.45f, 12.6f, 0.5f)
        colliders.add(AABB(14.2f, 0f, 10.5f, 17.4f, 1.45f, 12.6f))
        metal.addOilDrum(3.2f, 0f, -3.8f); colliders.add(AABB(2.86f, 0f, -4.14f, 3.54f, 0.94f, -3.46f))
        metal.addOilDrum(3.9f, 0f, -4.2f); colliders.add(AABB(3.56f, 0f, -4.54f, 4.24f, 0.94f, -3.86f))

        streetLamp(-17.5f, 9.5f, 1.5f)
        streetLamp(17.5f, 7.5f, -1.5f)
        streetLamp(-17.5f, -8.5f, 1.5f)
        streetLamp(17.5f, -10.5f, -1.5f)

        val lightPos = floatArrayOf(
            -16.0f, 5.75f, 9.5f,
            16.0f, 5.75f, 7.5f,
            -16.0f, 5.75f, -8.5f,
            16.0f, 5.75f, -10.5f,
            0.0f, 4.5f, -18.0f,
            0f, 0f, 0f
        )
        val lightCol = floatArrayOf(
            5.5f, 3.3f, 1.3f,
            5.1f, 3.1f, 1.2f,
            5.3f, 3.2f, 1.2f,
            4.8f, 2.9f, 1.3f,
            3.2f, 3.6f, 4.0f,
            0f, 0f, 0f
        )

        return LevelGeometry(
            mapId = MapId.COURTYARD,
            floorStyle = FloorStyle.WET_ASPHALT,
            wallStyle = WallStyle.CONCRETE,
            baseSurface = SurfaceType.ASPHALT,
            isOutdoor = true,
            floorMesh = floor.build(),
            wallMesh = walls.build(),
            metalMesh = metal.build(),
            lampEmissiveMesh = lamps.build(),
            doorUnitMesh = buildUnitCubeMesh(),
            colliders = colliders,
            floorZones = zones,
            doors = doors,
            breakables = breakables,
            lightPositions = lightPos,
            lightBaseColors = lightCol,
            lightCount = 5,
            flickerLightIndex = 1,
            skyColor = floatArrayOf(0.08f, 0.11f, 0.17f),
            groundColor = floatArrayOf(0.03f, 0.035f, 0.045f),
            fogColor = floatArrayOf(0.030f, 0.040f, 0.058f),
            fogDensity = 0.030f,
            ceilingHeight = 0.0f,
            hasRain = true,
            playerSpawnX = 0.5f,
            playerSpawnZ = 18.2f,
            playerSpawnYaw = 0.0f,
            enemySpawns = listOf(
                -12.0f to 6.5f, 12.5f to 4.5f, -0.5f to -4.2f, 13.0f to -6.0f,
                -10.0f to -13.0f, 5.5f to -14.5f, -12.5f to 0.0f, 1.5f to -15.5f
            )
        )
    }
}
