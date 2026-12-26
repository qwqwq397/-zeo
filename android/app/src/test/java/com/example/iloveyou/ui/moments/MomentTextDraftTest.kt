package com.example.iloveyou.ui.moments

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class MomentTextDraftTest {
    @Test fun retainsTextMoodNeedAndPostIdentityAcrossRestart() {
        val draft = MomentDraft(Mood.Conflict, "45-81").apply {
            text = "  我在等你。🌸\n说好明天见。"
            need = "下次提前说一声"
        }
        val raw = requireNotNull(MomentTextDraft.capture(draft)).encode()
        val restored = requireNotNull(MomentTextDraft.decode(raw, draft.owner)).restore()
        assertEquals(draft.text, restored.text)
        assertEquals(draft.need, restored.need)
        assertEquals(Mood.Conflict, restored.mood)
        assertEquals(draft.body, restored.body)
        assertEquals(draft.clientId, restored.clientId)
        assertEquals(draft.folder, restored.folder)
        assertFalse(restored.attachmentMissing)
    }

    @Test fun keyAndPayloadBothIsolateUserAndRelationship() {
        val key = MomentTextDraft.key(4, 70)
        assertTrue(key.startsWith("draft.4."))
        assertNotEquals(key, MomentTextDraft.key(4, 71))
        assertNotEquals(key, MomentTextDraft.key(40, 70))
        val draft = MomentDraft(Mood.Daily, "4-70").apply { text = "晚风" }
        val raw = requireNotNull(MomentTextDraft.capture(draft)).encode()
        assertNull(MomentTextDraft.decode(raw, "4-71"))
        assertNull(MomentTextDraft.decode(raw, "40-70"))
    }

    @Test fun attachmentNeverPersistsOrSilentlyPublishesAgain() {
        val draft = MomentDraft(Mood.Sweet, "5-9").apply {
            setFile(Import(File("private-file.jpg"), "image/jpeg"))
            uploaded = 678L
        }
        assertNull(MomentTextDraft.capture(draft))
        draft.text = "花开了"
        val raw = requireNotNull(MomentTextDraft.capture(draft)).encode()
        assertFalse(raw.contains("private-file"))
        assertFalse(raw.contains(draft.uploadKey))
        val restored = requireNotNull(MomentTextDraft.decode(raw, draft.owner)).restore()
        assertNull(restored.media)
        assertNull(restored.uploaded)
        assertTrue(restored.attachmentMissing)
        assertEquals(draft.clientId, restored.clientId)
        restored.setFile(Import(File("replacement.jpg"), "image/jpeg"))
        assertFalse(restored.attachmentMissing)
    }

    @Test fun clearingStartsANewPostAndEmptyDraftIsNotStored() {
        val draft = MomentDraft(Mood.Conflict, "1-23")
        draft.text = "　"
        assertNull(MomentTextDraft.capture(draft))
        draft.need = "互相理解"
        assertNotNull(MomentTextDraft.capture(draft))
        val first = draft.clientId
        draft.reset()
        assertNull(MomentTextDraft.capture(draft))
        assertTrue(draft.body.isEmpty())
        assertNotEquals(first, draft.clientId)
    }

    @Test fun ignoreMalformedOrUnexpectedRecords() {
        val saved = requireNotNull(MomentTextDraft.capture(MomentDraft(Mood.Daily, "8-12").apply { text = "雨夜" }))
        val invalid = listOf(null, "{}", "truncated", saved.copy(clientId = "").encode(),
            saved.copy(kind = "other").encode(), saved.copy(text = "").encode(),
            saved.copy(need = "a".repeat(1001)).encode(), saved.copy(text = "a".repeat(6001)).encode())
        invalid.forEach { assertNull(MomentTextDraft.decode(it, saved.owner)) }
    }
}
