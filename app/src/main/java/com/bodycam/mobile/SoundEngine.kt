package com.bodycam.mobile

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Программный микшер на AudioTrack. Все звуки синтезируются в [GunSynth] в фоне при старте,
 * пока клипы не готовы, воспроизведение молча пропускается.
 */
class SoundEngine {

    private val sampleRate = GunSynth.SR
    private var audioTrack: AudioTrack? = null
    @Volatile private var running = false
    private var audioThread: Thread? = null

    private class ActiveVoice(
        val clip: FloatArray,
        var pos: Int,          // отрицательное значение = задержка до старта (скорость звука)
        val gain: Float
    )

    private class Bank(
        val playerShots: Array<FloatArray>,
        val enemyShots: Array<Array<FloatArray>>, // [tier][variant]
        val casings: Array<FloatArray>,
        val footsteps: Array<FloatArray>,
        val reload: FloatArray,
        val dryClick: FloatArray,
        val hitBody: FloatArray,
        val hitHead: FloatArray,
        val hurt: FloatArray,
        val wallImpacts: Array<FloatArray>,
        val ricochets: Array<FloatArray>,
        val whizzes: Array<FloatArray>
    )

    @Volatile private var bank: Bank? = null
    @Volatile private var synthStarted = false

    private val voicesLock = Any()
    private val voices = ArrayList<ActiveVoice>(32)
    private val maxVoices = 28

    // «звон в ушах» после близких выстрелов
    @Volatile private var tinnitus = 0f

    private val rnd = Random(System.nanoTime())
    private var lastStepVariant = -1

    private fun startSynthesis() {
        if (synthStarted) return
        synthStarted = true
        Thread {
            try {
                val shots = Array(3) { GunSynth.playerShot(1000 + it * 37) }
                val enemy = Array(3) { tier -> Array(3) { v -> GunSynth.enemyShot(2000 + v * 53, tier) } }
                bank = Bank(
                    playerShots = shots,
                    enemyShots = enemy,
                    casings = Array(3) { GunSynth.casing(300 + it) },
                    footsteps = Array(4) { GunSynth.footstep(500 + it * 11) },
                    reload = GunSynth.reload(),
                    dryClick = GunSynth.dryClick(),
                    hitBody = GunSynth.hitFlesh(false),
                    hitHead = GunSynth.hitFlesh(true),
                    hurt = GunSynth.playerHurt(),
                    wallImpacts = Array(3) { GunSynth.wallImpact(700 + it * 13) },
                    ricochets = Array(3) { GunSynth.ricochet(800 + it * 7) },
                    whizzes = Array(3) { GunSynth.whiz(900 + it * 5) }
                )
            } catch (_: Throwable) {
                synthStarted = false
            }
        }.apply {
            name = "BodycamSoundSynth"
            isDaemon = true
            priority = Thread.MIN_PRIORITY
            start()
        }
    }

