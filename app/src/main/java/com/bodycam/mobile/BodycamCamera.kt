package com.bodycam.mobile

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Physical spring-damper simulation of a chest/vest-mounted bodycam.
 * Replaces simple sinusoidal bob with distinct responses to walking, sprinting,
 * sudden braking, sharp turning, crouching, landing impacts, taking damage, and stress.
 */
class BodycamCamera {

    // Lagged body orientation (vest inertia)
    var lagYaw: Float = 0f
    var lagPitch: Float = 0f

    // Spring-damper states: (value, velocity)
    private var posY = 0f; private var velY = 0f
    private var posX = 0f; private var velX = 0f
    private var pitchOff = 0f; private var velPitch = 0f
    private var rollOff = 0f; private var velRoll = 0f

    // Previous frame tracking for real acceleration & angular velocity
    private var prevVx = 0f
    private var prevVz = 0f
    private var prevYaw = 0f
    private var prevCrouch = false
    private var stridePhase = 0f
    private var leftFootNext = true
    private var noiseTime = 0f

    // Outputs consumed by renderer
    var outOffsetX: Float = 0f
        private set
    var outOffsetY: Float = 0f
        private set
    var outPitchOffset: Float = 0f
        private set
    var outRoll: Float = -0.042f // Natural slight vest-mount tilt (~-2.4 deg)
        private set
    var outFov: Float = 76f
        private set

    fun reset(yaw: Float, pitch: Float) {
        lagYaw = yaw
        lagPitch = pitch
        prevYaw = yaw
        posY = 0f; velY = 0f
        posX = 0f; velX = 0f
        pitchOff = 0f; velPitch = 0f
        rollOff = 0f; velRoll = 0f
        prevVx = 0f; prevVz = 0f
        prevCrouch = false
        stridePhase = 0f
        outFov = 76f
    }

    /** Called on real footstep heel-strike: injects asymmetric vest impact impulse */
    fun onFootstep(isSprinting: Boolean, isCrouching: Boolean) {
        val side = if (leftFootNext) -1f else 1f
        leftFootNext = !leftFootNext

        val mult = when {
            isSprinting -> 1.65f
            isCrouching -> 0.55f
            else -> 1.0f
        }
        // Sharp downward heel-strike compression + slight lateral roll & forward nod
        velY -= 0.42f * mult
        velX += side * 0.14f * mult
        velRoll += side * 0.24f * mult
        velPitch -= 0.12f * mult
    }

    /** Called on landing from stairs/drop */
    fun onLandingImpact(fallSpeed: Float) {
        val strength = (fallSpeed / 5.5f).coerceIn(0.35f, 2.2f)
        velY -= 1.35f * strength
        velPitch -= 0.55f * strength
        velRoll += (Random.nextFloat() - 0.5f) * 0.45f * strength
    }

    /** Called when player takes gunfire hit */
    fun onDamageImpulse(damageIntensity: Float) {
        val s = damageIntensity.coerceIn(0f, 1.5f)
        val dir = if (Random.nextBoolean()) 1f else -1f
        velPitch += (0.55f + Random.nextFloat() * 0.35f) * s
        velRoll += dir * (0.95f + Random.nextFloat() * 0.45f) * s
        velY -= 0.45f * s
    }

    /** Called when firing weapon */
    fun onWeaponRecoil(recoilKick: Float) {
        velPitch += 0.26f * recoilKick
        velRoll += (Random.nextFloat() - 0.5f) * 0.22f * recoilKick
    }

