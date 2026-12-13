package com.bodycam.mobile

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class MapId(val shortName: String, val displayName: String) {
    WAREHOUSE("WAREHOUSE", "SEC-01 // ABANDONED WAREHOUSE"),
    SUBWAY("SUBWAY", "SEC-02 // METRO TUNNEL"),
    OFFICE("OFFICE", "SEC-03 // DERELICT OFFICE"),
    COURTYARD("YARD NIGHT", "SEC-04 // NIGHT COURTYARD");

    fun next(): MapId {
        val all = values()
        return all[(ordinal + 1) % all.size]
    }
}

enum class FloorStyle { WET_CONCRETE, WET_ASPHALT }
enum class WallStyle { CONCRETE, SUBWAY_TILE, OFFICE_PLASTER }

data class LevelGeometry(
    val mapId: MapId,
    val floorStyle: FloorStyle,
    val wallStyle: WallStyle,
    val floorMesh: MeshBuffer,
    val wallMesh: MeshBuffer,
    val metalMesh: MeshBuffer,
    val lampEmissiveMesh: MeshBuffer,
    val colliders: List<AABB>,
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
    }
}

object LevelBuilder {

    fun build(mapId: MapId): LevelGeometry = when (mapId) {
        MapId.WAREHOUSE -> buildWarehouse()
        MapId.SUBWAY -> buildSubway()
        MapId.OFFICE -> buildOffice()
        MapId.COURTYARD -> buildNightCourtyard()
    }

    // --------------------------------------------------------------------------
    // MAP 1: ABANDONED WAREHOUSE
    // --------------------------------------------------------------------------
    private fun buildWarehouse(): LevelGeometry {
        val floor = MeshAccumulator()
        val walls = MeshAccumulator()
        val metal = MeshAccumulator()
        val lamps = MeshAccumulator()
        val colliders = mutableListOf<AABB>()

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
            if (alongX) {
                colliders.add(AABB(cx - len * 0.5f, 0f, cz - bw, cx + len * 0.5f, h, cz + bw))
            } else {
                colliders.add(AABB(cx - bw, 0f, cz - len * 0.5f, cx + bw, h, cz + len * 0.5f))
            }
        }

        fun drum(cx: Float, cz: Float) {
            metal.addOilDrum(cx, 0f, cz, 0.31f, 0.92f)
            colliders.add(AABB(cx - 0.34f, 0f, cz - 0.34f, cx + 0.34f, 0.94f, cz + 0.34f))
        }

        val halfW = 16.0f
        val ceilH = 4.6f

        floor.addQuad(
            -halfW, 0f, halfW, 0f, 0f,
            halfW, 0f, halfW, 12f, 0f,
            halfW, 0f, -halfW, 12f, 12f,
            -halfW, 0f, -halfW, 0f, 12f,
            0f, 1f, 0f, 1f, 0f, 0f
        )
        walls.addQuad(
            -halfW, ceilH, -halfW, 0f, 0f,
            halfW, ceilH, -halfW, 10f, 0f,
            halfW, ceilH, halfW, 10f, 10f,
            -halfW, ceilH, halfW, 0f, 10f,
            0f, -1f, 0f, 1f, 0f, 0f
        )

        // Perimeter
        wallBox(-halfW - 0.6f, 0f, -halfW, -halfW, ceilH, halfW)
        wallBox(halfW, 0f, -halfW, halfW + 0.6f, ceilH, halfW)
        wallBox(-halfW, 0f, -halfW - 0.6f, halfW, ceilH, -halfW)
        wallBox(-halfW, 0f, halfW, halfW, ceilH, halfW + 0.6f)

        // Steel roof I-beams & conduits
        for (zBeam in listOf(-10f, -3.5f, 3.5f, 10f)) {
            wallBox(-halfW, 4.15f, zBeam - 0.28f, halfW, ceilH, zBeam + 0.28f, col = false)
            metal.addCylinder(-halfW, 4.02f, zBeam + 0.35f, halfW, 4.02f, zBeam + 0.35f, 0.055f, 0.055f, 8)
        }

