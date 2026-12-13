package com.bodycam.mobile

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Гладкие примитивы для детальных моделей (оружие, оперативники).
 * Все они сами выбирают правильный порядок вершин по заданной нормали,
 * поэтому их можно свободно отражать/масштабировать через [MeshAccumulator.setTransform].
 */
class Vtx(
    val x: Float, val y: Float, val z: Float,
    val nx: Float, val ny: Float, val nz: Float,
    val u: Float, val v: Float,
    val tx: Float, val ty: Float, val tz: Float
)

/** Диагональное (масштаб + сдвиг) преобразование, применяемое к новым примитивам. */
class MeshTransform(
    val sx: Float, val sy: Float, val sz: Float,
    val tx: Float, val ty: Float, val tz: Float
)

fun MeshAccumulator.setTransform(t: MeshTransform?) {
    transform = t
}

private fun MeshAccumulator.currentTransform(): MeshTransform? = transform

private fun norm3(x: Float, y: Float, z: Float): FloatArray {
    val l = sqrt(x * x + y * y + z * z)
    return if (l < 1e-8f) floatArrayOf(0f, 1f, 0f) else floatArrayOf(x / l, y / l, z / l)
}

private fun cross3(a: FloatArray, b: FloatArray): FloatArray = floatArrayOf(
    a[1] * b[2] - a[2] * b[1],
    a[2] * b[0] - a[0] * b[2],
    a[0] * b[1] - a[1] * b[0]
)

private fun applyXf(v: Vtx, t: MeshTransform?): Vtx {
    if (t == null) return v
    val n = norm3(v.nx / t.sx, v.ny / t.sy, v.nz / t.sz)
    val tg = norm3(v.tx * t.sx, v.ty * t.sy, v.tz * t.sz)
    return Vtx(
        v.x * t.sx + t.tx, v.y * t.sy + t.ty, v.z * t.sz + t.tz,
        n[0], n[1], n[2], v.u, v.v, tg[0], tg[1], tg[2]
    )
}

fun MeshAccumulator.emitTri(a0: Vtx, b0: Vtx, c0: Vtx) {
    val t = currentTransform()
    val a = applyXf(a0, t)
    val b = applyXf(b0, t)
    val c = applyXf(c0, t)
    val e1x = b.x - a.x; val e1y = b.y - a.y; val e1z = b.z - a.z
    val e2x = c.x - a.x; val e2y = c.y - a.y; val e2z = c.z - a.z
    val cx = e1y * e2z - e1z * e2y
    val cy = e1z * e2x - e1x * e2z
    val cz = e1x * e2y - e1y * e2x
    val dot = cx * (a.nx + b.nx + c.nx) + cy * (a.ny + b.ny + c.ny) + cz * (a.nz + b.nz + c.nz)
    if (dot >= 0f) {
        put(a); put(b); put(c)
    } else {
        put(a); put(c); put(b)
    }
}

private fun MeshAccumulator.put(v: Vtx) =
    pushVert(v.x, v.y, v.z, v.nx, v.ny, v.nz, v.u, v.v, v.tx, v.ty, v.tz)

private fun MeshAccumulator.emitQuad(a: Vtx, b: Vtx, c: Vtx, d: Vtx) {
    emitTri(a, b, c)
    emitTri(a, c, d)
}

/**
 * Усечённый конус/цилиндр между двумя точками с гладкими нормалями.
 */
