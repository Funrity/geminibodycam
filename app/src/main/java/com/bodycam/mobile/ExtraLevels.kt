package com.bodycam.mobile

/**
 * 15 additional full-scale multi-sector tactical maps (Maps 12..26).
 * Each map has its own architecture, elevation/stairs, doors, breakable glass,
 * ammo crates, lighting palette, weather, and tactical cover layout.
 */
object ExtraLevels {

    // --------------------------------------------------------------------------
    // MAP 12: MAX-SECURITY PRISON (Cellblock Tiers, Watch Bridge & Lockdown Doors)
    // --------------------------------------------------------------------------
    fun buildPrison(): LevelGeometry {
        val c = LevelBuilder.BuilderCtx(22f, 28f, 6.0f, indoor = true)

        // West & East cellblock concrete bays (6 cells per side with iron bunks)
        for (cz in listOf(-18f, -10f, -2f, 6f, 14f)) {
            c.wallBox(-22f, 0f, cz - 0.35f, -12.5f, 3.2f, cz + 0.35f)
            c.wallBox(12.5f, 0f, cz - 0.35f, 22f, 3.2f, cz + 0.35f)
            c.bed(-18.5f, cz + 3.4f, false)
            c.bed(18.5f, cz + 3.4f, false)
        }
        // Cellblock front bars / concrete partial dividers leaving tactical sightlines
        for (cz in listOf(-14f, -6f, 2f, 10f)) {
            c.wallBox(-12.9f, 0f, cz - 1.2f, -12.4f, 3.2f, cz + 1.2f)
            c.wallBox(12.4f, 0f, cz - 1.2f, 12.9f, 3.2f, cz + 1.2f)
        }

        // Security lockdown bulkhead across middle of cellblock with sliding steel gate
        c.wallBox(-12.4f, 0f, -0.4f, -2.8f, 3.4f, 0.4f)
        c.wallBox(2.8f, 0f, -0.4f, 12.4f, 3.4f, 0.4f)
        c.doors.add(InteractiveDoor(0f, 0f, 0f, 2.75f, 2.6f, 0.22f, 4.8f, 0f))

        // Central glass guard watchtower + elevated 2nd-tier catwalk bridge (Y = 2.6m)
        c.wallBox(-3.5f, 0f, 10f, 3.5f, 1.15f, 13.5f)
        c.breakables.add(BreakableProp(AABB(-3.45f, 1.15f, 10.05f, 3.45f, 2.55f, 10.20f)))
        c.addStairsZ(-11.5f, -8.8f, -13f, -19.5f, 2.6f, SurfaceType.METAL)
        c.metalBox(-12f, 2.4f, -27.2f, 12f, 2.6f, -19.5f, col = false)
        c.zones.add(FloorZone(-12f, 12f, -27.2f, -19.5f, 2.6f, 2.6f, 0, SurfaceType.METAL))

        // Rec yard tables, barriers & ammo resupply
        c.barrier(-5f, 5f, 4.2f, true); c.barrier(5f, 5f, 4.2f, true); c.barrier(0f, -10f, 5.0f, true)
        c.ammoCrate(0f, 0f, 17f); c.ammoCrate(-16f, 0f, -4f); c.ammoCrate(0f, 2.6f, -24f)

        val lPos = floatArrayOf(0f, 5.5f, 18f, -10f, 5.5f, 4f, 10f, 5.5f, 4f, 0f, 5.5f, -8f, -10f, 5.5f, -20f, 10f, 5.5f, -20f)
        val lCol = floatArrayOf(2.8f, 3.3f, 4.0f, 3.8f, 1.2f, 1.0f, 2.8f, 3.3f, 3.9f, 3.6f, 1.4f, 1.1f, 2.9f, 3.4f, 4.0f, 3.0f, 3.4f, 4.0f)
        c.addCeilingLamps(lPos, 6)

        val sectors = listOf(
            listOf(-15f to 16f, 15f to 16f, -6f to 8f, 6f to 8f, -16f to 8f, 16f to 8f),
            listOf(-15f to -4f, 15f to -4f, -4f to -6f, 4f to -6f, -16f to -12f, 16f to -12f),
            listOf(-8f to -16f, 8f to -16f, 0f to -17f, -15f to -20f, 15f to -20f, 0f to -24f),
            listOf(-9f to -24f, 9f to -24f, -4f to -25f, 4f to -25f, -16f to -24f, 16f to -24f)
        )

        return c.finish(
            MapId.PRISON, FloorStyle.WET_CONCRETE, WallStyle.CONCRETE, SurfaceType.CONCRETE,
            lPos, lCol, 6, 1,
            floatArrayOf(0.08f, 0.10f, 0.14f), floatArrayOf(0.035f, 0.038f, 0.044f), floatArrayOf(0.035f, 0.040f, 0.052f),
            0.034f, false, 0f, 24.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 13: AIRPORT CARGO TERMINAL (Check-In Islands, Baggage Bays & Glass Gates)
    // --------------------------------------------------------------------------
    fun buildAirportTerminal(): LevelGeometry {
        val c = LevelBuilder.BuilderCtx(28f, 26f, 6.4f, indoor = true)

        // Sweeping concourse structural pillars
        for (px in listOf(-18f, -6f, 6f, 18f)) {
            for (pz in listOf(-14f, 0f, 12f)) {
                c.metal.addCylinder(px, 0f, pz, px, 6.4f, pz, 0.55f, 0.55f, 12)
                c.colliders.add(AABB(px - 0.6f, 0f, pz - 0.6f, px + 0.6f, 6.4f, pz + 0.6f))
            }
        }

        // Check-in counter islands with breakable glass sneeze-guards
        for (ix in listOf(-12f, 0f, 12f)) {
            c.wallBox(ix - 3.6f, 0f, 6.5f, ix + 3.6f, 1.15f, 7.6f)
            c.breakables.add(BreakableProp(AABB(ix - 3.5f, 1.15f, 7.0f, ix + 3.5f, 2.35f, 7.15f)))
        }

        // Security screening checkpoint + sliding jetbridge gates
        c.wallBox(-28f, 0f, -6f, -15f, 3.6f, -5.4f)
        c.wallBox(-11.5f, 0f, -6f, 11.5f, 3.6f, -5.4f)
        c.wallBox(15f, 0f, -6f, 28f, 3.6f, -5.4f)
        c.doors.add(InteractiveDoor(-13.25f, 0f, -5.7f, 1.7f, 2.6f, 0.18f, -3.0f, 0f))
        c.doors.add(InteractiveDoor(13.25f, 0f, -5.7f, 1.7f, 2.6f, 0.18f, 3.0f, 0f))

        // Baggage cargo containers, luggage carts & elevated departures lounge (Y = 2.5m)
        c.metalBox(-24f, 0f, -20f, -19f, 2.4f, -11f)
        c.metalBox(19f, 0f, -20f, 24f, 2.4f, -11f)
        c.shelf(-18f, 15f, true); c.shelf(18f, 15f, true); c.shelf(0f, -13f, true)
        c.car(-8f, -16f, false); c.car(9f, -16f, false) // Airport tugs/vehicles in cargo bay

        c.addStairsX(-24f, -20.5f, -12f, -18f, 2.5f, SurfaceType.METAL)
        c.metalBox(-26f, 2.3f, -25.2f, -18f, 2.5f, -19.5f, col = false)
        c.zones.add(FloorZone(-26f, -18f, -25.2f, -19.5f, 2.5f, 2.5f, 0, SurfaceType.METAL))

        c.ammoCrate(-20f, 0f, 19f); c.ammoCrate(0f, 0f, -2f); c.ammoCrate(16f, 0f, -22f)

        val lPos = floatArrayOf(-15f, 6.0f, 14f, 15f, 6.0f, 14f, 0f, 6.0f, 2f, -14f, 6.0f, -14f, 14f, 6.0f, -14f, 0f, 6.0f, -21f)
        val lCol = floatArrayOf(3.8f, 4.0f, 4.3f, 3.8f, 4.0f, 4.3f, 4.0f, 4.2f, 4.4f, 3.4f, 3.7f, 4.0f, 3.6f, 2.4f, 1.4f, 3.5f, 3.8f, 4.1f)
        c.addCeilingLamps(lPos, 6)

        val sectors = listOf(
            listOf(-14f to 10f, 14f to 10f, -3f to 10f, 4f to 10f, -20f to 3f, 20f to 3f),
            listOf(-10f to -2f, 10f to -2f, 0f to -3f, -22f to -2f, 22f to -2f, -5f to 2f),
            listOf(-14f to -11f, 14f to -11f, 0f to -10f, -12f to -19f, 12f to -19f, 0f to -18f),
            listOf(-22f to -22f, -8f to -23f, 8f to -23f, 20f to -22f, 0f to -24f, 15f to -15f)
        )

        return c.finish(
            MapId.AIRPORT, FloorStyle.WET_CONCRETE, WallStyle.OFFICE_PLASTER, SurfaceType.OFFICE,
            lPos, lCol, 6, 4,
            floatArrayOf(0.11f, 0.13f, 0.16f), floatArrayOf(0.05f, 0.052f, 0.058f), floatArrayOf(0.052f, 0.058f, 0.068f),
            0.028f, false, 0f, 22.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 14: DEAD SHOPPING MALL (Two-Level Atrium, Storefronts & Upper Balcony)
    // --------------------------------------------------------------------------
    fun buildShoppingMall(): LevelGeometry {
        val c = LevelBuilder.BuilderCtx(24f, 26f, 6.2f, indoor = true)

        // West & East retail storefront rows with wide breakable glass display windows
        for (sz in listOf(-14f, -2f, 10f)) {
            c.wallBox(-24f, 0f, sz - 0.35f, -13f, 3.5f, sz + 0.35f)
            c.wallBox(13f, 0f, sz - 0.35f, 24f, 3.5f, sz + 0.35f)
            c.wallBox(-13.4f, 0f, sz + 0.35f, -12.9f, 1.0f, sz + 5.2f)
            c.breakables.add(BreakableProp(AABB(-13.22f, 1.0f, sz + 0.5f, -13.08f, 2.7f, sz + 5.1f)))
            c.wallBox(12.9f, 0f, sz + 0.35f, 13.4f, 1.0f, sz + 5.2f)
            c.breakables.add(BreakableProp(AABB(13.08f, 1.0f, sz + 0.5f, 13.22f, 2.7f, sz + 5.1f)))
            c.shelf(-18.5f, sz + 4.5f, true)
            c.shelf(18.5f, sz + 4.5f, true)
        }

        // Central atrium kiosks, concrete planters & barricades
        c.wallBox(-3.5f, 0f, 6f, 3.5f, 1.1f, 9f)
        c.wallBox(-3.5f, 0f, -8f, 3.5f, 1.1f, -5f)
        c.barrier(-7f, 0f, 4.2f, false); c.barrier(7f, 0f, 4.2f, false)

        // Escalator/staircase up to North 2nd-floor food-court balcony (Y = 2.6m)
        c.addStairsZ(-2.6f, 2.6f, -14f, -20.5f, 2.6f, SurfaceType.METAL)
        c.wallBox(-22f, 2.4f, -25.5f, 22f, 2.6f, -20.5f, col = false)
        c.zones.add(FloorZone(-22f, 22f, -25.5f, -20.5f, 2.6f, 2.6f, 0, SurfaceType.OFFICE))
        c.doors.add(InteractiveDoor(-13.15f, 0f, -16.5f, 0.15f, 2.5f, 1.3f, 0f, 2.4f))

        c.ammoCrate(0f, 0f, 18f); c.ammoCrate(-18f, 0f, 2f); c.ammoCrate(14f, 2.6f, -23f)

        val lPos = floatArrayOf(0f, 5.8f, 14f, 0f, 5.8f, 0f, 0f, 5.8f, -14f, -18f, 3.3f, 4f, 18f, 3.3f, 4f, 0f, 5.8f, -23f)
        val lCol = floatArrayOf(3.4f, 3.2f, 2.9f, 3.6f, 3.4f, 3.2f, 3.2f, 3.0f, 2.8f, 3.8f, 1.8f, 2.6f, 2.2f, 3.2f, 3.6f, 3.4f, 2.6f, 1.8f)
        c.addCeilingLamps(lPos, 6)

        val sectors = listOf(
            listOf(-16f to 14f, 16f to 14f, -6f to 9f, 6f to 9f, -17f to 6f, 17f to 6f),
            listOf(-16f to -5f, 16f to -5f, -5f to -2f, 5f to -2f, -8f to -9f, 8f to -9f),
            listOf(-17f to -16f, 17f to -16f, -6f to -16f, 6f to -16f, 0f to -12f, -10f to -18f),
            listOf(-16f to -23f, -6f to -23f, 6f to -23f, 16f to -23f, 0f to -24f, 12f to -22f)
        )

        return c.finish(
            MapId.MALL, FloorStyle.WET_CONCRETE, WallStyle.OFFICE_PLASTER, SurfaceType.OFFICE,
            lPos, lCol, 6, 3,
            floatArrayOf(0.11f, 0.10f, 0.12f), floatArrayOf(0.048f, 0.045f, 0.048f), floatArrayOf(0.048f, 0.046f, 0.052f),
            0.032f, false, 0f, 22.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 15: NIGHT RAIL YARD (Freight Cars, Switch Shed & Rainy Tracks)
    // --------------------------------------------------------------------------
    fun buildNightTrainYard(): LevelGeometry {
        val c = LevelBuilder.BuilderCtx(24f, 30f, 0f, indoor = false)

        // 3 Parallel steel railway tracks running North-South
        for (tx in listOf(-12f, 0f, 12f)) {
            c.metal.addCylinder(tx - 0.8f, 0.05f, -30f, tx - 0.8f, 0.05f, 30f, 0.045f, 0.045f, 6)
            c.metal.addCylinder(tx + 0.8f, 0.05f, -30f, tx + 0.8f, 0.05f, 30f, 0.045f, 0.045f, 6)
        }

        // 5 Heavy Cargo Boxcars forming tactical rail canyons
        c.metalBox(-13.8f, 0.35f, 6f, -10.2f, 3.2f, 20f)
        c.metalBox(-13.8f, 0.35f, -22f, -10.2f, 3.2f, -8f)
        c.metalBox(-1.8f, 0.35f, -10f, 1.8f, 3.2f, 4f)
        c.metalBox(10.2f, 0.35f, 8f, 13.8f, 3.2f, 21f)
        c.metalBox(10.2f, 0.35f, -20f, 13.8f, 3.2f, -6f)

        // Brick Railway Switch-House on West edge (enterable with door & breakable window)
        c.wallBox(-23f, 0f, -6f, -17f, 3.6f, -5.5f)
        c.wallBox(-23f, 0f, 3.5f, -17f, 3.6f, 4f)
        c.wallBox(-17.5f, 0f, -6f, -17f, 1.0f, 0.5f)
        c.breakables.add(BreakableProp(AABB(-17.32f, 1.0f, -5.4f, -17.18f, 2.4f, 0.4f)))
        c.doors.add(InteractiveDoor(-17.25f, 0f, 2.0f, 0.15f, 2.5f, 1.25f, 0f, 2.2f))

        c.barrier(-6f, 12f, 4.0f, true); c.barrier(6f, -2f, 4.0f, true); c.barrier(0f, -18f, 4.8f, true)
        c.drum(-5f, -4f); c.drum(-5.7f, -3.5f); c.drum(6f, 14f); c.debris(18f, 2f)
        c.ammoCrate(-20f, 0f, -1f); c.ammoCrate(6f, 0f, 6f); c.ammoCrate(0f, 0f, -24f)

        c.streetLamp(-18f, 18f, 2.0f); c.streetLamp(18f, 16f, -2.0f)
        c.streetLamp(-18f, -14f, 2.0f); c.streetLamp(18f, -16f, -2.0f)
        val lPos = floatArrayOf(-16f, 5.75f, 18f, 16f, 5.75f, 16f, -16f, 5.75f, -14f, 16f, 5.75f, -16f, 0f, 5.5f, -25f, 0f, 0f, 0f)
        val lCol = floatArrayOf(5.2f, 3.1f, 1.2f, 4.8f, 2.9f, 1.2f, 5.0f, 3.0f, 1.2f, 4.6f, 2.8f, 1.2f, 3.4f, 4.2f, 4.8f, 0f, 0f, 0f)

        val sectors = listOf(
            listOf(-6f to 14f, 6f to 14f, -18f to 12f, 18f to 12f, -6f to 6f, 6f to 6f),
            listOf(-6f to -2f, 6f to -2f, -19f to -1f, 18f to -2f, -6f to -10f, 6f to -10f),
            listOf(-6f to -16f, 6f to -16f, 0f to -15f, -18f to -18f, 18f to -18f, 0f to -22f),
            listOf(-12f to -26f, 0f to -26f, 12f to -26f, -6f to -25f, 6f to -25f, 18f to -25f)
        )

        return c.finish(
            MapId.TRAIN_YARD, FloorStyle.WET_ASPHALT, WallStyle.BRICK, SurfaceType.ASPHALT,
            lPos, lCol, 5, 2,
            floatArrayOf(0.07f, 0.10f, 0.16f), floatArrayOf(0.03f, 0.035f, 0.042f), floatArrayOf(0.025f, 0.035f, 0.052f),
            0.028f, true, 0f, 26.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 16: OFFSHORE OIL RIG (Steel Decks, Separator Tanks, Helideck & Storm)
    // --------------------------------------------------------------------------
    fun buildOffshoreOilRig(): LevelGeometry {
        val c = LevelBuilder.BuilderCtx(22f, 26f, 0f, indoor = false)

        // Massive cylindrical oil separator tanks & overhead rig piping
        for (tz in listOf(-8f, 4f)) {
            c.metal.addCylinder(-12f, 0f, tz, -12f, 4.4f, tz, 2.1f, 2.1f, 14)
            c.colliders.add(AABB(-14.2f, 0f, tz - 2.2f, -9.8f, 4.4f, tz + 2.2f))
            c.metal.addCylinder(12f, 0f, tz, 12f, 4.4f, tz, 2.1f, 2.1f, 14)
            c.colliders.add(AABB(9.8f, 0f, tz - 2.2f, 14.2f, 4.4f, tz + 2.2f))
        }
        c.metal.addCylinder(-20f, 4.1f, -2f, 20f, 4.1f, -2f, 0.25f, 0.25f, 10)
        c.metal.addCylinder(-20f, 4.1f, 10f, 20f, 4.1f, 10f, 0.25f, 0.25f, 10)

        // Rig Operations Control Room in center with breakable glass & blast door
        c.metalBox(-4.5f, 0f, -1f, 4.5f, 1.1f, 4f)
        c.breakables.add(BreakableProp(AABB(-4.4f, 1.1f, 3.85f, 4.4f, 2.5f, 4.0f)))
        c.doors.add(InteractiveDoor(4.6f, 0f, 1.5f, 0.16f, 2.5f, 1.3f, 0f, 2.4f))

        // Raised North Helideck Platform (Y = 2.4m) with metal stair ramp
        c.addStairsZ(-16f, -13f, -13f, -19f, 2.4f, SurfaceType.METAL)
        c.metalBox(-18f, 2.2f, -25.4f, 18f, 2.4f, -19f, col = false)
        c.zones.add(FloorZone(-18f, 18f, -25.4f, -19f, 2.4f, 2.4f, 0, SurfaceType.METAL))

        // Shipping containers, chemical drums & barriers
        c.metalBox(-19f, 0f, 12f, -15.5f, 2.6f, 20f)
        c.metalBox(15.5f, 0f, 12f, 19f, 2.6f, 20f)
        c.drum(-5f, 12f); c.drum(-5.7f, 12.5f); c.drum(5f, -12f); c.drum(5.7f, -12.4f)
        c.barrier(0f, 11f, 4.8f, true); c.barrier(0f, -13f, 4.8f, true)
        c.ammoCrate(0f, 0f, 18f); c.ammoCrate(-18f, 0f, -2f); c.ammoCrate(0f, 2.4f, -23f)

        c.streetLamp(-17f, 16f, 1.8f); c.streetLamp(17f, 16f, -1.8f)
        c.streetLamp(-17f, -14f, 1.8f); c.streetLamp(17f, -14f, -1.8f)
        val lPos = floatArrayOf(-15.2f, 5.75f, 16f, 15.2f, 5.75f, 16f, -15.2f, 5.75f, -14f, 15.2f, 5.75f, -14f, 0f, 6.2f, -22f, 0f, 0f, 0f)
        // Warm orange oil-flare light vs cold Atlantic storm sky
        val lCol = floatArrayOf(5.4f, 2.6f, 1.0f, 4.6f, 4.8f, 5.2f, 5.6f, 2.4f, 0.9f, 4.4f, 4.6f, 5.2f, 5.8f, 2.0f, 0.8f, 0f, 0f, 0f)

        val sectors = listOf(
            listOf(-8f to 13f, 8f to 13f, -2f to 8f, 3f to 8f, -17f to 8f, 17f to 8f),
            listOf(-17f to -2f, 17f to -2f, -7f to -2f, 7f to -2f, -6f to -12f, 6f to -12f),
            listOf(-15f to -16f, 15f to -16f, 0f to -16f, -10f to -22f, 10f to -22f, 0f to -23f)
        )

        return c.finish(
            MapId.OIL_RIG, FloorStyle.WET_ASPHALT, WallStyle.CONCRETE, SurfaceType.METAL,
            lPos, lCol, 5, 0,
            floatArrayOf(0.06f, 0.08f, 0.14f), floatArrayOf(0.03f, 0.035f, 0.042f), floatArrayOf(0.025f, 0.032f, 0.048f),
            0.034f, true, 0f, 22.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 17: POLICE PRECINCT HQ (Bullpen, Holding Cells, Interrogation & Armory)
    // --------------------------------------------------------------------------
    fun buildPolicePrecinct(): LevelGeometry {
        val c = LevelBuilder.BuilderCtx(20f, 24f, 3.7f, indoor = true)

        // Front lobby bullet-glass reception wall
        c.wallBox(-12f, 0f, 12f, -3.5f, 1.15f, 12.5f)
        c.wallBox(3.5f, 0f, 12f, 12f, 1.15f, 12.5f)
        c.breakables.add(BreakableProp(AABB(-11.9f, 1.15f, 12.18f, -3.6f, 2.5f, 12.32f)))
        c.breakables.add(BreakableProp(AABB(3.6f, 1.15f, 12.18f, 11.9f, 2.5f, 12.32f)))
        c.doors.add(InteractiveDoor(0f, 0f, 12.25f, 1.6f, 2.5f, 0.15f, 2.8f, 0f))

        // West Holding Cell Wing & East Interrogation/Armory Wing
        c.wallBox(-7.5f, 0f, -20f, -7.0f, 3.7f, -8f)
        c.wallBox(-7.5f, 0f, -5.2f, -7.0f, 3.7f, 6f)
        c.doors.add(InteractiveDoor(-7.25f, 0f, -6.6f, 0.15f, 2.5f, 1.35f, 0f, 2.4f))

        c.wallBox(7.0f, 0f, -20f, 7.5f, 3.7f, -4f)
        c.wallBox(7.0f, 0f, -1.2f, 7.5f, 3.7f, 8f)
        c.doors.add(InteractiveDoor(7.25f, 0f, -2.6f, 0.15f, 2.5f, 1.35f, 0f, -2.4f))

        // Interrogation room one-way mirror glass + bullpen desks/shelves + armory crates
        c.wallBox(7.5f, 0f, -11f, 20f, 1.0f, -10.5f)
        c.breakables.add(BreakableProp(AABB(8.0f, 1.0f, -10.82f, 16.0f, 2.5f, -10.68f)))
        c.shelf(-3.5f, 4f, true); c.shelf(3.5f, 4f, true); c.shelf(-3.5f, -4f, true); c.shelf(3.5f, -4f, true)
        c.bed(-15f, -2f, false); c.bed(-15f, -12f, false)
        c.shelf(14f, 4f, false); c.shelf(14f, -16f, true)
        c.barrier(0f, -12f, 4.6f, true)

        c.ammoCrate(0f, 0f, 17f); c.ammoCrate(15f, 0f, -17f); c.ammoCrate(-15f, 0f, -17f)

        val lPos = floatArrayOf(0f, 3.45f, 16f, 0f, 3.45f, 2f, 0f, 3.45f, -14f, -14f, 3.45f, 0f, 14f, 3.45f, 2f, 14f, 3.45f, -15f)
        val lCol = floatArrayOf(3.2f, 3.4f, 3.8f, 3.0f, 3.3f, 3.6f, 3.2f, 3.4f, 3.7f, 3.5f, 1.6f, 1.4f, 3.2f, 3.3f, 3.4f, 2.8f, 3.2f, 3.8f)
        c.addCeilingLamps(lPos, 6)

        val sectors = listOf(
            listOf(-8f to 8f, 8f to 8f, -2f to 6f, 2f to 6f, -14f to 6f, 14f to 6f),
            listOf(-14f to -4f, 14f to -4f, -2f to -2f, 2f to -2f, -14f to -10f, 14f to -8f),
            listOf(-14f to -18f, 14f to -18f, -4f to -18f, 4f to -18f, 0f to -20f, 10f to -15f)
        )

        return c.finish(
            MapId.POLICE_HQ, FloorStyle.WET_CONCRETE, WallStyle.OFFICE_PLASTER, SurfaceType.OFFICE,
            lPos, lCol, 6, 3,
            floatArrayOf(0.08f, 0.10f, 0.13f), floatArrayOf(0.04f, 0.042f, 0.048f), floatArrayOf(0.040f, 0.044f, 0.052f),
            0.036f, false, 0f, 20.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 18: POWER PLANT TURBINE HALL (6 Massive Generators & Control Gallery)
    // --------------------------------------------------------------------------
    fun buildPowerPlant(): LevelGeometry {
        val c = LevelBuilder.BuilderCtx(26f, 28f, 7.2f, indoor = true)

        // 6 Huge Cylindrical Steam Turbines in twin rows
        for (tx in listOf(-12f, 12f)) {
            for (tz in listOf(-14f, -2f, 10f)) {
                c.metal.addCylinder(tx, 0f, tz, tx, 3.8f, tz, 2.4f, 2.4f, 14)
                c.colliders.add(AABB(tx - 2.5f, 0f, tz - 2.5f, tx + 2.5f, 3.8f, tz + 2.5f))
                // High-pressure horizontal steam pipe to wall
                c.metal.addCylinder(tx, 3.4f, tz, if (tx < 0) -26f else 26f, 3.4f, tz, 0.45f, 0.45f, 10)
            }
        }

        // Elevated Glass Control Gallery spanning North wall (Y = 2.6m)
        c.addStairsZ(-23f, -20f, -15f, -21.5f, 2.6f, SurfaceType.METAL)
        c.metalBox(-24f, 2.4f, -27.2f, 24f, 2.6f, -21.5f, col = false)
        c.zones.add(FloorZone(-24f, 24f, -27.2f, -21.5f, 2.6f, 2.6f, 0, SurfaceType.METAL))
        c.breakables.add(BreakableProp(AABB(-12f, 2.6f, -21.6f, 12f, 4.2f, -21.45f)))

        // Transformer cabinets, barriers & coolant barrels
        c.barrier(0f, 12f, 5.2f, true); c.barrier(0f, -2f, 5.2f, true); c.barrier(0f, -15f, 5.2f, true)
        c.shelf(-20f, 4f, false); c.shelf(20f, 4f, false)
        c.drum(-5f, 6f); c.drum(-5.7f, 6.4f); c.drum(5f, -8f); c.drum(5.7f, -8.4f)
        c.ammoCrate(0f, 0f, 20f); c.ammoCrate(-20f, 0f, -8f); c.ammoCrate(0f, 2.6f, -25f)

        val lPos = floatArrayOf(-12f, 6.6f, 14f, 12f, 6.6f, 14f, 0f, 6.6f, 0f, -12f, 6.6f, -14f, 12f, 6.6f, -14f, 0f, 6.6f, -24f)
        val lCol = floatArrayOf(4.2f, 3.2f, 1.5f, 4.2f, 3.2f, 1.5f, 3.6f, 4.0f, 4.2f, 4.5f, 2.2f, 1.0f, 4.2f, 3.2f, 1.5f, 3.4f, 4.2f, 3.8f)
        c.addCeilingLamps(lPos, 6)

        val sectors = listOf(
            listOf(-6f to 14f, 6f to 14f, -19f to 10f, 19f to 10f, -4f to 7f, 4f to 7f),
            listOf(-19f to -2f, 19f to -2f, -5f to -2f, 5f to -2f, -6f to -9f, 6f to -9f),
            listOf(-19f to -14f, 19f to -14f, -5f to -16f, 5f to -16f, 0f to -19f, 12f to -19f),
            listOf(-14f to -24f, -4f to -24f, 6f to -24f, 16f to -24f, 0f to -25f, -18f to -24f)
        )

        return c.finish(
            MapId.POWER_PLANT, FloorStyle.WET_CONCRETE, WallStyle.CONCRETE, SurfaceType.METAL,
            lPos, lCol, 6, 3,
            floatArrayOf(0.11f, 0.10f, 0.08f), floatArrayOf(0.045f, 0.042f, 0.036f), floatArrayOf(0.048f, 0.045f, 0.040f),
            0.030f, false, 0f, 24.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 19: FLOODED SEWERS (Drainage Channels, Cistern Pillars & Sluice Gates)
    // --------------------------------------------------------------------------
    fun buildFloodedSewers(): LevelGeometry {
        val c = LevelBuilder.BuilderCtx(18f, 28f, 4.2f, indoor = true)

        // Heavy wet drainage tunnel piers & overhead sewer mains
        for (pz in listOf(-20f, -12f, -4f, 4f, 12f, 20f)) {
            c.wallBox(-6.5f, 0f, pz - 0.6f, -5.3f, 4.2f, pz + 0.6f)
            c.wallBox(5.3f, 0f, pz - 0.6f, 6.5f, 4.2f, pz + 0.6f)
        }
        c.metal.addCylinder(-16f, 3.4f, -28f, -16f, 3.4f, 28f, 0.45f, 0.45f, 10)
        c.metal.addCylinder(16f, 3.4f, -28f, 16f, 3.4f, 28f, 0.45f, 0.45f, 10)

        // Twin heavy steel sluice bulkheads with sliding water-tight doors
        c.wallBox(-18f, 0f, 6f, -2.5f, 4.2f, 6.8f)
        c.wallBox(2.5f, 0f, 6f, 18f, 4.2f, 6.8f)
        c.doors.add(InteractiveDoor(0f, 0f, 6.4f, 2.45f, 2.6f, 0.22f, 4.4f, 0f))

        c.wallBox(-18f, 0f, -10f, -10f, 4.2f, -9.2f)
        c.wallBox(-6f, 0f, -10f, 6f, 4.2f, -9.2f)
        c.wallBox(10f, 0f, -10f, 18f, 4.2f, -9.2f)
        c.doors.add(InteractiveDoor(-8f, 0f, -9.6f, 1.95f, 2.6f, 0.22f, -3.4f, 0f))
        c.doors.add(InteractiveDoor(8f, 0f, -9.6f, 1.95f, 2.6f, 0.22f, 3.4f, 0f))

        // Concrete floodwall cover, barrels & debris in wet cisterns
        c.barrier(0f, 14f, 4.6f, true); c.barrier(-11f, -2f, 4.2f, true); c.barrier(11f, -2f, 4.2f, true); c.barrier(0f, -18f, 4.8f, true)
        c.drum(-2f, 0f); c.drum(-2.7f, 0.4f); c.drum(10f, 13f); c.debris(-12f, 15f); c.debris(12f, -18f)
        c.ammoCrate(-10f, 0f, 19f); c.ammoCrate(0f, 0f, -4f); c.ammoCrate(0f, 0f, -24f)

        val lPos = floatArrayOf(0f, 3.85f, 18f, -11f, 3.85f, 0f, 11f, 3.85f, 0f, 0f, 3.85f, -4f, -10f, 3.85f, -18f, 10f, 3.85f, -18f)
        val lCol = floatArrayOf(2.4f, 3.5f, 2.6f, 2.2f, 3.4f, 2.4f, 3.6f, 2.0f, 0.9f, 2.4f, 3.4f, 2.6f, 2.2f, 3.4f, 2.5f, 3.4f, 1.6f, 0.8f)
        c.addCeilingLamps(lPos, 6)

        val sectors = listOf(
            listOf(-11f to 13f, 11f to 13f, -2f to 10f, 3f to 10f, -14f to 10f, 14f to 10f),
            listOf(-11f to 1f, 11f to 1f, 0f to 0f, -12f to -6f, 12f to -6f, 0f to -6f),
            listOf(-12f to -15f, 12f to -15f, 0f to -14f, -10f to -22f, 10f to -22f, 0f to -24f)
        )

        return c.finish(
            MapId.SEWER, FloorStyle.WET_CONCRETE, WallStyle.SUBWAY_TILE, SurfaceType.CONCRETE,
            lPos, lCol, 6, 2,
            floatArrayOf(0.05f, 0.09f, 0.07f), floatArrayOf(0.025f, 0.04f, 0.032f), floatArrayOf(0.020f, 0.036f, 0.028f),
            0.048f, false, 0f, 24.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 20: CENTRAL BANK & VAULT (Pillared Hall, Teller Glass & Steel Vault)
    // --------------------------------------------------------------------------
    fun buildCentralBank(): LevelGeometry {
        val c = LevelBuilder.BuilderCtx(22f, 26f, 5.8f, indoor = true)

        // Grand classical atrium columns
        for (px in listOf(-12f, -5f, 5f, 12f)) {
            for (pz in listOf(4f, 14f)) {
                c.wallBox(px - 0.65f, 0f, pz - 0.65f, px + 0.65f, 5.8f, pz + 0.65f)
            }
        }

        // Long armored Teller Counter with breakable glass screens
        c.wallBox(-18f, 0f, -1f, -3.5f, 1.2f, 0.0f)
        c.wallBox(3.5f, 0f, -1f, 18f, 1.2f, 0.0f)
        c.breakables.add(BreakableProp(AABB(-17.8f, 1.2f, -0.58f, -3.6f, 2.7f, -0.42f)))
        c.breakables.add(BreakableProp(AABB(3.6f, 1.2f, -0.58f, 17.8f, 2.7f, -0.42f)))
        c.doors.add(InteractiveDoor(0f, 0f, -0.5f, 1.7f, 2.6f, 0.16f, 3.1f, 0f))

        // Heavy Vault Chamber at North end with thick steel blast door & gold/deposit racks
        c.wallBox(-22f, 0f, -14f, -3.2f, 5.8f, -13.0f)
        c.wallBox(3.2f, 0f, -14f, 22f, 5.8f, -13.0f)
        c.doors.add(InteractiveDoor(0f, 0f, -13.5f, 3.1f, 2.8f, 0.35f, 5.6f, 0f))
        c.shelf(-12f, -19f, true); c.shelf(12f, -19f, true); c.shelf(0f, -21f, true)
        c.shelf(-15f, -7f, false); c.shelf(15f, -7f, false)

        c.barrier(0f, 9f, 5.2f, true)
        c.ammoCrate(-16f, 0f, 18f); c.ammoCrate(0f, 0f, -8f); c.ammoCrate(0f, 0f, -24f)

        val lPos = floatArrayOf(-10f, 5.4f, 14f, 10f, 5.4f, 14f, 0f, 5.4f, 2f, -11f, 5.4f, -7f, 11f, 5.4f, -7f, 0f, 5.4f, -20f)
        val lCol = floatArrayOf(3.8f, 3.4f, 2.6f, 3.8f, 3.4f, 2.6f, 4.0f, 3.6f, 2.8f, 3.4f, 3.2f, 2.6f, 3.4f, 3.2f, 2.6f, 4.2f, 3.2f, 1.6f)
        c.addCeilingLamps(lPos, 6)

        val sectors = listOf(
            listOf(-14f to 10f, 14f to 10f, -4f to 11f, 4f to 11f, -9f to 4f, 9f to 4f),
            listOf(-12f to -5f, 12f to -5f, 0f to -6f, -16f to -10f, 16f to -10f, 0f to -11f),
            listOf(-14f to -17f, 14f to -17f, -4f to -18f, 4f to -18f, -10f to -23f, 10f to -23f)
        )

        return c.finish(
            MapId.BANK_VAULT, FloorStyle.WET_CONCRETE, WallStyle.OFFICE_PLASTER, SurfaceType.OFFICE,
            lPos, lCol, 6, 5,
            floatArrayOf(0.11f, 0.10f, 0.085f), floatArrayOf(0.05f, 0.046f, 0.040f), floatArrayOf(0.048f, 0.044f, 0.038f),
            0.030f, false, 0f, 22.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 21: ABANDONED HOTEL (Grand Lobby, 6 Furnished Suites & Mezzanine)
    // --------------------------------------------------------------------------
    fun buildAbandonedHotel(): LevelGeometry {
        val c = LevelBuilder.BuilderCtx(22f, 26f, 5.6f, indoor = true)

        // Central grand corridor with 3 guest suites on West & 3 on East
        for (sz in listOf(-12f, -2f, 8f)) {
            c.wallBox(-22f, 0f, sz - 0.3f, -7.5f, 3.4f, sz + 0.3f)
            c.wallBox(7.5f, 0f, sz - 0.3f, 22f, 3.4f, sz + 0.3f)
            c.bed(-16f, sz + 4.5f, false)
            c.bed(16f, sz + 4.5f, false)
        }
        // Suite corridor walls with doorways + 2 interactive suite doors
        c.wallBox(-7.8f, 0f, -18f, -7.3f, 3.4f, -6f)
        c.wallBox(-7.8f, 0f, -3.2f, -7.3f, 3.4f, 14f)
        c.doors.add(InteractiveDoor(-7.55f, 0f, -4.6f, 0.14f, 2.4f, 1.3f, 0f, 2.3f))

        c.wallBox(7.3f, 0f, -18f, 7.8f, 3.4f, 2f)
        c.wallBox(7.3f, 0f, 4.8f, 7.8f, 3.4f, 14f)
        c.doors.add(InteractiveDoor(7.55f, 0f, 3.4f, 0.14f, 2.4f, 1.3f, 0f, 2.3f))

        // Lobby reception desk + Grand Staircase up to North Ballroom Mezzanine (Y = 2.4m)
        c.wallBox(-3.5f, 0f, 12f, 3.5f, 1.15f, 13.2f)
        c.addStairsZ(-2.8f, 2.8f, -13f, -19.5f, 2.4f, SurfaceType.OFFICE)
        c.wallBox(-20f, 2.2f, -25.4f, 20f, 2.4f, -19.5f, col = false)
        c.zones.add(FloorZone(-20f, 20f, -25.4f, -19.5f, 2.4f, 2.4f, 0, SurfaceType.OFFICE))
        c.breakables.add(BreakableProp(AABB(-16f, 2.4f, -19.6f, -5f, 3.6f, -19.45f)))

        c.debris(0f, 3f); c.debris(-12f, 2f); c.debris(12f, -6f)
        c.ammoCrate(0f, 0f, 18f); c.ammoCrate(-14f, 0f, -7f); c.ammoCrate(0f, 2.4f, -23f)

        val lPos = floatArrayOf(0f, 5.2f, 16f, 0f, 5.2f, 2f, -15f, 3.2f, 3f, 15f, 3.2f, 3f, -15f, 3.2f, -10f, 0f, 5.2f, -22f)
        val lCol = floatArrayOf(3.6f, 2.8f, 2.0f, 3.4f, 2.6f, 1.9f, 3.0f, 2.4f, 1.7f, 3.0f, 2.4f, 1.8f, 3.6f, 1.6f, 1.0f, 3.4f, 2.7f, 2.0f)
        c.addCeilingLamps(lPos, 6)

        val sectors = listOf(
            listOf(-13f to 12f, 13f to 12f, -2f to 8f, 3f to 8f, -14f to 3f, 14f to 3f),
            listOf(-14f to -7f, 14f to -7f, -2f to -4f, 3f to -4f, -14f to -15f, 14f to -15f),
            listOf(-14f to -22f, -4f to -22f, 6f to -22f, 14f to -22f, 0f to -24f, 10f to -21f)
        )

        return c.finish(
            MapId.HOTEL, FloorStyle.WET_CONCRETE, WallStyle.BRICK, SurfaceType.OFFICE,
            lPos, lCol, 6, 4,
            floatArrayOf(0.10f, 0.085f, 0.075f), floatArrayOf(0.045f, 0.038f, 0.034f), floatArrayOf(0.042f, 0.036f, 0.032f),
            0.036f, false, 0f, 22.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 22: AIRFIELD HANGAR & TARMAC (Twin Hangars, Gate Checkpoint & Trucks)
    // --------------------------------------------------------------------------
    fun buildAirfieldHangar(): LevelGeometry {
        val c = LevelBuilder.BuilderCtx(28f, 28f, 0f, indoor = false)

        // Perimeter security checkpoint wall with sliding tactical vehicle gate
        c.wallBox(-28f, 0f, 10f, -4f, 3.6f, 10.6f)
        c.wallBox(4f, 0f, 10f, 28f, 3.6f, 10.6f)
        c.doors.add(InteractiveDoor(0f, 0f, 10.3f, 3.9f, 2.7f, 0.22f, 7.2f, 0f))

        // West & East Open-Front Steel Aircraft Hangars
        c.metalBox(-25f, 0f, -22f, -24.3f, 5.2f, -2f)
        c.metalBox(-25f, 0f, -22f, -8f, 5.2f, -21.3f)
        c.metalBox(-8.7f, 0f, -22f, -8f, 5.2f, -2f)
        c.metalBox(-25f, 5.0f, -22f, -8f, 5.3f, -2f, col = false) // Hangar roof

        c.metalBox(8f, 0f, -22f, 8.7f, 5.2f, -2f)
        c.metalBox(8f, 0f, -22f, 25f, 5.2f, -21.3f)
        c.metalBox(24.3f, 0f, -22f, 25f, 5.2f, -2f)
        c.metalBox(8f, 5.0f, -22f, 25f, 5.3f, -2f, col = false) // Hangar roof

        // Military vehicles, fuel drums, cargo crates & jersey roadblocks
        c.car(-16f, -12f, true); c.car(16f, -12f, true); c.car(-10f, 4f, false); c.car(12f, 3f, false)
        c.barrier(0f, 1f, 5.6f, true); c.barrier(0f, -12f, 5.6f, true)
        c.shelf(-21f, -16f, false); c.shelf(21f, -16f, false)
        c.drum(-12f, -5f); c.drum(-12.7f, -4.6f); c.drum(12f, -5f); c.drum(12.7f, -4.6f)
        c.ammoCrate(-10f, 0f, 16f); c.ammoCrate(0f, 0f, -6f); c.ammoCrate(16f, 0f, -18f)

        c.streetLamp(-14f, 16f, 1.8f); c.streetLamp(14f, 16f, -1.8f)
        c.streetLamp(-5f, -4f, -1.5f); c.streetLamp(5f, -4f, 1.5f)
        val lPos = floatArrayOf(-12.2f, 5.75f, 16f, 12.2f, 5.75f, 16f, -16f, 4.7f, -12f, 16f, 4.7f, -12f, 0f, 5.75f, -16f, 0f, 0f, 0f)
        val lCol = floatArrayOf(5.2f, 5.0f, 4.6f, 5.2f, 5.0f, 4.6f, 4.4f, 3.6f, 2.4f, 4.4f, 3.6f, 2.4f, 4.8f, 4.6f, 4.2f, 0f, 0f, 0f)

        val sectors = listOf(
            listOf(-14f to 14f, 14f to 14f, -5f to 15f, 5f to 15f, -20f to 16f, 20f to 16f),
            listOf(-15f to 4f, 15f to 4f, -3f to 3f, 3f to 3f, -18f to -1f, 18f to -1f),
            listOf(-16f to -8f, 16f to -8f, 0f to -8f, -19f to -16f, 19f to -16f, 0f to -17f),
            listOf(-13f to -19f, 13f to -19f, -4f to -24f, 4f to -24f, -20f to -25f, 20f to -25f)
        )

        return c.finish(
            MapId.MILITARY_BASE, FloorStyle.WET_ASPHALT, WallStyle.CONCRETE, SurfaceType.ASPHALT,
            lPos, lCol, 5, 2,
            floatArrayOf(0.11f, 0.13f, 0.17f), floatArrayOf(0.045f, 0.048f, 0.052f), floatArrayOf(0.046f, 0.052f, 0.062f),
            0.024f, false, 0f, 24.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 23: BIOLAB RESEARCH FACILITY (Quarantine Glass Chambers & Airlocks)
    // --------------------------------------------------------------------------
    fun buildBiolabFacility(): LevelGeometry {
        val c = LevelBuilder.BuilderCtx(22f, 24f, 3.9f, indoor = true)

        // Central cylindrical bio-containment chamber surrounded by breakable glass walls!
        c.metal.addCylinder(0f, 0f, 0f, 0f, 3.9f, 0f, 1.8f, 1.8f, 16)
        c.colliders.add(AABB(-1.9f, 0f, -1.9f, 1.9f, 3.9f, 1.9f))
        c.wallBox(-6.5f, 0f, 5.5f, 6.5f, 1.0f, 6.0f)
        c.breakables.add(BreakableProp(AABB(-6.4f, 1.0f, 5.68f, 6.4f, 2.7f, 5.82f)))
        c.wallBox(-6.5f, 0f, -6.0f, 6.5f, 1.0f, -5.5f)
        c.breakables.add(BreakableProp(AABB(-6.4f, 1.0f, -5.82f, 6.4f, 2.7f, -5.68f)))

        // Airlock partitions on West & East lab wings with sliding decontamination doors
        c.wallBox(-22f, 0f, 0f, -14f, 3.9f, 0.5f)
        c.wallBox(-10.5f, 0f, 0f, -6.5f, 3.9f, 0.5f)
        c.doors.add(InteractiveDoor(-12.25f, 0f, 0.25f, 1.7f, 2.5f, 0.16f, -3.0f, 0f))

        c.wallBox(6.5f, 0f, 0f, 10.5f, 3.9f, 0.5f)
        c.wallBox(14f, 0f, 0f, 22f, 3.9f, 0.5f)
        c.doors.add(InteractiveDoor(12.25f, 0f, 0.25f, 1.7f, 2.5f, 0.16f, 3.0f, 0f))

        // Cleanroom lab benches, medical beds & chemical shelves
        c.bed(-15f, 10f, true); c.bed(15f, 10f, true); c.bed(-15f, -12f, true); c.bed(15f, -12f, true)
        c.shelf(-18f, -5f, false); c.shelf(18f, -5f, false); c.shelf(0f, -15f, true)
        c.ammoCrate(0f, 0f, 17f); c.ammoCrate(-17f, 0f, 6f); c.ammoCrate(0f, 0f, -20f)

        val lPos = floatArrayOf(0f, 3.65f, 15f, -14f, 3.65f, 8f, 14f, 3.65f, 8f, 0f, 3.65f, 0f, -14f, 3.65f, -12f, 14f, 3.65f, -12f)
        val lCol = floatArrayOf(2.6f, 3.8f, 4.0f, 2.4f, 3.6f, 3.8f, 2.4f, 3.6f, 3.8f, 4.0f, 2.4f, 0.9f, 2.4f, 3.7f, 3.6f, 2.4f, 3.7f, 3.6f)
        c.addCeilingLamps(lPos, 6)

        val sectors = listOf(
            listOf(-12f to 12f, 12f to 12f, -4f to 9f, 4f to 9f, -17f to 4f, 17f to 4f),
            listOf(-14f to -4f, 14f to -4f, -4f to -2f, 4f to -2f, -12f to -10f, 12f to -10f),
            listOf(-14f to -17f, 14f to -17f, -4f to -18f, 4f to -18f, 0f to -20f, 8f to -15f)
        )

        return c.finish(
            MapId.PHARMA_LAB, FloorStyle.WET_CONCRETE, WallStyle.HOSPITAL_TILE, SurfaceType.OFFICE,
            lPos, lCol, 6, 3,
            floatArrayOf(0.08f, 0.12f, 0.13f), floatArrayOf(0.035f, 0.050f, 0.052f), floatArrayOf(0.030f, 0.048f, 0.052f),
            0.036f, false, 0f, 20.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 24: UNDERGROUND NIGHTCLUB (Dancefloor, Bar Cover, VIP Balcony & Backstage)
    // --------------------------------------------------------------------------
    fun buildUndergroundClub(): LevelGeometry {
        val c = LevelBuilder.BuilderCtx(20f, 24f, 5.4f, indoor = true)

        // Central Bar Island + Stage & DJ Booth cover
        c.wallBox(-4.5f, 0f, 5.5f, 4.5f, 1.15f, 8.2f)
        c.wallBox(-6.0f, 0f, -10f, 6.0f, 1.25f, -6.5f)
        // VIP booths with breakable glass dividers on West & East sides
        c.wallBox(-19f, 0f, -2f, -11.5f, 1.1f, -1.5f)
        c.breakables.add(BreakableProp(AABB(-18.8f, 1.1f, -1.82f, -11.6f, 2.5f, -1.68f)))
        c.wallBox(11.5f, 0f, -2f, 19f, 1.1f, -1.5f)
        c.breakables.add(BreakableProp(AABB(11.6f, 1.1f, -1.82f, 18.8f, 2.5f, -1.68f)))

        // VIP Upper Balcony across North wall (Y = 2.4m) + Backstage doors
        c.addStairsZ(-17.5f, -14.5f, -10f, -16.5f, 2.4f, SurfaceType.METAL)
        c.wallBox(-19f, 2.2f, -23.4f, 19f, 2.4f, -16.5f, col = false)
        c.zones.add(FloorZone(-19f, 19f, -23.4f, -16.5f, 2.4f, 2.4f, 0, SurfaceType.OFFICE))
        c.doors.add(InteractiveDoor(14f, 0f, -16.5f, 1.5f, 2.4f, 0.16f, 2.8f, 0f))

        // Speaker stacks & club pillars
        for (px in listOf(-9f, 9f)) {
            for (pz in listOf(-4f, 8f)) {
                c.metalBox(px - 0.8f, 0f, pz - 0.8f, px + 0.8f, 3.6f, pz + 0.8f)
            }
        }
        c.ammoCrate(0f, 0f, 17f); c.ammoCrate(-14f, 0f, 4f); c.ammoCrate(0f, 2.4f, -20.5f)

        val lPos = floatArrayOf(-10f, 5.0f, 12f, 10f, 5.0f, 12f, 0f, 5.0f, 0f, -10f, 5.0f, -10f, 10f, 5.0f, -10f, 0f, 5.0f, -20f)
        // Moody underground crimson, cyan & deep amber club lighting
        val lCol = floatArrayOf(4.2f, 0.8f, 1.4f, 0.9f, 2.8f, 4.2f, 3.6f, 1.0f, 2.4f, 0.8f, 3.0f, 4.2f, 4.4f, 0.9f, 1.2f, 3.4f, 1.8f, 2.8f)
        c.addCeilingLamps(lPos, 6)

        val sectors = listOf(
            listOf(-13f to 11f, 13f to 11f, -3f to 10f, 3f to 10f, -14f to 2f, 14f to 2f),
            listOf(-13f to -6f, 13f to -6f, -3f to -4f, 3f to -4f, -8f to -12f, 8f to -12f),
            listOf(-13f to -19f, -4f to -19f, 6f to -19f, 14f to -19f, 0f to -21f, 10f to -20f)
        )

        return c.finish(
            MapId.NIGHTCLUB, FloorStyle.WET_CONCRETE, WallStyle.BRICK, SurfaceType.OFFICE,
            lPos, lCol, 6, 2,
            floatArrayOf(0.08f, 0.04f, 0.09f), floatArrayOf(0.03f, 0.02f, 0.035f), floatArrayOf(0.030f, 0.020f, 0.036f),
            0.042f, false, 0f, 20.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 25: DRYDOCK SHIPYARD (Crane Pillars, Hull Sections, Containers & Rain)
    // --------------------------------------------------------------------------
    fun buildDrydockShipyard(): LevelGeometry {
        val c = LevelBuilder.BuilderCtx(26f, 28f, 0f, indoor = false)

        // Massive angled steel drydock crane stanchions & ship hull blocks
        for (pz in listOf(-16f, -4f, 8f)) {
            c.metalBox(-22f, 0f, pz - 1.2f, -19.5f, 6.2f, pz + 1.2f)
            c.metalBox(19.5f, 0f, pz - 1.2f, 22f, 6.2f, pz + 1.2f)
        }
        // Central unfinished ship hull bulkheads forming drydock corridors
        c.metalBox(-6.5f, 0f, 4f, -2.5f, 3.2f, 16f)
        c.metalBox(2.5f, 0f, -10f, 6.5f, 3.2f, 4f)
        c.metalBox(-15f, 0f, -18f, -11f, 3.0f, -6f)
        c.metalBox(11f, 0f, -18f, 15f, 3.0f, -6f)

        // Raised North Dockside Gantry Platform (Y = 2.4m)
        c.addStairsZ(-20f, -17f, -15f, -21.5f, 2.4f, SurfaceType.METAL)
        c.metalBox(-22f, 2.2f, -27.2f, 22f, 2.4f, -21.5f, col = false)
        c.zones.add(FloorZone(-22f, 22f, -27.2f, -21.5f, 2.4f, 2.4f, 0, SurfaceType.METAL))

        c.car(-13f, 14f, true); c.car(13f, 12f, false)
        c.barrier(0f, 12f, 4.8f, true); c.barrier(-10f, 2f, 4.4f, true); c.barrier(0f, -14f, 5.0f, true)
        c.drum(8f, 8f); c.drum(8.7f, 8.4f); c.drum(-8f, -12f); c.debris(15f, 2f)
        c.ammoCrate(0f, 0f, 21f); c.ammoCrate(-16f, 0f, 0f); c.ammoCrate(0f, 2.4f, -24.5f)

        c.streetLamp(-16f, 18f, 2.0f); c.streetLamp(16f, 18f, -2.0f)
        c.streetLamp(-16f, -12f, 2.0f); c.streetLamp(16f, -12f, -2.0f)
        val lPos = floatArrayOf(-14f, 5.75f, 18f, 14f, 5.75f, 18f, -14f, 5.75f, -12f, 14f, 5.75f, -12f, 0f, 5.75f, -24f, 0f, 0f, 0f)
        val lCol = floatArrayOf(5.0f, 3.6f, 1.8f, 4.6f, 4.8f, 5.2f, 5.0f, 3.4f, 1.6f, 4.6f, 4.8f, 5.2f, 5.2f, 2.8f, 1.4f, 0f, 0f, 0f)

        val sectors = listOf(
            listOf(-15f to 11f, 14f to 11f, 2f to 10f, -10f to 6f, 10f to 6f, -1f to 4f),
            listOf(-15f to -2f, 15f to -2f, -6f to -5f, 10f to -3f, -4f to -11f, 6f to -13f),
            listOf(-18f to -14f, 18f to -14f, -6f to -18f, 6f to -18f, 0f to -18f, 14f to -20f),
            listOf(-15f to -24f, -4f to -24f, 6f to -24f, 15f to -24f, 0f to -25f, -10f to -24f)
        )

        return c.finish(
            MapId.SHIPYARD, FloorStyle.WET_ASPHALT, WallStyle.CONCRETE, SurfaceType.METAL,
            lPos, lCol, 5, 1,
            floatArrayOf(0.07f, 0.10f, 0.15f), floatArrayOf(0.03f, 0.035f, 0.042f), floatArrayOf(0.026f, 0.036f, 0.052f),
            0.028f, true, 0f, 24.5f, sectors
        )
    }

    // --------------------------------------------------------------------------
    // MAP 26: BLACKSITE DATA CENTER (Server Rack Aisles, Glass Checkpoints & Core)
    // --------------------------------------------------------------------------
    fun buildBlacksiteServers(): LevelGeometry {
        val c = LevelBuilder.BuilderCtx(22f, 26f, 4.0f, indoor = true)

        // Security vestibule blast doors + breakable glass monitoring wall
        c.wallBox(-22f, 0f, 12f, -3.2f, 4.0f, 12.6f)
        c.wallBox(3.2f, 0f, 12f, 22f, 4.0f, 12.6f)
        c.doors.add(InteractiveDoor(0f, 0f, 12.3f, 3.1f, 2.6f, 0.20f, 5.4f, 0f))

        // Parallel rows of tall armored Server Racks creating tight CQB firing lanes!
        for (rx in listOf(-14f, -7f, 7f, 14f)) {
            for (rz in listOf(-14f, -5f, 4f)) {
                c.metalBox(rx - 0.9f, 0f, rz - 2.6f, rx + 0.9f, 2.5f, rz + 2.6f)
            }
        }

        // Central glass Mainframe Core enclosure
        c.wallBox(-3.5f, 0f, -6f, 3.5f, 1.0f, -5.5f)
        c.breakables.add(BreakableProp(AABB(-3.4f, 1.0f, -5.82f, 3.4f, 2.6f, -5.68f)))
        c.metal.addCylinder(0f, 0f, -10f, 0f, 4.0f, -10f, 1.6f, 1.6f, 14)
        c.colliders.add(AABB(-1.7f, 0f, -11.7f, 1.7f, 4.0f, -8.3f))

        // North Cooling Chamber bulkhead with sliding steel doors
        c.wallBox(-22f, 0f, -19f, -4f, 4.0f, -18.4f)
        c.wallBox(4f, 0f, -19f, 22f, 4.0f, -18.4f)
        c.doors.add(InteractiveDoor(0f, 0f, -18.7f, 3.9f, 2.6f, 0.20f, 6.6f, 0f))

        c.barrier(0f, 4f, 4.4f, true)
        c.ammoCrate(-8f, 0f, 18f); c.ammoCrate(0f, 0f, -1f); c.ammoCrate(0f, 0f, -22.5f)

        val lPos = floatArrayOf(0f, 3.75f, 17f, -10.5f, 3.75f, 4f, 10.5f, 3.75f, 4f, 0f, 3.75f, -6f, -10.5f, 3.75f, -14f, 0f, 3.75f, -22f)
        // Cold high-tech cyan/blue server hall glow + emergency red core light
        val lCol = floatArrayOf(2.4f, 3.2f, 4.4f, 1.8f, 2.8f, 4.4f, 1.8f, 2.8f, 4.4f, 4.2f, 1.2f, 1.0f, 1.8f, 2.8f, 4.4f, 2.2f, 3.4f, 4.4f)
        c.addCeilingLamps(lPos, 6)

        val sectors = listOf(
            listOf(-10f to 16f, 10f to 16f, -4f to 15f, 4f to 15f, -16f to 15f, 16f to 15f),
            listOf(-10.5f to 6f, 10.5f to 6f, 0f to 7f, -18f to 2f, 18f to 2f, 0f to 0f),
            listOf(-10.5f to -8f, 10.5f to -8f, -18f to -10f, 18f to -10f, -4f to -14f, 4f to -14f),
            listOf(-14f to -22f, -4f to -22f, 4f to -22f, 14f to -22f, 0f to -24f, -10f to -23f)
        )

        return c.finish(
            MapId.DATA_CENTER, FloorStyle.WET_CONCRETE, WallStyle.CONCRETE, SurfaceType.METAL,
            lPos, lCol, 6, 3,
            floatArrayOf(0.05f, 0.08f, 0.14f), floatArrayOf(0.025f, 0.038f, 0.055f), floatArrayOf(0.022f, 0.032f, 0.052f),
            0.038f, false, 0f, 22.5f, sectors
        )
    }
}
