package com.irvingguerra.litedash.feature.map

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkerSizeTest {
    @Test fun bigScreenIsCappedAt34() = assertEquals(34f, markerWidthDp(1200f), 0.01f)

    @Test fun headUnitGetsCompactMarker() = assertEquals(19.2f, markerWidthDp(600f), 0.01f)

    @Test fun smallGapNeverTakesMoreThanEightPercent() = assertEquals(16f, markerWidthDp(200f), 0.01f)

    @Test fun phoneKeepsReadableMinimum() = assertEquals(16f, markerWidthDp(411f), 0.01f)
}
