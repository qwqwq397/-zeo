package com.example.iloveyou.ui.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InvitationTest {
    @Test fun acceptsOneCodeOrAnUnmodifiedShare() {
        val code = "12004567"
        for (value in listOf(code, " 1200 4567 ", "１２００-４５６７", shareInvitation(code))) {
            assertEquals(code, invitationDigits(value))
        }
        assertEquals("120", invitationDigits("１２0", partial = true))
        assertEquals("", invitationDigits("", partial = true))
    }

    @Test fun rejectsUnrelatedOrAmbiguousClipboardContents() {
        for (value in listOf("", "1234567", "123456789", "验证码 12345678", "12345678 87654321",
            "1234 5a678", "01234567890", "1".repeat(1000))) {
            assertNull(invitationDigits(value))
        }
    }

    @Test fun extraDigitCanBeEditedButNeverUsedAsACompleteCode() {
        val overflow = invitationDigits("１２３４-５６７８９", partial = true)
        assertEquals("123456789", overflow)
        assertNull(invitationDigits(requireNotNull(overflow)))
        assertEquals("12345679", invitationDigits(overflow.removeRange(7, 8)))
        assertNull(invitationDigits("1234567890", partial = true))
        assertNull(invitationDigits("1234567a", partial = true))
    }

    @Test fun expiresAtTheExactUtcBoundary() {
        val until = "1970-01-01T00:15:00.123Z"
        assertEquals(900, inviteSeconds(until, 0))
        assertEquals(899, inviteSeconds(until, 1123))
        assertEquals(1, inviteSeconds(until, 900122))
        assertEquals(0, inviteSeconds(until, 900123))
        assertEquals(0, inviteSeconds(until, 999999))
        assertEquals(0, inviteSeconds("missing", 0))
    }
}
