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
        val blastDecay: Float,
        val crackAmt: Float,
        val actionAmt: Float,
        val rumble: Float
    )

    val RIFLE_556 = Profile(148f, 16f, 22f, 36f, 1.25f, 0.42f, 0.65f)
    val RIFLE_762 = Profile(112f, 13f, 16f, 28f, 1.05f, 0.35f, 0.85f)

    val SHOTGUN_12G = Profile(78f, 10f, 11f, 20f, 1.55f, 0.55f, 1.15f)

    fun shotgunPump(): FloatArray {
        val rnd = Random(2411)
        val len = (SR * 0.28f).toInt()
        val out = FloatArray(len)
        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val n = rnd.nextFloat() * 2f - 1f
            val back = if (t < 0.09f) (n * 0.6f + sin(2.0 * Math.PI * 1150.0 * t).toFloat() * 0.35f) * exp(-t * 36f) * 0.72f else 0f
            val fwd = if (t in 0.14f..0.24f) {
                val dt = t - 0.14f
                (n * 0.55f + sin(2.0 * Math.PI * 1650.0 * dt).toFloat() * 0.4f) * exp(-dt * 42f) * 0.78f
            } else 0f
            out[i] = back + fwd
        }
        return fadeTail(out)
    }


    fun playerShot(profile: Profile, outdoor: Boolean, seedOffset: Int): FloatArray {
        val rnd = Random(101 + seedOffset * 37 + if (outdoor) 500 else 0)
        val dur = if (outdoor) 0.44f else 0.62f
        val len = (SR * dur).toInt()
        val out = FloatArray(len)
        var lp = 0f
        var hp = 0f
        var prevN = 0f
        val tailDecay = if (outdoor) 9.8f else 5.2f
        val tailGain = if (outdoor) profile.rumble * 0.42f else profile.rumble * 1.15f

        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val n = rnd.nextFloat() * 2f - 1f
            hp = n - prevN + hp * 0.72f
            prevN = n

            val crack = hp * exp(-t * 68f) * profile.crackAmt
            val blast = n * exp(-t * profile.blastDecay) * 0.92f
            val f = profile.boomHz * exp(-t * profile.boomDrop) + 38f
            val boom = sin(2.0 * Math.PI * f * t).toFloat() * exp(-t * profile.boomDecay) * 0.95f
            val action = if (t in 0.028f..0.075f) {
                val dt = t - 0.028f
                (sin(2.0 * Math.PI * 1850.0 * dt).toFloat() * 0.4f + hp * 0.6f) * exp(-dt * 75f) * profile.actionAmt
            } else 0f

            lp = lp * (if (outdoor) 0.74f else 0.82f) + n * (if (outdoor) 0.26f else 0.18f)
            // Indoor concrete slapback echo at ~0.095s
            val slap = if (!outdoor && t > 0.085f) lp * exp(-(t - 0.085f) * 14f) * 0.36f else 0f
            val tail = lp * exp(-t * tailDecay) * tailGain + slap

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

    fun footstep(surface: SurfaceType, seedOffset: Int): FloatArray {
        val rnd = Random(701 + seedOffset * 23 + surface.ordinal * 131)
        val len = (SR * 0.13f).toInt()
        val out = FloatArray(len)
        var lp = 0f
        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val n = rnd.nextFloat() * 2f - 1f
            lp = lp * 0.82f + n * 0.18f
            out[i] = when (surface) {
                SurfaceType.METAL -> {
                    val clang = (sin(2.0 * Math.PI * 310.0 * t) * 0.45 + sin(2.0 * Math.PI * 580.0 * t) * 0.3).toFloat() * exp(-t * 28f)
                    val thud = sin(2.0 * Math.PI * 115.0 * t).toFloat() * exp(-t * 32f) * 0.55f
                    (clang + thud + lp * exp(-t * 34f) * 0.4f)
                }
                SurfaceType.ASPHALT -> {
                    // Wet crunchy gravel & puddle splash
                    val splash = n * exp(-t * 24f) * 0.65f
                    val thud = sin(2.0 * Math.PI * 76.0 * t).toFloat() * exp(-t * 40f) * 0.52f
                    splash + thud
                }
                SurfaceType.OFFICE -> {
                    // Hollow indoor floorboard/tile tap
                    val tap = sin(2.0 * Math.PI * 165.0 * t).toFloat() * exp(-t * 48f) * 0.65f
                    tap + lp * exp(-t * 32f) * 0.45f
                }
                SurfaceType.CONCRETE -> {
                    val thud = sin(2.0 * Math.PI * (74.0 + rnd.nextFloat() * 14.0) * t).toFloat() * exp(-t * 36f) * 0.62f
                    thud + lp * exp(-t * 26f) * 0.68f
                }
            }
        }
        return fadeTail(out)
    }

    fun glassShatter(): FloatArray {
        val rnd = Random(2027)
        val len = (SR * 0.46f).toInt()
        val out = FloatArray(len)
        var hp = 0f
        var prev = 0f
        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val n = rnd.nextFloat() * 2f - 1f
            hp = n - prev + hp * 0.62f
            prev = n
            val burst = hp * exp(-t * 16f) * 0.85f
            val tinkle = (
                sin(2.0 * Math.PI * 3400.0 * t) * exp(-t * 11f) +
                    sin(2.0 * Math.PI * 5250.0 * t) * exp(-t * 14f) +
                    sin(2.0 * Math.PI * 7100.0 * t) * exp(-t * 18f)
                ).toFloat() * 0.25f
            val fall = if (t > 0.14f) hp * exp(-(t - 0.14f) * 12f) * 0.42f else 0f
            out[i] = micSaturate(burst + tinkle + fall)
        }
        return fadeTail(out)
    }

    fun doorSlide(): FloatArray {
        val rnd = Random(2113)
        val len = (SR * 0.55f).toInt()
        val out = FloatArray(len)
        var lp = 0f
        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val n = rnd.nextFloat() * 2f - 1f
            lp = lp * 0.88f + n * 0.12f
            val env = sin(Math.PI * (i.toDouble() / len)).toFloat()
            val scrape = (lp * 0.6f + sin(2.0 * Math.PI * (140.0 + t * 45.0) * t).toFloat() * 0.3f) * env * 0.65f
            val latch = if (t < 0.05f) n * exp(-t * 95f) * 0.7f else 0f
            out[i] = scrape + latch
        }
        return fadeTail(out)
    }

    fun magCheckClick(): FloatArray {
        val rnd = Random(2207)
        val len = (SR * 0.18f).toInt()
        val out = FloatArray(len)
        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val n = rnd.nextFloat() * 2f - 1f
            val c1 = if (t < 0.045f) (n * 0.5f + sin(2.0 * Math.PI * 960.0 * t).toFloat() * 0.3f) * exp(-t * 80f) * 0.5f else 0f
            val c2 = if (t > 0.10f) n * exp(-(t - 0.10f) * 90f) * 0.4f else 0f
            out[i] = c1 + c2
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

    fun reload(stressed: Boolean): FloatArray {
        val rnd = Random(if (stressed) 1777 else 1721)
        val dur = if (stressed) 0.82f else 0.62f
        val len = (SR * dur).toInt()
        val out = FloatArray(len)
        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val n = rnd.nextFloat() * 2f - 1f
            val magOut = if (t < 0.08f) n * exp(-t * 58f) * 0.55f else 0f
            // Fumble scrape if stressed before magazine locks
            val fumble = if (stressed && t in 0.22f..0.38f) {
                n * exp(-(t - 0.22f) * 32f) * 0.42f
            } else 0f
            val tIn = if (stressed) 0.42f else 0.24f
            val magIn = if (t in tIn..(tIn + 0.10f)) {
                val dt = t - tIn
                (n * 0.5f + sin(2.0 * Math.PI * 820.0 * dt).toFloat() * 0.3f) * exp(-dt * 50f) * 0.65f
            } else 0f
            val tBolt = if (stressed) 0.62f else 0.42f
            val bolt = if (t in tBolt..(tBolt + 0.14f)) {
                val dt = t - tBolt
                (n * 0.55f + sin(2.0 * Math.PI * 1550.0 * dt).toFloat() * 0.35f) * exp(-dt * 42f) * 0.72f
            } else 0f
            out[i] = magOut + fumble + magIn + bolt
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
