package com.irvingguerra.litedash.feature.map

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkerSizeTest {
    @Test fun largeHeadUnitMarkerIsCappedAt72Dp() = assertEquals(72f, markerWidthDp(1200f), 0.01f)

    @Test fun headUnitGetsReadableMarker() = assertEquals(54f, markerWidthDp(600f), 0.01f)

    @Test fun smallMapKeepsMarkerInsideItsAvailableArea() = assertEquals(28f, markerWidthDp(200f), 0.01f)

    @Test fun phoneGetsProportionalMarker() = assertEquals(36.99f, markerWidthDp(411f), 0.02f)
}
