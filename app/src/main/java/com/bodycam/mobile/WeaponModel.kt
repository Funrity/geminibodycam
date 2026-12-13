package com.bodycam.mobile

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class WeaponMeshes(
    val bodyMesh: MeshBuffer,      // металл: ствол, ресивер, рейлы, оптика
    val polymerMesh: MeshBuffer,   // полимер: цевьё, рукоять, приклад
    val magMesh: MeshBuffer,       // магазин (анимируется при перезарядке)
    val gloveMesh: MeshBuffer,     // тактические перчатки
    val sleeveMesh: MeshBuffer,    // рукава формы
    val lensMesh: MeshBuffer,      // линза тактического фонаря (эмиссия)
    val reticleMesh: MeshBuffer,
    val muzzleFlashMesh: MeshBuffer
)

/**
 * Карабин в стиле M4A1: round-handguard, верхний рейл с зубцами,
 * коллиматор, тактический фонарь/ИК-лазер, изогнутый STANAG-магазин.
 * Координаты: ствол направлен в -Z, ось канала ствола на y = 0.022.
 */
object RifleBuilder {

    const val BORE_Y = 0.022f

    fun addCarbine(
        metal: MeshAccumulator,
        poly: MeshAccumulator,
        mag: MeshAccumulator,
        lens: MeshAccumulator?,
        reticle: MeshAccumulator?
    ) {
        // --- ресиверы ---
        metal.addSolidBox(-0.0185f, -0.002f, -0.175f, 0.0185f, 0.046f, 0.095f, 5f)
        metal.addSolidBox(-0.0175f, -0.042f, -0.140f, 0.0175f, -0.002f, 0.070f, 5f)
        // пылезащитная крышка окна выброса и толкатель затвора
        metal.addSolidBox(0.0185f, 0.010f, -0.025f, 0.0215f, 0.036f, 0.058f, 5f)
        metal.addCylinder(0.0185f, 0.030f, 0.074f, 0.0275f, 0.030f, 0.074f, 0.0062f, 0.0062f, 8, 5f)
        // рукоятка заряжания
        metal.addSolidBox(-0.012f, 0.030f, 0.095f, 0.012f, 0.043f, 0.126f, 5f)
        metal.addSolidBox(-0.023f, 0.032f, 0.100f, -0.012f, 0.040f, 0.124f, 5f)
        metal.addSolidBox(0.012f, 0.032f, 0.100f, 0.023f, 0.040f, 0.124f, 5f)
        // шахта магазина
        metal.addPrism(0f, -0.020f, -0.052f, 0f, -0.062f, -0.052f, 0.027f, 0.046f, 0.032f, 0.054f, 0f, 0f, 1f, 5f)
        // штифты разборки
        metal.addCylinder(-0.0205f, -0.020f, -0.132f, 0.0205f, -0.020f, -0.132f, 0.0038f, 0.0038f, 8, 5f)
        metal.addCylinder(-0.0205f, -0.022f, 0.060f, 0.0205f, -0.022f, 0.060f, 0.0038f, 0.0038f, 8, 5f)
        // переводчик огня, защёлка затвора, кнопка магазина
        metal.addSolidBox(-0.027f, -0.020f, 0.014f, -0.0175f, -0.012f, 0.046f, 5f)
        metal.addSolidBox(-0.021f, -0.014f, -0.050f, -0.0175f, -0.004f, -0.022f, 5f)
        metal.addCylinder(0.0175f, -0.031f, -0.036f, 0.0245f, -0.031f, -0.036f, 0.0052f, 0.0052f, 8, 5f)
        // спусковая скоба и крючок
        metal.addSolidBox(-0.0025f, -0.0665f, -0.077f, 0.0025f, -0.0615f, 0.008f, 5f)
        metal.addSolidBox(-0.0025f, -0.0665f, -0.080f, 0.0025f, -0.040f, -0.075f, 5f)
        metal.addPrism(0f, -0.040f, -0.040f, 0f, -0.058f, -0.032f, 0.0045f, 0.007f, 0.0045f, 0.007f, 0f, 0f, 1f, 5f)

        // --- рейл с зубцами ---
        metal.addSolidBox(-0.0105f, 0.046f, -0.500f, 0.0105f, 0.0505f, 0.095f, 5f)
        for (i in 0 until 40) {
            val z0 = -0.495f + i * 0.0148f
            metal.addSolidBox(-0.0114f, 0.0505f, z0, 0.0114f, 0.0524f, z0 + 0.0075f, 5f)
        }
        // откидные механические прицелы
        metal.addSolidBox(-0.007f, 0.0524f, 0.060f, 0.007f, 0.066f, 0.069f, 5f)
        metal.addSolidBox(-0.0045f, 0.0524f, -0.4725f, 0.0045f, 0.0585f, -0.4635f, 5f)

        // --- ствол, газоблок, мушка, пламегаситель ---
        metal.addCylinder(0f, BORE_Y, -0.700f, 0f, BORE_Y, -0.150f, 0.0075f, 0.0075f, 12, 5f)
        metal.addCylinder(0f, BORE_Y, -0.575f, 0f, BORE_Y, -0.536f, 0.0120f, 0.0120f, 14, 5f)
        metal.addSolidBox(-0.0016f, 0.032f, -0.566f, 0.0016f, 0.068f, -0.560f, 5f)
        metal.addSolidBox(-0.0050f, 0.030f, -0.572f, 0.0050f, 0.040f, -0.538f, 5f)
        metal.addSolidBox(-0.0060f, 0.056f, -0.568f, -0.0040f, 0.068f, -0.558f, 5f)
        metal.addSolidBox(0.0040f, 0.056f, -0.568f, 0.0060f, 0.068f, -0.558f, 5f)
        var z = -0.664f
        for (i in 0 until 3) {
            val len = if (i == 2) 0.026f else 0.017f
            metal.addCylinder(0f, BORE_Y, z, 0f, BORE_Y, z - len, 0.0108f, 0.0108f, 14, 5f)
            z -= len
            if (i < 2) {
                metal.addCylinder(0f, BORE_Y, z, 0f, BORE_Y, z - 0.008f, 0.0082f, 0.0082f, 14, 5f)
                z -= 0.008f
            }
        }
        // концевое кольцо цевья
        metal.addCylinder(0f, 0.020f, -0.506f, 0f, 0.020f, -0.496f, 0.0222f, 0.0222f, 16, 5f)
        metal.addCylinder(0f, 0.020f, -0.158f, 0f, 0.020f, -0.140f, 0.0252f, 0.0252f, 16, 5f)

        // --- коллиматор ---
        metal.addCylinder(0f, 0.075f, -0.135f, 0f, 0.075f, -0.045f, 0.0185f, 0.0185f, 18, 5f)
        metal.addCylinder(0f, 0.075f, -0.150f, 0f, 0.075f, -0.134f, 0.0212f, 0.0198f, 18, 5f)
        metal.addCylinder(0f, 0.075f, -0.046f, 0f, 0.075f, -0.040f, 0.0172f, 0.0172f, 18, 5f)
        metal.addSolidBox(-0.016f, 0.046f, -0.118f, 0.016f, 0.060f, -0.052f, 5f)
        metal.addCylinder(0.0185f, 0.083f, -0.095f, 0.0235f, 0.083f, -0.095f, 0.0045f, 0.0045f, 8, 5f)
        metal.addCylinder(0f, 0.095f, -0.095f, 0f, 0.0975f, -0.095f, 0.0045f, 0.0045f, 8, 5f)
        reticle?.addSolidBox(-0.0022f, 0.0728f, -0.0412f, 0.0022f, 0.0772f, -0.0388f, 1f)

        // --- фонарь справа и ИК-лазер слева ---
        metal.addSolidBox(0.016f, 0.004f, -0.445f, 0.027f, 0.022f, -0.395f, 5f)
        metal.addCylinder(0.0335f, 0.014f, -0.470f, 0.0335f, 0.014f, -0.340f, 0.0125f, 0.0125f, 14, 5f)
        metal.addCylinder(0.0335f, 0.014f, -0.492f, 0.0335f, 0.014f, -0.470f, 0.0158f, 0.0125f, 14, 5f)
        lens?.addCylinder(0.0335f, 0.014f, -0.4935f, 0.0335f, 0.014f, -0.4915f, 0.0118f, 0.0118f, 14, 5f)
        metal.addSolidBox(-0.043f, 0.006f, -0.430f, -0.0185f, 0.030f, -0.355f, 5f)
        metal.addCylinder(-0.0345f, 0.018f, -0.442f, -0.0345f, 0.018f, -0.430f, 0.0060f, 0.0060f, 10, 5f)
        metal.addCylinder(-0.0285f, 0.018f, -0.442f, -0.0285f, 0.018f, -0.430f, 0.0060f, 0.0060f, 10, 5f)

        // --- буферная трубка ---
        metal.addCylinder(0f, 0.012f, 0.066f, 0f, 0.012f, 0.082f, 0.0165f, 0.0165f, 14, 5f)
        metal.addCylinder(0f, 0.012f, 0.070f, 0f, 0.012f, 0.272f, 0.0128f, 0.0128f, 14, 5f)

        // --- полимер ---
        poly.addCylinder(0f, 0.020f, -0.500f, 0f, 0.020f, -0.145f, 0.0208f, 0.0208f, 16, 4f)
        for (i in 0 until 9) {
            val zr = -0.480f + i * 0.0365f
            poly.addCylinder(0f, 0.020f, zr, 0f, 0.020f, zr + 0.0055f, 0.0228f, 0.0228f, 16, 4f)
        }
        // пистолетная рукоять с наклоном
        poly.addPrism(0f, -0.036f, 0.046f, 0f, -0.132f, 0.086f, 0.031f, 0.040f, 0.035f, 0.046f, 0f, 0f, 1f, 4f)
        poly.addSolidBox(-0.018f, -0.140f, 0.060f, 0.018f, -0.130f, 0.112f, 4f)
        poly.addSolidBox(-0.016f, -0.050f, 0.062f, 0.016f, -0.038f, 0.088f, 4f)
        // выдвижной приклад
        poly.addPrism(0f, 0.014f, 0.150f, 0f, 0.000f, 0.300f, 0.037f, 0.054f, 0.042f, 0.094f, 0f, 1f, 0f, 4f)
        poly.addPrism(0f, 0.000f, 0.300f, 0f, -0.002f, 0.314f, 0.043f, 0.096f, 0.043f, 0.096f, 0f, 1f, 0f, 4f)
        poly.addSolidBox(-0.012f, 0.018f, 0.150f, 0.012f, 0.026f, 0.262f, 4f)

        // --- магазин ---
        val py = floatArrayOf(-0.045f, -0.090f, -0.135f, -0.176f)
        val pz = floatArrayOf(-0.052f, -0.056f, -0.067f, -0.085f)
        for (i in 0 until 3) {
            mag.addPrism(0f, py[i] + 0.003f, pz[i], 0f, py[i + 1] - 0.003f, pz[i + 1], 0.0235f, 0.037f, 0.0235f, 0.037f, 0f, 0f, 1f, 5f)
        }
        mag.addPrism(0f, -0.176f, -0.085f, 0f, -0.186f, -0.089f, 0.026f, 0.041f, 0.026f, 0.041f, 0f, 0f, 1f, 5f)
        mag.addSolidBox(-0.0125f, -0.060f, -0.072f, 0.0125f, -0.052f, -0.034f, 5f)
    }

