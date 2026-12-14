package com.bekti.portl.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardTest {
    @Test fun axisMaximumRoundsUpToOneTwoOrFive() {
        assertEquals(listOf(1L, 1, 2, 5, 10, 10, 20, 20_000), listOf(0L, 1, 2, 3, 6, 10, 11, 12_288).map(::niceCeiling))
    }

    @Test fun durationDropsHoursUntilNeeded() {
        assertEquals(listOf("0:09", "12:41", "1:02:03"), listOf(9_000L, 761_000, 3_723_000).map(::duration))
    }
}
