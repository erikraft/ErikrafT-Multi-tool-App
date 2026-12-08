package com.erikraft.tool.tiles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Parsing checks for the shell output used by the Quick Settings tiles. */
class AppControlEngineTest {

    @Test
    fun parsesModernTopResumedActivity() {
        val dump = """
            ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)
              Display #0 (activities from top to bottom):
                Stack #0:
                  taskId=12
                  * Task{4f0c1a #12 type=standard A=10123:com.example.reader}
                    topResumedActivity=ActivityRecord{9b2f1c u0 com.example.reader/.MainActivity t12}
        """.trimIndent()

        assertEquals("com.example.reader", AppControlEngine.parseForegroundPackage(dump))
    }

    @Test
    fun parsesLegacyResumedActivityLine() {
        val dump = """
            mResumedActivity: ActivityRecord{81ac33 u0 com.example.player/.PlayerActivity t9}
        """.trimIndent()

        assertEquals("com.example.player", AppControlEngine.parseForegroundPackage(dump))
    }

    @Test
    fun parsesFocusedAppFallback() {
        val dump = """
            mFocusedApp=ActivityRecord{7c1a11 u0 com.example.browser/.BrowserActivity t4}
        """.trimIndent()

        assertEquals("com.example.browser", AppControlEngine.parseForegroundPackage(dump))
    }

    @Test
    fun returnsNullWhenNoResumedActivityIsPresent() {
        assertNull(AppControlEngine.parseForegroundPackage("no activity here"))
    }

    @Test
    fun protectedPackagesAreNotKilled() {
        assertTrue(AppControlEngine.isProtectedPackage("com.android.systemui"))
        assertTrue(AppControlEngine.isProtectedPackage("com.google.android.apps.nexuslauncher"))
        assertTrue(AppControlEngine.isProtectedPackage("com.example.launcher"))
        assertTrue(!AppControlEngine.isProtectedPackage("com.example.reader"))
    }
}