        // Reinforced columns with base plinths
        for ((px, pz) in listOf(-8.5f to -7.5f, 8.5f to -7.5f, -8.5f to 5.5f, 8.5f to 5.5f, 0.0f to -9.0f)) {
            wallBox(px - 0.52f, 0f, pz - 0.52f, px + 0.52f, ceilH, pz + 0.52f)
            wallBox(px - 0.64f, 0f, pz - 0.64f, px + 0.64f, 0.42f, pz + 0.64f, col = false)
        }

        // CQB partitions with doorways
        wallBox(-16.0f, 0f, -1.2f, -10.2f, 3.6f, -0.7f)
        wallBox(-7.6f, 0f, -1.2f, -4.0f, 3.6f, -0.7f)
        wallBox(-10.2f, 2.45f, -1.2f, -7.6f, 3.6f, -0.7f, col = false)

        wallBox(4.2f, 0f, -1.2f, 8.2f, 3.6f, -0.7f)
        wallBox(10.8f, 0f, -1.2f, 16.0f, 3.6f, -0.7f)
        wallBox(8.2f, 2.45f, -1.2f, 10.8f, 3.6f, -0.7f, col = false)

        // Realistic angled Jersey barriers
        barrier(-0.8f, 4.3f, 4.6f, alongX = true)
        barrier(-3.5f, -5.5f, 4.0f, alongX = true)
        barrier(4.5f, -5.9f, 4.0f, alongX = true)
        wallBox(3.8f, 0f, 2.2f, 4.45f, 2.15f, 6.2f)

        // Shipping containers & industrial drums
        metalBox(-13.8f, 0f, 7.2f, -10.8f, 2.55f, 13.4f)
        metalBox(10.2f, 0f, -13.6f, 13.2f, 2.55f, -7.4f)
        metalBox(-2.6f, 0f, -1.8f, -0.6f, 1.45f, 0.2f)
        metalBox(-1.9f, 1.45f, -1.5f, -0.7f, 2.35f, -0.3f)
        metalBox(5.8f, 0f, 8.2f, 7.6f, 1.3f, 9.9f)
        metalBox(-12.6f, 0f, -12.4f, -10.2f, 1.55f, -10.0f)

        // Clusters of cylindrical oil drums
        drum(-4.4f, 6.8f); drum(-5.1f, 7.2f); drum(-4.7f, 7.8f)
        drum(2.8f, 0.6f); drum(3.5f, 0.2f)
        drum(-9.8f, -4.4f); drum(-10.5f, -4.1f)
        drum(7.4f, -2.8f); drum(8.1f, -3.2f)

        val lightPos = floatArrayOf(
            -7.0f, 4.35f, 7.0f,
            7.0f, 4.35f, 5.0f,
            -6.5f, 4.35f, -8.0f,
            6.5f, 4.35f, -8.5f,
            0f, 0f, 0f,
            0f, 0f, 0f
        )
        val lightCol = floatArrayOf(
            3.3f, 3.5f, 3.7f,
            3.0f, 3.2f, 3.3f,
            3.5f, 3.6f, 3.3f,
            2.7f, 2.9f, 3.1f,
            0f, 0f, 0f,
            0f, 0f, 0f
        )

        for (i in 0 until 4) {
            val lx = lightPos[i * 3]; val ly = lightPos[i * 3 + 1]; val lz = lightPos[i * 3 + 2]
            metalBox(lx - 0.9f, ly + 0.05f, lz - 0.22f, lx + 0.9f, ly + 0.22f, lz + 0.22f, col = false)
            lamps.addBox(lx - 0.8f, ly - 0.04f, lz - 0.14f, lx + 0.8f, ly + 0.05f, lz + 0.14f, 1f)
        }

