package com.example.iloveyou

import com.example.iloveyou.data.repository.MomentLimits
import com.example.iloveyou.ui.moments.PlumClip
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class PlumClipTest {
    @Test fun wholeSourceUpToThirtySecondsEvenWithoutCover() {
        assertEquals(30_000, PlumClip().duration)
        for (length in listOf(300, 8_000, 10_000, 25_000, 30_000, 30_001, 60_000)) {
            val clip = PlumClip().withSource(length.toLong())
            assertEquals(0, clip.start)
            assertEquals(minOf(length, 30_000), clip.end)
        }
    }

    @Test fun restoredTimingAndShortSourcesRemainValid() {
        val saved = PlumClip(2_000, 10_000).withSource(60_000)
        assertEquals(2_000, saved.start)
        assertEquals(12_000, saved.end)
        assertEquals(27_000, PlumClip(2_000, 25_000).withSource(60_000).end)
        assertEquals(300, PlumClip().withSource(225).duration)
        assertEquals(0, PlumClip().withSource(225).latestStart)
    }

    @Test fun endDragKeepsUserLengthAndPresetFitsExactly() {
        val clip = PlumClip().withSource(50_000).preset(25_000)
        val end = clip.move(50_000)
        assertEquals(49_700, end.start)
        assertEquals(300, end.duration)
        assertEquals(25_000, end.move(8_000).duration)
        assertEquals(20_000, end.preset(30_000).start)
        assertEquals(50_000, end.preset(30_000).end)
        assertEquals(12_345, clip.resize(12_345).move(5_000).duration)
    }

    @Test fun invalidSliderValuesCannotProduceAnOutOfBoundsRequest() {
        for (length in listOf(300L, 23_513L, 30_001L, 6_000_000L, Long.MAX_VALUE)) {
            for (start in listOf(-1, 10, 29_999, 60_000, Int.MAX_VALUE)) {
                val clip = PlumClip().withSource(length).move(start)
                for (duration in listOf(-1, 300, 10_000, 25_000, 30_001, Int.MAX_VALUE)) {
                    for (edited in listOf(clip.resize(duration), clip.preset(duration))) {
                        assertTrue(edited.start in 0..86_400_000)
                        assertTrue(edited.duration in 300..30_000)
                        assertTrue(edited.end <= length)
                    }
                }
            }
        }
    }

    @Test fun bytesAreCheckedSeparatelyForSourceAndRenderedVideo() {
        val mib = 1024L * 1024
        MomentLimits.checkOriginal(128 * mib, video = true)
        MomentLimits.checkOriginal(48 * mib, video = false)
        MomentLimits.checkDownload(-1L, video = true, export = false)
        MomentLimits.checkDownload(128 * mib, video = true, export = false)
        MomentLimits.checkDownload(48 * mib, video = true, export = true)
        assertThrows(IOException::class.java) { MomentLimits.checkOriginal(128 * mib + 1, true) }
        assertThrows(IOException::class.java) { MomentLimits.checkOriginal(48 * mib + 1, false) }
        assertThrows(IOException::class.java) { MomentLimits.checkDownload(128 * mib + 1, true, false) }
        assertThrows(IOException::class.java) { MomentLimits.checkDownload(48 * mib + 1, true, true) }
    }
}
