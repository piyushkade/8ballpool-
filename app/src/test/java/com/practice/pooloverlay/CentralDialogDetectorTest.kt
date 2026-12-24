package com.practice.pooloverlay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CentralDialogDetectorTest {
    @Test fun suppressesOnlyWhenCenteredDarkCoveragePassesTheConservativeThreshold() {
        assertTrue(CentralDialogRules.shouldSuppress(0.76))
        assertFalse(CentralDialogRules.shouldSuppress(0.43))
        assertFalse(CentralDialogRules.shouldSuppress(Double.NaN))
        assertFalse(CentralDialogRules.shouldSuppress(1.01))
    }
}
