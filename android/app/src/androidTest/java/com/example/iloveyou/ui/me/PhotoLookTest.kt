package com.example.iloveyou.ui.me

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** Real on-device inference, no login, server, storage permission or photo picker. */
@RunWith(AndroidJUnit4::class)
class PhotoLookTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext
    private val seed = Look(
        style = "emoji", hair = 7, hairColor = 6, skin = 5, brows = 3, expression = 3,
        heightStep = 2, widthStep = 4, prop = "book", color = 9
    )

    // A fictional adult from 交付/测试人像.jpg, packaged in the instrumentation APK only.
    private fun portrait() = instrumentation.context.assets.open("pair_portrait.jpg").use { stream ->
        requireNotNull(BitmapFactory.decodeStream(stream, null,
            BitmapFactory.Options().apply { inSampleSize = 2 }))
    }

    private fun assertGenerated(photo: Bitmap, phase: String, points: Mesh? = null,
                                neighbours: List<Mesh> = emptyList()) = runBlocking {
        val started = SystemClock.elapsedRealtime()
        val result = if (points == null) makeSingleLook(app, photo, seed)
            else makeSelectedLook(app, photo, points, seed, neighbours)
        val wall = SystemClock.elapsedRealtime() - started
        val avatar = result.look
        val report = "$phase  inference=${result.elapsed}ms  total=${wall}ms  defaults=${result.defaults.size}"
        Log.i("PhotoLookTest", report)
        instrumentation.sendStatus(2, Bundle().apply { putString("photo_timing", report) })
        assertTrue("Invalid timing $report", result.elapsed in 1L..wall)
        assertEquals("illustration", avatar.style)
        assertEquals(2, avatar.version)
        val detail = requireNotNull(avatar.fine)
        assertNotEquals(FineFace(), detail)
        val hair = requireNotNull(avatar.locks)
        assertEquals(8, hair.left.size)
        assertEquals(8, hair.right.size)
        assertEquals(7, hair.fringe.size)
        assertTrue(requireNotNull(avatar.hairRgb) in 0..0xffffff)
        assertTrue(requireNotNull(avatar.skinRgb) in 0..0xffffff)
        if (points == null) assertTrue(requireNotNull(avatar.topRgb) in 0..0xffffff)
        assertEquals(seed.top, avatar.top)
        assertEquals(seed.jacket, avatar.jacket)
        assertTrue(avatar.face in 0..3 && avatar.eyes in 0..3)
        assertTrue(avatar.expression in 0..1 && avatar.brows in 0..2)
        assertFalse("Hair should be visible", "发型与发色" in result.defaults)
        assertFalse("Skin should be visible", "肤色" in result.defaults)
        assertTrue("Expected dark hair", avatar.hairColor in setOf(0, 1, 5))
        assertTrue("Hair should replace the bald seed", avatar.hair in 0..6)
        assertTrue(avatar.skin in SkinPalette.indices && avatar.skin != seed.skin)
        assertTrue(avatar.color in ClothPalette.indices)
        assertEquals(seed.heightStep, avatar.heightStep)
        assertEquals(seed.widthStep, avatar.widthStep)
        assertEquals(seed.prop, avatar.prop)
        // Style and clothing can change without going back to the photo or remapping the face.
        val reworked = avatar.copy(style = "manga", top = 1, jacket = 2)
        assertEquals(avatar.face, reworked.face)
        assertEquals(avatar.hairColor, reworked.hairColor)
    }

    private fun assertRejected(photo: Bitmap) = runBlocking {
        try {
            makeSingleLook(app, photo, seed)
            fail("A single visible face is required")
        } catch (e: IOException) {
            assertTrue("Unexpected failure: ${e.message}", e.message.orEmpty().contains("单人"))
        }
    }

    @Test fun singlePhotoBuildsEditableLook() {
        val source = portrait()
        try {
            assertGenerated(source, "single")
            assertFalse("The source belongs to the caller", source.isRecycled)
        } finally { source.recycle() }
    }

    @Test fun missingFaceReturnsNoDraft() {
        val blank = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        try {
            blank.eraseColor(Color.rgb(166, 204, 192))
            assertTrue(meshes(app, blank).isEmpty())
            assertRejected(blank)
        } finally { blank.recycle() }
    }

    @Test fun pairedPhotoRequiresSelection() {
        val source = portrait()
        val side = source.width * 2 / 3
        val pair = Bitmap.createBitmap(side * 2, source.height * 4 / 5, Bitmap.Config.ARGB_8888)
        try {
            // Place two copies side by side. Leave enough resolution for the first detector.
            Canvas(pair).apply {
                drawBitmap(source, -(source.width - side) / 2f, 0f, null)
                save()
                clipRect(side, 0, pair.width, pair.height)
                translate(pair.width.toFloat(), 0f)
                scale(-1f, 1f)
                drawBitmap(source, -(source.width - side) / 2f, 0f, null)
                restore()
            }
            val faces = meshes(app, pair)
            assertEquals("Expected a choice between two people", 2, faces.size)
            assertTrue(faces[0][1].x < side && faces[1][1].x > side)
            assertRejected(pair)
            faces.forEachIndexed { index, face ->
                assertGenerated(pair, "selected-${index + 1}", face, faces.filterIndexed { i, _ -> i != index })
            }
        } finally {
            source.recycle()
            pair.recycle()
        }
    }
}
