package com.bodycam.mobile

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Процедурный синтез реалистичных оружейных звуков (чистый Kotlin, без Android API).
 *
 * Выстрел собирается из физических компонентов:
 *  - сверхзвуковой «щелчок» дульной волны (доли миллисекунды, широкополосный),
 *  - газовый выброс (средние частоты, ~10 мс),
 *  - низкочастотный удар/«бум» с падающей частотой и грохот,
 *  - резонанс корпуса и лязг автоматики (затворная рама, буфер),
 *  - акустика склада: ранние отражения от бетонных стен, флаттер-эхо и диффузный хвост,
 *  - сжатие/клиппинг микрофона нагрудной камеры.
 */
object GunSynth {

    const val SR = 44100

    class Profile(
        val boomHz: Float,
        val boomDrop: Float,
        val boomDecay: Float,
        val blastDecay: Float,
        val crackAmt: Float,
        val bodyHz: Float,
        val actionAmt: Float,
        val rumble: Float
    )

    /** 5.56x45 (карабин игрока): резкий, сухой, с сильным треском. */
    val RIFLE_556 = Profile(
        boomHz = 62f, boomDrop = 135f, boomDecay = 21f, blastDecay = 105f,
        crackAmt = 1.0f, bodyHz = 780f, actionAmt = 1.0f, rumble = 0.9f
    )

    /** 7.62x39 (оперативники): глубже и тяжелее. */
    val RIFLE_762 = Profile(
        boomHz = 48f, boomDrop = 105f, boomDecay = 15f, blastDecay = 78f,
        crackAmt = 0.8f, bodyHz = 520f, actionAmt = 1.15f, rumble = 1.25f
    )

    // ------------------------------------------------------------------ базовые блоки

    private fun ping(out: FloatArray, t0: Float, freq: Float, decay: Float, amp: Float, phase: Float = 0f) {
        val start = (t0 * SR).toInt()
        val dur = (7f / decay * SR).toInt()
        var i = 0
        while (i < dur) {
            val idx = start + i
            if (idx >= out.size) break
            if (idx >= 0) {
                val dt = i / SR.toFloat()
                out[idx] += sin(2.0 * PI * freq * dt + phase).toFloat() * exp(-dt * decay) * amp
            }
            i++
        }
    }

    private fun thump(out: FloatArray, t0: Float, f0: Float, f1: Float, decay: Float, amp: Float) {
        val start = (t0 * SR).toInt()
        val dur = (6f / decay * SR).toInt()
        var phase = 0.0
        var i = 0
        while (i < dur) {
            val idx = start + i
            if (idx >= out.size) break
            val dt = i / SR.toFloat()
            val f = f1 + (f0 - f1) * exp(-dt * decay * 1.5f)
            phase += 2.0 * PI * f / SR
            if (idx >= 0) out[idx] += sin(phase).toFloat() * exp(-dt * decay) * amp
            i++
        }
    }

    /** Шумовой всплеск: lp1/lp2 — коэффициенты однополюсных фильтров (полосовой = lp1 - lp2). */
    private fun noiseBurst(
        out: FloatArray, rnd: Random, t0: Float, dur: Float, amp: Float,
        decay: Float, lp1: Float, lp2: Float, attack: Float = 4000f
    ) {
        val start = (t0 * SR).toInt()
        val n = (dur * SR).toInt()
        var a = 0f
        var b = 0f
        for (i in 0 until n) {
            val idx = start + i
            if (idx >= out.size) break
            val w = rnd.nextFloat() * 2f - 1f
            a += lp1 * (w - a)
            b += lp2 * (a - b)
            val band = if (lp2 >= 1f) a else (a - b)
            val dt = i / SR.toFloat()
            if (idx >= 0) out[idx] += band * amp * exp(-dt * decay) * (1f - exp(-dt * attack))
        }
    }

    private fun lowpass(x: FloatArray, coeff: Float, passes: Int = 2): FloatArray {
        var cur = x
        repeat(passes) {
            val y = FloatArray(cur.size)
            var s = 0f
            for (i in cur.indices) {
                s += coeff * (cur[i] - s)
                y[i] = s
            }
            cur = y
        }
        return cur
    }

