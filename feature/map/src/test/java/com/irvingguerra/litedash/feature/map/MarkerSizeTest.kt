package com.irvingguerra.litedash.feature.map

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkerSizeTest {
    @Test fun bigScreenIsCappedAt64() = assertEquals(64f, markerWidthDp(1200f), 0.01f)

    @Test fun headUnitIsSixPercent() = assertEquals(36f, markerWidthDp(600f), 0.01f)

    @Test fun smallGapNeverTakesMoreThanTwelvePercent() = assertEquals(24f, markerWidthDp(200f), 0.01f)

    @Test fun phoneGetsTheMinimum() = assertEquals(28f, markerWidthDp(411f), 0.01f)
}
