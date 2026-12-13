package com.bodycam.mobile

enum class WeaponType(
    val shortName: String,
    val fullName: String,
    val magCapacity: Int,
    val startingReserve: Int,
    val fireIntervalSec: Float,
    val pellets: Int,
    val spreadRad: Float,
    val baseDamage: Int,
    val recoilPitchKick: Float,
    val recoilBackKick: Float,
    val ragdollImpulse: Float,
    val reloadBaseSec: Float
) {
    MK18("MK18", "MK18 MOD 1 // 5.56", 30, 150, 0.105f, 1, 0.004f, 44, 0.036f, 0.040f, 4.4f, 1.45f),
    AK105("AK105", "AK-105 TAC // 7.62", 30, 120, 0.125f, 1, 0.007f, 58, 0.052f, 0.052f, 5.4f, 1.65f),
    M870("M870", "M870 BREACH // 12G", 8, 40, 0.620f, 8, 0.048f, 26, 0.115f, 0.088f, 8.2f, 1.95f);

    fun next(): WeaponType {
        val all = values()
        return all[(ordinal + 1) % all.size]
    }
}

data class WeaponModelSet(
    val metalMesh: MeshBuffer,
    val polymerMesh: MeshBuffer,
    val woodOrAccentMesh: MeshBuffer,
    val magMesh: MeshBuffer,
    val magRoundMeshes: Array<MeshBuffer>,
    val gloveMesh: MeshBuffer,
    val sleeveMesh: MeshBuffer,
    val lensMesh: MeshBuffer,
    val reticleMesh: MeshBuffer,
    val muzzleFlashMesh: MeshBuffer
)

data class AllWeaponMeshes(
    val mk18: WeaponModelSet,
    val ak105: WeaponModelSet,
    val m870: WeaponModelSet,
    val casingMesh: MeshBuffer
) {
    fun forType(type: WeaponType): WeaponModelSet = when (type) {
        WeaponType.MK18 -> mk18
        WeaponType.AK105 -> ak105
        WeaponType.M870 -> m870
    }
}

object WeaponModel {

    fun buildAll(): AllWeaponMeshes {
        val casing = MeshAccumulator()
        casing.addCylinder(0f, 0f, -0.022f, 0f, 0f, 0.022f, 0.0055f, 0.0048f, 8)
        return AllWeaponMeshes(
            mk18 = buildMk18(),
            ak105 = buildAk105(),
            m870 = buildM870(),
            casingMesh = casing.build()
        )
    }

    private fun buildGlovedHands(
        glove: MeshAccumulator,
        sleeve: MeshAccumulator,
        supportZ: Float
    ) {
        // Left support palm wrapping C-clamp around handguard/pump
        glove.addEllipsoid(-0.024f, -0.042f, supportZ, 0.034f, 0.026f, 0.046f, 6, 10)
        glove.addCylinder(-0.034f, -0.018f, supportZ + 0.02f, -0.020f, 0.036f, supportZ - 0.02f, 0.012f, 0.010f, 8)
        for (fi in 0..3) {
            val fz = supportZ + 0.025f - fi * 0.019f
            glove.addCylinder(-0.010f, -0.052f, fz, 0.026f, -0.040f, fz - 0.004f, 0.009f, 0.008f, 6)
            glove.addCylinder(0.026f, -0.040f, fz - 0.004f, 0.030f, -0.016f, fz - 0.006f, 0.008f, 0.007f, 6)
        }
        glove.addCylinder(-0.036f, -0.056f, supportZ + 0.04f, -0.056f, -0.082f, supportZ + 0.11f, 0.028f, 0.032f, 10)
        sleeve.addCylinder(-0.056f, -0.082f, supportZ + 0.11f, -0.125f, -0.165f, 0.085f, 0.038f, 0.052f, 12)

        // Right firing hand on grip
        glove.addEllipsoid(0.008f, -0.088f, 0.052f, 0.030f, 0.036f, 0.034f, 6, 8)
        sleeve.addCylinder(0.018f, -0.105f, 0.075f, 0.068f, -0.165f, 0.255f, 0.036f, 0.048f, 10)
    }

