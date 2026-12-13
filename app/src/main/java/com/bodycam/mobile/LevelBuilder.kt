package com.bodycam.mobile

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class MapId(
    val shortName: String,
    val displayName: String,
    val subtitle: String,
    val primaryFaction: FactionKit,
    val secondaryFaction: FactionKit
) {
    // --- 6 REQUESTED MAPS ---
    INDUSTRIAL("INDUSTRIAL", "01 // INDUSTRIAL COMPLEX", "FACTORY HALLS, CATWALKS & TECH CORRIDORS", FactionKit.SCAVENGER, FactionKit.PMC_CONTRACTOR),
    APARTMENTS("APARTMENTS", "02 // RESIDENTIAL BLOCK", "MULTI-FLOOR APARTMENTS, STAIRWELLS & LOBBY", FactionKit.SWAT_HEAVY, FactionKit.SCAVENGER),
    CITY_NIGHT("CITY NIGHT", "03 // NIGHT CITY BLOCK", "STREETS, ALLEYS, ENTERABLE SHOPS & RAIN", FactionKit.NIGHT_OPS, FactionKit.PMC_CONTRACTOR),
    PARKING("PARKING", "04 // UNDERGROUND PARKING", "MULTI-LEVEL GARAGE, RAMPS & CARS", FactionKit.PMC_CONTRACTOR, FactionKit.SWAT_HEAVY),
    OFFICE("OFFICE", "05 // OFFICE COMPLEX", "MULTI-FLOOR OFFICES, SERVERS & GLASS ROOMS", FactionKit.SWAT_HEAVY, FactionKit.NIGHT_OPS),
    COUNTRYSIDE("COMPOUND", "06 // COUNTRYSIDE ESTATE", "MAIN HOUSE, GARAGES & PERIMETER YARD", FactionKit.MILITIA_WOODLAND, FactionKit.SCAVENGER),

    // --- 5 BONUS ORIGINAL MAPS ---
    HOSPITAL("HOSPITAL", "07 // ABANDONED HOSPITAL", "CLINICAL WARDS, OR WING & MORGUE", FactionKit.CBRN_HAZMAT, FactionKit.SCAVENGER),
    METRO("METRO", "08 // METRO STATION", "VAULTED TUNNELS, STALLED TRAIN & SERVICE HALL", FactionKit.NIGHT_OPS, FactionKit.CBRN_HAZMAT),
    FREIGHTER("FREIGHTER", "09 // CARGO FREIGHTER", "CONTAINER DECK, BRIDGE CATWALK & NIGHT RAIN", FactionKit.PMC_CONTRACTOR, FactionKit.NIGHT_OPS),
    BUNKER("BUNKER", "10 // DEEP BUNKER", "BLAST CORRIDORS, REACTOR HALL & COMMAND", FactionKit.CBRN_HAZMAT, FactionKit.SWAT_HEAVY),
    CONSTRUCTION("HIGH-RISE", "11 // HIGH-RISE SITE", "EXPOSED CONCRETE SKELETON & SCAFFOLD RAMPS", FactionKit.MILITIA_WOODLAND, FactionKit.PMC_CONTRACTOR),

    // --- 15 NEW TACTICAL MAPS (12..26) ---
    PRISON("PRISON", "12 // MAX-SEC PRISON", "CELLBLOCK TIERS, WATCH BRIDGE & LOCKDOWN", FactionKit.SWAT_HEAVY, FactionKit.SCAVENGER),
    AIRPORT("AIRPORT", "13 // CARGO TERMINAL", "CONCOURSE, BAGGAGE BAYS & GLASS GATES", FactionKit.SWAT_HEAVY, FactionKit.PMC_CONTRACTOR),
    MALL("MALL", "14 // DEAD SHOPPING MALL", "TWO-LEVEL ATRIUM, SHOPS & BALCONY", FactionKit.SCAVENGER, FactionKit.NIGHT_OPS),
    TRAIN_YARD("RAIL YARD", "15 // NIGHT RAIL YARD", "FREIGHT CARS, SWITCH SHED & RAINY TRACKS", FactionKit.MILITIA_WOODLAND, FactionKit.SCAVENGER),
    OIL_RIG("OIL RIG", "16 // OFFSHORE OIL RIG", "STEEL DECKS, SEPARATORS & STORM RAIN", FactionKit.PMC_CONTRACTOR, FactionKit.NIGHT_OPS),
    POLICE_HQ("PRECINCT", "17 // POLICE PRECINCT", "BULLPEN, HOLDING CELLS & ARMORY VAULT", FactionKit.SWAT_HEAVY, FactionKit.NIGHT_OPS),
    POWER_PLANT("POWER PLANT", "18 // TURBINE HALL", "GENERATOR CORES, GALLERY & CATWALKS", FactionKit.CBRN_HAZMAT, FactionKit.PMC_CONTRACTOR),
    SEWER("SEWERS", "19 // FLOODED SEWERS", "DRAINAGE CHANNELS, PIPES & SLUICE GATES", FactionKit.CBRN_HAZMAT, FactionKit.SCAVENGER),
    BANK_VAULT("BANK", "20 // CENTRAL BANK", "ATRIUM COLUMNS, TELLER GLASS & VAULT", FactionKit.SWAT_HEAVY, FactionKit.PMC_CONTRACTOR),
    HOTEL("HOTEL", "21 // ABANDONED HOTEL", "GRAND LOBBY, GUEST SUITES & MEZZANINE", FactionKit.PMC_CONTRACTOR, FactionKit.SCAVENGER),
    MILITARY_BASE("AIRFIELD", "22 // AIRFIELD HANGAR", "TWIN HANGARS, CHECKPOINT & TARMAC", FactionKit.MILITIA_WOODLAND, FactionKit.SWAT_HEAVY),
    PHARMA_LAB("BIOLAB", "23 // BIOLAB FACILITY", "CLEANROOMS, QUARANTINE GLASS & AIRLOCKS", FactionKit.CBRN_HAZMAT, FactionKit.NIGHT_OPS),
    NIGHTCLUB("CLUB", "24 // UNDERGROUND CLUB", "MAIN FLOOR, VIP BALCONY & BACKSTAGE", FactionKit.NIGHT_OPS, FactionKit.PMC_CONTRACTOR),
    SHIPYARD("SHIPYARD", "25 // DRYDOCK SHIPYARD", "CRANE PILLARS, HULL BLOCKS & DOCK RAIN", FactionKit.PMC_CONTRACTOR, FactionKit.MILITIA_WOODLAND),
    DATA_CENTER("SERVERS", "26 // BLACKSITE SERVERS", "RACK AISLES, COOLING HALL & CORE", FactionKit.NIGHT_OPS, FactionKit.SWAT_HEAVY);

    fun next(): MapId {
        val all = values()
        return all[(ordinal + 1) % all.size]
    }
}

enum class FloorStyle { WET_CONCRETE, WET_ASPHALT }
enum class WallStyle { CONCRETE, SUBWAY_TILE, OFFICE_PLASTER, BRICK, HOSPITAL_TILE }
enum class SurfaceType { CONCRETE, METAL, ASPHALT, OFFICE }

