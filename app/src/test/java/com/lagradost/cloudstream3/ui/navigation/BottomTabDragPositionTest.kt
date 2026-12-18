package com.lagradost.cloudstream3.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class BottomTabDragPositionTest {
    @Test fun tracksAndClampsAcrossTabs() {
        assertEquals(1.5f, BottomTabDragPosition.position(1, 50f, 100f, 4), 0f)
        assertEquals(0f, BottomTabDragPosition.position(1, -500f, 100f, 4), 0f)
        assertEquals(3f, BottomTabDragPosition.position(1, 500f, 100f, 4), 0f)
    }

    @Test fun settlesToNearestTab() {
        assertEquals(1, BottomTabDragPosition.target(1.49f, 4))
        assertEquals(2, BottomTabDragPosition.target(1.5f, 4))
        assertEquals(3, BottomTabDragPosition.target(9f, 4))
    }

    @Test fun invalidDimensionsDoNotMovePosition() {
        assertEquals(2f, BottomTabDragPosition.position(2, 30f, 0f, 4), 0f)
        assertEquals(2f, BottomTabDragPosition.position(2, Float.NaN, 100f, 4), 0f)
    }
}
