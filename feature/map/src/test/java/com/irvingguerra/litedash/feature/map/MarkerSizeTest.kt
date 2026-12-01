package com.irvingguerra.litedash.feature.map

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkerSizeTest {
    @Test fun bigScreenIsCappedAt48() = assertEquals(48f, markerWidthDp(1200f), 0.01f)

    @Test fun headUnitIsFourPointFivePercent() = assertEquals(27f, markerWidthDp(600f), 0.01f)

    @Test fun smallGapNeverTakesMoreThanTenPercent() = assertEquals(20f, markerWidthDp(200f), 0.01f)

    @Test fun phoneGetsTheMinimum() = assertEquals(24f, markerWidthDp(411f), 0.01f)
}