    private fun buildMuzzleFlash(tipZ: Float, scale: Float): MeshBuffer {
        val flash = MeshAccumulator()
        flash.addCylinder(0f, 0.009f, tipZ, 0f, 0.009f, tipZ - 0.20f * scale, 0.032f * scale, 0.004f, 8)
        flash.addCylinder(-0.08f * scale, 0.009f, tipZ - 0.02f, 0.08f * scale, 0.009f, tipZ - 0.02f, 0.012f * scale, 0.012f * scale, 6)
        flash.addCylinder(0f, 0.009f - 0.08f * scale, tipZ - 0.02f, 0f, 0.009f + 0.08f * scale, tipZ - 0.02f, 0.012f * scale, 0.012f * scale, 6)
        return flash.build()
    }

    private fun buildWindowedRounds(baseZ: Float): Array<MeshBuffer> = Array(5) { tier ->
        val rAcc = MeshAccumulator()
        val yMid = -0.079f - tier * 0.020f
        val zOff = baseZ - tier * 0.004f
        rAcc.addCylinder(-0.0155f, yMid, zOff - 0.018f, -0.0155f, yMid, zOff + 0.018f, 0.0045f, 0.0045f, 6)
        rAcc.addCylinder(0.0155f, yMid, zOff - 0.018f, 0.0155f, yMid, zOff + 0.018f, 0.0045f, 0.0045f, 6)
        rAcc.build()
    }

