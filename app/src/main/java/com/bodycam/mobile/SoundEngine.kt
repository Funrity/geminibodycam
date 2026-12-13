package com.bodycam.mobile

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class SoundEngine {

    private val sampleRate = 22050
    private var audioTrack: AudioTrack? = null
    @Volatile private var running = false
    private var audioThread: Thread? = null

    private data class ActiveVoice(
        val clip: FloatArray,
        var pos: Int = 0,
        val gain: Float = 1.0f
    )

    private val voicesLock = Any()
    private val voices = ArrayList<ActiveVoice>(12)

    private val rifleShotClip: FloatArray = synthGunshot(reverbLenSec = 0.42f, punchHz = 128f, crack = 1.0f)
    private val enemyShotClip: FloatArray = synthGunshot(reverbLenSec = 0.35f, punchHz = 165f, crack = 0.65f)
    private val footstepClip: FloatArray = synthFootstep()
    private val reloadClip: FloatArray = synthReload()
    private val hitClip: FloatArray = synthHitThud()
    private val clickClip: FloatArray = synthDryClick()

    fun start() {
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
            while (running) {
                for (i in chunk.indices) {
                    humPhase += 2.0 * Math.PI * 50.0 / sampleRate
                    var mix = (sin(humPhase) * 0.004 + (Random.nextFloat() - 0.5f) * 0.003).toFloat()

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

    fun playRifleShot() = playClip(rifleShotClip, 1.0f)

    fun playEnemyShot(distance: Float) {
        val g = (1.0f / (1.0f + distance * 0.11f)).coerceIn(0.12f, 0.72f)
        playClip(enemyShotClip, g)
    }

    fun playFootstep(sprinting: Boolean) = playClip(footstepClip, if (sprinting) 0.55f else 0.32f)
    fun playReload() = playClip(reloadClip, 0.65f)
    fun playHitConfirm() = playClip(hitClip, 0.75f)
    fun playDryClick() = playClip(clickClip, 0.50f)

    private fun playClip(clip: FloatArray, gain: Float) {
        if (!running) return
        synchronized(voicesLock) {
            if (voices.size >= 10) voices.removeAt(0)
            voices.add(ActiveVoice(clip, 0, gain))
        }
    }

    private fun synthGunshot(reverbLenSec: Float, punchHz: Float, crack: Float): FloatArray {
        val len = (sampleRate * reverbLenSec).toInt()
        val out = FloatArray(len)
        var lp = 0f
        for (i in 0 until len) {
            val t = i / sampleRate.toFloat()
            val noise = Random.nextFloat() * 2f - 1f
            val snap = noise * exp(-t * 48f) * 1.35f * crack
            val freq = punchHz * exp(-t * 14f) + 38f
            val boom = sin(2.0 * Math.PI * freq * t).toFloat() * exp(-t * 18f) * 0.95f
            lp = lp * 0.78f + noise * 0.22f
            val tail = lp * exp(-t * 7.2f) * 0.65f
            out[i] = (snap + boom + tail).coerceIn(-1.4f, 1.4f)
        }
        return out
    }

    private fun synthFootstep(): FloatArray {
        val len = (sampleRate * 0.11f).toInt()
        val out = FloatArray(len)
        var lp = 0f
        for (i in 0 until len) {
            val t = i / sampleRate.toFloat()
            val noise = Random.nextFloat() * 2f - 1f
            lp = lp * 0.84f + noise * 0.16f
            val thud = sin(2.0 * Math.PI * 82.0 * t).toFloat() * exp(-t * 36f) * 0.6f
            val grit = lp * exp(-t * 28f) * 0.7f
            out[i] = thud + grit
        }
        return out
    }

    private fun synthReload(): FloatArray {
        val len = (sampleRate * 0.55f).toInt()
        val out = FloatArray(len)
        for (i in 0 until len) {
            val t = i / sampleRate.toFloat()
            val n = Random.nextFloat() * 2f - 1f
            val c1 = if (t < 0.08f) n * exp(-t * 55f) * 0.6f else 0f
            val c2 = if (t > 0.30f && t < 0.44f) {
                val dt = t - 0.30f
                (n * 0.5f + sin(2.0 * Math.PI * 1250.0 * dt).toFloat() * 0.3f) * exp(-dt * 40f) * 0.7f
            } else 0f
            out[i] = c1 + c2
        }
        return out
    }

    private fun synthHitThud(): FloatArray {
        val len = (sampleRate * 0.09f).toInt()
        val out = FloatArray(len)
        for (i in 0 until len) {
            val t = i / sampleRate.toFloat()
            val n = Random.nextFloat() * 2f - 1f
            out[i] = (sin(2.0 * Math.PI * 190.0 * t).toFloat() * 0.5f + n * 0.4f) * exp(-t * 45f)
        }
        return out
    }

    private fun synthDryClick(): FloatArray {
        val len = (sampleRate * 0.05f).toInt()
        val out = FloatArray(len)
        for (i in 0 until len) {
            val t = i / sampleRate.toFloat()
            out[i] = (Random.nextFloat() * 2f - 1f) * exp(-t * 110f) * 0.7f
        }
        return out
    }
}
