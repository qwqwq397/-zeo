package com.example.iloveyou.ui.me

import org.junit.Assert.*
import org.junit.Test

class TagQuizTest {
    @Test fun allTwentyQuestionsFollowThePublishedKey() {
        val key = listOf(
            "AB" to ("攻略党" to "说走就走"),
            "AB" to ("独处回血" to "见面充电"),
            "AA" to ("细节捕手" to "抓拍担当"),
            "AB" to ("实时播报员" to "见面有料"),
            "AA" to ("暖心嘴替" to "行动派"),
            "AB" to ("舒服万岁" to "穿搭气氛组"),
            "AB" to ("单曲循环党" to "新歌探险家"),
            "AA" to ("一口气追完" to "剧情考古队"),
            "AB" to ("票根收藏家" to "声音收藏家"),
            "AB" to ("尝鲜选手" to "本命菜单党")
        )
        assertEquals(key.size, tagQuizzes.size)
        assertEquals(key.size, tagQuizzes.map { it.axis }.distinct().size)
        tagQuizzes.forEachIndexed { index, quiz ->
            val (firstCombination, labels) = key[index]
            val secondCombination = if (firstCombination == "AA") "BB" else "BA"
            for (combination in listOf("AA", "AB", "BA", "BB")) {
                val first = quiz.first.answers[combination[0] - 'A']
                val second = quiz.second.answers[combination[1] - 'A']
                val expected = when (combination) {
                    firstCombination -> labels.first
                    secondCombination -> labels.second
                    else -> null
                }
                assertEquals("${quiz.title} $combination", expected, quiz.suggestion(first.side, second.side))
                if (expected != null) {
                    assertTrue(quiz.reason(first.side).contains(first.text))
                    assertTrue(quiz.reason(first.side).contains(second.text))
                }
            }
        }
    }

    @Test fun questionAndOptionOrderDoNotChangeAnAnswer() {
        for (quiz in tagQuizzes) {
            val swapped = quiz.copy(
                first = quiz.second.copy(answers = quiz.second.answers.reversed()),
                second = quiz.first.copy(answers = quiz.first.answers.reversed())
            )
            for (first in quiz.first.answers) for (second in quiz.second.answers) {
                val newFirst = swapped.first.answers.single { it.text == second.text }
                val newSecond = swapped.second.answers.single { it.text == first.text }
                assertEquals(quiz.suggestion(first.side, second.side), swapped.suggestion(newFirst.side, newSecond.side))
            }
            for (q in listOf(quiz.first, quiz.second)) {
                assertEquals(3, TagPerson.entries.map { q.prompt(it) }.distinct().size)
            }
        }
    }

    @Test fun partialOrUncertainAnswersNeverCreateATag() {
        for (quiz in tagQuizzes) for (neutral in listOf("", "both", "depends", "skip", "unknown")) {
            for (other in listOf("a", "b", neutral)) {
                assertNull(quiz.suggestion(neutral, other))
                assertNull(quiz.suggestion(other, neutral))
            }
        }
    }

    private val first = FrameTag("first", "攻略党", note = "先收藏地图", pinned = true, axis = "plan", side = "a")
    private val second = FrameTag("second", "出片担当", pinned = true, topic = "photography")
    private val free = FrameTag("third", "说走就走", axis = "plan", side = "b", source = "quiz", quizVersion = 1)
    private val tags = listOf(first, second)

    @Test fun replacementAndPinningAreNonDestructivePreviews() {
        val pinned = free.copy(pinned = true)
        assertNotNull(previewTag(tags, pinned).error)
        assertNotNull(previewTag(tags, pinned, "missing").error)
        val preview = previewTag(tags, pinned, first.id)
        assertNull(preview.error)
        assertEquals(listOf(first), preview.replacedPreferences)
        assertEquals(listOf(second, pinned), preview.tags.filter { it.pinned })
        assertEquals(first.copy(axis = "", side = "", pinned = false), preview.tags.first())
        assertEquals(listOf(first, second), tags)
        val uncertain = previewTag(tags, free.copy(perspective = "unsure"))
        assertTrue(uncertain.replacedPreferences.isEmpty())
        assertEquals(first, uncertain.tags.first())
    }

    @Test fun renameKeepsStableIdentityButDropsStaleLink() {
        val renamed = second.renamed("  ＃#  摄影是我的快乐  ")
        assertEquals(second.id, renamed.id)
        assertEquals("", renamed.topic)
        val preview = previewTag(tags, renamed)
        assertEquals("摄影是我的快乐", preview.tags.last().label)
        assertEquals(2, preview.tags.size)
        assertTrue(preview.tags.last().pinned)
        assertEquals("plan", first.renamed(" #攻略党 ").axis)
        assertEquals("", first.renamed("自由派").side)
        assertEquals("", first.renamed("自由派").axis)
        assertEquals("摄影", tagTopicLabel(second.topic))
        assertEquals("出行节奏", tagAxisLabel(first.axis))
    }

    @Test fun blankDuplicateAndOverLimitEditsCannotBeSubmitted() {
        for (bad in listOf(" # ＃ ", "   ", " #攻略党 ", "出片担当", "新".repeat(81))) {
            val result = previewTag(tags, free.copy(label = bad))
            assertNotNull(result.error)
            assertEquals(tags, result.tags)
        }
        assertNotNull(previewTag(tags, first.copy(note = "话".repeat(501))).error)
        val full = List(32) { FrameTag("tag-$it", "词$it") }
        assertNotNull(previewTag(full, free).error)
        assertNull(previewTag(full, full.first().copy(label = "词".repeat(80), note = "好".repeat(500))).error)
        assertNull(previewTag(full.dropLast(1), free).error)
    }

    @Test fun libraryMappingsAreExplicitAndValid() {
        val words = tagLibrary.values.flatten()
        assertEquals(words.size, words.map { it.label }.distinct().size)
        for (word in words) {
            assertTrue(word.category in tagCategories)
            assertTrue(word.topic.isEmpty() || word.topic in tagTopics)
            if (word.axis.isEmpty()) assertTrue(word.side.isEmpty())
            else assertEquals(word.label, tagQuizzes.single { it.axis == word.axis }.label(word.side))
        }
        assertTrue(words.single { it.label == "淡人" }.axis.isEmpty())
        assertEquals("photography", words.single { it.label == "扫街" }.topic)
        assertEquals("", TagWord("扫街").topic)
    }
}
