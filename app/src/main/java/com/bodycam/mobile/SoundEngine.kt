package com.bodycam.mobile

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class SoundEngine {

    private val sampleRate = GunSynth.SR
    private var audioTrack: AudioTrack? = null
    @Volatile private var running = false
    @Volatile private var synthStarted = false
    @Volatile var rainAmbience: Boolean = false
    @Volatile private var tinnitus: Float = 0f

    private var audioThread: Thread? = null
    private val rnd = Random(42)
    private var lastStepVariant = 0

    private data class ActiveVoice(
        val clip: FloatArray,
        var pos: Int = 0,
        val gain: Float = 1.0f
    )

    private class Bank(
        val playerShots: Array<FloatArray>,
        val enemyCloseShots: Array<FloatArray>,
        val enemyFarShots: Array<FloatArray>,
        val casings: Array<FloatArray>,
        val footsteps: Array<FloatArray>,
        val wallImpacts: Array<FloatArray>,
        val ricochets: Array<FloatArray>,
        val whizzes: Array<FloatArray>,
        val hitBody: FloatArray,
        val hitHead: FloatArray,
        val bodyThud: FloatArray,
        val rifleClatter: FloatArray,
        val hurt: FloatArray,
        val reload: FloatArray,
        val dryClick: FloatArray
    )

    @Volatile private var bank: Bank? = null
    private val voicesLock = Any()
    private val voices = ArrayList<ActiveVoice>(16)
    private val maxVoices = 14

    private fun startSynthesis() {
        if (synthStarted) return
        synthStarted = true
        Thread {
            bank = Bank(
                playerShots = Array(4) { GunSynth.playerShot(GunSynth.RIFLE_556, it) },
                enemyCloseShots = Array(3) { GunSynth.enemyShot(GunSynth.RIFLE_762, false, it) },
                enemyFarShots = Array(3) { GunSynth.enemyShot(GunSynth.RIFLE_762, true, it) },
                casings = Array(3) { GunSynth.casing(it) },
                footsteps = Array(4) { GunSynth.footstep(it) },
                wallImpacts = Array(3) { GunSynth.wallImpact(it) },
                ricochets = Array(2) { GunSynth.ricochet(it) },
                whizzes = Array(2) { GunSynth.whiz(it) },
                hitBody = GunSynth.hitFlesh(false),
                hitHead = GunSynth.hitFlesh(true),
                bodyThud = GunSynth.bodyThud(),
                rifleClatter = GunSynth.rifleClatter(),
                hurt = GunSynth.playerHurt(),
                reload = GunSynth.reload(),
                dryClick = GunSynth.dryClick()
            )
        }.apply {
            name = "BodycamSynthInit"
            isDaemon = true
            start()
        }
    }

    fun start() {
        startSynthesis()
        if (running) return

        val track = try {
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)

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
            val chunk = ShortArray(512)
            var humPhase = 0.0
            var tinPhase = 0.0
            var rainLp = 0f
            while (running) {
                val isRain = rainAmbience
                for (i in chunk.indices) {
                    humPhase += 2.0 * Math.PI * 50.0 / sampleRate
                    val n = rnd.nextFloat() * 2f - 1f
                    var mix = if (isRain) {
                        rainLp = rainLp * 0.72f + n * 0.28f
                        rainLp * 0.032f
                    } else {
                        (sin(humPhase) * 0.0038 + n * 0.0022).toFloat()
                    }

                    // Brief high-pitched ear ringing after taking a hit
                    val tin = tinnitus
                    if (tin > 0.005f) {
                        tinPhase += 2.0 * Math.PI * 3650.0 / sampleRate
                        mix += sin(tinPhase).toFloat() * tin * 0.075f
                        tinnitus = (tin - 0.000018f).coerceAtLeast(0f)
                    }

                    synchronized(voicesLock) {
                        var idx = voices.size - 1
                        while (idx >= 0) {
                            val v = voices[idx]
                            if (v.pos < v.clip.size) {
                                mix += v.clip[v.pos++] * v.gain
                            } else {
                                voices.removeAt(idx)
                            }
                            idx--
                        }
                    }

                    val limited = (mix / (1.0f + abs(mix) * 0.85f)).coerceIn(-0.98f, 0.98f)
                    chunk[i] = (limited * 32767f).toInt().toShort()
                }
                try {
                    track.write(chunk, 0, chunk.size)
                } catch (_: Throwable) {
                    break
                }
            }
        }.apply {
            name = "BodycamAudioMixer"
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        try { audioThread?.join(250) } catch (_: InterruptedException) {}
        audioThread = null
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.release()
        } catch (_: Throwable) {}
        audioTrack = null
        synchronized(voicesLock) { voices.clear() }
    }

    fun release() { stop() }

    fun playRifleShot() {
        val b = bank ?: return
        playClip(b.playerShots[rnd.nextInt(b.playerShots.size)], 1.0f)
    }

    fun playEnemyShot(distance: Float) {
        val b = bank ?: return
        val g = (1.0f / (1.0f + distance * 0.09f)).coerceIn(0.14f, 0.78f)
        val arr = if (distance > 11f) b.enemyFarShots else b.enemyCloseShots
        playClip(arr[rnd.nextInt(arr.size)], g)
    }

    fun playCasingClink() {
        val b = bank ?: return
        playClip(b.casings[rnd.nextInt(b.casings.size)], 0.36f)
    }

    fun playFootstep(sprinting: Boolean) {
        val b = bank ?: return
        lastStepVariant = (lastStepVariant + 1 + rnd.nextInt(2)) % b.footsteps.size
        playClip(b.footsteps[lastStepVariant], if (sprinting) 0.56f else 0.32f)
    }

    fun playHitConfirm(headshot: Boolean = false) {
        val b = bank ?: return
        playClip(if (headshot) b.hitHead else b.hitBody, if (headshot) 0.92f else 0.72f)
    }

    fun playBodyThud(distance: Float) {
        val b = bank ?: return
        val g = (1.0f / (1.0f + distance * 0.14f)).coerceIn(0.15f, 0.75f)
        playClip(b.bodyThud, g)
    }

    fun playRifleClatter(distance: Float) {
        val b = bank ?: return
        val g = (1.0f / (1.0f + distance * 0.16f)).coerceIn(0.10f, 0.55f)
        playClip(b.rifleClatter, g)
    }

    fun playWallImpact(distance: Float) {
        val b = bank ?: return
        val g = (1.0f / (1.0f + distance * 0.13f)).coerceIn(0.12f, 0.55f)
        playClip(b.wallImpacts[rnd.nextInt(b.wallImpacts.size)], g)
        if (rnd.nextFloat() < 0.25f) {
            playClip(b.ricochets[rnd.nextInt(b.ricochets.size)], g * 0.65f)
        }
    }

    fun playBulletWhiz() {
        val b = bank ?: return
        playClip(b.whizzes[rnd.nextInt(b.whizzes.size)], 0.55f)
    }

    fun playPlayerHurt() {
        val b = bank ?: return
        playClip(b.hurt, 0.92f)
        tinnitus = (tinnitus + 0.55f).coerceAtMost(0.95f)
    }

    fun playReload() {
        val b = bank ?: return
        playClip(b.reload, 0.68f)
    }

    fun playDryClick() {
        val b = bank ?: return
        playClip(b.dryClick, 0.48f)
    }

    private fun playClip(clip: FloatArray, gain: Float) {
        if (!running) return
        synchronized(voicesLock) {
            if (voices.size >= maxVoices) voices.removeAt(0)
            voices.add(ActiveVoice(clip, 0, gain))
        }
    }
}
