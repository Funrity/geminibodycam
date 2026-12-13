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
    val hitMarkerAlpha: Float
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

    @Volatile var hudState = HudState(
        health = 100, ammo = 30, reserveAmmo = 120, reloading = false,
        hostilesLeft = 6, wave = 1, kills = 0, flashlightOn = true,
        crouching = false, gyroOn = false, fps = 60,
        isDead = false, waveCleared = false, hitMarkerAlpha = 0f
    )

    private var sceneProgram = 0
    private var unlitProgram = 0
    private var postProgram = 0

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

    private lateinit var level: LevelGeometry
    private lateinit var weaponMeshes: WeaponMeshes
    private lateinit var enemyMeshes: EnemyMeshes
    private lateinit var matConcrete: MaterialTextures
    private lateinit var matFloor: MaterialTextures
    private lateinit var matMetal: MaterialTextures
    private lateinit var matWeapon: MaterialTextures
    private lateinit var matEnemy: MaterialTextures
    private val enemySystem = EnemySystem()
    private val tracers = mutableListOf<TracerLine>()

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val viewProjMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val normalMatrix = FloatArray(9)

    private var playerX = 0.0f
    private var playerZ = 12.2f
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
    private var enemyFlashPos = floatArrayOf(0f, 1.3f, 0f)
    private var fireCooldown = 0f
    private var reloadTimer = 0f

    private var health = 100
    private var ammo = 30
    private var reserveAmmo = 120
    private var kills = 0
    private var flashlightOn = true
    private var crouching = false
    private var damageFlash = 0f
    private var hitMarkerAlpha = 0f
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
    fun toggleGyro() { gyroEnabled = !gyroEnabled }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.03f, 0.035f, 0.04f, 1.0f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)

        sceneProgram = createProgram(ShaderSources.SCENE_VERTEX, ShaderSources.SCENE_FRAGMENT)
        unlitProgram = createProgram(ShaderSources.UNLIT_VERTEX, ShaderSources.UNLIT_FRAGMENT)
        postProgram = createProgram(ShaderSources.POST_VERTEX, ShaderSources.POST_FRAGMENT)

        matConcrete = ProceduralTextures.createConcreteWall()
        matFloor = ProceduralTextures.createWetFloor()
        matMetal = ProceduralTextures.createRustedMetal()
        matWeapon = ProceduralTextures.createGunmetal()
        matEnemy = ProceduralTextures.createTacticalGear()

        level = LevelBuilder.buildWarehouse()
        weaponMeshes = WeaponModel.build()
        enemyMeshes = enemySystem.buildEnemyMeshes()

        initPostQuad()
        initDynamicLineBuffer()
        resetSession(wave = 1)
        lastFrameNs = System.nanoTime()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        screenW = max(1, width)
        screenH = max(1, height)
        fboW = max(320, (screenW * 0.85f).toInt())
        fboH = max(240, (screenH * 0.85f).toInt())
        createFramebuffer(fboW, fboH)

        val aspect = screenW.toFloat() / screenH.toFloat()
        Matrix.perspectiveM(projMatrix, 0, 76f, aspect, 0.06f, 65f)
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
        renderSceneToFbo()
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
            hitMarkerAlpha = hitMarkerAlpha
        )
    }

    private fun resetSession(wave: Int) {
        playerX = 0.0f
        playerZ = 12.2f
        bodyYaw = 0.0f
        bodyPitch = 0.0f
        camLagYaw = 0.0f
        camLagPitch = 0.0f
        freeAimYaw = 0.0f
        freeAimPitch = 0.0f
        health = 100
        ammo = 30
        reserveAmmo = 120
        reloadTimer = 0f
        damageFlash = 0f
        hitMarkerAlpha = 0f
        if (wave == 1) kills = 0
        tracers.clear()
        enemySystem.spawnWave(wave)
    }

    private fun updateSimulation(dt: Float) {
        if (pendingRestart) {
            pendingRestart = false
            val nextWave = if (health > 0 && enemySystem.aliveCount() == 0) enemySystem.waveNumber + 1 else 1
            resetSession(nextWave)
            return
        }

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

        if (damageFlash > 0f) damageFlash = max(0f, damageFlash - dt * 1.7f)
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

        if (health <= 0) {
            eyeHeight += (0.28f - eyeHeight) * min(1f, dt * 5f)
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
        if (!collidesPlayer(nextX, playerZ)) playerX = nextX
        val nextZ = playerZ + vz * dt
        if (!collidesPlayer(playerX, nextZ)) playerZ = nextZ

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
                fireWeapon()
            } else {
                fireCooldown = 0.28f
                soundEngine.playDryClick()
                if (reserveAmmo > 0) {
                    reloadTimer = 1.55f
                    soundEngine.playReload()
                }
            }
        }

        val targetExposure = if (muzzleFlashTimer > 0f) 1.75f else if (flashlightOn) 1.28f else 1.42f
        exposure += (targetExposure - exposure) * min(1f, dt * 5.0f)

        enemySystem.update(
            dt = dt,
            playerX = playerX,
            playerY = eyeHeight,
            playerZ = playerZ,
            colliders = level.colliders
        ) { ex, ey, ez, hitPlayer ->
            enemyFlashTimer = 0.08f
            enemyFlashPos[0] = ex
            enemyFlashPos[1] = ey
            enemyFlashPos[2] = ez
            val dist = sqrt((playerX - ex) * (playerX - ex) + (playerZ - ez) * (playerZ - ez))
            soundEngine.playEnemyShot(dist)
            if (hitPlayer) soundEngine.playPlayerHurt() else soundEngine.playBulletWhiz()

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
                recoilPitch += 0.045f
                recoilRoll += (Random.nextFloat() - 0.5f) * 0.18f
            }
        }
    }

    private fun fireWeapon() {
        ammo--
        fireCooldown = 0.105f
        muzzleFlashTimer = 0.065f
        soundEngine.playRifleShot()

        val randYaw = (Random.nextFloat() - 0.5f) * 0.032f
        val randRoll = (Random.nextFloat() - 0.5f) * 0.085f
        recoilPitch = min(0.22f, recoilPitch + 0.042f)
        recoilYaw += randYaw
        recoilBack = min(0.095f, recoilBack + 0.045f)
        recoilRoll += randRoll
        bodyPitch = (bodyPitch + 0.016f).coerceIn(-1.18f, 1.18f)
        bodyYaw += randYaw * 0.55f

        enemySystem.alertAllNear(playerX, playerZ, 26f)

        val aimYaw = camLagYaw + freeAimYaw + recoilYaw
        val aimPitch = camLagPitch + freeAimPitch + recoilPitch * 0.65f
        val dirX = -sin(aimYaw) * cos(aimPitch)
        val dirY = sin(aimPitch)
        val dirZ = -cos(aimYaw) * cos(aimPitch)

        val originX = playerX
        val originY = eyeHeight - 0.04f
        val originZ = playerZ
        val maxRange = 45f

        var hitDist = maxRange
        for (c in level.colliders) {
            val d = c.rayIntersect(originX, originY, originZ, dirX, dirY, dirZ, hitDist)
            if (d != null && d < hitDist) {
                hitDist = d
            }
        }

        val enemyHit = enemySystem.raycastEnemies(originX, originY, originZ, dirX, dirY, dirZ, hitDist)
        if (enemyHit == null && hitDist < maxRange) soundEngine.playWallImpact(hitDist)
        if (enemyHit != null) {
            val (idx, headshot, dist) = enemyHit
            hitDist = dist
            hitMarkerAlpha = 1.0f
            soundEngine.playHitConfirm(headshot)
            val killed = enemySystem.applyDamage(idx, headshot)
            if (killed) kills++
        }

        val startX = originX + cos(aimYaw) * 0.14f + dirX * 0.72f
        val startY = originY - 0.11f + dirY * 0.72f
        val startZ = originZ - sin(aimYaw) * 0.14f + dirZ * 0.72f
        tracers.add(
            TracerLine(
                startX, startY, startZ,
                originX + dirX * hitDist, originY + dirY * hitDist, originZ + dirZ * hitDist,
                life = 0.055f,
                isEnemy = false
            )
        )
    }

    private fun collidesPlayer(px: Float, pz: Float): Boolean {
        val r = 0.42f
        for (c in level.colliders) {
            if (c.maxY < 0.2f || c.minY > eyeHeight + 0.15f) continue
            if (px + r > c.minX && px - r < c.maxX && pz + r > c.minZ && pz - r < c.maxZ) {
                return true
            }
        }
        return false
    }

    private fun renderSceneToFbo() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
        GLES30.glViewport(0, 0, fboW, fboH)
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

        val flicker = if (sin(simTime * 37.0f) * sin(simTime * 11.3f) > 0.52f) 0.22f else 1.0f
        val lightColors = floatArrayOf(
            3.2f, 3.4f, 3.6f,
            2.9f, 3.1f, 3.2f,
            3.4f * flicker, 3.5f * flicker, 3.3f * flicker,
            2.6f, 2.8f, 3.0f
        )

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

        GLES30.glUniform3fv(uLoc(sceneProgram, "uLightPos"), 4, level.lightPositions, 0)
        GLES30.glUniform3fv(uLoc(sceneProgram, "uLightColor"), 4, lightColors, 0)
        GLES30.glUniform1f(uLoc(sceneProgram, "uFogDensity"), 0.042f)

        GLES30.glUniform1i(uLoc(sceneProgram, "uAlbedoMap"), 0)
        GLES30.glUniform1i(uLoc(sceneProgram, "uNormalMap"), 1)
        GLES30.glUniform1i(uLoc(sceneProgram, "uRoughMap"), 2)

        Matrix.setIdentityM(modelMatrix, 0)
        setModelUniforms(modelMatrix)

        bindMaterial(matFloor, tintR = 1.0f, tintG = 1.0f, tintB = 1.0f, metallic = 0.05f, normalStr = 1.25f)
        level.floorMesh.draw()

        bindMaterial(matConcrete, tintR = 1.0f, tintG = 1.0f, tintB = 1.0f, metallic = 0.02f, normalStr = 1.35f)
        level.concreteMesh.draw()

        bindMaterial(matMetal, tintR = 1.0f, tintG = 1.0f, tintB = 1.0f, metallic = 0.62f, normalStr = 1.35f)
        level.metalMesh.draw()

        GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 2.4f)
        GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 0.88f, 0.94f, 1.0f)
        level.lampEmissiveMesh.draw()
        GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 0.0f)

        for (e in enemySystem.enemies) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, e.x, 0f, e.z)
            Matrix.rotateM(modelMatrix, 0, e.yaw * RAD2DEG, 0f, 1f, 0f)
            if (!e.alive) {
                Matrix.rotateM(modelMatrix, 0, -90f * e.fallProgress, 1f, 0f, 0f)
                Matrix.translateM(modelMatrix, 0, 0f, -0.14f * e.fallProgress, 0f)
            }
            val bodyMat = modelMatrix.copyOf()
            setModelUniforms(bodyMat)

            val hit = if (e.hitFlashTimer > 0f) 1.55f else 1.0f
            // форма
            bindMaterial(matEnemy, tintR = 2.5f * hit, tintG = 2.6f, tintB = 2.0f, metallic = 0.04f, normalStr = 1.2f)
            enemyMeshes.clothMesh.draw()
            // разгрузка, каска, перчатки
            bindMaterial(matEnemy, tintR = 1.25f * hit, tintG = 1.28f, tintB = 1.2f, metallic = 0.10f, normalStr = 1.3f)
            enemyMeshes.gearMesh.draw()
            // винтовка
            bindMaterial(matWeapon, tintR = 1.0f * hit, tintG = 1.0f, tintB = 1.0f, metallic = 0.72f, normalStr = 1.0f)
            enemyMeshes.rifleMetalMesh.draw()
            bindMaterial(matWeapon, tintR = 0.30f * hit, tintG = 0.30f, tintB = 0.30f, metallic = 0.10f, normalStr = 1.3f)
            enemyMeshes.riflePolyMesh.draw()

            // ноги с шагом
            val swing = if (e.alive) sin(e.walkPhase) * 34f * e.walkAmount else 0f
            for (side in 0 until 2) {
                val sgn = if (side == 0) 1f else -1f
                System.arraycopy(bodyMat, 0, modelMatrix, 0, 16)
                Matrix.translateM(modelMatrix, 0, 0.10f * sgn, 0.92f, 0f)
                Matrix.rotateM(modelMatrix, 0, swing * sgn, 1f, 0f, 0f)
                setModelUniforms(modelMatrix)
                bindMaterial(matEnemy, tintR = 2.2f * hit, tintG = 2.3f, tintB = 1.8f, metallic = 0.04f, normalStr = 1.2f)
                enemyMeshes.legClothMesh.draw()
                bindMaterial(matEnemy, tintR = 1.0f * hit, tintG = 1.0f, tintB = 1.0f, metallic = 0.12f, normalStr = 1.3f)
                enemyMeshes.legGearMesh.draw()
            }
            setModelUniforms(bodyMat)

            if (e.alive) {
                GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 1.35f)
                GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 0.25f, 0.82f, 0.52f)
                enemyMeshes.visorMesh.draw()
                if (e.muzzleFlashTimer > 0f) {
                    GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 5.0f)
                    GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 1.0f, 0.72f, 0.32f)
                    enemyMeshes.flashMesh.draw()
                }
                GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 0.0f)
            }
        }

        if (health > 0) {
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

            bindMaterial(matWeapon, tintR = 1.0f, tintG = 1.0f, tintB = 1.0f, metallic = 0.72f, normalStr = 1.0f)
            weaponMeshes.bodyMesh.draw()

            bindMaterial(matWeapon, tintR = 0.30f, tintG = 0.30f, tintB = 0.30f, metallic = 0.10f, normalStr = 1.4f)
            weaponMeshes.polymerMesh.draw()

            // магазин: выброс и вставка нового во время перезарядки
            val rp = if (reloadTimer > 0f) 1f - reloadTimer / 1.55f else 0f
            val magDrop = when {
                rp <= 0f -> 0f
                rp < 0.16f -> 0f
                rp < 0.30f -> smoothStep((rp - 0.16f) / 0.14f)
                rp < 0.55f -> 1f
                rp < 0.65f -> 1f - smoothStep((rp - 0.55f) / 0.10f)
                else -> 0f
            }
            val magHidden = rp in 0.30f..0.55f
            if (!magHidden) {
                Matrix.translateM(modelMatrix, 0, 0f, -0.30f * magDrop, 0.02f * magDrop)
                setModelUniforms(modelMatrix)
                bindMaterial(matWeapon, tintR = 0.34f, tintG = 0.34f, tintB = 0.34f, metallic = 0.12f, normalStr = 1.4f)
                weaponMeshes.magMesh.draw()
                Matrix.translateM(modelMatrix, 0, 0f, 0.30f * magDrop, -0.02f * magDrop)
                setModelUniforms(modelMatrix)
            }

            bindMaterial(matEnemy, tintR = 2.2f, tintG = 2.3f, tintB = 1.8f, metallic = 0.04f, normalStr = 1.2f)
            weaponMeshes.sleeveMesh.draw()
            bindMaterial(matEnemy, tintR = 0.9f, tintG = 0.9f, tintB = 0.9f, metallic = 0.08f, normalStr = 1.4f)
            weaponMeshes.gloveMesh.draw()

            if (flashlightOn) {
                GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 3.0f)
                GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 1.0f, 0.96f, 0.82f)
                weaponMeshes.lensMesh.draw()
                GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 0.0f)
            }

            GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 3.2f)
            GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 1.0f, 0.14f, 0.10f)
            weaponMeshes.reticleMesh.draw()

            if (muzzleFlashTimer > 0f) {
                GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 5.5f)
                GLES30.glUniform3f(uLoc(sceneProgram, "uTint"), 1.0f, 0.78f, 0.35f)
                weaponMeshes.muzzleFlashMesh.draw()
            }
            GLES30.glUniform1f(uLoc(sceneProgram, "uEmissive"), 0.0f)
        }

        renderLaserAndTracers(flashPosX, flashPosY, flashPosZ, flashDirX, flashDirY, flashDirZ)
    }

    private fun renderLaserAndTracers(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float
    ) {
        GLES30.glUseProgram(unlitProgram)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
        Matrix.setIdentityM(modelMatrix, 0)
        GLES30.glUniformMatrix4fv(uLoc(unlitProgram, "uModel"), 1, false, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(uLoc(unlitProgram, "uViewProj"), 1, false, viewProjMatrix, 0)

        GLES30.glBindVertexArray(lineVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, lineVbo)

        if (health > 0 && reloadTimer <= 0f) {
            var laserDist = 26f
            for (c in level.colliders) {
                val d = c.rayIntersect(ox, oy, oz, dx, dy, dz, laserDist)
                if (d != null && d < laserDist) laserDist = d
            }
            val eHit = enemySystem.raycastEnemies(ox, oy, oz, dx, dy, dz, laserDist)
            if (eHit != null && eHit.third < laserDist) laserDist = eHit.third

            val pts = floatArrayOf(
                ox, oy, oz,
                ox + dx * laserDist, oy + dy * laserDist, oz + dz * laserDist
            )
            GLES30.glUniform4f(uLoc(unlitProgram, "uColor"), 0.15f, 0.95f, 0.35f, 0.32f)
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

        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun drawLineSegment(pts: FloatArray) {
        val buf = ByteBuffer.allocateDirect(pts.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buf.put(pts)
        buf.position(0)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, pts.size * 4, buf)
        GLES30.glLineWidth(2.5f)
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
        GLES30.glUniform1f(uLoc(postProgram, "uDistortion"), 0.44f)
        GLES30.glUniform2f(uLoc(postProgram, "uTexelSize"), 1.0f / fboW.toFloat(), 1.0f / fboH.toFloat())

        GLES30.glBindVertexArray(quadVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
        GLES30.glBindVertexArray(0)
    }

    private fun smoothStep(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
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

        val fbos = IntArray(1)
        val texs = IntArray(1)
        val rbs = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        GLES30.glGenRenderbuffers(1, rbs, 0)

        fboId = fbos[0]
        fboColorTex = texs[0]
        fboDepthRb = rbs[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboColorTex)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, fboDepthRb)
        GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, w, h)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
            GLES30.GL_TEXTURE_2D, fboColorTex, 0
        )
        GLES30.glFramebufferRenderbuffer(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT,
            GLES30.GL_RENDERBUFFER, fboDepthRb
        )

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
        val vaos = IntArray(1)
        val vbos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(1, vbos, 0)
        quadVao = vaos[0]

        GLES30.glBindVertexArray(quadVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbos[0])
        val buf = ByteBuffer.allocateDirect(verts.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buf.put(verts)
        buf.position(0)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, verts.size * 4, buf, GLES30.GL_STATIC_DRAW)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 4 * 4, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 4 * 4, 2 * 4)
        GLES30.glBindVertexArray(0)
    }

    private fun initDynamicLineBuffer() {
        val vaos = IntArray(1)
        val vbos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(1, vbos, 0)
        lineVao = vaos[0]
        lineVbo = vbos[0]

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
