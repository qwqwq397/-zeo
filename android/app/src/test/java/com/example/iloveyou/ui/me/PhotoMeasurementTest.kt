package com.example.iloveyou.ui.me

import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

/** Synthetic points and class masks. No bitmap decoding, face model or Android device needed. */
class PhotoMeasurementTest {
    private val width = 296
    private val height = 404
    private val hair = 0x25193C
    private val skin = 0xD6A383
    private val shirt = 0x7982DB

    private fun face(): MutableList<FacePoint> {
        val points = MutableList(468) { FacePoint(144f,150f) }
        fun set(index: Int, x: Int, y: Int) { points[index] = FacePoint(144f+x, 85f+y) }
        fun pair(left: Int, right: Int, x: Int, y: Int) {
            set(left,-x,y)
            set(right,x,y)
        }
        set(10,0,0)
        set(152,0,134)
        pair(234,454,56,66)
        pair(93,323,54,76)
        pair(172,397,48,94)
        pair(136,365,41,107)
        pair(150,379,34,116)
        pair(33,263,37,55)
        pair(133,362,14,57)
        pair(159,386,26,52)
        pair(145,374,26,60)
        pair(158,385,20,53)
        pair(153,380,20,59)
        pair(105,334,26,38)
        pair(66,296,24,39)
        pair(70,300,37,42)
        pair(107,336,12,40)
        set(168,0,50)
        set(1,0,81)
        set(2,0,88)
        pair(98,327,14,86)
        pair(61,291,20,102)
        set(0,0,97)
        set(13,0,103)
        set(14,0,106)
        set(17,0,112)
        return points
    }

    private inner class Portrait {
        val colors = IntArray(width*height)
        val labels = ByteArray(width*height)
        fun paint(xs: IntRange, ys: IntRange, mask: Int, color: Int) {
            for (y in ys) for (x in xs) {
                val i = (y+85)*width + x+144
                labels[i] = mask.toByte()
                colors[i] = color or 0xFF000000.toInt()
            }
        }
        init {
            paint(-54..54,0..134,3,skin)
            paint(-100..100,155..250,4,shirt)
            paint(-54..54,-28..6,1,hair)
            paint(-55..-20,7..23,1,hair)
            paint(-77..-51,-8..217,1,hair)
            paint(51..68,-8..103,1,hair)
        }
        fun measure(mesh: Mesh = face(), others: List<Mesh> = emptyList()) =
            measurePhoto(mesh, width, height, colors, labels, others)
    }

    @Test fun curvesPreserveAsymmetryAndUseActualColors() {
        val photo = Portrait()
        photo.paint(-10..10,160..162,4,0xFFFFFF)
        photo.paint(-100..100,245..312,4,0x000000)
        val result = photo.measure()
        assertEquals(skin,result.skin)
        assertEquals(hair,result.hair)
        assertEquals(shirt,result.cloth)
        val cut = requireNotNull(result.locks)
        assertEquals(50,cut.crown)
        assertEquals(8,cut.left.size)
        assertEquals(8,cut.right.size)
        assertEquals(7,cut.fringe.size)
        assertTrue(cut.left.first() > cut.right.first())
        assertTrue(cut.fringe.first() > cut.fringe.last())
        assertTrue(cut.left[5] > 0 && cut.right[5] == 0)
        assertTrue((cut.left + cut.right + cut.fringe).all { it in 0..100 })
        assertTrue(result.missing.isEmpty())
        assertFalse(result.openMouth)
    }

    @Test fun closeMeasurementsInSamePresetStillDrawDifferently() {
        val original = Portrait().measure()
        val moved = face().apply {
            this[61] = this[61].copy(x = this[61].x - 1)
            this[291] = this[291].copy(x = this[291].x + 1)
            this[2] = this[2].copy(y = this[2].y + 2)
            this[17] = this[17].copy(y = this[17].y + 2)
        }
        val next = Portrait().measure(moved)
        assertTrue(next.fine.mouthWidth > original.fine.mouthWidth)
        assertTrue(next.fine.noseLength > original.fine.noseLength)
        assertTrue(next.fine.lip > original.fine.lip)
        assertTrue(next.fine.chin < original.fine.chin)
        assertEquals(original.fine.eyeSize,next.fine.eyeSize)
        assertEquals(original.locks,next.locks)
        val seed = Look(top = 3, jacket = 1, prop = "camera", pose = 2, motif = "10".repeat(32))
        val a = seed.fit(original)
        val b = seed.fit(next)
        assertEquals(2,b.version)
        assertNotEquals(a.fine,b.fine)
        assertEquals(a.basicFeatures(),b.basicFeatures())
        assertEquals(seed.top,b.top)
        assertEquals(seed.jacket,b.jacket)
        assertEquals(seed.motif,b.motif)
        assertEquals(seed.pose,b.pose)
        assertEquals(seed.prop,b.prop)
        assertEquals(shirt,b.topRgb)
    }

    @Test fun rollOrientationDoesNotChangeTheFitting() {
        val input = Portrait()
        val turned = Portrait()
        for (i in input.colors.indices) {
            val x = i % width
            val y = i / width
            val dest = x * height + height - 1 - y
            turned.colors[dest] = input.colors[i]
            turned.labels[dest] = input.labels[i]
        }
        val points = face().map { FacePoint(height - 1 - it.y, it.x) }
        val measured = measurePhoto(points, height, width, turned.colors, turned.labels)
        assertEquals(input.measure(),measured)
    }

    @Test fun partialOcclusionAndClippedWhitesKeepEditableFallbacks() {
        val photo = Portrait()
        photo.paint(-120..120,-60..300,0,0)
        photo.paint(-54..54,0..93,3,0xFFFFFF)
        val result = photo.measure()
        assertNull(result.hair)
        assertNull(result.locks)
        assertNull(result.skin)
        assertNull(result.cloth)
        assertTrue(result.missing.containsAll(listOf("唇形","发型与发色","肤色","上衣颜色")))
        val seed = Look(hair = 4, skinRgb = skin, topRgb = shirt, hairRgb = hair)
        val selected = seed.fit(result)
        assertEquals(skin,selected.skinRgb)
        assertEquals(hair,selected.hairRgb)
        assertEquals(shirt,selected.topRgb)
        assertEquals(4,selected.hair)
        assertEquals(0,selected.fine?.lip)
    }

    @Test fun excludeAdjacentFaceAndDisconnectedSpecksFromHair() {
        val photo = Portrait()
        val original = photo.measure()
        photo.paint(70..92,65..180,1,0xA52A3A) // isolated from the head
        assertEquals(original.locks,photo.measure().locks)
        photo.paint(69..90,65..180,1,0xA52A3A) // bridge to the neighbour
        val other = face().map { FacePoint(it.x + 137f,it.y + 1f) }
        val cleaned = photo.measure(others = listOf(other))
        assertEquals(original.locks,cleaned.locks)
        assertEquals(hair,cleaned.hair)
        assertNotEquals(cleaned.locks,photo.measure().locks)
    }

    @Test(expected = IOException::class)
    fun degenerateLandmarksCannotBecomeAConfidentPortrait() {
        Portrait().measure(List(468) { FacePoint(1f,1f) })
    }
}
