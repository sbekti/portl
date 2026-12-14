package com.bekti.portl.vpn

import com.bekti.portl.data.Profile
import org.junit.Assert.assertEquals
import org.junit.Test

class TrafficTest {
    @Test fun recoveryKeepsTotalsWithoutDoubleCounting() {
        val meter = TrafficMeter(0, Profile())
        meter.sample(1000, Traffic(1, 100, 2, 250))
        meter.sample(1500, Traffic(2, 150, 3, 300), final = true)
        meter.retry()
        meter.checked(2200)
        meter.sample(2500, Traffic(1, 50, 1, 100))
        assertEquals(Traffic(3, 200, 4, 400), meter.stats.totals)
        assertEquals(1, meter.stats.retries)
        assertEquals(2200L, meter.stats.lastCheck)
        assertEquals(500L, meter.stats.samples[1].interval)
    }

    @Test fun idleSamplesExpireAfterOneMinute() {
        val meter = TrafficMeter(0, Profile())
        meter.sample(1000, Traffic(1, 42))
        meter.sample(61000, Traffic(1, 42))
        assertEquals(Traffic(), meter.stats.samples.single().change)
        assertEquals(42L, meter.stats.totals.upBytes)
    }
}