    // --------------------------------------------------------------------------
    // 1. MK18 MOD 1 (5.56 Suppressed Tactical Carbine)
    // --------------------------------------------------------------------------
    private fun buildMk18(): WeaponModelSet {
        val metal = MeshAccumulator()
        val poly = MeshAccumulator()
        val accent = MeshAccumulator()
        val mag = MeshAccumulator()
        val glove = MeshAccumulator()
        val sleeve = MeshAccumulator()
        val lens = MeshAccumulator()
        val reticle = MeshAccumulator()

        metal.addBox(-0.022f, -0.008f, -0.155f, 0.022f, 0.036f, 0.105f, 3.5f)
        metal.addBox(-0.020f, -0.044f, -0.145f, 0.020f, -0.006f, 0.095f, 3.5f)
        metal.addBox(-0.023f, -0.060f, -0.140f, 0.023f, -0.014f, -0.055f, 3.5f)
        metal.addBox(0.021f, 0.002f, -0.075f, 0.027f, 0.022f, 0.015f, 4.0f)
        metal.addCylinder(0.022f, 0.008f, 0.028f, 0.028f, 0.008f, 0.058f, 0.009f, 0.007f, 8)
        metal.addBox(-0.026f, 0.024f, 0.098f, 0.026f, 0.034f, 0.122f, 4.0f)
        metal.addCylinder(0f, 0.012f, 0.102f, 0f, 0.012f, 0.31f, 0.018f, 0.018f, 12)

        // RIS II Quad-rail + barrel + SOCOM suppressor
        metal.addBox(-0.025f, -0.024f, -0.445f, 0.025f, 0.034f, -0.155f, 3.5f)
        metal.addBox(-0.012f, 0.035f, -0.440f, 0.012f, 0.044f, 0.095f, 4.0f)
        for (i in 0 until 12) {
            val zt = -0.42f + i * 0.042f
            metal.addBox(-0.013f, 0.043f, zt, 0.013f, 0.047f, zt + 0.016f, 4.0f)
        }
        metal.addCylinder(0f, 0.009f, -0.155f, 0f, 0.009f, -0.565f, 0.011f, 0.010f, 12)
        metal.addCylinder(0f, 0.009f, -0.585f, 0f, 0.009f, -0.755f, 0.021f, 0.020f, 14)
        for (k in 0..3) {
            val zr = -0.61f - k * 0.038f
            metal.addCylinder(0f, 0.009f, zr, 0f, 0.009f, zr - 0.010f, 0.0226f, 0.0226f, 14)
        }

        // PEQ-15 (FDE tan accent) + Scout light
        accent.addBox(0.016f, 0.018f, -0.425f, 0.052f, 0.048f, -0.305f, 3.5f)
        metal.addCylinder(-0.038f, 0.008f, -0.295f, -0.038f, 0.008f, -0.470f, 0.013f, 0.016f, 12)

        // EOTech sight
        metal.addBox(-0.020f, 0.044f, -0.115f, 0.020f, 0.056f, -0.005f, 4.0f)
        metal.addBox(-0.025f, 0.054f, -0.105f, -0.019f, 0.098f, -0.015f, 4.0f)
        metal.addBox(0.019f, 0.054f, -0.105f, 0.025f, 0.098f, -0.015f, 4.0f)
        metal.addBox(-0.025f, 0.092f, -0.105f, 0.025f, 0.098f, -0.015f, 4.0f)
        poly.addBox(-0.021f, 0.052f, -0.148f, 0.021f, 0.080f, -0.105f, 4.0f)
        lens.addBox(-0.018f, 0.058f, -0.062f, 0.018f, 0.090f, -0.058f, 1.0f)
        reticle.addBox(-0.0018f, 0.0725f, -0.060f, 0.0018f, 0.0760f, -0.059f, 1.0f)
        reticle.addBox(-0.0085f, 0.0736f, -0.060f, -0.0048f, 0.0749f, -0.059f, 1.0f)
        reticle.addBox(0.0048f, 0.0736f, -0.060f, 0.0085f, 0.0749f, -0.059f, 1.0f)

        // Grip, stock, vertical foregrip
        poly.addCylinder(0f, -0.042f, 0.032f, 0f, -0.142f, 0.068f, 0.018f, 0.020f, 10)
        poly.addBox(-0.024f, -0.042f, 0.165f, 0.024f, 0.034f, 0.345f, 3.5f)
        poly.addCylinder(0f, -0.024f, -0.320f, 0f, -0.105f, -0.305f, 0.014f, 0.015f, 10)

        // PMAG
        mag.addBox(-0.013f, -0.125f, -0.126f, 0.013f, -0.050f, -0.064f, 3.5f)
        mag.addBox(-0.013f, -0.190f, -0.142f, 0.013f, -0.120f, -0.078f, 3.5f)
        mag.addBox(-0.015f, -0.198f, -0.146f, 0.015f, -0.188f, -0.074f, 3.5f)

        buildGlovedHands(glove, sleeve, supportZ = -0.325f)

        return WeaponModelSet(
            metalMesh = metal.build(),
            polymerMesh = poly.build(),
            woodOrAccentMesh = accent.build(),
            magMesh = mag.build(),
            magRoundMeshes = buildWindowedRounds(-0.095f),
            gloveMesh = glove.build(),
            sleeveMesh = sleeve.build(),
            lensMesh = lens.build(),
            reticleMesh = reticle.build(),
            muzzleFlashMesh = buildMuzzleFlash(-0.76f, 1.0f)
        )
    }

