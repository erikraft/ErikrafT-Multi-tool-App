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
            Manifest.permission.ACTIVITY_RECOGNITION,
            Manifest.permission.BODY_SENSORS,
        )
        assertTrue(
            "The onboarding catalog must cover every runtime permission declared by the app",
            catalogPermissions.containsAll(declaredRuntimePermissions),
        )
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
            } else {
                assertTrue("Special group ${group.id} needs a settings action", !group.settingsAction.isNullOrBlank())
            }
        }
    }
}
