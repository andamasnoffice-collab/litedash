package com.irvingguerra.litedash.feature.map

import kotlin.math.abs

/**
 * CPU-side triangle mesh for one vector-tile building.
 *
 * Coordinates are tile-local metres: +X east, +Y up, +Z south. The caller supplies
 * the tile's world origin and the metres represented by one MVT extent unit.
 * Geometry is deliberately independent of Filament so it can be validated in unit tests.
 */
internal data class BuildingMesh(
    val positions: FloatArray,
    val normals: FloatArray,
    val indices: IntArray,
)

/**
 * Extrudes exterior building rings into a closed roof-and-wall mesh.
 *
 * MVT polygon rings use the exterior winding (clockwise in tile coordinates, where Y points
 * down). Interior rings are skipped for now rather than incorrectly filled as separate buildings.
 * Invalid or degenerate rings are ignored; one malformed footprint cannot break a whole tile.
 */
internal fun extrudeBuilding(
    building: Building,
    extent: Int,
    metresPerExtentUnit: Float,
    originX: Float = 0f,
    originZ: Float = 0f,
): BuildingMesh? {
    if (extent <= 0 || !metresPerExtentUnit.isFinite() || metresPerExtentUnit <= 0f) return null
    val shape = building.shape
    if (shape.points.size < 6 || shape.parts.isEmpty()) return null
    val height = building.heightMeters.takeIf { it.isFinite() && it > 0f } ?: return null

    val positions = ArrayList<Float>()
    val normals = ArrayList<Float>()
    val indices = ArrayList<Int>()

    fun vertex(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float): Int {
        val index = positions.size / 3
        positions += x; positions += y; positions += z
        normals += nx; normals += ny; normals += nz
        return index
    }

    for (partIndex in shape.parts.indices) {
        val start = shape.parts[partIndex] * 2
        val end = (shape.parts.getOrNull(partIndex + 1) ?: (shape.points.size / 2)) * 2
        if (end - start < 6) continue
        val ring = ArrayList<Pair<Float, Float>>()
        var i = start
        while (i + 1 < end) {
            val x = shape.points[i]
            val y = shape.points[i + 1]
            if (x.isFinite() && y.isFinite() && (ring.isEmpty() || ring.last() != (x to y))) ring += x to y
            i += 2
        }
        if (ring.size > 2 && ring.first() == ring.last()) ring.removeAt(ring.lastIndex)
        if (ring.size < 3) continue

        val area = signedArea(ring)
        // MVT exterior rings are clockwise in screen/tile coordinates (positive shoelace area).
        // If a provider emits the opposite winding for every ring, retain the largest ring only.
        val isExterior = area > 0.0001
        val fallbackLargest = shape.parts.size == 1
        if (!isExterior && !fallbackLargest) continue
        val triangles = triangulate(ring) ?: continue
        val base = positions.size / 3
        for ((x, z) in ring) {
            vertex(originX + x * metresPerExtentUnit, 0f, originZ + z * metresPerExtentUnit, 0f, -1f, 0f)
        }
        val roofBase = positions.size / 3
        for ((x, z) in ring) {
            vertex(originX + x * metresPerExtentUnit, height, originZ + z * metresPerExtentUnit, 0f, 1f, 0f)
        }
        for (t in triangles.indices step 3) {
            val a = triangles[t]; val b = triangles[t + 1]; val c = triangles[t + 2]
            // Roof faces up, ground faces down.
            indices += roofBase + a; indices += roofBase + b; indices += roofBase + c
            indices += base + c; indices += base + b; indices += base + a
        }
        for (edge in ring.indices) {
            val next = (edge + 1) % ring.size
            val (ax, az) = ring[edge]
            val (bx, bz) = ring[next]
            val dx = bx - ax
            val dz = bz - az
            val length = kotlin.math.sqrt(dx * dx + dz * dz).coerceAtLeast(0.0001f)
            val nx = dz / length
            val nz = -dx / length
            val wallBase = positions.size / 3
            vertex(originX + ax * metresPerExtentUnit, 0f, originZ + az * metresPerExtentUnit, nx, 0f, nz)
            vertex(originX + bx * metresPerExtentUnit, 0f, originZ + bz * metresPerExtentUnit, nx, 0f, nz)
            vertex(originX + bx * metresPerExtentUnit, height, originZ + bz * metresPerExtentUnit, nx, 0f, nz)
            vertex(originX + ax * metresPerExtentUnit, height, originZ + az * metresPerExtentUnit, nx, 0f, nz)
            indices += wallBase; indices += wallBase + 1; indices += wallBase + 2
            indices += wallBase; indices += wallBase + 2; indices += wallBase + 3
        }
    }
    if (indices.isEmpty()) return null
    return BuildingMesh(positions.toFloatArray(), normals.toFloatArray(), indices.toIntArray())
}

private fun signedArea(points: List<Pair<Float, Float>>): Double {
    var area = 0.0
    for (i in points.indices) {
        val a = points[i]
        val b = points[(i + 1) % points.size]
        area += a.first.toDouble() * b.second - b.first.toDouble() * a.second
    }
    return area / 2.0
}

/** Ear-clipping triangulation for a simple ring. Returns null for self-intersecting/degenerate input. */
private fun triangulate(points: List<Pair<Float, Float>>): IntArray? {
    if (points.size < 3 || abs(signedArea(points)) < 0.0001) return null
    val order = points.indices.toMutableList()
    if (signedArea(points) < 0.0) order.reverse()
    val result = ArrayList<Int>((points.size - 2) * 3)
    var guard = points.size * points.size
    while (order.size > 3 && guard-- > 0) {
        var clipped = false
        for (i in order.indices) {
            val ia = order[(i - 1 + order.size) % order.size]
            val ib = order[i]
            val ic = order[(i + 1) % order.size]
            val a = points[ia]; val b = points[ib]; val c = points[ic]
            if (cross(a, b, c) <= 0.00001f) continue
            var contains = false
            for (candidate in order) {
                if (candidate == ia || candidate == ib || candidate == ic) continue
                if (insideTriangle(points[candidate], a, b, c)) { contains = true; break }
            }
            if (contains) continue
            result += ia; result += ib; result += ic
            order.removeAt(i)
            clipped = true
            break
        }
        if (!clipped) return null
    }
    if (order.size != 3) return null
    result += order[0]; result += order[1]; result += order[2]
    return result.toIntArray()
}

private fun cross(a: Pair<Float, Float>, b: Pair<Float, Float>, c: Pair<Float, Float>) =
    (b.first - a.first) * (c.second - a.second) - (b.second - a.second) * (c.first - a.first)

private fun insideTriangle(
    p: Pair<Float, Float>,
    a: Pair<Float, Float>,
    b: Pair<Float, Float>,
    c: Pair<Float, Float>,
): Boolean {
    val ab = cross(a, b, p)
    val bc = cross(b, c, p)
    val ca = cross(c, a, p)
    return ab >= -0.00001f && bc >= -0.00001f && ca >= -0.00001f
}
