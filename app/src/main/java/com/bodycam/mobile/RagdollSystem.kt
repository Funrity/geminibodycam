package com.bodycam.mobile

import android.opengl.Matrix
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

object JointId {
    const val PELVIS = 0
    const val CHEST = 1
    const val HEAD = 2
    const val SHOULDER_L = 3
    const val ELBOW_L = 4
    const val HAND_L = 5
    const val SHOULDER_R = 6
    const val ELBOW_R = 7
    const val HAND_R = 8
    const val HIP_L = 9
    const val KNEE_L = 10
    const val FOOT_L = 11
    const val HIP_R = 12
    const val KNEE_R = 13
    const val FOOT_R = 14
    const val COUNT = 15
}

data class RagdollStick(
    val a: Int,
    val b: Int,
    val restLen: Float,
    val stiffness: Float = 1.0f,
    val minOnly: Boolean = false
)

class DroppedRifle(
    var x: Float, var y: Float, var z: Float,
    var vx: Float, var vy: Float, var vz: Float,
    var yaw: Float, var pitch: Float, var roll: Float,
    var vYaw: Float, var vPitch: Float, var vRoll: Float,
    var settled: Boolean = false,
    var bouncedOnce: Boolean = false
)

class RagdollBody {
    val px = FloatArray(JointId.COUNT)
    val py = FloatArray(JointId.COUNT)
    val pz = FloatArray(JointId.COUNT)

    val ox = FloatArray(JointId.COUNT)
    val oy = FloatArray(JointId.COUNT)
    val oz = FloatArray(JointId.COUNT)

    val radius = floatArrayOf(
        0.13f, // PELVIS
        0.16f, // CHEST
        0.115f, // HEAD
        0.10f, 0.075f, 0.06f, // L ARM
        0.10f, 0.075f, 0.06f, // R ARM
        0.10f, 0.085f, 0.075f, // L LEG
        0.10f, 0.085f, 0.075f  // R LEG
    )

    val invMass = floatArrayOf(
        0.75f, // PELVIS (heavier core)
        0.65f, // CHEST
        1.15f, // HEAD (snaps dramatically on headshots)
        1.00f, 1.20f, 1.35f,
        1.00f, 1.20f, 1.35f,
        0.90f, 1.05f, 1.10f,
        0.90f, 1.05f, 1.10f
    )

    private val sticks = ArrayList<RagdollStick>(32)
    var active: Boolean = false
    var age: Float = 0f
    var sleepTimer: Float = 0f
    var poolSpawned: Boolean = false
    var bodyThudPlayed: Boolean = false
    var droppedRifle: DroppedRifle? = null