fun MeshAccumulator.addCylinder(
    x0: Float, y0: Float, z0: Float,
    x1: Float, y1: Float, z1: Float,
    r0: Float, r1: Float,
    seg: Int = 12,
    uvScale: Float = 3f,
    capStart: Boolean = true,
    capEnd: Boolean = true,
    inward: Boolean = false
) {
    val a = norm3(x1 - x0, y1 - y0, z1 - z0)
    val len = sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0) + (z1 - z0) * (z1 - z0))
    if (len < 1e-6f) return
    val ref = if (abs(a[1]) < 0.9f) floatArrayOf(0f, 1f, 0f) else floatArrayOf(1f, 0f, 0f)
    val u = norm3(cross3(a, ref)[0], cross3(a, ref)[1], cross3(a, ref)[2])
    val b = cross3(a, u)
    val slope = r1 - r0
    val rMax = max(r0, r1)

    fun ringVtx(i: Int, end: Int): Vtx {
        val th = (2.0 * PI * i / seg).toFloat()
        val c = cos(th); val s = sin(th)
        val dx = u[0] * c + b[0] * s
        val dy = u[1] * c + b[1] * s
        val dz = u[2] * c + b[2] * s
        val r = if (end == 0) r0 else r1
        val px = (if (end == 0) x0 else x1) + dx * r
        val py = (if (end == 0) y0 else y1) + dy * r
        val pz = (if (end == 0) z0 else z1) + dz * r
        val n0 = norm3(dx * len - a[0] * slope, dy * len - a[1] * slope, dz * len - a[2] * slope)
        val sg = if (inward) -1f else 1f
        val n = floatArrayOf(n0[0] * sg, n0[1] * sg, n0[2] * sg)
        val tg = norm3(-u[0] * s + b[0] * c, -u[1] * s + b[1] * c, -u[2] * s + b[2] * c)
        val uu = (i.toFloat() / seg) * (2f * PI.toFloat() * rMax) * uvScale
        val vv = (if (end == 0) 0f else len) * uvScale
        return Vtx(px, py, pz, n[0], n[1], n[2], uu, vv, tg[0], tg[1], tg[2])
    }

    for (i in 0 until seg) {
        val a0 = ringVtx(i, 0); val a1 = ringVtx(i + 1, 0)
        val b0 = ringVtx(i, 1); val b1 = ringVtx(i + 1, 1)
        emitQuad(a0, a1, b1, b0)
    }

    fun cap(end: Int) {
        val sign = if (end == 0) -1f else 1f
        val cx = if (end == 0) x0 else x1
        val cy = if (end == 0) y0 else y1
        val cz = if (end == 0) z0 else z1
        val r = if (end == 0) r0 else r1
        if (r < 1e-5f) return
        val nx = a[0] * sign; val ny = a[1] * sign; val nz = a[2] * sign
        val center = Vtx(cx, cy, cz, nx, ny, nz, 0.5f * uvScale, 0.5f * uvScale, u[0], u[1], u[2])
        for (i in 0 until seg) {
            val t0 = (2.0 * PI * i / seg).toFloat()
            val t1 = (2.0 * PI * (i + 1) / seg).toFloat()
            fun rv(th: Float): Vtx {
                val c = cos(th); val s = sin(th)
                val dx = u[0] * c + b[0] * s
                val dy = u[1] * c + b[1] * s
                val dz = u[2] * c + b[2] * s
                return Vtx(
                    cx + dx * r, cy + dy * r, cz + dz * r, nx, ny, nz,
                    (0.5f + c * 0.5f * r / rMax) * uvScale, (0.5f + s * 0.5f * r / rMax) * uvScale,
                    u[0], u[1], u[2]
                )
            }
            emitTri(center, rv(t0), rv(t1))
        }
    }
    if (!inward) {
        if (capStart) cap(0)
        if (capEnd) cap(1)
    }
}

/** Эллипсоид с гладкими нормалями (головы, суставы, кулаки, каска). */
fun MeshAccumulator.addEllipsoid(
    cx: Float, cy: Float, cz: Float,
    rx: Float, ry: Float, rz: Float,
    lon: Int = 14, lat: Int = 9,
    uvScale: Float = 3f
) {
    val rm = max(rx, max(ry, rz))
    fun vtx(i: Int, j: Int): Vtx {
        val th = (2.0 * PI * i / lon).toFloat()
        val ph = (PI * j / lat).toFloat()
        val sp = sin(ph); val cp = cos(ph)
        val ct = cos(th); val st = sin(th)
        val dx = rx * sp * ct
        val dy = ry * cp
        val dz = rz * sp * st
        val n = norm3(dx / (rx * rx), dy / (ry * ry), dz / (rz * rz))
        val tg = norm3(-rx * sp * st, 0f, rz * sp * ct)
        return Vtx(
            cx + dx, cy + dy, cz + dz, n[0], n[1], n[2],
            (i.toFloat() / lon) * 2f * PI.toFloat() * rm * uvScale,
            (j.toFloat() / lat) * PI.toFloat() * rm * uvScale,
            if (tg[0] == 0f && tg[2] == 0f) 1f else tg[0], tg[1], tg[2]
        )
    }
    for (j in 0 until lat) {
        for (i in 0 until lon) {
            val p00 = vtx(i, j); val p10 = vtx(i + 1, j)
            val p01 = vtx(i, j + 1); val p11 = vtx(i + 1, j + 1)
            if (j == 0) {
                emitTri(p00, p01, p11)
            } else if (j == lat - 1) {
                emitTri(p00, p01, p10)
            } else {
                emitQuad(p00, p01, p11, p10)
            }
        }
    }
}

