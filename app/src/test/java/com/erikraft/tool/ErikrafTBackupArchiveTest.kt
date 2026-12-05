package com.erikraft.tool

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ErikrafTBackupArchiveTest {
    @Test
    fun acceptsFilesOnlyInsideSupportedAppDataDirectories() {
        assertTrue(ErikrafTBackupArchive.isSafeArchivePath("files/plugins/example/plugin.json"))
        assertTrue(ErikrafTBackupArchive.isSafeArchivePath("databases/nfc_scans.db-wal"))
        assertTrue(ErikrafTBackupArchive.isSafeArchivePath("shared_prefs/DolphyPrefs.xml"))
        assertTrue(ErikrafTBackupArchive.isSafeArchivePath("no_backup/private-state.bin"))
    }

    @Test
    fun rejectsTraversalAbsoluteAndUnknownPaths() {
        assertFalse(ErikrafTBackupArchive.isSafeArchivePath("../shared_prefs/DolphyPrefs.xml"))
        assertFalse(ErikrafTBackupArchive.isSafeArchivePath("files/../shared_prefs/DolphyPrefs.xml"))
        assertFalse(ErikrafTBackupArchive.isSafeArchivePath("/files/secret"))
        assertFalse(ErikrafTBackupArchive.isSafeArchivePath("files\\secret"))
        assertFalse(ErikrafTBackupArchive.isSafeArchivePath("unknown/secret"))
        assertFalse(ErikrafTBackupArchive.isSafeArchivePath("files/"))
        assertFalse(ErikrafTBackupArchive.isSafeArchivePath(""))
    }
}
