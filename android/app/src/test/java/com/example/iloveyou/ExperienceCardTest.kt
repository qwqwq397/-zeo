package com.example.iloveyou

import com.example.iloveyou.ui.login.ExperienceCard
import org.junit.Assert.*
import org.junit.Test

class ExperienceCardTest {
    private val card = "梅间   /   栗子的花园\n新的故事\n\n用户名    mj00000\n密码    trial0000\n\n请勿转发。"

    @Test fun oneCardFromFileOrClipboard() {
        val value = requireNotNull(ExperienceCard.parse(card))
        assertEquals("mj00000", value.username)
        assertEquals("trial0000", value.password)
        assertFalse(value.toString().contains(value.password))
        val file = ("\uFEFF" + card.replace("\n", "\r\n")).byteInputStream()
        assertEquals(value.username, ExperienceCard.read(file)?.username)
    }

    @Test fun rejectsAmbiguityAndMissingFields() {
        for (bad in listOf(null, "", card + "\n" + card, card + "\n密码: other000",
                card.replace("密码", "口令"), card.substringAfter("的花园"), "爱你\n" + card,
                card.replace("mj00000", "00000000"), card.replace("trial0000", "short"))) {
            assertNull(ExperienceCard.parse(bad))
        }
    }

    @Test fun limitsBytesAndRejectsInvalidUtf8() {
        assertNull(ExperienceCard.parse(card + "a".repeat(4096)))
        assertNull(ExperienceCard.read((card + "梅".repeat(1400)).byteInputStream()))
        assertNull(ExperienceCard.read((card.toByteArray() + 0xff.toByte()).inputStream()))
    }
}
