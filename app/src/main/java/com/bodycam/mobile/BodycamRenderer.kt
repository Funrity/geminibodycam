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
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

data class HudState(
    val health: Int,
    val ammo: Int,
    val reserveAmmo: Int,
    val reloading: Boolean,
    val hostilesLeft: Int,
    val wave: Int,
    val kills: Int,
    val flashlightOn: Boolean,
    val crouching: Boolean,
    val gyroOn: Boolean,
    val fps: Int,
    val isDead: Boolean,
    val waveCleared: Boolean,
    val hitMarkerAlpha: Float,
    val hitMarkerHeadshot: Boolean,
    val mapId: MapId
)

private data class TracerLine(
    val x0: Float, val y0: Float, val z0: Float,
    val x1: Float, val y1: Float, val z1: Float,
    var life: Float,
    val isEnemy: Boolean
)

class BodycamRenderer(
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
    @Volatile var gyroEnabled: Boolean = false

    private val inputLock = Any()
    private var pendingLookYaw: Float = 0f
    private var pendingLookPitch: Float = 0f
    @Volatile private var pendingReload: Boolean = false
    @Volatile private var pendingToggleFlash: Boolean = false
    @Volatile private var pendingToggleCrouch: Boolean = false
    @Volatile private var pendingRestart: Boolean = false
    @Volatile private var pendingMapSwitch: MapId? = null

    @Volatile var hudState = HudState(
        health = 100, ammo = 30, reserveAmmo = 120, reloading = false,
        hostilesLeft = 6, wave = 1, kills = 0, flashlightOn = true,
        crouching = false, gyroOn = false, fps = 60,
        isDead = false, waveCleared = false, hitMarkerAlpha = 0f,
        hitMarkerHeadshot = false, mapId = MapId.WAREHOUSE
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

    // Assets & Systems
    private var currentMapId: MapId = MapId.WAREHOUSE
    private var level: LevelGeometry? = null
    private lateinit var weaponMeshes: WeaponMeshes
    private lateinit var enemyMeshes: EnemyMeshes

    private lateinit var matConcrete: MaterialTextures
    private lateinit var matWetFloor: MaterialTextures
    private lateinit var matAsphalt: MaterialTextures
    private lateinit var matSubwayTile: MaterialTextures
    private lateinit var matOfficeWall: MaterialTextures
    private lateinit var matMetal: MaterialTextures
    private lateinit var matWeapon: MaterialTextures
    private lateinit var matPolymer: MaterialTextures
    private lateinit var matTacticalCloth: MaterialTextures
    private lateinit var matTacticalGear: MaterialTextures

    private val enemySystem = EnemySystem()
    private val bloodSystem = BloodSystem()
    private val tracers = mutableListOf<TracerLine>()

    // Reusable matrices
    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val viewProjMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val normalMatrix = FloatArray(9)
    private val lightColorScratch = FloatArray(18)

    // Player & Bodycam physics
    private var playerX = 0.0f
    private var playerZ = 12.6f
    private var eyeHeight = 1.56f
    private var bodyYaw = 0.0f
    private var bodyPitch = 0.0f
    private var camLagYaw = 0.0f
    private var camLagPitch = 0.0f
    private var freeAimYaw = 0.0f
    private var freeAimPitch = 0.0f

    private var recoilPitch = 0f
    private var recoilYaw = 0f
    private var recoilBack = 0f
    private var recoilRoll = 0f

    private var bobTimer = 0f
    private var stepAccum = 0f
    private var muzzleFlashTimer = 0f
    private var enemyFlashTimer = 0f
    private val enemyFlashPos = floatArrayOf(0f, 1.3f, 0f)
    private var fireCooldown = 0f
    private var reloadTimer = 0f

    private var health = 100
    private var ammo = 30
    private var reserveAmmo = 120
    private var kills = 0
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

    fun addTouchLook(dx: Float, dy: Float) {
        synchronized(inputLock) {
            pendingLookYaw += dx
            pendingLookPitch += dy
        }
    }

    fun addGyroInput(yawDeltaRad: Float, pitchDeltaRad: Float) {
        synchronized(inputLock) {
            pendingLookYaw += yawDeltaRad
            pendingLookPitch += pitchDeltaRad
        }
    }

    fun requestReload() { pendingReload = true }
    fun requestToggleFlashlight() { pendingToggleFlash = true }
    fun requestToggleCrouch() { pendingToggleCrouch = true }
    fun requestRestart() { pendingRestart = true }
    fun requestNextMap() { pendingMapSwitch = currentMapId.next() }
    fun toggleGyro() { gyroEnabled = !gyroEnabled }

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

        weaponMeshes = WeaponModel.build()
        enemyMeshes = enemySystem.buildEnemyMeshes()
        bloodSystem.initGL()

        initPostQuad()
        initDynamicLineBuffer()

        loadMap(currentMapId, wave = 1)
        lastFrameNs = System.nanoTime()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        screenW = max(1, width)
        screenH = max(1, height)
        fboW = max(320, (screenW * 0.85f).toInt())
        fboH = max(240, (screenH * 0.85f).toInt())
        createFramebuffer(fboW, fboH)

        val aspect = screenW.toFloat() / screenH.toFloat()
        Matrix.perspectiveM(projMatrix, 0, 76f, aspect, 0.06f, 75f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val nowNs = System.nanoTime()
        val dt = ((nowNs - lastFrameNs) * 1e-9f).coerceIn(0.001f, 0.05f)
        lastFrameNs = nowNs
        simTime += dt

        fpsCounter++
        fpsTimer += dt
        if (fpsTimer >= 0.5f) {
            currentFps = (fpsCounter / fpsTimer).toInt()
            fpsCounter = 0
            fpsTimer = 0f
        }

        updateSimulation(dt)
        renderSceneToFbo(dt)
        renderBodycamPostProcess()

        hudState = HudState(
            health = health,
            ammo = ammo,
            reserveAmmo = reserveAmmo,
            reloading = reloadTimer > 0f,
            hostilesLeft = enemySystem.aliveCount(),
            wave = enemySystem.waveNumber,
            kills = kills,
            flashlightOn = flashlightOn,
            crouching = crouching,
            gyroOn = gyroEnabled,
            fps = currentFps,
            isDead = health <= 0,
            waveCleared = health > 0 && enemySystem.aliveCount() == 0,
            hitMarkerAlpha = hitMarkerAlpha,
            hitMarkerHeadshot = hitMarkerHeadshot,
            mapId = currentMapId
        )
    }

    private fun loadMap(mapId: MapId, wave: Int) {
        level?.release()
        currentMapId = mapId
        val built = LevelBuilder.build(mapId)
        level = built
        soundEngine.rainAmbience = built.hasRain
        resetSession(wave)
    }

    private fun resetSession(wave: Int) {
        val lvl = level ?: return
        playerX = lvl.playerSpawnX
        playerZ = lvl.playerSpawnZ
        bodyYaw = lvl.playerSpawnYaw
        bodyPitch = 0.0f
        camLagYaw = bodyYaw
        camLagPitch = 0.0f
        freeAimYaw = 0.0f
        freeAimPitch = 0.0f
        health = 100
        ammo = 30
        reserveAmmo = 120
        reloadTimer = 0f
        damageFlash = 0f
        lensBlood = 0f
        hitMarkerAlpha = 0f
        if (wave == 1) kills = 0
        tracers.clear()
        bloodSystem.clearAll()
        enemySystem.spawnWave(wave, lvl.enemySpawns)
    }

    private fun updateSimulation(dt: Float) {
        val mapReq = pendingMapSwitch
        if (mapReq != null) {
            pendingMapSwitch = null
            loadMap(mapReq, wave = 1)
            return
        }

        if (pendingRestart) {
            pendingRestart = false
            val nextWave = if (health > 0 && enemySystem.aliveCount() == 0) enemySystem.waveNumber + 1 else 1
            resetSession(nextWave)
            return
        }

        val lvl = level ?: return

        if (pendingToggleFlash) {
            pendingToggleFlash = false
            flashlightOn = !flashlightOn
            soundEngine.playDryClick()
        }

        if (pendingToggleCrouch) {
            pendingToggleCrouch = false
            crouching = !crouching
        }

        if (pendingReload) {
            pendingReload = false
            if (reloadTimer <= 0f && ammo < 30 && reserveAmmo > 0 && health > 0) {
                reloadTimer = 1.55f
                soundEngine.playReload()
            }
        }

        if (damageFlash > 0f) damageFlash = max(0f, damageFlash - dt * 1.6f)
        if (lensBlood > 0f) lensBlood = max(0f, lensBlood - dt * 0.09f)
        if (hitMarkerAlpha > 0f) hitMarkerAlpha = max(0f, hitMarkerAlpha - dt * 3.8f)
        if (muzzleFlashTimer > 0f) muzzleFlashTimer = max(0f, muzzleFlashTimer - dt)
        if (enemyFlashTimer > 0f) enemyFlashTimer = max(0f, enemyFlashTimer - dt)
        if (fireCooldown > 0f) fireCooldown = max(0f, fireCooldown - dt)

        val tIter = tracers.iterator()
        while (tIter.hasNext()) {
            val tr = tIter.next()
            tr.life -= dt
            if (tr.life <= 0f) tIter.remove()
        }

        // Update blood droplets, decals, pools & casings even if player dies
        bloodSystem.update(dt, lvl.colliders) {
            soundEngine.playCasingClink()
        }

        if (health <= 0) {
            eyeHeight += (0.28f - eyeHeight) * min(1f, dt * 5f)
            // Keep ragdolls settling smoothly on death screen
            enemySystem.update(
                dt, playerX, eyeHeight, playerZ, lvl.colliders,
                onEnemyFired = { _, _, _, _ -> },
                onBodyHitFloor = { bx, bz, hs -> bloodSystem.spawnBloodPool(bx, bz, hs) },
                onRifleClatter = { _, _ -> }
            )
            return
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

        val dYaw: Float
        val dPitch: Float
        synchronized(inputLock) {
            dYaw = pendingLookYaw
            dPitch = pendingLookPitch
            pendingLookYaw = 0f
            pendingLookPitch = 0f
        }

        val maxFreeYaw = 7.5f * DEG2RAD
        val maxFreePitch = 5.5f * DEG2RAD

        val rawFreeYaw = freeAimYaw + dYaw * 0.78f
        val rawFreePitch = freeAimPitch + dPitch * 0.78f
        val clampedFreeYaw = rawFreeYaw.coerceIn(-maxFreeYaw, maxFreeYaw)
        val clampedFreePitch = rawFreePitch.coerceIn(-maxFreePitch, maxFreePitch)
        val overflowYaw = rawFreeYaw - clampedFreeYaw
        val overflowPitch = rawFreePitch - clampedFreePitch

        freeAimYaw = clampedFreeYaw
        freeAimPitch = clampedFreePitch

        bodyYaw += overflowYaw + dYaw * 0.34f
        bodyPitch = (bodyPitch + overflowPitch + dPitch * 0.34f).coerceIn(-1.18f, 1.18f)

        val lagSpeed = min(1f, dt * 11.5f)
        camLagYaw += (bodyYaw - camLagYaw) * lagSpeed
        camLagPitch += (bodyPitch - camLagPitch) * lagSpeed

        val targetEye = if (crouching) 1.02f else 1.56f
        eyeHeight += (targetEye - eyeHeight) * min(1f, dt * 8.5f)

        val mx = moveInputX
        val my = moveInputY
        val mag = sqrt(mx * mx + my * my).coerceAtMost(1f)
        val isSprinting = mag > 0.84f && my > 0.45f && !crouching && !isFiringInput
        val baseSpeed = when {
            crouching -> 1.85f
            isSprinting -> 4.35f
            else -> 2.85f
        }

        val fwdX = -sin(bodyYaw)
        val fwdZ = -cos(bodyYaw)
        val rightX = cos(bodyYaw)
        val rightZ = -sin(bodyYaw)

        val vx = (fwdX * my + rightX * mx) * baseSpeed
        val vz = (fwdZ * my + rightZ * mx) * baseSpeed

        val nextX = playerX + vx * dt
        if (!collidesPlayer(nextX, playerZ, lvl.colliders)) playerX = nextX
        val nextZ = playerZ + vz * dt
        if (!collidesPlayer(playerX, nextZ, lvl.colliders)) playerZ = nextZ

        val speed2d = sqrt(vx * vx + vz * vz)
        if (speed2d > 0.25f) {
            val bobFreq = if (isSprinting) 12.5f else 8.8f
            bobTimer += dt * bobFreq
            stepAccum += dt * (if (isSprinting) 2.5f else 1.75f)
            if (stepAccum >= 1.0f) {
                stepAccum -= 1.0f
                soundEngine.playFootstep(isSprinting)
            }
        } else {
            bobTimer += dt * 1.45f
        }

        val recDecay = min(1f, dt * 13.0f)
        recoilPitch += (0f - recoilPitch) * recDecay
        recoilYaw += (0f - recoilYaw) * recDecay
        recoilBack += (0f - recoilBack) * recDecay
        recoilRoll += (0f - recoilRoll) * recDecay

        if (isFiringInput && fireCooldown <= 0f && reloadTimer <= 0f) {
            if (ammo > 0) {
                fireWeapon(lvl)
            } else {
                fireCooldown = 0.28f
                soundEngine.playDryClick()
                if (reserveAmmo > 0) {
                    reloadTimer = 1.55f
                    soundEngine.playReload()
                }
            }
        }

        val targetExposure = if (muzzleFlashTimer > 0f) 1.72f else if (flashlightOn) 1.28f else 1.44f
        exposure += (targetExposure - exposure) * min(1f, dt * 5.0f)

        enemySystem.update(
            dt = dt,
            playerX = playerX,
            playerY = eyeHeight,
            playerZ = playerZ,
            colliders = lvl.colliders,
            onEnemyFired = { ex, ey, ez, hitPlayer ->
                enemyFlashTimer = 0.08f
                enemyFlashPos[0] = ex
                enemyFlashPos[1] = ey
                enemyFlashPos[2] = ez
                val dist = sqrt((playerX - ex) * (playerX - ex) + (playerZ - ez) * (playerZ - ez))
                soundEngine.playEnemyShot(dist)

                val spreadX = (Random.nextFloat() - 0.5f) * 0.9f
                val spreadY = (Random.nextFloat() - 0.5f) * 0.6f
                tracers.add(
                    TracerLine(
                        ex, ey, ez,
                        playerX + spreadX, eyeHeight - 0.15f + spreadY, playerZ,
                        life = 0.09f,
                        isEnemy = true
                    )
                )
                if (hitPlayer) {
                    health = max(0, health - (11 + Random.nextInt(7)))
                    damageFlash = 1.0f
                    lensBlood = min(1.0f, lensBlood + 0.35f)
                    soundEngine.playPlayerHurt()
                    recoilPitch += 0.048f
                    recoilRoll += (Random.nextFloat() - 0.5f) * 0.20f
                } else if (dist < 14f) {
                    soundEngine.playBulletWhiz()
                }
            },
            onBodyHitFloor = { bx, bz, hs ->
                val d = sqrt((playerX - bx) * (playerX - bx) + (playerZ - bz) * (playerZ - bz))
                soundEngine.playBodyThud(d)
                bloodSystem.spawnBloodPool(bx, bz, hs)
            },
            onRifleClatter = { rx, rz ->
                val d = sqrt((playerX - rx) * (playerX - rx) + (playerZ - rz) * (playerZ - rz))
                soundEngine.playRifleClatter(d)
            }
        )
    }

    private fun fireWeapon(lvl: LevelGeometry) {
        ammo--
        fireCooldown = 0.105f
        muzzleFlashTimer = 0.065f
        soundEngine.playRifleShot()

        val randYaw = (Random.nextFloat() - 0.5f) * 0.030f
        val randRoll = (Random.nextFloat() - 0.5f) * 0.080f
        recoilPitch = min(0.22f, recoilPitch + 0.040f)
        recoilYaw += randYaw
        recoilBack = min(0.095f, recoilBack + 0.044f)
        recoilRoll += randRoll
        bodyPitch = (bodyPitch + 0.015f).coerceIn(-1.18f, 1.18f)
        bodyYaw += randYaw * 0.55f

        enemySystem.alertAllNear(playerX, playerZ, 28f)

        val aimYaw = camLagYaw + freeAimYaw + recoilYaw
        val aimPitch = camLagPitch + freeAimPitch + recoilPitch * 0.65f
        val dirX = -sin(aimYaw) * cos(aimPitch)
        val dirY = sin(aimPitch)
        val dirZ = -cos(aimYaw) * cos(aimPitch)

        val rightX = cos(aimYaw)
        val rightZ = -sin(aimYaw)
        // Eject 3D brass shell casing from right side of receiver
        bloodSystem.spawnBrassCasing(
            ex = playerX + rightX * 0.20f + dirX * 0.26f,
            ey = eyeHeight - 0.12f,
            ez = playerZ + rightZ * 0.20f + dirZ * 0.26f,
            rightX = rightX, rightZ = rightZ,
            fwdX = dirX, fwdZ = dirZ,
            yaw = aimYaw
        )

        val originX = playerX
        val originY = eyeHeight - 0.04f
        val originZ = playerZ
        val maxRange = 52f

        // 1. Raycast level walls & props
        var wallHit: AABB.RayHit? = null
        var hitDist = maxRange
        for (c in lvl.colliders) {
            val h = c.rayIntersectWithNormal(originX, originY, originZ, dirX, dirY, dirZ, hitDist)
            if (h != null && h.dist < hitDist) {
                hitDist = h.dist
                wallHit = h
            }
        }

        // 2. Raycast living enemies AND fallen ragdolls
        val enemyHit = enemySystem.raycastAll(originX, originY, originZ, dirX, dirY, dirZ, hitDist)
        if (enemyHit != null) {
            hitDist = enemyHit.dist
            if (!enemyHit.isDeadRagdoll) {
                hitMarkerAlpha = 1.0f
                hitMarkerHeadshot = enemyHit.isHeadshot
            }
            soundEngine.playHitConfirm(enemyHit.isHeadshot)

            // Spawn visceral arterial blood spray, mist & exit-wound wall splatter behind target!
            bloodSystem.spawnBloodBurst(
                hx = enemyHit.hx, hy = enemyHit.hy, hz = enemyHit.hz,
                bulletDx = dirX, bulletDy = dirY, bulletDz = dirZ,
                isHeadshot = enemyHit.isHeadshot,
                colliders = lvl.colliders
            )

            // Point-blank hit splatters blood onto the officer's bodycam lens!
            if (enemyHit.dist < 3.6f) {
                lensBlood = min(1.0f, lensBlood + (if (enemyHit.isHeadshot) 0.55f else 0.30f))
            }

            val killed = enemySystem.applyHit(enemyHit, dirX, dirY, dirZ)
            if (killed) {
                kills++
            }
        } else if (wallHit != null) {
            // Bullet hit concrete/metal wall -> sparks + dust + ricochet audio
            val wx = originX + dirX * wallHit.dist
            val wy = originY + dirY * wallHit.dist
            val wz = originZ + dirZ * wallHit.dist
            bloodSystem.spawnWallSparks(wx, wy, wz, wallHit.nx, wallHit.ny, wallHit.nz)
            soundEngine.playWallImpact(wallHit.dist)
        }

        val startX = originX + rightX * 0.14f + dirX * 0.72f
        val startY = originY - 0.11f + dirY * 0.72f
        val startZ = originZ + rightZ * 0.14f + dirZ * 0.72f
        tracers.add(
            TracerLine(
                startX, startY, startZ,
                originX + dirX * hitDist, originY + dirY * hitDist, originZ + dirZ * hitDist,
                life = 0.055f,
                isEnemy = false
            )
        )
    }

    private fun collidesPlayer(px: Float, pz: Float, colliders: List<AABB>): Boolean {
        val r = 0.42f
        for (c in colliders) {
            if (c.maxY < 0.2f || c.minY > eyeHeight + 0.15f) continue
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

        val moving = (moveInputX * moveInputX + moveInputY * moveInputY) > 0.04f && health > 0
        val bobAmp = if (moving) 0.028f else 0.005f
        val bobY = sin(bobTimer * 2.0f) * bobAmp
        val bobRoll = (-2.6f * DEG2RAD) + sin(bobTimer) * (if (moving) 0.026f else 0.004f) + recoilRoll * 0.35f

        val camX = playerX
        val camY = eyeHeight + bobY
        val camZ = playerZ

        val lookX = -sin(camLagYaw) * cos(camLagPitch)
        val lookY = sin(camLagPitch)
        val lookZ = -cos(camLagYaw) * cos(camLagPitch)

        val rightX = cos(camLagYaw)
        val rightZ = -sin(camLagYaw)
        val upX = rightX * sin(bobRoll)
        val upY = cos(bobRoll)
        val upZ = rightZ * sin(bobRoll)

        Matrix.setLookAtM(
            viewMatrix, 0,
            camX, camY, camZ,
            camX + lookX, camY + lookY, camZ + lookZ,
            upX, upY, upZ
        )
        Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)

        val aimYaw = camLagYaw + freeAimYaw + recoilYaw * 0.6f
        val aimPitch = camLagPitch + freeAimPitch + recoilPitch * 0.5f
        val flashDirX = -sin(aimYaw) * cos(aimPitch)
        val flashDirY = sin(aimPitch)
        val flashDirZ = -cos(aimYaw) * cos(aimPitch)
        val flashPosX = camX + rightX * 0.16f + flashDirX * 0.45f
        val flashPosY = camY - 0.12f + flashDirY * 0.45f
        val flashPosZ = camZ + rightZ * 0.16f + flashDirZ * 0.45f

        // Per-map lamp lighting with realistic industrial flicker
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
        GLES30.glUniform1f(uLoc(sceneProgram, "uFlashEnabled"), if (flashlightOn && health > 0) 1.0f else 0.0f)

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
            FloorStyle.WET_CONCRETE -> matWetFloor
            FloorStyle.WET_ASPHALT -> matAsphalt
        }
        val wallMat = when (lvl.wallStyle) {
            WallStyle.CONCRETE -> matConcrete
            WallStyle.SUBWAY_TILE -> matSubwayTile
            WallStyle.OFFICE_PLASTER -> matOfficeWall
        }

        bindMaterial(floorMat, 1f, 1f, 1f, metallic = 0.06f, normalStr = 1.25f)
        lvl.floorMesh.draw()

        bindMaterial(wallMat, 1f, 1f, 1f, metallic = 0.03f, normalStr = 1.35f)
        lvl.wallMesh.draw()

        bindMaterial(matMetal, 1f, 1f, 1f, metallic = 0.62f, normalStr = 1.35f)
        lvl.metalMesh.draw()

        GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 2.5f)
        GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 0.94f, 0.92f, 0.88f)
        lvl.lampEmissiveMesh.draw()
        GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 0.0f)

        // 2. Articulated Tactical Operators (both living & full 3D Verlet ragdolls!)
        renderArticulatedOperators()

        // 3. Ejecting 3D Brass Shell Casings
        if (bloodSystem.casings.isNotEmpty()) {
            bindMaterial(matWeapon, 1.45f, 1.15f, 0.45f, metallic = 0.92f, normalStr = 0.5f)
            for (c in bloodSystem.casings) {
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, c.x, c.y, c.z)
                Matrix.rotateM(modelMatrix, 0, c.yaw * RAD2DEG, 0f, 1f, 0f)
                Matrix.rotateM(modelMatrix, 0, c.pitch * RAD2DEG, 1f, 0f, 0f)
                setModelUniforms(modelMatrix)
                weaponMeshes.casingMesh.draw()
            }
        }

        // 4. Persistent Glossy Blood Decals & Expanding Blood Pools (floor & walls)
        bloodSystem.renderDecals(
            decalProgram = bloodDecalProgram,
            viewProj = viewProjMatrix,
            camX = camX, camY = camY, camZ = camZ,
            flashPosX = flashPosX, flashPosY = flashPosY, flashPosZ = flashPosZ,
            flashDirX = flashDirX, flashDirY = flashDirY, flashDirZ = flashDirZ,
            flashEnabled = flashlightOn && health > 0,
            fogColor = lvl.fogColor,
            fogDensity = lvl.fogDensity
        )

        // 5. 3D Arterial Blood Spray, Mist & Sparks
        bloodSystem.renderParticles(particleProgram, viewProjMatrix, camX, camY, camZ)

        // 6. Tactical Laser, Bullet Tracers & Night Courtyard Rain
        renderUnlitLines(dt, lvl, flashPosX, flashPosY, flashPosZ, flashDirX, flashDirY, flashDirZ, camX, camY, camZ)

        // 7. First-Person High-Detail MK18 Carbine + Gloved Hands (drawn last on cleared depth)
        if (health > 0) {
            renderFirstPersonWeapon(camX, camY, camZ, bobRoll, moving)
        }
    }

    private fun renderArticulatedOperators() {
        for (e in enemySystem.enemies) {
            val r = e.ragdoll
            val hitTint = if (e.hitFlashTimer > 0f) 1.55f else 1.0f

            // Reference lateral axis from shoulderL -> shoulderR keeps chest & head naturally oriented!
            val shX = r.px[JointId.SHOULDER_R] - r.px[JointId.SHOULDER_L]
            val shY = r.py[JointId.SHOULDER_R] - r.py[JointId.SHOULDER_L]
            val shZ = r.pz[JointId.SHOULDER_R] - r.pz[JointId.SHOULDER_L]

            val hipX = r.px[JointId.HIP_R] - r.px[JointId.HIP_L]
            val hipY = r.py[JointId.HIP_R] - r.py[JointId.HIP_L]
            val hipZ = r.pz[JointId.HIP_R] - r.pz[JointId.HIP_L]

            // --- TORSO (PELVIS -> CHEST) ---
            BoneMatrixUtil.buildBoneMatrix(
                modelMatrix,
                r.px[JointId.PELVIS], r.py[JointId.PELVIS], r.pz[JointId.PELVIS],
                r.px[JointId.CHEST], r.py[JointId.CHEST], r.pz[JointId.CHEST],
                shX, shY, shZ, scaleYToLength = true
            )
            setModelUniforms(modelMatrix)
            bindMaterial(matTacticalCloth, hitTint, 1f, 1f, metallic = 0.05f, normalStr = 1.15f)
            enemyMeshes.torsoClothMesh.draw()
            bindMaterial(matTacticalGear, hitTint, 1f, 1f, metallic = 0.12f, normalStr = 1.25f)
            enemyMeshes.torsoGearMesh.draw()

            // --- HEAD & OPS-CORE HELMET + NVG (CHEST -> HEAD) ---
            BoneMatrixUtil.buildBoneMatrix(
                modelMatrix,
                r.px[JointId.CHEST], r.py[JointId.CHEST], r.pz[JointId.CHEST],
                r.px[JointId.HEAD], r.py[JointId.HEAD], r.pz[JointId.HEAD],
                shX, shY, shZ, scaleYToLength = true
            )
            setModelUniforms(modelMatrix)
            bindMaterial(matPolymer, hitTint, 1f, 1f, metallic = 0.05f, normalStr = 0.9f)
            enemyMeshes.headBalaclavaMesh.draw()
            bindMaterial(matTacticalGear, hitTint, 1f, 1f, metallic = 0.16f, normalStr = 1.1f)
            enemyMeshes.headHelmetMesh.draw()
            if (e.alive) {
                GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 1.55f)
                GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 0.22f, 0.88f, 0.48f)
                enemyMeshes.visorMesh.draw()
                GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 0.0f)
            }

            // --- ARMS (SHOULDER -> ELBOW -> HAND) ---
            bindMaterial(matTacticalCloth, hitTint, 1f, 1f, metallic = 0.05f, normalStr = 1.1f)
            drawLimb(r, JointId.SHOULDER_L, JointId.ELBOW_L, shX, shY, shZ, enemyMeshes.upperArmMesh)
            drawLimb(r, JointId.SHOULDER_R, JointId.ELBOW_R, shX, shY, shZ, enemyMeshes.upperArmMesh)
            bindMaterial(matTacticalGear, hitTint, 1f, 1f, metallic = 0.10f, normalStr = 1.1f)
            drawLimb(r, JointId.ELBOW_L, JointId.HAND_L, shX, shY, shZ, enemyMeshes.forearmMesh)
            drawLimb(r, JointId.ELBOW_R, JointId.HAND_R, shX, shY, shZ, enemyMeshes.forearmMesh)

            // --- LEGS (HIP -> KNEE -> FOOT) ---
            bindMaterial(matTacticalCloth, hitTint, 1f, 1f, metallic = 0.05f, normalStr = 1.15f)
            drawLimb(r, JointId.HIP_L, JointId.KNEE_L, hipX, hipY, hipZ, enemyMeshes.thighMesh)
            drawLimb(r, JointId.HIP_R, JointId.KNEE_R, hipX, hipY, hipZ, enemyMeshes.thighMesh)
            drawLimb(r, JointId.KNEE_L, JointId.FOOT_L, hipX, hipY, hipZ, enemyMeshes.shinClothMesh)
            drawLimb(r, JointId.KNEE_R, JointId.FOOT_R, hipX, hipY, hipZ, enemyMeshes.shinClothMesh)

            // Knee pads & combat boots
            bindMaterial(matPolymer, hitTint, 1f, 1f, metallic = 0.18f, normalStr = 1.15f)
            drawLimb(r, JointId.KNEE_L, JointId.FOOT_L, hipX, hipY, hipZ, enemyMeshes.shinGearMesh)
            drawLimb(r, JointId.KNEE_R, JointId.FOOT_R, hipX, hipY, hipZ, enemyMeshes.shinGearMesh)

            // --- ENEMY CARBINE RIFLE (held while alive, physically dropped on death!) ---
            if (e.alive) {
                Matrix.setIdentityM(modelMatrix, 0)
                val gx = r.px[JointId.HAND_R]
                val gy = r.py[JointId.HAND_R] + 0.04f
                val gz = r.pz[JointId.HAND_R]
                Matrix.translateM(modelMatrix, 0, gx, gy, gz)
                Matrix.rotateM(modelMatrix, 0, e.yaw * RAD2DEG, 0f, 1f, 0f)
                setModelUniforms(modelMatrix)

                bindMaterial(matWeapon, 1f, 1f, 1f, metallic = 0.72f, normalStr = 1.0f)
                enemyMeshes.rifleMetalMesh.draw()
                bindMaterial(matPolymer, 1f, 1f, 1f, metallic = 0.15f, normalStr = 1.0f)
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
                    bindMaterial(matWeapon, 1f, 1f, 1f, metallic = 0.72f, normalStr = 1.0f)
                    enemyMeshes.rifleMetalMesh.draw()
                    bindMaterial(matPolymer, 1f, 1f, 1f, metallic = 0.15f, normalStr = 1.0f)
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

    private fun renderFirstPersonWeapon(
        camX: Float, camY: Float, camZ: Float,
        bobRoll: Float, moving: Boolean
    ) {
        GLES30.glUseProgram(sceneProgram)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, camX, camY, camZ)
        Matrix.rotateM(modelMatrix, 0, (camLagYaw + freeAimYaw + recoilYaw) * RAD2DEG, 0f, 1f, 0f)
        Matrix.rotateM(modelMatrix, 0, (camLagPitch + freeAimPitch + recoilPitch) * RAD2DEG, 1f, 0f, 0f)
        Matrix.rotateM(modelMatrix, 0, (bobRoll + recoilRoll + freeAimYaw * 0.45f) * RAD2DEG, 0f, 0f, 1f)

        val reloadDip = if (reloadTimer > 0f) sin((reloadTimer / 1.55f) * PI).toFloat() else 0f
        val swayX = cos(bobTimer) * (if (moving) 0.012f else 0.002f)
        val swayY = sin(bobTimer * 2f) * (if (moving) 0.010f else 0.002f)

        Matrix.translateM(
            modelMatrix, 0,
            0.155f + swayX - reloadDip * 0.06f,
            -0.145f + swayY - reloadDip * 0.10f,
            -0.25f + recoilBack
        )
        if (reloadDip > 0.01f) {
            Matrix.rotateM(modelMatrix, 0, reloadDip * 38f, 0f, 0f, 1f)
            Matrix.rotateM(modelMatrix, 0, -reloadDip * 22f, 1f, 0f, 0f)
        }
        setModelUniforms(modelMatrix)

        GLES30.glUniform1f(uLoc(sceneProgram, "uAlpha"), 1.0f)

        // Brushed gunmetal receiver, barrel, suppressor, EOTech hood
        bindMaterial(matWeapon, 1.0f, 1.0f, 1.0f, metallic = 0.78f, normalStr = 1.0f)
        weaponMeshes.metalMesh.draw()

        // Matte polymer furniture, grip, PEQ-15, SOPMOD stock
        bindMaterial(matPolymer, 1.0f, 1.0f, 1.0f, metallic = 0.14f, normalStr = 1.0f)
        weaponMeshes.polymerMesh.draw()

        // Coyote-tan PMAG magazine
        bindMaterial(matTacticalGear, 1.15f, 1.02f, 0.82f, metallic = 0.10f, normalStr = 1.0f)
        weaponMeshes.magMesh.draw()

        // Tactical armored gloves & articulated fingers
        bindMaterial(matPolymer, 1.12f, 1.06f, 0.96f, metallic = 0.08f, normalStr = 1.2f)
        weaponMeshes.gloveMesh.draw()

        // Rolled tactical jacket sleeves
        bindMaterial(matTacticalCloth, 1.0f, 1.0f, 1.0f, metallic = 0.05f, normalStr = 1.2f)
        weaponMeshes.sleeveMesh.draw()

        // Semi-transparent tinted holographic optic glass
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 0.85f)
        GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 0.16f, 0.34f, 0.42f)
        GLES30.glUniform1f(uLoc(sceneProgram, "uAlpha"), 0.24f)
        weaponMeshes.lensMesh.draw()
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glUniform1f(uLoc(sceneProgram, "uAlpha"), 1.0f)

        // Glowing holographic red reticle
        GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 3.6f)
        GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 1.0f, 0.14f, 0.10f)
        weaponMeshes.reticleMesh.draw()

        // Muzzle flash star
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

        // Tactical green laser sight
        if (health > 0 && reloadTimer <= 0f) {
            var laserDist = 28f
            for (c in lvl.colliders) {
                val d = c.rayIntersect(ox, oy, oz, dx, dy, dz, laserDist)
                if (d != null && d < laserDist) laserDist = d
            }
            val eHit = enemySystem.raycastAll(ox, oy, oz, dx, dy, dz, laserDist)
            if (eHit != null && eHit.dist < laserDist) laserDist = eHit.dist

            val pts = floatArrayOf(
                ox, oy, oz,
                ox + dx * laserDist, oy + dy * laserDist, oz + dz * laserDist
            )
            GLES30.glUniform4f(uLoc(unlitProgram, "uColor"), 0.14f, 0.96f, 0.34f, 0.34f)
            drawLineSegment(pts)
        }

        // Bullet tracers
        for (tr in tracers) {
            val pts = floatArrayOf(tr.x0, tr.y0, tr.z0, tr.x1, tr.y1, tr.z1)
            if (tr.isEnemy) {
                GLES30.glUniform4f(uLoc(unlitProgram, "uColor"), 1.0f, 0.45f, 0.15f, 0.85f)
            } else {
                GLES30.glUniform4f(uLoc(unlitProgram, "uColor"), 1.0f, 0.92f, 0.65f, 0.78f)
            }
            drawLineSegment(pts)
        }

        // Falling night rain streaks on Courtyard map
        if (lvl.hasRain) {
            bloodSystem.updateAndRenderRain(dt, unlitProgram, lineVao, lineVbo, camX, camY, camZ)
        }

        GLES30.glBindVertexArray(0)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun drawLineSegment(pts: FloatArray) {
        val buf = ByteBuffer.allocateDirect(pts.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buf.put(pts)
        buf.position(0)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, pts.size * 4, buf)
        GLES30.glLineWidth(2.4f)
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, 2)
    }

    private fun renderBodycamPostProcess() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, screenW, screenH)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        GLES30.glUseProgram(postProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboColorTex)
        GLES30.glUniform1i(uLoc(postProgram, "uSceneTex"), 0)
        GLES30.glUniform1f(uLoc(postProgram, "uTime"), simTime)
        GLES30.glUniform1f(uLoc(postProgram, "uExposure"), exposure)
        GLES30.glUniform1f(uLoc(postProgram, "uDamage"), damageFlash)
        GLES30.glUniform1f(uLoc(postProgram, "uLensBlood"), lensBlood)
        GLES30.glUniform1f(uLoc(postProgram, "uDistortion"), 0.44f)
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
