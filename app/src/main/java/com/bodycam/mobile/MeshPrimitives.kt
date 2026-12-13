package com.bodycam.mobile

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class AABB(
    val minX: Float,
    val minY: Float,
    val minZ: Float,
    val maxX: Float,
    val maxY: Float,
    val maxZ: Float
) {
    data class RayHit(val dist: Float, val nx: Float, val ny: Float, val nz: Float)

    fun rayIntersect(ox: Float, oy: Float, oz: Float, dx: Float, dy: Float, dz: Float, maxDist: Float): Float? {
        return rayIntersectWithNormal(ox, oy, oz, dx, dy, dz, maxDist)?.dist
    }

    fun rayIntersectWithNormal(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        maxDist: Float
    ): RayHit? {
        var tMin = 0.0f
        var tMax = maxDist
        var hitNx = 0f
        var hitNy = 1f
        var hitNz = 0f

        fun checkAxis(o: Float, d: Float, lo: Float, hi: Float, ax: Float, ay: Float, az: Float): Boolean {
            if (abs(d) < 1e-6f) {
                return o in lo..hi
            }
            var t1 = (lo - o) / d
            var t2 = (hi - o) / d
            var nSign = -1f
            if (t1 > t2) {
                val tmp = t1
                t1 = t2
                t2 = tmp
                nSign = 1f
            }
            if (t1 > tMin) {
                tMin = t1
                hitNx = ax * nSign
                hitNy = ay * nSign
                hitNz = az * nSign
            }
            tMax = min(tMax, t2)
            return tMin <= tMax
        }

        if (!checkAxis(ox, dx, minX, maxX, 1f, 0f, 0f)) return null
        if (!checkAxis(oy, dy, minY, maxY, 0f, 1f, 0f)) return null
        if (!checkAxis(oz, dz, minZ, maxZ, 0f, 0f, 1f)) return null

        return if (tMin in 0.01f..maxDist) RayHit(tMin, hitNx, hitNy, hitNz) else null
    }

    /**
     * Exact segment intersection on [0, maxDist] INCLUDING rays starting inside or touching the AABB.
     * Used for strict line-of-sight & enemy bullet occlusion so walls can NEVER be bypassed.
     */
    fun intersectsSegment(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        maxDist: Float
    ): Boolean {
        if (maxDist <= 0f) return false
        var tMin = 0.0f
        var tMax = maxDist

        fun slab(o: Float, d: Float, lo: Float, hi: Float): Boolean {
            if (abs(d) < 1e-6f) {
                return o in lo..hi
            }
            var t1 = (lo - o) / d
            var t2 = (hi - o) / d
            if (t1 > t2) {
                val tmp = t1
                t1 = t2
                t2 = tmp
            }
            if (t1 > tMin) tMin = t1
            if (t2 < tMax) tMax = t2
            return tMin <= tMax
        }

        if (!slab(ox, dx, minX, maxX)) return false
        if (!slab(oy, dy, minY, maxY)) return false
        if (!slab(oz, dz, minZ, maxZ)) return false
        return tMax >= 0.0f && tMin <= maxDist
    }

    fun containsPoint(x: Float, y: Float, z: Float, pad: Float = 0f): Boolean {
        return x >= minX - pad && x <= maxX + pad &&
            y >= minY - pad && y <= maxY + pad &&
            z >= minZ - pad && z <= maxZ + pad
    }
}

