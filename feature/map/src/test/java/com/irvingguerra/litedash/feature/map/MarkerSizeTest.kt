package com.irvingguerra.litedash.feature.map

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkerSizeTest {
    @Test fun bigScreenIsCappedAt38() = assertEquals(38f, markerWidthDp(1200f), 0.01f)

    @Test fun headUnitGetsSlightlyLargerMarker() = assertEquals(21.6f, markerWidthDp(600f), 0.01f)

    @Test fun smallGapNeverTakesMoreThanEightPercent() = assertEquals(16f, markerWidthDp(200f), 0.01f)

    @Test fun phoneKeepsReadableMinimum() = assertEquals(18f, markerWidthDp(411f), 0.01f)
}
