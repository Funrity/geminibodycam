package com.bodycam.mobile

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class AABB(
    val minX: Float,
    val minY: Float,
    val minZ: Float,
    val maxX: Float,
    val maxY: Float,
    val maxZ: Float
) {
    fun rayIntersect(ox: Float, oy: Float, oz: Float, dx: Float, dy: Float, dz: Float, maxDist: Float): Float? {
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
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            return tMin <= tMax
        }

        if (!slab(ox, dx, minX, maxX)) return null
        if (!slab(oy, dy, minY, maxY)) return null
        if (!slab(oz, dz, minZ, maxZ)) return null
        return if (tMin in 0.01f..maxDist) tMin else null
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
    internal var transform: MeshTransform? = null
    private var arr = FloatArray(4096)
    private var size = 0

    private fun ensureCapacity(extra: Int) {
        if (size + extra > arr.size) {
            var next = arr.size * 2
            while (next < size + extra) next *= 2
            arr = arr.copyOf(next)
        }
    }

    internal fun pushVert(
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

    fun build(): MeshBuffer = MeshBuffer.upload(arr.copyOf(size))
}

data class LevelGeometry(
    val floorMesh: MeshBuffer,
    val concreteMesh: MeshBuffer,
    val metalMesh: MeshBuffer,
    val lampEmissiveMesh: MeshBuffer,
    val colliders: List<AABB>,
    val lightPositions: FloatArray
)

object LevelBuilder {

    fun buildWarehouse(): LevelGeometry {
        val floor = MeshAccumulator()
        val concrete = MeshAccumulator()
        val metal = MeshAccumulator()
        val lamps = MeshAccumulator()
        val colliders = mutableListOf<AABB>()

        fun addConcreteBlock(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, collide: Boolean = true) {
            concrete.addBox(x0, y0, z0, x1, y1, z1, 0.35f)
            if (collide) colliders.add(AABB(x0, y0, z0, x1, y1, z1))
        }

        fun addMetalBlock(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, collide: Boolean = true) {
            metal.addBox(x0, y0, z0, x1, y1, z1, 0.45f)
            if (collide) colliders.add(AABB(x0, y0, z0, x1, y1, z1))
        }

        val halfW = 16.0f
        val ceilH = 4.6f

        floor.addQuad(
            -halfW, 0f, halfW, 0f, 0f,
            halfW, 0f, halfW, 12f, 0f,
            halfW, 0f, -halfW, 12f, 12f,
            -halfW, 0f, -halfW, 0f, 12f,
            0f, 1f, 0f, 1f, 0f, 0f
        )

        concrete.addQuad(
            -halfW, ceilH, -halfW, 0f, 0f,
            halfW, ceilH, -halfW, 10f, 0f,
            halfW, ceilH, halfW, 10f, 10f,
            -halfW, ceilH, halfW, 0f, 10f,
            0f, -1f, 0f, 1f, 0f, 0f
        )

        addConcreteBlock(-halfW - 0.6f, 0f, -halfW, -halfW, ceilH, halfW)
        addConcreteBlock(halfW, 0f, -halfW, halfW + 0.6f, ceilH, halfW)
        addConcreteBlock(-halfW, 0f, -halfW - 0.6f, halfW, ceilH, -halfW)
        addConcreteBlock(-halfW, 0f, halfW, halfW, ceilH, halfW + 0.6f)

        for (zBeam in listOf(-10f, -3.5f, 3.5f, 10f)) {
            addConcreteBlock(-halfW, 4.15f, zBeam - 0.28f, halfW, ceilH, zBeam + 0.28f, collide = false)
        }

        val pillarCoords = listOf(
            -8.5f to -7.5f,
            8.5f to -7.5f,
            -8.5f to 5.5f,
            8.5f to 5.5f,
            0.0f to -9.0f
        )
        for ((px, pz) in pillarCoords) {
            addConcreteBlock(px - 0.55f, 0f, pz - 0.55f, px + 0.55f, ceilH, pz + 0.55f)
        }

        addConcreteBlock(-16.0f, 0f, -1.2f, -10.2f, 3.6f, -0.7f)
        addConcreteBlock(-7.6f, 0f, -1.2f, -4.0f, 3.6f, -0.7f)
        addConcreteBlock(-10.2f, 2.5f, -1.2f, -7.6f, 3.6f, -0.7f, collide = false)

        addConcreteBlock(4.2f, 0f, -1.2f, 8.2f, 3.6f, -0.7f)
        addConcreteBlock(10.8f, 0f, -1.2f, 16.0f, 3.6f, -0.7f)
        addConcreteBlock(8.2f, 2.5f, -1.2f, 10.8f, 3.6f, -0.7f, collide = false)

        addConcreteBlock(-3.2f, 0f, 4.0f, 1.8f, 1.35f, 4.65f)
        addConcreteBlock(3.8f, 0f, 2.2f, 4.45f, 2.15f, 6.2f)
        addConcreteBlock(-5.5f, 0f, -5.8f, -1.5f, 1.35f, -5.2f)
        addConcreteBlock(2.5f, 0f, -6.2f, 6.5f, 1.35f, -5.6f)

        addMetalBlock(-13.8f, 0f, 7.2f, -10.8f, 2.55f, 13.4f)
        addMetalBlock(10.2f, 0f, -13.6f, 13.2f, 2.55f, -7.4f)
        addMetalBlock(-2.6f, 0f, -1.8f, -0.6f, 1.45f, 0.2f)
        addMetalBlock(-1.9f, 1.45f, -1.5f, -0.7f, 2.35f, -0.3f)
        addMetalBlock(5.8f, 0f, 8.2f, 7.6f, 1.3f, 9.9f)
        addMetalBlock(-12.6f, 0f, -12.4f, -10.2f, 1.55f, -10.0f)
        addMetalBlock(0.6f, 0f, -13.2f, 3.4f, 1.45f, -11.4f)

        val lights = floatArrayOf(
            -7.0f, 4.35f, 7.0f,
            7.0f, 4.35f, 5.0f,
            -6.5f, 4.35f, -8.0f,
            6.5f, 4.35f, -8.5f
        )

        for (i in 0 until 4) {
            val lx = lights[i * 3]
            val ly = lights[i * 3 + 1]
            val lz = lights[i * 3 + 2]
            addMetalBlock(lx - 0.9f, ly + 0.05f, lz - 0.22f, lx + 0.9f, ly + 0.22f, lz + 0.22f, collide = false)
            lamps.addBox(lx - 0.8f, ly - 0.04f, lz - 0.14f, lx + 0.8f, ly + 0.05f, lz + 0.14f, 1f)
        }

        return LevelGeometry(
            floorMesh = floor.build(),
            concreteMesh = concrete.build(),
            metalMesh = metal.build(),
            lampEmissiveMesh = lamps.build(),
            colliders = colliders,
            lightPositions = lights
        )
    }
}