class MeshBuffer(
    val vao: Int,
    val vbo: Int,
    val vertexCount: Int
) {
    fun draw() {
        if (vertexCount <= 0) return
        GLES30.glBindVertexArray(vao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount)
    }

    fun release() {
        if (vao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
        if (vbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(vbo), 0)
    }

    companion object {
        fun upload(data: FloatArray): MeshBuffer {
            val vaos = IntArray(1)
            val vbos = IntArray(1)
            GLES30.glGenVertexArrays(1, vaos, 0)
            GLES30.glGenBuffers(1, vbos, 0)

            GLES30.glBindVertexArray(vaos[0])
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbos[0])

            val buf = ByteBuffer.allocateDirect(data.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
            buf.put(data)
            buf.position(0)

            GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER,
                data.size * 4,
                buf,
                GLES30.GL_STATIC_DRAW
            )

            val stride = 11 * 4
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)

            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)

            GLES30.glEnableVertexAttribArray(2)
            GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 6 * 4)

            GLES30.glEnableVertexAttribArray(3)
            GLES30.glVertexAttribPointer(3, 3, GLES30.GL_FLOAT, false, stride, 8 * 4)

            GLES30.glBindVertexArray(0)
            return MeshBuffer(vaos[0], vbos[0], data.size / 11)
        }
    }
}

class MeshAccumulator {
    private var arr = FloatArray(8192)
    private var size = 0

    private fun ensureCapacity(extra: Int) {
        if (size + extra > arr.size) {
            var next = arr.size * 2
            while (next < size + extra) next *= 2
            arr = arr.copyOf(next)
        }
    }

    fun pushVert(
        px: Float, py: Float, pz: Float,
        nx: Float, ny: Float, nz: Float,
        u: Float, v: Float,
        tx: Float, ty: Float, tz: Float
    ) {
        ensureCapacity(11)
        arr[size++] = px
        arr[size++] = py
        arr[size++] = pz
        arr[size++] = nx
        arr[size++] = ny
        arr[size++] = nz
        arr[size++] = u
        arr[size++] = v
        arr[size++] = tx
        arr[size++] = ty
        arr[size++] = tz
    }

    fun addQuad(
        x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
        x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
        x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
        x3: Float, y3: Float, z3: Float, u3: Float, v3: Float,
        nx: Float, ny: Float, nz: Float,
        tx: Float, ty: Float, tz: Float
    ) {
        pushVert(x0, y0, z0, nx, ny, nz, u0, v0, tx, ty, tz)
        pushVert(x1, y1, z1, nx, ny, nz, u1, v1, tx, ty, tz)
        pushVert(x2, y2, z2, nx, ny, nz, u2, v2, tx, ty, tz)
        pushVert(x0, y0, z0, nx, ny, nz, u0, v0, tx, ty, tz)
        pushVert(x2, y2, z2, nx, ny, nz, u2, v2, tx, ty, tz)
        pushVert(x3, y3, z3, nx, ny, nz, u3, v3, tx, ty, tz)
    }

    fun addFlatQuad(
        x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
        x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
        x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
        x3: Float, y3: Float, z3: Float, u3: Float, v3: Float
    ) {
        val e1x = x1 - x0; val e1y = y1 - y0; val e1z = z1 - z0
        val e2x = x2 - x0; val e2y = y2 - y0; val e2z = z2 - z0
        var nx = e1y * e2z - e1z * e2y
        var ny = e1z * e2x - e1x * e2z
        var nz = e1x * e2y - e1y * e2x
        val nLen = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
        nx /= nLen; ny /= nLen; nz /= nLen
        val tLen = sqrt(e1x * e1x + e1y * e1y + e1z * e1z).coerceAtLeast(1e-6f)
        val tx = e1x / tLen; val ty = e1y / tLen; val tz = e1z / tLen
        addQuad(
            x0, y0, z0, u0, v0,
            x1, y1, z1, u1, v1,
            x2, y2, z2, u2, v2,
            x3, y3, z3, u3, v3,
            nx, ny, nz, tx, ty, tz
        )
    }