/**
 * Прямоугольная призма между двумя центрами с разными сечениями на концах
 * (шириной w вдоль "right" и высотой h вдоль "up"). Плоские грани.
 */
fun MeshAccumulator.addPrism(
    x0: Float, y0: Float, z0: Float,
    x1: Float, y1: Float, z1: Float,
    w0: Float, h0: Float, w1: Float, h1: Float,
    upX: Float = 0f, upY: Float = 1f, upZ: Float = 0f,
    uvScale: Float = 4f
) {
    val a = norm3(x1 - x0, y1 - y0, z1 - z0)
    var right = cross3(a, floatArrayOf(upX, upY, upZ))
    if (abs(right[0]) + abs(right[1]) + abs(right[2]) < 1e-5f) {
        right = cross3(a, floatArrayOf(1f, 0f, 0f))
    }
    right = norm3(right[0], right[1], right[2])
    val upv = cross3(right, a)

    fun corner(end: Int, sx: Float, sy: Float): FloatArray {
        val cx = if (end == 0) x0 else x1
        val cy = if (end == 0) y0 else y1
        val cz = if (end == 0) z0 else z1
        val w = (if (end == 0) w0 else w1) * 0.5f
        val h = (if (end == 0) h0 else h1) * 0.5f
        return floatArrayOf(
            cx + right[0] * w * sx + upv[0] * h * sy,
            cy + right[1] * w * sx + upv[1] * h * sy,
            cz + right[2] * w * sx + upv[2] * h * sy
        )
    }

    val mx = (x0 + x1) * 0.5f; val my = (y0 + y1) * 0.5f; val mz = (z0 + z1) * 0.5f

    fun face(p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray, tgt: FloatArray) {
        val e1 = floatArrayOf(p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2])
        val e2 = floatArrayOf(p3[0] - p0[0], p3[1] - p0[1], p3[2] - p0[2])
        var n = cross3(e1, e2)
        val fcx = (p0[0] + p1[0] + p2[0] + p3[0]) * 0.25f - mx
        val fcy = (p0[1] + p1[1] + p2[1] + p3[1]) * 0.25f - my
        val fcz = (p0[2] + p1[2] + p2[2] + p3[2]) * 0.25f - mz
        if (n[0] * fcx + n[1] * fcy + n[2] * fcz < 0f) n = floatArrayOf(-n[0], -n[1], -n[2])
        n = norm3(n[0], n[1], n[2])
        val l1 = sqrt(e1[0] * e1[0] + e1[1] * e1[1] + e1[2] * e1[2]) * uvScale
        val l2 = sqrt(e2[0] * e2[0] + e2[1] * e2[1] + e2[2] * e2[2]) * uvScale
        val t = norm3(tgt[0], tgt[1], tgt[2])
        emitQuad(
            Vtx(p0[0], p0[1], p0[2], n[0], n[1], n[2], 0f, 0f, t[0], t[1], t[2]),
            Vtx(p1[0], p1[1], p1[2], n[0], n[1], n[2], l1, 0f, t[0], t[1], t[2]),
            Vtx(p2[0], p2[1], p2[2], n[0], n[1], n[2], l1, l2, t[0], t[1], t[2]),
            Vtx(p3[0], p3[1], p3[2], n[0], n[1], n[2], 0f, l2, t[0], t[1], t[2])
        )
    }

    val s00 = corner(0, -1f, -1f); val s10 = corner(0, 1f, -1f)
    val s11 = corner(0, 1f, 1f); val s01 = corner(0, -1f, 1f)
    val e00 = corner(1, -1f, -1f); val e10 = corner(1, 1f, -1f)
    val e11 = corner(1, 1f, 1f); val e01 = corner(1, -1f, 1f)

    face(s00, s10, e10, e00, right)
    face(s10, s11, e11, e10, a)
    face(s11, s01, e01, e11, right)
    face(s01, s00, e00, e01, a)
    face(s00, s10, s11, s01, right)
    face(e00, e10, e11, e01, right)
}

/** Ящик с автоматической ориентацией граней (годится для отражения через transform). */
fun MeshAccumulator.addSolidBox(
    minX: Float, minY: Float, minZ: Float,
    maxX: Float, maxY: Float, maxZ: Float,
    uvScale: Float = 4f
) {
    addPrism(
        (minX + maxX) * 0.5f, (minY + maxY) * 0.5f, minZ,
        (minX + maxX) * 0.5f, (minY + maxY) * 0.5f, maxZ,
        maxX - minX, maxY - minY, maxX - minX, maxY - minY,
        0f, 1f, 0f, uvScale
    )
}
