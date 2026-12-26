package com.example.iloveyou

import com.example.iloveyou.ui.moments.*
import java.io.File
import java.io.IOException
import java.util.TimeZone
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class EditingTest {
    @Test fun localDayAcrossMidnight() {
        val before = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
            assertEquals("2026.12.26   00:01", momentTime("2026-12-25T16:01:00.001Z"))
        } finally { TimeZone.setDefault(before) }
    }

    @Test fun shortVideoClock() {
        assertEquals("0:07", clipTime(7033L))
        assertEquals("1:00", clipTime(60000L))
    }

    @Test fun friendlyFailures() {
        assertEquals("请重试", IOException("broken pipe").messageForUser("请重试"))
        assertEquals("照片太大", IOException("照片太大").messageForUser("请重试"))
    }

    @Test fun uploadIdentityChangesOnlyWhenTheImageChanges() {
        val draft = MomentDraft(Mood.Sweet, "4-7")
        draft.setFile(Import(File("missing.jpg"), "image/jpeg"))
        val uploadKey = draft.uploadKey
        val postId = draft.clientId
        assertEquals("4-7-$postId", draft.folder)
        draft.uploaded = 85L
        draft.text = "回家的路上"
        draft.edit(draft.photo.copy())
        assertEquals(uploadKey, draft.uploadKey)
        assertEquals(85L, draft.uploaded)
        draft.edit(draft.photo.copy(tone = Tone.Plum))
        assertNotEquals(uploadKey, draft.uploadKey)
        assertNull(draft.uploaded)
        assertEquals(postId, draft.clientId)
    }

    @Test fun videoCoverDoesNotUploadTheVideoTwice() {
        val draft = MomentDraft(Mood.Daily, "4-8")
        val clip = File.createTempFile("test-draft-", ".mp4")
        try {
            draft.setFile(Import(clip, "video/mp4"))
            val key = draft.uploadKey
            draft.uploaded = 6L
            draft.cover = 2680L
            assertEquals("cover=2680", draft.effect)
            assertEquals(key, draft.uploadKey)
            assertEquals(6L, draft.uploaded)
            draft.setFile(null)
            assertFalse(clip.exists())
            assertEquals("", draft.effect)
            assertNotEquals(key, draft.uploadKey)
            assertNull(draft.uploaded)
        } finally {
            clip.delete()
        }
    }

    @Test(expected = CancellationException::class)
    fun leavingTheEditorDoesNotRaiseAnError() {
        CancellationException().messageForUser("请重试")
    }
}
