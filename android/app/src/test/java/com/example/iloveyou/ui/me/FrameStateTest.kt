package com.example.iloveyou.ui.me

import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class FrameStateTest {
    private val light = FrameTag("camera", "等光的人", category = "skill", topic = "photography")
    private val plan = FrameTag("trip", "攻略党", axis = "plan", side = "a")
    private val start = Extras(7, Look(prop = "camera", propTagId = light.id), tags = listOf(light, plan))

    @Test fun legacyLookAndCustomLookSurviveRoundTrips() {
        val legacy = frameJson.encodeToString(Look())
        for (key in listOf("fine", "locks", "skinRgb", "hairRgb", "topRgb", "pose", "motif"))
            assertFalse(key in legacy)
        assertEquals(Look(), frameJson.decodeFromString<Look>(legacy))
        val person = Look(fine = FineFace(jaw = 27, lip = -3), pose = 1, hairRgb = 0,
            skinRgb = 0xffdabb, locks = HairShape(34, List(8) { it * 4 }, List(8) { 7 }, List(7) { 61 }))
            .upgraded()
        assertEquals(2, person.version)
        assertEquals(person, frameJson.decodeFromString<Look>(frameJson.encodeToString(person)))
        assertEquals(person, person.copy(style = "emoji").copy(style = "illustration"))
        val detailed = person.copy(top = 2, motif = "01".repeat(32), topRgb = 0x920a11,
            prop = "camera", propTagId = "tag")
        val outfit = Look().wearing(detailed)
        assertEquals(Look(version = 2, top = 2, motif = detailed.motif, topRgb = detailed.topRgb,
            prop = "camera"), outfit)
        assertEquals(detailed.motif, detailed.wearing(Look(top = 4), withAccessories = false).motif)
        val changed = person.copy(fine = FineFace(eyeGap = 10), pose = 2).wearing(outfit)
        assertEquals(10, changed.fine?.eyeGap)
        assertEquals(person.locks, changed.locks)
        assertEquals(2, changed.pose)
        assertEquals(detailed.motif, changed.motif)
    }

    @Test fun matchNeedsExplicitKnowledge() {
        val street = FrameTag("street", "扫街", topic = "photography")
        val walk = FrameTag("walk", "说走就走", axis = "plan", side = "b")
        assertNull(light.peer(listOf(street.copy(topic = "", label = light.label))))
        assertNull(light.peer(listOf(street.copy(perspective = "unsure"))))
        assertNull(plan.copy(perspective = "unsure").peer(listOf(walk)))
        assertNull(plan.peer(listOf(walk.copy(side = ""))))
        assertEquals(street, light.peer(listOf(street)))
        assertEquals(walk, plan.peer(listOf(walk)))
        assertEquals(pairSentence(walk, plan), pairSentence(plan, walk))
        assertFalse(pairSentence(walk, plan).contains("分数"))
    }

    @Test fun conflictKeepsOtherDevicesUnrelatedEditsAndLatestRevision() {
        val extra = FrameTag("extra", "唱歌")
        val changed = plan.copy(note = "路线")
        val current = start.copy(tags = listOf(light, changed), wardrobe = mapOf("短袖" to Look(top = 1)))
        val newLook = Look(color = 2)
        val remote = start.copy(revision = 8, tags = listOf(extra, light.copy(note = "黄昏"), plan),
            inspiration = true, avatar = newLook, wardrobe = mapOf("散步" to Look(jacket = 2)))
        val merged = requireNotNull(start.reapply(current, remote))
        assertEquals(listOf(extra, light.copy(note = "黄昏"), changed), merged.tags)
        assertEquals(setOf("短袖", "散步"), merged.wardrobe.keys)
        assertEquals(8L, merged.revision)
        assertTrue(merged.inspiration)
        assertEquals(newLook, merged.avatar)
    }

    @Test fun conflictNeverResurrectsDeletedTagsOrLeavesDetachedProps() {
        val current = start.copy(avatar = start.avatar!!.copy(jacket = 1))
        val remote = start.copy(revision = 8, tags = listOf(plan), avatar = Look(color = 3))
        val merged = requireNotNull(start.reapply(current, remote))
        assertEquals(listOf(plan), merged.tags)
        assertEquals(Look(jacket = 1), merged.avatar)
        assertEquals(3, start.reapply(start.copy(tags = listOf(plan), avatar = Look()), remote)?.avatar?.color)
    }

    @Test fun capacityAndDuplicatesRequireResolutionRatherThanSilentReplacement() {
        val a = FrameTag("a", "一样的名字", pinned = true)
        val b = a.copy(id = "b")
        val mine = start.copy(tags = listOf(light, plan, a))
        assertNull(start.reapply(mine, start.copy(tags = listOf(b))))
        assertNull(start.reapply(mine, start.copy(tags = listOf(light.copy(pinned = true), plan.copy(pinned = true)))))
        val six = (1..6).associate { it.toString() to Look() }
        assertNull(start.reapply(start.copy(wardrobe = six), start.copy(wardrobe = mapOf("新" to Look()))))
    }

    @Test fun persistedConfigurationHasNoRawInputs() {
        val json = frameJson.encodeToString(start)
        assertEquals(start, frameJson.decodeFromString<Extras>(json))
        for (key in listOf("uri","weight","height","mesh","original","bitmap","answers","token"))
            assertFalse(json.contains("\"$key\""))
    }
}