    /**
     * Initializes the 15 skeleton joints from the exact current pose of a living EnemyActor
     * so transitioning from alive -> ragdoll has zero visual pop.
     */
    fun poseFromLiving(
        x: Float,
        z: Float,
        yaw: Float,
        walkPhase: Float,
        walkAmount: Float,
        hitFlinch: Float,
        crouchBlend: Float = 0f,
        peekLean: Float = 0f,
        reloadDip: Float = 0f
    ) {
        val fwdX = sin(yaw)
        val fwdZ = cos(yaw)
        val rightX = cos(yaw)
        val rightZ = -sin(yaw)

        fun setJ(id: Int, lx: Float, ly: Float, lz: Float) {
            val wx = x + rightX * lx + fwdX * lz
            val wz = z + rightZ * lx + fwdZ * lz
            px[id] = wx; py[id] = ly; pz[id] = wz
            ox[id] = wx; oy[id] = ly; oz[id] = wz
        }

        val c = crouchBlend.coerceIn(0f, 1f)
        val leanX = peekLean.coerceIn(-1f, 1f) * 0.22f
        val rDip = reloadDip.coerceIn(0f, 1f)

        val stride = sin(walkPhase) * (0.24f - c * 0.10f) * walkAmount
        val liftL = max(0f, cos(walkPhase)) * 0.08f * walkAmount
        val liftR = max(0f, -cos(walkPhase)) * 0.08f * walkAmount
        val bob = abs(sin(walkPhase)) * 0.032f * walkAmount
        val flinchBack = hitFlinch * 0.12f

        // Realistic crouch lowers pelvis & leans torso slightly forward
        val dropY = c * 0.40f
        val crouchFwd = c * 0.11f

        // Core spine with tactical corner lean
        setJ(JointId.PELVIS, leanX * 0.25f, 0.92f - dropY + bob, -c * 0.04f)
        setJ(JointId.CHEST, leanX * 0.80f, 1.38f - dropY * 1.05f + bob, crouchFwd - flinchBack * 0.7f)
        setJ(JointId.HEAD, leanX * 1.05f, 1.66f - dropY * 1.08f + bob, crouchFwd + 0.03f - flinchBack)

        // Shoulders & arms aiming tactical carbine forward (+Z), dipping naturally during reload
        val armYOff = -dropY * 1.05f - rDip * 0.14f + bob
        setJ(JointId.SHOULDER_L, -0.22f + leanX * 0.80f, 1.40f - dropY * 1.05f + bob, crouchFwd - flinchBack * 0.6f)
        setJ(JointId.ELBOW_L, -0.24f + leanX * 0.85f + rDip * 0.08f, 1.18f + armYOff, 0.20f + crouchFwd - rDip * 0.06f)
        setJ(JointId.HAND_L, -0.05f + leanX * 0.90f + rDip * 0.10f, 1.24f + armYOff - rDip * 0.06f, 0.44f + crouchFwd - rDip * 0.14f)

        setJ(JointId.SHOULDER_R, 0.22f + leanX * 0.80f, 1.40f - dropY * 1.05f + bob, crouchFwd - flinchBack * 0.6f)
        setJ(JointId.ELBOW_R, 0.25f + leanX * 0.85f, 1.16f + armYOff, 0.14f + crouchFwd)
        setJ(JointId.HAND_R, 0.08f + leanX * 0.90f, 1.22f + armYOff, 0.26f + crouchFwd - rDip * 0.04f)

        // Hips, bent knees when crouching, and planted boots
        setJ(JointId.HIP_L, -0.11f + leanX * 0.20f, 0.88f - dropY + bob, -c * 0.04f)
        setJ(JointId.KNEE_L, -0.13f, 0.47f - c * 0.18f + liftL * 0.6f, stride * 0.55f + 0.05f + c * 0.22f)
        setJ(JointId.FOOT_L, -0.13f, 0.07f + liftL, stride + c * 0.08f)

        setJ(JointId.HIP_R, 0.11f + leanX * 0.20f, 0.88f - dropY + bob, -c * 0.04f)
        setJ(JointId.KNEE_R, 0.13f, 0.47f - c * 0.26f + liftR * 0.6f, -stride * 0.55f + 0.05f - c * 0.08f)
        setJ(JointId.FOOT_R, 0.13f, 0.07f + liftR, -stride - c * 0.22f)
    }

