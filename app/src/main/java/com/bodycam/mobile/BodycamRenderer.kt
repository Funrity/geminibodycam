package com.bodycam.mobile

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

enum class GameModeState {
    MAIN_MENU,
    PLAYING,
    PAUSED,
    DYING_FALL,
    SPECTATING,
    ROUND_DEBRIEF
}

data class HudState(
    val mode: GameModeState,
    val mapId: MapId,
    val wave: Int,
    val hostilesLeft: Int,
    val kills: Int,
    val shotsFired: Int,
    val shotsHit: Int,
    val roundTimeSec: Float,
    val sectorVictory: Boolean,
    val unlockedNewMap: Boolean,
    val flashlightOn: Boolean,
    val crouching: Boolean,
    val isAds: Boolean,
    val isReloading: Boolean,
    val magCheckAlpha: Float,
    val magCheckEstimate: String,
    val interactPrompt: String?,
    val spectatorUnitLabel: String,
    val fps: Int,
    val hitMarkerAlpha: Float,
    val hitMarkerHeadshot: Boolean
)

private data class TracerLine(
    val x0: Float, val y0: Float, val z0: Float,
    val x1: Float, val y1: Float, val z1: Float,
    var life: Float,
    val isEnemy: Boolean
)

class BodycamRenderer(
    private val settings: GameSettings,
    private val soundEngine: SoundEngine
) : GLSurfaceView.Renderer {

    companion object {
        private const val TAG = "BodycamRenderer"
        private const val DEG2RAD = (PI / 180.0).toFloat()
        private const val RAD2DEG = (180.0 / PI).toFloat()
    }

    // Inputs written from UI/Sensor thread
    @Volatile var moveInputX: Float = 0f
    @Volatile var moveInputY: Float = 0f
    @Volatile var isFiringInput: Boolean = false
    @Volatile var isAdsInput: Boolean = false
    @Volatile var gameMode: GameModeState = GameModeState.MAIN_MENU
        private set

    private val inputLock = Any()
    private var pendingLookYaw: Float = 0f
    private var pendingLookPitch: Float = 0f
    @Volatile private var pendingReload: Boolean = false
    @Volatile private var pendingMagCheck: Boolean = false
    @Volatile private var pendingInteract: Boolean = false
    @Volatile private var pendingToggleFlash: Boolean = false
    @Volatile private var pendingToggleCrouch: Boolean = false
    @Volatile private var pendingStartMap: MapId? = null
    @Volatile private var pendingRestart: Boolean = false
    @Volatile private var pendingPauseToggle: Boolean? = null
    @Volatile private var pendingReturnToMenu: Boolean = false
    @Volatile private var pendingCycleSpectator: Boolean = false
    @Volatile private var pendingEndSpectator: Boolean = false

    @Volatile var hudState = HudState(
        mode = GameModeState.MAIN_MENU,
        mapId = MapId.WAREHOUSE,
        wave = 1,
        hostilesLeft = 6,
        kills = 0,
        shotsFired = 0,
        shotsHit = 0,
        roundTimeSec = 0f,
        sectorVictory = false,
        unlockedNewMap = false,
        flashlightOn = true,
        crouching = false,
        isAds = false,
        isReloading = false,
        magCheckAlpha = 0f,
        magCheckEstimate = "",
        interactPrompt = null,
        spectatorUnitLabel = "",
        fps = 60,
        hitMarkerAlpha = 0f,
        hitMarkerHeadshot = false
    )

    // Shader programs
    private var sceneProgram = 0
    private var bloodDecalProgram = 0
    private var particleProgram = 0
    private var unlitProgram = 0
    private var postProgram = 0

    // Framebuffer
    private var fboId = 0
    private var fboColorTex = 0
    private var fboDepthRb = 0
    private var fboW = 1
    private var fboH = 1
    private var screenW = 1
    private var screenH = 1
    private var quadVao = 0
    private var lineVao = 0
    private var lineVbo = 0

    // World & Materials
    private var currentMapId: MapId = MapId.WAREHOUSE
    private var level: LevelGeometry? = null
    private lateinit var weaponMeshes: WeaponMeshes
    private lateinit var enemyMeshes: EnemyMeshes

    private var matConcrete: MaterialTextures? = null
    private var matWetFloor: MaterialTextures? = null
    private var matAsphalt: MaterialTextures? = null
    private var matSubwayTile: MaterialTextures? = null
    private var matOfficeWall: MaterialTextures? = null
    private var matMetal: MaterialTextures? = null
    private var matWeapon: MaterialTextures? = null
    private var matPolymer: MaterialTextures? = null
    private var matTacticalCloth: MaterialTextures? = null
    private var matTacticalGear: MaterialTextures? = null

    private val enemySystem = EnemySystem()
    private val bloodSystem = BloodSystem()
    private val stressSystem = StressSystem()
    private val bodycam = BodycamCamera()
    private val tracers = mutableListOf<TracerLine>()
    private val activeColliders = ArrayList<AABB>(64)

    // Matrices
    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val viewProjMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val normalMatrix = FloatArray(9)
    private val lightColorScratch = FloatArray(18)

    // Player physics & weapon state
    private var playerX = 0.0f
    private var playerY = 0.0f // Feet elevation (supports stairs & catwalks!)
    private var playerZ = 16.2f
    private var playerVelY = 0.0f
    private var eyeOffset = 1.56f
    private var currentSurface = SurfaceType.CONCRETE

    private var bodyYaw = 0.0f
    private var bodyPitch = 0.0f
    private var freeAimYaw = 0.0f
    private var freeAimPitch = 0.0f

    private var adsBlend = 0.0f
    private var recoilPitch = 0f
    private var recoilYaw = 0f
    private var recoilBack = 0f
    private var recoilRoll = 0f

    private var reloadTimer = 0f
    private var reloadTotal = 1.5f
    private var reloadStressed = false
    private var magCheckTimer = 0f
    private var magCheckEstimate = ""

    private var stepAccum = 0f
    private var muzzleFlashTimer = 0f
    private var enemyFlashTimer = 0f
    private val enemyFlashPos = floatArrayOf(0f, 1.3f, 0f)
    private var fireCooldown = 0f

    private var health = 100
    private var ammo = 30
    private var reserveAmmo = 120
    private var kills = 0
    private var shotsFired = 0
    private var shotsHit = 0
    private var roundTimeSec = 0f
    private var sectorVictory = false
    private var unlockedNewMap = false
    private var flashlightOn = true
    private var crouching = false
    private var damageFlash = 0f
    private var lensBlood = 0f
    private var hitMarkerAlpha = 0f
    private var hitMarkerHeadshot = false
    private var exposure = 1.28f
    private var simTime = 0f
    private var lastFrameNs = 0L
    private var fpsCounter = 0
    private var fpsTimer = 0f
    private var currentFps = 60

    // Cinematic Death & Spectator state
    private var deathTimer = 0f
    private var deathCamY = 1.5f
    private var deathCamVelY = 0f
    private var deathCamRoll = 0f
    private var deathCamPitch = 0f
    private var deathRollDir = 1f
    private var staticGlitch = 0f
    private var fadeBlack = 0f
    private var spectatorIndex = 0
    private var nearbyDoorPrompt: String? = null

    // Public UI hooks
    fun addTouchLook(dx: Float, dy: Float) {
        if (gameMode != GameModeState.PLAYING) return
        val s = settings.touchSensitivity
        synchronized(inputLock) {
            pendingLookYaw += dx * s
            pendingLookPitch += dy * s
        }
    }

    fun addGyroInput(yawDeltaRad: Float, pitchDeltaRad: Float) {
        if (gameMode != GameModeState.PLAYING) return
        synchronized(inputLock) {
            pendingLookYaw += yawDeltaRad
            pendingLookPitch += pitchDeltaRad
        }
    }

    fun requestReload() { pendingReload = true }
    fun requestMagCheck() { pendingMagCheck = true }
    fun requestInteract() { pendingInteract = true }
    fun requestToggleFlashlight() { pendingToggleFlash = true }
    fun requestToggleCrouch() { pendingToggleCrouch = true }
    fun requestStartMap(mapId: MapId) { pendingStartMap = mapId }
    fun requestRestart() { pendingRestart = true }
    fun requestPause(pause: Boolean) { pendingPauseToggle = pause }
    fun requestReturnToMenu() { pendingReturnToMenu = true }
    fun requestCycleSpectator() { pendingCycleSpectator = true }
    fun requestEndSpectator() { pendingEndSpectator = true }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.03f, 0.035f, 0.04f, 1.0f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)

        sceneProgram = createProgram(ShaderSources.SCENE_VERTEX, ShaderSources.SCENE_FRAGMENT)
        bloodDecalProgram = createProgram(ShaderSources.BLOOD_DECAL_VERTEX, ShaderSources.BLOOD_DECAL_FRAGMENT)
        particleProgram = createProgram(ShaderSources.PARTICLE_VERTEX, ShaderSources.PARTICLE_FRAGMENT)
        unlitProgram = createProgram(ShaderSources.UNLIT_VERTEX, ShaderSources.UNLIT_FRAGMENT)
        postProgram = createProgram(ShaderSources.POST_VERTEX, ShaderSources.POST_FRAGMENT)

        rebuildTextures()

        weaponMeshes = WeaponModel.build()
        enemyMeshes = enemySystem.buildEnemyMeshes()
        bloodSystem.initGL()

        initPostQuad()
        initDynamicLineBuffer()

        loadMap(currentMapId, wave = 1, enterPlaying = false)
        lastFrameNs = System.nanoTime()
    }

    private fun rebuildTextures() {
        matConcrete?.release(); matWetFloor?.release(); matAsphalt?.release()
        matSubwayTile?.release(); matOfficeWall?.release(); matMetal?.release()
        matWeapon?.release(); matPolymer?.release(); matTacticalCloth?.release(); matTacticalGear?.release()

        ProceduralTextures.texSize = settings.getTextureResolution()
        matConcrete = ProceduralTextures.createConcreteWall()
        matWetFloor = ProceduralTextures.createWetFloor()
        matAsphalt = ProceduralTextures.createWetAsphalt()
        matSubwayTile = ProceduralTextures.createSubwayTile()
        matOfficeWall = ProceduralTextures.createOfficePlaster()
        matMetal = ProceduralTextures.createRustedMetal()
        matWeapon = ProceduralTextures.createGunmetal()
        matPolymer = ProceduralTextures.createPolymer()
        matTacticalCloth = ProceduralTextures.createTacticalCloth()
        matTacticalGear = ProceduralTextures.createTacticalGear()
        settings.texturesDirty = false
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        screenW = max(1, width)
        screenH = max(1, height)
        rebuildFramebufferForPreset()
    }

    private fun rebuildFramebufferForPreset() {
        val scale = settings.graphicsPreset.renderScale
        fboW = max(320, (screenW * scale).toInt())
        fboH = max(240, (screenH * scale).toInt())
        createFramebuffer(fboW, fboH)
        bloodSystem.particleBudget = settings.graphicsPreset.maxParticles
        settings.graphicsDirty = false
    }

    override fun onDrawFrame(gl: GL10?) {
        val frameStartNs = System.nanoTime()

        // Apply live graphics & texture quality changes from Settings
        if (settings.texturesDirty) rebuildTextures()
        if (settings.graphicsDirty) rebuildFramebufferForPreset()

        val dt = ((frameStartNs - lastFrameNs) * 1e-9f).coerceIn(0.001f, 0.05f)
        lastFrameNs = frameStartNs
        simTime += dt

        fpsCounter++
        fpsTimer += dt
        if (fpsTimer >= 0.5f) {
            currentFps = (fpsCounter / fpsTimer).toInt()
            fpsCounter = 0
            fpsTimer = 0f
        }

        handlePendingModeRequests()

        if (gameMode != GameModeState.PAUSED) {
            updateSimulation(dt)
        }

        renderSceneToFbo(dt)
        renderBodycamPostProcess()

        val specLabel = if (gameMode == GameModeState.SPECTATING) {
            "CAM-0${(spectatorIndex % 8) + 2} // SECTOR LIVE FEED"
        } else ""

        hudState = HudState(
            mode = gameMode,
            mapId = currentMapId,
            wave = enemySystem.waveNumber,
            hostilesLeft = enemySystem.aliveCount(),
            kills = kills,
            shotsFired = shotsFired,
            shotsHit = shotsHit,
            roundTimeSec = roundTimeSec,
            sectorVictory = sectorVictory,
            unlockedNewMap = unlockedNewMap,
            flashlightOn = flashlightOn,
            crouching = crouching,
            isAds = isAdsInput && reloadTimer <= 0f && magCheckTimer <= 0f,
            isReloading = reloadTimer > 0f,
            magCheckAlpha = (magCheckTimer / 0.4f).coerceIn(0f, 1f),
            magCheckEstimate = magCheckEstimate,
            interactPrompt = nearbyDoorPrompt,
            spectatorUnitLabel = specLabel,
            fps = currentFps,
            hitMarkerAlpha = hitMarkerAlpha,
            hitMarkerHeadshot = hitMarkerHeadshot
        )

        // Real FPS Limiter (30 / 60 / 90 / 120 FPS) for thermal & battery stability
        val targetFps = settings.fpsLimit.coerceIn(30, 120)
        val targetFrameNs = 1_000_000_000L / targetFps
        val elapsedNs = System.nanoTime() - frameStartNs
        val remainNs = targetFrameNs - elapsedNs
        if (remainNs > 1_000_000L) {
            try {
                Thread.sleep(remainNs / 1_000_000L, (remainNs % 1_000_000L).toInt())
            } catch (_: InterruptedException) {
            }
        }
    }

    private fun handlePendingModeRequests() {
        val startMap = pendingStartMap
        if (startMap != null) {
            pendingStartMap = null
            loadMap(startMap, wave = 1, enterPlaying = true)
            return
        }

        if (pendingReturnToMenu) {
            pendingReturnToMenu = false
            gameMode = GameModeState.MAIN_MENU
            isFiringInput = false
            isAdsInput = false
            soundEngine.muffleFactor = 0f
            soundEngine.stressLevel = 0.05f
            soundEngine.healthRatio = 1.0f
            return
        }

        val pauseReq = pendingPauseToggle
        if (pauseReq != null) {
            pendingPauseToggle = null
            if (pauseReq && gameMode == GameModeState.PLAYING) {
                gameMode = GameModeState.PAUSED
                isFiringInput = false
            } else if (!pauseReq && gameMode == GameModeState.PAUSED) {
                gameMode = GameModeState.PLAYING
                lastFrameNs = System.nanoTime()
            }
        }

        if (pendingRestart) {
            pendingRestart = false
            val nextWave = if (sectorVictory) enemySystem.waveNumber + 1 else 1
            resetSession(nextWave, enterPlaying = true)
        }

        if (pendingCycleSpectator) {
            pendingCycleSpectator = false
            if (gameMode == GameModeState.SPECTATING) {
                val aliveIndices = enemySystem.enemies.indices.filter { enemySystem.enemies[it].alive }
                if (aliveIndices.isNotEmpty()) {
                    spectatorIndex = (spectatorIndex + 1) % aliveIndices.size
                    staticGlitch = 0.55f
                }
            }
        }

        if (pendingEndSpectator) {
            pendingEndSpectator = false
            if (gameMode == GameModeState.SPECTATING || gameMode == GameModeState.DYING_FALL) {
                gameMode = GameModeState.ROUND_DEBRIEF
                soundEngine.muffleFactor = 0.15f
                fadeBlack = 0f
            }
        }
    }

    private fun loadMap(mapId: MapId, wave: Int, enterPlaying: Boolean) {
        level?.release()
        currentMapId = mapId
        val built = LevelBuilder.build(mapId)
        level = built
        soundEngine.rainAmbience = built.hasRain
        soundEngine.isOutdoor = built.isOutdoor
        resetSession(wave, enterPlaying)
    }

    private fun resetSession(wave: Int, enterPlaying: Boolean) {
        val lvl = level ?: return
        playerX = lvl.playerSpawnX
        playerY = 0.0f
        playerZ = lvl.playerSpawnZ
        playerVelY = 0f
        eyeOffset = 1.56f
        currentSurface = lvl.baseSurface

        bodyYaw = lvl.playerSpawnYaw
        bodyPitch = 0.0f
        freeAimYaw = 0.0f
        freeAimPitch = 0.0f
        bodycam.reset(bodyYaw, bodyPitch)
        stressSystem.reset()

        health = 100
        ammo = 30
        reserveAmmo = 120
        reloadTimer = 0f
        magCheckTimer = 0f
        adsBlend = 0f
        damageFlash = 0f
        lensBlood = 0f
        hitMarkerAlpha = 0f
        staticGlitch = 0f
        fadeBlack = 0f
        deathTimer = 0f
        sectorVictory = false
        unlockedNewMap = false
        if (wave == 1) {
            kills = 0
            shotsFired = 0
            shotsHit = 0
            roundTimeSec = 0f
        }
        isFiringInput = false
        isAdsInput = false
        tracers.clear()
        bloodSystem.clearAll()

        // Reset interactive doors & breakable glass
        for (d in lvl.doors) { d.isOpen = false; d.openProgress = 0f }
        for (b in lvl.breakables) { b.broken = false; b.hp = 20 }

        enemySystem.spawnWave(wave, lvl.enemySpawns)
        soundEngine.muffleFactor = 0f
        soundEngine.stressLevel = 0.08f
        soundEngine.healthRatio = 1.0f

        gameMode = if (enterPlaying) GameModeState.PLAYING else GameModeState.MAIN_MENU
    }

    private fun rebuildActiveColliders(lvl: LevelGeometry) {
        activeColliders.clear()
        activeColliders.addAll(lvl.colliders)
        for (d in lvl.doors) {
            activeColliders.add(d.currentCollider())
        }
        for (b in lvl.breakables) {
            if (!b.broken) activeColliders.add(b.box)
        }
    }

    private fun sampleGround(lvl: LevelGeometry, x: Float, z: Float, currentY: Float): Pair<Float, SurfaceType> {
        var bestY = 0.0f
        var bestSurf = lvl.baseSurface
        for (zone in lvl.floorZones) {
            val zy = zone.sampleHeight(x, z)
            if (zy != null && zy <= currentY + 0.62f && zy > bestY) {
                bestY = zy
                bestSurf = zone.surface
            }
        }
        return bestY to bestSurf
    }

    private fun computeStereoPan(targetX: Float, targetZ: Float, camX: Float, camZ: Float, yaw: Float): Float {
        val dx = targetX - camX
        val dz = targetZ - camZ
        val len = sqrt(dx * dx + dz * dz).coerceAtLeast(0.01f)
        val rightX = cos(yaw)
        val rightZ = -sin(yaw)
        return ((dx * rightX + dz * rightZ) / len).coerceIn(-1f, 1f)
    }

    private fun updateSimulation(dt: Float) {
        val lvl = level ?: return
        rebuildActiveColliders(lvl)

        // Animate sliding doors
        for (d in lvl.doors) {
            val target = if (d.isOpen) 1f else 0f
            d.openProgress += (target - d.openProgress) * min(1f, dt * 5.2f)
        }

        if (staticGlitch > 0f) staticGlitch = max(0f, staticGlitch - dt * 2.2f)

        // Main menu live panning background
        if (gameMode == GameModeState.MAIN_MENU) {
            bloodSystem.update(dt, playerX, 2.2f, playerZ, !lvl.isOutdoor, activeColliders) {}
            return
        }

        // Update tracers & blood VFX
        val tIter = tracers.iterator()
        while (tIter.hasNext()) {
            val tr = tIter.next()
            tr.life -= dt
            if (tr.life <= 0f) tIter.remove()
        }
        bloodSystem.update(dt, playerX, playerY + eyeOffset, playerZ, !lvl.isOutdoor, activeColliders) {
            soundEngine.playCasingClink()
        }

        // --- CINEMATIC DEATH FALL (No arcade "YOU DIED"!) ---
        if (gameMode == GameModeState.DYING_FALL) {
            deathTimer += dt
            val groundY = sampleGround(lvl, playerX, playerZ, playerY).first
            deathCamVelY -= 11.5f * dt
            deathCamY += deathCamVelY * dt
            if (deathCamY < groundY + 0.18f) {
                if (abs(deathCamVelY) > 1.4f) {
                    soundEngine.playBodyThud(0.5f, 0f)
                    deathCamVelY = -deathCamVelY * 0.22f
                } else {
                    deathCamVelY = 0f
                }
                deathCamY = groundY + 0.18f
            }
            deathCamRoll += (deathRollDir * 1.18f - deathCamRoll) * min(1f, dt * 4.5f)
            deathCamPitch += (0.28f - deathCamPitch) * min(1f, dt * 3.0f)
            soundEngine.muffleFactor = (deathTimer / 2.0f).coerceIn(0f, 0.92f)
            fadeBlack = ((deathTimer - 1.8f) / 1.0f).coerceIn(0f, 0.92f)

            // Keep enemies & ragdolls alive in the world while officer collapses
            enemySystem.update(
                dt, playerX, deathCamY, playerZ, activeColliders,
                onEnemyFired = { _, _, _, _ -> },
                onBodyHitFloor = { bx, bz, hs -> bloodSystem.spawnBloodPool(bx, bz, hs) },
                onRifleClatter = { _, _ -> }
            )

            // Smooth transition into Live Spectator Feed after ~2.8s on floor
            if (deathTimer >= 2.85f) {
                val alive = enemySystem.enemies.indices.filter { enemySystem.enemies[it].alive }
                if (alive.isNotEmpty()) {
                    spectatorIndex = 0
                    staticGlitch = 0.95f
                    fadeBlack = 0f
                    soundEngine.muffleFactor = 0.20f
                    gameMode = GameModeState.SPECTATING
                } else {
                    fadeBlack = 0f
                    soundEngine.muffleFactor = 0.15f
                    gameMode = GameModeState.ROUND_DEBRIEF
                }
            }
            return
        }

        // --- LIVE SPECTATOR FEED (observe remaining units in the sector) ---
        if (gameMode == GameModeState.SPECTATING || gameMode == GameModeState.ROUND_DEBRIEF) {
            enemySystem.update(
                dt, playerX, 1.5f, playerZ, activeColliders,
                onEnemyFired = { _, _, _, _ -> },
                onBodyHitFloor = { bx, bz, hs -> bloodSystem.spawnBloodPool(bx, bz, hs) },
                onRifleClatter = { _, _ -> }
            )
            return
        }

        // --- ACTIVE GAMEPLAY ---
        roundTimeSec += dt

        if (pendingToggleFlash) {
            pendingToggleFlash = false
            flashlightOn = !flashlightOn
            soundEngine.playDryClick()
        }
        if (pendingToggleCrouch) {
            pendingToggleCrouch = false
            crouching = !crouching
        }

        // Context-sensitive Interactive Door check
        var closestDoor: InteractiveDoor? = null
        var closestDoorDist = 2.65f
        for (d in lvl.doors) {
            val dx = d.centerX() - playerX
            val dz = d.centerZ() - playerZ
            val dist = sqrt(dx * dx + dz * dz)
            if (dist < closestDoorDist) {
                closestDoorDist = dist
                closestDoor = d
            }
        }
        nearbyDoorPrompt = closestDoor?.let { if (it.isOpen) "[USE] CLOSE DOOR" else "[USE] OPEN DOOR" }

        if (pendingInteract) {
            pendingInteract = false
            closestDoor?.let { door ->
                door.isOpen = !door.isOpen
                soundEngine.playDoorSlide()
            }
        }

        // Visual Magazine Check (tilts rifle sideways so player sees brass rounds inside windowed PMAG)
        if (pendingMagCheck) {
            pendingMagCheck = false
            if (reloadTimer <= 0f && magCheckTimer <= 0f) {
                magCheckTimer = 1.65f
                soundEngine.playMagCheck()
                magCheckEstimate = when {
                    ammo >= 26 -> "MAG: FULL"
                    ammo >= 18 -> "MAG: ~3/4"
                    ammo >= 10 -> "MAG: ~HALF"
                    ammo >= 1 -> "MAG: LOW"
                    else -> "MAG: EMPTY"
                }
            }
        }
        if (magCheckTimer > 0f) magCheckTimer = max(0f, magCheckTimer - dt)

        // Stress-dependent Reload
        if (pendingReload) {
            pendingReload = false
            if (reloadTimer <= 0f && ammo < 30 && reserveAmmo > 0) {
                magCheckTimer = 0f
                reloadTotal = stressSystem.reloadDurationSec()
                reloadTimer = reloadTotal
                reloadStressed = stressSystem.stress > 0.45f
                soundEngine.playReload(reloadStressed)
            }
        }

        if (reloadTimer > 0f) {
            reloadTimer -= dt
            if (reloadTimer <= 0f) {
                val needed = 30 - ammo
                val take = min(needed, reserveAmmo)
                ammo += take
                reserveAmmo -= take
            }
        }

        if (damageFlash > 0f) damageFlash = max(0f, damageFlash - dt * 1.6f)
        if (lensBlood > 0f) lensBlood = max(0f, lensBlood - dt * 0.085f)
        if (hitMarkerAlpha > 0f) hitMarkerAlpha = max(0f, hitMarkerAlpha - dt * 3.8f)
        if (muzzleFlashTimer > 0f) muzzleFlashTimer = max(0f, muzzleFlashTimer - dt)
        if (enemyFlashTimer > 0f) enemyFlashTimer = max(0f, enemyFlashTimer - dt)
        if (fireCooldown > 0f) fireCooldown = max(0f, fireCooldown - dt)

        // Look input + Free-Aim deadzone (tighter in ADS)
        val dYaw: Float
        val dPitch: Float
        synchronized(inputLock) {
            dYaw = pendingLookYaw
            dPitch = pendingLookPitch
            pendingLookYaw = 0f
            pendingLookPitch = 0f
        }

        val activeAds = isAdsInput && reloadTimer <= 0f && magCheckTimer <= 0f
        adsBlend += ((if (activeAds) 1f else 0f) - adsBlend) * min(1f, dt * 11f)

        val maxFreeYaw = (7.5f - adsBlend * 5.8f) * DEG2RAD
        val maxFreePitch = (5.5f - adsBlend * 4.2f) * DEG2RAD

        val rawFreeYaw = freeAimYaw + dYaw * (0.78f - adsBlend * 0.35f)
        val rawFreePitch = freeAimPitch + dPitch * (0.78f - adsBlend * 0.35f)
        val clampedFreeYaw = rawFreeYaw.coerceIn(-maxFreeYaw, maxFreeYaw)
        val clampedFreePitch = rawFreePitch.coerceIn(-maxFreePitch, maxFreePitch)
        val overflowYaw = rawFreeYaw - clampedFreeYaw
        val overflowPitch = rawFreePitch - clampedFreePitch

        freeAimYaw = clampedFreeYaw
        freeAimPitch = clampedFreePitch

        bodyYaw += overflowYaw + dYaw * (0.34f + adsBlend * 0.45f)
        bodyPitch = (bodyPitch + overflowPitch + dPitch * (0.34f + adsBlend * 0.45f)).coerceIn(-1.18f, 1.18f)

        // Crouch eye height
        val targetEye = if (crouching) 1.02f else 1.56f
        eyeOffset += (targetEye - eyeOffset) * min(1f, dt * 8.5f)

        // Grounded movement + walkable stair ramps + falling/landing impact!
        val mx = moveInputX
        val my = moveInputY
        val mag = sqrt(mx * mx + my * my).coerceAtMost(1f)
        val isSprinting = mag > 0.84f && my > 0.45f && !crouching && !isFiringInput && !activeAds
        val baseSpeed = when {
            crouching -> 1.85f
            activeAds -> 1.95f
            isSprinting -> 4.45f
            else -> 2.85f
        }

        val fwdX = -sin(bodyYaw)
        val fwdZ = -cos(bodyYaw)
        val rightX = cos(bodyYaw)
        val rightZ = -sin(bodyYaw)

        val vx = (fwdX * my + rightX * mx) * baseSpeed
        val vz = (fwdZ * my + rightZ * mx) * baseSpeed

        val nextX = playerX + vx * dt
        if (!collidesPlayer(nextX, playerY, playerZ)) playerX = nextX
        val nextZ = playerZ + vz * dt
        if (!collidesPlayer(playerX, playerY, nextZ)) playerZ = nextZ

        // Vertical elevation & gravity (dropping off catwalk triggers real fall & landing camera compression!)
        val (groundY, surf) = sampleGround(lvl, playerX, playerZ, playerY)
        currentSurface = surf
        if (playerY > groundY + 0.03f) {
            playerVelY -= 14.5f * dt
            playerY += playerVelY * dt
            if (playerY <= groundY) {
                val impactSpeed = abs(playerVelY)
                playerY = groundY
                playerVelY = 0f
                if (impactSpeed > 2.2f) {
                    bodycam.onLandingImpact(impactSpeed)
                    soundEngine.playFootstep(currentSurface, true)
                }
            }
        } else {
            playerY += (groundY - playerY) * min(1f, dt * 18f)
            playerVelY = 0f
        }

        // Update Stress System & sync physiological audio
        stressSystem.update(dt, health, isSprinting, crouching)
        soundEngine.stressLevel = stressSystem.stress
        soundEngine.healthRatio = (health / 100f).coerceIn(0f, 1f)

        // Footsteps & heel-strike dynamic camera impulses
        val speed2d = sqrt(vx * vx + vz * vz)
        if (speed2d > 0.25f && playerY <= groundY + 0.08f) {
            stepAccum += dt * (if (isSprinting) 2.55f else if (crouching) 1.35f else 1.78f)
            if (stepAccum >= 1.0f) {
                stepAccum -= 1.0f
                soundEngine.playFootstep(currentSurface, isSprinting)
                bodycam.onFootstep(isSprinting, crouching)
            }
        }

        // Update physical Spring-Damper Bodycam Camera
        bodycam.update(
            dt = dt,
            bodyYaw = bodyYaw,
            bodyPitch = bodyPitch,
            vx = vx, vz = vz,
            isSprinting = isSprinting,
            isCrouching = crouching,
            isAds = activeAds,
            stress = stressSystem,
            shakeSetting = settings.cameraShakeIntensity
        )

        // Recoil decay
        val recDecay = min(1f, dt * 13.0f)
        recoilPitch += (0f - recoilPitch) * recDecay
        recoilYaw += (0f - recoilYaw) * recDecay
        recoilBack += (0f - recoilBack) * recDecay
        recoilRoll += (0f - recoilRoll) * recDecay

        // Firing
        if (isFiringInput && fireCooldown <= 0f && reloadTimer <= 0f) {
            magCheckTimer = 0f
            if (ammo > 0) {
                fireWeapon(lvl)
            } else {
                fireCooldown = 0.30f
                soundEngine.playDryClick()
                stressSystem.onDryClickEmpty()
                if (reserveAmmo > 0) {
                    reloadTotal = stressSystem.reloadDurationSec()
                    reloadTimer = reloadTotal
                    reloadStressed = stressSystem.stress > 0.45f
                    soundEngine.playReload(reloadStressed)
                }
            }
        }

        val targetExposure = if (muzzleFlashTimer > 0f) 1.72f else if (flashlightOn) 1.28f else 1.44f
        exposure += (targetExposure - exposure) * min(1f, dt * 5.0f)

        // Update Enemies
        enemySystem.update(
            dt = dt,
            playerX = playerX,
            playerY = playerY + eyeOffset,
            playerZ = playerZ,
            colliders = activeColliders,
            onEnemyFired = { ex, ey, ez, hitPlayer ->
                enemyFlashTimer = 0.08f
                enemyFlashPos[0] = ex; enemyFlashPos[1] = ey; enemyFlashPos[2] = ez
                val dist = sqrt((playerX - ex) * (playerX - ex) + (playerZ - ez) * (playerZ - ez))
                val pan = computeStereoPan(ex, ez, playerX, playerZ, bodycam.lagYaw)
                soundEngine.playEnemyShot(dist, pan)
                stressSystem.onEnemyShotNear(dist)

                val spreadX = (Random.nextFloat() - 0.5f) * 0.9f
                val spreadY = (Random.nextFloat() - 0.5f) * 0.6f
                tracers.add(
                    TracerLine(
                        ex, ey, ez,
                        playerX + spreadX, playerY + eyeOffset - 0.15f + spreadY, playerZ,
                        life = 0.09f, isEnemy = true
                    )
                )
                if (hitPlayer) {
                    val dmg = 11 + Random.nextInt(8)
                    health = max(0, health - dmg)
                    damageFlash = 1.0f
                    lensBlood = min(1.0f, lensBlood + 0.32f * settings.damageFxIntensity)
                    soundEngine.playPlayerHurt()
                    stressSystem.onPlayerDamaged(dmg)
                    bodycam.onDamageImpulse(settings.damageFxIntensity)
                    recoilPitch += 0.045f
                    recoilRoll += (Random.nextFloat() - 0.5f) * 0.18f

                    if (health <= 0) {
                        triggerCinematicDeath()
                    }
                } else if (dist < 16f) {
                    soundEngine.playBulletWhiz(pan)
                    stressSystem.onBulletWhiz()
                }
            },
            onBodyHitFloor = { bx, bz, hs ->
                val d = sqrt((playerX - bx) * (playerX - bx) + (playerZ - bz) * (playerZ - bz))
                val pan = computeStereoPan(bx, bz, playerX, playerZ, bodycam.lagYaw)
                soundEngine.playBodyThud(d, pan)
                bloodSystem.spawnBloodPool(bx, bz, hs)
            },
            onRifleClatter = { rx, rz ->
                val d = sqrt((playerX - rx) * (playerX - rx) + (playerZ - rz) * (playerZ - rz))
                val pan = computeStereoPan(rx, rz, playerX, playerZ, bodycam.lagYaw)
                soundEngine.playRifleClatter(d, pan)
            }
        )

        // Check Sector Victory -> unlock next map & transition to minimalist debrief!
        if (health > 0 && enemySystem.aliveCount() == 0) {
            sectorVictory = true
            unlockedNewMap = settings.markMapCompleted(currentMapId, kills)
            isFiringInput = false
            isAdsInput = false
            gameMode = GameModeState.ROUND_DEBRIEF
        }
    }

    private fun triggerCinematicDeath() {
        gameMode = GameModeState.DYING_FALL
        isFiringInput = false
        isAdsInput = false
        deathTimer = 0f
        deathCamY = playerY + eyeOffset
        deathCamVelY = 0.4f
        deathCamRoll = bodycam.outRoll
        deathCamPitch = bodycam.lagPitch
        deathRollDir = if (Random.nextBoolean()) 1f else -1f
    }

    private fun fireWeapon(lvl: LevelGeometry) {
        ammo--
        shotsFired++
        fireCooldown = 0.105f
        muzzleFlashTimer = 0.065f
        soundEngine.playRifleShot()
        stressSystem.onPlayerFired()

        val kickMult = 1.0f - adsBlend * 0.25f
        val randYaw = (Random.nextFloat() - 0.5f) * 0.028f * kickMult
        val randRoll = (Random.nextFloat() - 0.5f) * 0.075f * kickMult
        recoilPitch = min(0.22f, recoilPitch + 0.038f * kickMult)
        recoilYaw += randYaw
        recoilBack = min(0.095f, recoilBack + 0.042f * kickMult)
        recoilRoll += randRoll
        bodyPitch = (bodyPitch + 0.014f * kickMult).coerceIn(-1.18f, 1.18f)
        bodyYaw += randYaw * 0.55f
        bodycam.onWeaponRecoil(kickMult)

        enemySystem.alertAllNear(playerX, playerZ, 30f)

        val aimYaw = bodycam.lagYaw + freeAimYaw + recoilYaw + stressSystem.tremorX
        val aimPitch = bodycam.lagPitch + freeAimPitch + recoilPitch * 0.65f + stressSystem.tremorY
        val dirX = -sin(aimYaw) * cos(aimPitch)
        val dirY = sin(aimPitch)
        val dirZ = -cos(aimYaw) * cos(aimPitch)

        val rightX = cos(aimYaw)
        val rightZ = -sin(aimYaw)
        val eyeY = playerY + eyeOffset

        // Brass casing & barrel smoke
        bloodSystem.spawnBrassCasing(
            ex = playerX + rightX * 0.20f + dirX * 0.26f,
            ey = eyeY - 0.12f,
            ez = playerZ + rightZ * 0.20f + dirZ * 0.26f,
            rightX = rightX, rightZ = rightZ,
            fwdX = dirX, fwdZ = dirZ,
            yaw = aimYaw
        )
        bloodSystem.spawnBarrelSmoke(
            mx = playerX + rightX * 0.12f + dirX * 0.78f,
            my = eyeY - 0.08f + dirY * 0.78f,
            mz = playerZ + rightZ * 0.12f + dirZ * 0.78f,
            dx = dirX, dy = dirY, dz = dirZ
        )

        val originX = playerX
        val originY = eyeY - 0.04f
        val originZ = playerZ
        val maxRange = 56f

        // 1. Check breakable glass windows first!
        for (b in lvl.breakables) {
            if (b.broken) continue
            val gHit = b.box.rayIntersect(originX, originY, originZ, dirX, dirY, dirZ, maxRange)
            if (gHit != null) {
                b.hp -= 25
                if (b.hp <= 0) {
                    b.broken = true
                    bloodSystem.spawnGlassShatter(b.box, dirX, dirZ)
                    val cx = (b.box.minX + b.box.maxX) * 0.5f
                    val cz = (b.box.minZ + b.box.maxZ) * 0.5f
                    val pan = computeStereoPan(cx, cz, playerX, playerZ, bodycam.lagYaw)
                    soundEngine.playGlassShatter(gHit, pan)
                }
            }
        }

        // 2. Raycast static walls & doors
        var wallHit: AABB.RayHit? = null
        var hitDist = maxRange
        for (c in activeColliders) {
            val h = c.rayIntersectWithNormal(originX, originY, originZ, dirX, dirY, dirZ, hitDist)
            if (h != null && h.dist < hitDist) {
                hitDist = h.dist
                wallHit = h
            }
        }

        // 3. Raycast living enemies & ragdolls
        val enemyHit = enemySystem.raycastAll(originX, originY, originZ, dirX, dirY, dirZ, hitDist)
        if (enemyHit != null) {
            hitDist = enemyHit.dist
            if (!enemyHit.isDeadRagdoll) {
                shotsHit++
                hitMarkerAlpha = 1.0f
                hitMarkerHeadshot = enemyHit.isHeadshot
            }
            soundEngine.playHitConfirm(enemyHit.isHeadshot)

            bloodSystem.spawnBloodBurst(
                hx = enemyHit.hx, hy = enemyHit.hy, hz = enemyHit.hz,
                bulletDx = dirX, bulletDy = dirY, bulletDz = dirZ,
                isHeadshot = enemyHit.isHeadshot,
                colliders = activeColliders
            )

            if (enemyHit.dist < 3.6f) {
                lensBlood = min(1.0f, lensBlood + (if (enemyHit.isHeadshot) 0.52f else 0.28f) * settings.damageFxIntensity)
            }

            val killed = enemySystem.applyHit(enemyHit, dirX, dirY, dirZ)
            if (killed) {
                kills++
                stressSystem.onCloseRangeKill(enemyHit.dist)
            }
        } else if (wallHit != null) {
            val wx = originX + dirX * wallHit.dist
            val wy = originY + dirY * wallHit.dist
            val wz = originZ + dirZ * wallHit.dist
            bloodSystem.spawnWallSparks(wx, wy, wz, wallHit.nx, wallHit.ny, wallHit.nz)
            val pan = computeStereoPan(wx, wz, playerX, playerZ, bodycam.lagYaw)
            soundEngine.playWallImpact(wallHit.dist, pan)
        }

        val startX = originX + rightX * 0.14f + dirX * 0.72f
        val startY = originY - 0.11f + dirY * 0.72f
        val startZ = originZ + rightZ * 0.14f + dirZ * 0.72f
        tracers.add(
            TracerLine(
                startX, startY, startZ,
                originX + dirX * hitDist, originY + dirY * hitDist, originZ + dirZ * hitDist,
                life = 0.055f, isEnemy = false
            )
        )
    }

    private fun collidesPlayer(px: Float, py: Float, pz: Float): Boolean {
        val r = 0.42f
        val headY = py + eyeOffset + 0.14f
        for (c in activeColliders) {
            if (c.maxY <= py + 0.25f || c.minY >= headY) continue
            if (px + r > c.minX && px - r < c.maxX && pz + r > c.minZ && pz - r < c.maxZ) {
                return true
            }
        }
        return false
    }

    private fun renderSceneToFbo(dt: Float) {
        val lvl = level ?: return

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
        GLES30.glViewport(0, 0, fboW, fboH)
        GLES30.glDepthMask(true)
        GLES30.glClearColor(lvl.fogColor[0], lvl.fogColor[1], lvl.fogColor[2], 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)

        val aspect = screenW.toFloat() / screenH.toFloat()
        val fov = if (gameMode == GameModeState.PLAYING) bodycam.outFov else 74f
        Matrix.perspectiveM(projMatrix, 0, fov, aspect, 0.06f, 80f)

        // Determine camera position & orientation based on active GameModeState
        val camX: Float
        val camY: Float
        val camZ: Float
        val lookX: Float
        val lookY: Float
        val lookZ: Float
        val camRoll: Float
        val flashOnNow: Boolean

        when (gameMode) {
            GameModeState.MAIN_MENU -> {
                val ang = simTime * 0.14f
                camX = sin(ang) * 9.5f
                camY = 2.65f + sin(simTime * 0.4f) * 0.18f
                camZ = cos(ang) * 9.5f
                val tx = 0f; val ty = 1.4f; val tz = -2.0f
                val dx = tx - camX; val dy = ty - camY; val dz = tz - camZ
                val l = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.01f)
                lookX = dx / l; lookY = dy / l; lookZ = dz / l
                camRoll = -0.025f
                flashOnNow = false
            }
            GameModeState.DYING_FALL -> {
                camX = playerX
                camY = deathCamY
                camZ = playerZ
                lookX = -sin(bodycam.lagYaw) * cos(deathCamPitch)
                lookY = sin(deathCamPitch)
                lookZ = -cos(bodycam.lagYaw) * cos(deathCamPitch)
                camRoll = deathCamRoll
                flashOnNow = flashlightOn
            }
            GameModeState.SPECTATING -> {
                val alive = enemySystem.enemies.filter { it.alive }
                val target = if (alive.isNotEmpty()) alive[spectatorIndex % alive.size] else null
                if (target != null) {
                    // Over-the-shoulder / helmet-cam spectator angle following remaining unit
                    val backX = -sin(target.yaw) * 1.45f + cos(target.yaw) * 0.45f
                    val backZ = -cos(target.yaw) * 1.45f - sin(target.yaw) * 0.45f
                    camX = target.x + backX
                    camY = 1.85f + sin(simTime * 2.2f) * 0.03f
                    camZ = target.z + backZ
                    lookX = sin(target.yaw)
                    lookY = -0.08f
                    lookZ = cos(target.yaw)
                    camRoll = -0.03f + sin(simTime * 1.5f) * 0.015f
                } else {
                    camX = playerX; camY = 2.5f; camZ = playerZ
                    lookX = 0f; lookY = -0.3f; lookZ = -1f; camRoll = 0f
                }
                flashOnNow = true
            }
            else -> {
                val rightX = cos(bodycam.lagYaw)
                val rightZ = -sin(bodycam.lagYaw)
                camX = playerX + rightX * bodycam.outOffsetX
                camY = playerY + eyeOffset + bodycam.outOffsetY
                camZ = playerZ + rightZ * bodycam.outOffsetX

                val effPitch = (bodycam.lagPitch + bodycam.outPitchOffset).coerceIn(-1.25f, 1.25f)
                lookX = -sin(bodycam.lagYaw) * cos(effPitch)
                lookY = sin(effPitch)
                lookZ = -cos(bodycam.lagYaw) * cos(effPitch)
                camRoll = bodycam.outRoll
                flashOnNow = flashlightOn && health > 0
            }
        }

        val camRightX = cos(bodycam.lagYaw)
        val camRightZ = -sin(bodycam.lagYaw)
        val upX = camRightX * sin(camRoll)
        val upY = cos(camRoll)
        val upZ = camRightZ * sin(camRoll)

        Matrix.setLookAtM(
            viewMatrix, 0,
            camX, camY, camZ,
            camX + lookX, camY + lookY, camZ + lookZ,
            upX, upY, upZ
        )
        Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)

        // Flashlight beam
        val aimYaw = bodycam.lagYaw + freeAimYaw + recoilYaw * 0.6f
        val aimPitch = bodycam.lagPitch + freeAimPitch + recoilPitch * 0.5f
        val flashDirX = if (gameMode == GameModeState.PLAYING) -sin(aimYaw) * cos(aimPitch) else lookX
        val flashDirY = if (gameMode == GameModeState.PLAYING) sin(aimPitch) else lookY
        val flashDirZ = if (gameMode == GameModeState.PLAYING) -cos(aimYaw) * cos(aimPitch) else lookZ
        val flashPosX = camX + camRightX * 0.16f + flashDirX * 0.45f
        val flashPosY = camY - 0.12f + flashDirY * 0.45f
        val flashPosZ = camZ + camRightZ * 0.16f + flashDirZ * 0.45f

        // Per-map lights
        System.arraycopy(lvl.lightBaseColors, 0, lightColorScratch, 0, 18)
        val flicker = if (sin(simTime * 37.0f) * sin(simTime * 11.3f) > 0.52f) 0.22f else 1.0f
        val fi = lvl.flickerLightIndex * 3
        if (fi in 0..15) {
            lightColorScratch[fi] *= flicker
            lightColorScratch[fi + 1] *= flicker
            lightColorScratch[fi + 2] *= flicker
        }

        GLES30.glUseProgram(sceneProgram)
        GLES30.glUniformMatrix4fv(uLoc(sceneProgram, "uViewProj"), 1, false, viewProjMatrix, 0)
        GLES30.glUniform3f(uLoc(sceneProgram, "uCamPos"), camX, camY, camZ)
        GLES30.glUniform3f(uLoc(sceneProgram, "uFlashPos"), flashPosX, flashPosY, flashPosZ)
        GLES30.glUniform3f(uLoc(sceneProgram, "uFlashDir"), flashDirX, flashDirY, flashDirZ)
        GLES30.glUniform1f(uLoc(sceneProgram, "uFlashEnabled"), if (flashOnNow) 1.0f else 0.0f)

        val muzzleInt = if (muzzleFlashTimer > 0f) (muzzleFlashTimer / 0.065f) else 0f
        GLES30.glUniform3f(
            uLoc(sceneProgram, "uMuzzlePos"),
            flashPosX + flashDirX * 0.4f, flashPosY + flashDirY * 0.4f, flashPosZ + flashDirZ * 0.4f
        )
        GLES30.glUniform1f(uLoc(sceneProgram, "uMuzzleIntensity"), muzzleInt)

        val eFlashInt = if (enemyFlashTimer > 0f) (enemyFlashTimer / 0.08f) else 0f
        GLES30.glUniform3f(uLoc(sceneProgram, "uEnemyFlashPos"), enemyFlashPos[0], enemyFlashPos[1], enemyFlashPos[2])
        GLES30.glUniform1f(uLoc(sceneProgram, "uEnemyFlashIntensity"), eFlashInt)

        GLES30.glUniform3fv(uLoc(sceneProgram, "uLightPos"), 6, lvl.lightPositions, 0)
        GLES30.glUniform3fv(uLoc(sceneProgram, "uLightColor"), 6, lightColorScratch, 0)
        GLES30.glUniform1i(uLoc(sceneProgram, "uLightCount"), lvl.lightCount)
        GLES30.glUniform1i(uLoc(sceneProgram, "uShadowQuality"), settings.shadowQuality)

        GLES30.glUniform3f(uLoc(sceneProgram, "uSkyColor"), lvl.skyColor[0], lvl.skyColor[1], lvl.skyColor[2])
        GLES30.glUniform3f(uLoc(sceneProgram, "uGroundColor"), lvl.groundColor[0], lvl.groundColor[1], lvl.groundColor[2])
        GLES30.glUniform3f(uLoc(sceneProgram, "uFogColor"), lvl.fogColor[0], lvl.fogColor[1], lvl.fogColor[2])
        GLES30.glUniform1f(uLoc(sceneProgram, "uFogDensity"), lvl.fogDensity)
        GLES30.glUniform1f(uLoc(sceneProgram, "uCeilHeight"), lvl.ceilingHeight)
        GLES30.glUniform1f(uLoc(sceneProgram, "uAlpha"), 1.0f)

        GLES30.glUniform1i(uLoc(sceneProgram, "uAlbedoMap"), 0)
        GLES30.glUniform1i(uLoc(sceneProgram, "uNormalMap"), 1)
        GLES30.glUniform1i(uLoc(sceneProgram, "uRoughMap"), 2)

        // 1. Static Level Geometry
        Matrix.setIdentityM(modelMatrix, 0)
        setModelUniforms(modelMatrix)

        val floorMat = when (lvl.floorStyle) {
            FloorStyle.WET_CONCRETE -> matWetFloor!!
            FloorStyle.WET_ASPHALT -> matAsphalt!!
        }
        val wallMat = when (lvl.wallStyle) {
            WallStyle.CONCRETE -> matConcrete!!
            WallStyle.SUBWAY_TILE -> matSubwayTile!!
            WallStyle.OFFICE_PLASTER -> matOfficeWall!!
        }

        bindMaterial(floorMat, 1f, 1f, 1f, metallic = 0.06f, normalStr = 1.25f)
        lvl.floorMesh.draw()

        bindMaterial(wallMat, 1f, 1f, 1f, metallic = 0.03f, normalStr = 1.35f)
        lvl.wallMesh.draw()

        bindMaterial(matMetal!!, 1f, 1f, 1f, metallic = 0.62f, normalStr = 1.35f)
        lvl.metalMesh.draw()

        // Interactive Sliding Steel Doors
        bindMaterial(matMetal!!, 0.85f, 0.90f, 0.96f, metallic = 0.72f, normalStr = 1.2f)
        for (d in lvl.doors) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, d.centerX(), d.closedY, d.centerZ())
            Matrix.scaleM(modelMatrix, 0, d.halfW, d.height, d.halfD)
            setModelUniforms(modelMatrix)
            lvl.doorUnitMesh.draw()
        }

        // Glowing Overhead Lamps
        Matrix.setIdentityM(modelMatrix, 0)
        setModelUniforms(modelMatrix)
        GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 2.5f)
        GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 0.94f, 0.92f, 0.88f)
        lvl.lampEmissiveMesh.draw()
        GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 0.0f)

        // 2. Articulated Tactical Operators (with distance LOD!)
        renderArticulatedOperators(camX, camZ)

        // 3. Breakable Semi-Transparent Glass Panels
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        bindMaterial(matWeapon!!, 0.45f, 0.68f, 0.74f, metallic = 0.85f, normalStr = 0.3f)
        GLES30.glUniform1f(uLoc(sceneProgram, "uAlpha"), 0.34f)
        for (b in lvl.breakables) {
            if (b.broken) continue
            val cx = (b.box.minX + b.box.maxX) * 0.5f
            val cz = (b.box.minZ + b.box.maxZ) * 0.5f
            val sx = (b.box.maxX - b.box.minX) * 0.5f
            val sy = (b.box.maxY - b.box.minY)
            val sz = (b.box.maxZ - b.box.minZ) * 0.5f
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, cx, b.box.minY, cz)
            Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
            setModelUniforms(modelMatrix)
            lvl.doorUnitMesh.draw()
        }
        GLES30.glUniform1f(uLoc(sceneProgram, "uAlpha"), 1.0f)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)

        // 4. Ejecting 3D Brass Shell Casings
        if (bloodSystem.casings.isNotEmpty()) {
            bindMaterial(matWeapon!!, 1.45f, 1.15f, 0.45f, metallic = 0.92f, normalStr = 0.5f)
            for (c in bloodSystem.casings) {
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, c.x, c.y, c.z)
                Matrix.rotateM(modelMatrix, 0, c.yaw * RAD2DEG, 0f, 1f, 0f)
                Matrix.rotateM(modelMatrix, 0, c.pitch * RAD2DEG, 1f, 0f, 0f)
                setModelUniforms(modelMatrix)
                weaponMeshes.casingMesh.draw()
            }
        }

        // 5. Blood Decals & Expanding Pools
        bloodSystem.renderDecals(
            decalProgram = bloodDecalProgram,
            viewProj = viewProjMatrix,
            camX = camX, camY = camY, camZ = camZ,
            flashPosX = flashPosX, flashPosY = flashPosY, flashPosZ = flashPosZ,
            flashDirX = flashDirX, flashDirY = flashDirY, flashDirZ = flashDirZ,
            flashEnabled = flashOnNow,
            fogColor = lvl.fogColor,
            fogDensity = lvl.fogDensity
        )

        // 6. Blood Spray, Mist, Smoke, Dust Motes & Glass Shards
        bloodSystem.renderParticles(particleProgram, viewProjMatrix, camX, camY, camZ)

        // 7. Laser, Tracers & Rain
        renderUnlitLines(dt, lvl, flashPosX, flashPosY, flashPosZ, flashDirX, flashDirY, flashDirZ, camX, camY, camZ)

        // 8. First-Person Weapon with Multi-Stage Stress Reload & Visual Mag Check
        if (gameMode == GameModeState.PLAYING || gameMode == GameModeState.PAUSED) {
            renderFirstPersonWeapon(camX, camY, camZ, camRoll)
        }
    }

    private fun renderArticulatedOperators(camX: Float, camZ: Float) {
        val lodDistSq = settings.graphicsPreset.lodDistance * settings.graphicsPreset.lodDistance

        for (e in enemySystem.enemies) {
            val r = e.ragdoll
            val dxC = r.px[JointId.CHEST] - camX
            val dzC = r.pz[JointId.CHEST] - camZ
            val farLod = (dxC * dxC + dzC * dzC) > lodDistSq

            val hitTint = if (e.hitFlashTimer > 0f) 1.55f else 1.0f

            val shX = r.px[JointId.SHOULDER_R] - r.px[JointId.SHOULDER_L]
            val shY = r.py[JointId.SHOULDER_R] - r.py[JointId.SHOULDER_L]
            val shZ = r.pz[JointId.SHOULDER_R] - r.pz[JointId.SHOULDER_L]

            val hipX = r.px[JointId.HIP_R] - r.px[JointId.HIP_L]
            val hipY = r.py[JointId.HIP_R] - r.py[JointId.HIP_L]
            val hipZ = r.pz[JointId.HIP_R] - r.pz[JointId.HIP_L]

            // Torso
            BoneMatrixUtil.buildBoneMatrix(
                modelMatrix,
                r.px[JointId.PELVIS], r.py[JointId.PELVIS], r.pz[JointId.PELVIS],
                r.px[JointId.CHEST], r.py[JointId.CHEST], r.pz[JointId.CHEST],
                shX, shY, shZ, scaleYToLength = true
            )
            setModelUniforms(modelMatrix)
            bindMaterial(matTacticalCloth!!, hitTint, 1f, 1f, metallic = 0.05f, normalStr = 1.15f)
            enemyMeshes.torsoClothMesh.draw()
            bindMaterial(matTacticalGear!!, hitTint, 1f, 1f, metallic = 0.12f, normalStr = 1.25f)
            enemyMeshes.torsoGearMesh.draw()

            // Head & Helmet
            BoneMatrixUtil.buildBoneMatrix(
                modelMatrix,
                r.px[JointId.CHEST], r.py[JointId.CHEST], r.pz[JointId.CHEST],
                r.px[JointId.HEAD], r.py[JointId.HEAD], r.pz[JointId.HEAD],
                shX, shY, shZ, scaleYToLength = true
            )
            setModelUniforms(modelMatrix)
            bindMaterial(matPolymer!!, hitTint, 1f, 1f, metallic = 0.05f, normalStr = 0.9f)
            enemyMeshes.headBalaclavaMesh.draw()
            bindMaterial(matTacticalGear!!, hitTint, 1f, 1f, metallic = 0.16f, normalStr = 1.1f)
            enemyMeshes.headHelmetMesh.draw()
            if (e.alive && !farLod) {
                GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 1.55f)
                GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 0.22f, 0.88f, 0.48f)
                enemyMeshes.visorMesh.draw()
                GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 0.0f)
            }

            // Arms
            bindMaterial(matTacticalCloth!!, hitTint, 1f, 1f, metallic = 0.05f, normalStr = 1.1f)
            drawLimb(r, JointId.SHOULDER_L, JointId.ELBOW_L, shX, shY, shZ, enemyMeshes.upperArmMesh)
            drawLimb(r, JointId.SHOULDER_R, JointId.ELBOW_R, shX, shY, shZ, enemyMeshes.upperArmMesh)
            bindMaterial(matTacticalGear!!, hitTint, 1f, 1f, metallic = 0.10f, normalStr = 1.1f)
            drawLimb(r, JointId.ELBOW_L, JointId.HAND_L, shX, shY, shZ, enemyMeshes.forearmMesh)
            drawLimb(r, JointId.ELBOW_R, JointId.HAND_R, shX, shY, shZ, enemyMeshes.forearmMesh)

            // Legs
            bindMaterial(matTacticalCloth!!, hitTint, 1f, 1f, metallic = 0.05f, normalStr = 1.15f)
            drawLimb(r, JointId.HIP_L, JointId.KNEE_L, hipX, hipY, hipZ, enemyMeshes.thighMesh)
            drawLimb(r, JointId.HIP_R, JointId.KNEE_R, hipX, hipY, hipZ, enemyMeshes.thighMesh)
            drawLimb(r, JointId.KNEE_L, JointId.FOOT_L, hipX, hipY, hipZ, enemyMeshes.shinClothMesh)
            drawLimb(r, JointId.KNEE_R, JointId.FOOT_R, hipX, hipY, hipZ, enemyMeshes.shinClothMesh)

            if (!farLod) {
                bindMaterial(matPolymer!!, hitTint, 1f, 1f, metallic = 0.18f, normalStr = 1.15f)
                drawLimb(r, JointId.KNEE_L, JointId.FOOT_L, hipX, hipY, hipZ, enemyMeshes.shinGearMesh)
                drawLimb(r, JointId.KNEE_R, JointId.FOOT_R, hipX, hipY, hipZ, enemyMeshes.shinGearMesh)
            }

            // Enemy Rifle
            if (e.alive) {
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, r.px[JointId.HAND_R], r.py[JointId.HAND_R] + 0.04f, r.pz[JointId.HAND_R])
                Matrix.rotateM(modelMatrix, 0, e.yaw * RAD2DEG, 0f, 1f, 0f)
                setModelUniforms(modelMatrix)

                bindMaterial(matWeapon!!, 1f, 1f, 1f, metallic = 0.72f, normalStr = 1.0f)
                enemyMeshes.rifleMetalMesh.draw()
                bindMaterial(matPolymer!!, 1f, 1f, 1f, metallic = 0.15f, normalStr = 1.0f)
                enemyMeshes.riflePolyMesh.draw()

                if (e.muzzleFlashTimer > 0f) {
                    GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 5.5f)
                    GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 1.0f, 0.74f, 0.30f)
                    enemyMeshes.flashMesh.draw()
                    GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 0.0f)
                }
            } else {
                r.droppedRifle?.let { dr ->
                    BoneMatrixUtil.buildDroppedRifleMatrix(modelMatrix, dr)
                    setModelUniforms(modelMatrix)
                    bindMaterial(matWeapon!!, 1f, 1f, 1f, metallic = 0.72f, normalStr = 1.0f)
                    enemyMeshes.rifleMetalMesh.draw()
                    bindMaterial(matPolymer!!, 1f, 1f, 1f, metallic = 0.15f, normalStr = 1.0f)
                    enemyMeshes.riflePolyMesh.draw()
                }
            }
        }
    }

    private fun drawLimb(
        r: RagdollBody,
        jA: Int, jB: Int,
        hx: Float, hy: Float, hz: Float,
        mesh: MeshBuffer
    ) {
        BoneMatrixUtil.buildBoneMatrix(
            modelMatrix,
            r.px[jA], r.py[jA], r.pz[jA],
            r.px[jB], r.py[jB], r.pz[jB],
            hx, hy, hz, scaleYToLength = true
        )
        setModelUniforms(modelMatrix)
        mesh.draw()
    }

    private fun renderFirstPersonWeapon(camX: Float, camY: Float, camZ: Float, camRoll: Float) {
        GLES30.glUseProgram(sceneProgram)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)

        val swayMult = stressSystem.swayMultiplier() * (1f - adsBlend * 0.55f)
        val breathSwayX = sin(stressSystem.breathCycle * 0.5f) * 0.004f * swayMult + stressSystem.tremorX * 0.5f
        val breathSwayY = cos(stressSystem.breathCycle) * 0.005f * swayMult + stressSystem.tremorY * 0.5f

        // Smooth interpolation between hip/bodycam carry and ADS (aligned with EOTech reticle!)
        val hipX = 0.155f; val hipY = -0.145f; val hipZ = -0.25f
        val adsX = 0.000f; val adsY = -0.074f; val adsZ = -0.17f

        var wx = hipX + (adsX - hipX) * adsBlend + breathSwayX
        var wy = hipY + (adsY - hipY) * adsBlend + breathSwayY
        var wz = hipZ + (adsZ - hipZ) * adsBlend + recoilBack

        var extraRollDeg = 0f
        var extraPitchDeg = 0f
        var extraYawDeg = 0f
        var magDropY = 0f
        var magVisible = true

        // Multi-stage realistic Reload Animation (with stress fumbling!)
        if (reloadTimer > 0f && reloadTotal > 0.01f) {
            val p = 1.0f - (reloadTimer / reloadTotal).coerceIn(0f, 1f) // 0 -> 1
            val fumble = if (reloadStressed) stressSystem.reloadFumble() else 0f

            when {
                // Stage 1: Tilt rifle left & release empty magazine downward
                p < 0.28f -> {
                    val t = p / 0.28f
                    extraRollDeg = t * 44f
                    extraPitchDeg = -t * 14f
                    wx -= t * 0.05f
                    wy -= t * 0.05f
                    magDropY = -t * 0.28f
                }
                // Stage 2: Reach for fresh mag (magazine briefly out of view)
                p < 0.50f -> {
                    extraRollDeg = 44f
                    extraPitchDeg = -14f
                    wx -= 0.05f
                    wy -= 0.05f
                    magVisible = false
                }
                // Stage 3: Seat fresh magazine (with visible hand fumble jitter under high stress!)
                p < 0.80f -> {
                    val t = (p - 0.50f) / 0.30f
                    val jitter = if (fumble > 0.1f && t < 0.72f) {
                        sin(simTime * 42f) * 0.014f * fumble
                    } else 0f
                    extraRollDeg = 44f + sin(simTime * 28f) * 4.5f * fumble
                    extraPitchDeg = -14f
                    wx -= 0.05f - jitter
                    wy -= 0.05f
                    magDropY = -(1f - t) * 0.24f + jitter
                }
                // Stage 4: Rack charging handle & return rifle to ready
                else -> {
                    val t = (p - 0.80f) / 0.20f
                    val boltKick = sin(t * PI.toFloat()) * 0.032f
                    extraRollDeg = (1f - t) * 44f
                    extraPitchDeg = -(1f - t) * 14f + sin(t * PI.toFloat()) * 8f
                    wx -= (1f - t) * 0.05f
                    wy -= (1f - t) * 0.05f
                    wz += boltKick
                }
            }
        } else if (magCheckTimer > 0f) {
            // Physical Mag Check: smoothly rotate rifle sideways so player visually sees the windowed PMAG!
            val env = sin((magCheckTimer / 1.65f) * PI.toFloat()).coerceIn(0f, 1f)
            val smooth = min(1f, env * 2.2f)
            extraRollDeg = 64f * smooth
            extraYawDeg = 22f * smooth
            extraPitchDeg = 12f * smooth
            wx -= 0.095f * smooth
            wy += 0.045f * smooth
            wz += 0.055f * smooth
        }

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, camX, camY, camZ)
        Matrix.rotateM(modelMatrix, 0, (bodycam.lagYaw + freeAimYaw + recoilYaw) * RAD2DEG, 0f, 1f, 0f)
        Matrix.rotateM(modelMatrix, 0, (bodycam.lagPitch + freeAimPitch + recoilPitch) * RAD2DEG, 1f, 0f, 0f)
        Matrix.rotateM(modelMatrix, 0, (camRoll + recoilRoll + freeAimYaw * 0.45f) * RAD2DEG, 0f, 0f, 1f)
        Matrix.translateM(modelMatrix, 0, wx, wy, wz)
        Matrix.rotateM(modelMatrix, 0, extraYawDeg, 0f, 1f, 0f)
        Matrix.rotateM(modelMatrix, 0, extraPitchDeg, 1f, 0f, 0f)
        Matrix.rotateM(modelMatrix, 0, extraRollDeg, 0f, 0f, 1f)
        setModelUniforms(modelMatrix)

        GLES30.glUniform1f(uLoc(sceneProgram, "uAlpha"), 1.0f)

        bindMaterial(matWeapon!!, 1f, 1f, 1f, metallic = 0.78f, normalStr = 1.0f)
        weaponMeshes.metalMesh.draw()

        bindMaterial(matPolymer!!, 1f, 1f, 1f, metallic = 0.14f, normalStr = 1.0f)
        weaponMeshes.polymerMesh.draw()

        bindMaterial(matPolymer!!, 1.12f, 1.06f, 0.96f, metallic = 0.08f, normalStr = 1.2f)
        weaponMeshes.gloveMesh.draw()

        bindMaterial(matTacticalCloth!!, 1f, 1f, 1f, metallic = 0.05f, normalStr = 1.2f)
        weaponMeshes.sleeveMesh.draw()

        // Detachable Magazine + Visible 3D Brass Cartridge Stack inside Windowed PMAG!
        if (magVisible) {
            val savedModel = modelMatrix.copyOf()
            if (abs(magDropY) > 0.001f) {
                Matrix.translateM(modelMatrix, 0, 0f, magDropY, 0f)
                setModelUniforms(modelMatrix)
            }
            bindMaterial(matTacticalGear!!, 1.15f, 1.02f, 0.82f, metallic = 0.10f, normalStr = 1.0f)
            weaponMeshes.magMesh.draw()

            // Draw only the brass cartridge tiers corresponding to real remaining ammo!
            val filledTiers = ((ammo + 5) / 6).coerceIn(0, 5)
            if (filledTiers > 0) {
                bindMaterial(matWeapon!!, 1.65f, 1.32f, 0.48f, metallic = 0.95f, normalStr = 0.4f)
                for (t in 0 until filledTiers) {
                    // Top rounds deplete first; bottom tiers remain until empty
                    val tierIdx = 4 - t
                    weaponMeshes.magRoundMeshes[tierIdx].draw()
                }
            }
            System.arraycopy(savedModel, 0, modelMatrix, 0, 16)
            setModelUniforms(modelMatrix)
        }

        // Tinted holographic glass
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 0.85f)
        GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 0.16f, 0.34f, 0.42f)
        GLES30.glUniform1f(uLoc(sceneProgram, "uAlpha"), 0.24f)
        weaponMeshes.lensMesh.draw()
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUniform1f(uLoc(sceneProgram, "uAlpha"), 1.0f)

        // Glowing holographic reticle
        GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 3.6f)
        GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 1.0f, 0.14f, 0.10f)
        weaponMeshes.reticleMesh.draw()

        if (muzzleFlashTimer > 0f) {
            GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 5.8f)
            GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 1.0f, 0.78f, 0.34f)
            weaponMeshes.muzzleFlashMesh.draw()
        }
        GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 0.0f)
    }

    private fun renderUnlitLines(
        dt: Float,
        lvl: LevelGeometry,
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        camX: Float, camY: Float, camZ: Float
    ) {
        GLES30.glUseProgram(unlitProgram)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
        Matrix.setIdentityM(modelMatrix, 0)
        GLES30.glUniformMatrix4fv(uLoc(unlitProgram, "uModel"), 1, false, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(uLoc(unlitProgram, "uViewProj"), 1, false, viewProjMatrix, 0)

        GLES30.glBindVertexArray(lineVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, lineVbo)

        if (gameMode == GameModeState.PLAYING && reloadTimer <= 0f && magCheckTimer <= 0f) {
            var laserDist = 28f
            for (c in activeColliders) {
                val d = c.rayIntersect(ox, oy, oz, dx, dy, dz, laserDist)
                if (d != null && d < laserDist) laserDist = d
            }
            val eHit = enemySystem.raycastAll(ox, oy, oz, dx, dy, dz, laserDist)
            if (eHit != null && eHit.dist < laserDist) laserDist = eHit.dist

            val pts = floatArrayOf(
                ox, oy, oz,
                ox + dx * laserDist, oy + dy * laserDist, oz + dz * laserDist
            )
            GLES30.glUniform4f(uLoc(unlitProgram, "uColor"), 0.14f, 0.96f, 0.34f, 0.30f)
            drawLineSegment(pts)
        }

        for (tr in tracers) {
            val pts = floatArrayOf(tr.x0, tr.y0, tr.z0, tr.x1, tr.y1, tr.z1)
            if (tr.isEnemy) {
                GLES30.glUniform4f(uLoc(unlitProgram, "uColor"), 1.0f, 0.45f, 0.15f, 0.85f)
            } else {
                GLES30.glUniform4f(uLoc(unlitProgram, "uColor"), 1.0f, 0.92f, 0.65f, 0.78f)
            }
            drawLineSegment(pts)
        }

        if (lvl.hasRain) {
            bloodSystem.updateAndRenderRain(dt, unlitProgram, lineVao, lineVbo, camX, camY, camZ)
        }

        GLES30.glBindVertexArray(0)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun drawLineSegment(pts: FloatArray) {
        val buf = ByteBuffer.allocateDirect(pts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(pts); buf.position(0)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, pts.size * 4, buf)
        GLES30.glLineWidth(2.4f)
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, 2)
    }

    private fun renderBodycamPostProcess() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, screenW, screenH)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        val woundRatio = ((100 - health) / 100f).coerceIn(0f, 1f)
        val dmgScale = settings.damageFxIntensity
        val blur = when (gameMode) {
            GameModeState.DYING_FALL -> (deathTimer / 2.2f).coerceIn(0f, 1f)
            GameModeState.PAUSED, GameModeState.MAIN_MENU -> 0.45f
            else -> (damageFlash * 0.45f + max(0f, woundRatio - 0.55f) * 0.55f) * dmgScale
        }
        val desat = when (gameMode) {
            GameModeState.DYING_FALL -> (0.4f + deathTimer * 0.3f).coerceIn(0f, 0.95f)
            GameModeState.SPECTATING -> 0.35f
            else -> (woundRatio * 0.72f) * dmgScale
        }
        val stressVig = when (gameMode) {
            GameModeState.PLAYING -> (stressSystem.stress * 0.55f + woundRatio * 0.45f) * dmgScale
            GameModeState.DYING_FALL -> 0.85f
            else -> 0.12f
        }

        GLES30.glUseProgram(postProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboColorTex)
        GLES30.glUniform1i(uLoc(postProgram, "uSceneTex"), 0)
        GLES30.glUniform1f(uLoc(postProgram, "uTime"), simTime)
        GLES30.glUniform1f(uLoc(postProgram, "uExposure"), exposure)
        GLES30.glUniform1f(uLoc(postProgram, "uDamage"), damageFlash * dmgScale)
        GLES30.glUniform1f(uLoc(postProgram, "uLensBlood"), lensBlood)
        GLES30.glUniform1f(uLoc(postProgram, "uDistortion"), 0.44f)
        GLES30.glUniform1f(uLoc(postProgram, "uPostEnabled"), if (settings.postProcessEnabled) 1f else 0f)
        GLES30.glUniform1f(uLoc(postProgram, "uBlurAmount"), blur.coerceIn(0f, 1f))
        GLES30.glUniform1f(uLoc(postProgram, "uDesaturate"), desat.coerceIn(0f, 0.95f))
        GLES30.glUniform1f(uLoc(postProgram, "uStressVignette"), stressVig.coerceIn(0f, 1f))
        GLES30.glUniform1f(uLoc(postProgram, "uStaticGlitch"), staticGlitch)
        GLES30.glUniform1f(uLoc(postProgram, "uFadeBlack"), fadeBlack)
        GLES30.glUniform2f(uLoc(postProgram, "uTexelSize"), 1.0f / fboW.toFloat(), 1.0f / fboH.toFloat())

        GLES30.glBindVertexArray(quadVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
        GLES30.glBindVertexArray(0)
    }

    private fun bindMaterial(
        mat: MaterialTextures,
        tintR: Float, tintG: Float, tintB: Float,
        metallic: Float, normalStr: Float
    ) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mat.albedoTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mat.normalTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mat.roughTex)

        GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), tintR, tintG, tintB)
        GLES30.glUniform1f(uLoc(sceneProgram, "uMetallic"), metallic)
        GLES30.glUniform1f(uLoc(sceneProgram, "uNormalStrength"), normalStr)
    }

    private fun setModelUniforms(m: FloatArray) {
        GLES30.glUniformMatrix4fv(uLoc(sceneProgram, "uModel"), 1, false, m, 0)
        normalMatrix[0] = m[0]; normalMatrix[1] = m[1]; normalMatrix[2] = m[2]
        normalMatrix[3] = m[4]; normalMatrix[4] = m[5]; normalMatrix[5] = m[6]
        normalMatrix[6] = m[8]; normalMatrix[7] = m[9]; normalMatrix[8] = m[10]
        GLES30.glUniformMatrix3fv(uLoc(sceneProgram, "uNormalMatrix"), 1, false, normalMatrix, 0)
    }

    private fun createFramebuffer(w: Int, h: Int) {
        if (fboId != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(fboId), 0)
            GLES30.glDeleteTextures(1, intArrayOf(fboColorTex), 0)
            GLES30.glDeleteRenderbuffers(1, intArrayOf(fboDepthRb), 0)
        }

        val fbos = IntArray(1); val texs = IntArray(1); val rbs = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        GLES30.glGenRenderbuffers(1, rbs, 0)

        fboId = fbos[0]; fboColorTex = texs[0]; fboDepthRb = rbs[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboColorTex)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, fboDepthRb)
        GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, w, h)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, fboColorTex, 0)
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, fboDepthRb)

        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            Log.e(TAG, "Framebuffer incomplete: 0x${status.toString(16)}")
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun initPostQuad() {
        val verts = floatArrayOf(
            -1f, -1f, 0f, 0f,
            1f, -1f, 1f, 0f,
            1f, 1f, 1f, 1f,
            -1f, -1f, 0f, 0f,
            1f, 1f, 1f, 1f,
            -1f, 1f, 0f, 1f
        )
        val vaos = IntArray(1); val vbos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(1, vbos, 0)
        quadVao = vaos[0]

        GLES30.glBindVertexArray(quadVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbos[0])
        val buf = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(verts); buf.position(0)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, verts.size * 4, buf, GLES30.GL_STATIC_DRAW)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 4 * 4, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 4 * 4, 2 * 4)
        GLES30.glBindVertexArray(0)
    }

    private fun initDynamicLineBuffer() {
        val vaos = IntArray(1); val vbos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(1, vbos, 0)
        lineVao = vaos[0]; lineVbo = vbos[0]

        GLES30.glBindVertexArray(lineVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, lineVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 6 * 4, null, GLES30.GL_DYNAMIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 3 * 4, 0)
        GLES30.glBindVertexArray(0)
    }

    private fun compileShader(type: Int, src: String): Int {
        val id = GLES30.glCreateShader(type)
        GLES30.glShaderSource(id, src)
        GLES30.glCompileShader(id)
        val status = IntArray(1)
        GLES30.glGetShaderiv(id, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Shader compile error:\n${GLES30.glGetShaderInfoLog(id)}")
        }
        return id
    }

    private fun createProgram(vSrc: String, fSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fSrc)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val status = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Program link error:\n${GLES30.glGetProgramInfoLog(prog)}")
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return prog
    }

    private fun uLoc(program: Int, name: String): Int = GLES30.glGetUniformLocation(program, name)
}
