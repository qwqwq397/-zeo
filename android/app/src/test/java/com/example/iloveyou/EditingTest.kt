package com.example.iloveyou

import com.example.iloveyou.ui.moments.*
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

    @Test(expected = CancellationException::class)
    fun leavingTheEditorDoesNotRaiseAnError() {
        CancellationException().messageForUser("请重试")
    }
}
