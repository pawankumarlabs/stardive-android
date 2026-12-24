package com.stardive.android

import com.stardive.android.accessibility.ScreenMirrorManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenMirrorTest {
    @Test
    fun computesEvenAspectPreservingDimensions() {
        val (w1, h1) = ScreenMirrorManager.computeMirrorSize(1080, 2400, 640)
        assertEquals(640, h1)
        assertEquals(0, w1 % 2)
        assertEquals(0, h1 % 2)
        assertTrue(w1 in 286..290)

        val (w2, h2) = ScreenMirrorManager.computeMirrorSize(2400, 1080, 640)
        assertEquals(640, w2)
        assertEquals(0, h2 % 2)
        assertTrue(h2 in 286..290)

        // Smaller than maxDimension stays untouched (rounded to even)
        val (w3, h3) = ScreenMirrorManager.computeMirrorSize(401, 501, 640)
        assertEquals(400, w3)
        assertEquals(500, h3)
    }
}
