package com.bodycam.mobile

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

object GunSynth {
    const val SR = 22050

    data class Profile(
        val boomHz: Float,
        val boomDrop: Float,
        val boomDecay: Float,
        val bodyHz: Float,
        val blastDecay: Float,
        val crackAmt: Float,
        val actionAmt: Float,
        val rumble: Float
    )

    val RIFLE_556 = Profile(
        boomHz = 148f, boomDrop = 16f, boomDecay = 22f,
        bodyHz = 360f, blastDecay = 36f, crackAmt = 1.25f,
        actionAmt = 0.42f, rumble = 0.65f
    )

    val RIFLE_762 = Profile(
        boomHz = 112f, boomDrop = 13f, boomDecay = 16f,
        bodyHz = 270f, blastDecay = 28f, crackAmt = 1.05f,
        actionAmt = 0.35f, rumble = 0.85f
    )

    fun playerShot(profile: Profile, seedOffset: Int): FloatArray {
        val rnd = Random(101 + seedOffset * 37)
        val len = (SR * 0.56f).toInt()
        val out = FloatArray(len)
        var lp = 0f
        var hp = 0f
        var prevN = 0f

        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val n = rnd.nextFloat() * 2f - 1f
            hp = n - prevN + hp * 0.72f
            prevN = n

            // 1. Supersonic muzzle crack transient
            val crack = hp * exp(-t * 68f) * profile.crackAmt
            // 2. Gas expansion blast
            val blast = n * exp(-t * profile.blastDecay) * 0.92f
            // 3. Chest-punching chamber boom with pitch drop
            val f = profile.boomHz * exp(-t * profile.boomDrop) + 38f
            val boom = sin(2.0 * Math.PI * f * t).toFloat() * exp(-t * profile.boomDecay) * 0.95f
            // 4. Mechanical bolt carrier cycle click at t ~ 0.032s
            val action = if (t in 0.028f..0.075f) {
                val dt = t - 0.028f
                (sin(2.0 * Math.PI * 1850.0 * dt).toFloat() * 0.4f + hp * 0.6f) * exp(-dt * 75f) * profile.actionAmt
            } else 0f
            // 5. Concrete warehouse early reflections & reverb tail
            lp = lp * 0.80f + n * 0.20f
            val tail = lp * exp(-t * 5.8f) * profile.rumble

            out[i] = micSaturate(crack + blast + boom + action + tail)
        }
        return fadeTail(out)
    }

    fun enemyShot(profile: Profile, distant: Boolean, seedOffset: Int): FloatArray {
        val rnd = Random(307 + seedOffset * 53 + if (distant) 900 else 0)
        val len = (SR * 0.44f).toInt()
        val out = FloatArray(len)
        var lp = 0f
        val lpCoeff = if (distant) 0.88f else 0.76f

        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val n = rnd.nextFloat() * 2f - 1f
            lp = lp * lpCoeff + n * (1f - lpCoeff)
            val snap = (if (distant) lp else n) * exp(-t * 42f) * 0.95f
            val f = profile.boomHz * exp(-t * 12f) + 42f
            val boom = sin(2.0 * Math.PI * f * t).toFloat() * exp(-t * 18f) * 0.75f
            val tail = lp * exp(-t * 6.5f) * 0.65f
            out[i] = micSaturate(snap + boom + tail)
        }
        return fadeTail(out)
    }

    fun casing(seedOffset: Int): FloatArray {
        val rnd = Random(509 + seedOffset * 19)
        val len = (SR * 0.14f).toInt()
        val out = FloatArray(len)
        val f1 = 4200f + rnd.nextFloat() * 800f
        val f2 = 6700f + rnd.nextFloat() * 1100f
        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val ring = (sin(2.0 * Math.PI * f1 * t) * 0.6 + sin(2.0 * Math.PI * f2 * t) * 0.4).toFloat()
            val env = exp(-t * 42f) + (if (t > 0.055f) exp(-(t - 0.055f) * 58f) * 0.45f else 0f)
            out[i] = ring * env * 0.36f
        }
        return fadeTail(out)
    }

    fun footstep(seedOffset: Int): FloatArray {
        val rnd = Random(701 + seedOffset * 23)
        val len = (SR * 0.12f).toInt()
        val out = FloatArray(len)
        var lp = 0f
        val thudHz = 72f + rnd.nextFloat() * 18f
        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val n = rnd.nextFloat() * 2f - 1f
            lp = lp * 0.83f + n * 0.17f
            val thud = sin(2.0 * Math.PI * thudHz * t).toFloat() * exp(-t * 36f) * 0.62f
            val grit = lp * exp(-t * 25f) * 0.72f
            out[i] = thud + grit
        }
        return fadeTail(out)
    }

    fun hitFlesh(headshot: Boolean): FloatArray {
        val rnd = Random(if (headshot) 919 else 827)
        val len = (SR * (if (headshot) 0.17f else 0.12f)).toInt()
        val out = FloatArray(len)
        var lp = 0f
        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val n = rnd.nextFloat() * 2f - 1f
            lp = lp * 0.72f + n * 0.28f
            val wet = lp * exp(-t * 28f) * 0.85f
            val thump = sin(2.0 * Math.PI * (if (headshot) 260.0 else 145.0) * t).toFloat() * exp(-t * 42f) * 0.65f
            val crunch = if (headshot) (n * exp(-t * 52f) * 0.95f) else 0f
            out[i] = micSaturate(wet + thump + crunch)
        }
        return fadeTail(out)
    }

    fun bodyThud(): FloatArray {
        val rnd = Random(1103)
        val len = (SR * 0.22f).toInt()
        val out = FloatArray(len)
        var lp = 0f
        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val n = rnd.nextFloat() * 2f - 1f
            lp = lp * 0.90f + n * 0.10f
            val sub = sin(2.0 * Math.PI * (62.0 * exp(-t * 9.0) + 28.0) * t).toFloat() * exp(-t * 18f) * 0.95f
            val gear = lp * exp(-t * 22f) * 0.55f
            out[i] = micSaturate(sub + gear)
        }
        return fadeTail(out)
    }

    fun rifleClatter(): FloatArray {
        val rnd = Random(1217)
        val len = (SR * 0.20f).toInt()
        val out = FloatArray(len)
        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val n = rnd.nextFloat() * 2f - 1f
            val metal = (sin(2.0 * Math.PI * 1420.0 * t) + sin(2.0 * Math.PI * 2380.0 * t) * 0.6).toFloat()
            val env = exp(-t * 34f) + (if (t > 0.075f) exp(-(t - 0.075f) * 44f) * 0.5f else 0f)
            out[i] = (metal * 0.35f + n * 0.45f) * env * 0.55f
        }
        return fadeTail(out)
    }

    fun wallImpact(seedOffset: Int): FloatArray {
        val rnd = Random(1301 + seedOffset * 17)
        val len = (SR * 0.14f).toInt()
        val out = FloatArray(len)
        var lp = 0f
        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val n = rnd.nextFloat() * 2f - 1f
            lp = lp * 0.78f + n * 0.22f
            val chip = n * exp(-t * 65f) * 0.75f
            val concrete = lp * exp(-t * 24f) * 0.65f
            out[i] = chip + concrete
        }
        return fadeTail(out)
    }

    fun ricochet(seedOffset: Int): FloatArray {
        val rnd = Random(1409 + seedOffset * 29)
        val len = (SR * 0.26f).toInt()
        val out = FloatArray(len)
        val fStart = 2800f + rnd.nextFloat() * 900f
        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val f = fStart * exp(-t * 5.5f) + 650f
            out[i] = sin(2.0 * Math.PI * f * t).toFloat() * exp(-t * 14f) * 0.38f
        }
        return fadeTail(out)
    }

    fun whiz(seedOffset: Int): FloatArray {
        val rnd = Random(1511 + seedOffset * 31)
        val len = (SR * 0.16f).toInt()
        val out = FloatArray(len)
        var lp = 0f
        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val n = rnd.nextFloat() * 2f - 1f
            lp = lp * 0.70f + n * 0.30f
            val env = sin(Math.PI * (i.toDouble() / len)).toFloat()
            val doppler = sin(2.0 * Math.PI * (1600f - t * 6500f).coerceAtLeast(320f) * t).toFloat() * 0.32f
            out[i] = (lp * 0.55f + doppler) * env * 0.65f
        }
        return fadeTail(out)
    }

    fun playerHurt(): FloatArray {
        val rnd = Random(1619)
        val len = (SR * 0.22f).toInt()
        val out = FloatArray(len)
        var lp = 0f
        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val n = rnd.nextFloat() * 2f - 1f
            lp = lp * 0.85f + n * 0.15f
            val punch = sin(2.0 * Math.PI * 95.0 * t).toFloat() * exp(-t * 22f) * 0.95f
            out[i] = micSaturate(punch + lp * exp(-t * 18f) * 0.75f)
        }
        return fadeTail(out)
    }

    fun reload(): FloatArray {
        val rnd = Random(1721)
        val len = (SR * 0.62f).toInt()
        val out = FloatArray(len)
        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val n = rnd.nextFloat() * 2f - 1f
            val magOut = if (t < 0.08f) n * exp(-t * 58f) * 0.55f else 0f
            val magIn = if (t in 0.24f..0.34f) {
                val dt = t - 0.24f
                (n * 0.5f + sin(2.0 * Math.PI * 820.0 * dt).toFloat() * 0.3f) * exp(-dt * 50f) * 0.65f
            } else 0f
            val bolt = if (t in 0.42f..0.56f) {
                val dt = t - 0.42f
                (n * 0.55f + sin(2.0 * Math.PI * 1550.0 * dt).toFloat() * 0.35f) * exp(-dt * 42f) * 0.72f
            } else 0f
            out[i] = magOut + magIn + bolt
        }
        return fadeTail(out)
    }

    fun dryClick(): FloatArray {
        val rnd = Random(1823)
        val len = (SR * 0.05f).toInt()
        val out = FloatArray(len)
        for (i in 0 until len) {
            val t = i / SR.toFloat()
            out[i] = (rnd.nextFloat() * 2f - 1f) * exp(-t * 115f) * 0.65f
        }
        return fadeTail(out)
    }

    private fun micSaturate(x: Float): Float = (x / (1.0f + abs(x) * 0.72f)).coerceIn(-1.2f, 1.2f)

    private fun fadeTail(arr: FloatArray): FloatArray {
        val n = minOf(128, arr.size)
        for (i in 0 until n) {
            arr[arr.size - 1 - i] *= (i / n.toFloat())
        }
        return arr
    }
}
