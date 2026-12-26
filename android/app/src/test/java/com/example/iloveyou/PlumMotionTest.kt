package com.example.iloveyou

import com.example.iloveyou.ui.moments.*
import org.junit.Assert.*
import org.junit.Test

class PlumMotionTest {
    private val event = PlumEvent(91, false, "reveal", 1600, 5000, .49f, .53f, .4f, .3f)
    private val pull = PlumPull(1600, .5f, .43f,
        listOf(1600 to 0f, 1900 to .5f, 2300 to .5f, 2600 to 1f))
    private val film = PlumManifest(720, 1280, 5000, 2000, listOf(event), emptyList(), "", 2, listOf(pull))

    @Test fun replacingPortraitAndLandscapeKeepsPaperOnScreen() {
        val portrait = film.fitPaper(event, 9f/16)
        val landscape = film.fitPaper(portrait, 16f/9)
        assertEquals(9f/16, portrait.w * film.aspect / portrait.h, .0001f)
        assertEquals(16f/9, landscape.w * film.aspect / landscape.h, .0001f)
        assertEquals(event.w * event.h, landscape.w * landscape.h, .0001f)
        assertEquals(event, film.copy(version = 1).fitPaper(event, .4f))
        for (aspect in listOf(.02f, .4f, 1f, 2.5f, 10f, null)) {
            val fitted = film.fitPaper(event.copy(x = .6f, y = .7f), aspect)
            assertTrue(fitted.x >= 0 && fitted.y >= 0 && fitted.w >= .08f && fitted.h >= .08f)
            assertTrue(fitted.x + fitted.w <= 1f && fitted.y + fitted.h <= 1f)
        }
    }

    @Test fun halfOpenPauseAndSeekMatchWorker() {
        val pose = film.pose(event, 2100)
        assertEquals(.5f, pose.opened, .0001f)
        assertEquals(.87f, pose.scale, .0001f)
        assertEquals(.608f, pose.cy, .0001f)
        assertEquals(film.pose(event, 1900), film.pose(event, 2300))
        assertEquals(.595f, film.pose(event, 2820).cx, .0001f)
        assertEquals(.620f, film.pose(event, 2820).cy, .0001f)
        assertEquals(.4934f, film.pose(event, 4510).scale, .0001f)
        assertEquals(.3186f, film.pose(event, 4510).seal, .0001f)
        assertEquals(pose, film.pose(event, 2100))
    }

    @Test fun onlyTheVisiblePaperAndFinalSealOpenThePost() {
        assertFalse(film.hits(event, 1599, .5f, .608f))
        assertFalse(film.hits(event, 1600, .5f, .608f))
        assertFalse(film.hits(event, 2100, .62f, .608f))
        assertTrue(film.hits(event, 2100, .55f, .608f))
        assertTrue(film.hits(event, 3550, .69f, .68f))
        assertFalse(film.hits(event, 4800, .69f, .68f))
        assertTrue(film.hits(event, 4999, .826f, .788f))
        assertFalse(film.hits(event, 5000, .826f, .788f))
    }

    @Test fun oldSavedEditsAndRetimedCardsNeverAdoptOtherGestures() {
        val old = film.copy(version = 1)
        for (t in 0 until 5000 step 33) {
            assertEquals(event.hit(t, .63f, .67f), old.hits(event, t, .63f, .67f))
        }
        val moved = event.copy(start = 1000, gesture = "manual")
        assertEquals(1f, film.pose(moved, 1480).opened, .0001f)
        assertEquals(.69f, film.pose(moved, 1480).cx, .0001f)
        assertEquals(1f, film.pose(event.copy(end = 2150), 1900).opened, .0001f)
    }
}