        return LevelGeometry(
            mapId = MapId.WAREHOUSE,
            floorStyle = FloorStyle.WET_CONCRETE,
            wallStyle = WallStyle.CONCRETE,
            floorMesh = floor.build(),
            wallMesh = walls.build(),
            metalMesh = metal.build(),
            lampEmissiveMesh = lamps.build(),
            colliders = colliders,
            lightPositions = lightPos,
            lightBaseColors = lightCol,
            lightCount = 4,
            flickerLightIndex = 2,
            skyColor = floatArrayOf(0.11f, 0.13f, 0.16f),
            groundColor = floatArrayOf(0.045f, 0.048f, 0.052f),
            fogColor = floatArrayOf(0.052f, 0.058f, 0.066f),
            fogDensity = 0.040f,
            ceilingHeight = ceilH,
            hasRain = false,
            playerSpawnX = 0.0f,
            playerSpawnZ = 12.6f,
            playerSpawnYaw = 0.0f,
            enemySpawns = listOf(
                -12.5f to -4.8f, -6.2f to -11.5f, 1.8f to -9.5f, 9.5f to -4.5f,
                13.2f to 2.5f, -4.5f to 1.8f, 6.5f to -12.5f, -12.8f to 2.2f
            )
        )
    }

    // --------------------------------------------------------------------------
    // MAP 2: SUBWAY TUNNEL / UNDERGROUND STATION
    // --------------------------------------------------------------------------
    private fun buildSubway(): LevelGeometry {
        val floor = MeshAccumulator()
        val walls = MeshAccumulator()
        val metal = MeshAccumulator()
        val lamps = MeshAccumulator()
        val colliders = mutableListOf<AABB>()

        fun tileWall(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, col: Boolean = true) {
            walls.addBox(x0, y0, z0, x1, y1, z1, 0.55f)
            if (col) colliders.add(AABB(x0, y0, z0, x1, y1, z1))
        }

        fun metalProp(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, col: Boolean = true) {
            metal.addBox(x0, y0, z0, x1, y1, z1, 0.5f)
            if (col) colliders.add(AABB(x0, y0, z0, x1, y1, z1))
        }

        val halfX = 9.2f
        val halfZ = 22.0f
        val ceilH = 4.2f

        // Wet station platform floor
        floor.addQuad(
            -halfX, 0f, halfZ, 0f, 0f,
            halfX, 0f, halfZ, 8f, 0f,
            halfX, 0f, -halfZ, 8f, 18f,
            -halfX, 0f, -halfZ, 0f, 18f,
            0f, 1f, 0f, 1f, 0f, 0f
        )

        // Arched concrete ceiling vault ribs along tunnel
        val archSteps = 6
        for (i in 0 until archSteps) {
            val a0 = (PI * i / archSteps).toFloat()
            val a1 = (PI * (i + 1) / archSteps).toFloat()
            val x0 = -cos(a0) * halfX
            val y0 = 2.6f + sin(a0) * (ceilH - 2.6f)
            val x1 = -cos(a1) * halfX
            val y1 = 2.6f + sin(a1) * (ceilH - 2.6f)
            walls.addFlatQuad(
                x0, y0, -halfZ, 0f, 0f,
                x1, y1, -halfZ, 2.5f, 0f,
                x1, y1, halfZ, 2.5f, 16f,
                x0, y0, halfZ, 0f, 16f
            )
        }

        // Tiled side walls & sealed tunnel ends
        tileWall(-halfX - 0.6f, 0f, -halfZ, -halfX, 2.9f, halfZ)
        tileWall(halfX, 0f, -halfZ, halfX + 0.6f, 2.9f, halfZ)
        tileWall(-halfX, 0f, -halfZ - 0.6f, halfX, ceilH, -halfZ)
        tileWall(-halfX, 0f, halfZ, halfX, ceilH, halfZ + 0.6f)

        // Heavy steel tunnel arch ribs & overhead pipework
        for (zRib in listOf(-16f, -10f, -4f, 2f, 8f, 14f)) {
            metal.addCylinder(-halfX + 0.1f, 0f, zRib, -halfX + 0.1f, 2.8f, zRib, 0.16f, 0.16f, 8)
            metal.addCylinder(halfX - 0.1f, 0f, zRib, halfX - 0.1f, 2.8f, zRib, 0.16f, 0.16f, 8)
            metal.addCylinder(-halfX + 0.2f, 2.8f, zRib, 0f, ceilH - 0.15f, zRib, 0.14f, 0.14f, 8)
            metal.addCylinder(halfX - 0.2f, 2.8f, zRib, 0f, ceilH - 0.15f, zRib, 0.14f, 0.14f, 8)
        }
        // Long overhead utility pipes
        metal.addCylinder(-5.8f, 3.45f, -halfZ, -5.8f, 3.45f, halfZ, 0.11f, 0.11f, 10)
        metal.addCylinder(5.8f, 3.45f, -halfZ, 5.8f, 3.45f, halfZ, 0.11f, 0.11f, 10)

        // Central metro rail tracks running down the right lane
        metal.addCylinder(5.2f, 0.05f, -halfZ, 5.2f, 0.05f, halfZ, 0.045f, 0.045f, 6)
        metal.addCylinder(6.8f, 0.05f, -halfZ, 6.8f, 0.05f, halfZ, 0.045f, 0.045f, 6)

        // Twin rows of tiled subway support columns
        for (zc in listOf(-14f, -7f, 0f, 7f, 14f)) {
            tileWall(-3.2f, 0f, zc - 0.45f, -2.3f, ceilH, zc + 0.45f)
            tileWall(2.3f, 0f, zc - 0.45f, 3.2f, ceilH, zc + 0.45f)
        }

        // Derelict stalled metro train car on the right track (great tactical cover!)
        metalProp(4.1f, 0.25f, -15.0f, 8.2f, 2.95f, -3.5f)
        // Train bogie wheels
        for (zw in listOf(-13.5f, -12.0f, -6.5f, -5.0f)) {
            metal.addCylinder(4.0f, 0.26f, zw, 4.35f, 0.26f, zw, 0.26f, 0.26f, 10)
        }

        // Concrete checkpoints & Jersey barriers across the concourse
        walls.addJerseyBarrier(-0.2f, 10.5f, 3.8f, 1.15f, 0.34f, 0.14f, true)
        colliders.add(AABB(-2.1f, 0f, 10.15f, 1.7f, 1.15f, 10.85f))

        walls.addJerseyBarrier(-5.6f, 3.5f, 4.0f, 1.15f, 0.34f, 0.14f, true)
        colliders.add(AABB(-7.6f, 0f, 3.15f, -3.6f, 1.15f, 3.85f))

        walls.addJerseyBarrier(0.0f, -2.5f, 3.6f, 1.15f, 0.34f, 0.14f, true)
        colliders.add(AABB(-1.8f, 0f, -2.85f, 1.8f, 1.15f, -2.15f))

        walls.addJerseyBarrier(-5.8f, -10.0f, 3.8f, 1.15f, 0.34f, 0.14f, true)
        colliders.add(AABB(-7.7f, 0f, -10.35f, -3.9f, 1.15f, -9.65f))

        // Ticket booths & oil drums
        metalProp(-8.4f, 0f, 11.0f, -6.0f, 2.35f, 14.5f)
        metalProp(-1.5f, 0f, -14.8f, 1.5f, 1.55f, -13.2f)
        metal.addOilDrum(5.6f, 0f, 4.5f); colliders.add(AABB(5.26f, 0f, 4.16f, 5.94f, 0.94f, 4.84f))
        metal.addOilDrum(6.3f, 0f, 5.1f); colliders.add(AABB(5.96f, 0f, 4.76f, 6.64f, 0.94f, 5.44f))
        metal.addOilDrum(-5.0f, 0f, -3.5f); colliders.add(AABB(-5.34f, 0f, -3.84f, -4.66f, 0.94f, -3.16f))

        // 5 eerie cold-green & emergency amber tunnel lights
        val lightPos = floatArrayOf(
            0.0f, 3.85f, 15.0f,
            0.0f, 3.85f, 5.0f,
            0.0f, 3.85f, -4.5f,
            -4.5f, 3.65f, -14.0f,
            4.5f, 3.65f, 10.0f,
            0f, 0f, 0f
        )
        val lightCol = floatArrayOf(
            2.4f, 3.4f, 3.1f,
            3.8f, 1.7f, 0.7f,   // Emergency amber bulkhead
            2.2f, 3.3f, 3.0f,
            3.5f, 1.2f, 0.6f,   // Flickering red-amber tunnel lamp
            2.4f, 3.1f, 2.9f,
            0f, 0f, 0f
        )

        for (i in 0 until 5) {
            val lx = lightPos[i * 3]; val ly = lightPos[i * 3 + 1]; val lz = lightPos[i * 3 + 2]
            lamps.addBox(lx - 0.7f, ly - 0.05f, lz - 0.14f, lx + 0.7f, ly + 0.06f, lz + 0.14f, 1f)
        }

        return LevelGeometry(
            mapId = MapId.SUBWAY,
            floorStyle = FloorStyle.WET_CONCRETE,
            wallStyle = WallStyle.SUBWAY_TILE,
            floorMesh = floor.build(),
            wallMesh = walls.build(),
            metalMesh = metal.build(),
            lampEmissiveMesh = lamps.build(),
            colliders = colliders,
            lightPositions = lightPos,
            lightBaseColors = lightCol,
            lightCount = 5,
            flickerLightIndex = 3,
            skyColor = floatArrayOf(0.06f, 0.10f, 0.10f),
            groundColor = floatArrayOf(0.03f, 0.04f, 0.04f),
            fogColor = floatArrayOf(0.025f, 0.038f, 0.040f),
            fogDensity = 0.052f,
            ceilingHeight = ceilH,
            hasRain = false,
            playerSpawnX = 0.0f,
            playerSpawnZ = 18.8f,
            playerSpawnYaw = 0.0f,
            enemySpawns = listOf(
                -5.8f to 7.0f, 5.8f to 6.5f, -0.5f to -0.5f, -6.2f to -6.5f,
                1.2f to -9.5f, -5.0f to -16.5f, 1.5f to -18.0f, 5.2f to -0.2f
            )
        )
    }

    // --------------------------------------------------------------------------
    // MAP 3: DERELICT OFFICE FLOOR (Tight CQB Rooms & Corridors)
    // --------------------------------------------------------------------------
    private fun buildOffice(): LevelGeometry {
        val floor = MeshAccumulator()
        val walls = MeshAccumulator()
        val metal = MeshAccumulator()
        val lamps = MeshAccumulator()
        val colliders = mutableListOf<AABB>()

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
            // Tabletop
            furniture(cx - hx, 0.74f, cz - hz, cx + hx, 0.82f, cz + hz, col = false)
            // Side pedestals
            furniture(cx - hx + 0.05f, 0f, cz - hz + 0.05f, cx - hx + 0.35f, 0.74f, cz + hz - 0.05f, col = false)
            furniture(cx + hx - 0.35f, 0f, cz - hz + 0.05f, cx + hx - 0.05f, 0.74f, cz + hz - 0.05f, col = false)
            // Monitor on desk
            furniture(cx - 0.28f, 0.82f, cz - 0.06f, cx + 0.28f, 1.18f, cz + 0.06f, col = false)
            colliders.add(AABB(cx - hx, 0f, cz - hz, cx + hx, 0.85f, cz + hz))
        }

        val halfW = 14.0f
        val ceilH = 3.25f

        floor.addQuad(
            -halfW, 0f, halfW, 0f, 0f,
            halfW, 0f, halfW, 12f, 0f,
            halfW, 0f, -halfW, 12f, 12f,
            -halfW, 0f, -halfW, 0f, 12f,
            0f, 1f, 0f, 1f, 0f, 0f
        )
        walls.addQuad(
            -halfW, ceilH, -halfW, 0f, 0f,
            halfW, ceilH, -halfW, 10f, 0f,
            halfW, ceilH, halfW, 10f, 10f,
            -halfW, ceilH, halfW, 0f, 10f,
            0f, -1f, 0f, 1f, 0f, 0f
        )

        // Outer shell
        plasterWall(-halfW - 0.5f, 0f, -halfW, -halfW, ceilH, halfW)
        plasterWall(halfW, 0f, -halfW, halfW + 0.5f, ceilH, halfW)
        plasterWall(-halfW, 0f, -halfW - 0.5f, halfW, ceilH, -halfW)
        plasterWall(-halfW, 0f, halfW, halfW, ceilH, halfW + 0.5f)

        // Central lobby corridor walls with CQB rooms on left & right
        // Left office wing wall (X = -3.8) with 2 doorways
        plasterWall(-4.1f, 0f, -14.0f, -3.7f, ceilH, -9.5f)
        plasterWall(-4.1f, 0f, -7.2f, -3.7f, ceilH, 1.5f)
        plasterWall(-4.1f, 0f, 3.8f, -3.7f, ceilH, 10.5f)
        plasterWall(-4.1f, 2.3f, -9.5f, -3.7f, ceilH, -7.2f, col = false)
        plasterWall(-4.1f, 2.3f, 1.5f, -3.7f, ceilH, 3.8f, col = false)

        // Left wing room divider (Z = -3.5) with doorway
        plasterWall(-14.0f, 0f, -3.7f, -9.6f, ceilH, -3.3f)
        plasterWall(-7.4f, 0f, -3.7f, -4.1f, ceilH, -3.3f)
        plasterWall(-9.6f, 2.3f, -3.7f, -7.4f, ceilH, -3.3f, col = false)

        // Right office wing wall (X = 3.8) with 2 doorways
        plasterWall(3.7f, 0f, -14.0f, 4.1f, ceilH, -8.0f)
        plasterWall(3.7f, 0f, -5.6f, 4.1f, ceilH, 2.8f)
        plasterWall(3.7f, 0f, 5.2f, 4.1f, ceilH, 10.5f)
        plasterWall(3.7f, 2.3f, -8.0f, 4.1f, ceilH, -5.6f, col = false)
        plasterWall(3.7f, 2.3f, 2.8f, 4.1f, ceilH, 5.2f, col = false)

        // Right wing divider (Z = -1.5)
        plasterWall(4.1f, 0f, -1.7f, 8.2f, ceilH, -1.3f)
        plasterWall(10.5f, 0f, -1.7f, 14.0f, ceilH, -1.3f)
        plasterWall(8.2f, 2.3f, -1.7f, 10.5f, ceilH, -1.3f, col = false)

        // Reception counter in main lobby
        plasterWall(-1.8f, 0f, 5.2f, 1.8f, 1.15f, 5.9f)

        // Office desks & tall server racks (great waist & full cover)
        officeDesk(-9.0f, 6.0f, true)
        officeDesk(-9.0f, 1.5f, true)
        officeDesk(-9.5f, -8.5f, true)
        officeDesk(9.0f, 6.2f, true)
        officeDesk(9.0f, -6.5f, false)

        // Tall dark metal server racks in server room / hallway
        furniture(-1.2f, 0f, -4.5f, 1.2f, 2.25f, -3.5f)
        furniture(-1.2f, 0f, -9.5f, 1.2f, 2.25f, -8.5f)
        furniture(11.6f, 0f, -11.8f, 13.2f, 2.25f, -9.2f)
        furniture(-13.2f, 0f, -12.5f, -11.4f, 2.25f, -10.0f)

        val lightPos = floatArrayOf(
            0.0f, 3.10f, 8.0f,
            0.0f, 3.10f, -6.5f,
            -9.0f, 3.10f, 4.0f,
            -9.0f, 3.10f, -8.5f,
            9.0f, 3.10f, 5.0f,
            9.0f, 3.10f, -7.5f
        )
        val lightCol = floatArrayOf(
            3.1f, 2.9f, 2.5f,
            2.8f, 2.7f, 2.4f,
            2.6f, 2.8f, 2.9f,
            3.4f, 1.6f, 1.1f,  // Warm flickering office panel
            2.7f, 2.8f, 2.5f,
            2.4f, 2.6f, 2.9f
        )

        for (i in 0 until 6) {
            val lx = lightPos[i * 3]; val ly = lightPos[i * 3 + 1]; val lz = lightPos[i * 3 + 2]
            lamps.addBox(lx - 0.65f, ly - 0.02f, lz - 0.35f, lx + 0.65f, ly + 0.04f, lz + 0.35f, 1f)
        }

        return LevelGeometry(
            mapId = MapId.OFFICE,
            floorStyle = FloorStyle.WET_CONCRETE,
            wallStyle = WallStyle.OFFICE_PLASTER,
            floorMesh = floor.build(),
            wallMesh = walls.build(),
            metalMesh = metal.build(),
            lampEmissiveMesh = lamps.build(),
            colliders = colliders,
            lightPositions = lightPos,
            lightBaseColors = lightCol,
            lightCount = 6,
            flickerLightIndex = 3,
            skyColor = floatArrayOf(0.09f, 0.095f, 0.105f),
            groundColor = floatArrayOf(0.045f, 0.042f, 0.040f),
            fogColor = floatArrayOf(0.045f, 0.046f, 0.048f),
            fogDensity = 0.046f,
            ceilingHeight = ceilH,
            hasRain = false,
            playerSpawnX = 0.0f,
            playerSpawnZ = 11.8f,
            playerSpawnYaw = 0.0f,
            enemySpawns = listOf(
                -8.2f to 4.2f, 8.2f to 4.2f, -0.4f to -1.2f, -8.5f to -6.5f,
                8.5f to -5.5f, 0.5f to -11.5f, -9.8f to -11.2f, 9.5f to -11.0f
            )
        )
    }

    // --------------------------------------------------------------------------
    // MAP 4: NIGHT INDUSTRIAL COURTYARD (Open-air Rain + Vans + Streetlights)
    // --------------------------------------------------------------------------
    private fun buildNightCourtyard(): LevelGeometry {
        val floor = MeshAccumulator()
        val walls = MeshAccumulator()
        val metal = MeshAccumulator()
        val lamps = MeshAccumulator()
        val colliders = mutableListOf<AABB>()

        fun wallBox(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, col: Boolean = true) {
            walls.addBox(x0, y0, z0, x1, y1, z1, 0.35f)
            if (col) colliders.add(AABB(x0, y0, z0, x1, y1, z1))
        }

        fun parkedVan(cx: Float, cz: Float, alongZ: Boolean) {
            // Detailed cargo van silhouette: lower chassis, upper cargo box, hood/cab, 4 cylindrical wheels
            if (alongZ) {
                metal.addBox(cx - 1.05f, 0.38f, cz - 2.65f, cx + 1.05f, 1.32f, cz + 2.65f, 0.5f)
                metal.addBox(cx - 1.00f, 1.32f, cz - 2.55f, cx + 1.00f, 2.28f, cz + 1.25f, 0.5f)
                // Sloped windshield/cab front
                metal.addBox(cx - 0.96f, 1.32f, cz + 1.25f, cx + 0.96f, 1.98f, cz + 1.75f, 0.5f)
                // 4 wheels
                for (wz in listOf(cz - 1.65f, cz + 1.65f)) {
                    metal.addCylinder(cx - 1.12f, 0.38f, wz, cx - 0.85f, 0.38f, wz, 0.38f, 0.38f, 12)
                    metal.addCylinder(cx + 0.85f, 0.38f, wz, cx + 1.12f, 0.38f, wz, 0.38f, 0.38f, 12)
                }
                // Glowing amber parking headlights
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
            metal.addCylinder(px, 0f, pz, px, 5.6f, pz, 0.11f, 0.07f, 10)
            metal.addCylinder(px, 5.55f, pz, px + armDx, 5.75f, pz, 0.055f, 0.045f, 8)
            lamps.addBox(px + armDx - 0.28f, 5.62f, pz - 0.14f, px + armDx + 0.28f, 5.74f, pz + 0.14f, 1f)
            colliders.add(AABB(px - 0.18f, 0f, pz - 0.18f, px + 0.18f, 5.6f, pz + 0.18f))
        }

        val halfW = 18.0f
        val wallH = 5.2f

        // Rain-slicked dark asphalt courtyard
        floor.addQuad(
            -halfW, 0f, halfW, 0f, 0f,
            halfW, 0f, halfW, 14f, 0f,
            halfW, 0f, -halfW, 14f, 14f,
            -halfW, 0f, -halfW, 0f, 14f,
            0f, 1f, 0f, 1f, 0f, 0f
        )

        // Tall perimeter concrete compound walls (open to overcast night sky!)
        wallBox(-halfW - 0.6f, 0f, -halfW, -halfW, wallH, halfW)
        wallBox(halfW, 0f, -halfW, halfW + 0.6f, wallH, halfW)
        wallBox(-halfW, 0f, -halfW - 0.6f, halfW, wallH, -halfW)
        wallBox(-halfW, 0f, halfW, halfW, wallH, halfW + 0.6f)

        // Guardhouse structure in center-left
        wallBox(-12.5f, 0f, -2.5f, -7.2f, 3.2f, 2.5f)

        // Parked tactical cargo vans
        parkedVan(-6.2f, 8.8f, alongZ = true)
        parkedVan(6.5f, 2.2f, alongZ = true)
        parkedVan(-1.5f, -9.8f, alongZ = false)

        // Concrete Jersey roadblock barriers
        walls.addJerseyBarrier(0.5f, 6.2f, 4.2f, 1.18f, 0.36f, 0.14f, true)
        colliders.add(AABB(-1.6f, 0f, 5.84f, 2.6f, 1.18f, 6.56f))

        walls.addJerseyBarrier(-3.5f, -1.8f, 4.0f, 1.18f, 0.36f, 0.14f, false)
        colliders.add(AABB(-3.86f, 0f, -3.8f, -3.14f, 1.18f, 0.2f))

        walls.addJerseyBarrier(8.5f, -8.5f, 4.4f, 1.18f, 0.36f, 0.14f, true)
        colliders.add(AABB(6.3f, 0f, -8.86f, 10.7f, 1.18f, -8.14f))

        // Industrial dumpsters & drums
        metal.addBox(12.2f, 0f, 9.5f, 15.2f, 1.45f, 11.4f, 0.5f)
        colliders.add(AABB(12.2f, 0f, 9.5f, 15.2f, 1.45f, 11.4f))
        metal.addBox(-15.5f, 0f, -14.2f, -12.0f, 2.5f, -9.2f, 0.45f)
        colliders.add(AABB(-15.5f, 0f, -14.2f, -12.0f, 2.5f, -9.2f))

        metal.addOilDrum(2.8f, 0f, -3.5f); colliders.add(AABB(2.46f, 0f, -3.84f, 3.14f, 0.94f, -3.16f))
        metal.addOilDrum(3.5f, 0f, -3.9f); colliders.add(AABB(3.16f, 0f, -4.24f, 3.84f, 0.94f, -3.56f))

        // 4 Tall sodium-vapor streetlights
        streetLamp(-14.5f, 8.0f, 1.5f)
        streetLamp(14.5f, 6.0f, -1.5f)
        streetLamp(-14.5f, -7.5f, 1.5f)
        streetLamp(14.5f, -9.5f, -1.5f)

        val lightPos = floatArrayOf(
            -13.0f, 5.55f, 8.0f,
            13.0f, 5.55f, 6.0f,
            -13.0f, 5.55f, -7.5f,
            13.0f, 5.55f, -9.5f,
            0f, 0f, 0f,
            0f, 0f, 0f
        )
        // Warm sodium-orange streetlights contrasting against cold rainy blue night sky
        val lightCol = floatArrayOf(
            5.2f, 3.2f, 1.3f,
            4.8f, 3.0f, 1.2f,
            5.0f, 3.1f, 1.2f,
            4.4f, 2.8f, 1.3f,
            0f, 0f, 0f,
            0f, 0f, 0f
        )

        return LevelGeometry(
            mapId = MapId.COURTYARD,
            floorStyle = FloorStyle.WET_ASPHALT,
            wallStyle = WallStyle.CONCRETE,
            floorMesh = floor.build(),
            wallMesh = walls.build(),
            metalMesh = metal.build(),
            lampEmissiveMesh = lamps.build(),
            colliders = colliders,
            lightPositions = lightPos,
            lightBaseColors = lightCol,
            lightCount = 4,
            flickerLightIndex = 1,
            skyColor = floatArrayOf(0.08f, 0.11f, 0.17f),
            groundColor = floatArrayOf(0.03f, 0.035f, 0.045f),
            fogColor = floatArrayOf(0.032f, 0.042f, 0.060f),
            fogDensity = 0.035f,
            ceilingHeight = 0.0f, // Open sky!
            hasRain = true,
            playerSpawnX = 0.5f,
            playerSpawnZ = 14.5f,
            playerSpawnYaw = 0.0f,
            enemySpawns = listOf(
                -10.0f to 5.5f, 10.5f to 3.5f, -0.5f to -3.8f, 11.2f to -5.0f,
                -8.5f to -11.5f, 4.5f to -13.5f, -14.2f to -3.2f, 1.5f to -14.8f
            )
        )
    }
}
