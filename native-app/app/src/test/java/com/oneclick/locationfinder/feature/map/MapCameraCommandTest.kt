package com.oneclick.locationfinder.feature.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Tests for MapCameraCommand requestId behavior.
 * Verifies that repeated calls with the same coordinate generate unique requestIds
 * so that LaunchedEffect always re-triggers.
 */
class MapCameraCommandTest {

    @Test
    fun `default requestId is unique across multiple commands`() {
        val coord = MapCoordinate(23.8103, 90.4125)
        val target = MapCameraTarget.Position(coord, 18.0f)

        val cmd1 = MapCameraCommand(target, animate = true)
        val cmd2 = MapCameraCommand(target, animate = true)

        // Each command should have a unique requestId due to System.nanoTime() default
        assertNotEquals("requestId should be unique for each command", cmd1.requestId, cmd2.requestId)
    }

    @Test
    fun `explicit requestId overrides default`() {
        val coord = MapCoordinate(23.8103, 90.4125)
        val target = MapCameraTarget.Position(coord, 18.0f)
        val explicitId = 12345L

        val cmd1 = MapCameraCommand(target, animate = true, requestId = explicitId)
        MapCameraCommand(target, animate = true, requestId = explicitId)

        // Same explicit requestId should be preserved
        assertEquals("explicit requestId should be preserved", explicitId, cmd1.requestId)
    }

    @Test
    fun `same coordinate different zoom generates different targets`() {
        val coord = MapCoordinate(23.8103, 90.4125)

        val target1 = MapCameraTarget.Position(coord, 18.0f)
        val target2 = MapCameraTarget.Position(coord, 15.0f)

        // Different zoom levels should be different targets
        assertNotEquals("different zoom levels create different targets", target1, target2)
    }

    @Test
    fun `Bounds target with empty coordinates is valid`() {
        val bounds = MapCameraTarget.Bounds(emptyList())

        // Bounds target can be empty
        assertEquals("empty bounds target should be valid", bounds, MapCameraTarget.Bounds(emptyList()))
    }
}