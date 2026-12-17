package com.oneclick.locationfinder.core.update

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateCheckWorkerTest {

    @Test
    fun `work name and interval constants are correct`() {
        assertEquals("periodic_update_check", UpdateCheckWorker.WORK_NAME)
        assertEquals(6L, UpdateCheckWorker.INTERVAL_HOURS)
    }
}