    fun addBox(
        minX: Float, minY: Float, minZ: Float,
        maxX: Float, maxY: Float, maxZ: Float,
        uvScale: Float = 0.5f
    ) {
        val dx = (maxX - minX) * uvScale
        val dy = (maxY - minY) * uvScale
        val dz = (maxZ - minZ) * uvScale

        addQuad(
            minX, minY, maxZ, 0f, 0f,
            maxX, minY, maxZ, dx, 0f,
            maxX, maxY, maxZ, dx, dy,
            minX, maxY, maxZ, 0f, dy,
            0f, 0f, 1f, 1f, 0f, 0f
        )
        addQuad(
            maxX, minY, minZ, 0f, 0f,
            minX, minY, minZ, dx, 0f,
            minX, maxY, minZ, dx, dy,
            maxX, maxY, minZ, 0f, dy,
            0f, 0f, -1f, -1f, 0f, 0f
        )
        addQuad(
            maxX, minY, maxZ, 0f, 0f,
            maxX, minY, minZ, dz, 0f,
            maxX, maxY, minZ, dz, dy,
            maxX, maxY, maxZ, 0f, dy,
            1f, 0f, 0f, 0f, 0f, -1f
        )
        addQuad(
            minX, minY, minZ, 0f, 0f,
            minX, minY, maxZ, dz, 0f,
            minX, maxY, maxZ, dz, dy,
            minX, maxY, minZ, 0f, dy,
            -1f, 0f, 0f, 0f, 0f, 1f
        )
        addQuad(
            minX, maxY, maxZ, 0f, 0f,
            maxX, maxY, maxZ, dx, 0f,
            maxX, maxY, minZ, dx, dz,
            minX, maxY, minZ, 0f, dz,
            0f, 1f, 0f, 1f, 0f, 0f
        )
        addQuad(
            minX, minY, minZ, 0f, 0f,
            maxX, minY, minZ, dx, 0f,
            maxX, minY, maxZ, dx, dz,
            minX, minY, maxZ, 0f, dz,
            0f, -1f, 0f, 1f, 0f, 0f
        )
    }

    /**
     * Smooth tapered cylinder between arbitrary 3D points (x0,y0,z0) and (x1,y1,z1).
     */
    fun addCylinder(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        r0: Float, r1: Float = r0,
        segments: Int = 12,
        uvScale: Float = 2.0f,
        capped: Boolean = true
    ) {
        val ax = x1 - x0; val ay = y1 - y0; val az = z1 - z0
        val len = sqrt(ax * ax + ay * ay + az * az)
        if (len < 1e-5f) return
        val ux = ax / len; val uy = ay / len; val uz = az / len

        // Orthonormal basis (U_perp1, U_perp2)
        val refX = if (abs(uy) < 0.9f) 0f else 1f
        val refY = if (abs(uy) < 0.9f) 1f else 0f
        val refZ = 0f

        var rx = refY * uz - refZ * uy
        var ry = refZ * ux - refX * uz
        var rz = refX * uy - refY * ux
        val rLen = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-6f)
        rx /= rLen; ry /= rLen; rz /= rLen

        val bx = uy * rz - uz * ry
        val by = uz * rx - ux * rz
        val bz = ux * ry - uy * rx

        val slope = (r0 - r1) / len
        val ring0X = FloatArray(segments + 1)
        val ring0Y = FloatArray(segments + 1)
        val ring0Z = FloatArray(segments + 1)
        val ring1X = FloatArray(segments + 1)
        val ring1Y = FloatArray(segments + 1)
        val ring1Z = FloatArray(segments + 1)
        val normX = FloatArray(segments + 1)
        val normY = FloatArray(segments + 1)
        val normZ = FloatArray(segments + 1)
        val tanX = FloatArray(segments + 1)
        val tanY = FloatArray(segments + 1)
        val tanZ = FloatArray(segments + 1)

        for (i in 0..segments) {
            val ang = (i.toFloat() / segments) * (2.0 * PI).toFloat()
            val c = cos(ang)
            val s = sin(ang)
            val dx = rx * c + bx * s
            val dy = ry * c + by * s
            val dz = rz * c + bz * s

            ring0X[i] = x0 + dx * r0
            ring0Y[i] = y0 + dy * r0
            ring0Z[i] = z0 + dz * r0

            ring1X[i] = x1 + dx * r1
            ring1Y[i] = y1 + dy * r1
            ring1Z[i] = z1 + dz * r1

            var nx = dx + ux * slope
            var ny = dy + uy * slope
            var nz = dz + uz * slope
            val nl = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
            normX[i] = nx / nl; normY[i] = ny / nl; normZ[i] = nz / nl

            tanX[i] = -rx * s + bx * c
            tanY[i] = -ry * s + by * c
            tanZ[i] = -rz * s + bz * c
        }