    /** Многолепестковая вспышка на дульном срезе, лицом к камере. */
    fun addMuzzleFlash(acc: MeshAccumulator) {
        val zf = -0.742f
        acc.addCylinder(0f, BORE_Y, zf, 0f, BORE_Y, zf - 0.26f, 0.017f, 0.0f, 10, 1f)
        acc.addEllipsoid(0f, BORE_Y, zf - 0.02f, 0.026f, 0.026f, 0.040f, 10, 6, 1f)
        for (i in 0 until 8) {
            val ang = (2.0 * PI * i / 8).toFloat() + 0.2f
            val len = if (i % 2 == 0) 0.115f else 0.080f
            acc.addPrism(
                0f, BORE_Y, zf - 0.010f,
                cos(ang) * len, BORE_Y + sin(ang) * len, zf - 0.070f - len * 0.4f,
                0.012f, 0.010f, 0.002f, 0.002f,
                0f, 0f, 1f, 1f
            )
        }
    }
}

object WeaponModel {

    fun build(): WeaponMeshes {
        val metal = MeshAccumulator()
        val poly = MeshAccumulator()
        val mag = MeshAccumulator()
        val lens = MeshAccumulator()
        val reticle = MeshAccumulator()
        val flash = MeshAccumulator()
        val gloves = MeshAccumulator()
        val sleeves = MeshAccumulator()

        RifleBuilder.addCarbine(metal, poly, mag, lens, reticle)
        RifleBuilder.addMuzzleFlash(flash)
        addHands(gloves, sleeves)

        return WeaponMeshes(
            bodyMesh = metal.build(),
            polymerMesh = poly.build(),
            magMesh = mag.build(),
            gloveMesh = gloves.build(),
            sleeveMesh = sleeves.build(),
            lensMesh = lens.build(),
            reticleMesh = reticle.build(),
            muzzleFlashMesh = flash.build()
        )
    }

