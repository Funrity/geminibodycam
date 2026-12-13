package com.bodycam.mobile

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class SoundEngine(
    private val settings: GameSettings
) {
    private val sampleRate = GunSynth.SR
    private var audioTrack: AudioTrack? = null
    @Volatile private var running = false
    @Volatile private var synthStarted = false

    // Live physiological & environmental audio parameters updated from renderer
    @Volatile var rainAmbience: Boolean = false
    @Volatile var isOutdoor: Boolean = false
    @Volatile var stressLevel: Float = 0.08f
    @Volatile var healthRatio: Float = 1.0f
    @Volatile var muffleFactor: Float = 0.0f // 0 = clear, 1 = muffled (dying/unconscious)
    @Volatile private var tinnitus: Float = 0f

    private var audioThread: Thread? = null
    private val rnd = Random(42)
    private var lastStepVariant = 0

    private data class ActiveVoice(
        val clip: FloatArray,
        var pos: Int = 0,
        val gainL: Float = 1.0f,
        val gainR: Float = 1.0f
    )

    private class Bank(
        val playerIndoorShots: Array<FloatArray>,
        val playerOutdoorShots: Array<FloatArray>,
        val akIndoorShots: Array<FloatArray>,
        val akOutdoorShots: Array<FloatArray>,
        val shotgunIndoor: FloatArray,
        val shotgunOutdoor: FloatArray,
        val shotgunPump: FloatArray,
        val enemyCloseShots: Array<FloatArray>,
        val enemyFarShots: Array<FloatArray>,
        val casings: Array<FloatArray>,
        val stepsConcrete: Array<FloatArray>,
        val stepsMetal: Array<FloatArray>,
        val stepsAsphalt: Array<FloatArray>,
        val stepsOffice: Array<FloatArray>,
        val wallImpacts: Array<FloatArray>,
        val ricochets: Array<FloatArray>,
        val whizzes: Array<FloatArray>,
        val hitBody: FloatArray,
        val hitHead: FloatArray,
        val bodyThud: FloatArray,
        val rifleClatter: FloatArray,
        val glassShatter: FloatArray,
        val doorSlide: FloatArray,
        val magCheck: FloatArray,
        val hurt: FloatArray,
        val reloadCalm: FloatArray,
        val reloadStressed: FloatArray,
        val dryClick: FloatArray
    )

    @Volatile private var bank: Bank? = null
    private val voicesLock = Any()
    private val voices = ArrayList<ActiveVoice>(18)
    private val maxVoices = 16

    private fun startSynthesis() {
        if (synthStarted) return
        synthStarted = true
        Thread {
            bank = Bank(
                playerIndoorShots = Array(3) { GunSynth.playerShot(GunSynth.RIFLE_556, false, it) },
                playerOutdoorShots = Array(3) { GunSynth.playerShot(GunSynth.RIFLE_556, true, it) },
                akIndoorShots = Array(2) { GunSynth.playerShot(GunSynth.RIFLE_762, false, it + 10) },
                akOutdoorShots = Array(2) { GunSynth.playerShot(GunSynth.RIFLE_762, true, it + 10) },
                shotgunIndoor = GunSynth.playerShot(GunSynth.SHOTGUN_12G, false, 20),
                shotgunOutdoor = GunSynth.playerShot(GunSynth.SHOTGUN_12G, true, 20),
                shotgunPump = GunSynth.shotgunPump(),
                enemyCloseShots = Array(3) { GunSynth.enemyShot(GunSynth.RIFLE_762, false, it) },
                enemyFarShots = Array(3) { GunSynth.enemyShot(GunSynth.RIFLE_762, true, it) },
                casings = Array(3) { GunSynth.casing(it) },
                stepsConcrete = Array(3) { GunSynth.footstep(SurfaceType.CONCRETE, it) },
                stepsMetal = Array(3) { GunSynth.footstep(SurfaceType.METAL, it) },
                stepsAsphalt = Array(3) { GunSynth.footstep(SurfaceType.ASPHALT, it) },
                stepsOffice = Array(3) { GunSynth.footstep(SurfaceType.OFFICE, it) },
                wallImpacts = Array(3) { GunSynth.wallImpact(it) },
                ricochets = Array(2) { GunSynth.ricochet(it) },
                whizzes = Array(2) { GunSynth.whiz(it) },
                hitBody = GunSynth.hitFlesh(false),
                hitHead = GunSynth.hitFlesh(true),
                bodyThud = GunSynth.bodyThud(),
                rifleClatter = GunSynth.rifleClatter(),
                glassShatter = GunSynth.glassShatter(),
                doorSlide = GunSynth.doorSlide(),
                magCheck = GunSynth.magCheckClick(),
                hurt = GunSynth.playerHurt(),
                reloadCalm = GunSynth.reload(false),
                reloadStressed = GunSynth.reload(true),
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
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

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
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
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
            val frames = 512
            val stereoChunk = ShortArray(frames * 2)
            var humPhase = 0.0
            var tinPhase = 0.0
            var breathPhase = 0.0
            var heartTimer = 0.0
            var rainLp = 0f
            var breathLp = 0f
            var muffleL = 0f
            var muffleR = 0f

            while (running) {
                val master = settings.masterVolume
                val sfxVol = settings.sfxVolume * master
                val ambVol = settings.ambienceVolume * master
                val isRain = rainAmbience
                val stress = stressLevel
                val hp = healthRatio
                val muffle = muffleFactor

                for (i in 0 until frames) {
                    val n = rnd.nextFloat() * 2f - 1f
                    humPhase += 2.0 * Math.PI * 50.0 / sampleRate

                    // 1. Ambience (rain outdoors or industrial ballast hum indoors)
                    var amb = if (isRain) {
                        rainLp = rainLp * 0.72f + n * 0.28f
                        rainLp * 0.042f
                    } else {
                        (sin(humPhase) * 0.0042 + n * 0.0025).toFloat()
                    } * ambVol

                    // 2. Realistic procedural breathing when stressed or wounded
                    val breathAmt = ((stress - 0.22f) * 1.1f + (1.0f - hp) * 0.75f).coerceIn(0f, 1f)
                    if (breathAmt > 0.04f && muffle < 0.92f) {
                        val bHz = 0.32 + stress * 0.52
                        breathPhase += 2.0 * Math.PI * bHz / sampleRate
                        val s = sin(breathPhase).toFloat()
                        val env = abs(s) * abs(s)
                        breathLp = breathLp * 0.86f + n * 0.14f
                        amb += breathLp * env * breathAmt * 0.16f * sfxVol
                    }

                    // 3. Low lub-dub heartbeat when wounded or panicking
                    val heartAmt = ((1.0f - hp) * 1.15f + (stress - 0.55f) * 0.9f).coerceIn(0f, 1f)
                    if (heartAmt > 0.08f && muffle < 0.95f) {
                        val beatPeriod = (60.0 / (70.0 + stress * 95.0)).coerceIn(0.36, 0.95)
                        heartTimer += 1.0 / sampleRate
                        if (heartTimer >= beatPeriod) heartTimer -= beatPeriod
                        val t = heartTimer.toFloat()
                        val lub = if (t < 0.11f) sin(2.0 * Math.PI * 52.0 * t).toFloat() * exp(-t * 28f) else 0f
                        val dub = if (t in 0.17f..0.28f) {
                            val dt = t - 0.17f
                            sin(2.0 * Math.PI * 44.0 * dt).toFloat() * exp(-dt * 32f) * 0.72f
                        } else 0f
                        amb += (lub + dub) * heartAmt * 0.28f * sfxVol
                    }

                    // 4. Ear-ringing tinnitus on bullet hit
                    val tin = tinnitus
                    if (tin > 0.005f) {
                        tinPhase += 2.0 * Math.PI * 3650.0 / sampleRate
                        amb += sin(tinPhase).toFloat() * tin * 0.075f * master
                        tinnitus = (tin - 0.000018f).coerceAtLeast(0f)
                    }

                    var mixL = amb
                    var mixR = amb

                    // 5. Mix active spatial stereo voices
                    synchronized(voicesLock) {
                        var idx = voices.size - 1
                        while (idx >= 0) {
                            val v = voices[idx]
                            if (v.pos < v.clip.size) {
                                val sample = v.clip[v.pos++] * sfxVol
                                mixL += sample * v.gainL
                                mixR += sample * v.gainR
                            } else {
                                voices.removeAt(idx)
                            }
                            idx--
                        }
                    }

                    // 6. Optional low-pass muffle during death fall / unconsciousness
                    if (muffle > 0.02f) {
                        val coeff = (0.72f + muffle * 0.25f).coerceIn(0.72f, 0.97f)
                        muffleL = muffleL * coeff + mixL * (1f - coeff)
                        muffleR = muffleR * coeff + mixR * (1f - coeff)
                        mixL = mixL * (1f - muffle) + muffleL * muffle
                        mixR = mixR * (1f - muffle) + muffleR * muffle
                    }

                    val outL = (mixL / (1.0f + abs(mixL) * 0.85f)).coerceIn(-0.98f, 0.98f)
                    val outR = (mixR / (1.0f + abs(mixR) * 0.85f)).coerceIn(-0.98f, 0.98f)
                    stereoChunk[i * 2] = (outL * 32767f).toInt().toShort()
                    stereoChunk[i * 2 + 1] = (outR * 32767f).toInt().toShort()
                }
                try {
                    track.write(stereoChunk, 0, stereoChunk.size)
                } catch (_: Throwable) {
                    break
                }
            }
        }.apply {
            name = "BodycamStereoMixer"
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

    /** pan in [-1 = hard left, 0 = center, +1 = hard right] */
    private fun playClip(clip: FloatArray, gain: Float, pan: Float = 0f) {
        if (!running) return
        val p = pan.coerceIn(-1f, 1f)
        val gL = gain * ((1f - p) * 0.5f + 0.25f).coerceIn(0.15f, 1.0f)
        val gR = gain * ((1f + p) * 0.5f + 0.25f).coerceIn(0.15f, 1.0f)
        synchronized(voicesLock) {
            if (voices.size >= maxVoices) voices.removeAt(0)
            voices.add(ActiveVoice(clip, 0, gL, gR))
        }
    }

    fun playWeaponShot(type: WeaponType) {
        val b = bank ?: return
        when (type) {
            WeaponType.MK18 -> {
                val arr = if (isOutdoor) b.playerOutdoorShots else b.playerIndoorShots
                playClip(arr[rnd.nextInt(arr.size)], 1.0f, 0.05f)
            }
            WeaponType.AK105 -> {
                val arr = if (isOutdoor) b.akOutdoorShots else b.akIndoorShots
                playClip(arr[rnd.nextInt(arr.size)], 1.05f, 0.05f)
            }
            WeaponType.M870 -> {
                playClip(if (isOutdoor) b.shotgunOutdoor else b.shotgunIndoor, 1.15f, 0.05f)
            }
        }
    }

    fun playShotgunPump() {
        val b = bank ?: return
        playClip(b.shotgunPump, 0.65f, 0.1f)
    }

    fun playEnemyShot(distance: Float, pan: Float = 0f) {
        val b = bank ?: return
        val g = (1.0f / (1.0f + distance * 0.085f)).coerceIn(0.14f, 0.80f)
        val arr = if (distance > 12f) b.enemyFarShots else b.enemyCloseShots
        playClip(arr[rnd.nextInt(arr.size)], g, pan)
    }

    fun playCasingClink() {
        val b = bank ?: return
        playClip(b.casings[rnd.nextInt(b.casings.size)], 0.36f, 0.45f)
    }

    fun playFootstep(surface: SurfaceType, sprinting: Boolean) {
        val b = bank ?: return
        val arr = when (surface) {
            SurfaceType.METAL -> b.stepsMetal
            SurfaceType.ASPHALT -> b.stepsAsphalt
            SurfaceType.OFFICE -> b.stepsOffice
            SurfaceType.CONCRETE -> b.stepsConcrete
        }
        lastStepVariant = (lastStepVariant + 1) % arr.size
        playClip(arr[lastStepVariant], if (sprinting) 0.56f else 0.32f, 0f)
    }

    fun playHitConfirm(headshot: Boolean = false) {
        val b = bank ?: return
        playClip(if (headshot) b.hitHead else b.hitBody, if (headshot) 0.92f else 0.72f, 0f)
    }

    fun playBodyThud(distance: Float, pan: Float = 0f) {
        val b = bank ?: return
        val g = (1.0f / (1.0f + distance * 0.14f)).coerceIn(0.15f, 0.75f)
        playClip(b.bodyThud, g, pan)
    }

    fun playRifleClatter(distance: Float, pan: Float = 0f) {
        val b = bank ?: return
        val g = (1.0f / (1.0f + distance * 0.16f)).coerceIn(0.10f, 0.55f)
        playClip(b.rifleClatter, g, pan)
    }

    fun playGlassShatter(distance: Float, pan: Float = 0f) {
        val b = bank ?: return
        val g = (1.0f / (1.0f + distance * 0.10f)).coerceIn(0.20f, 0.85f)
        playClip(b.glassShatter, g, pan)
    }

    fun playDoorSlide() {
        val b = bank ?: return
        playClip(b.doorSlide, 0.68f, 0f)
    }

    fun playMagCheck() {
        val b = bank ?: return
        playClip(b.magCheck, 0.52f, 0.15f)
    }

    fun playWallImpact(distance: Float, pan: Float = 0f) {
        val b = bank ?: return
        val g = (1.0f / (1.0f + distance * 0.13f)).coerceIn(0.12f, 0.55f)
        playClip(b.wallImpacts[rnd.nextInt(b.wallImpacts.size)], g, pan)
        if (rnd.nextFloat() < 0.25f) {
            playClip(b.ricochets[rnd.nextInt(b.ricochets.size)], g * 0.65f, pan)
        }
    }

    fun playBulletWhiz(pan: Float = 0f) {
        val b = bank ?: return
        playClip(b.whizzes[rnd.nextInt(b.whizzes.size)], 0.58f, pan)
    }

    fun playPlayerHurt() {
        val b = bank ?: return
        playClip(b.hurt, 0.92f, 0f)
        tinnitus = (tinnitus + 0.55f).coerceAtMost(0.95f)
    }

    fun playReload(stressed: Boolean) {
        val b = bank ?: return
        playClip(if (stressed) b.reloadStressed else b.reloadCalm, 0.70f, 0.1f)
    }

    fun playDryClick() {
        val b = bank ?: return
        playClip(b.dryClick, 0.48f, 0.1f)
    }
}
