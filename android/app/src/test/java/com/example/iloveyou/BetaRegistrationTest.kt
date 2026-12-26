package com.example.iloveyou

import com.example.iloveyou.viewmodel.betaRegistrationError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BetaRegistrationTest {
    @Test fun usernameIsTrimmedAndCountsCodePoints() {
        assertEquals(R.string.username_length, betaRegistrationError("　 ", "12345678"))
        assertNull(betaRegistrationError("  ${"🌸".repeat(32)}  ", "12345678"))
        assertEquals(R.string.username_length, betaRegistrationError("🌸".repeat(33), "12345678"))
    }

    @Test fun passwordIsNotTrimmedAndCannotBeAllWhitespace() {
        assertEquals(R.string.password_length, betaRegistrationError("花", " ".repeat(8)))
        assertEquals(R.string.password_length, betaRegistrationError("花", "🌸".repeat(7)))
        assertNull(betaRegistrationError("花", " 123456 "))
        assertNull(betaRegistrationError("花", "🌸".repeat(128)))
        assertEquals(R.string.password_length, betaRegistrationError("花", "🌸".repeat(129)))
    }
}
