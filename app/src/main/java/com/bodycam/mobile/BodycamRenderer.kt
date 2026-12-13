package com.bodycam.mobile

import android.content.Context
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
    val weaponType: WeaponType,
    val currentSector: Int,
    val totalSectors: Int,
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
    val radioBannerText: String,
    val radioBannerAlpha: Float,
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
    private val appContext: Context,
    private val settings: GameSettings,
    private val soundEngine: SoundEngine
) : GLSurfaceView.Renderer {

    companion object {
        private const val TAG = "BodycamRenderer"
        private const val DEG2RAD = (PI / 180.0).toFloat()
        private const val RAD2DEG = (180.0 / PI).toFloat()
    }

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
    @Volatile private var pendingSwitchWeapon: Boolean = false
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
        mapId = MapId.INDUSTRIAL,
        weaponType = WeaponType.MK18,
        currentSector = 1,
        totalSectors = 4,
        hostilesLeft = 7,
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
        radioBannerText = "",
        radioBannerAlpha = 0f,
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

    // Assets & Materials
    private var currentMapId: MapId = MapId.INDUSTRIAL
    private var level: LevelGeometry? = null
    private lateinit var allWeapons: AllWeaponMeshes
    private lateinit var enemyMeshes: EnemyMeshes

    private var matConcrete: MaterialTextures? = null
    private var matWetFloor: MaterialTextures? = null
    private var matAsphalt: MaterialTextures? = null
    private var matSubwayTile: MaterialTextures? = null
    private var matOfficeWall: MaterialTextures? = null
    private var matBrick: MaterialTextures? = null
    private var matHospital: MaterialTextures? = null
    private var matMetal: MaterialTextures? = null
    private var matWeapon: MaterialTextures? = null
    private var matPolymer: MaterialTextures? = null
    private var matWood: MaterialTextures? = null
    private var matSkin: MaterialTextures? = null
    private var matTacticalCloth: MaterialTextures? = null
    private var matTacticalGear: MaterialTextures? = null

    private val enemySystem = EnemySystem()
    private val bloodSystem = BloodSystem()
    private val stressSystem = StressSystem()
    private val bodycam = BodycamCamera()
    private val tracers = mutableListOf<TracerLine>()
    private val activeColliders = ArrayList<AABB>(96)
    private val activeOccluders = ArrayList<AABB>(160)

    // Matrices
    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val viewProjMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val normalMatrix = FloatArray(9)
    private val lightColorScratch = FloatArray(18)

    // Player physics
    private var playerX = 0.0f
    private var playerY = 0.0f
    private var playerZ = 24.0f
    private var playerVelY = 0.0f
    private var eyeOffset = 1.56f
    private var currentSurface = SurfaceType.CONCRETE

    private var bodyYaw = 0.0f
    private var bodyPitch = 0.0f
    private var freeAimYaw = 0.0f
    private var freeAimPitch = 0.0f

    // Multi-weapon state
    private var currentWeapon: WeaponType = WeaponType.MK18
    private val weaponAmmo = IntArray(WeaponType.values().size)
    private val weaponReserve = IntArray(WeaponType.values().size)
    private var weaponSwitchTimer = 0f
    private var shotgunPumpDelay = 0f

    private var adsBlend = 0.0f
    private var sprintBlend = 0.0f
    private var recoilPitch = 0f
    private var recoilYaw = 0f
    private var recoilBack = 0f
    private var recoilRoll = 0f

    private var reloadTimer = 0f
    private var reloadTotal = 1.5f
    private var reloadStressed = false
    private var magCheckTimer = 0f
    private var magCheckEstimate = ""
    private var radioBannerText = ""
    private var radioBannerTimer = 0f

    private var stepAccum = 0f
    private var muzzleFlashTimer = 0f
    private var enemyFlashTimer = 0f
    private val enemyFlashPos = floatArrayOf(0f, 1.3f, 0f)
    private var fireCooldown = 0f

    private var health = 100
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

    // Death & Spectator
    private var deathTimer = 0f
    private var deathCamY = 1.5f
    private var deathCamVelY = 0f
    private var deathCamRoll = 0f
    private var deathCamPitch = 0f
    private var deathRollDir = 1f
    private var staticGlitch = 0f
    private var fadeBlack = 0f
    private var spectatorIndex = 0
    private var nearbyInteractPrompt: String? = null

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
    fun requestSwitchWeapon() { pendingSwitchWeapon = true }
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

        allWeapons = WeaponModel.loadAll(appContext)
        enemyMeshes = enemySystem.loadEnemyMeshes(appContext)
        bloodSystem.initGL()

        initPostQuad()
        initDynamicLineBuffer()

        loadMap(currentMapId, enterPlaying = false)
        lastFrameNs = System.nanoTime()
    }

    private fun rebuildTextures() {
        matConcrete?.release(); matWetFloor?.release(); matAsphalt?.release()
        matSubwayTile?.release(); matOfficeWall?.release(); matBrick?.release(); matHospital?.release()
        matMetal?.release(); matWeapon?.release(); matPolymer?.release()
        matWood?.release(); matSkin?.release(); matTacticalCloth?.release(); matTacticalGear?.release()

        ProceduralTextures.texSize = settings.getTextureResolution()
        matConcrete = ProceduralTextures.createConcreteWall()
        matWetFloor = ProceduralTextures.createWetFloor()
        matAsphalt = ProceduralTextures.createWetAsphalt()
        matSubwayTile = ProceduralTextures.createSubwayTile()
        matOfficeWall = ProceduralTextures.createOfficePlaster()
        matBrick = ProceduralTextures.createBrickWall()
        matHospital = ProceduralTextures.createHospitalTile()
        matMetal = ProceduralTextures.createRustedMetal()
        matWeapon = ProceduralTextures.createGunmetal()
        matPolymer = ProceduralTextures.createPolymer()
        matWood = ProceduralTextures.createWood()
        matSkin = ProceduralTextures.createSkin()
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
            weaponType = currentWeapon,
            currentSector = enemySystem.currentSector,
            totalSectors = enemySystem.totalSectors,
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
            radioBannerText = radioBannerText,
            radioBannerAlpha = (radioBannerTimer / 0.7f).coerceIn(0f, 1f),
            interactPrompt = nearbyInteractPrompt,
            spectatorUnitLabel = specLabel,
            fps = currentFps,
            hitMarkerAlpha = hitMarkerAlpha,
            hitMarkerHeadshot = hitMarkerHeadshot
        )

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
            loadMap(startMap, enterPlaying = true)
            return
        }

        if (pendingReturnToMenu) {
            pendingReturnToMenu = false
            gameMode = GameModeState.MAIN_MENU
            isFiringInput = false; isAdsInput = false
            soundEngine.muffleFactor = 0f; soundEngine.stressLevel = 0.05f; soundEngine.healthRatio = 1.0f
            return
        }

        val pauseReq = pendingPauseToggle
        if (pauseReq != null) {
            pendingPauseToggle = null
            if (pauseReq && gameMode == GameModeState.PLAYING) {
                gameMode = GameModeState.PAUSED; isFiringInput = false
            } else if (!pauseReq && gameMode == GameModeState.PAUSED) {
                gameMode = GameModeState.PLAYING; lastFrameNs = System.nanoTime()
            }
        }

        if (pendingRestart) {
            pendingRestart = false
            resetSession(enterPlaying = true)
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

    private fun loadMap(mapId: MapId, enterPlaying: Boolean) {
        level?.release()
        currentMapId = mapId
        val built = LevelBuilder.build(mapId)
        level = built
        soundEngine.rainAmbience = built.hasRain
        soundEngine.isOutdoor = built.isOutdoor
        resetSession(enterPlaying)
    }

    private fun resetSession(enterPlaying: Boolean) {
        val lvl = level ?: return
        playerX = lvl.playerSpawnX
        playerY = 0.0f
        playerZ = lvl.playerSpawnZ
        playerVelY = 0f
        eyeOffset = 1.56f
        currentSurface = lvl.baseSurface

        bodyYaw = lvl.playerSpawnYaw; bodyPitch = 0.0f
        freeAimYaw = 0.0f; freeAimPitch = 0.0f
        bodycam.reset(bodyYaw, bodyPitch)
        stressSystem.reset()

        health = 100
        currentWeapon = WeaponType.MK18
        for (w in WeaponType.values()) {
            weaponAmmo[w.ordinal] = w.magCapacity
            weaponReserve[w.ordinal] = w.startingReserve
        }
        reloadTimer = 0f; magCheckTimer = 0f; weaponSwitchTimer = 0f; shotgunPumpDelay = 0f
        adsBlend = 0f; sprintBlend = 0f
        damageFlash = 0f; lensBlood = 0f; hitMarkerAlpha = 0f
        staticGlitch = 0f; fadeBlack = 0f; deathTimer = 0f
        sectorVictory = false; unlockedNewMap = false
        kills = 0; shotsFired = 0; shotsHit = 0; roundTimeSec = 0f
        isFiringInput = false; isAdsInput = false
        tracers.clear(); bloodSystem.clearAll()

        for (d in lvl.doors) { d.isOpen = false; d.openProgress = 0f }
        for (b in lvl.breakables) { b.broken = false; b.hp = 20 }
        for (c in lvl.ammoCrates) { c.usesLeft = 3 }

        rebuildActiveColliders(lvl)
        enemySystem.startMapOperation(lvl.sectors, lvl.mapId.primaryFaction, lvl.mapId.secondaryFaction, activeColliders, playerX, playerZ)
        soundEngine.muffleFactor = 0f; soundEngine.stressLevel = 0.08f; soundEngine.healthRatio = 1.0f

        if (enterPlaying) {
            radioBannerText = "SECTOR 1/${lvl.sectors.size} // CLEAR ALL HOSTILES"
            radioBannerTimer = 3.2f
        }
        gameMode = if (enterPlaying) GameModeState.PLAYING else GameModeState.MAIN_MENU
    }

    private fun rebuildActiveColliders(lvl: LevelGeometry) {
        activeColliders.clear()
        activeColliders.addAll(lvl.colliders)
        for (d in lvl.doors) activeColliders.add(d.currentCollider())
        for (b in lvl.breakables) if (!b.broken) activeColliders.add(b.box)

        // Full occluders include EVERY solid floor slab, stair, catwalk, lintel & roof for LOS and bullets!
        activeOccluders.clear()
        activeOccluders.addAll(activeColliders)
        activeOccluders.addAll(lvl.extraOccluders)
    }

    private fun sampleGround(lvl: LevelGeometry, x: Float, z: Float, currentY: Float): Pair<Float, SurfaceType> {
        var bestY = 0.0f
        var bestSurf = lvl.baseSurface
        for (zone in lvl.floorZones) {
            val zy = zone.sampleHeight(x, z)
            if (zy != null && zy <= currentY + 0.62f && zy > bestY) {
                bestY = zy; bestSurf = zone.surface
            }
        }
        return bestY to bestSurf
    }

    private fun computeStereoPan(targetX: Float, targetZ: Float, camX: Float, camZ: Float, yaw: Float): Float {
        val dx = targetX - camX; val dz = targetZ - camZ
        val len = sqrt(dx * dx + dz * dz).coerceAtLeast(0.01f)
        return ((dx * cos(yaw) + dz * (-sin(yaw))) / len).coerceIn(-1f, 1f)
    }

    private fun updateSimulation(dt: Float) {
        val lvl = level ?: return
        rebuildActiveColliders(lvl)

        for (d in lvl.doors) {
            val target = if (d.isOpen) 1f else 0f
            d.openProgress += (target - d.openProgress) * min(1f, dt * 5.2f)
        }

        if (staticGlitch > 0f) staticGlitch = max(0f, staticGlitch - dt * 2.2f)
        if (radioBannerTimer > 0f) radioBannerTimer = max(0f, radioBannerTimer - dt)

        if (gameMode == GameModeState.MAIN_MENU) {
            bloodSystem.update(dt, playerX, 2.2f, playerZ, !lvl.isOutdoor, activeColliders) {}
            return
        }

        val tIter = tracers.iterator()
        while (tIter.hasNext()) {
            val tr = tIter.next(); tr.life -= dt
            if (tr.life <= 0f) tIter.remove()
        }
        bloodSystem.update(dt, playerX, playerY + eyeOffset, playerZ, !lvl.isOutdoor, activeColliders) {
            soundEngine.playCasingClink()
        }

        if (gameMode == GameModeState.DYING_FALL) {
            deathTimer += dt
            val groundY = sampleGround(lvl, playerX, playerZ, playerY).first
            deathCamVelY -= 11.5f * dt
            deathCamY += deathCamVelY * dt
            if (deathCamY < groundY + 0.18f) {
                if (abs(deathCamVelY) > 1.4f) {
                    soundEngine.playBodyThud(0.5f, 0f)
                    deathCamVelY = -deathCamVelY * 0.22f
                } else deathCamVelY = 0f
                deathCamY = groundY + 0.18f
            }
            deathCamRoll += (deathRollDir * 1.18f - deathCamRoll) * min(1f, dt * 4.5f)
            deathCamPitch += (0.28f - deathCamPitch) * min(1f, dt * 3.0f)
            soundEngine.muffleFactor = (deathTimer / 2.0f).coerceIn(0f, 0.92f)
            fadeBlack = ((deathTimer - 1.8f) / 1.0f).coerceIn(0f, 0.92f)

            enemySystem.update(
                dt, playerX, deathCamY, playerZ, 0f, activeColliders, activeOccluders,
                onEnemyFired = { _ -> },
                onBodyHitFloor = { bx, bz, hs -> bloodSystem.spawnBloodPool(bx, bz, hs) },
                onRifleClatter = { _, _ -> }
            )

            if (deathTimer >= 2.85f) {
                val alive = enemySystem.enemies.indices.filter { enemySystem.enemies[it].alive }
                if (alive.isNotEmpty()) {
                    spectatorIndex = 0; staticGlitch = 0.95f; fadeBlack = 0f; soundEngine.muffleFactor = 0.20f
                    gameMode = GameModeState.SPECTATING
                } else {
                    fadeBlack = 0f; soundEngine.muffleFactor = 0.15f; gameMode = GameModeState.ROUND_DEBRIEF
                }
            }
            return
        }

        if (gameMode == GameModeState.SPECTATING || gameMode == GameModeState.ROUND_DEBRIEF) {
            enemySystem.update(
                dt, playerX, 1.5f, playerZ, 0f, activeColliders, activeOccluders,
                onEnemyFired = { _ -> },
                onBodyHitFloor = { bx, bz, hs -> bloodSystem.spawnBloodPool(bx, bz, hs) },
                onRifleClatter = { _, _ -> }
            )
            return
        }

        // --- ACTIVE GAMEPLAY ---
        roundTimeSec += dt

        if (pendingToggleFlash) { pendingToggleFlash = false; flashlightOn = !flashlightOn; soundEngine.playDryClick() }
        if (pendingToggleCrouch) { pendingToggleCrouch = false; crouching = !crouching }

        // Weapon Switch (MK18 -> AK-105 -> M870)
        if (pendingSwitchWeapon) {
            pendingSwitchWeapon = false
            reloadTimer = 0f; magCheckTimer = 0f; shotgunPumpDelay = 0f
            currentWeapon = currentWeapon.next()
            weaponSwitchTimer = 0.42f
            soundEngine.playMagCheck()
            radioBannerText = currentWeapon.fullName
            radioBannerTimer = 1.6f
        }
        if (weaponSwitchTimer > 0f) weaponSwitchTimer = max(0f, weaponSwitchTimer - dt)

        // Delayed shotgun pump rack sound after firing M870
        if (shotgunPumpDelay > 0f) {
            shotgunPumpDelay -= dt
            if (shotgunPumpDelay <= 0f) soundEngine.playShotgunPump()
        }

        // Context-sensitive Interactive Door OR Ammo Resupply Crate
        var closestDoor: InteractiveDoor? = null
        var closestDoorDist = 2.7f
        for (d in lvl.doors) {
            val dist = sqrt((d.centerX() - playerX) * (d.centerX() - playerX) + (d.centerZ() - playerZ) * (d.centerZ() - playerZ))
            if (dist < closestDoorDist) { closestDoorDist = dist; closestDoor = d }
        }
        var closestCrate: AmmoResupplyCrate? = null
        var closestCrateDist = 2.6f
        for (cr in lvl.ammoCrates) {
            if (cr.usesLeft <= 0) continue
            val dist = sqrt((cr.x - playerX) * (cr.x - playerX) + (cr.z - playerZ) * (cr.z - playerZ))
            if (dist < closestCrateDist) { closestCrateDist = dist; closestCrate = cr }
        }

        nearbyInteractPrompt = when {
            closestCrate != null && closestCrateDist <= closestDoorDist -> "[USE] RESUPPLY AMMO"
            closestDoor != null -> if (closestDoor.isOpen) "[USE] CLOSE DOOR" else "[USE] OPEN DOOR"
            else -> null
        }

        if (pendingInteract) {
            pendingInteract = false
            if (closestCrate != null && closestCrateDist <= closestDoorDist) {
                closestCrate.usesLeft--
                for (w in WeaponType.values()) {
                    weaponReserve[w.ordinal] = min(w.startingReserve * 2, weaponReserve[w.ordinal] + w.magCapacity * 2)
                }
                health = min(100, health + 35)
                soundEngine.playReload(false)
                radioBannerText = "AMMO & MEDKIT RESUPPLIED"
                radioBannerTimer = 2.2f
            } else closestDoor?.let { door ->
                door.isOpen = !door.isOpen
                soundEngine.playDoorSlide()
                enemySystem.notifySound(door.centerX(), door.centerZ(), 12f)
            }
        }

        val wIdx = currentWeapon.ordinal
        val curAmmo = weaponAmmo[wIdx]
        val curRes = weaponReserve[wIdx]

        // Physical Mag Check / Weapon Inspect
        if (pendingMagCheck) {
            pendingMagCheck = false
            if (reloadTimer <= 0f && magCheckTimer <= 0f && weaponSwitchTimer <= 0f) {
                magCheckTimer = 1.65f
                soundEngine.playMagCheck()
                val ratio = curAmmo / currentWeapon.magCapacity.toFloat()
                magCheckEstimate = when {
                    ratio >= 0.85f -> "${currentWeapon.shortName}: FULL"
                    ratio >= 0.60f -> "${currentWeapon.shortName}: ~3/4"
                    ratio >= 0.35f -> "${currentWeapon.shortName}: ~HALF"
                    curAmmo >= 1 -> "${currentWeapon.shortName}: LOW"
                    else -> "${currentWeapon.shortName}: EMPTY"
                }
            }
        }
        if (magCheckTimer > 0f) magCheckTimer = max(0f, magCheckTimer - dt)

        // Stress-dependent Reload
        if (pendingReload) {
            pendingReload = false
            if (reloadTimer <= 0f && curAmmo < currentWeapon.magCapacity && curRes > 0) {
                magCheckTimer = 0f
                reloadTotal = currentWeapon.reloadBaseSec + (stressSystem.stress * stressSystem.stress) * 0.90f
                reloadTimer = reloadTotal
                reloadStressed = stressSystem.stress > 0.45f
                soundEngine.playReload(reloadStressed)
            }
        }

        if (reloadTimer > 0f) {
            reloadTimer -= dt
            if (reloadTimer <= 0f) {
                val needed = currentWeapon.magCapacity - weaponAmmo[wIdx]
                val take = min(needed, weaponReserve[wIdx])
                weaponAmmo[wIdx] += take
                weaponReserve[wIdx] -= take
            }
        }

        if (damageFlash > 0f) damageFlash = max(0f, damageFlash - dt * 1.6f)
        if (lensBlood > 0f) lensBlood = max(0f, lensBlood - dt * 0.085f)
        if (hitMarkerAlpha > 0f) hitMarkerAlpha = max(0f, hitMarkerAlpha - dt * 3.8f)
        if (muzzleFlashTimer > 0f) muzzleFlashTimer = max(0f, muzzleFlashTimer - dt)
        if (enemyFlashTimer > 0f) enemyFlashTimer = max(0f, enemyFlashTimer - dt)
        if (fireCooldown > 0f) fireCooldown = max(0f, fireCooldown - dt)

        val dYaw: Float; val dPitch: Float
        synchronized(inputLock) {
            dYaw = pendingLookYaw; dPitch = pendingLookPitch
            pendingLookYaw = 0f; pendingLookPitch = 0f
        }

        val activeAds = isAdsInput && reloadTimer <= 0f && magCheckTimer <= 0f && weaponSwitchTimer <= 0f
        adsBlend += ((if (activeAds) 1f else 0f) - adsBlend) * min(1f, dt * 11f)

        val maxFreeYaw = (7.5f - adsBlend * 5.8f) * DEG2RAD
        val maxFreePitch = (5.5f - adsBlend * 4.2f) * DEG2RAD

        val rawFreeYaw = freeAimYaw + dYaw * (0.78f - adsBlend * 0.35f)
        val rawFreePitch = freeAimPitch + dPitch * (0.78f - adsBlend * 0.35f)
        val clampedFreeYaw = rawFreeYaw.coerceIn(-maxFreeYaw, maxFreeYaw)
        val clampedFreePitch = rawFreePitch.coerceIn(-maxFreePitch, maxFreePitch)
        val overflowYaw = rawFreeYaw - clampedFreeYaw
        val overflowPitch = rawFreePitch - clampedFreePitch

        freeAimYaw = clampedFreeYaw; freeAimPitch = clampedFreePitch
        bodyYaw += overflowYaw + dYaw * (0.34f + adsBlend * 0.45f)
        bodyPitch = (bodyPitch + overflowPitch + dPitch * (0.34f + adsBlend * 0.45f)).coerceIn(-1.18f, 1.18f)

        val targetEye = if (crouching) 1.02f else 1.56f
        eyeOffset += (targetEye - eyeOffset) * min(1f, dt * 8.5f)

        val mx = moveInputX; val my = moveInputY
        val mag = sqrt(mx * mx + my * my).coerceAtMost(1f)
        val isSprinting = mag > 0.84f && my > 0.45f && !crouching && !isFiringInput && !activeAds
        sprintBlend += ((if (isSprinting) 1f else 0f) - sprintBlend) * min(1f, dt * 8.5f)

        val baseSpeed = when {
            crouching -> 1.85f
            activeAds -> 1.95f
            isSprinting -> 4.55f
            else -> 2.90f
        }

        val fwdX = -sin(bodyYaw); val fwdZ = -cos(bodyYaw)
        val rightX = cos(bodyYaw); val rightZ = -sin(bodyYaw)
        val vx = (fwdX * my + rightX * mx) * baseSpeed
        val vz = (fwdZ * my + rightZ * mx) * baseSpeed

        val nextX = playerX + vx * dt
        if (!collidesPlayer(nextX, playerY, playerZ)) playerX = nextX
        val nextZ = playerZ + vz * dt
        if (!collidesPlayer(playerX, playerY, nextZ)) playerZ = nextZ

        val (groundY, surf) = sampleGround(lvl, playerX, playerZ, playerY)
        currentSurface = surf
        if (playerY > groundY + 0.03f) {
            playerVelY -= 14.5f * dt
            playerY += playerVelY * dt
            if (playerY <= groundY) {
                val impactSpeed = abs(playerVelY)
                playerY = groundY; playerVelY = 0f
                if (impactSpeed > 2.2f) {
                    bodycam.onLandingImpact(impactSpeed)
                    soundEngine.playFootstep(currentSurface, true)
                }
            }
        } else {
            playerY += (groundY - playerY) * min(1f, dt * 18f)
            playerVelY = 0f
        }

        stressSystem.update(dt, health, isSprinting, crouching)
        soundEngine.stressLevel = stressSystem.stress
        soundEngine.healthRatio = (health / 100f).coerceIn(0f, 1f)

        val speed2d = sqrt(vx * vx + vz * vz)
        if (speed2d > 0.25f && playerY <= groundY + 0.08f) {
            stepAccum += dt * (if (isSprinting) 2.55f else if (crouching) 1.35f else 1.78f)
            if (stepAccum >= 1.0f) {
                stepAccum -= 1.0f
                soundEngine.playFootstep(currentSurface, isSprinting)
                bodycam.onFootstep(isSprinting, crouching)
                val stepNoiseRadius = when {
                    isSprinting -> 12.5f
                    crouching -> 2.2f
                    else -> 6.5f
                }
                enemySystem.notifySound(playerX, playerZ, stepNoiseRadius)
            }
        }

        bodycam.update(dt, bodyYaw, bodyPitch, vx, vz, isSprinting, crouching, activeAds, stressSystem, settings.cameraShakeIntensity)

        val recDecay = min(1f, dt * 12.5f)
        recoilPitch += (0f - recoilPitch) * recDecay
        recoilYaw += (0f - recoilYaw) * recDecay
        recoilBack += (0f - recoilBack) * recDecay
        recoilRoll += (0f - recoilRoll) * recDecay

        if (isFiringInput && fireCooldown <= 0f && reloadTimer <= 0f && weaponSwitchTimer <= 0f) {
            magCheckTimer = 0f
            if (weaponAmmo[wIdx] > 0) {
                fireWeapon(lvl)
            } else {
                fireCooldown = 0.30f
                soundEngine.playDryClick()
                stressSystem.onDryClickEmpty()
                if (weaponReserve[wIdx] > 0) {
                    reloadTotal = currentWeapon.reloadBaseSec + (stressSystem.stress * stressSystem.stress) * 0.90f
                    reloadTimer = reloadTotal
                    reloadStressed = stressSystem.stress > 0.45f
                    soundEngine.playReload(reloadStressed)
                }
            }
        }

        val targetExposure = if (muzzleFlashTimer > 0f) 1.72f else if (flashlightOn) 1.28f else 1.44f
        exposure += (targetExposure - exposure) * min(1f, dt * 5.0f)

        enemySystem.update(
            dt = dt, playerX = playerX, playerY = playerY + eyeOffset, playerZ = playerZ, playerSpeed = speed2d,
            colliders = activeColliders, occluders = activeOccluders,
            onEnemyFired = { shot ->
                enemyFlashTimer = 0.08f
                enemyFlashPos[0] = shot.startX; enemyFlashPos[1] = shot.startY; enemyFlashPos[2] = shot.startZ
                val dist = sqrt((playerX - shot.startX) * (playerX - shot.startX) + (playerZ - shot.startZ) * (playerZ - shot.startZ))
                val pan = computeStereoPan(shot.startX, shot.startZ, playerX, playerZ, bodycam.lagYaw)
                soundEngine.playEnemyShot(dist, pan)
                stressSystem.onEnemyShotNear(dist)

                // Tracer strictly follows raycasted bullet path & stops at walls!
                tracers.add(
                    TracerLine(
                        shot.startX, shot.startY, shot.startZ,
                        shot.endX, shot.endY, shot.endZ,
                        life = 0.085f, isEnemy = true
                    )
                )
                if (shot.hitPlayer) {
                    val dmg = 10 + Random.nextInt(8)
                    health = max(0, health - dmg)
                    damageFlash = 1.0f
                    lensBlood = min(1.0f, lensBlood + 0.32f * settings.damageFxIntensity)
                    soundEngine.playPlayerHurt()
                    stressSystem.onPlayerDamaged(dmg)
                    bodycam.onDamageImpulse(settings.damageFxIntensity)
                    recoilPitch += 0.045f; recoilRoll += (Random.nextFloat() - 0.5f) * 0.18f
                    if (health <= 0) triggerCinematicDeath()
                } else {
                    if (shot.hitWall) {
                        bloodSystem.spawnWallSparks(shot.endX, shot.endY, shot.endZ, shot.wallNx, shot.wallNy, shot.wallNz)
                        val wDist = sqrt((playerX - shot.endX) * (playerX - shot.endX) + (playerZ - shot.endZ) * (playerZ - shot.endZ))
                        soundEngine.playWallImpact(wDist, computeStereoPan(shot.endX, shot.endZ, playerX, playerZ, bodycam.lagYaw))
                    }
                    if (dist < 16f && !shot.hitWall) {
                        soundEngine.playBulletWhiz(pan)
                        stressSystem.onBulletWhiz()
                    }
                }
            },
            onBodyHitFloor = { bx, bz, hs ->
                val d = sqrt((playerX - bx) * (playerX - bx) + (playerZ - bz) * (playerZ - bz))
                soundEngine.playBodyThud(d, computeStereoPan(bx, bz, playerX, playerZ, bodycam.lagYaw))
                bloodSystem.spawnBloodPool(bx, bz, hs)
            },
            onRifleClatter = { rx, rz ->
                val d = sqrt((playerX - rx) * (playerX - rx) + (playerZ - rz) * (playerZ - rz))
                soundEngine.playRifleClatter(d, computeStereoPan(rx, rz, playerX, playerZ, bodycam.lagYaw))
            }
        )

        // Multi-Sector Tactical Sweep Progression (10-15 min full-map operations!)
        if (health > 0 && enemySystem.aliveCount() == 0) {
            if (enemySystem.currentSector < lvl.sectors.size) {
                val nextIdx = enemySystem.currentSector
                enemySystem.advanceToSector(nextIdx, lvl.sectors[nextIdx], lvl.mapId.primaryFaction, lvl.mapId.secondaryFaction, activeColliders, playerX, playerZ)
                health = min(100, health + 20)
                radioBannerText = "SECTOR ${nextIdx}/${lvl.sectors.size} CLEARED // PUSH TO SECTOR ${nextIdx + 1}"
                radioBannerTimer = 4.0f
            } else {
                sectorVictory = true
                unlockedNewMap = settings.markMapCompleted(currentMapId, kills)
                isFiringInput = false; isAdsInput = false
                gameMode = GameModeState.ROUND_DEBRIEF
            }
        }
    }

    private fun triggerCinematicDeath() {
        gameMode = GameModeState.DYING_FALL
        isFiringInput = false; isAdsInput = false
        deathTimer = 0f; deathCamY = playerY + eyeOffset; deathCamVelY = 0.4f
        deathCamRoll = bodycam.outRoll; deathCamPitch = bodycam.lagPitch
        deathRollDir = if (Random.nextBoolean()) 1f else -1f
    }

    private fun fireWeapon(lvl: LevelGeometry) {
        val w = currentWeapon
        weaponAmmo[w.ordinal]--
        shotsFired++
        fireCooldown = w.fireIntervalSec
        muzzleFlashTimer = if (w == WeaponType.M870) 0.085f else 0.065f
        soundEngine.playWeaponShot(w)
        if (w == WeaponType.M870) shotgunPumpDelay = 0.24f
        stressSystem.onPlayerFired()

        val kickMult = 1.0f - adsBlend * 0.25f
        val randYaw = (Random.nextFloat() - 0.5f) * 0.028f * kickMult
        val randRoll = (Random.nextFloat() - 0.5f) * 0.075f * kickMult
        recoilPitch = min(0.28f, recoilPitch + w.recoilPitchKick * kickMult)
        recoilYaw += randYaw
        recoilBack = min(0.12f, recoilBack + w.recoilBackKick * kickMult)
        recoilRoll += randRoll
        bodyPitch = (bodyPitch + w.recoilPitchKick * 0.36f * kickMult).coerceIn(-1.18f, 1.18f)
        bodyYaw += randYaw * 0.55f
        bodycam.onWeaponRecoil(kickMult * (if (w == WeaponType.M870) 1.75f else 1.0f))

        enemySystem.notifySound(playerX, playerZ, 22f)

        val baseAimYaw = bodycam.lagYaw + freeAimYaw + recoilYaw + stressSystem.tremorX
        val baseAimPitch = bodycam.lagPitch + freeAimPitch + recoilPitch * 0.65f + stressSystem.tremorY
        val baseDirX = -sin(baseAimYaw) * cos(baseAimPitch)
        val baseDirY = sin(baseAimPitch)
        val baseDirZ = -cos(baseAimYaw) * cos(baseAimPitch)

        val rightX = cos(baseAimYaw); val rightZ = -sin(baseAimYaw)
        val eyeY = playerY + eyeOffset

        bloodSystem.spawnBrassCasing(
            playerX + rightX * 0.20f + baseDirX * 0.26f, eyeY - 0.12f, playerZ + rightZ * 0.20f + baseDirZ * 0.26f,
            rightX, rightZ, baseDirX, baseDirZ, baseAimYaw
        )
        bloodSystem.spawnBarrelSmoke(
            playerX + rightX * 0.12f + baseDirX * 0.78f, eyeY - 0.08f + baseDirY * 0.78f, playerZ + rightZ * 0.12f + baseDirZ * 0.78f,
            baseDirX, baseDirY, baseDirZ
        )

        val originX = playerX; val originY = eyeY - 0.04f; val originZ = playerZ
        val maxRange = if (w == WeaponType.M870) 32f else 62f
        var registeredHit = false

        // Fire 1 bullet (rifles) or 8 buckshot pellets (M870 shotgun)!
        for (p in 0 until w.pellets) {
            val spreadY = (Random.nextFloat() - 0.5f) * 2f * w.spreadRad
            val spreadP = (Random.nextFloat() - 0.5f) * 2f * w.spreadRad
            val aimYaw = baseAimYaw + spreadY
            val aimPitch = baseAimPitch + spreadP
            val dirX = -sin(aimYaw) * cos(aimPitch)
            val dirY = sin(aimPitch)
            val dirZ = -cos(aimYaw) * cos(aimPitch)

            for (b in lvl.breakables) {
                if (b.broken) continue
                val gHit = b.box.rayIntersect(originX, originY, originZ, dirX, dirY, dirZ, maxRange)
                if (gHit != null) {
                    b.hp -= w.baseDamage
                    if (b.hp <= 0) {
                        b.broken = true
                        bloodSystem.spawnGlassShatter(b.box, dirX, dirZ)
                        val cx = (b.box.minX + b.box.maxX) * 0.5f; val cz = (b.box.minZ + b.box.maxZ) * 0.5f
                        soundEngine.playGlassShatter(gHit, computeStereoPan(cx, cz, playerX, playerZ, bodycam.lagYaw))
                        enemySystem.notifySound(cx, cz, 22f)
                    }
                }
            }

            var wallHit: AABB.RayHit? = null
            var hitDist = maxRange
            for (c in activeOccluders) {
                val h = c.rayIntersectWithNormal(originX, originY, originZ, dirX, dirY, dirZ, hitDist)
                if (h != null && h.dist < hitDist) { hitDist = h.dist; wallHit = h }
            }

            val enemyHit = enemySystem.raycastAll(originX, originY, originZ, dirX, dirY, dirZ, hitDist)
            if (enemyHit != null) {
                hitDist = enemyHit.dist
                if (!enemyHit.isDeadRagdoll) {
                    if (!registeredHit) { shotsHit++; registeredHit = true }
                    hitMarkerAlpha = 1.0f
                    hitMarkerHeadshot = hitMarkerHeadshot || enemyHit.isHeadshot
                }
                if (p == 0 || enemyHit.isHeadshot) soundEngine.playHitConfirm(enemyHit.isHeadshot)

                if (p < 3) {
                    bloodSystem.spawnBloodBurst(enemyHit.hx, enemyHit.hy, enemyHit.hz, dirX, dirY, dirZ, enemyHit.isHeadshot, activeColliders)
                }
                if (enemyHit.dist < 3.6f && p == 0) {
                    lensBlood = min(1.0f, lensBlood + (if (enemyHit.isHeadshot) 0.52f else 0.28f) * settings.damageFxIntensity)
                }

                val killed = enemySystem.applyHit(enemyHit, dirX, dirY, dirZ, w.baseDamage, w.ragdollImpulse, playerX, playerZ)
                if (killed) { kills++; stressSystem.onCloseRangeKill(enemyHit.dist) }
            } else if (wallHit != null && p < 3) {
                val wx = originX + dirX * wallHit.dist; val wy = originY + dirY * wallHit.dist; val wz = originZ + dirZ * wallHit.dist
                bloodSystem.spawnWallSparks(wx, wy, wz, wallHit.nx, wallHit.ny, wallHit.nz)
                if (p == 0) soundEngine.playWallImpact(wallHit.dist, computeStereoPan(wx, wz, playerX, playerZ, bodycam.lagYaw))
            }

            if (p < 3) {
                tracers.add(
                    TracerLine(
                        originX + rightX * 0.14f + dirX * 0.72f, originY - 0.11f + dirY * 0.72f, originZ + rightZ * 0.14f + dirZ * 0.72f,
                        originX + dirX * hitDist, originY + dirY * hitDist, originZ + dirZ * hitDist,
                        life = 0.055f, isEnemy = false
                    )
                )
            }
        }
    }

    private fun collidesPlayer(px: Float, py: Float, pz: Float): Boolean {
        val r = 0.42f
        val headY = py + eyeOffset + 0.14f
        for (c in activeColliders) {
            if (c.maxY <= py + 0.25f || c.minY >= headY) continue
            if (px + r > c.minX && px - r < c.maxX && pz + r > c.minZ && pz - r < c.maxZ) return true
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
        Matrix.perspectiveM(projMatrix, 0, fov, aspect, 0.06f, 90f)

        val camX: Float; val camY: Float; val camZ: Float
        val lookX: Float; val lookY: Float; val lookZ: Float
        val camRoll: Float; val flashOnNow: Boolean

        when (gameMode) {
            GameModeState.MAIN_MENU -> {
                val ang = simTime * 0.14f
                camX = sin(ang) * 11.5f; camY = 2.85f + sin(simTime * 0.4f) * 0.18f; camZ = cos(ang) * 11.5f
                val dx = -camX; val dy = 1.4f - camY; val dz = -2.0f - camZ
                val l = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.01f)
                lookX = dx / l; lookY = dy / l; lookZ = dz / l; camRoll = -0.025f; flashOnNow = false
            }
            GameModeState.DYING_FALL -> {
                camX = playerX; camY = deathCamY; camZ = playerZ
                lookX = -sin(bodycam.lagYaw) * cos(deathCamPitch); lookY = sin(deathCamPitch); lookZ = -cos(bodycam.lagYaw) * cos(deathCamPitch)
                camRoll = deathCamRoll; flashOnNow = flashlightOn
            }
            GameModeState.SPECTATING -> {
                val alive = enemySystem.enemies.filter { it.alive }
                val target = if (alive.isNotEmpty()) alive[spectatorIndex % alive.size] else null
                if (target != null) {
                    camX = target.x - sin(target.yaw) * 1.45f + cos(target.yaw) * 0.45f
                    camY = 1.85f + sin(simTime * 2.2f) * 0.03f
                    camZ = target.z - cos(target.yaw) * 1.45f - sin(target.yaw) * 0.45f
                    lookX = sin(target.yaw); lookY = -0.08f; lookZ = cos(target.yaw)
                    camRoll = -0.03f + sin(simTime * 1.5f) * 0.015f
                } else {
                    camX = playerX; camY = 2.5f; camZ = playerZ; lookX = 0f; lookY = -0.3f; lookZ = -1f; camRoll = 0f
                }
                flashOnNow = true
            }
            else -> {
                val rightX = cos(bodycam.lagYaw); val rightZ = -sin(bodycam.lagYaw)
                camX = playerX + rightX * bodycam.outOffsetX
                camY = playerY + eyeOffset + bodycam.outOffsetY
                camZ = playerZ + rightZ * bodycam.outOffsetX
                val effPitch = (bodycam.lagPitch + bodycam.outPitchOffset).coerceIn(-1.25f, 1.25f)
                lookX = -sin(bodycam.lagYaw) * cos(effPitch); lookY = sin(effPitch); lookZ = -cos(bodycam.lagYaw) * cos(effPitch)
                camRoll = bodycam.outRoll; flashOnNow = flashlightOn && health > 0
            }
        }

        val camRightX = cos(bodycam.lagYaw); val camRightZ = -sin(bodycam.lagYaw)
        Matrix.setLookAtM(viewMatrix, 0, camX, camY, camZ, camX + lookX, camY + lookY, camZ + lookZ, camRightX * sin(camRoll), cos(camRoll), camRightZ * sin(camRoll))
        Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)

        val aimYaw = bodycam.lagYaw + freeAimYaw + recoilYaw * 0.6f
        val aimPitch = bodycam.lagPitch + freeAimPitch + recoilPitch * 0.5f
        val flashDirX = if (gameMode == GameModeState.PLAYING) -sin(aimYaw) * cos(aimPitch) else lookX
        val flashDirY = if (gameMode == GameModeState.PLAYING) sin(aimPitch) else lookY
        val flashDirZ = if (gameMode == GameModeState.PLAYING) -cos(aimYaw) * cos(aimPitch) else lookZ
        val flashPosX = camX + camRightX * 0.16f + flashDirX * 0.45f
        val flashPosY = camY - 0.12f + flashDirY * 0.45f
        val flashPosZ = camZ + camRightZ * 0.16f + flashDirZ * 0.45f

        System.arraycopy(lvl.lightBaseColors, 0, lightColorScratch, 0, 18)
        val flicker = if (sin(simTime * 37.0f) * sin(simTime * 11.3f) > 0.52f) 0.22f else 1.0f
        val fi = lvl.flickerLightIndex * 3
        if (fi in 0..15) {
            lightColorScratch[fi] *= flicker; lightColorScratch[fi + 1] *= flicker; lightColorScratch[fi + 2] *= flicker
        }

        GLES30.glUseProgram(sceneProgram)
        GLES30.glUniformMatrix4fv(uLoc(sceneProgram, "uViewProj"), 1, false, viewProjMatrix, 0)
        GLES30.glUniform3f(uLoc(sceneProgram, "uCamPos"), camX, camY, camZ)
        GLES30.glUniform3f(uLoc(sceneProgram, "uFlashPos"), flashPosX, flashPosY, flashPosZ)
        GLES30.glUniform3f(uLoc(sceneProgram, "uFlashDir"), flashDirX, flashDirY, flashDirZ)
        GLES30.glUniform1f(uLoc(sceneProgram, "uFlashEnabled"), if (flashOnNow) 1.0f else 0.0f)
        GLES30.glUniform3f(uLoc(sceneProgram, "uMuzzlePos"), flashPosX + flashDirX * 0.4f, flashPosY + flashDirY * 0.4f, flashPosZ + flashDirZ * 0.4f)
        GLES30.glUniform1f(uLoc(sceneProgram, "uMuzzleIntensity"), if (muzzleFlashTimer > 0f) (muzzleFlashTimer / 0.075f) else 0f)
        GLES30.glUniform3f(uLoc(sceneProgram, "uEnemyFlashPos"), enemyFlashPos[0], enemyFlashPos[1], enemyFlashPos[2])
        GLES30.glUniform1f(uLoc(sceneProgram, "uEnemyFlashIntensity"), if (enemyFlashTimer > 0f) (enemyFlashTimer / 0.08f) else 0f)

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
        GLES30.glUniform1f(uLoc(sceneProgram, "uIsViewmodel"), 0.0f)
        GLES30.glUniform1f(uLoc(sceneProgram, "uWoundRadius"), 0.0f)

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
            WallStyle.BRICK -> matBrick!!
            WallStyle.HOSPITAL_TILE -> matHospital!!
        }

        bindMaterial(floorMat, 1f, 1f, 1f, metallic = 0.06f, normalStr = 1.25f)
        lvl.floorMesh.draw()
        bindMaterial(wallMat, 1f, 1f, 1f, metallic = 0.03f, normalStr = 1.35f)
        lvl.wallMesh.draw()
        bindMaterial(matMetal!!, 1f, 1f, 1f, metallic = 0.58f, normalStr = 1.25f)
        lvl.metalMesh.draw()

        // Interactive Sliding Steel Doors
        bindMaterial(matMetal!!, 0.85f, 0.90f, 0.96f, metallic = 0.65f, normalStr = 1.1f)
        for (d in lvl.doors) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, d.centerX(), d.closedY, d.centerZ())
            Matrix.scaleM(modelMatrix, 0, d.halfW, d.height, d.halfD)
            setModelUniforms(modelMatrix)
            lvl.doorUnitMesh.draw()
        }

        // Overhead Lamps
        Matrix.setIdentityM(modelMatrix, 0)
        setModelUniforms(modelMatrix)
        GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 2.5f)
        GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 0.94f, 0.92f, 0.88f)
        lvl.lampEmissiveMesh.draw()
        GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 0.0f)

        // 2. Articulated Faction Operators (with height/build variation & wound blood stains!)
        renderArticulatedOperators(camX, camZ)
        GLES30.glUniform1f(uLoc(sceneProgram, "uWoundRadius"), 0.0f)

        // 3. Breakable Glass Panels
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        bindMaterial(matWeapon!!, 0.45f, 0.68f, 0.74f, metallic = 0.80f, normalStr = 0.25f)
        GLES30.glUniform1f(uLoc(sceneProgram, "uAlpha"), 0.34f)
        for (b in lvl.breakables) {
            if (b.broken) continue
            val cx = (b.box.minX + b.box.maxX) * 0.5f; val cz = (b.box.minZ + b.box.maxZ) * 0.5f
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, cx, b.box.minY, cz)
            Matrix.scaleM(modelMatrix, 0, (b.box.maxX - b.box.minX) * 0.5f, b.box.maxY - b.box.minY, (b.box.maxZ - b.box.minZ) * 0.5f)
            setModelUniforms(modelMatrix)
            lvl.doorUnitMesh.draw()
        }
        GLES30.glUniform1f(uLoc(sceneProgram, "uAlpha"), 1.0f)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)

        // 4. Brass Shell Casings
        if (bloodSystem.casings.isNotEmpty()) {
            bindMaterial(matWeapon!!, 1.45f, 1.15f, 0.45f, metallic = 0.85f, normalStr = 0.3f)
            for (c in bloodSystem.casings) {
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, c.x, c.y, c.z)
                Matrix.rotateM(modelMatrix, 0, c.yaw * RAD2DEG, 0f, 1f, 0f)
                Matrix.rotateM(modelMatrix, 0, c.pitch * RAD2DEG, 1f, 0f, 0f)
                setModelUniforms(modelMatrix)
                allWeapons.casingMesh.draw()
            }
        }

        // 5. Blood Decals (3 distinct organic variants) & Wispy Particles
        bloodSystem.renderDecals(bloodDecalProgram, viewProjMatrix, camX, camY, camZ, flashPosX, flashPosY, flashPosZ, flashDirX, flashDirY, flashDirZ, flashOnNow, lvl.fogColor, lvl.fogDensity)
        bloodSystem.renderParticles(particleProgram, viewProjMatrix, camX, camY, camZ)
        renderUnlitLines(dt, lvl, flashPosX, flashPosY, flashPosZ, flashDirX, flashDirY, flashDirZ, camX, camY, camZ)

        // 6. Clean First-Person Weapon (uIsViewmodel = 1.0 eliminates specular glitter!)
        if (gameMode == GameModeState.PLAYING || gameMode == GameModeState.PAUSED) {
            renderFirstPersonWeapon(camX, camY, camZ, camRoll)
        }
    }

    private fun renderArticulatedOperators(camX: Float, camZ: Float) {
        val lodDistSq = settings.graphicsPreset.lodDistance * settings.graphicsPreset.lodDistance

        for (e in enemySystem.enemies) {
            val r = e.ragdoll
            val dxC = r.px[JointId.CHEST] - camX; val dzC = r.pz[JointId.CHEST] - camZ
            val farLod = (dxC * dxC + dzC * dzC) > lodDistSq

            val kit = e.faction
            val fMesh = enemyMeshes.factionSets[kit] ?: continue
            val v = e.clothVariantTint
            val cR = kit.clothTint[0] * v; val cG = kit.clothTint[1] * v; val cB = kit.clothTint[2] * v
            val gR = kit.gearTint[0]; val gG = kit.gearTint[1]; val gB = kit.gearTint[2]

            if (e.woundJoint in 0 until JointId.COUNT && e.woundRadius > 0.01f) {
                GLES30.glUniform3f(uLoc(sceneProgram, "uWoundPos"), r.px[e.woundJoint], r.py[e.woundJoint], r.pz[e.woundJoint])
                GLES30.glUniform1f(uLoc(sceneProgram, "uWoundRadius"), e.woundRadius)
            } else {
                GLES30.glUniform1f(uLoc(sceneProgram, "uWoundRadius"), 0.0f)
            }

            val shX = r.px[JointId.SHOULDER_R] - r.px[JointId.SHOULDER_L]
            val shY = r.py[JointId.SHOULDER_R] - r.py[JointId.SHOULDER_L]
            val shZ = r.pz[JointId.SHOULDER_R] - r.pz[JointId.SHOULDER_L]

            val hipX = r.px[JointId.HIP_R] - r.px[JointId.HIP_L]
            val hipY = r.py[JointId.HIP_R] - r.py[JointId.HIP_L]
            val hipZ = r.pz[JointId.HIP_R] - r.pz[JointId.HIP_L]

            // Torso (scaled by per-soldier buildScale!)
            BoneMatrixUtil.buildBoneMatrix(
                modelMatrix,
                r.px[JointId.PELVIS], r.py[JointId.PELVIS], r.pz[JointId.PELVIS],
                r.px[JointId.CHEST], r.py[JointId.CHEST], r.pz[JointId.CHEST],
                shX, shY, shZ, scaleYToLength = true
            )
            Matrix.scaleM(modelMatrix, 0, e.buildScale, 1f, e.buildScale)
            setModelUniforms(modelMatrix)
            bindMaterial(matTacticalCloth!!, cR, cG, cB, metallic = 0.05f, normalStr = 1.15f)
            fMesh.torsoClothMesh.draw()
            bindMaterial(matTacticalGear!!, gR, gG, gB, metallic = 0.14f, normalStr = 1.25f)
            fMesh.torsoGearMesh.draw()

            // Head & Faction Headgear
            BoneMatrixUtil.buildBoneMatrix(
                modelMatrix,
                r.px[JointId.CHEST], r.py[JointId.CHEST], r.pz[JointId.CHEST],
                r.px[JointId.HEAD], r.py[JointId.HEAD], r.pz[JointId.HEAD],
                shX, shY, shZ, scaleYToLength = true
            )
            setModelUniforms(modelMatrix)
            if (fMesh.headUsesSkin) {
                bindMaterial(matSkin!!, 1f, 1f, 1f, metallic = 0.02f, normalStr = 0.5f)
            } else {
                bindMaterial(matPolymer!!, 1f, 1f, 1f, metallic = 0.05f, normalStr = 0.7f)
            }
            fMesh.headFaceOrMaskMesh.draw()
            bindMaterial(matTacticalGear!!, gR, gG, gB, metallic = 0.16f, normalStr = 1.0f)
            fMesh.headGearMesh.draw()

            if (!farLod && (kit.visorGlowing && e.alive || !kit.visorGlowing)) {
                if (kit.visorGlowing && e.alive) {
                    GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 1.55f)
                    GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), kit.visorTint[0], kit.visorTint[1], kit.visorTint[2])
                    fMesh.visorMesh.draw()
                    GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 0.0f)
                } else {
                    bindMaterial(matWeapon!!, kit.visorTint[0], kit.visorTint[1], kit.visorTint[2], metallic = 0.65f, normalStr = 0.3f)
                    fMesh.visorMesh.draw()
                }
            }

            // Arms
            bindMaterial(matTacticalCloth!!, cR, cG, cB, metallic = 0.05f, normalStr = 1.0f)
            drawLimb(r, JointId.SHOULDER_L, JointId.ELBOW_L, shX, shY, shZ, enemyMeshes.upperArmMesh, e.buildScale)
            drawLimb(r, JointId.SHOULDER_R, JointId.ELBOW_R, shX, shY, shZ, enemyMeshes.upperArmMesh, e.buildScale)
            bindMaterial(matTacticalGear!!, gR, gG, gB, metallic = 0.10f, normalStr = 1.0f)
            drawLimb(r, JointId.ELBOW_L, JointId.HAND_L, shX, shY, shZ, enemyMeshes.forearmMesh, e.buildScale)
            drawLimb(r, JointId.ELBOW_R, JointId.HAND_R, shX, shY, shZ, enemyMeshes.forearmMesh, e.buildScale)

            // Legs
            bindMaterial(matTacticalCloth!!, cR, cG, cB, metallic = 0.05f, normalStr = 1.1f)
            drawLimb(r, JointId.HIP_L, JointId.KNEE_L, hipX, hipY, hipZ, enemyMeshes.thighMesh, e.buildScale)
            drawLimb(r, JointId.HIP_R, JointId.KNEE_R, hipX, hipY, hipZ, enemyMeshes.thighMesh, e.buildScale)
            drawLimb(r, JointId.KNEE_L, JointId.FOOT_L, hipX, hipY, hipZ, enemyMeshes.shinClothMesh, e.buildScale)
            drawLimb(r, JointId.KNEE_R, JointId.FOOT_R, hipX, hipY, hipZ, enemyMeshes.shinClothMesh, e.buildScale)

            if (!farLod) {
                bindMaterial(matPolymer!!, 1f, 1f, 1f, metallic = 0.14f, normalStr = 0.8f)
                drawLimb(r, JointId.KNEE_L, JointId.FOOT_L, hipX, hipY, hipZ, enemyMeshes.shinGearMesh, e.buildScale)
                drawLimb(r, JointId.KNEE_R, JointId.FOOT_R, hipX, hipY, hipZ, enemyMeshes.shinGearMesh, e.buildScale)
            }

            // Enemy Rifle
            GLES30.glUniform1f(uLoc(sceneProgram, "uWoundRadius"), 0.0f)
            if (e.alive) {
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, r.px[JointId.HAND_R], r.py[JointId.HAND_R] + 0.04f, r.pz[JointId.HAND_R])
                Matrix.rotateM(modelMatrix, 0, e.yaw * RAD2DEG, 0f, 1f, 0f)
                if (e.state == AiState.RELOAD) {
                    Matrix.rotateM(modelMatrix, 0, 32f, 1f, 0f, 0f)
                    Matrix.rotateM(modelMatrix, 0, -24f, 0f, 0f, 1f)
                }
                setModelUniforms(modelMatrix)
                bindMaterial(matWeapon!!, 1f, 1f, 1f, metallic = 0.65f, normalStr = 0.5f)
                enemyMeshes.rifleMetalMesh.draw()
                bindMaterial(matPolymer!!, 1f, 1f, 1f, metallic = 0.14f, normalStr = 0.5f)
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
                    bindMaterial(matWeapon!!, 1f, 1f, 1f, metallic = 0.65f, normalStr = 0.5f)
                    enemyMeshes.rifleMetalMesh.draw()
                    bindMaterial(matPolymer!!, 1f, 1f, 1f, metallic = 0.14f, normalStr = 0.5f)
                    enemyMeshes.riflePolyMesh.draw()
                }
            }
        }
    }

    private fun drawLimb(
        r: RagdollBody,
        jA: Int, jB: Int,
        hx: Float, hy: Float, hz: Float,
        mesh: MeshBuffer,
        thickness: Float
    ) {
        BoneMatrixUtil.buildBoneMatrix(
            modelMatrix,
            r.px[jA], r.py[jA], r.pz[jA],
            r.px[jB], r.py[jB], r.pz[jB],
            hx, hy, hz, scaleYToLength = true
        )
        Matrix.scaleM(modelMatrix, 0, thickness, 1f, thickness)
        setModelUniforms(modelMatrix)
        mesh.draw()
    }

    private fun renderFirstPersonWeapon(camX: Float, camY: Float, camZ: Float, camRoll: Float) {
        GLES30.glUseProgram(sceneProgram)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glUniform1f(uLoc(sceneProgram, "uIsViewmodel"), 1.0f)
        GLES30.glUniform1f(uLoc(sceneProgram, "uWoundRadius"), 0.0f)

        val wSet = allWeapons.forType(currentWeapon)
        val wIdx = currentWeapon.ordinal
        val curAmmo = weaponAmmo[wIdx]

        val swayMult = stressSystem.swayMultiplier() * (1f - adsBlend * 0.55f)
        val breathSwayX = sin(stressSystem.breathCycle * 0.5f) * 0.004f * swayMult + stressSystem.tremorX * 0.5f
        val breathSwayY = cos(stressSystem.breathCycle) * 0.005f * swayMult + stressSystem.tremorY * 0.5f

        val hipX = 0.155f; val hipY = -0.145f; val hipZ = -0.25f
        val adsX = 0.000f; val adsY = if (currentWeapon == WeaponType.M870) -0.062f else -0.074f; val adsZ = -0.17f

        var wx = hipX + (adsX - hipX) * adsBlend + breathSwayX
        var wy = hipY + (adsY - hipY) * adsBlend + breathSwayY
        var wz = hipZ + (adsZ - hipZ) * adsBlend + recoilBack

        var extraRollDeg = 0f
        var extraPitchDeg = 0f
        var extraYawDeg = 0f
        var magDropY = 0f
        var magVisible = true

        // Sprint low-ready cant (tactical rifle dips realistically while sprinting!)
        if (sprintBlend > 0.01f && reloadTimer <= 0f && magCheckTimer <= 0f) {
            extraYawDeg += 26f * sprintBlend
            extraPitchDeg -= 14f * sprintBlend
            extraRollDeg += 12f * sprintBlend
            wx -= 0.03f * sprintBlend
            wy -= 0.045f * sprintBlend
        }

        // Weapon switch dip
        if (weaponSwitchTimer > 0f) {
            val s = sin((weaponSwitchTimer / 0.42f) * PI.toFloat())
            wy -= 0.22f * s
            extraPitchDeg -= 28f * s
        } else if (reloadTimer > 0f && reloadTotal > 0.01f) {
            val p = 1.0f - (reloadTimer / reloadTotal).coerceIn(0f, 1f)
            val fumble = if (reloadStressed) stressSystem.reloadFumble() else 0f
            when {
                p < 0.28f -> {
                    val t = p / 0.28f
                    extraRollDeg = t * 44f; extraPitchDeg = -t * 14f
                    wx -= t * 0.05f; wy -= t * 0.05f; magDropY = -t * 0.28f
                }
                p < 0.50f -> {
                    extraRollDeg = 44f; extraPitchDeg = -14f
                    wx -= 0.05f; wy -= 0.05f; magVisible = false
                }
                p < 0.80f -> {
                    val t = (p - 0.50f) / 0.30f
                    val jitter = if (fumble > 0.1f && t < 0.72f) sin(simTime * 42f) * 0.014f * fumble else 0f
                    extraRollDeg = 44f + sin(simTime * 28f) * 4.5f * fumble; extraPitchDeg = -14f
                    wx -= 0.05f - jitter; wy -= 0.05f; magDropY = -(1f - t) * 0.24f + jitter
                }
                else -> {
                    val t = (p - 0.80f) / 0.20f
                    extraRollDeg = (1f - t) * 44f; extraPitchDeg = -(1f - t) * 14f + sin(t * PI.toFloat()) * 8f
                    wx -= (1f - t) * 0.05f; wy -= (1f - t) * 0.05f; wz += sin(t * PI.toFloat()) * 0.032f
                }
            }
        } else if (magCheckTimer > 0f) {
            val env = sin((magCheckTimer / 1.65f) * PI.toFloat()).coerceIn(0f, 1f)
            val smooth = min(1f, env * 2.2f)
            extraRollDeg = 64f * smooth; extraYawDeg = 22f * smooth; extraPitchDeg = 12f * smooth
            wx -= 0.095f * smooth; wy += 0.045f * smooth; wz += 0.055f * smooth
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

        // Clean smooth anodized gunmetal & matte polymer (no glitter!)
        bindMaterial(matWeapon!!, 1f, 1f, 1f, metallic = 0.62f, normalStr = 0.35f)
        wSet.metalMesh.draw()

        bindMaterial(matPolymer!!, 1f, 1f, 1f, metallic = 0.12f, normalStr = 0.35f)
        wSet.polymerMesh.draw()

        // Weapon-specific accent material (FDE rail covers on MK18, Wood handguard on AK-105, Red shells on M870)
        when (currentWeapon) {
            WeaponType.MK18 -> bindMaterial(matTacticalGear!!, 1.15f, 1.02f, 0.80f, metallic = 0.10f, normalStr = 0.4f)
            WeaponType.AK105 -> bindMaterial(matWood!!, 1.0f, 1.0f, 1.0f, metallic = 0.05f, normalStr = 0.6f)
            WeaponType.M870 -> bindMaterial(matPolymer!!, 2.2f, 0.32f, 0.28f, metallic = 0.12f, normalStr = 0.3f)
        }
        wSet.woodOrAccentMesh.draw()

        bindMaterial(matPolymer!!, 1.12f, 1.06f, 0.96f, metallic = 0.06f, normalStr = 0.55f)
        wSet.gloveMesh.draw()

        bindMaterial(matTacticalCloth!!, 1f, 1f, 1f, metallic = 0.04f, normalStr = 0.75f)
        wSet.sleeveMesh.draw()

        // Detachable Magazine + Visible Brass Rounds
        if (magVisible) {
            val savedModel = modelMatrix.copyOf()
            if (abs(magDropY) > 0.001f) {
                Matrix.translateM(modelMatrix, 0, 0f, magDropY, 0f)
                setModelUniforms(modelMatrix)
            }
            if (currentWeapon == WeaponType.AK105) {
                bindMaterial(matWood!!, 0.95f, 0.55f, 0.35f, metallic = 0.12f, normalStr = 0.4f) // Bakelite AK mag
            } else {
                bindMaterial(matTacticalGear!!, 1.15f, 1.02f, 0.82f, metallic = 0.10f, normalStr = 0.4f)
            }
            wSet.magMesh.draw()

            val filledTiers = ((curAmmo * 5 + currentWeapon.magCapacity - 1) / currentWeapon.magCapacity).coerceIn(0, 5)
            if (filledTiers > 0) {
                bindMaterial(matWeapon!!, 1.65f, 1.32f, 0.48f, metallic = 0.88f, normalStr = 0.25f)
                for (t in 0 until filledTiers) wSet.magRoundMeshes[4 - t].draw()
            }
            System.arraycopy(savedModel, 0, modelMatrix, 0, 16)
            setModelUniforms(modelMatrix)
        }

        // Optic lens & glowing reticle
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 0.85f)
        GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 0.16f, 0.34f, 0.42f)
        GLES30.glUniform1f(uLoc(sceneProgram, "uAlpha"), 0.24f)
        wSet.lensMesh.draw()
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUniform1f(uLoc(sceneProgram, "uAlpha"), 1.0f)

        GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 3.6f)
        when (currentWeapon) {
            WeaponType.MK18 -> GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 1.0f, 0.14f, 0.10f)
            WeaponType.AK105 -> GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 0.14f, 1.0f, 0.38f)
            WeaponType.M870 -> GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 0.98f, 0.45f, 0.12f)
        }
        wSet.reticleMesh.draw()

        if (muzzleFlashTimer > 0f) {
            GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 5.8f)
            GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 1.0f, 0.78f, 0.34f)
            wSet.muzzleFlashMesh.draw()
        }
        GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 0.0f)
        GLES30.glUniform1f(uLoc(sceneProgram, "uIsViewmodel"), 0.0f)
    }

    private fun renderUnlitLines(
        dt: Float, lvl: LevelGeometry,
        ox: Float, oy: Float, oz: Float, dx: Float, dy: Float, dz: Float,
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

        for (tr in tracers) {
            if (tr.isEnemy) GLES30.glUniform4f(uLoc(unlitProgram, "uColor"), 1.0f, 0.45f, 0.15f, 0.85f)
            else GLES30.glUniform4f(uLoc(unlitProgram, "uColor"), 1.0f, 0.92f, 0.65f, 0.78f)
            drawLineSegment(floatArrayOf(tr.x0, tr.y0, tr.z0, tr.x1, tr.y1, tr.z1))
        }

        if (lvl.hasRain) bloodSystem.updateAndRenderRain(dt, unlitProgram, lineVao, lineVbo, camX, camY, camZ)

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

    private fun bindMaterial(mat: MaterialTextures, tintR: Float, tintG: Float, tintB: Float, metallic: Float, normalStr: Float) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mat.albedoTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mat.normalTex)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mat.roughTex)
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
        GLES30.glGenFramebuffers(1, fbos, 0); GLES30.glGenTextures(1, texs, 0); GLES30.glGenRenderbuffers(1, rbs, 0)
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
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun initPostQuad() {
        val verts = floatArrayOf(-1f, -1f, 0f, 0f, 1f, -1f, 1f, 0f, 1f, 1f, 1f, 1f, -1f, -1f, 0f, 0f, 1f, 1f, 1f, 1f, -1f, 1f, 0f, 1f)
        val vaos = IntArray(1); val vbos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0); GLES30.glGenBuffers(1, vbos, 0)
        quadVao = vaos[0]
        GLES30.glBindVertexArray(quadVao); GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbos[0])
        val buf = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(verts); buf.position(0)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, verts.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, 8)
        GLES30.glBindVertexArray(0)
    }

    private fun initDynamicLineBuffer() {
        val vaos = IntArray(1); val vbos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0); GLES30.glGenBuffers(1, vbos, 0)
        lineVao = vaos[0]; lineVbo = vbos[0]
        GLES30.glBindVertexArray(lineVao); GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, lineVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 24, null, GLES30.GL_DYNAMIC_DRAW)
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, 0)
        GLES30.glBindVertexArray(0)
    }

    private fun compileShader(type: Int, src: String): Int {
        val id = GLES30.glCreateShader(type)
        GLES30.glShaderSource(id, src)
        GLES30.glCompileShader(id)
        val status = IntArray(1)
        GLES30.glGetShaderiv(id, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) Log.e(TAG, "Shader error:\n${GLES30.glGetShaderInfoLog(id)}")
        return id
    }

    private fun createProgram(vSrc: String, fSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fSrc)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs); GLES30.glAttachShader(prog, fs); GLES30.glLinkProgram(prog)
        GLES30.glDeleteShader(vs); GLES30.glDeleteShader(fs)
        return prog
    }

    private fun uLoc(program: Int, name: String): Int = GLES30.glGetUniformLocation(program, name)
}
