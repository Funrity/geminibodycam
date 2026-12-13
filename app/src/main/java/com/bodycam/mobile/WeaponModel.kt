package com.bodycam.mobile

data class WeaponMeshes(
    val bodyMesh: MeshBuffer,
    val reticleMesh: MeshBuffer,
    val muzzleFlashMesh: MeshBuffer
)

object WeaponModel {

    fun build(): WeaponMeshes {
        val body = MeshAccumulator()
        val reticle = MeshAccumulator()
        val flash = MeshAccumulator()

        body.addBox(-0.024f, -0.042f, -0.16f, 0.024f, 0.036f, 0.12f, 4.0f)
        body.addBox(-0.015f, 0.036f, -0.44f, 0.015f, 0.048f, 0.10f, 5.0f)
        body.addBox(-0.028f, -0.028f, -0.46f, 0.028f, 0.036f, -0.16f, 4.5f)
        body.addBox(-0.012f, -0.008f, -0.58f, 0.012f, 0.016f, -0.46f, 5.0f)
        body.addBox(-0.020f, -0.016f, -0.74f, 0.020f, 0.024f, -0.58f, 4.0f)

        body.addBox(-0.014f, -0.175f, -0.12f, 0.014f, -0.042f, -0.04f, 4.0f)
        body.addBox(-0.015f, -0.145f, 0.02f, 0.015f, -0.040f, 0.085f, 4.0f)
        body.addBox(-0.020f, -0.040f, 0.12f, 0.020f, 0.028f, 0.34f, 4.0f)

        body.addBox(0.028f, -0.012f, -0.42f, 0.052f, 0.018f, -0.28f, 5.0f)
        body.addBox(-0.046f, 0.002f, -0.43f, -0.028f, 0.028f, -0.32f, 5.0f)

        body.addBox(-0.024f, 0.048f, -0.12f, -0.018f, 0.095f, -0.02f, 5.0f)
        body.addBox(0.018f, 0.048f, -0.12f, 0.024f, 0.095f, -0.02f, 5.0f)
        body.addBox(-0.024f, 0.089f, -0.12f, 0.024f, 0.095f, -0.02f, 5.0f)

        body.addBox(-0.042f, -0.068f, -0.37f, 0.036f, -0.020f, -0.26f, 3.0f)
        body.addBox(-0.115f, -0.145f, -0.26f, -0.035f, -0.060f, 0.08f, 3.0f)

        reticle.addBox(-0.0022f, 0.068f, -0.07f, 0.0022f, 0.0725f, -0.068f, 1.0f)

        flash.addBox(-0.085f, -0.014f, -0.84f, 0.085f, 0.014f, -0.75f, 1.0f)
        flash.addBox(-0.014f, -0.085f, -0.84f, 0.014f, 0.085f, -0.75f, 1.0f)
        flash.addBox(-0.026f, -0.026f, -0.96f, 0.026f, 0.026f, -0.75f, 1.0f)

        return WeaponMeshes(
            bodyMesh = body.build(),
            reticleMesh = reticle.build(),
            muzzleFlashMesh = flash.build()
        )
    }
}
