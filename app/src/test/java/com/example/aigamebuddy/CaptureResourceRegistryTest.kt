package com.example.aigamebuddy

import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureResourceRegistryTest {
    @Test
    fun releasesInReverseAcquisitionOrderAndOnlyOnce() {
        val released = mutableListOf<String>()
        val registry = CaptureResourceRegistry()
        registry.register("worker") { released.add("worker") }
        registry.register("image-reader") { released.add("image-reader") }
        registry.register("virtual-display") { released.add("virtual-display") }

        registry.releaseAll()
        registry.releaseAll()

        assertEquals(listOf("virtual-display", "image-reader", "worker"), released)
    }

    @Test
    fun continuesReleasingAfterOneResourceThrows() {
        val released = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val registry = CaptureResourceRegistry { name, _ -> errors.add(name) }
        registry.register("worker") { released.add("worker") }
        registry.register("image-reader") { throw IllegalStateException("close failed") }
        registry.register("virtual-display") { released.add("virtual-display") }

        registry.releaseAll()

        assertEquals(listOf("virtual-display", "worker"), released)
        assertEquals(listOf("image-reader"), errors)
    }

    @Test
    fun resourceRegisteredAfterStopIsReleasedImmediately() {
        val released = mutableListOf<String>()
        val registry = CaptureResourceRegistry()
        registry.releaseAll()
        registry.register("late-resource") { released.add("late-resource") }

        assertEquals(listOf("late-resource"), released)
    }
}