    /**
     * Activates full Verlet physics ragdoll with realistic directional bullet impulse!
     */
    fun activateRagdoll(
        impactJoint: Int,
        bulletDirX: Float,
        bulletDirY: Float,
        bulletDirZ: Float,
        isHeadshot: Boolean,
        yaw: Float
    ) {
        active = true
        age = 0f
        sleepTimer = 0f
        poolSpawned = false
        bodyThudPlayed = false

        buildConstraintsFromCurrentPose()

        // Spawn dropped rifle detaching from the operator's hands
        val rx = (px[JointId.HAND_L] + px[JointId.HAND_R]) * 0.5f
        val ry = (py[JointId.HAND_L] + py[JointId.HAND_R]) * 0.5f
        val rz = (pz[JointId.HAND_L] + pz[JointId.HAND_R]) * 0.5f
        droppedRifle = DroppedRifle(
            x = rx, y = ry, z = rz,
            vx = bulletDirX * 1.4f + (Random.nextFloat() - 0.5f) * 1.8f,
            vy = 1.2f + Random.nextFloat() * 1.1f,
            vz = bulletDirZ * 1.4f + (Random.nextFloat() - 0.5f) * 1.8f,
            yaw = yaw,
            pitch = (Random.nextFloat() - 0.5f) * 0.4f,
            roll = (Random.nextFloat() - 0.5f) * 0.6f,
            vYaw = (Random.nextFloat() - 0.5f) * 6.5f,
            vPitch = (Random.nextFloat() - 0.5f) * 5.0f,
            vRoll = (Random.nextFloat() - 0.5f) * 8.5f
        )

        // Apply localized ballistic impact impulse!
        val baseForce = if (isHeadshot) 5.8f else 4.4f
        applyImpulse(impactJoint, bulletDirX * baseForce, bulletDirY * baseForce + 0.85f, bulletDirZ * baseForce)

        // Secondary shockwave to neighboring core joints + subtle natural rotational twist
        val twist = (Random.nextFloat() - 0.5f) * 1.6f
        if (isHeadshot) {
            // Head snaps sharply backward; knees buckle immediately
            applyImpulse(JointId.HEAD, bulletDirX * 3.8f, 1.25f, bulletDirZ * 3.8f)
            applyImpulse(JointId.CHEST, bulletDirX * 1.9f, 0.25f, bulletDirZ * 1.9f)
            applyImpulse(JointId.KNEE_L, sin(yaw) * 1.4f, -0.6f, cos(yaw) * 1.4f)
            applyImpulse(JointId.KNEE_R, sin(yaw) * 1.1f, -0.6f, cos(yaw) * 1.1f)
        } else {
            applyImpulse(JointId.CHEST, bulletDirX * 2.5f + twist * 0.4f, 0.35f, bulletDirZ * 2.5f)
            applyImpulse(JointId.PELVIS, bulletDirX * 1.8f, 0.1f, bulletDirZ * 1.8f)
            applyImpulse(JointId.SHOULDER_L, bulletDirX * 1.4f - twist * 0.6f, 0.4f, bulletDirZ * 1.4f)
            applyImpulse(JointId.SHOULDER_R, bulletDirX * 1.4f + twist * 0.6f, 0.4f, bulletDirZ * 1.4f)
        }
    }

    /**
     * Applies an impulse (in m/s velocity delta) to a ragdoll joint (used on death AND post-mortem shots).
     */
    fun applyImpulse(joint: Int, vx: Float, vy: Float, vz: Float) {
        if (joint !in 0 until JointId.COUNT) return
        sleepTimer = 0f
        val stepScale = 0.016f * invMass[joint]
        ox[joint] -= vx * stepScale
        oy[joint] -= vy * stepScale
        oz[joint] -= vz * stepScale
    }

    private fun buildConstraintsFromCurrentPose() {
        sticks.clear()
        fun addBone(a: Int, b: Int, stiffness: Float = 1.0f, minOnly: Boolean = false) {
            val dx = px[b] - px[a]; val dy = py[b] - py[a]; val dz = pz[b] - pz[a]
            val dist = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.05f)
            sticks.add(RagdollStick(a, b, dist, stiffness, minOnly))
        }
        fun addFixed(a: Int, b: Int, len: Float, stiffness: Float = 0.9f, minOnly: Boolean = false) {
            sticks.add(RagdollStick(a, b, len, stiffness, minOnly))
        }

        // Primary anatomical bones
        addBone(JointId.PELVIS, JointId.CHEST)
        addBone(JointId.CHEST, JointId.HEAD)

        addBone(JointId.CHEST, JointId.SHOULDER_L)
        addBone(JointId.SHOULDER_L, JointId.ELBOW_L)
        addBone(JointId.ELBOW_L, JointId.HAND_L)

        addBone(JointId.CHEST, JointId.SHOULDER_R)
        addBone(JointId.SHOULDER_R, JointId.ELBOW_R)
        addBone(JointId.ELBOW_R, JointId.HAND_R)

        addBone(JointId.PELVIS, JointId.HIP_L)
        addBone(JointId.HIP_L, JointId.KNEE_L)
        addBone(JointId.KNEE_L, JointId.FOOT_L)