    fun update(
        dt: Float,
        bodyYaw: Float,
        bodyPitch: Float,
        vx: Float,
        vz: Float,
        isSprinting: Boolean,
        isCrouching: Boolean,
        isAds: Boolean,
        stress: StressSystem,
        shakeSetting: Float
    ) {
        noiseTime += dt

        // 1. Vest rotational inertia (tracks torso with realistic weight)
        val lagRate = if (isAds) 16.5f else 11.0f
        val lagAlpha = min(1f, dt * lagRate)
        lagYaw += (bodyYaw - lagYaw) * lagAlpha
        lagPitch += (bodyPitch - lagPitch) * lagAlpha

        // 2. Angular velocity -> lateral camera bank + perspective shift on sharp turns
        var dYaw = bodyYaw - prevYaw
        while (dYaw > Math.PI) dYaw -= (2.0 * Math.PI).toFloat()
        while (dYaw < -Math.PI) dYaw += (2.0 * Math.PI).toFloat()
        prevYaw = bodyYaw
        val yawRate = (dYaw / dt).coerceIn(-6.5f, 6.5f)
        velRoll += (-yawRate * 0.14f) * dt * 8.0f

        // 3. Linear acceleration / sudden braking impulse!
        val ax = (vx - prevVx) / dt
        val az = (vz - prevVz) / dt
        prevVx = vx; prevVz = vz
        val fwdX = -sin(bodyYaw)
        val fwdZ = -cos(bodyYaw)
        val fwdAccel = (ax * fwdX + az * fwdZ).coerceIn(-22f, 22f)
        // Sudden stop (negative fwdAccel) pitches bodycam slightly forward on vest strap
        if (abs(fwdAccel) > 2.5f) {
            velPitch += (fwdAccel * 0.0085f) * dt * 9.0f
        }

        // 4. Crouch / stand transition spring bump
        if (isCrouching != prevCrouch) {
            prevCrouch = isCrouching
            velY += if (isCrouching) -0.45f else 0.35f
            velPitch += if (isCrouching) -0.18f else 0.14f
            velRoll += if (isCrouching) -0.16f else 0.12f
        }

        // 5. Continuous subtle chest breathing & sprint forward lean
        val speed2d = sqrt(vx * vx + vz * vz)
        if (speed2d > 0.25f) {
            stridePhase += dt * (if (isSprinting) 11.5f else 7.2f)
        }
        val breathY = sin(stress.breathCycle) * (0.0045f + stress.breathIntensity * 0.0085f)
        val breathPitch = cos(stress.breathCycle) * (0.003f + stress.breathIntensity * 0.007f)

        // Organic unpredictable micro-drift (layered prime frequencies, never uniform)
        val organicRoll = (sin(noiseTime * 1.93f) * 0.5f + cos(noiseTime * 4.37f) * 0.3f + sin(noiseTime * 7.81f) * 0.2f) *
            (0.006f + stress.stress * 0.012f)
        val organicPitch = (cos(noiseTime * 2.21f) * 0.5f + sin(noiseTime * 5.17f) * 0.3f) *
            (0.005f + stress.stress * 0.010f)

        // 6. Integrate damped springs (k = stiffness, c = damping)
        fun stepSpring(p: Float, v: Float, target: Float, k: Float, c: Float): Pair<Float, Float> {
            val acc = (target - p) * k - v * c
            val nv = v + acc * dt
            val np = p + nv * dt
            return np to nv
        }

        val sY = stepSpring(posY, velY, 0f, 115f, 15.5f)
        posY = sY.first.coerceIn(-0.14f, 0.10f); velY = sY.second

        val sX = stepSpring(posX, velX, 0f, 85f, 13.0f)
        posX = sX.first.coerceIn(-0.07f, 0.07f); velX = sX.second

        val targetPitch = if (isSprinting) -0.028f else 0f
        val sP = stepSpring(pitchOff, velPitch, targetPitch, 95f, 14.0f)
        pitchOff = sP.first.coerceIn(-0.22f, 0.22f); velPitch = sP.second

        val targetRoll = -0.040f // Slight vest harness cant
        val sR = stepSpring(rollOff, velRoll, targetRoll, 90f, 13.5f)
        rollOff = sR.first.coerceIn(-0.32f, 0.32f); velRoll = sR.second

        // Apply user shake intensity setting (and calm slightly while aiming down sights)
        val adsScale = if (isAds) 0.42f else 1.0f
        val scale = shakeSetting.coerceIn(0f, 1.5f) * adsScale

        outOffsetX = posX * scale
        outOffsetY = (posY + breathY) * scale
        outPitchOffset = (pitchOff + breathPitch + organicPitch + stress.tremorY * 0.7f) * scale
        outRoll = targetRoll + ((rollOff - targetRoll) + organicRoll + stress.tremorX * 0.9f) * scale

        // Dynamic FOV: narrows smoothly on ADS, widens slightly during sprint
        val targetFov = when {
            isAds -> 58f
            isSprinting -> 81f
            else -> 76f
        }
        outFov += (targetFov - outFov) * min(1f, dt * 10f)
    }
}
