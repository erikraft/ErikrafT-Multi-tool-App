package com.erikraft.tool.onboarding

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppPermissionCatalogTest {
    @Test
    fun android12GetsModernBluetoothButNotAndroid13Wifi() {
        val ids = AppPermissionCatalog.visibleAt(31).map { it.id }.toSet()
        assertTrue("nearby_devices" in ids)
        assertTrue("motion" in ids)
        assertTrue("storage_legacy" in ids)
        assertFalse("nearby_wifi" in ids)
        assertFalse("notifications" in ids)
        assertFalse("media" in ids)
    }

    @Test
    fun android14IncludesSelectedMediaPermission() {
        val selectedMedia = AppPermissionCatalog.visibleAt(34)
            .flatMap { it.permissions }
        assertTrue(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED in selectedMedia)
    }

    @Test
    fun android13SwapsLegacyStorageForScopedMedia() {
        val ids = AppPermissionCatalog.visibleAt(33).map { it.id }.toSet()
        assertTrue("media" in ids)
        assertTrue("notifications" in ids)
        assertTrue("nearby_wifi" in ids)
        assertFalse("storage_legacy" in ids)
    }

    @Test
    fun android8HasNoModernBluetoothOrMotionPermissions() {
        val ids = AppPermissionCatalog.visibleAt(26).map { it.id }.toSet()
        assertFalse("nearby_devices" in ids)
        assertFalse("motion" in ids)
        assertTrue("storage_legacy" in ids)
        assertTrue("location" in ids)
    }

    @Test
    fun versionWindowsNeverOverlapOnTheSamePermission() {
        for (sdk in 26..36) {
            // The selected-media group intentionally repeats the full media permissions: a
            // partial-access request must offer images/video together with the selected tier.
            val permissions = AppPermissionCatalog.runtimeGroupsAt(sdk)
                .filterNot { it.id == "media_selected" }
                .flatMap { it.permissions }
            assertEquals(
                "Duplicate runtime permission on API $sdk",
                permissions.size,
                permissions.distinct().size,
            )
        }
    }

    @Test
    fun selectedMediaRequestsFullAndPartialAccessAndCountsPartialAsGranted() {
        val group = AppPermissionCatalog.groups.first { it.id == "media_selected" }
        assertTrue(Manifest.permission.READ_MEDIA_IMAGES in group.permissions)
        assertTrue(Manifest.permission.READ_MEDIA_VIDEO in group.permissions)
        assertTrue(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED in group.permissions)
        assertTrue("Selected-only access must count as enabled", group.grantedWhenAnyPermission)
    }

    @Test
    fun rootAndAdbAreManualGuidesNotRuntimePermissions() {
        val groups = AppPermissionCatalog.groups.associateBy { it.id }
        listOf("root", "adb").forEach { id ->
            val group = groups.getValue(id)
            assertEquals(PermissionAccess.MANUAL, group.access)
            assertTrue(group.optional)
            assertTrue(group.permissions.isEmpty())
            assertTrue(group.instructionsRes != null)
            assertTrue(group.commandRes.isNotEmpty())
            assertFalse(group in AppPermissionCatalog.runtimeGroupsAt(34))
        }
        assertFalse(AppPermissionCatalog.requestablePermissionsAt(34).any { it == "su" || it == "adb" })
    }

    @Test
    fun shizukuShowsStartupInstructionsAndAnAdbCommand() {
        val group = AppPermissionCatalog.groups.first { it.id == "shizuku" }
        assertEquals(PermissionAccess.SHIZUKU, group.access)
        assertTrue(group.instructionsRes != null)
        assertTrue(group.commandRes.isNotEmpty())
    }

    @Test
    fun privilegedAccessCardsExposeTheFullBuiltInCommandCatalogWithoutRuntimePermissions() {
        val groups = AppPermissionCatalog.groups.associateBy { it.id }
        val root = groups.getValue("root")
        val adb = groups.getValue("adb")
        val shizuku = groups.getValue("shizuku")

        assertEquals(PermissionAccess.MANUAL, root.access)
        assertEquals(PermissionAccess.MANUAL, adb.access)
        assertTrue(root.permissions.isEmpty())
        assertTrue(adb.permissions.isEmpty())
        assertTrue(root.commandRes.size >= 60)
        assertTrue(adb.commandRes.size >= 8)

        assertEquals(PermissionAccess.SHIZUKU, shizuku.access)
        assertTrue(shizuku.permissions.isNotEmpty())
        assertTrue(shizuku.commandRes.size >= 8)

        for (sdk in 26..36) {
            assertFalse(root in AppPermissionCatalog.runtimeGroupsAt(sdk))
            assertFalse(adb in AppPermissionCatalog.runtimeGroupsAt(sdk))
        }
    }

    @Test
    fun catalogCoversEveryRuntimePermissionDeclaredByTheAppAcrossSupportedSdkLevels() {
        val catalogPermissions = (26..36)
            .flatMap { AppPermissionCatalog.requestablePermissionsAt(it) }
            .toSet()
        val declaredRuntimePermissions = setOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.NEARBY_WIFI_DEVICES,
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
            Manifest.permission.ACTIVITY_RECOGNITION,
            Manifest.permission.BODY_SENSORS,
        )
        assertTrue(
            "The onboarding catalog must cover every runtime permission declared by the app",
            catalogPermissions.containsAll(declaredRuntimePermissions),
        )
    }

    @Test
    fun catalogAccountsForAllDeclaredNonRuntimePermissionsAndProtectedServices() {
        val automatic = AppPermissionCatalog.groups.filter { it.access == PermissionAccess.AUTOMATIC }.flatMap { it.permissions }.toSet()
        assertTrue(automatic.containsAll(setOf(
            Manifest.permission.BLUETOOTH, Manifest.permission.BLUETOOTH_ADMIN,
            Manifest.permission.ACCESS_WIFI_STATE, Manifest.permission.CHANGE_WIFI_STATE,
            Manifest.permission.CHANGE_WIFI_MULTICAST_STATE, Manifest.permission.ACCESS_NETWORK_STATE,
            Manifest.permission.INTERNET, Manifest.permission.WAKE_LOCK, Manifest.permission.VIBRATE,
            Manifest.permission.MODIFY_AUDIO_SETTINGS, Manifest.permission.NFC,
            Manifest.permission.FOREGROUND_SERVICE, Manifest.permission.FOREGROUND_SERVICE_DATA_SYNC,
            Manifest.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE, Manifest.permission.TRANSMIT_IR,
            Manifest.permission.RECEIVE_BOOT_COMPLETED,
        )))
        val special = AppPermissionCatalog.groups.filter { it.access == PermissionAccess.SPECIAL }.flatMap { it.permissions }.toSet()
        assertTrue(special.containsAll(setOf(
            Manifest.permission.MANAGE_EXTERNAL_STORAGE, Manifest.permission.WRITE_SETTINGS,
            Manifest.permission.SCHEDULE_EXACT_ALARM, Manifest.permission.BIND_NOTIFICATION_LISTENER_SERVICE,
            Manifest.permission.BIND_ACCESSIBILITY_SERVICE,
        )))
        val shizuku = AppPermissionCatalog.groups.filter { it.access == PermissionAccess.SHIZUKU }.flatMap { it.permissions }.toSet()
        assertTrue("rikka.shizuku.permission.API_V23" in shizuku)
        assertTrue("moe.shizuku.privileged.api.permission.BIND_SHIZUKU_SERVICE" in shizuku)
        val system = AppPermissionCatalog.groups.filter { it.access == PermissionAccess.SYSTEM }.flatMap { it.permissions }.toSet()
        assertTrue(system.containsAll(setOf(Manifest.permission.BIND_NFC_SERVICE, Manifest.permission.BIND_QUICK_SETTINGS_TILE)))
    }

    @Test
    fun specialAccessIsNotSentToTheRuntimeLauncher() {
        val requestable = AppPermissionCatalog.requestablePermissionsAt(33)
        assertFalse(Manifest.permission.WRITE_SETTINGS in requestable)
        assertTrue(Manifest.permission.CAMERA in requestable)
        assertTrue(Manifest.permission.BLUETOOTH_SCAN in requestable)
    }

    @Test
    fun optionalGroupsAreNotPartOfTheRecommendedBatch() {
        for (sdk in 26..36) {
            val recommended = AppPermissionCatalog.recommendedPermissionsAt(sdk)
            assertFalse(
                "Microphone must stay opt-in on API $sdk",
                Manifest.permission.RECORD_AUDIO in recommended,
            )
            assertFalse(
                "Body sensors must stay opt-in on API $sdk",
                Manifest.permission.BODY_SENSORS in recommended,
            )
        }
        assertTrue(
            Manifest.permission.ACCESS_FINE_LOCATION in
                AppPermissionCatalog.recommendedPermissionsAt(26),
        )
    }

    @Test
    fun missingPermissionsOnlyReturnsDeniedEntries() {
        val camera = AppPermissionCatalog.groups.first { it.id == "camera" }
        val granted = setOf(Manifest.permission.CAMERA)
        assertTrue(
            AppPermissionCatalog.missingPermissions(camera) { it in granted }.isEmpty(),
        )
        assertEquals(
            listOf(Manifest.permission.CAMERA),
            AppPermissionCatalog.missingPermissions(camera) { false },
        )
    }

    @Test
    fun everyGroupHasCopyAndValidShape() {
        val ids = AppPermissionCatalog.groups.map { it.id }
        assertEquals("Group ids must be unique", ids.size, ids.distinct().size)
        AppPermissionCatalog.groups.forEach { group ->
            assertTrue("Missing title for ${group.id}", group.titleRes != 0)
            assertTrue("Missing rationale for ${group.id}", group.rationaleRes != 0)
            assertTrue(
                "Group ${group.id} must be within a sane SDK range",
                group.minSdk <= group.maxSdk,
            )
            if (group.access == PermissionAccess.RUNTIME) {
                assertTrue("Runtime group ${group.id} has no permissions", group.permissions.isNotEmpty())
                assertTrue(
                    "Runtime group ${group.id} has a blank permission",
                    group.permissions.none { it.isBlank() },
                )
            } else if (group.access == PermissionAccess.SPECIAL) {
                assertTrue("Special group ${group.id} has no permissions", group.permissions.isNotEmpty())
                assertTrue("Special group ${group.id} needs a settings action", !group.settingsAction.isNullOrBlank())
            } else if (group.access == PermissionAccess.MANUAL) {
                assertTrue(
                    "Manual group ${group.id} must not declare runtime permissions",
                    group.permissions.isEmpty(),
                )
                assertTrue("Manual group ${group.id} needs instructions", group.instructionsRes != null)
                assertTrue("Manual group ${group.id} needs at least one command", group.commandRes.isNotEmpty())
            } else {
                assertTrue("${group.access} group ${group.id} has no permissions", group.permissions.isNotEmpty())
            }
        }
    }
}