    // --------------------------------------------------------------------------
    // 2. AK-105 TACTICAL (7.62x39 — Iconic AK Gas Tube, Wood Forend, Curved Mag)
    // --------------------------------------------------------------------------
    private fun buildAk105(): WeaponModelSet {
        val metal = MeshAccumulator()
        val poly = MeshAccumulator()
        val wood = MeshAccumulator()
        val mag = MeshAccumulator()
        val glove = MeshAccumulator()
        val sleeve = MeshAccumulator()
        val lens = MeshAccumulator()
        val reticle = MeshAccumulator()

        // Stamped steel AK receiver & ribbed dust cover
        metal.addBox(-0.022f, -0.038f, -0.17f, 0.022f, 0.034f, 0.115f, 3.5f)
        metal.addCylinder(0f, 0.030f, -0.15f, 0f, 0.030f, 0.11f, 0.020f, 0.019f, 10)
        // Right-side charging handle & safety lever
        metal.addCylinder(0.022f, 0.008f, -0.065f, 0.052f, 0.010f, -0.065f, 0.007f, 0.006f, 8)
        // Heavy barrel + signature upper gas tube + front sight post
        metal.addCylinder(0f, 0.004f, -0.17f, 0f, 0.004f, -0.60f, 0.012f, 0.011f, 12)
        metal.addCylinder(0f, 0.032f, -0.17f, 0f, 0.032f, -0.44f, 0.012f, 0.012f, 10)
        // Gas block & hooded front sight post
        metal.addBox(-0.010f, 0.006f, -0.46f, 0.010f, 0.056f, -0.42f, 4.0f)
        metal.addBox(-0.008f, 0.012f, -0.59f, 0.008f, 0.068f, -0.56f, 4.0f)
        // Booster muzzle brake
        metal.addCylinder(0f, 0.004f, -0.60f, 0f, 0.004f, -0.68f, 0.018f, 0.016f, 12)

        // Laminated wooden AK handguard & upper grip cover
        wood.addBox(-0.026f, -0.026f, -0.415f, 0.026f, 0.018f, -0.175f, 3.5f)
        wood.addCylinder(0f, 0.030f, -0.405f, 0f, 0.030f, -0.195f, 0.017f, 0.017f, 10)

        // Open-frame OKP-7 / Reflex optic on dovetail side mount
        metal.addBox(-0.027f, 0.005f, -0.095f, -0.020f, 0.052f, 0.015f, 4.0f)
        metal.addBox(-0.024f, 0.048f, -0.095f, 0.022f, 0.058f, 0.015f, 4.0f)
        metal.addBox(-0.024f, 0.056f, -0.085f, -0.018f, 0.094f, -0.045f, 4.0f)
        lens.addBox(-0.018f, 0.058f, -0.068f, 0.020f, 0.092f, -0.064f, 1.0f)
        // Bright emerald-green chevron reticle
        reticle.addBox(-0.0022f, 0.072f, -0.062f, 0.0022f, 0.0765f, -0.061f, 1.0f)
        reticle.addBox(-0.0085f, 0.068f, -0.062f, -0.0022f, 0.071f, -0.061f, 1.0f)
        reticle.addBox(0.0022f, 0.068f, -0.062f, 0.0085f, 0.071f, -0.061f, 1.0f)

        // Polymer AK pistol grip & folding triangle/polymer stock
        poly.addCylinder(0f, -0.038f, 0.036f, 0f, -0.138f, 0.074f, 0.017f, 0.019f, 10)
        poly.addBox(-0.020f, -0.046f, 0.115f, 0.020f, 0.026f, 0.34f, 3.5f)

        // Iconic steep-curved 7.62x39 banana magazine!
        mag.addBox(-0.014f, -0.115f, -0.155f, 0.014f, -0.038f, -0.088f, 3.5f)
        mag.addBox(-0.014f, -0.185f, -0.188f, 0.014f, -0.110f, -0.118f, 3.5f)
        mag.addBox(-0.015f, -0.242f, -0.232f, 0.015f, -0.180f, -0.156f, 3.5f)

        buildGlovedHands(glove, sleeve, supportZ = -0.310f)

        return WeaponModelSet(
            metalMesh = metal.build(),
            polymerMesh = poly.build(),
            woodOrAccentMesh = wood.build(),
            magMesh = mag.build(),
            magRoundMeshes = buildWindowedRounds(-0.125f),
            gloveMesh = glove.build(),
            sleeveMesh = sleeve.build(),
            lensMesh = lens.build(),
            reticleMesh = reticle.build(),
            muzzleFlashMesh = buildMuzzleFlash(-0.69f, 1.25f)
        )
    }