        val vLen = len * uvScale
        for (i in 0 until segments) {
            val u0 = (i.toFloat() / segments) * (2f * PI.toFloat() * max(r0, r1)) * uvScale
            val u1 = ((i + 1).toFloat() / segments) * (2f * PI.toFloat() * max(r0, r1)) * uvScale

            // Triangle 1
            pushVert(ring0X[i], ring0Y[i], ring0Z[i], normX[i], normY[i], normZ[i], u0, 0f, tanX[i], tanY[i], tanZ[i])
            pushVert(ring0X[i + 1], ring0Y[i + 1], ring0Z[i + 1], normX[i + 1], normY[i + 1], normZ[i + 1], u1, 0f, tanX[i + 1], tanY[i + 1], tanZ[i + 1])
            pushVert(ring1X[i + 1], ring1Y[i + 1], ring1Z[i + 1], normX[i + 1], normY[i + 1], normZ[i + 1], u1, vLen, tanX[i + 1], tanY[i + 1], tanZ[i + 1])

            // Triangle 2
            pushVert(ring0X[i], ring0Y[i], ring0Z[i], normX[i], normY[i], normZ[i], u0, 0f, tanX[i], tanY[i], tanZ[i])
            pushVert(ring1X[i + 1], ring1Y[i + 1], ring1Z[i + 1], normX[i + 1], normY[i + 1], normZ[i + 1], u1, vLen, tanX[i + 1], tanY[i + 1], tanZ[i + 1])
            pushVert(ring1X[i], ring1Y[i], ring1Z[i], normX[i], normY[i], normZ[i], u0, vLen, tanX[i], tanY[i], tanZ[i])
        }

