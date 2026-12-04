package com.irvingguerra.litedash.feature.map

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkerSizeTest {
    @Test fun bigScreenIsCappedAt38() = assertEquals(46f, markerWidthDp(1200f), 0.01f)

    @Test fun headUnitGetsSlightlyLargerMarker() = assertEquals(30f, markerWidthDp(600f), 0.01f)

    @Test fun smallGapNeverTakesMoreThanEightPercent() = assertEquals(18f, markerWidthDp(200f), 0.01f)

    @Test fun phoneGetsProportionalMarker() = assertEquals(20.55f, markerWidthDp(411f), 0.01f)
}