    // --------------------------------------------------------------------------
    // 3. M870 BREACHER (12-Gauge Tactical Pump Shotgun)
    // --------------------------------------------------------------------------
    private fun buildM870(): WeaponModelSet {
        val metal = MeshAccumulator()
        val poly = MeshAccumulator()
        val accent = MeshAccumulator()
        val mag = MeshAccumulator()
        val glove = MeshAccumulator()
        val sleeve = MeshAccumulator()
        val lens = MeshAccumulator()
        val reticle = MeshAccumulator()

        // Smooth rounded steel shotgun receiver
        metal.addBox(-0.023f, -0.036f, -0.145f, 0.023f, 0.038f, 0.105f, 3.5f)
        // Heavy 18.5" smoothbore 12ga barrel + full-length underbarrel magazine tube!
        metal.addCylinder(0f, 0.020f, -0.145f, 0f, 0.020f, -0.68f, 0.014f, 0.0135f, 12)
        metal.addCylinder(0f, -0.014f, -0.145f, 0f, -0.014f, -0.64f, 0.0135f, 0.0135f, 12)
        // Barrel clamp & breacher standoff choke
        metal.addBox(-0.017f, -0.028f, -0.58f, 0.017f, 0.034f, -0.55f, 4.0f)
        metal.addCylinder(0f, 0.020f, -0.68f, 0f, 0.020f, -0.73f, 0.017f, 0.018f, 12)
        // Side-saddle shell carrier on left receiver (4 red 12ga shells!)
        poly.addBox(-0.032f, -0.020f, -0.11f, -0.023f, 0.024f, 0.03f, 4.0f)
        for (si in 0..3) {
            val sz = -0.095f + si * 0.032f
            accent.addCylinder(-0.034f, -0.028f, sz, -0.034f, 0.032f, sz, 0.010f, 0.010f, 8)
        }

        // Ribbed tactical pump forend
        poly.addCylinder(0f, -0.014f, -0.24f, 0f, -0.014f, -0.45f, 0.024f, 0.024f, 12)
        for (ri in 0..5) {
            val rz = -0.26f - ri * 0.032f
            poly.addCylinder(0f, -0.014f, rz, 0f, -0.014f, rz - 0.012f, 0.0265f, 0.0265f, 12)
        }

        // Ghost-ring tritium iron sight + glowing front bead
        metal.addBox(-0.016f, 0.038f, -0.055f, -0.011f, 0.072f, -0.035f, 4.0f)
        metal.addBox(0.011f, 0.038f, -0.055f, 0.016f, 0.072f, -0.035f, 4.0f)
        metal.addBox(-0.016f, 0.068f, -0.055f, 0.016f, 0.074f, -0.035f, 4.0f)
        reticle.addBox(-0.0028f, 0.054f, -0.665f, 0.0028f, 0.062f, -0.655f, 1.0f)
        lens.addBox(-0.001f, 0.050f, -0.045f, 0.001f, 0.052f, -0.044f, 1.0f)

        // Pistol grip & tactical shotgun stock
        poly.addCylinder(0f, -0.034f, 0.038f, 0f, -0.135f, 0.085f, 0.018f, 0.020f, 10)
        poly.addBox(-0.021f, -0.048f, 0.105f, 0.021f, 0.028f, 0.34f, 3.5f)

        // Dummy shell loader piece for reload animation
        mag.addCylinder(0f, -0.045f, -0.05f, 0f, -0.045f, -0.11f, 0.011f, 0.011f, 8)

        buildGlovedHands(glove, sleeve, supportZ = -0.345f)

        return WeaponModelSet(
            metalMesh = metal.build(),
            polymerMesh = poly.build(),
            woodOrAccentMesh = accent.build(),
            magMesh = mag.build(),
            magRoundMeshes = Array(5) {
                val rAcc = MeshAccumulator()
                val sz = -0.095f + (it % 4) * 0.032f
                rAcc.addCylinder(-0.035f, 0.025f, sz, -0.035f, 0.034f, sz, 0.0105f, 0.0105f, 6)
                rAcc.build()
            },
            gloveMesh = glove.build(),
            sleeveMesh = sleeve.build(),
            lensMesh = lens.build(),
            reticleMesh = reticle.build(),
            muzzleFlashMesh = buildMuzzleFlash(-0.74f, 1.65f)
        )
    }
}
