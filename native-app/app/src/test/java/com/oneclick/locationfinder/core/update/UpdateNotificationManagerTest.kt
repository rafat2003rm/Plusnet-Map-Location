package com.oneclick.locationfinder.core.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateNotificationManagerTest {

    @Test
    fun `first release should notify`() {
        assertTrue(UpdateNotificationPolicy.shouldNotify(16, -1))
    }

    @Test
    fun `same release should not notify again`() {
        assertFalse(UpdateNotificationPolicy.shouldNotify(16, 16))
    }

    @Test
    fun `newer release should notify`() {
        assertTrue(UpdateNotificationPolicy.shouldNotify(17, 16))
    }

    @Test
    fun `older release should not notify`() {
        assertFalse(UpdateNotificationPolicy.shouldNotify(15, 16))
    }
}
