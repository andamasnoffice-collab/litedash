package com.irvingguerra.litedash.feature.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BuildingMeshTest {
    @Test
    fun extrudesFootprintIntoRoofGroundAndFourWalls() {
        // Clockwise exterior ring in MVT tile coordinates (Y points down).
        val footprint = Shape(
            floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f, 0f, 10f),
            intArrayOf(0),
        )
        val mesh = extrudeBuilding(Building(footprint, 12f), extent = 4096, metresPerExtentUnit = 0.5f)
        assertNotNull(mesh)
        mesh!!
        // Four ground vertices, four roof vertices, and four independently-normaled wall quads.
        assertEquals(24 * 3, mesh.positions.size)
        assertEquals(mesh.positions.size, mesh.normals.size)
        // Two roof triangles, two ground triangles, and two triangles per wall.
        assertEquals(36, mesh.indices.size)
        assertEquals(5f, mesh.positions.maxOfIndexedXOrZ(), 0f)
        assertEquals(12f, mesh.positions.maxOfIndexedY(), 0f)
    }

    @Test
    fun rejectsDegenerateAndInvalidScale() {
        val footprint = Shape(floatArrayOf(0f, 0f, 1f, 1f), intArrayOf(0))
        assertNull(extrudeBuilding(Building(footprint, 8f), 4096, 1f))
        val triangle = Shape(floatArrayOf(0f, 0f, 10f, 0f, 0f, 10f), intArrayOf(0))
        assertNull(extrudeBuilding(Building(triangle, 8f), 4096, 0f))
    }

    private fun FloatArray.maxOfIndexedXOrZ(): Float {
        var max = Float.NEGATIVE_INFINITY
        for (i in indices) if (i % 3 != 1) max = maxOf(max, this[i])
        return max
    }
}
