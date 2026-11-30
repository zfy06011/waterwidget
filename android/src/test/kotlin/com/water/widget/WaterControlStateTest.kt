package com.water.widget

import org.junit.Assert.*
import org.junit.Test

class WaterControlStateTest {
    @Test fun stopIsReservedPerActiveWaterSession() {
        try {
            WaterControlState.begin(23, "account", "device")
            assertFalse(WaterControlState.beginStopping(23))
            WaterControlState.started(23)
            assertFalse(WaterControlState.beginStopping(22))
            assertTrue(WaterControlState.beginStopping(23))
            assertFalse(WaterControlState.beginStopping(23))
            WaterControlState.finishStopping(23)
            assertTrue(WaterControlState.beginStopping(23))
            WaterControlState.clear(23)
            WaterControlState.begin(24, "account", "device")
            WaterControlState.started(24)
            assertTrue(WaterControlState.beginStopping(24))
        } finally {
            WaterControlState.clear(23)
            WaterControlState.clear(24)
        }
    }

    @Test fun onlyMatchingSessionCanBeStartedOrCleared() {
        WaterControlState.begin(10, "account", "device")
        try {
            assertTrue(WaterControlState.state.value!!.starting)
            WaterControlState.started(9)
            assertTrue(WaterControlState.state.value!!.starting)
            WaterControlState.started(10)
            assertFalse(WaterControlState.state.value!!.starting)
            WaterControlState.clear(9)
            assertEquals("device", WaterControlState.state.value!!.deviceId)
            WaterControlState.clear(10)
            assertNull(WaterControlState.state.value)
        } finally { WaterControlState.clear(10) }
    }
}
