package com.oneclick.locationfinder.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckWorkerTest {

    @Test
    fun `work name and interval constants are correct`() {
        assertEquals("periodic_update_check", UpdateCheckWorker.WORK_NAME)
        assertEquals(6L, UpdateCheckWorker.INTERVAL_HOURS)
    }

    @Test
    fun `transient failures request work manager retry`() {
        assertTrue(UpdateWorkPolicy.shouldRetry(UpdateError.NETWORK_OFFLINE, null))
        assertTrue(UpdateWorkPolicy.shouldRetry(UpdateError.TLS_ERROR, null))
        assertTrue(UpdateWorkPolicy.shouldRetry(UpdateError.UNKNOWN, null))
        assertTrue(UpdateWorkPolicy.shouldRetry(UpdateError.HTTP_ERROR, 408))
        assertTrue(UpdateWorkPolicy.shouldRetry(UpdateError.HTTP_ERROR, 429))
        assertTrue(UpdateWorkPolicy.shouldRetry(UpdateError.HTTP_ERROR, 503))
    }

    @Test
    fun `deterministic manifest failures complete without retry`() {
        assertFalse(UpdateWorkPolicy.shouldRetry(null, null))
        assertFalse(UpdateWorkPolicy.shouldRetry(UpdateError.MANIFEST_NOT_AVAILABLE, 404))
        assertFalse(UpdateWorkPolicy.shouldRetry(UpdateError.INVALID_MANIFEST, null))
        assertFalse(UpdateWorkPolicy.shouldRetry(UpdateError.HTTP_ERROR, 403))
    }
}