    private fun finger(
        g: MeshAccumulator,
        pts: Array<FloatArray>,
        r: Float
    ) {
        for (i in 0 until pts.size - 1) {
            val a = pts[i]; val b = pts[i + 1]
            g.addCylinder(a[0], a[1], a[2], b[0], b[1], b[2], r, r * 0.92f, 8, 5f)
            g.addEllipsoid(b[0], b[1], b[2], r * 0.96f, r * 0.96f, r * 0.96f, 8, 5, 5f)
        }
    }

    private fun addHands(g: MeshAccumulator, s: MeshAccumulator) {
        // ---------- левая (поддерживающая) рука: C-хват под цевьём ----------
        g.addEllipsoid(-0.022f, -0.012f, -0.300f, 0.027f, 0.030f, 0.046f, 12, 8, 5f)
        g.addEllipsoid(-0.030f, 0.004f, -0.300f, 0.020f, 0.026f, 0.042f, 12, 8, 5f)
        val rr = 0.0295f
        val angs = floatArrayOf(200f, 240f, 270f, 310f, 350f)
        for (k in 0 until 4) {
            val zc = -0.272f - k * 0.0215f
            val len = 1f - 0.07f * k
            val pts = Array(angs.size) { i ->
                val th = Math.toRadians(angs[i].toDouble()).toFloat()
                floatArrayOf(rr * cos(th) * len, 0.020f + rr * sin(th) * len, zc)
            }
            finger(g, pts, 0.0090f)
        }
        // большой палец вдоль левой стороны цевья
        finger(
            g,
            arrayOf(floatArrayOf(-0.030f, 0.012f, -0.262f), floatArrayOf(-0.029f, 0.026f, -0.315f), floatArrayOf(-0.027f, 0.030f, -0.372f)),
            0.0105f
        )
        // манжета перчатки и рукав
        g.addCylinder(-0.050f, -0.040f, -0.215f, -0.026f, -0.016f, -0.275f, 0.036f, 0.032f, 12, 4f)
        s.addCylinder(-0.285f, -0.200f, 0.190f, -0.050f, -0.040f, -0.215f, 0.056f, 0.038f, 14, 3f)
        s.addEllipsoid(-0.285f, -0.200f, 0.190f, 0.056f, 0.056f, 0.056f, 12, 8, 3f)

        // ---------- правая рука на пистолетной рукояти ----------
        g.addEllipsoid(0.024f, -0.082f, 0.094f, 0.027f, 0.042f, 0.030f, 12, 8, 5f)
        for (k in 0 until 3) {
            val y = -0.062f - k * 0.0215f
            finger(
                g,
                arrayOf(
                    floatArrayOf(0.022f, y, 0.082f),
                    floatArrayOf(0.022f, y, 0.046f),
                    floatArrayOf(0.006f, y, 0.036f),
                    floatArrayOf(-0.006f, y, 0.042f)
                ),
                0.0092f
            )
        }
        // указательный вдоль скобы, большой палец слева
        finger(g, arrayOf(floatArrayOf(0.022f, -0.040f, 0.078f), floatArrayOf(0.021f, -0.036f, 0.020f), floatArrayOf(0.014f, -0.052f, -0.040f)), 0.0088f)
        finger(g, arrayOf(floatArrayOf(0.004f, -0.058f, 0.104f), floatArrayOf(-0.026f, -0.040f, 0.074f), floatArrayOf(-0.028f, -0.026f, 0.040f)), 0.0100f)
        g.addCylinder(0.034f, -0.100f, 0.140f, 0.030f, -0.090f, 0.115f, 0.034f, 0.033f, 12, 4f)
        s.addCylinder(0.230f, -0.250f, 0.460f, 0.034f, -0.100f, 0.140f, 0.056f, 0.036f, 14, 3f)
        s.addEllipsoid(0.230f, -0.250f, 0.460f, 0.056f, 0.056f, 0.056f, 12, 8, 3f)
    }
}
