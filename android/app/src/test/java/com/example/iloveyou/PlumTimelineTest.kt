package com.example.iloveyou

import com.example.iloveyou.ui.moments.*
import org.junit.Assert.*
import org.junit.Test

class PlumTimelineTest {
    private val photo = PlumEvent(5, false, "reveal", 500, 2700, .1f, .2f, .6f, .3f)
    private val regret = PlumPick(7, "conflict", "错过", "12.25", null, "后来", bud = true)
    private val film = PlumManifest(720, 1280, 5000, 2000, listOf(photo), emptyList(), "")

    @Test fun revealHasRealHitRegionAndAnExclusiveEnd() {
        assertFalse(photo.active(499))
        assertTrue(photo.active(500))
        assertFalse(photo.hit(500, .4f, .25f))
        assertTrue(photo.hit(610, .4f, .25f))
        assertFalse(photo.hit(610, .11f, .25f))
        assertTrue(photo.hit(720, .11f, .25f))
        assertFalse(photo.hit(720, .11f, .19f))
        assertFalse(photo.hit(2699, .4f, .25f))
        assertFalse(photo.active(2700))
        assertTrue(photo.copy(start = 2700, end = 3900).active(2700))
    }

    @Test fun dragAndPinchPreserveTargetAspectAndBounds() {
        for (factor in listOf(.0001f, .85f, 1f, 2f, 10f)) {
            val moved = photo.transform(-1f, 1f, factor)
            assertEquals(photo.target, moved.target)
            assertEquals(0f, moved.x, .00001f)
            assertEquals(1f, moved.y + moved.h, .00001f)
            assertEquals(2f, moved.w / moved.h, .00001f)
            assertTrue(moved.h >= .08f && moved.w <= 1f)
            assertTrue(moved.hit(moved.middle, moved.x + moved.w / 2, moved.y + moved.h / 2))
        }
    }

    @Test fun manualInsertKeepsBudIdentityAndExistingTimes() {
        val placed = film.insertAt(film.original, regret, 2900)!!
        assertEquals(regret.id, placed.target)
        assertTrue(placed.bud)
        assertEquals(2900, placed.start)
        assertEquals(4900, placed.end)
        assertEquals(2700, film.original.single().end)
        val before = film.insertAt(film.original, regret, 400)!!
        assertEquals(200, before.start)
        assertEquals(500, before.end)
        assertNull(film.insertAt(listOf(photo.copy(start = 0, end = 4800)), regret, 4900))
    }

    @Test fun flowerSpacingAndTipInterpolationUseVideoCoordinates() {
        val timeline = film.copy(tips = listOf(
            PlumTip(0, .2f, .4f), PlumTip(67, .21f, .4f),
            PlumTip(134, .30f, .4f), PlumTip(345, .30f, .40f)
        ))
        val trail = PlumTrail(timeline)
        assertEquals(listOf(0, 134, 345), trail.flowers.map { it.ms })
        assertEquals(.255f, trail.tipsAt(100).single().x, .001f)
        assertEquals(.3f, trail.tipsAt(170).single().x, .00001f)
        assertTrue(trail.tipsAt(260).isEmpty())
        assertEquals(trail.tipsAt(80), trail.tipsAt(80))
    }

    @Test fun twoHandsDoNotInterpolateAcrossLongDistances() {
        val timeline = film.copy(tips = listOf(
            PlumTip(0, .1f, .2f), PlumTip(0, .8f, .3f),
            PlumTip(68, .7f, .3f), PlumTip(68, .2f, .2f), PlumTip(134, .5f, .9f)
        ))
        val trail = PlumTrail(timeline)
        assertEquals(.15f, trail.tipsAt(34)[0].x, .0001f)
        assertEquals(.75f, trail.tipsAt(34)[1].x, .0001f)
        assertEquals(.7f, trail.tipsAt(90)[0].x, .0001f)
        assertEquals(.2f, trail.tipsAt(90)[1].x, .0001f)
    }

    @Test fun tenthSecondClock() {
        assertEquals("0:00.0", plumTime(99))
        assertEquals("0:09.8", plumTime(9876))
        assertEquals("1:00.0", plumTime(60000))
    }
}
