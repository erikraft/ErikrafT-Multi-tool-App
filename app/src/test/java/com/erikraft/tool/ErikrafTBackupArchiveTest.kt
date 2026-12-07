package com.erikraft.tool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import java.io.File
import java.nio.file.Files
import org.junit.Test

class ErikrafTBackupArchiveTest {
    @Test
    fun acceptsFilesOnlyInsideSupportedAppDataDirectories() {
        assertTrue(ErikrafTBackupArchive.isSafeArchivePath("files/plugins/example/plugin.json"))
        assertTrue(ErikrafTBackupArchive.isSafeArchivePath("databases/nfc_scans.db-wal"))
        assertTrue(ErikrafTBackupArchive.isSafeArchivePath("shared_prefs/DolphyPrefs.xml"))
        assertTrue(ErikrafTBackupArchive.isSafeArchivePath("no_backup/private-state.bin"))
        assertTrue(ErikrafTBackupArchive.isSafeArchivePath("app_dolphy_plugins/sources/example.erikraftplugin"))
        assertTrue(ErikrafTBackupArchive.isSafeArchivePath("app_dolphy_plugins/meta/example.json"))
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

    @Test
    fun completesAndRepeatsRecoveryAfterTheOldRootWasMoved() {
        val root = Files.createTempDirectory("erikraft-restore-test").toFile()
        try {
            val current = File(root, "current")
            val staged = File(root, "staged")
            val previous = File(root, "previous")
            assertTrue(current.mkdirs())
            assertTrue(staged.mkdirs())
            File(current, "old.txt").writeText("old")
            File(staged, "new.txt").writeText("new")

            // Simulate termination immediately after current.renameTo(previous).
            assertTrue(current.renameTo(previous))
            ErikrafTBackupArchive.completeStagedRoot(current, staged, previous, hadCurrent = true)
            assertEquals("new", File(current, "new.txt").readText())
            assertEquals("old", File(previous, "old.txt").readText())
            assertFalse(staged.exists())

            // A second startup pass must be harmless after the new root was installed.
            ErikrafTBackupArchive.completeStagedRoot(current, staged, previous, hadCurrent = true)
            assertTrue(File(current, "new.txt").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun installsAStagedRootWhenNoPreviousRootExisted() {
        val root = Files.createTempDirectory("erikraft-restore-empty-test").toFile()
        try {
            val current = File(root, "current")
            val staged = File(root, "staged")
            val previous = File(root, "previous")
            assertTrue(staged.mkdirs())
            File(staged, "restored.txt").writeText("restored")

            ErikrafTBackupArchive.completeStagedRoot(current, staged, previous, hadCurrent = false)
            assertEquals("restored", File(current, "restored.txt").readText())
            assertFalse(previous.exists())
        } finally {
            root.deleteRecursively()
        }
    }

}
