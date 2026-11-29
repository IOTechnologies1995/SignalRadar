package com.example

import androidx.compose.ui.geometry.Offset
import com.example.audio.RadarSoundEffect
import com.example.audio.RadarSoundEngine
import com.example.ui.components.applyPinchTransform
import com.example.ui.components.clampRadarPanNorm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class RadarZoomAndAudioTest {

    @Test
    fun `pinch zoom scales within bounds and resets pan at 1x`() {
        val center = Offset(200f, 200f)
        val radius = 170f

        val (zoomedIn, panIn) = applyPinchTransform(
            currentZoom = 1f,
            currentPanNorm = Offset.Zero,
            zoomChange = 2.5f,
            panDeltaPx = Offset.Zero,
            centroidPx = Offset(285f, 200f), // +0.5 radius to the right
            canvasCenterPx = center,
            maxRadiusPx = radius,
        )
        assertEquals(2.5f, zoomedIn, 0.01f)
        // Zooming around +0.5 should shift pan left so the world point stays anchored under the fingers
        assertTrue("Expected negative X pan when zooming right side, got ${panIn.x}", panIn.x < -0.5f)

        val (clampedMax, _) = applyPinchTransform(
            currentZoom = 4.0f,
            currentPanNorm = panIn,
            zoomChange = 3.0f,
            panDeltaPx = Offset.Zero,
            centroidPx = center,
            canvasCenterPx = center,
            maxRadiusPx = radius,
        )
        assertEquals(5.0f, clampedMax, 0.01f)

        val (zoomedOut, panReset) = applyPinchTransform(
            currentZoom = 2.5f,
            currentPanNorm = panIn,
            zoomChange = 0.2f,
            panDeltaPx = Offset(10f, 10f),
            centroidPx = center,
            canvasCenterPx = center,
            maxRadiusPx = radius,
        )
        assertEquals(1.0f, zoomedOut, 0.01f)
        assertEquals(Offset.Zero, panReset)
    }

    @Test
    fun `radar pan offset is clamped within circular aperture bounds`() {
        val extreme = Offset(50f, -50f)
        val clamped = clampRadarPanNorm(extreme, zoom = 2.5f)
        val distance = hypot(clamped.x, clamped.y)
        assertTrue("Expected pan distance <= 2.5f, got $distance", distance <= 2.5f)
        assertEquals(Offset.Zero, clampRadarPanNorm(extreme, zoom = 1.0f))
    }

    @Test
    fun `sound synthesizer generates non-silent PCM waveforms for all effects`() {
        RadarSoundEffect.entries.forEach { effect ->
            val pcm = RadarSoundEngine.synthesize(effect)
            assertTrue("Expected non-empty PCM for $effect", pcm.size > 200)
            val peak = pcm.maxOf { abs(it.toInt()) }
            assertTrue("Expected audible peak for $effect, got $peak", peak > 1_000)
            assertTrue("Expected no clipping distortion for $effect, got $peak", peak <= Short.MAX_VALUE)
        }
    }
}