    fun normalize(x: FloatArray, peak: Float): FloatArray {
        var m = 0f
        for (v in x) m = max(m, abs(v))
        if (m < 1e-6f) return x
        val g = peak / m
        for (i in x.indices) x[i] *= g
        return x
    }

    /** Мягкий клиппинг микрофона/АРУ нагрудной камеры. */
    private fun micSaturate(x: FloatArray, drive: Float): FloatArray {
        val norm = tanh(drive)
        for (i in x.indices) x[i] = tanh(x[i] * drive) / norm
        return x
    }

    private fun fadeTail(x: FloatArray, sec: Float) {
        val n = (sec * SR).toInt().coerceAtMost(x.size)
        for (i in 0 until n) {
            val k = x.size - n + i
            x[k] *= 1f - i.toFloat() / n
        }
    }

    // ------------------------------------------------------------------ выстрел

    /** «Сухой» выстрел без помещения. */
    fun dryShot(p: Profile, seed: Int): FloatArray {
        val rnd = Random(seed)
        val jitter = 0.92f + rnd.nextFloat() * 0.16f
        val len = (SR * 0.32f).toInt()
        val out = FloatArray(len)
        var prevW = 0f
        var lpA = 0f
        var lpB = 0f
        var lpC = 0f
        var phase = 0.0
        for (i in 0 until len) {
            val t = i / SR.toFloat()
            val w = rnd.nextFloat() * 2f - 1f

            val hp = w - prevW
            prevW = w
            val crack = hp * exp(-t * 1500f) * 0.9f * p.crackAmt

            lpA += 0.30f * (w - lpA)
            lpB += 0.06f * (lpA - lpB)
            val band = lpA - lpB
            val blastEnv = (1f - exp(-t * 9000f)) * (exp(-t * p.blastDecay * jitter) * 0.9f + exp(-t * 28f) * 0.35f)
            val blast = band * 2.6f * blastEnv

            val f = p.boomHz * jitter + p.boomDrop * exp(-t * 32f)
            phase += 2.0 * PI * f / SR
            val boom = sin(phase).toFloat() * exp(-t * p.boomDecay * jitter) * 0.70f * (1f - exp(-t * 1200f))

            lpC += 0.025f * (w - lpC)
            val rum = lpC * 9f * exp(-t * 14f) * p.rumble

            val body = sin(2.0 * PI * p.bodyHz * jitter * t).toFloat() * exp(-t * 85f) * 0.28f

            out[i] = crack + blast + boom + rum + body
        }

        // лязг автоматики: затворная группа и буферная пружина
        val a = p.actionAmt
        ping(out, 0.014f, 1450f * jitter, 260f, 0.10f * a, rnd.nextFloat() * 6f)
        ping(out, 0.014f, 2680f * jitter, 330f, 0.08f * a, rnd.nextFloat() * 6f)
        ping(out, 0.016f, 4300f * jitter, 420f, 0.05f * a, rnd.nextFloat() * 6f)
        ping(out, 0.052f, 900f, 180f, 0.07f * a)
        noiseBurst(out, rnd, 0.013f, 0.012f, 0.9f * a, 400f, 0.5f, 1f)
        return out
    }

