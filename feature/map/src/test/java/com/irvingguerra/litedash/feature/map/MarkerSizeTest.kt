package com.irvingguerra.litedash.feature.map

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkerSizeTest {
    @Test fun bigScreenIsCappedAt128() = assertEquals(128f, markerWidthDp(1200f), 0.01f)

    @Test fun headUnitIsTwelvePercent() = assertEquals(72f, markerWidthDp(600f), 0.01f)

    @Test fun smallGapNeverTakesMoreThanTwentyFourPercent() = assertEquals(48f, markerWidthDp(200f), 0.01f)

    @Test fun phoneGetsTheMinimum() = assertEquals(52f, markerWidthDp(411f), 0.01f)
}
