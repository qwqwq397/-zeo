package com.example.iloveyou.ui.me

import android.os.Bundle
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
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
            ui.waitUntil(25_000) { ui.onAllNodesWithText("漫画线稿").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("漫画线稿").performClick()
            ui.onNodeWithText("✓ 漫画线稿").assertIsDisplayed()
            rotation.emulateSavedInstanceStateRestore()
            ui.waitForIdle()
            ui.waitUntil(3500) { ui.onAllNodesWithText("✓ 漫画线稿").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("✓ 漫画线稿").assertIsDisplayed()
            instrumentation.sendStatus(2, Bundle().apply { putString("step", "photo-looks") })
            if (InstrumentationRegistry.getArguments().getString("capture") == "true") Thread.sleep(900)
            ui.onNodeWithText("选用这张，继续搭配").performClick()
            ui.onNodeWithText("漫画").assertIsSelected()
            ui.onNodeWithText("穿搭").performClick()
            ui.onNodeWithText("春日散步").performScrollTo().performClick()
            ui.onNodeWithText("保存造型").performClick()
            ui.runOnIdle {
                assertEquals("manga", result?.style)
                assertEquals(1, result?.jacket)
                assertNotEquals(7, result?.hair)
            }
            assertTrue(file.exists())
            assertFalse(app.cacheDir.listFiles().orEmpty().any { it.name.startsWith("pair-") && it.extension == "photo" })
        } finally { file.delete() }
    }
}