data class FloorZone(
    val minX: Float, val maxX: Float,
    val minZ: Float, val maxZ: Float,
    val yStart: Float, val yEnd: Float,
    val rampAxis: Int = 0, // 0=flat, 1=ramp X, 2=ramp Z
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

class BreakableProp(
    val box: AABB,
    val isGlass: Boolean = true,
    var hp: Int = 20,
    var broken: Boolean = false
)

class AmmoResupplyCrate(
    val x: Float, val y: Float, val z: Float,
    var usesLeft: Int = 3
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
    val extraOccluders: List<AABB>,
    val floorZones: List<FloorZone>,
    val doors: List<InteractiveDoor>,
    val breakables: List<BreakableProp>,
    val ammoCrates: List<AmmoResupplyCrate>,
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
    val sectors: List<List<Pair<Float, Float>>>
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
        MapId.INDUSTRIAL -> buildIndustrialComplex()
        MapId.APARTMENTS -> buildResidentialApartments()
        MapId.CITY_NIGHT -> buildNightCityBlock()
        MapId.PARKING -> buildUndergroundParking()
        MapId.OFFICE -> buildOfficeComplex()
        MapId.COUNTRYSIDE -> buildCountrysideCompound()
        MapId.HOSPITAL -> buildAbandonedHospital()
        MapId.METRO -> buildMetroStation()
        MapId.FREIGHTER -> buildCargoFreighter()
        MapId.BUNKER -> buildDeepBunker()
        MapId.CONSTRUCTION -> buildHighRiseConstruction()
        MapId.PRISON -> ExtraLevels.buildPrison()
        MapId.AIRPORT -> ExtraLevels.buildAirportTerminal()
        MapId.MALL -> ExtraLevels.buildShoppingMall()
        MapId.TRAIN_YARD -> ExtraLevels.buildNightTrainYard()
        MapId.OIL_RIG -> ExtraLevels.buildOffshoreOilRig()
        MapId.POLICE_HQ -> ExtraLevels.buildPolicePrecinct()
        MapId.POWER_PLANT -> ExtraLevels.buildPowerPlant()
        MapId.SEWER -> ExtraLevels.buildFloodedSewers()
        MapId.BANK_VAULT -> ExtraLevels.buildCentralBank()
        MapId.HOTEL -> ExtraLevels.buildAbandonedHotel()
        MapId.MILITARY_BASE -> ExtraLevels.buildAirfieldHangar()
        MapId.PHARMA_LAB -> ExtraLevels.buildBiolabFacility()
        MapId.NIGHTCLUB -> ExtraLevels.buildUndergroundClub()
        MapId.SHIPYARD -> ExtraLevels.buildDrydockShipyard()
        MapId.DATA_CENTER -> ExtraLevels.buildBlacksiteServers()
    }

    internal fun buildUnitCubeMesh(): MeshBuffer {
        val acc = MeshAccumulator()
        acc.addBox(-1f, 0f, -1f, 1f, 1f, 1f, 0.5f)
        return acc.build()
    }

    internal class BuilderCtx(val halfX: Float, val halfZ: Float, val ceilH: Float, val indoor: Boolean) {
        val floor = MeshAccumulator()
        val walls = MeshAccumulator()
        val metal = MeshAccumulator()
        val lamps = MeshAccumulator()
        val colliders = mutableListOf<AABB>()
        val extraOccluders = mutableListOf<AABB>()
        val zones = mutableListOf<FloorZone>()
        val doors = mutableListOf<InteractiveDoor>()
        val breakables = mutableListOf<BreakableProp>()
        val crates = mutableListOf<AmmoResupplyCrate>()

        init {
            val tileU = (halfX * 0.75f).coerceAtLeast(8f)
            val tileV = (halfZ * 0.75f).coerceAtLeast(8f)
            floor.addQuad(
                -halfX, 0f, halfZ, 0f, 0f,
                halfX, 0f, halfZ, tileU, 0f,
                halfX, 0f, -halfZ, tileU, tileV,
                -halfX, 0f, -halfZ, 0f, tileV,
                0f, 1f, 0f, 1f, 0f, 0f
            )
            if (indoor && ceilH > 0.5f) {
                walls.addQuad(
                    -halfX, ceilH, -halfZ, 0f, 0f,
                    halfX, ceilH, -halfZ, tileU * 0.8f, 0f,
                    halfX, ceilH, halfZ, tileU * 0.8f, tileV * 0.8f,
                    -halfX, ceilH, halfZ, 0f, tileV * 0.8f,
                    0f, -1f, 0f, 1f, 0f, 0f
                )
            }
            val pH = if (ceilH > 0.5f) ceilH else 5.6f
            wallBox(-halfX - 0.6f, 0f, -halfZ, -halfX, pH, halfZ)
            wallBox(halfX, 0f, -halfZ, halfX + 0.6f, pH, halfZ)
            wallBox(-halfX, 0f, -halfZ - 0.6f, halfX, pH, -halfZ)
            wallBox(-halfX, 0f, halfZ, halfX, pH, halfZ + 0.6f)
        }

        fun wallBox(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, col: Boolean = true, uv: Float = 0.36f, occlude: Boolean = true) {
            walls.addBox(x0, y0, z0, x1, y1, z1, uv)
            val box = AABB(x0, y0, z0, x1, y1, z1)
            if (col) colliders.add(box)
            else if (occlude) extraOccluders.add(box)
        }

        fun metalBox(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, col: Boolean = true, uv: Float = 0.45f, occlude: Boolean = true) {
            metal.addBox(x0, y0, z0, x1, y1, z1, uv)
            val box = AABB(x0, y0, z0, x1, y1, z1)
            if (col) colliders.add(box)
            else if (occlude) extraOccluders.add(box)
        }

        fun barrier(cx: Float, cz: Float, len: Float, alongX: Boolean) {
            val h = 1.18f; val bw = 0.36f
            walls.addJerseyBarrier(cx, cz, len, h, bw, 0.14f, alongX)
            if (alongX) colliders.add(AABB(cx - len * 0.5f, 0f, cz - bw, cx + len * 0.5f, h, cz + bw))
            else colliders.add(AABB(cx - bw, 0f, cz - len * 0.5f, cx + bw, h, cz + len * 0.5f))
        }

        fun drum(cx: Float, cz: Float) {
            metal.addOilDrum(cx, 0f, cz, 0.31f, 0.92f)
            colliders.add(AABB(cx - 0.34f, 0f, cz - 0.34f, cx + 0.34f, 0.94f, cz + 0.34f))
        }

        fun car(cx: Float, cz: Float, alongZ: Boolean) {
            metal.addSedanCar(cx, 0f, cz, alongZ)
            if (alongZ) colliders.add(AABB(cx - 0.98f, 0f, cz - 2.22f, cx + 0.98f, 1.50f, cz + 2.22f))
            else colliders.add(AABB(cx - 2.22f, 0f, cz - 0.98f, cx + 2.22f, 1.50f, cz + 0.98f))
        }

        fun shelf(cx: Float, cz: Float, alongX: Boolean) {
            metal.addIndustrialShelf(cx, 0f, cz, alongX)
            val hx = if (alongX) 1.38f else 0.44f
            val hz = if (alongX) 0.44f else 1.38f
            colliders.add(AABB(cx - hx, 0f, cz - hz, cx + hx, 2.25f, cz + hz))
        }

        fun bed(cx: Float, cz: Float, alongZ: Boolean) {
            metal.addBedOrStretcher(cx, 0f, cz, alongZ)
            val hx = if (alongZ) 0.54f else 1.08f
            val hz = if (alongZ) 1.08f else 0.54f
            colliders.add(AABB(cx - hx, 0f, cz - hz, cx + hx, 0.80f, cz + hz))
        }

        fun ammoCrate(cx: Float, cy: Float, cz: Float) {
            metal.addAmmoCrate(cx, cy, cz)
            colliders.add(AABB(cx - 0.52f, cy, cz - 0.36f, cx + 0.52f, cy + 0.54f, cz + 0.36f))
            crates.add(AmmoResupplyCrate(cx, cy, cz))
        }

        fun debris(cx: Float, cz: Float) {
            walls.addDebrisCluster(cx, 0f, cz)
        }

        fun addStairsX(z0: Float, z1: Float, xLow: Float, xHigh: Float, yHigh: Float, surf: SurfaceType = SurfaceType.METAL) {
            val steps = 8
            for (s in 0 until steps) {
                val t0 = s / steps.toFloat(); val t1 = (s + 1) / steps.toFloat()
                val xa = xLow + (xHigh - xLow) * t0
                val xb = xLow + (xHigh - xLow) * t1
                val yTop = yHigh * t1
                if (surf == SurfaceType.METAL) metalBox(minOf(xa, xb), 0f, z0, maxOf(xa, xb), yTop, z1, col = false)
                else wallBox(minOf(xa, xb), 0f, z0, maxOf(xa, xb), yTop, z1, col = false)
            }
            val yAtMinX = if (xHigh < xLow) yHigh else 0f
            val yAtMaxX = if (xHigh < xLow) 0f else yHigh
            zones.add(FloorZone(minOf(xLow, xHigh), maxOf(xLow, xHigh), z0, z1, yAtMinX, yAtMaxX, rampAxis = 1, surface = surf))
        }

        fun addStairsZ(x0: Float, x1: Float, zLow: Float, zHigh: Float, yHigh: Float, surf: SurfaceType = SurfaceType.METAL) {
            val steps = 8
            for (s in 0 until steps) {
                val t0 = s / steps.toFloat(); val t1 = (s + 1) / steps.toFloat()
                val za = zLow + (zHigh - zLow) * t0
                val zb = zLow + (zHigh - zLow) * t1
                val yTop = yHigh * t1
                if (surf == SurfaceType.METAL) metalBox(x0, 0f, minOf(za, zb), x1, yTop, maxOf(za, zb), col = false)
                else wallBox(x0, 0f, minOf(za, zb), x1, yTop, maxOf(za, zb), col = false)
            }
            val yAtMinZ = if (zHigh < zLow) yHigh else 0f
            val yAtMaxZ = if (zHigh < zLow) 0f else yHigh
            zones.add(FloorZone(x0, x1, minOf(zLow, zHigh), maxOf(zLow, zHigh), yAtMinZ, yAtMaxZ, rampAxis = 2, surface = surf))
        }

        fun addCeilingLamps(lightPos: FloatArray, count: Int) {
            for (i in 0 until count) {
                val lx = lightPos[i * 3]; val ly = lightPos[i * 3 + 1]; val lz = lightPos[i * 3 + 2]
                metalBox(lx - 0.85f, ly + 0.04f, lz - 0.20f, lx + 0.85f, ly + 0.18f, lz + 0.20f, col = false, occlude = false)
                lamps.addBox(lx - 0.75f, ly - 0.04f, lz - 0.12f, lx + 0.75f, ly + 0.04f, lz + 0.12f, 1f)
            }
        }

        fun streetLamp(px: Float, pz: Float, armDx: Float) {
            metal.addCylinder(px, 0f, pz, px, 5.8f, pz, 0.11f, 0.07f, 10)
            metal.addCylinder(px, 5.75f, pz, px + armDx, 5.95f, pz, 0.055f, 0.045f, 8)
            lamps.addBox(px + armDx - 0.28f, 5.82f, pz - 0.14f, px + armDx + 0.28f, 5.94f, pz + 0.14f, 1f)
            colliders.add(AABB(px - 0.18f, 0f, pz - 0.18f, px + 0.18f, 5.8f, pz + 0.18f))
        }

        fun finish(
            mapId: MapId,
            floorStyle: FloorStyle,
            wallStyle: WallStyle,
            baseSurf: SurfaceType,
            lightPos: FloatArray,
            lightCol: FloatArray,
            lightCount: Int,
            flickerIdx: Int,
            sky: FloatArray,
            ground: FloatArray,
            fog: FloatArray,
            fogDensity: Float,
            hasRain: Boolean,
            spawnX: Float,
            spawnZ: Float,
            sectors: List<List<Pair<Float, Float>>>
        ): LevelGeometry = LevelGeometry(
            mapId = mapId, floorStyle = floorStyle, wallStyle = wallStyle, baseSurface = baseSurf,
            isOutdoor = !indoor,
            floorMesh = floor.build(), wallMesh = walls.build(), metalMesh = metal.build(),
            lampEmissiveMesh = lamps.build(), doorUnitMesh = buildUnitCubeMesh(),
            colliders = colliders, extraOccluders = extraOccluders, floorZones = zones, doors = doors, breakables = breakables, ammoCrates = crates,
            lightPositions = lightPos, lightBaseColors = lightCol, lightCount = lightCount, flickerLightIndex = flickerIdx,
            skyColor = sky, groundColor = ground, fogColor = fog, fogDensity = fogDensity,
            ceilingHeight = if (indoor) ceilH else 0f, hasRain = hasRain,
            playerSpawnX = spawnX, playerSpawnZ = spawnZ, playerSpawnYaw = 0f,
            sectors = sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 1: ABANDONED INDUSTRIAL COMPLEX (Huge 52x56m Factory + Catwalks + 4 Sectors)
    // --------------------------------------------------------------------------
    private fun buildIndustrialComplex(): LevelGeometry {
        val c = BuilderCtx(26f, 28f, 6.2f, indoor = true)

        // Structural columns & overhead pipework
        for (px in listOf(-14f, 0f, 14f)) {
            for (pz in listOf(-16f, -4f, 8f, 18f)) {
                c.wallBox(px - 0.55f, 0f, pz - 0.55f, px + 0.55f, 6.2f, pz + 0.55f)
            }
        }
        for (zb in listOf(-18f, -6f, 6f, 18f)) {
            c.wallBox(-26f, 5.6f, zb - 0.35f, 26f, 6.2f, zb + 0.35f, col = false)
            c.metal.addCylinder(-26f, 5.35f, zb + 0.45f, 26f, 5.35f, zb + 0.45f, 0.09f, 0.09f, 8)
        }

        // West Control Room & East Foundry Partition with interactive doors & breakable glass
        c.wallBox(-26f, 0f, 3f, -17f, 3.8f, 3.6f)
        c.wallBox(-14.2f, 0f, 3f, -8f, 3.8f, 3.6f)
        c.wallBox(-17f, 2.5f, 3f, -14.2f, 3.8f, 3.6f, col = false)
        c.doors.add(InteractiveDoor(-15.6f, 0f, 3.3f, 1.35f, 2.5f, 0.15f, -2.4f, 0f))

        c.wallBox(6f, 0f, -6f, 12f, 3.8f, -5.4f)
        c.wallBox(14.8f, 0f, -6f, 26f, 3.8f, -5.4f)
        c.wallBox(12f, 2.5f, -6f, 14.8f, 3.8f, -5.4f, col = false)
        c.doors.add(InteractiveDoor(13.4f, 0f, -5.7f, 1.35f, 2.5f, 0.15f, 2.4f, 0f))

        // Central breached glass control booth
        c.wallBox(-5f, 0f, -3f, -1.5f, 1.05f, -2.5f)
        c.breakables.add(BreakableProp(AABB(-4.95f, 1.05f, -2.82f, -1.55f, 2.45f, -2.68f)))

        // North Elevated Steel Catwalk & Walkable Stairs (Y = 2.4m)
        c.addStairsZ(-22f, -19.2f, -16f, -21.5f, 2.4f, SurfaceType.METAL)
        c.metalBox(-22f, 2.22f, -27.2f, 18f, 2.4f, -21.5f, col = false)
        c.metalBox(-19.2f, 2.4f, -21.65f, 18f, 3.25f, -21.5f, col = false)
        c.zones.add(FloorZone(-22f, 18f, -27.2f, -21.5f, 2.4f, 2.4f, 0, SurfaceType.METAL))

        // Factory shelves, containers, barrels, Jersey barriers & debris
        c.metalBox(-23f, 0f, 10f, -19.5f, 2.8f, 19f)
        c.metalBox(18f, 0f, -19f, 22f, 2.8f, -10f)
        c.shelf(-9f, 12f, true); c.shelf(-9f, -10f, true); c.shelf(9f, 10f, false); c.shelf(9f, -14f, true)
        c.barrier(0f, 11f, 5.4f, true); c.barrier(-5f, -12f, 4.8f, true); c.barrier(6f, 2f, 4.6f, false)
        c.drum(-4f, 15f); c.drum(-4.8f, 15.5f); c.drum(12f, 4f); c.drum(12.7f, 4.5f)
        c.debris(-12f, -2f); c.debris(4f, -16f)

        // Tactical Ammo Resupply Crates for 10-15 min operation
        c.ammoCrate(-18f, 0f, 18f)
        c.ammoCrate(16f, 0f, -2f)
        c.ammoCrate(-4f, 2.4f, -24.5f)

        val lPos = floatArrayOf(-12f, 5.7f, 14f, 12f, 5.7f, 14f, -12f, 5.7f, -6f, 12f, 5.7f, -8f, 0f, 5.7f, -22f, 0f, 5.7f, 2f)
        val lCol = floatArrayOf(3.8f, 4.0f, 4.2f, 3.5f, 3.7f, 3.8f, 3.9f, 4.0f, 3.6f, 3.3f, 3.5f, 3.7f, 3.8f, 2.6f, 1.5f, 3.2f, 3.4f, 3.6f)
        c.addCeilingLamps(lPos, 6)

        val sectors = listOf(
            listOf(-11f to 10f, 8f to 11f, -2f to 6f, 15f to 8f, -17f to 8f, 3f to 14f, -7f to 4f),
            listOf(-18f to -2f, -8f to -6f, 3f to -4f, 16f to -2f, 11f to -9f, -3f to -9f, 20f to 2f),
            listOf(-18f to -14f, -9f to -16f, 2f to -15f, 14f to -16f, 21f to -14f, -4f to -19f, 8f to -20f),
            listOf(-15f to -23f, -5f to -24f, 6f to -24f, 15f to -23f, -19f to -19f, 19f to -21f, 0f to -14f)
        )

        return c.finish(
            MapId.INDUSTRIAL, FloorStyle.WET_CONCRETE, WallStyle.CONCRETE, SurfaceType.CONCRETE,
            lPos, lCol, 6, 2,
            floatArrayOf(0.11f, 0.13f, 0.16f), floatArrayOf(0.045f, 0.048f, 0.052f), floatArrayOf(0.048f, 0.054f, 0.062f),
            0.030f, false, 0f, 24f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 2: RESIDENTIAL APARTMENT BLOCK (Apartments, Stairwell, Elevator Lobby)
    // --------------------------------------------------------------------------
    private fun buildResidentialApartments(): LevelGeometry {
        val c = BuilderCtx(20f, 26f, 5.6f, indoor = true)

        // Central stairwell corridor (X in [-4, 4]) + apartments on West & East wings
        c.wallBox(-4.4f, 0f, -26f, -3.9f, 3.4f, -14f)
        c.wallBox(-4.4f, 0f, -11.5f, -3.9f, 3.4f, 2f)
        c.wallBox(-4.4f, 0f, 4.5f, -3.9f, 3.4f, 18f)
        c.doors.add(InteractiveDoor(-4.15f, 0f, 3.25f, 0.14f, 2.4f, 1.2f, 0f, 2.2f))
        c.doors.add(InteractiveDoor(-4.15f, 0f, -12.75f, 0.14f, 2.4f, 1.2f, 0f, -2.2f))

        c.wallBox(3.9f, 0f, -26f, 4.4f, 3.4f, -10f)
        c.wallBox(3.9f, 0f, -7.5f, 4.4f, 3.4f, 6f)
        c.wallBox(3.9f, 0f, 8.5f, 4.4f, 3.4f, 18f)
        c.doors.add(InteractiveDoor(4.15f, 0f, 7.25f, 0.14f, 2.4f, 1.2f, 0f, 2.2f))
        c.doors.add(InteractiveDoor(4.15f, 0f, -8.75f, 0.14f, 2.4f, 1.2f, 0f, -2.2f))

        // Apartment room dividers with doors & living-room glass partitions
        c.wallBox(-20f, 0f, -4f, -12f, 3.4f, -3.5f)
        c.wallBox(-9.5f, 0f, -4f, -4.4f, 3.4f, -3.5f)
        c.wallBox(4.4f, 0f, -1f, 11.5f, 3.4f, -0.5f)
        c.wallBox(14f, 0f, -1f, 20f, 3.4f, -0.5f)
        c.breakables.add(BreakableProp(AABB(-12f, 0.9f, -3.82f, -9.5f, 2.3f, -3.68f)))

        // Upper 2nd-floor apartment mezzanine & concrete stairwell at North end
        c.addStairsZ(-2.6f, 2.6f, -15f, -20.5f, 2.3f, SurfaceType.CONCRETE)
        c.wallBox(-18f, 2.1f, -25.6f, 18f, 2.3f, -20.5f, col = false)
        c.zones.add(FloorZone(-18f, 18f, -25.6f, -20.5f, 2.3f, 2.3f, 0, SurfaceType.OFFICE))

        // Apartment furniture: beds, shelves, elevator shafts, debris
        c.bed(-14f, 10f, true); c.bed(-14f, -11f, false); c.bed(14f, 11f, true); c.bed(14f, -12f, false)
        c.shelf(-17f, 2f, false); c.shelf(17f, 4f, false); c.shelf(-10f, -15f, true)
        c.metalBox(-2.2f, 0f, 12f, 2.2f, 3.2f, 14.2f) // Elevator shaft core
        c.debris(0f, 4f); c.debris(-11f, 6f); c.debris(11f, -6f)

        c.ammoCrate(0f, 0f, 18f); c.ammoCrate(-15f, 0f, -1f); c.ammoCrate(12f, 2.3f, -23f)

        val lPos = floatArrayOf(0f, 3.2f, 16f, 0f, 3.2f, 0f, -12f, 3.2f, 9f, 12f, 3.2f, 9f, -12f, 3.2f, -12f, 12f, 3.2f, -12f)
        val lCol = floatArrayOf(3.2f, 2.8f, 2.2f, 3.4f, 2.9f, 2.3f, 3.0f, 2.6f, 2.0f, 2.8f, 2.7f, 2.4f, 3.5f, 1.8f, 1.2f, 2.9f, 2.8f, 2.5f)
        c.addCeilingLamps(lPos, 6)

        val sectors = listOf(
            listOf(-10f to 12f, 10f to 12f, -1f to 8f, -14f to 5f, 14f to 5f, 2f to 2f),
            listOf(-12f to -1f, 12f to -3f, -1f to -6f, -16f to -8f, 15f to -9f, 1f to -11f),
            listOf(-12f to -16f, 12f to -16f, -16f to -18f, 16f to -18f, 0f to -18f, -6f to -15f),
            listOf(-12f to -23f, 0f to -23f, 12f to -23f, -6f to -22f, 6f to -22f, 15f to -24f)
        )

        return c.finish(
            MapId.APARTMENTS, FloorStyle.WET_CONCRETE, WallStyle.BRICK, SurfaceType.OFFICE,
            lPos, lCol, 6, 4,
            floatArrayOf(0.09f, 0.085f, 0.08f), floatArrayOf(0.04f, 0.038f, 0.036f), floatArrayOf(0.042f, 0.040f, 0.038f),
            0.038f, false, 0f, 22.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 3: NIGHT CITY BLOCK (Streets, Enterable Corner Buildings, Cars, Rain)
    // --------------------------------------------------------------------------
    private fun buildNightCityBlock(): LevelGeometry {
        val c = BuilderCtx(28f, 28f, 0f, indoor = false)

        // 4 Corner Enterable Buildings creating a city crossroad + alleyways
        // SW Corner Store (enterable with doorway & breakable storefront glass!)
        c.wallBox(-24f, 0f, 6f, -10f, 4.4f, 6.5f)
        c.wallBox(-24f, 0f, 6f, -23.5f, 4.4f, 20f)
        c.wallBox(-24f, 0f, 19.5f, -10f, 4.4f, 20f)
        c.wallBox(-10.5f, 0f, 6f, -10f, 1.0f, 14f)
        c.breakables.add(BreakableProp(AABB(-10.32f, 1.0f, 6.6f, -10.18f, 2.8f, 13.8f)))
        c.doors.add(InteractiveDoor(-10.25f, 0f, 16.5f, 0.15f, 2.5f, 1.3f, 0f, 2.3f))

        // NE Corner Building
        c.wallBox(10f, 0f, -20f, 24f, 4.6f, -19.5f)
        c.wallBox(23.5f, 0f, -20f, 24f, 4.6f, -6f)
        c.wallBox(10f, 0f, -6.5f, 24f, 4.6f, -6f)
        c.wallBox(10f, 0f, -20f, 10.5f, 4.6f, -12f)
        c.doors.add(InteractiveDoor(10.25f, 0f, -9.2f, 0.15f, 2.5f, 1.3f, 0f, -2.3f))

        // NW & SE Alleyway Buildings
        c.wallBox(-24f, 0f, -22f, -11f, 5.2f, -10f)
        c.wallBox(12f, 0f, 10f, 24f, 5.0f, 21f)

        // Parked cars & police roadblocks along the wet city avenues
        c.car(-4.5f, 14f, true); c.car(4.8f, 9f, true); c.car(-5.5f, -4f, false); c.car(5.2f, -13f, true); c.car(-15f, -2f, false)
        c.barrier(0f, 4f, 4.6f, true); c.barrier(0f, -10f, 4.6f, true); c.barrier(-14f, 0f, 4.0f, false)
        c.drum(9f, 4f); c.drum(9.7f, 4.4f); c.debris(-3f, -16f)

        c.ammoCrate(-16f, 0f, 13f); c.ammoCrate(16f, 0f, -13f); c.ammoCrate(0f, 0f, -24f)

        // Tall sodium-vapor & cool LED streetlamps
        c.streetLamp(-9f, 18f, 1.8f); c.streetLamp(9f, 12f, -1.8f)
        c.streetLamp(-9f, -4f, 1.8f); c.streetLamp(9f, -8f, -1.8f)
        c.streetLamp(-9f, -20f, 1.8f); c.streetLamp(9f, -22f, -1.8f)

        val lPos = floatArrayOf(-7.2f, 5.75f, 18f, 7.2f, 5.75f, 12f, -7.2f, 5.75f, -4f, 7.2f, 5.75f, -8f, -7.2f, 5.75f, -20f, 7.2f, 5.75f, -22f)
        val lCol = floatArrayOf(5.4f, 3.2f, 1.3f, 4.8f, 3.0f, 1.3f, 4.2f, 4.6f, 5.2f, 5.2f, 3.1f, 1.2f, 5.0f, 3.0f, 1.3f, 4.0f, 4.5f, 5.2f)

        val sectors = listOf(
            listOf(-6f to 16f, 6f to 14f, -15f to 12f, 2f to 7f, -4f to 3f, 8f to 4f),
            listOf(-15f to -1f, -3f to -3f, 6f to -2f, 16f to 2f, -7f to -8f, 3f to -8f),
            listOf(15f to -11f, 18f to -16f, 4f to -15f, -4f to -16f, -12f to -18f, 10f to -18f),
            listOf(-18f to -25f, -6f to -24f, 5f to -24f, 17f to -24f, 0f to -21f, -11f to -23f)
        )

        return c.finish(
            MapId.CITY_NIGHT, FloorStyle.WET_ASPHALT, WallStyle.BRICK, SurfaceType.ASPHALT,
            lPos, lCol, 6, 1,
            floatArrayOf(0.08f, 0.11f, 0.17f), floatArrayOf(0.03f, 0.035f, 0.045f), floatArrayOf(0.028f, 0.038f, 0.055f),
            0.026f, true, 0f, 24.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 4: UNDERGROUND PARKING GARAGE (Huge Multi-Level Deck, Ramps, Cars)
    // --------------------------------------------------------------------------
    private fun buildUndergroundParking(): LevelGeometry {
        val c = BuilderCtx(26f, 28f, 4.8f, indoor = true)

        // Concrete garage pillar grid
        for (px in listOf(-16f, -6f, 6f, 16f)) {
            for (pz in listOf(-18f, -8f, 2f, 12f)) {
                c.wallBox(px - 0.55f, 0f, pz - 0.55f, px + 0.55f, 4.8f, pz + 0.55f)
            }
        }

        // Security booth with breakable glass & door near entrance
        c.wallBox(-24f, 0f, 14f, -18f, 3.2f, 14.5f)
        c.wallBox(-18.5f, 0f, 14f, -18f, 1.0f, 20f)
        c.breakables.add(BreakableProp(AABB(-18.32f, 1.0f, 14.6f, -18.18f, 2.4f, 19.8f)))
        c.doors.add(InteractiveDoor(-20.5f, 0f, 20.2f, 1.25f, 2.4f, 0.15f, -2.2f, 0f))

        // Upper Parking Ramp & Mezzanine Deck at North End (Y = 2.0m)
        c.addStairsZ(-23f, -18.5f, -12f, -18.5f, 2.0f, SurfaceType.CONCRETE)
        c.wallBox(-23f, 1.82f, -27.2f, 22f, 2.0f, -18.5f, col = false)
        c.zones.add(FloorZone(-23f, 22f, -27.2f, -18.5f, 2.0f, 2.0f, 0, SurfaceType.CONCRETE))

        // Rows of parked cars providing realistic vehicular cover!
        c.car(-11f, 14f, false); c.car(-11f, 6f, false); c.car(-11f, -4f, false); c.car(-11f, -13f, false)
        c.car(11f, 14f, false); c.car(11f, 5f, false); c.car(11f, -5f, false); c.car(11f, -14f, false)
        c.car(0f, 7f, true); c.car(0f, -9f, true)
        c.barrier(0f, 16f, 5.0f, true); c.barrier(0f, -1f, 4.6f, true)

        c.ammoCrate(-21f, 0f, 17f); c.ammoCrate(21f, 0f, -2f); c.ammoCrate(0f, 2.0f, -24f)

        val lPos = floatArrayOf(-11f, 4.5f, 15f, 11f, 4.5f, 15f, 0f, 4.5f, 2f, -11f, 4.5f, -10f, 11f, 4.5f, -10f, 0f, 4.5f, -22f)
        val lCol = floatArrayOf(3.4f, 3.6f, 3.2f, 3.4f, 3.6f, 3.2f, 3.8f, 3.9f, 3.6f, 3.2f, 3.5f, 3.1f, 3.6f, 2.2f, 1.2f, 3.4f, 3.6f, 3.8f)
        c.addCeilingLamps(lPos, 6)

        val sectors = listOf(
            listOf(-14f to 10f, 14f to 10f, -3f to 10f, 4f to 6f, -16f to 3f, 16f to 2f),
            listOf(-14f to -3f, 14f to -4f, -2f to -4f, 3f to -9f, -15f to -11f, 15f to -11f),
            listOf(-8f to -15f, 8f to -15f, 0f to -16f, -18f to -16f, 18f to -16f, 4f to -12f),
            listOf(-15f to -23f, -4f to -23f, 6f to -23f, 16f to -23f, 0f to -25f, 12f to -21f)
        )

        return c.finish(
            MapId.PARKING, FloorStyle.WET_CONCRETE, WallStyle.CONCRETE, SurfaceType.CONCRETE,
            lPos, lCol, 6, 4,
            floatArrayOf(0.08f, 0.09f, 0.10f), floatArrayOf(0.035f, 0.038f, 0.040f), floatArrayOf(0.038f, 0.042f, 0.046f),
            0.034f, false, 0f, 24f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 5: OFFICE COMPLEX (Large Multi-Room Offices, Glass Conference, Servers)
    // --------------------------------------------------------------------------
    private fun buildOfficeComplex(): LevelGeometry {
        val c = BuilderCtx(22f, 24f, 3.6f, indoor = true)

        // Central spine corridor with conference rooms & server wings
        c.wallBox(-5.2f, 0f, -24f, -4.7f, 3.6f, -13f)
        c.wallBox(-5.2f, 0f, -10.5f, -4.7f, 3.6f, 3f)
        c.wallBox(-5.2f, 0f, 5.5f, -4.7f, 3.6f, 16f)
        c.doors.add(InteractiveDoor(-4.95f, 0f, 4.25f, 0.14f, 2.4f, 1.25f, 0f, 2.2f))
        c.doors.add(InteractiveDoor(-4.95f, 0f, -11.75f, 0.14f, 2.4f, 1.25f, 0f, -2.2f))

        c.wallBox(4.7f, 0f, -24f, 5.2f, 3.6f, -11f)
        c.wallBox(4.7f, 0f, -8.5f, 5.2f, 3.6f, 4f)
        c.wallBox(4.7f, 0f, 6.5f, 5.2f, 3.6f, 16f)
        c.doors.add(InteractiveDoor(4.95f, 0f, 5.25f, 0.14f, 2.4f, 1.25f, 0f, 2.2f))
        c.doors.add(InteractiveDoor(4.95f, 0f, -9.75f, 0.14f, 2.4f, 1.25f, 0f, -2.2f))

        // Breakable conference glass walls
        c.wallBox(-22f, 0f, -4.5f, -13f, 3.6f, -4.0f)
        c.wallBox(-13f, 0f, -4.5f, -5.2f, 1.0f, -4.0f)
        c.breakables.add(BreakableProp(AABB(-12.95f, 1.0f, -4.32f, -5.25f, 2.5f, -4.18f)))

        c.wallBox(5.2f, 0f, -2.5f, 12f, 1.0f, -2.0f)
        c.breakables.add(BreakableProp(AABB(5.25f, 1.0f, -2.32f, 11.95f, 2.5f, -2.18f)))
        c.wallBox(14.5f, 0f, -2.5f, 22f, 3.6f, -2.0f)

        // Reception, server racks & office shelving
        c.wallBox(-2.2f, 0f, 8.5f, 2.2f, 1.15f, 9.2f)
        c.metalBox(-1.6f, 0f, -5f, 1.6f, 2.4f, -3.8f)
        c.metalBox(-1.6f, 0f, -14f, 1.6f, 2.4f, -12.8f)
        c.shelf(-13f, 8f, true); c.shelf(-13f, 1f, true); c.shelf(-14f, -12f, true)
        c.shelf(13f, 8f, true); c.shelf(13f, -10f, false); c.shelf(15f, -18f, true)

        c.ammoCrate(0f, 0f, 16f); c.ammoCrate(-18f, 0f, 0f); c.ammoCrate(18f, 0f, -16f)

        val lPos = floatArrayOf(0f, 3.4f, 13f, 0f, 3.4f, -8f, -13f, 3.4f, 7f, -13f, 3.4f, -13f, 13f, 3.4f, 7f, 13f, 3.4f, -13f)
        val lCol = floatArrayOf(3.2f, 3.0f, 2.6f, 3.0f, 2.9f, 2.6f, 2.8f, 3.0f, 3.1f, 3.5f, 1.6f, 1.1f, 2.9f, 3.0f, 2.7f, 2.7f, 2.9f, 3.2f)
        c.addCeilingLamps(lPos, 6)

        val sectors = listOf(
            listOf(-11f to 11f, 11f to 11f, 0f to 5f, -15f to 3f, 15f to 3f, -2f to 1f),
            listOf(-12f to -2f, 12f to -4f, 0f to -8f, -16f to -9f, 16f to -8f, 2f to -11f),
            listOf(-12f to -16f, 12f to -16f, 0f to -18f, -17f to -19f, 17f to -19f, -6f to -21f),
            listOf(6f to -21f, 0f to -22f, -14f to -22f, 14f to -22f, -8f to -14f, 8f to -14f)
        )

        return c.finish(
            MapId.OFFICE, FloorStyle.WET_CONCRETE, WallStyle.OFFICE_PLASTER, SurfaceType.OFFICE,
            lPos, lCol, 6, 3,
            floatArrayOf(0.09f, 0.095f, 0.105f), floatArrayOf(0.045f, 0.042f, 0.040f), floatArrayOf(0.044f, 0.046f, 0.048f),
            0.036f, false, 0f, 20.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 6: COUNTRYSIDE COMPOUND (Outdoor Estate, Main House, Garage, Yard)
    // --------------------------------------------------------------------------
    private fun buildCountrysideCompound(): LevelGeometry {
        val c = BuilderCtx(28f, 28f, 0f, indoor = false)

        // Main 2-room farmhouse / estate house in North-Center
        c.wallBox(-12f, 0f, -22f, 12f, 4.0f, -21.5f)
        c.wallBox(-12f, 0f, -22f, -11.5f, 4.0f, -8f)
        c.wallBox(11.5f, 0f, -22f, 12f, 4.0f, -8f)
        c.wallBox(-12f, 0f, -8.5f, -2.5f, 4.0f, -8f)
        c.wallBox(2.5f, 0f, -8.5f, 12f, 4.0f, -8f)
        c.doors.add(InteractiveDoor(0f, 0f, -8.25f, 1.4f, 2.5f, 0.15f, 2.5f, 0f))
        c.breakables.add(BreakableProp(AABB(-9f, 1.0f, -8.32f, -4.5f, 2.4f, -8.18f)))
        c.bed(-8f, -16f, true); c.shelf(7f, -17f, true)

        // West Garage & East Barn Outbuilding
        c.wallBox(-24f, 0f, 2f, -15f, 3.6f, 2.5f)
        c.wallBox(-24f, 0f, 2f, -23.5f, 3.6f, 14f)
        c.wallBox(-24f, 0f, 13.5f, -15f, 3.6f, 14f)
        c.car(-19.5f, 8f, false)

        c.wallBox(15f, 0f, -2f, 24f, 3.6f, -1.5f)
        c.wallBox(23.5f, 0f, -2f, 24f, 3.6f, 12f)
        c.wallBox(15f, 0f, 11.5f, 24f, 3.6f, 12f)
        c.shelf(20f, 5f, false)

        // Yard cover: parked vehicles, concrete walls, barrels, debris
        c.car(-4f, 12f, true); c.car(7f, 4f, false)
        c.barrier(0f, 5f, 5.2f, true); c.barrier(-8f, -2f, 4.4f, false); c.barrier(9f, -15f, 4.2f, false)
        c.drum(-12f, 6f); c.drum(-12.7f, 6.4f); c.debris(4f, 14f)

        c.ammoCrate(-18f, 0f, 11f); c.ammoCrate(19f, 0f, 2f); c.ammoCrate(0f, 0f, -19f)

        c.streetLamp(-13f, 16f, 1.6f); c.streetLamp(13f, 14f, -1.6f)
        c.streetLamp(-13f, -4f, 1.6f); c.streetLamp(13f, -4f, -1.6f)

        val lPos = floatArrayOf(-11.4f, 5.75f, 16f, 11.4f, 5.75f, 14f, -11.4f, 5.75f, -4f, 11.4f, 5.75f, -4f, 0f, 3.6f, -15f, 0f, 0f, 0f)
        val lCol = floatArrayOf(4.6f, 3.6f, 2.2f, 4.4f, 3.4f, 2.1f, 4.5f, 3.5f, 2.0f, 4.2f, 3.3f, 2.0f, 3.8f, 3.0f, 1.8f, 0f, 0f, 0f)

        val sectors = listOf(
            listOf(-12f to 12f, 10f to 10f, -3f to 8f, 17f to 6f, -17f to 5f, 4f to 2f),
            listOf(-15f to -3f, -4f to -3f, 6f to -3f, 17f to -5f, -9f to -6f, 9f to -6f),
            listOf(-7f to -12f, 0f to -13f, 7f to -12f, -8f to -18f, 8f to -18f, 0f to -19f),
            listOf(-18f to -18f, 18f to -18f, -15f to -24f, 0f to -25f, 15f to -24f, 6f to -24f)
        )

        return c.finish(
            MapId.COUNTRYSIDE, FloorStyle.WET_ASPHALT, WallStyle.BRICK, SurfaceType.ASPHALT,
            lPos, lCol, 5, 2,
            floatArrayOf(0.10f, 0.13f, 0.17f), floatArrayOf(0.04f, 0.048f, 0.038f), floatArrayOf(0.038f, 0.046f, 0.056f),
            0.025f, false, 0f, 24f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // BONUS MAP 7: ABANDONED HOSPITAL (Clinical Wards, OR Wing, Morgue)
    // --------------------------------------------------------------------------
    private fun buildAbandonedHospital(): LevelGeometry {
        val c = BuilderCtx(22f, 26f, 3.8f, indoor = true)

        // Central hospital corridor + side patient wards
        c.wallBox(-4.6f, 0f, -26f, -4.1f, 3.8f, -12f)
        c.wallBox(-4.6f, 0f, -9.5f, -4.1f, 3.8f, 4f)
        c.wallBox(-4.6f, 0f, 6.5f, -4.1f, 3.8f, 18f)
        c.doors.add(InteractiveDoor(-4.35f, 0f, 5.25f, 0.14f, 2.4f, 1.2f, 0f, 2.2f))
        c.doors.add(InteractiveDoor(-4.35f, 0f, -10.75f, 0.14f, 2.4f, 1.2f, 0f, -2.2f))

        c.wallBox(4.1f, 0f, -26f, 4.6f, 3.8f, -10f)
        c.wallBox(4.1f, 0f, -7.5f, 4.6f, 3.8f, 6f)
        c.wallBox(4.1f, 0f, 8.5f, 4.6f, 3.8f, 18f)
        c.doors.add(InteractiveDoor(4.35f, 0f, 7.25f, 0.14f, 2.4f, 1.2f, 0f, 2.2f))

        // Operating room observation glass & stretchers/hospital beds
        c.wallBox(-22f, 0f, -3f, -12f, 3.8f, -2.5f)
        c.breakables.add(BreakableProp(AABB(-12f, 1.0f, -2.82f, -4.6f, 2.5f, -2.68f)))

        c.bed(-14f, 12f, false); c.bed(-14f, 7f, false); c.bed(-14f, -10f, true); c.bed(-14f, -18f, true)
        c.bed(14f, 12f, false); c.bed(14f, 5f, false); c.bed(14f, -12f, true); c.bed(0f, -2f, true)
        c.shelf(-19f, 1f, false); c.shelf(19f, -4f, false)
        c.debris(0f, 10f); c.debris(-10f, -15f)

        c.ammoCrate(0f, 0f, 19f); c.ammoCrate(-17f, 0f, -5f); c.ammoCrate(17f, 0f, -18f)

        val lPos = floatArrayOf(0f, 3.55f, 16f, 0f, 3.55f, 0f, 0f, 3.55f, -16f, -13f, 3.55f, 8f, 13f, 3.55f, 8f, -13f, 3.55f, -14f)
        val lCol = floatArrayOf(2.6f, 3.6f, 3.3f, 2.5f, 3.5f, 3.2f, 3.6f, 1.2f, 1.0f, 2.4f, 3.4f, 3.1f, 2.5f, 3.4f, 3.2f, 2.4f, 3.5f, 3.0f)
        c.addCeilingLamps(lPos, 6)

        val sectors = listOf(
            listOf(-10f to 13f, 10f to 13f, 0f to 8f, -15f to 4f, 15f to 4f, 1f to 2f),
            listOf(-12f to -4f, 12f to -4f, -1f to -6f, -16f to -11f, 16f to -10f, 1f to -13f),
            listOf(-12f to -18f, 12f to -18f, 0f to -20f, -17f to -22f, 17f to -22f, -6f to -23f)
        )

        return c.finish(
            MapId.HOSPITAL, FloorStyle.WET_CONCRETE, WallStyle.HOSPITAL_TILE, SurfaceType.OFFICE,
            lPos, lCol, 6, 2,
            floatArrayOf(0.07f, 0.11f, 0.10f), floatArrayOf(0.03f, 0.045f, 0.042f), floatArrayOf(0.028f, 0.042f, 0.040f),
            0.040f, false, 0f, 22.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // BONUS MAP 8: METRO STATION & TUNNELS (Vaulted Arch, Train, Service Corridor)
    // --------------------------------------------------------------------------
    private fun buildMetroStation(): LevelGeometry {
        val c = BuilderCtx(13f, 30f, 4.6f, indoor = true)

        // West maintenance flanking corridor with 2 sliding doors
        c.wallBox(-8.2f, 0f, -30f, -7.7f, 4.6f, -14f)
        c.wallBox(-8.2f, 0f, -11.4f, -7.7f, 4.6f, 10f)
        c.wallBox(-8.2f, 0f, 12.6f, -7.7f, 4.6f, 30f)
        c.doors.add(InteractiveDoor(-7.95f, 0f, 11.3f, 0.14f, 2.45f, 1.28f, 0f, 2.3f))
        c.doors.add(InteractiveDoor(-7.95f, 0f, -12.7f, 0.14f, 2.45f, 1.28f, 0f, -2.3f))

        // Overhead pipes & metro rails
        c.metal.addCylinder(-6.2f, 3.8f, -30f, -6.2f, 3.8f, 30f, 0.11f, 0.11f, 10)
        c.metal.addCylinder(7.6f, 3.8f, -30f, 7.6f, 3.8f, 30f, 0.11f, 0.11f, 10)
        c.metal.addCylinder(7.2f, 0.05f, -30f, 7.2f, 0.05f, 30f, 0.045f, 0.045f, 6)
        c.metal.addCylinder(9.2f, 0.05f, -30f, 9.2f, 0.05f, 30f, 0.045f, 0.045f, 6)

        for (zc in listOf(-21f, -12f, -3f, 6f, 15f, 22f)) {
            c.wallBox(-3.2f, 0f, zc - 0.45f, -2.3f, 4.6f, zc + 0.45f)
            c.wallBox(3.0f, 0f, zc - 0.45f, 3.9f, 4.6f, zc + 0.45f)
        }

        // Two stalled metro cars
        c.metalBox(6.0f, 0.25f, -21f, 10.6f, 3.1f, -6f)
        c.metalBox(6.0f, 0.25f, 4f, 10.6f, 3.1f, 15f)
        c.barrier(0f, 16f, 4.2f, true); c.barrier(0f, -2f, 4.0f, true); c.barrier(-5f, -16f, 3.6f, true)
        c.metalBox(-1.8f, 0f, -22f, 1.8f, 1.55f, -20.2f)
        c.breakables.add(BreakableProp(AABB(-1.75f, 1.55f, -21.18f, 1.75f, 2.55f, -21.02f)))

        c.ammoCrate(0f, 0f, 24f); c.ammoCrate(-10.5f, 0f, 0f); c.ammoCrate(0f, 0f, -24f)

        val lPos = floatArrayOf(0f, 4.2f, 22f, 0f, 4.2f, 8f, 0f, 4.2f, -6f, -10.5f, 3.8f, 0f, 0f, 4.2f, -20f, 6f, 4.0f, -1f)
        val lCol = floatArrayOf(2.5f, 3.5f, 3.2f, 3.9f, 1.7f, 0.7f, 2.4f, 3.4f, 3.1f, 3.5f, 1.3f, 0.6f, 2.5f, 3.2f, 3.0f, 2.6f, 3.3f, 3.0f)
        c.addCeilingLamps(lPos, 6)

        val sectors = listOf(
            listOf(-10f to 16f, 4f to 17f, -1f to 11f, -5f to 8f, 5f to 2f, -10f to 4f),
            listOf(-10f to -4f, -1f to -5f, 4f to -8f, -5f to -11f, 1f to -14f, -10f to -14f),
            listOf(-5f to -20f, 2f to -22f, -10f to -23f, 6f to -24f, 0f to -27f, -4f to -26f)
        )

        return c.finish(
            MapId.METRO, FloorStyle.WET_CONCRETE, WallStyle.SUBWAY_TILE, SurfaceType.CONCRETE,
            lPos, lCol, 6, 3,
            floatArrayOf(0.06f, 0.10f, 0.10f), floatArrayOf(0.03f, 0.04f, 0.04f), floatArrayOf(0.024f, 0.036f, 0.038f),
            0.044f, false, 0f, 26.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // BONUS MAP 9: CARGO FREIGHTER DECK (Containers, Bridge Catwalk, Night Rain)
    // --------------------------------------------------------------------------
    private fun buildCargoFreighter(): LevelGeometry {
        val c = BuilderCtx(16f, 30f, 0f, indoor = false)

        // Shipping container maze creating tight maritime CQB alleys!
        c.metalBox(-13f, 0f, 12f, -9.5f, 2.7f, 21f)
        c.metalBox(9.5f, 0f, 10f, 13f, 2.7f, 19f)
        c.metalBox(-4f, 0f, 6f, -0.5f, 2.7f, 15f)
        c.metalBox(2f, 0f, -4f, 5.5f, 2.7f, 5f)
        c.metalBox(-12f, 0f, -8f, -8.5f, 2.7f, 2f)
        c.metalBox(9f, 0f, -16f, 12.5f, 2.7f, -7f)
        c.metalBox(-6f, 0f, -18f, -2.5f, 2.7f, -9f)

        // Elevated Ship Bridge Catwalk at North bow (Y = 2.4m)
        c.addStairsZ(-14f, -11.2f, -17f, -22.5f, 2.4f, SurfaceType.METAL)
        c.metalBox(-14f, 2.2f, -29.2f, 14f, 2.4f, -22.5f, col = false)
        c.zones.add(FloorZone(-14f, 14f, -29.2f, -22.5f, 2.4f, 2.4f, 0, SurfaceType.METAL))

        c.drum(-6f, 17f); c.drum(-6.7f, 17.4f); c.drum(6f, 8f); c.drum(6.7f, 8.4f)
        c.barrier(0f, 2f, 4.4f, true); c.barrier(-1f, -12f, 4.4f, true)
        c.ammoCrate(0f, 0f, 23f); c.ammoCrate(-14f, 0f, 0f); c.ammoCrate(8f, 2.4f, -25f)

        c.streetLamp(-14f, 18f, 1.5f); c.streetLamp(14f, 14f, -1.5f)
        c.streetLamp(-14f, -4f, 1.5f); c.streetLamp(14f, -8f, -1.5f)
        c.streetLamp(0f, -24f, 0.2f)

        val lPos = floatArrayOf(-12.5f, 5.75f, 18f, 12.5f, 5.75f, 14f, -12.5f, 5.75f, -4f, 12.5f, 5.75f, -8f, 0f, 5.75f, -24f, 0f, 0f, 0f)
        val lCol = floatArrayOf(4.6f, 4.8f, 5.2f, 5.0f, 3.0f, 1.2f, 4.6f, 4.8f, 5.2f, 5.0f, 3.0f, 1.2f, 4.8f, 2.2f, 1.4f, 0f, 0f, 0f)

        val sectors = listOf(
            listOf(-7f to 14f, 6f to 14f, 1f to 10f, -10f to 6f, 9f to 5f, -6f to 3f),
            listOf(-6f to -3f, 8f to -2f, 0f to -6f, -11f to -11f, 6f to -11f, -1f to -14f),
            listOf(-10f to -19f, 5f to -19f, -4f to -24f, 6f to -25f, 11f to -24f, 0f to -26f)
        )

        return c.finish(
            MapId.FREIGHTER, FloorStyle.WET_ASPHALT, WallStyle.CONCRETE, SurfaceType.METAL,
            lPos, lCol, 5, 1,
            floatArrayOf(0.06f, 0.09f, 0.15f), floatArrayOf(0.03f, 0.035f, 0.042f), floatArrayOf(0.024f, 0.034f, 0.052f),
            0.032f, true, 0f, 26.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // BONUS MAP 10: DEEP SUBTERRANEAN BUNKER (Blast Doors, Reactor Hall, Red Alert)
    // --------------------------------------------------------------------------
    private fun buildDeepBunker(): LevelGeometry {
        val c = BuilderCtx(22f, 26f, 4.2f, indoor = true)

        // Heavy reinforced blast bulkheads with sliding blast doors
        c.wallBox(-22f, 0f, 10f, -3f, 4.2f, 10.8f)
        c.wallBox(3f, 0f, 10f, 22f, 4.2f, 10.8f)
        c.doors.add(InteractiveDoor(0f, 0f, 10.4f, 2.95f, 2.6f, 0.22f, 5.2f, 0f))

        c.wallBox(-22f, 0f, -8f, -10f, 4.2f, -7.2f)
        c.wallBox(-6f, 0f, -8f, 6f, 4.2f, -7.2f)
        c.wallBox(10f, 0f, -8f, 22f, 4.2f, -7.2f)
        c.doors.add(InteractiveDoor(-8f, 0f, -7.6f, 1.95f, 2.6f, 0.22f, -3.5f, 0f))
        c.doors.add(InteractiveDoor(8f, 0f, -7.6f, 1.95f, 2.6f, 0.22f, 3.5f, 0f))

        // Central cylindrical reactor turbine cores + pipes
        for (rz in listOf(-2f, 4f)) {
            c.metal.addCylinder(-9f, 0f, rz, -9f, 4.2f, rz, 1.4f, 1.4f, 14)
            c.colliders.add(AABB(-10.5f, 0f, rz - 1.5f, -7.5f, 4.2f, rz + 1.5f))
            c.metal.addCylinder(9f, 0f, rz, 9f, 4.2f, rz, 1.4f, 1.4f, 14)
            c.colliders.add(AABB(7.5f, 0f, rz - 1.5f, 10.5f, 4.2f, rz + 1.5f))
        }

        // Command room glass & tactical consoles in North chamber
        c.wallBox(-4f, 0f, -18f, 4f, 1.1f, -17.4f)
        c.breakables.add(BreakableProp(AABB(-3.95f, 1.1f, -17.78f, 3.95f, 2.5f, -17.62f)))
        c.shelf(-16f, -15f, false); c.shelf(16f, -15f, false)
        c.barrier(0f, 1f, 5.2f, true)

        c.ammoCrate(-5f, 0f, 17f); c.ammoCrate(0f, 0f, -4f); c.ammoCrate(0f, 0f, -22f)

        val lPos = floatArrayOf(0f, 3.9f, 18f, -12f, 3.9f, 2f, 12f, 3.9f, 2f, 0f, 3.9f, 0f, -10f, 3.9f, -16f, 10f, 3.9f, -16f)
        val lCol = floatArrayOf(3.8f, 1.4f, 1.0f, 3.6f, 2.2f, 1.0f, 3.6f, 2.2f, 1.0f, 3.0f, 3.4f, 3.6f, 4.0f, 1.2f, 0.9f, 3.2f, 3.4f, 3.6f)
        c.addCeilingLamps(lPos, 6)

        val sectors = listOf(
            listOf(-10f to 15f, 10f to 15f, -4f to 13f, 4f to 13f, -15f to 17f, 15f to 17f),
            listOf(-15f to 3f, 15f to 3f, 0f to 4f, -4f to -3f, 4f to -3f, -15f to -4f),
            listOf(-14f to -13f, 14f to -13f, 0f to -14f, -8f to -21f, 8f to -21f, 0f to -22f)
        )

        return c.finish(
            MapId.BUNKER, FloorStyle.WET_CONCRETE, WallStyle.CONCRETE, SurfaceType.METAL,
            lPos, lCol, 6, 4,
            floatArrayOf(0.10f, 0.06f, 0.06f), floatArrayOf(0.04f, 0.03f, 0.03f), floatArrayOf(0.042f, 0.028f, 0.028f),
            0.042f, false, 0f, 22.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // BONUS MAP 11: HIGH-RISE CONSTRUCTION SITE (Exposed Concrete + Scaffolding)
    // --------------------------------------------------------------------------
    private fun buildHighRiseConstruction(): LevelGeometry {
        val c = BuilderCtx(24f, 26f, 0f, indoor = false)

        // Exposed structural concrete column grid & elevator core
        for (px in listOf(-14f, -4f, 6f, 16f)) {
            for (pz in listOf(-16f, -4f, 8f, 18f)) {
                c.wallBox(px - 0.55f, 0f, pz - 0.55f, px + 0.55f, 6.2f, pz + 0.55f)
            }
        }
        c.wallBox(-3f, 0f, -2f, 4f, 6.2f, 4f) // Central unfinished elevator shaft

        // Multi-level Scaffolding & Concrete Upper Floor Deck (Y = 2.6m)
        c.addStairsZ(-20f, -16.5f, 2f, -4.5f, 2.6f, SurfaceType.METAL)
        c.wallBox(-20f, 2.4f, -22f, 18f, 2.6f, -4.5f, col = false)
        c.zones.add(FloorZone(-20f, 18f, -22f, -4.5f, 2.6f, 2.6f, 0, SurfaceType.CONCRETE))

        // Construction materials: rebar pallets, barriers, drums, debris
        c.barrier(-8f, 12f, 4.6f, true); c.barrier(10f, 10f, 4.6f, true); c.barrier(0f, -12f, 5.2f, true)
        c.shelf(-15f, 13f, false); c.shelf(14f, -14f, true)
        c.drum(-9f, 4f); c.drum(-9.7f, 4.4f); c.drum(10f, 2f); c.debris(2f, 14f); c.debris(-6f, -10f)

        c.ammoCrate(-10f, 0f, 19f); c.ammoCrate(14f, 0f, 4f); c.ammoCrate(0f, 2.6f, -18f)

        // Worksite floodlight towers
        c.streetLamp(-16f, 16f, 1.5f); c.streetLamp(16f, 14f, -1.5f)
        c.streetLamp(-16f, -10f, 1.5f); c.streetLamp(16f, -12f, -1.5f)

        val lPos = floatArrayOf(-14.5f, 5.75f, 16f, 14.5f, 5.75f, 14f, -14.5f, 5.75f, -10f, 14.5f, 5.75f, -12f, 0f, 0f, 0f, 0f, 0f, 0f)
        val lCol = floatArrayOf(5.4f, 5.2f, 4.8f, 5.2f, 5.0f, 4.6f, 5.4f, 4.6f, 3.8f, 5.0f, 4.8f, 4.4f, 0f, 0f, 0f, 0f, 0f, 0f)

        val sectors = listOf(
            listOf(-12f to 12f, 10f to 12f, -8f to 5f, 11f to 4f, -16f to 6f, 4f to 9f),
            listOf(-14f to -6f, -3f to -9f, 9f to -8f, 16f to -7f, -10f to -14f, 4f to -14f),
            listOf(-14f to -18f, 0f to -19f, 14f to -18f, -6f to -23f, 8f to -23f, 0f to -15f)
        )

        return c.finish(
            MapId.CONSTRUCTION, FloorStyle.WET_CONCRETE, WallStyle.CONCRETE, SurfaceType.CONCRETE,
            lPos, lCol, 4, 2,
            floatArrayOf(0.14f, 0.15f, 0.18f), floatArrayOf(0.05f, 0.052f, 0.055f), floatArrayOf(0.065f, 0.070f, 0.080f),
            0.028f, false, 0f, 22.5f, sectors
        )
    }
}