    /** Акустика склада: ранние отражения, флаттер-эхо, диффузный хвост. */
    fun room(dry: FloatArray, wet: Float, rt60: Float, tailSec: Float): FloatArray {
        val outLen = dry.size + (tailSec * SR).toInt()
        val out = FloatArray(outLen)
        for (i in dry.indices) out[i] += dry[i]

        val dark = lowpass(dry, 0.45f, 1)
        val taps = arrayOf(
            floatArrayOf(0.0085f, 0.50f), floatArrayOf(0.0137f, 0.40f), floatArrayOf(0.0213f, 0.36f),
            floatArrayOf(0.0291f, 0.30f), floatArrayOf(0.0372f, 0.26f), floatArrayOf(0.0520f, 0.22f),
            floatArrayOf(0.0680f, 0.18f), floatArrayOf(0.0910f, 0.14f), floatArrayOf(0.1330f, 0.11f),
            floatArrayOf(0.1870f, 0.17f), floatArrayOf(0.2410f, 0.10f), floatArrayOf(0.3740f, 0.10f)
        )
        for (tap in taps) {
            val off = (tap[0] * SR).toInt()
            val g = tap[1] * wet * 0.45f
            val src = if (tap[0] < 0.03f) dry else dark
            for (i in src.indices) {
                val k = off + i
                if (k >= outLen) break
                out[k] += src[i] * g
            }
        }

        // диффузный хвост: 4 гребёнчатых фильтра с демпфированием + 2 all-pass
        val send = lowpass(dry, 0.5f, 1)
        val combDelays = intArrayOf(1309, 1637, 1811, 1927)
        val tail = FloatArray(outLen)
        for (d in combDelays) {
            val g = 10.0.pow((-3.0 * d / SR / rt60)).toFloat()
            val y = FloatArray(outLen)
            var damp = 0f
            for (n in 0 until outLen) {
                val x = if (n < send.size) send[n] else 0f
                val fb = if (n >= d) y[n - d] else 0f
                damp += 0.55f * (fb - damp)
                y[n] = x + g * damp
            }
            for (n in 0 until outLen) tail[n] += y[n] * 0.25f
        }
        var cur = tail
        for (spec in arrayOf(intArrayOf(225, 5), intArrayOf(556, 5))) {
            val d = spec[0]
            val g = spec[1] / 10f
            val y = FloatArray(outLen)
            for (n in 0 until outLen) {
                val x = cur[n]
                val xd = if (n >= d) cur[n - d] else 0f
                val yd = if (n >= d) y[n - d] else 0f
                y[n] = -g * x + xd + g * yd
            }
            cur = y
        }
        val lateDelay = (0.018f * SR).toInt()
        for (n in 0 until outLen - lateDelay) out[n + lateDelay] += cur[n] * 0.30f * wet

        fadeTail(out, 0.06f)
        return out
    }

    /** Готовый выстрел игрока. */
    fun playerShot(seed: Int): FloatArray {
        val dry = dryShot(RIFLE_556, seed)
        val r = room(dry, wet = 1.0f, rt60 = 1.35f, tailSec = 1.0f)
        micSaturate(r, 1.5f)
        return normalize(r, 1.0f)
    }

    /** Выстрел противника, слышимый на расстоянии: tier 0 — близко, 1 — средне, 2 — далеко. */
    fun enemyShot(seed: Int, tier: Int): FloatArray {
        val dry = dryShot(RIFLE_762, seed + 977)
        val shaped = when (tier) {
            0 -> dry
            1 -> lowpass(dry, 0.40f, 2)
            else -> lowpass(dry, 0.14f, 2)
        }
        val wet = when (tier) { 0 -> 0.9f; 1 -> 1.0f; else -> 1.2f }
        val r = room(shaped, wet = wet, rt60 = 1.35f, tailSec = 0.9f)
        micSaturate(r, 1.4f)
        return normalize(r, 0.95f)
    }

    // ------------------------------------------------------------------ прочие звуки

    /** Падение латунной гильзы на бетон: несколько отскоков. */
    fun casing(seed: Int): FloatArray {
        val rnd = Random(seed)
        val out = FloatArray((SR * 0.5f).toInt())
        var t = 0f
        var amp = 0.9f
        val fBase = 5200f + rnd.nextFloat() * 900f
        var gap = 0.11f
        for (b in 0 until 4) {
            ping(out, t, fBase, 950f, 0.35f * amp, rnd.nextFloat() * 6f)
            ping(out, t, fBase * 1.43f, 1300f, 0.25f * amp, rnd.nextFloat() * 6f)
            ping(out, t, fBase * 0.62f, 700f, 0.20f * amp, rnd.nextFloat() * 6f)
            noiseBurst(out, rnd, t, 0.006f, 0.35f * amp, 700f, 0.7f, 1f)
            t += gap
            gap *= 0.62f
            amp *= 0.45f
        }
        return normalize(out, 0.5f)
    }

