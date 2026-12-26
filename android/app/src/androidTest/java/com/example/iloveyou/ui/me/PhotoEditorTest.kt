package com.example.iloveyou.ui.me

import android.os.Bundle
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.core.content.FileProvider
import androidx.core.app.ActivityOptionsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.example.iloveyou.ui.theme.ILoveYouTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PhotoEditorTest {
    @get:Rule val ui = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun mark(name: String) {
        ui.waitForIdle()
        instrumentation.sendStatus(2, Bundle().apply { putString("step",name) })
        if (InstrumentationRegistry.getArguments().getString("capture") == "true") Thread.sleep(950)
    }

    @Test fun samePartsRespondToEveryFaceControl() {
        val hair = HairShape(40, List(8) { 38 }, List(8) { 39 }, List(7) { 22 })
        val base = Look(version = 2, locks = hair, fine = FineFace())
        val model = mutableStateOf(base)
        ui.setContent { HeadStudy(model.value, Modifier.size(212.dp).testTag("portrait")) }
        fun render(look: Look): android.graphics.Bitmap {
            ui.runOnIdle { model.value = look }
            ui.waitForIdle()
            return ui.onNodeWithTag("portrait").captureToImage().asAndroidBitmap()
        }
        val features = listOf(
            FineFace(faceWidth = 45), FineFace(jaw = -63), FineFace(chin = 27),
            FineFace(eyeSize = 50), FineFace(eyeOpen = -53), FineFace(eyeGap = 48),
            FineFace(eyeTilt = 72), FineFace(browHeight = -54), FineFace(browTilt = 50),
            FineFace(noseWidth = 61), FineFace(noseLength = 48), FineFace(mouthWidth = 58), FineFace(lip = 75)
        )
        for (style in listOf("illustration", "manga", "chibi")) {
            val look = base.copy(style = style)
            val reference = render(look)
            fun check(variant: Look) {
                val result = render(variant)
                try {
                    assertFalse("Did not change the rendered portrait: $variant", reference.sameAs(result))
                } finally { result.recycle() }
            }
            features.forEach { check(look.copy(fine = it)) }
            check(look.copy(locks = hair.copy(crown = 85)))
            check(look.copy(locks = hair.copy(left = List(8) { 14 })))
            check(look.copy(locks = hair.copy(right = List(8) { 67 })))
            check(look.copy(locks = hair.copy(fringe = List(7) { 62 })))
            check(look.copy(hairRgb = 0x542f23))
            check(look.copy(skinRgb = 0xd68658))
            reference.recycle()
        }
    }

    @Test fun generateChooseAndDress() {
        val app = instrumentation.targetContext
        val file = File.createTempFile("test-", ".jpg", File(app.cacheDir, "capture").apply { mkdirs() })
        try {
            instrumentation.context.assets.open("pair_portrait.jpg").use { source ->
                file.outputStream().use { target -> source.copyTo(target) }
            }
            val uri = FileProvider.getUriForFile(app, app.packageName + ".capture", file)
            // Only replace the OS picker. Import/EXIF handling, both models and editor are real.
            val owner = object : ActivityResultRegistryOwner {
                override val activityResultRegistry = object : ActivityResultRegistry() {
                    override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>,
                                                input: I, options: ActivityOptionsCompat?) {
                        dispatchResult(requestCode, uri)
                    }
                }
            }
            var result: Look? = null
            val rotation = StateRestorationTester(ui)
            rotation.setContent {
                ILoveYouTheme {
                    CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                        Wardrobe(Look(style="emoji", hair=7), emptyMap(), null, {}) { look, _ -> result = look }
                    }
                }
            }
            ui.onNodeWithText("照片生成").performClick()
            ui.onNodeWithText("选择照片").performClick()
            ui.waitUntil(60_000) { ui.onAllNodesWithText("漫画线稿").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("漫画线稿").performClick()
            ui.onNodeWithText("✓ 漫画线稿").assertIsDisplayed()
            rotation.emulateSavedInstanceStateRestore()
            ui.waitForIdle()
            ui.waitUntil(3500) { ui.onAllNodesWithText("✓ 漫画线稿").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("✓ 漫画线稿").assertIsDisplayed()
            instrumentation.sendStatus(2, Bundle().apply { putString("step", "photo-looks") })
            if (InstrumentationRegistry.getArguments().getString("capture") == "true") Thread.sleep(900)
            ui.onNodeWithText("选用这张，继续搭配").performScrollTo().performClick()
            ui.onNodeWithText("漫画").assertIsSelected()
            ui.onNodeWithText("精细捏脸").performScrollTo().performClick()
            ui.onNodeWithText("对照").performClick()
            ui.onNodeWithText("基础部件").assertIsDisplayed()
            mark("ab-compare")
            ui.onNodeWithText("单人").performClick()
            val jaw = ui.onNodeWithTag("fine_jaw")
            fun position() = jaw.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
            val before = position()
            val after = if (before > 0) -55f else 55f
            jaw.performSemanticsAction(SemanticsActions.SetProgress) { it(after) }
            ui.onNodeWithContentDescription("撤销本次调整").performClick()
            assertEquals(before, position())
            jaw.performSemanticsAction(SemanticsActions.SetProgress) { it(after) }
            rotation.emulateSavedInstanceStateRestore()
            assertEquals(after, position())
            ui.onNode(hasText("头发") and isSelectable()).performClick()
            ui.onNodeWithTag("fine_crown").performSemanticsAction(SemanticsActions.SetProgress) { it(65f) }
            mark("ab-curve")
            ui.onNodeWithText("用这个模样").performClick()
            ui.onNodeWithText("身形").performClick()
            ui.onNodeWithText("挥手").performScrollTo().performClick()
            mark("ab-pose")
            ui.onNodeWithText("穿搭").performClick()
            ui.onNodeWithText("春日散步").performScrollTo().performClick()
            ui.onNodeWithText("画一枚衣纹").performScrollTo().performClick()
            ui.onNodeWithText("爱心").performClick()
            ui.onNodeWithTag("stitchGrid").performScrollTo().performTouchInput {
                swipe(percentOffset(.07f,.06f), percentOffset(.93f,.06f), 400)
            }
            ui.onNodeWithContentDescription("第1行第6格").assert(
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已上色"))
            rotation.emulateSavedInstanceStateRestore()
            ui.onNodeWithContentDescription("第1行第6格").assert(
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已上色"))
            ui.onNodeWithContentDescription("撤销本次调整").performClick()
            mark("ab-motif")
            ui.onNodeWithText("用这枚衣纹").performClick()
            ui.onNodeWithText("编辑衣纹").performScrollTo().assertIsDisplayed()
            mark("ab-fit")
            ui.onNodeWithText("保存造型").performClick()
            ui.runOnIdle {
                assertEquals("manga", result?.style)
                assertEquals(1, result?.jacket)
                assertNotEquals(7, result?.hair)
                assertEquals(after.toInt(), result?.fine?.jaw)
                assertEquals(65, result?.locks?.crown)
                assertEquals(1, result?.pose)
                assertEquals(64, result?.motif?.length)
                assertTrue(result!!.motif.startsWith("00000000"))
            }
            assertTrue(file.exists())
            assertFalse(app.cacheDir.listFiles().orEmpty().any { it.name.startsWith("pair-") && it.extension == "photo" })
        } finally { file.delete() }
    }
}
