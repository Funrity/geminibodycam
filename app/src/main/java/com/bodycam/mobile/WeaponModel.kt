package com.bodycam.mobile

data class WeaponMeshes(
    val metalMesh: MeshBuffer,
    val polymerMesh: MeshBuffer,
    val magMesh: MeshBuffer,
    val magRoundMeshes: Array<MeshBuffer>, // 5 visual fill tiers of brass 5.56 rounds inside windowed PMAG
    val gloveMesh: MeshBuffer,
    val sleeveMesh: MeshBuffer,
    val lensMesh: MeshBuffer,
    val reticleMesh: MeshBuffer,
    val muzzleFlashMesh: MeshBuffer,
    val casingMesh: MeshBuffer
)

object WeaponModel {

    fun build(): WeaponMeshes {
        val metal = MeshAccumulator()
        val poly = MeshAccumulator()
        val mag = MeshAccumulator()
        val glove = MeshAccumulator()
        val sleeve = MeshAccumulator()
        val lens = MeshAccumulator()
        val reticle = MeshAccumulator()
        val flash = MeshAccumulator()
        val casing = MeshAccumulator()

        // --- RECEIVER & BUFFER TUBE (Brushed Gunmetal) ---
        metal.addBox(-0.022f, -0.008f, -0.155f, 0.022f, 0.036f, 0.105f, 4.5f)
        metal.addBox(-0.020f, -0.044f, -0.145f, 0.020f, -0.006f, 0.095f, 4.5f)
        metal.addBox(-0.023f, -0.060f, -0.140f, 0.023f, -0.014f, -0.055f, 4.5f)
        metal.addBox(0.021f, 0.002f, -0.075f, 0.027f, 0.022f, 0.015f, 5.0f)
        metal.addCylinder(0.022f, 0.008f, 0.028f, 0.028f, 0.008f, 0.058f, 0.009f, 0.007f, 8)
        metal.addBox(-0.026f, 0.024f, 0.098f, 0.026f, 0.034f, 0.122f, 5.0f)
        metal.addCylinder(0f, 0.012f, 0.102f, 0f, 0.012f, 0.31f, 0.018f, 0.018f, 12)

        // --- RIS II HANDGUARD & BARREL + SUPPRESSOR ---
        metal.addBox(-0.025f, -0.024f, -0.445f, 0.025f, 0.034f, -0.155f, 4.5f)
        metal.addBox(-0.012f, 0.035f, -0.440f, 0.012f, 0.044f, 0.095f, 6.0f)
        for (i in 0 until 14) {
            val zt = -0.43f + i * 0.036f
            metal.addBox(-0.013f, 0.043f, zt, 0.013f, 0.048f, zt + 0.016f, 6.0f)
        }
        metal.addCylinder(0f, 0.009f, -0.155f, 0f, 0.009f, -0.565f, 0.011f, 0.010f, 12)
        metal.addCylinder(0f, 0.009f, -0.555f, 0f, 0.009f, -0.585f, 0.016f, 0.018f, 12)
        metal.addCylinder(0f, 0.009f, -0.585f, 0f, 0.009f, -0.755f, 0.021f, 0.020f, 14)
        for (k in 0..3) {
            val zr = -0.61f - k * 0.038f
            metal.addCylinder(0f, 0.009f, zr, 0f, 0.009f, zr - 0.010f, 0.0228f, 0.0228f, 14)
        }

        // --- TACTICAL ATTACHMENTS ---
        poly.addBox(0.016f, 0.018f, -0.425f, 0.052f, 0.048f, -0.305f, 5.0f)
        metal.addCylinder(0.038f, 0.033f, -0.425f, 0.038f, 0.033f, -0.442f, 0.008f, 0.008f, 10)
        metal.addCylinder(-0.038f, 0.008f, -0.295f, -0.038f, 0.008f, -0.455f, 0.012f, 0.014f, 12)
        metal.addCylinder(-0.038f, 0.008f, -0.455f, -0.038f, 0.008f, -0.478f, 0.017f, 0.018f, 12)

        // --- EOTECH HOLOGRAPHIC SIGHT ---
        metal.addBox(-0.020f, 0.044f, -0.115f, 0.020f, 0.056f, -0.005f, 5.0f)
        metal.addBox(-0.025f, 0.054f, -0.105f, -0.019f, 0.098f, -0.015f, 5.0f)
        metal.addBox(0.019f, 0.054f, -0.105f, 0.025f, 0.098f, -0.015f, 5.0f)
        metal.addBox(-0.025f, 0.092f, -0.105f, 0.025f, 0.098f, -0.015f, 5.0f)
        poly.addBox(-0.021f, 0.052f, -0.148f, 0.021f, 0.080f, -0.105f, 5.0f)
        lens.addBox(-0.018f, 0.058f, -0.062f, 0.018f, 0.090f, -0.058f, 1.0f)

        reticle.addBox(-0.0018f, 0.0725f, -0.060f, 0.0018f, 0.0760f, -0.059f, 1.0f)
        reticle.addBox(-0.0085f, 0.0736f, -0.060f, -0.0048f, 0.0749f, -0.059f, 1.0f)
        reticle.addBox(0.0048f, 0.0736f, -0.060f, 0.0085f, 0.0749f, -0.059f, 1.0f)
        reticle.addBox(-0.0007f, 0.0790f, -0.060f, 0.0007f, 0.0825f, -0.059f, 1.0f)
        reticle.addBox(-0.0007f, 0.0660f, -0.060f, 0.0007f, 0.0695f, -0.059f, 1.0f)

        // --- POLYMER FURNITURE ---
        poly.addCylinder(0f, -0.042f, 0.032f, 0f, -0.142f, 0.068f, 0.018f, 0.020f, 10)
        metal.addBox(-0.008f, -0.072f, -0.048f, 0.008f, -0.065f, 0.022f, 5.0f)
        poly.addBox(-0.024f, -0.042f, 0.165f, 0.024f, 0.034f, 0.345f, 4.0f)
        poly.addCylinder(-0.024f, -0.002f, 0.175f, -0.024f, -0.002f, 0.340f, 0.014f, 0.014f, 8)
        poly.addCylinder(0.024f, -0.002f, 0.175f, 0.024f, -0.002f, 0.340f, 0.014f, 0.014f, 8)
        poly.addCylinder(0f, -0.024f, -0.320f, 0f, -0.105f, -0.305f, 0.014f, 0.015f, 10)

        // --- WINDOWED 30-ROUND PMAG (separate mesh so it physically drops during reload) ---
        mag.addBox(-0.013f, -0.125f, -0.126f, 0.013f, -0.050f, -0.064f, 4.5f)
        mag.addBox(-0.013f, -0.190f, -0.142f, 0.013f, -0.120f, -0.078f, 4.5f)
        mag.addBox(-0.015f, -0.198f, -0.146f, 0.015f, -0.188f, -0.074f, 4.5f)

        // 5 Visual Brass Cartridge Window Tiers on left side of PMAG (visible during Mag Check!)
        val roundMeshes = Array(5) { tier ->
            val rAcc = MeshAccumulator()
            val yTop = -0.072f - tier * 0.020f
            val yBot = yTop - 0.014f
            val zOff = -0.095f - tier * 0.004f
            // Shiny brass cartridge visible on left & right mag witness windows
            rAcc.addCylinder(-0.0155f, (yTop + yBot) * 0.5f, zOff - 0.018f, -0.0155f, (yTop + yBot) * 0.5f, zOff + 0.018f, 0.0045f, 0.0045f, 6)
            rAcc.addCylinder(0.0155f, (yTop + yBot) * 0.5f, zOff - 0.018f, 0.0155f, (yTop + yBot) * 0.5f, zOff + 0.018f, 0.0045f, 0.0045f, 6)
            rAcc.build()
        }

        // --- GLOVED HANDS & SLEEVES ---
        glove.addEllipsoid(-0.024f, -0.042f, -0.325f, 0.034f, 0.026f, 0.046f, 6, 10)
        glove.addCylinder(-0.034f, -0.018f, -0.305f, -0.020f, 0.036f, -0.345f, 0.012f, 0.010f, 8)
        for (fi in 0..3) {
            val fz = -0.300f - fi * 0.019f
            glove.addCylinder(-0.010f, -0.052f, fz, 0.026f, -0.040f, fz - 0.004f, 0.009f, 0.008f, 6)
            glove.addCylinder(0.026f, -0.040f, fz - 0.004f, 0.030f, -0.016f, fz - 0.006f, 0.008f, 0.007f, 6)
        }
        glove.addCylinder(-0.036f, -0.056f, -0.285f, -0.056f, -0.082f, -0.215f, 0.028f, 0.032f, 10)
        sleeve.addCylinder(-0.056f, -0.082f, -0.215f, -0.125f, -0.165f, 0.085f, 0.038f, 0.052f, 12)
        glove.addEllipsoid(0.008f, -0.088f, 0.052f, 0.030f, 0.036f, 0.034f, 6, 8)
        sleeve.addCylinder(0.018f, -0.105f, 0.075f, 0.068f, -0.165f, 0.255f, 0.036f, 0.048f, 10)

        // --- MUZZLE FLASH & BRASS CASING ---
        flash.addCylinder(0f, 0.009f, -0.76f, 0f, 0.009f, -0.96f, 0.032f, 0.004f, 8)
        flash.addCylinder(-0.08f, 0.009f, -0.78f, 0.08f, 0.009f, -0.78f, 0.012f, 0.012f, 6)
        flash.addCylinder(0f, -0.071f, -0.78f, 0f, 0.089f, -0.78f, 0.012f, 0.012f, 6)

        casing.addCylinder(0f, 0f, -0.022f, 0f, 0f, 0.022f, 0.0055f, 0.0048f, 8)

        return WeaponMeshes(
            metalMesh = metal.build(),
            polymerMesh = poly.build(),
            magMesh = mag.build(),
            magRoundMeshes = roundMeshes,
            gloveMesh = glove.build(),
            sleeveMesh = sleeve.build(),
            lensMesh = lens.build(),
            reticleMesh = reticle.build(),
            muzzleFlashMesh = flash.build(),
            casingMesh = casing.build()
        )
    }
}
