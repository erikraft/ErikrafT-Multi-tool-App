package com.erikraft.tool

import org.junit.Assert.assertEquals
import org.junit.Test

class AppStyleModeMigrationTest {
    @Test
    fun freshInstallDefaultsToCompact() {
        assertEquals(APP_STYLE_MODE_COMPACT, resolveMissingAppStyleMode(hasExistingAppData = false))
    }

    @Test
    fun existingInstallWithoutSavedStyleKeepsPreviousDefault() {
        assertEquals(0, resolveMissingAppStyleMode(hasExistingAppData = true))
    }
}
