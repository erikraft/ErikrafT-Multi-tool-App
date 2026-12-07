package com.erikraft.tool.onboarding

import android.Manifest
import androidx.annotation.StringRes
import com.erikraft.tool.R

/** How Android grants a permission group. */
internal enum class PermissionAccess {
    /** Dangerous permission requested at runtime with a system dialog. */
    RUNTIME,

    /** Special access opened through a dedicated Settings screen. */
    SPECIAL,
}

/** How the app checks and explains a special access that has no runtime dialog. */
internal enum class SpecialAccessCheck {
    WRITE_SETTINGS,
    ACCESSIBILITY,
    SHIZUKU,
}

/**
 * One explainable permission group. Groups are deliberately small and map to a feature the
 * user can recognize, so the onboarding screen can say *why* each one exists instead of
 * dumping a raw permission list.
 */
internal data class PermissionGroup(
    val id: String,
    @StringRes val titleRes: Int,
    @StringRes val rationaleRes: Int,
    val access: PermissionAccess,
    val permissions: List<String> = emptyList(),
    val settingsAction: String? = null,
    val specialCheck: SpecialAccessCheck = SpecialAccessCheck.WRITE_SETTINGS,
    /** Optional package that must be opened to grant this access (for example Shizuku). */
    val launchPackage: String? = null,
    val minSdk: Int = 0,
    val maxSdk: Int = Int.MAX_VALUE,
    val optional: Boolean = false,
) {
    fun isVisibleAt(sdkInt: Int): Boolean = sdkInt in minSdk..maxSdk
}

/**
 * Single source of truth for the onboarding wizard. Adding a runtime permission to the
 * manifest without adding it here would leave the wizard incomplete, so the catalog is
 * covered by unit tests that check version windows and duplicate requests.
 */
internal object AppPermissionCatalog {
    private const val API_M = 23
    private const val API_Q = 29
    private const val API_S = 31
    private const val API_T = 33

