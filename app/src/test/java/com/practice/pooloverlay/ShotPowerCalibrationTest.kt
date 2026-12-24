package com.practice.pooloverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShotPowerCalibrationTest {
    @Test fun interpolatesOnlyInsideMeasuredPowerSpeedSamples() {
        val calibration = ShotPowerCalibration(
            listOf(
                ShotPowerCalibrationPoint(20.0, 0.42),
                ShotPowerCalibrationPoint(70.0, 1.08),
                ShotPowerCalibrationPoint(100.0, 1.31)
            )
        )

        assertEquals(0.75, calibration.speedFor(45.0)!!, 1e-9)
        assertEquals(1.195, calibration.speedFor(85.0)!!, 1e-9)
        assertNull(calibration.speedFor(10.0))
        assertNull(calibration.speedFor(101.0))
    }
}