    fun footstep(seed: Int): FloatArray {
        val rnd = Random(seed)
        val out = FloatArray((SR * 0.2f).toInt())
        thump(out, 0f, 140f + rnd.nextFloat() * 30f, 78f + rnd.nextFloat() * 14f, 42f, 0.75f)
        noiseBurst(out, rnd, 0f, 0.05f, 1.1f, 160f, 0.55f, 1f)
        noiseBurst(out, rnd, 0.012f, 0.08f, 0.9f, 55f, 0.22f, 0.04f)
        val rattles = 2 + rnd.nextInt(3)
        for (k in 0 until rattles) {
            ping(out, 0.004f + rnd.nextFloat() * 0.06f, 2100f + rnd.nextFloat() * 2200f, 520f, 0.05f)
        }
        return normalize(out, 0.7f)
    }

    fun reload(): FloatArray {
        val rnd = Random(4242)
        val out = FloatArray((SR * 1.55f).toInt())
        // 0.25 — кнопка магазина
        ping(out, 0.25f, 3100f, 600f, 0.20f)
        noiseBurst(out, rnd, 0.25f, 0.006f, 0.8f, 600f, 0.7f, 1f)
        // 0.30–0.55 — магазин выходит из шахты
        noiseBurst(out, rnd, 0.30f, 0.12f, 0.8f, 18f, 0.35f, 0.08f)
        thump(out, 0.43f, 160f, 95f, 55f, 0.35f)
        // 0.62 / 0.70 — падение магазина на бетон
        thump(out, 0.62f, 190f, 110f, 45f, 0.55f)
        noiseBurst(out, rnd, 0.62f, 0.05f, 1.2f, 90f, 0.5f, 0.1f)
        ping(out, 0.62f, 880f, 70f, 0.12f)
        ping(out, 0.62f, 1720f, 90f, 0.07f)
        thump(out, 0.70f, 170f, 100f, 60f, 0.22f)
        noiseBurst(out, rnd, 0.70f, 0.03f, 0.6f, 100f, 0.5f, 0.1f)
        // 0.88 — липучка подсумка, достаём новый магазин
        noiseBurst(out, rnd, 0.88f, 0.12f, 0.6f, 14f, 0.45f, 0.12f)
        // 0.97–1.04 — вставка, 1.04 — посадка
        noiseBurst(out, rnd, 0.96f, 0.08f, 0.55f, 22f, 0.3f, 0.07f)
        thump(out, 1.04f, 150f, 85f, 50f, 0.60f)
        ping(out, 1.04f, 2800f, 260f, 0.22f)
        ping(out, 1.04f, 1350f, 210f, 0.14f)
        noiseBurst(out, rnd, 1.04f, 0.01f, 0.9f, 350f, 0.6f, 1f)
        // 1.11 — проверка (рывок вниз)
        ping(out, 1.11f, 2300f, 500f, 0.07f)
        // 1.28 — затворная задержка: удар затвора
        thump(out, 1.28f, 130f, 80f, 38f, 0.55f)
        ping(out, 1.28f, 1850f, 180f, 0.26f)
        ping(out, 1.28f, 3250f, 240f, 0.17f)
        ping(out, 1.28f, 5200f, 330f, 0.08f)
        noiseBurst(out, rnd, 1.275f, 0.015f, 1.0f, 280f, 0.6f, 1f)
        noiseBurst(out, rnd, 1.255f, 0.02f, 0.5f, 120f, 0.5f, 0.1f)
        return normalize(out, 0.75f)
    }

