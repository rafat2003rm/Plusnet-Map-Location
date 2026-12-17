package com.oneclick.locationfinder.core.location

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v3.3.5 regression guard: the "Wi-Fi scanning is limited" tip is only ever
 * raised when Wi-Fi is genuinely switched OFF. `WifiManager.isScanThrottleEnabled`
 * is deliberately not consulted, because Android 10+ reports it as enabled on
 * virtually every normal phone even while Wi-Fi and Wi-Fi scanning are ON.
 */
class WifiScanStatusRuleTest {

    @Test
    fun `wifi off is the only state that raises the tip`() {
        assertEquals(
            WifiScanStatus.WIFI_DISABLED,
            WifiScanStatusRule.status(managerAvailable = true, wifiEnabled = false),
        )
    }

    @Test
    fun `wifi enabled never reports throttling`() {
        assertEquals(
            WifiScanStatus.AVAILABLE,
            WifiScanStatusRule.status(managerAvailable = true, wifiEnabled = true),
        )
    }

    @Test
    fun `missing wifi manager stays unknown`() {
        assertEquals(
            WifiScanStatus.UNKNOWN,
            WifiScanStatusRule.status(managerAvailable = false, wifiEnabled = false),
        )
        assertEquals(
            WifiScanStatus.UNKNOWN,
            WifiScanStatusRule.status(managerAvailable = false, wifiEnabled = true),
        )
    }
}