        if (capped) {
            for (i in 0 until segments) {
                if (r0 > 1e-5f) {
                    pushVert(x0, y0, z0, -ux, -uy, -uz, 0.5f, 0.5f, rx, ry, rz)
                    pushVert(ring0X[i + 1], ring0Y[i + 1], ring0Z[i + 1], -ux, -uy, -uz, 0.5f, 0.5f, rx, ry, rz)
                    pushVert(ring0X[i], ring0Y[i], ring0Z[i], -ux, -uy, -uz, 0.5f, 0.5f, rx, ry, rz)
                }
                if (r1 > 1e-5f) {
                    pushVert(x1, y1, z1, ux, uy, uz, 0.5f, 0.5f, rx, ry, rz)
                    pushVert(ring1X[i], ring1Y[i], ring1Z[i], ux, uy, uz, 0.5f, 0.5f, rx, ry, rz)
                    pushVert(ring1X[i + 1], ring1Y[i + 1], ring1Z[i + 1], ux, uy, uz, 0.5f, 0.5f, rx, ry, rz)
                }
            }
        }
    }

    /**
     * Smooth UV-sphere / ellipsoid for helmets, heads, shoulders, knees, joints.
     */
    fun addEllipsoid(
        cx: Float, cy: Float, cz: Float,
        rx: Float, ry: Float, rz: Float,
        stacks: Int = 8,
        slices: Int = 12,
        uvScale: Float = 2.0f
    ) {
        fun emit(lat: Float, lon: Float) {
            val cl = cos(lat)
            val sl = sin(lat)
            val c = cos(lon)
            val s = sin(lon)
            val px = cx + rx * cl * c
            val py = cy + ry * sl
            val pz = cz + rz * cl * s

            var nx = (cl * c) / rx.coerceAtLeast(1e-4f)
            var ny = sl / ry.coerceAtLeast(1e-4f)
            var nz = (cl * s) / rz.coerceAtLeast(1e-4f)
            val nl = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
            nx /= nl; ny /= nl; nz /= nl

            val tx = -s
            val tz = c
            val u = (lon / (2.0 * PI).toFloat()) * uvScale
            val v = ((lat + (PI * 0.5).toFloat()) / PI.toFloat()) * uvScale
            pushVert(px, py, pz, nx, ny, nz, u, v, tx, 0f, tz)
        }

        for (st in 0 until stacks) {
            val lat0 = (-PI * 0.5 + PI * st / stacks).toFloat()
            val lat1 = (-PI * 0.5 + PI * (st + 1) / stacks).toFloat()
            for (sl in 0 until slices) {
                val lon0 = (2.0 * PI * sl / slices).toFloat()
                val lon1 = (2.0 * PI * (sl + 1) / slices).toFloat()

                emit(lat0, lon0); emit(lat0, lon1); emit(lat1, lon1)
                emit(lat0, lon0); emit(lat1, lon1); emit(lat1, lon0)
            }
        }
    }

    /**
     * Trapezoidal concrete Jersey barrier (much more realistic silhouette than a cube).
     */
    fun addJerseyBarrier(
        cx: Float, cz: Float,
        length: Float, height: Float,
        baseHalfW: Float, topHalfW: Float,
        alongX: Boolean,
        uvScale: Float = 0.45f
    ) {
        val hl = length * 0.5f
        val midY = height * 0.34f
        val midHalfW = baseHalfW * 0.62f

        fun pt(u: Float, y: Float, w: Float): FloatArray {
            return if (alongX) floatArrayOf(cx + u, y, cz + w)
            else floatArrayOf(cx + w, y, cz + u)
        }

        val profile = arrayOf(
            floatArrayOf(0f, -baseHalfW),
            floatArrayOf(midY, -midHalfW),
            floatArrayOf(height, -topHalfW),
            floatArrayOf(height, topHalfW),
            floatArrayOf(midY, midHalfW),
            floatArrayOf(0f, baseHalfW)
        )

        // Side extruded faces
        for (i in 0 until profile.size - 1) {
            val yA = profile[i][0]; val wA = profile[i][1]
            val yB = profile[i + 1][0]; val wB = profile[i + 1][1]
            val p0 = pt(-hl, yA, wA)
            val p1 = pt(hl, yA, wA)
            val p2 = pt(hl, yB, wB)
            val p3 = pt(-hl, yB, wB)
            val segLen = sqrt((yB - yA) * (yB - yA) + (wB - wA) * (wB - wA)) * uvScale
            val uLen = length * uvScale
            addFlatQuad(
                p0[0], p0[1], p0[2], 0f, 0f,
                p1[0], p1[1], p1[2], uLen, 0f,
                p2[0], p2[1], p2[2], uLen, segLen,
                p3[0], p3[1], p3[2], 0f, segLen
            )
        }

        // End caps (2 quads per end)
        fun endCap(uPos: Float, flip: Boolean) {
            val a0 = pt(uPos, 0f, -baseHalfW)
            val a1 = pt(uPos, 0f, baseHalfW)
            val a2 = pt(uPos, midY, midHalfW)
            val a3 = pt(uPos, midY, -midHalfW)
            val b2 = pt(uPos, height, topHalfW)
            val b3 = pt(uPos, height, -topHalfW)
            if (!flip) {
                addFlatQuad(a0[0], a0[1], a0[2], 0f, 0f, a1[0], a1[1], a1[2], 1f, 0f, a2[0], a2[1], a2[2], 1f, 0.4f, a3[0], a3[1], a3[2], 0f, 0.4f)
                addFlatQuad(a3[0], a3[1], a3[2], 0f, 0.4f, a2[0], a2[1], a2[2], 1f, 0.4f, b2[0], b2[1], b2[2], 0.8f, 1f, b3[0], b3[1], b3[2], 0.2f, 1f)
            } else {
                addFlatQuad(a1[0], a1[1], a1[2], 0f, 0f, a0[0], a0[1], a0[2], 1f, 0f, a3[0], a3[1], a3[2], 1f, 0.4f, a2[0], a2[1], a2[2], 0f, 0.4f)
                addFlatQuad(a2[0], a2[1], a2[2], 0f, 0.4f, a3[0], a3[1], a3[2], 1f, 0.4f, b3[0], b3[1], b3[2], 0.8f, 1f, b2[0], b2[1], b2[2], 0.2f, 1f)
            }
        }
        endCap(-hl, alongX)
        endCap(hl, !alongX)
    }

    /**
     * Cylindrical 200L industrial oil drum with rolling ribs.
     */
    fun addOilDrum(cx: Float, baseY: Float, cz: Float, radius: Float = 0.30f, height: Float = 0.90f) {
        addCylinder(cx, baseY, cz, cx, baseY + height, cz, radius, radius, segments = 14, uvScale = 1.6f)
        // Top, middle, and bottom rolling ribs
        addCylinder(cx, baseY + 0.02f, cz, cx, baseY + 0.06f, cz, radius + 0.018f, radius + 0.018f, segments = 14, uvScale = 1.6f)
        addCylinder(cx, baseY + height * 0.35f, cz, cx, baseY + height * 0.39f, cz, radius + 0.016f, radius + 0.016f, segments = 14, uvScale = 1.6f)
        addCylinder(cx, baseY + height * 0.65f, cz, cx, baseY + height * 0.69f, cz, radius + 0.016f, radius + 0.016f, segments = 14, uvScale = 1.6f)
        addCylinder(cx, baseY + height - 0.05f, cz, cx, baseY + height - 0.01f, cz, radius + 0.018f, radius + 0.018f, segments = 14, uvScale = 1.6f)
    }


    fun addSedanCar(cx: Float, baseY: Float, cz: Float, alongZ: Boolean) {
        if (alongZ) {
            // Lower body
            addBox(cx - 0.92f, baseY + 0.30f, cz - 2.15f, cx + 0.92f, baseY + 0.92f, cz + 2.15f, 0.55f)
            // Cabin roof & pillars
            addBox(cx - 0.82f, baseY + 0.92f, cz - 1.05f, cx + 0.82f, baseY + 1.46f, cz + 0.88f, 0.55f)
            // Bumpers
            addBox(cx - 0.95f, baseY + 0.28f, cz - 2.24f, cx + 0.95f, baseY + 0.52f, cz - 2.12f, 0.6f)
            addBox(cx - 0.95f, baseY + 0.28f, cz + 2.12f, cx + 0.95f, baseY + 0.52f, cz + 2.24f, 0.6f)
            for (wz in listOf(cz - 1.35f, cz + 1.35f)) {
                addCylinder(cx - 0.96f, baseY + 0.32f, wz, cx - 0.76f, baseY + 0.32f, wz, 0.32f, 0.32f, 10)
                addCylinder(cx + 0.76f, baseY + 0.32f, wz, cx + 0.96f, baseY + 0.32f, wz, 0.32f, 0.32f, 10)
            }
        } else {
            addBox(cx - 2.15f, baseY + 0.30f, cz - 0.92f, cx + 2.15f, baseY + 0.92f, cz + 0.92f, 0.55f)
            addBox(cx - 1.05f, baseY + 0.92f, cz - 0.82f, cx + 0.88f, baseY + 1.46f, cz + 0.82f, 0.55f)
            addBox(cx - 2.24f, baseY + 0.28f, cz - 0.95f, cx - 2.12f, baseY + 0.52f, cz + 0.95f, 0.6f)
            addBox(cx + 2.12f, baseY + 0.28f, cz - 0.95f, cx + 2.24f, baseY + 0.52f, cz + 0.95f, 0.6f)
            for (wx in listOf(cx - 1.35f, cx + 1.35f)) {
                addCylinder(wx, baseY + 0.32f, cz - 0.96f, wx, baseY + 0.32f, cz - 0.76f, 0.32f, 0.32f, 10)
                addCylinder(wx, baseY + 0.32f, cz + 0.76f, wx, baseY + 0.32f, cz + 0.96f, 0.32f, 0.32f, 10)
            }
        }
    }

    fun addBedOrStretcher(cx: Float, baseY: Float, cz: Float, alongZ: Boolean) {
        val hx = if (alongZ) 0.52f else 1.05f
        val hz = if (alongZ) 1.05f else 0.52f
        // Mattress
        addBox(cx - hx, baseY + 0.48f, cz - hz, cx + hx, baseY + 0.72f, cz + hz, 0.8f)
        // Frame legs
        for (lx in listOf(cx - hx + 0.06f, cx + hx - 0.06f)) {
            for (lz in listOf(cz - hz + 0.06f, cz + hz - 0.06f)) {
                addCylinder(lx, baseY, lz, lx, baseY + 0.48f, lz, 0.032f, 0.032f, 6)
            }
        }
        // Headboard
        if (alongZ) addBox(cx - hx, baseY + 0.48f, cz - hz, cx + hx, baseY + 1.05f, cz - hz + 0.08f, 0.8f)
        else addBox(cx - hx, baseY + 0.48f, cz - hz, cx - hx + 0.08f, baseY + 1.05f, cz + hz, 0.8f)
    }

    fun addIndustrialShelf(cx: Float, baseY: Float, cz: Float, alongX: Boolean) {
        val hx = if (alongX) 1.35f else 0.42f
        val hz = if (alongX) 0.42f else 1.35f
        // 4 upright steel posts
        for (px in listOf(cx - hx + 0.04f, cx + hx - 0.04f)) {
            for (pz in listOf(cz - hz + 0.04f, cz + hz - 0.04f)) {
                addBox(px - 0.04f, baseY, pz - 0.04f, px + 0.04f, baseY + 2.25f, pz + 0.04f, 1.0f)
            }
        }
        // 3 horizontal shelf decks + boxes on shelves
        for (sy in listOf(0.55f, 1.25f, 1.95f)) {
            addBox(cx - hx, baseY + sy, cz - hz, cx + hx, baseY + sy + 0.06f, cz + hz, 0.8f)
        }
        addBox(cx - hx * 0.6f, baseY + 0.61f, cz - hz * 0.65f, cx + hx * 0.2f, baseY + 1.12f, cz + hz * 0.65f, 0.8f)
        addBox(cx - hx * 0.1f, baseY + 1.31f, cz - hz * 0.60f, cx + hx * 0.7f, baseY + 1.82f, cz + hz * 0.60f, 0.8f)
    }

    fun addDebrisCluster(cx: Float, baseY: Float, cz: Float) {
        addBox(cx - 0.45f, baseY, cz - 0.35f, cx + 0.25f, baseY + 0.22f, cz + 0.30f, 0.8f)
        addBox(cx - 0.10f, baseY + 0.18f, cz - 0.15f, cx + 0.48f, baseY + 0.44f, cz + 0.38f, 0.8f)
        addCylinder(cx - 0.55f, baseY + 0.06f, cz + 0.25f, cx + 0.60f, baseY + 0.06f, cz - 0.20f, 0.045f, 0.045f, 6)
    }

    fun addAmmoCrate(cx: Float, baseY: Float, cz: Float) {
        addBox(cx - 0.48f, baseY, cz - 0.32f, cx + 0.48f, baseY + 0.46f, cz + 0.32f, 1.2f)
        addBox(cx - 0.51f, baseY + 0.42f, cz - 0.35f, cx + 0.51f, baseY + 0.52f, cz + 0.35f, 1.2f)
    }

    fun build(): MeshBuffer = MeshBuffer.upload(arr.copyOf(size))
}
