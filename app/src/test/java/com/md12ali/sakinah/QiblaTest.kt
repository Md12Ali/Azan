package com.md12ali.sakinah

import com.md12ali.sakinah.core.qibla.Qibla
private fun near(n: String, got: Double, want: Double, tol: Double) =
    org.junit.Assert.assertTrue("$n: got $got want $want", kotlin.math.abs(got - want) <= tol)

class QiblaTest {
    @org.junit.Test fun bearingsMatchKnownCities() {
        near("London", Qibla.bearing(51.5074, -0.1278), 119.0, 0.5)
        near("New York", Qibla.bearing(40.7128, -74.0060), 58.5, 0.5)
        near("Jakarta", Qibla.bearing(-6.2088, 106.8456), 295.2, 0.5)
        near("Sydney", Qibla.bearing(-33.8688, 151.2093), 277.5, 0.5)
    }
    @org.junit.Test fun distanceToMakkahIsSensible() {
        near("London to Makkah km", Qibla.distanceKm(51.5074, -0.1278), 4_800.0, 150.0)
        near("at Makkah", Qibla.distanceKm(21.422487, 39.826206), 0.0, 0.01)
    }
    @org.junit.Test fun turnDirectionWrapsCorrectly() {
        near("turn right across north", Qibla.delta(350.0, 10.0), 20.0, 0.001)
        near("turn left across north", Qibla.delta(10.0, 350.0), -20.0, 0.001)
        near("straight ahead", Qibla.delta(120.0, 119.0), -1.0, 0.001)
        org.junit.Assert.assertEquals("ESE", Qibla.compassPoint(118.3))
        org.junit.Assert.assertEquals("N", Qibla.compassPoint(359.0))
    }
}
