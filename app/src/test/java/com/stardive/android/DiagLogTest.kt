package com.stardive.android

import com.stardive.android.accessibility.DiagLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagLogTest {

    @Test
    fun parsesTagsAndDetectsErrors() {
        val errLine = "12:00:01.234 [ERR] OpenRouter HTTP 401"
        val crashLine = "12:00:02.000 [CRASH] NullPointerException"
        val voiceLine = "12:00:03.100 [VOICE] YouTube kholo"

        assertEquals("ERR", DiagLog.tagOf(errLine))
        assertEquals("CRASH", DiagLog.tagOf(crashLine))
        assertEquals("VOICE", DiagLog.tagOf(voiceLine))
        assertTrue(DiagLog.isErrorLine(errLine))
        assertTrue(DiagLog.isErrorLine(crashLine))
        assertFalse(DiagLog.isErrorLine(voiceLine))
    }

    @Test
    fun exportReportIncludesHeaderStatusAndTaps() {
        DiagLog.clear()
        DiagLog.log("VOICE", "open File Manager")
        DiagLog.log("ERR", "Timeout waiting for screen")

        val report = DiagLog.exportReport(
            appVersion = "1.2.0",
            statusSummary = "a11y=true mirror=true",
            recentTaps = listOf("tap #3 Search"),
        )
        assertTrue(report.contains("Stardive Android Diagnostics Report"))
        assertTrue(report.contains("App Version: 1.2.0"))
        assertTrue(report.contains("a11y=true mirror=true"))
        assertTrue(report.contains("open File Manager"))
        assertTrue(report.contains("Timeout waiting for screen"))
        assertTrue(report.contains("tap #3 Search"))
        DiagLog.clear()
    }
}