        addBone(JointId.PELVIS, JointId.HIP_R)
        addBone(JointId.HIP_R, JointId.KNEE_R)
        addBone(JointId.KNEE_R, JointId.FOOT_R)

        // Structural ribcage & pelvis cross-bracing (keeps torso & hips anatomical)
        addBone(JointId.SHOULDER_L, JointId.SHOULDER_R, 0.95f)
        addBone(JointId.HIP_L, JointId.HIP_R, 0.95f)
        addBone(JointId.PELVIS, JointId.SHOULDER_L, 0.92f)
        addBone(JointId.PELVIS, JointId.SHOULDER_R, 0.92f)
        addBone(JointId.CHEST, JointId.HIP_L, 0.92f)
        addBone(JointId.CHEST, JointId.HIP_R, 0.92f)
        addBone(JointId.SHOULDER_L, JointId.HIP_R, 0.80f)
        addBone(JointId.SHOULDER_R, JointId.HIP_L, 0.80f)

        // Anatomical anti-collapse minimum distances (head can't fold into chest/pelvis, knees don't cross)
        addFixed(JointId.HEAD, JointId.PELVIS, 0.62f, 0.7f, minOnly = true)
        addFixed(JointId.HEAD, JointId.SHOULDER_L, 0.25f, 0.7f, minOnly = true)
        addFixed(JointId.HEAD, JointId.SHOULDER_R, 0.25f, 0.7f, minOnly = true)
        addFixed(JointId.KNEE_L, JointId.KNEE_R, 0.16f, 0.4f, minOnly = true)
        addFixed(JointId.PELVIS, JointId.FOOT_L, 0.50f, 0.35f, minOnly = true)
        addFixed(JointId.PELVIS, JointId.FOOT_R, 0.50f, 0.35f, minOnly = true)
    }

    fun update(
        dt: Float,
        colliders: List<AABB>,
        onBodyImpactFloor: (x: Float, z: Float, speed: Float) -> Unit,
        onRifleBounce: (x: Float, z: Float) -> Unit
    ) {
        if (!active) return
        age += dt

        // Update dropped rifle independently
        droppedRifle?.let { r ->
            if (!r.settled) {
                r.vy -= 13.5f * dt
                val nx = r.x + r.vx * dt
                val ny = r.y + r.vy * dt
                val nz = r.z + r.vz * dt

                r.y = ny
                if (r.y < 0.05f) {
                    r.y = 0.05f
                    if (abs(r.vy) > 1.2f) {
                        if (!r.bouncedOnce) {
                            r.bouncedOnce = true
                            onRifleBounce(r.x, r.z)
                        }
                        r.vy = -r.vy * 0.28f
                        r.vx *= 0.62f
                        r.vz *= 0.62f
                        r.vYaw *= 0.55f
                        r.vPitch *= 0.45f
                        r.vRoll *= 0.45f
                    } else {
                        r.vy = 0f
                        r.vx *= 0.78f
                        r.vz *= 0.78f
                        r.vYaw *= 0.7f
                        r.vPitch *= 0.5f
                        r.vRoll *= 0.5f
                        // Settle flat on side
                        r.pitch += (0f - r.pitch) * min(1f, dt * 10f)
                        val targetRoll = if (r.roll >= 0f) 1.57f else -1.57f
                        r.roll += (targetRoll - r.roll) * min(1f, dt * 10f)
                        if (abs(r.vx) + abs(r.vz) < 0.05f && abs(r.vYaw) < 0.1f) {
                            r.settled = true
                        }
                    }
                }

                // Wall bounce for rifle
                var blockedX = false
                var blockedZ = false
                for (c in colliders) {
                    if (r.y > c.maxY || r.y + 0.1f < c.minY) continue
                    if (nx + 0.22f > c.minX && nx - 0.22f < c.maxX && r.z + 0.22f > c.minZ && r.z - 0.22f < c.maxZ) {
                        blockedX = true
                    }
                    if (r.x + 0.22f > c.minX && r.x - 0.22f < c.maxX && nz + 0.22f > c.minZ && nz - 0.22f < c.maxZ) {
                        blockedZ = true
                    }
                }
                if (blockedX) r.vx = -r.vx * 0.35f else r.x = nx
                if (blockedZ) r.vz = -r.vz * 0.35f else r.z = nz

                r.yaw += r.vYaw * dt
                r.pitch += r.vPitch * dt
                r.roll += r.vRoll * dt
            }
        }

        // Sleep optimization once ragdoll has come to rest
        if (sleepTimer > 1.8f) return

        val subDt = dt.coerceIn(0.004f, 0.025f)
        val grav = -12.8f * subDt * subDt
        val drag = 0.985f

        var maxMoveSq = 0f

        // 1. Verlet integration
        for (i in 0 until JointId.COUNT) {
            val vx = (px[i] - ox[i]) * drag
            val vy = (py[i] - oy[i]) * drag
            val vz = (pz[i] - oz[i]) * drag

            val speedSq = vx * vx + vy * vy + vz * vz
            if (speedSq > maxMoveSq) maxMoveSq = speedSq

            ox[i] = px[i]
            oy[i] = py[i]
            oz[i] = pz[i]

            px[i] += vx
            py[i] += vy + grav
            pz[i] += vz
        }

        // 2. Iterative distance & world-collision constraint solver (6 iterations)
        for (iter in 0 until 6) {
            for (s in sticks) {
                val a = s.a
                val b = s.b
                val dx = px[b] - px[a]
                val dy = py[b] - py[a]
                val dz = pz[b] - pz[a]
                val dist = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-5f)

                if (s.minOnly && dist >= s.restLen) continue

                val diff = ((dist - s.restLen) / dist) * s.stiffness
                val wa = invMass[a]
                val wb = invMass[b]
                val wSum = wa + wb
                val fa = wa / wSum
                val fb = wb / wSum

                px[a] += dx * diff * fa
                py[a] += dy * diff * fa
                pz[a] += dz * diff * fa

                px[b] -= dx * diff * fb
                py[b] -= dy * diff * fb
                pz[b] -= dz * diff * fb
            }

            // World floor & AABB collision for every joint
            for (i in 0 until JointId.COUNT) {
                val r = radius[i]
                if (py[i] < r) {
                    val impactVel = oy[i] - py[i]
                    py[i] = r
                    // Strong ground friction on concrete so bodies settle naturally instead of skating
                    val dx = px[i] - ox[i]
                    val dz = pz[i] - oz[i]
                    ox[i] = px[i] - dx * 0.68f
                    oz[i] = pz[i] - dz * 0.68f

                    if (iter == 0 && !bodyThudPlayed && (i == JointId.CHEST || i == JointId.PELVIS) && impactVel > 0.045f) {
                        bodyThudPlayed = true
                        onBodyImpactFloor(px[i], pz[i], impactVel / subDt)
                    }
                }

                // Resolve against every AABB collider
                for (c in colliders) {
                    if (px[i] + r > c.minX && px[i] - r < c.maxX &&
                        py[i] + r > c.minY && py[i] - r < c.maxY &&
                        pz[i] + r > c.minZ && pz[i] - r < c.maxZ
                    ) {
                        val penLeft = (px[i] + r) - c.minX
                        val penRight = c.maxX - (px[i] - r)
                        val penBottom = (py[i] + r) - c.minY
                        val penTop = c.maxY - (py[i] - r)
                        val penBack = (pz[i] + r) - c.minZ
                        val penFront = c.maxZ - (pz[i] - r)

                        val minPen = min(
                            min(min(penLeft, penRight), min(penBottom, penTop)),
                            min(penBack, penFront)
                        )
                        when (minPen) {
                            penTop -> {
                                py[i] = c.maxY + r
                                ox[i] = px[i] - (px[i] - ox[i]) * 0.65f
                                oz[i] = pz[i] - (pz[i] - oz[i]) * 0.65f
                            }
                            penLeft -> {
                                px[i] = c.minX - r
                                ox[i] = px[i] + (px[i] - ox[i]) * 0.25f
                            }
                            penRight -> {
                                px[i] = c.maxX + r
                                ox[i] = px[i] + (px[i] - ox[i]) * 0.25f
                            }
                            penBack -> {
                                pz[i] = c.minZ - r
                                oz[i] = pz[i] + (pz[i] - oz[i]) * 0.25f
                            }
                            penFront -> {
                                pz[i] = c.maxZ + r
                                oz[i] = pz[i] + (pz[i] - oz[i]) * 0.25f
                            }
                            else -> py[i] = c.minY - r
                        }
                    }
                }
            }
        }

        if (maxMoveSq < 0.000018f && age > 0.65f) {
            sleepTimer += dt
        } else {
            sleepTimer = 0f
        }
    }

    /**
     * Checks if a player's shot hits any joint of a dead ragdoll (for visceral post-mortem ragdoll physics).
     * Returns (jointIndex, dist) or null.
     */
    fun raycastRagdoll(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        maxDist: Float
    ): Pair<Int, Float>? {
        if (!active) return null
        var bestJ = -1
        var bestT = maxDist

        for (i in 0 until JointId.COUNT) {
            val hitR = radius[i] * 1.45f
            val fx = px[i] - ox
            val fy = py[i] - oy
            val fz = pz[i] - oz
            val proj = fx * dx + fy * dy + fz * dz
            if (proj < 0.05f || proj > bestT) continue
            val cx = ox + dx * proj - px[i]
            val cy = oy + dy * proj - py[i]
            val cz = oz + dz * proj - pz[i]
            if (cx * cx + cy * cy + cz * cz <= hitR * hitR) {
                bestT = proj
                bestJ = i
            }
        }
        return if (bestJ >= 0) bestJ to bestT else null
    }
}

