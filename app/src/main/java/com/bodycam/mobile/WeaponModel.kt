package com.bodycam.mobile

import android.content.Context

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

    fun loadAll(context: Context): AllWeaponMeshes {
        val casing = MeshAccumulator()
        casing.addCylinder(0f, 0f, -0.022f, 0f, 0f, 0.022f, 0.0055f, 0.0048f, 8)
        return AllWeaponMeshes(
            mk18 = loadWeaponGlb(context, "models/weapon_mk18.glb"),
            ak105 = loadWeaponGlb(context, "models/weapon_ak105.glb"),
            m870 = loadWeaponGlb(context, "models/weapon_m870.glb"),
            casingMesh = casing.build()
        )
    }

    private fun loadWeaponGlb(context: Context, assetPath: String): WeaponModelSet {
        val m = GlbLoader.loadNamedMeshes(context, assetPath)
        fun req(key: String): MeshBuffer = m[key] ?: error("Missing submesh '$key' in $assetPath")
        return WeaponModelSet(
            metalMesh = req("metal"),
            polymerMesh = req("polymer"),
            woodOrAccentMesh = req("accent"),
            magMesh = req("mag"),
            magRoundMeshes = Array(5) { req("round_$it") },
            gloveMesh = req("glove"),
            sleeveMesh = req("sleeve"),
            lensMesh = req("lens"),
            reticleMesh = req("reticle"),
            muzzleFlashMesh = req("flash")
        )
    }
}