    fun start() {
        if (running) return
        startSynthesis()

        val chunkSize = 512
        val track = try {
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(chunkSize * 2 * 3)

            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
        } catch (_: Throwable) {
            return
        }

        running = true
        audioTrack = track
        try {
            track.play()
        } catch (_: Throwable) {
            running = false
            return
        }

        audioThread = Thread {
            val chunk = ShortArray(chunkSize)
            val mix = FloatArray(chunkSize)
            var humPhase = 0.0
            var tinPhase = 0.0
            var roomLp = 0f
            val dt = 1f / sampleRate
            while (running) {
                // фон помещения: гул ламп + тихий шум
                for (i in 0 until chunkSize) {
                    humPhase += 2.0 * PI * 50.0 / sampleRate
                    roomLp += 0.02f * ((Random.nextFloat() - 0.5f) - roomLp)
                    mix[i] = (sin(humPhase) * 0.004 + sin(humPhase * 2.0) * 0.0015).toFloat() +
                        (Random.nextFloat() - 0.5f) * 0.0025f + roomLp * 0.02f
                }

                synchronized(voicesLock) {
                    var idx = voices.size - 1
                    while (idx >= 0) {
                        val v = voices[idx]
                        val clip = v.clip
                        val g = v.gain
                        val base = v.pos
                        val from = if (base < 0) -base else 0
                        var i = from
                        while (i < chunkSize) {
                            val p = base + i
                            if (p >= clip.size) break
                            mix[i] += clip[p] * g
                            i++
                        }
                        v.pos = base + chunkSize
                        if (v.pos >= clip.size) voices.removeAt(idx)
                        idx--
                    }
                }

                // звон в ушах (тихий, быстро затухает)
                var tin = tinnitus
                if (tin > 0.0004f) {
                    for (i in 0 until chunkSize) {
                        tinPhase += 2.0 * PI * 4150.0 / sampleRate
                        mix[i] += sin(tinPhase).toFloat() * tin
                    }
                    tin *= exp(-chunkSize * dt / 1.4f)
                    tinnitus = tin
                }

                for (i in 0 until chunkSize) {
                    val limited = tanh(mix[i] * 1.05f).coerceIn(-0.98f, 0.98f)
                    chunk[i] = (limited * 32767f).toInt().toShort()
                }
                try {
                    track.write(chunk, 0, chunkSize)
                } catch (_: Throwable) {
                    break
                }
            }
        }.apply {
            name = "BodycamAudioMixer"
            isDaemon = true
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun stop() {
        running = false
        try {
            audioThread?.join(250)
        } catch (_: InterruptedException) {
        }
        audioThread = null
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.release()
        } catch (_: Throwable) {
        }
        audioTrack = null
        synchronized(voicesLock) {
            voices.clear()
        }
    }

    fun release() {
        stop()
    }

    // ------------------------------------------------------------------ события

    /** Выстрел игрока + эхо склада + падающая гильза. */
    fun playRifleShot() {
        val b = bank ?: return
        playClip(b.playerShots[rnd.nextInt(b.playerShots.size)], 1.0f, 0f)
        playClip(b.casings[rnd.nextInt(b.casings.size)], 0.22f, 0.26f + rnd.nextFloat() * 0.12f)
        tinnitus = (tinnitus + 0.0045f).coerceAtMost(0.028f)
    }

    /** Выстрел врага: приглушение и задержка по расстоянию (скорость звука 343 м/с). */
    fun playEnemyShot(distance: Float) {
        val b = bank ?: return
        val tier = when {
            distance < 8f -> 0
            distance < 16f -> 1
            else -> 2
        }
        val gain = (1.15f / (1.0f + distance * 0.09f)).coerceIn(0.14f, 0.85f)
        val clip = b.enemyShots[tier][rnd.nextInt(3)]
        playClip(clip, gain, distance / 343f)
        if (distance < 12f) {
            playClip(b.casings[rnd.nextInt(b.casings.size)], 0.08f, distance / 343f + 0.3f + rnd.nextFloat() * 0.2f)
        }
    }

    fun playBulletWhiz() {
        val b = bank ?: return
        playClip(b.whizzes[rnd.nextInt(b.whizzes.size)], 0.55f, 0.01f)
    }

    fun playPlayerHurt() {
        val b = bank ?: return
        playClip(b.hurt, 0.9f, 0f)
        tinnitus = (tinnitus + 0.006f).coerceAtMost(0.03f)
    }

    /** Попадание пули игрока в стену на расстоянии [distance] м. */
    fun playWallImpact(distance: Float) {
        val b = bank ?: return
        val delay = distance / 343f + 0.004f
        val gain = (1.0f / (1.0f + distance * 0.06f)).coerceIn(0.2f, 0.8f)
        playClip(b.wallImpacts[rnd.nextInt(b.wallImpacts.size)], gain, delay)
        if (rnd.nextFloat() < 0.35f) {
            playClip(b.ricochets[rnd.nextInt(b.ricochets.size)], gain * 0.8f, delay + 0.01f)
        }
    }

    fun playFootstep(sprinting: Boolean) {
        val b = bank ?: return
        var v = rnd.nextInt(b.footsteps.size)
        if (v == lastStepVariant) v = (v + 1) % b.footsteps.size
        lastStepVariant = v
        playClip(b.footsteps[v], if (sprinting) 0.55f else 0.32f, 0f)
    }

    fun playReload() {
        val b = bank ?: return
        playClip(b.reload, 0.75f, 0f)
    }

    fun playHitConfirm(headshot: Boolean = false) {
        val b = bank ?: return
        playClip(if (headshot) b.hitHead else b.hitBody, 0.8f, 0f)
    }

    fun playDryClick() {
        val b = bank ?: return
        playClip(b.dryClick, 0.55f, 0f)
    }

    private fun playClip(clip: FloatArray, gain: Float, delaySec: Float) {
        if (!running) return
        val startPos = -(delaySec * sampleRate).toInt()
        synchronized(voicesLock) {
            if (voices.size >= maxVoices) voices.removeAt(0)
            voices.add(ActiveVoice(clip, startPos, gain))
        }
    }
}