object BoneMatrixUtil {
    /**
     * Builds a column-major 4x4 transform matrix whose local +Y axis runs from joint A to joint B
     * (scaled along Y by distance |B-A| if scaleY=true, or unit-length if scaleY=false),
     * and local +X aligns as closely as possible with hintX.
     */
    fun buildBoneMatrix(
        out: FloatArray,
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        hintXx: Float, hintXy: Float, hintXz: Float,
        scaleYToLength: Boolean = true
    ) {
        var ux = bx - ax
        var uy = by - ay
        var uz = bz - az
        val len = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-4f)
        ux /= len; uy /= len; uz /= len

        // Z = normalize(hintX x Y)
        var zx = hintXy * uz - hintXz * uy
        var zy = hintXz * ux - hintXx * uz
        var zz = hintXx * uy - hintXy * ux
        var zLen = sqrt(zx * zx + zy * zy + zz * zz)
        if (zLen < 1e-4f) {
            val rx = if (abs(uy) < 0.9f) 0f else 1f
            val ry = if (abs(uy) < 0.9f) 1f else 0f
            zx = ry * uz
            zy = -rx * uz
            zz = rx * uy - ry * ux
            zLen = sqrt(zx * zx + zy * zy + zz * zz).coerceAtLeast(1e-4f)
        }
        zx /= zLen; zy /= zLen; zz /= zLen

        // X = Y x Z
        val xx = uy * zz - uz * zy
        val xy = uz * zx - ux * zz
        val xz = ux * zy - uy * zx

        val sy = if (scaleYToLength) len else 1f

        // OpenGL column-major 4x4
        out[0] = xx; out[1] = xy; out[2] = xz; out[3] = 0f
        out[4] = ux * sy; out[5] = uy * sy; out[6] = uz * sy; out[7] = 0f
        out[8] = zx; out[9] = zy; out[10] = zz; out[11] = 0f
        out[12] = ax; out[13] = ay; out[14] = az; out[15] = 1f
    }

    fun buildDroppedRifleMatrix(out: FloatArray, r: DroppedRifle) {
        Matrix.setIdentityM(out, 0)
        Matrix.translateM(out, 0, r.x, r.y, r.z)
        Matrix.rotateM(out, 0, r.yaw * 57.29578f, 0f, 1f, 0f)
        Matrix.rotateM(out, 0, r.pitch * 57.29578f, 1f, 0f, 0f)
        Matrix.rotateM(out, 0, r.roll * 57.29578f, 0f, 0f, 1f)
    }
}