    fun dryClick(): FloatArray {
        val rnd = Random(777)
        val out = FloatArray((SR * 0.09f).toInt())
        ping(out, 0f, 2250f, 520f, 0.35f)
        ping(out, 0f, 1180f, 420f, 0.22f)
        thump(out, 0.001f, 220f, 140f, 80f, 0.30f)
        noiseBurst(out, rnd, 0f, 0.008f, 0.9f, 500f, 0.7f, 1f)
        return normalize(out, 0.6f)
    }

    fun hitFlesh(headshot: Boolean): FloatArray {
        val rnd = Random(if (headshot) 31 else 17)
        val out = FloatArray((SR * 0.22f).toInt())
        thump(out, 0f, 200f, 95f, 38f, 0.9f)
        noiseBurst(out, rnd, 0f, 0.09f, 1.4f, 55f, 0.25f, 0.05f)
        if (headshot) {
            noiseBurst(out, rnd, 0f, 0.02f, 1.1f, 300f, 0.6f, 1f)
            ping(out, 0f, 2400f, 380f, 0.22f)
            thump(out, 0.01f, 110f, 55f, 25f, 0.7f)
        }
        return normalize(out, 0.8f)
    }

    fun playerHurt(): FloatArray {
        val rnd = Random(99)
        val out = FloatArray((SR * 0.45f).toInt())
        thump(out, 0f, 120f, 55f, 18f, 1.0f)
        noiseBurst(out, rnd, 0f, 0.08f, 1.0f, 40f, 0.2f, 0.03f)
        noiseBurst(out, rnd, 0.05f, 0.30f, 0.35f, 9f, 0.12f, 0.03f)
        return normalize(out, 0.85f)
    }

    fun wallImpact(seed: Int): FloatArray {
        val rnd = Random(seed)
        val out = FloatArray((SR * 0.35f).toInt())
        noiseBurst(out, rnd, 0f, 0.012f, 1.3f, 450f, 0.6f, 1f)
        noiseBurst(out, rnd, 0f, 0.07f, 1.0f, 70f, 0.3f, 0.05f)
        thump(out, 0f, 260f, 120f, 70f, 0.35f)
        for (k in 0 until 6) {
            val t = 0.03f + rnd.nextFloat() * 0.25f
            noiseBurst(out, rnd, t, 0.004f, 0.4f, 600f, 0.65f, 1f)
            ping(out, t, 3200f + rnd.nextFloat() * 2500f, 800f, 0.03f)
        }
        return normalize(out, 0.7f)
    }

    fun ricochet(seed: Int): FloatArray {
        val rnd = Random(seed)
        val out = FloatArray((SR * 0.55f).toInt())
        var phase = 0.0
        val f0 = 3300f + rnd.nextFloat() * 800f
        for (i in out.indices) {
            val t = i / SR.toFloat()
            val f = (f0 * (0.55f + 0.45f * exp(-t * 4f))) * (1f + 0.012f * sin(2.0 * PI * 38.0 * t).toFloat())
            phase += 2.0 * PI * f / SR
            out[i] = sin(phase).toFloat() * exp(-t * 7f) * 0.4f * (1f - exp(-t * 900f))
        }
        noiseBurst(out, rnd, 0f, 0.01f, 1.1f, 450f, 0.6f, 1f)
        return normalize(out, 0.55f)
    }

    /** Пролёт пули у уха: узкая полоса с доплеровским скольжением. */
    fun whiz(seed: Int): FloatArray {
        val rnd = Random(seed)
        val out = FloatArray((SR * 0.30f).toInt())
        var a = 0f
        var b = 0f
        var phase = 0.0
        for (i in out.indices) {
            val t = i / SR.toFloat()
            val env = (sin((PI * (t / 0.22f).coerceAtMost(1f))).toFloat()).pow(2) * exp(-t * 4f)
            val f = 1500f + 3200f * exp(-t * 13f)
            phase += 2.0 * PI * f / SR
            val w = rnd.nextFloat() * 2f - 1f
            a += 0.35f * (w - a)
            b += 0.08f * (a - b)
            out[i] = (sin(phase).toFloat() * 0.35f + (a - b) * 2.6f) * env
        }
        return normalize(out, 0.6f)
    }
}
