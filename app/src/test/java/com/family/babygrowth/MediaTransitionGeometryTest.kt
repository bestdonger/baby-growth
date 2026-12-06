package com.family.babygrowth

import com.family.babygrowth.ui.diary.MediaTransitionGeometry
import com.family.babygrowth.ui.diary.RectF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MediaTransitionGeometryTest {

    @Test
    fun computeFitRect_handlesPortraitLandscapeAndInvalidRatios() {
        // 3:4 portrait photo on 1080x2400 screen -> width=1080, height=1440, centered vertically
        val portrait = MediaTransitionGeometry.computeFitRect(1080f, 2400f, 0.75f)
        assertEquals(0f, portrait.left, 0.1f)
        assertEquals(480f, portrait.top, 0.1f)
        assertEquals(1080f, portrait.width, 0.1f)
        assertEquals(1440f, portrait.height, 0.1f)

        // 16:9 landscape photo on 1080x2400 screen -> width=1080, height=607.5
        val landscape = MediaTransitionGeometry.computeFitRect(1080f, 2400f, 16f / 9f)
        assertEquals(1080f, landscape.width, 0.1f)
        assertEquals(607.5f, landscape.height, 0.2f)

        // Tall 9:22 panorama on 1080x2400 -> constrained by height=2400
        val tall = MediaTransitionGeometry.computeFitRect(1080f, 2400f, 9f / 22f)
        assertEquals(2400f, tall.height, 0.1f)
        assertTrue(tall.width < 1080f)

        // Extreme 12:1 wide panorama on 1080x2400 -> width=1080, height=90 (not clamped to 10:1)
        val pano = MediaTransitionGeometry.computeFitRect(1080f, 2400f, 12f)
        assertEquals(1080f, pano.width, 0.1f)
        assertEquals(90f, pano.height, 0.2f)

        // NaN / zero ratio falls back safely without NaN
        val fallback = MediaTransitionGeometry.computeFitRect(1080f, 2400f, Float.NaN)
        assertTrue(fallback.width.isFinite() && fallback.height.isFinite() && fallback.width > 0f)
    }

    @Test
    fun computeTransitionFrame_preservesAspectRatioAndCoversClipBoxForAllShapes() {
        val squareThumb = RectF(100f, 500f, 320f, 320f)
        val wideThumb = RectF(50f, 400f, 980f, 612.5f) // 16:10 single-photo diary card

        for (ratio in listOf(0.5625f, 0.75f, 1.0f, 4f / 3f, 16f / 9f, 2.5f, 12f)) {
            val fit = MediaTransitionGeometry.computeFitRect(1080f, 2400f, ratio)
            for (thumb in listOf(squareThumb, wideThumb)) {
                for (t in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
                    val frame = MediaTransitionGeometry.computeTransitionFrame(
                        thumbnailRect = thumb,
                        thumbnailCornerPx = 36f,
                        expandedRect = fit,
                        expandedCornerPx = 0f,
                        contentAspectRatio = ratio,
                        progress = t,
                    )
                    assertTrue("contentW must cover clipW at ratio=$ratio t=$t", frame.contentWidth + 0.5f >= frame.clipRect.width)
                    assertTrue("contentH must cover clipH at ratio=$ratio t=$t", frame.contentHeight + 0.5f >= frame.clipRect.height)
                    assertEquals(
                        "aspect ratio must remain locked at ratio=$ratio t=$t",
                        ratio,
                        frame.contentWidth / frame.contentHeight,
                        0.02f,
                    )
                }
                // Endpoints match thumbnail and fullscreen exact rects & corners
                val startFrame = MediaTransitionGeometry.computeTransitionFrame(thumb, 36f, fit, 0f, ratio, 0f)
                assertEquals(thumb.left, startFrame.clipRect.left, 0.1f)
                assertEquals(thumb.top, startFrame.clipRect.top, 0.1f)
                assertEquals(36f, startFrame.cornerRadiusPx, 0.1f)

                val endFrame = MediaTransitionGeometry.computeTransitionFrame(thumb, 36f, fit, 0f, ratio, 1f)
                assertEquals(fit.left, endFrame.clipRect.left, 0.1f)
                assertEquals(fit.top, endFrame.clipRect.top, 0.1f)
                assertEquals(0f, endFrame.cornerRadiusPx, 0.1f)
            }
        }
    }

    @Test
    fun dragVisualsAndDismissCommit_respectDistanceVelocityAndDraggedRectMath() {
        val idle = MediaTransitionGeometry.computeDragVisuals(0f, 2400f)
        assertEquals(1f, idle.scale, 0.001f)
        assertEquals(1f, idle.backdropAlpha, 0.001f)

        val dragged = MediaTransitionGeometry.computeDragVisuals(600f, 2400f)
        assertTrue(dragged.scale in 0.45f..0.95f)
        assertTrue(dragged.backdropAlpha in 0.1f..0.8f)
        assertEquals(1f, dragged.cornerFraction, 0.001f)

        val hugeDrag = MediaTransitionGeometry.computeDragVisuals(4000f, 2400f)
        assertEquals(0.45f, hugeDrag.scale, 0.001f)
        assertEquals(0f, hugeDrag.backdropAlpha, 0.001f)

        // Distance or velocity commits dismiss; upward drag never commits
        assertFalse(MediaTransitionGeometry.shouldCommitDragDismiss(-50f, 2000f, 300f, 1500f))
        assertFalse(MediaTransitionGeometry.shouldCommitDragDismiss(120f, 300f, 300f, 1500f))
        assertTrue(MediaTransitionGeometry.shouldCommitDragDismiss(320f, 0f, 300f, 1500f))
        assertTrue(MediaTransitionGeometry.shouldCommitDragDismiss(60f, 1800f, 300f, 1500f))

        // Dragged media rect centers around offset, and zoomed 2.5x scale is preserved without clamping to 2x
        val fit = MediaTransitionGeometry.computeFitRect(1080f, 2400f, 0.75f)
        val rect = MediaTransitionGeometry.computeDraggedMediaRect(fit, 1080f, 2400f, 100f, 300f, 0.7f)
        assertTrue(abs(rect.centerX - (540f + 100f)) < 0.5f)
        assertTrue(abs(rect.centerY - (1200f + 300f)) < 0.5f)
        assertEquals(fit.width * 0.7f, rect.width, 0.5f)

        val zoomed = MediaTransitionGeometry.computeDraggedMediaRect(fit, 1080f, 2400f, -120f, 80f, 2.5f)
        assertEquals(fit.width * 2.5f, zoomed.width, 0.5f)
        assertEquals(fit.height * 2.5f, zoomed.height, 0.5f)
    }

    @Test
    fun scrollToTopPolicy_isStrictlyMonotonicAndHandlesDeepJump() {
        // Diary/Milestone: once tall item 0 passes 600px, scrolling across boundary (0,650) -> (1,0) -> (2,0) NEVER flickers false
        assertFalse(MediaTransitionGeometry.shouldShowScrollToTop(0, 0, minIndexThreshold = 1, minOffsetPxThreshold = 600))
        assertFalse(MediaTransitionGeometry.shouldShowScrollToTop(0, 599, minIndexThreshold = 1, minOffsetPxThreshold = 600))
        assertTrue(MediaTransitionGeometry.shouldShowScrollToTop(0, 650, minIndexThreshold = 1, minOffsetPxThreshold = 600))
        assertTrue(MediaTransitionGeometry.shouldShowScrollToTop(1, 0, minIndexThreshold = 1, minOffsetPxThreshold = 600))
        assertTrue(MediaTransitionGeometry.shouldShowScrollToTop(2, 0, minIndexThreshold = 1, minOffsetPxThreshold = 600))

        // Photo Wall: pure index threshold (Int.MAX_VALUE offset) stays strictly monotonic across compact rows
        assertFalse(MediaTransitionGeometry.shouldShowScrollToTop(0, 999, minIndexThreshold = 3))
        assertFalse(MediaTransitionGeometry.shouldShowScrollToTop(2, 999, minIndexThreshold = 3))
        assertTrue(MediaTransitionGeometry.shouldShowScrollToTop(3, 0, minIndexThreshold = 3))

        assertNull(MediaTransitionGeometry.computeJumpBeforeAnimateAnchor(firstVisibleIndex = 4, jumpAnchorIndex = 4))
        assertEquals(4, MediaTransitionGeometry.computeJumpBeforeAnimateAnchor(firstVisibleIndex = 200, jumpAnchorIndex = 4))
    }
}