    val groups: List<PermissionGroup> = listOf(
        PermissionGroup(
            id = "bluetooth_legacy",
            titleRes = R.string.perm_onboarding_bluetooth_legacy_title,
            rationaleRes = R.string.perm_onboarding_bluetooth_legacy_why,
            access = PermissionAccess.RUNTIME,
            permissions = listOf(
                Manifest.permission.BLUETOOTH,
                Manifest.permission.BLUETOOTH_ADMIN,
            ),
            maxSdk = API_S - 1,
        ),
        PermissionGroup(
            id = "nearby_devices",
            titleRes = R.string.perm_onboarding_nearby_title,
            rationaleRes = R.string.perm_onboarding_nearby_why,
            access = PermissionAccess.RUNTIME,
            permissions = listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE,
            ),
            minSdk = API_S,
        ),
        PermissionGroup(
            id = "location",
            titleRes = R.string.perm_onboarding_location_title,
            rationaleRes = R.string.perm_onboarding_location_why,
            access = PermissionAccess.RUNTIME,
            permissions = listOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ),
        ),
        PermissionGroup(
            id = "nearby_wifi",
            titleRes = R.string.perm_onboarding_wifi_title,
            rationaleRes = R.string.perm_onboarding_wifi_why,
            access = PermissionAccess.RUNTIME,
            permissions = listOf(Manifest.permission.NEARBY_WIFI_DEVICES),
            minSdk = API_T,
        ),
        PermissionGroup(
            id = "camera",
            titleRes = R.string.perm_onboarding_camera_title,
            rationaleRes = R.string.perm_onboarding_camera_why,
            access = PermissionAccess.RUNTIME,
            permissions = listOf(Manifest.permission.CAMERA),
        ),
        PermissionGroup(
            id = "microphone",
            titleRes = R.string.perm_onboarding_mic_title,
            rationaleRes = R.string.perm_onboarding_mic_why,
            access = PermissionAccess.RUNTIME,
            permissions = listOf(Manifest.permission.RECORD_AUDIO),
            optional = true,
        ),
        PermissionGroup(
            id = "contacts",
            titleRes = R.string.perm_onboarding_contacts_title,
            rationaleRes = R.string.perm_onboarding_contacts_why,
            access = PermissionAccess.RUNTIME,
            permissions = listOf(Manifest.permission.READ_CONTACTS),
        ),
        PermissionGroup(
            id = "notifications",
            titleRes = R.string.perm_onboarding_notifications_title,
            rationaleRes = R.string.perm_onboarding_notifications_why,
            access = PermissionAccess.RUNTIME,
            permissions = listOf(Manifest.permission.POST_NOTIFICATIONS),
            minSdk = API_T,
        ),
        PermissionGroup(
            id = "media",
            titleRes = R.string.perm_onboarding_media_title,
            rationaleRes = R.string.perm_onboarding_media_why,
            access = PermissionAccess.RUNTIME,
            permissions = listOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_VIDEO,
            ),
            minSdk = API_T,
        ),
        PermissionGroup(
            id = "storage_legacy",
            titleRes = R.string.perm_onboarding_storage_title,
            rationaleRes = R.string.perm_onboarding_storage_why,
            access = PermissionAccess.RUNTIME,
            permissions = listOf(Manifest.permission.READ_EXTERNAL_STORAGE),
            maxSdk = API_T - 1,
        ),
        PermissionGroup(
            id = "motion",
            titleRes = R.string.perm_onboarding_motion_title,
            rationaleRes = R.string.perm_onboarding_motion_why,
            access = PermissionAccess.RUNTIME,
            permissions = listOf(Manifest.permission.ACTIVITY_RECOGNITION),
            minSdk = API_Q,
            optional = true,
        ),
        PermissionGroup(
            id = "body_sensors",
            titleRes = R.string.perm_onboarding_body_title,
            rationaleRes = R.string.perm_onboarding_body_why,
            access = PermissionAccess.RUNTIME,
            permissions = listOf(Manifest.permission.BODY_SENSORS),
            optional = true,
        ),
        PermissionGroup(
            id = "accessibility",
            titleRes = R.string.perm_onboarding_accessibility_title,
            rationaleRes = R.string.perm_onboarding_accessibility_why,
            access = PermissionAccess.SPECIAL,
            settingsAction = android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS,
            specialCheck = SpecialAccessCheck.ACCESSIBILITY,
            optional = true,
        ),
        PermissionGroup(
            id = "shizuku",
            titleRes = R.string.perm_onboarding_shizuku_title,
            rationaleRes = R.string.perm_onboarding_shizuku_why,
            access = PermissionAccess.SPECIAL,
            settingsAction = android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            specialCheck = SpecialAccessCheck.SHIZUKU,
            launchPackage = "moe.shizuku.privileged.api",
            minSdk = API_M,
            optional = true,
        ),
        PermissionGroup(
            id = "write_settings",
            titleRes = R.string.perm_onboarding_system_title,
            rationaleRes = R.string.perm_onboarding_system_why,
            access = PermissionAccess.SPECIAL,
            settingsAction = android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS,
            optional = true,
        ),
    )

    /** Permissions that appear in the manifest but are granted automatically at install time. */
    val installTimePermissions: Set<String> = setOf(
        Manifest.permission.ACCESS_WIFI_STATE,
        Manifest.permission.CHANGE_WIFI_STATE,
        Manifest.permission.CHANGE_WIFI_MULTICAST_STATE,
        Manifest.permission.ACCESS_NETWORK_STATE,
        Manifest.permission.INTERNET,
        Manifest.permission.WAKE_LOCK,
        Manifest.permission.VIBRATE,
        Manifest.permission.MODIFY_AUDIO_SETTINGS,
        Manifest.permission.NFC,
        Manifest.permission.TRANSMIT_IR,
        Manifest.permission.FOREGROUND_SERVICE,
        Manifest.permission.FOREGROUND_SERVICE_DATA_SYNC,
        Manifest.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE,
    )

    fun visibleAt(sdkInt: Int): List<PermissionGroup> =
        groups.filter { it.isVisibleAt(sdkInt) }

    fun runtimeGroupsAt(sdkInt: Int): List<PermissionGroup> =
        visibleAt(sdkInt).filter { it.access == PermissionAccess.RUNTIME }

    /** Flat, de-duplicated list used by "Grant all" to build one system request. */
    fun requestablePermissionsAt(sdkInt: Int): List<String> =
        runtimeGroupsAt(sdkInt).flatMap { it.permissions }.distinct()

    /** Runtime groups the wizard treats as recommended (non-optional). */
    fun recommendedRuntimeGroupsAt(sdkInt: Int): List<PermissionGroup> =
        runtimeGroupsAt(sdkInt).filterNot { it.optional }

    /** Recommended runtime permissions, used by the "Enable recommended" button. */
    fun recommendedPermissionsAt(sdkInt: Int): List<String> =
        recommendedRuntimeGroupsAt(sdkInt).flatMap { it.permissions }.distinct()

    fun missingPermissions(
        group: PermissionGroup,
        isGranted: (String) -> Boolean,
    ): List<String> = group.permissions.filterNot(isGranted)

    /** Every permission currently requested by the installed manifest. */
    fun manifestPermissions(packageManager: android.content.pm.PackageManager, packageName: String): List<String> =
        runCatching {
            packageManager
                .getPackageInfo(packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
                .requestedPermissions
                ?.toList()
                .orEmpty()
        }.getOrDefault(emptyList())

    /** Runtime permissions already covered by a group that is visible on this Android version. */
    fun coveredRuntimePermissions(
        sdkInt: Int = android.os.Build.VERSION.SDK_INT,
    ): Set<String> = visibleAt(sdkInt)
        .filter { it.access == PermissionAccess.RUNTIME }
        .flatMap { it.permissions }
        .toSet()
}
