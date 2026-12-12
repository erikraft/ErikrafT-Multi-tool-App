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

    /** Normal/install-time permissions granted by Android without a runtime prompt. */
    AUTOMATIC,

    /** Permissions enforced by Android when binding protected services. */
    SYSTEM,

    /** Permission controlled by the separate Shizuku service. */
    SHIZUKU,

    /** Access that must be configured manually with a trusted shell/ADB tool. */
    MANUAL,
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
    val minSdk: Int = 0,
    val maxSdk: Int = Int.MAX_VALUE,
    val optional: Boolean = false,
    /** Partial access (for example selected photos only) still counts as enabled. */
    val grantedWhenAnyPermission: Boolean = false,
    @StringRes val instructionsRes: Int? = null,
    val commandRes: List<Int> = emptyList(),
) {
    fun isVisibleAt(sdkInt: Int): Boolean = sdkInt in minSdk..maxSdk
}

/**
 * Single source of truth for the onboarding wizard. Adding a runtime permission to the
 * manifest without adding it here would leave the wizard incomplete, so the catalog is
 * covered by unit tests that check version windows and duplicate requests.
 */
internal object AppPermissionCatalog {
    private const val API_Q = 29
    private const val API_S = 31
    private const val API_T = 33

    val groups: List<PermissionGroup> = listOf(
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
            id = "media_selected",
            titleRes = R.string.perm_onboarding_media_selected_title,
            rationaleRes = R.string.perm_onboarding_media_selected_why,
            access = PermissionAccess.RUNTIME,
            permissions = listOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            ),
            minSdk = 34,
            grantedWhenAnyPermission = true,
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
            id = "storage_write_legacy",
            titleRes = R.string.perm_onboarding_storage_write_title,
            rationaleRes = R.string.perm_onboarding_storage_write_why,
            access = PermissionAccess.RUNTIME,
            permissions = listOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
            maxSdk = 28,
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
            id = "legacy_bluetooth",
            titleRes = R.string.perm_onboarding_legacy_bluetooth_title,
            rationaleRes = R.string.perm_onboarding_legacy_bluetooth_why,
            access = PermissionAccess.AUTOMATIC,
            permissions = listOf(Manifest.permission.BLUETOOTH, Manifest.permission.BLUETOOTH_ADMIN),
            maxSdk = 30,
            optional = true,
        ),
        PermissionGroup(
            id = "automatic",
            titleRes = R.string.perm_onboarding_auto_title,
            rationaleRes = R.string.perm_onboarding_auto_body,
            access = PermissionAccess.AUTOMATIC,
            permissions = listOf(
                Manifest.permission.ACCESS_WIFI_STATE, Manifest.permission.CHANGE_WIFI_STATE,
                Manifest.permission.CHANGE_WIFI_MULTICAST_STATE, Manifest.permission.ACCESS_NETWORK_STATE,
                Manifest.permission.INTERNET, Manifest.permission.WAKE_LOCK, Manifest.permission.VIBRATE,
                Manifest.permission.MODIFY_AUDIO_SETTINGS, Manifest.permission.NFC,
                Manifest.permission.FOREGROUND_SERVICE, Manifest.permission.FOREGROUND_SERVICE_DATA_SYNC,
                Manifest.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE, Manifest.permission.TRANSMIT_IR,
                Manifest.permission.RECEIVE_BOOT_COMPLETED,
            ),
            optional = true,
        ),
        PermissionGroup(
            id = "all_files",
            titleRes = R.string.perm_onboarding_all_files_title,
            rationaleRes = R.string.perm_onboarding_all_files_why,
            access = PermissionAccess.SPECIAL,
            permissions = listOf(Manifest.permission.MANAGE_EXTERNAL_STORAGE),
            settingsAction = android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            minSdk = 30,
            optional = true,
        ),
        PermissionGroup(
            id = "notification_access",
            titleRes = R.string.perm_onboarding_notification_access_title,
            rationaleRes = R.string.perm_onboarding_notification_access_why,
            access = PermissionAccess.SPECIAL,
            permissions = listOf(Manifest.permission.BIND_NOTIFICATION_LISTENER_SERVICE),
            settingsAction = android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
            optional = true,
        ),
        PermissionGroup(
            id = "accessibility_service",
            titleRes = R.string.perm_onboarding_accessibility_title,
            rationaleRes = R.string.perm_onboarding_accessibility_why,
            access = PermissionAccess.SPECIAL,
            permissions = listOf(Manifest.permission.BIND_ACCESSIBILITY_SERVICE),
            settingsAction = android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS,
            optional = true,
        ),
        PermissionGroup(
            id = "shizuku",
            titleRes = R.string.perm_onboarding_shizuku_title,
            rationaleRes = R.string.perm_onboarding_shizuku_why,
            access = PermissionAccess.SHIZUKU,
            permissions = listOf("rikka.shizuku.permission.API_V23", "moe.shizuku.privileged.api.permission.BIND_SHIZUKU_SERVICE"),
            instructionsRes = R.string.perm_onboarding_shizuku_steps,
            commandRes = listOf(
                R.string.perm_onboarding_shizuku_cmd_start,
                R.string.perm_onboarding_shizuku_cmd_activity_dump,
                R.string.perm_onboarding_shizuku_cmd_home,
                R.string.perm_onboarding_shizuku_cmd_force_stop,
                R.string.perm_onboarding_shizuku_cmd_kill_all,
                R.string.perm_onboarding_shizuku_cmd_wifi_status,
                R.string.perm_onboarding_shizuku_cmd_bluetooth_status,
                R.string.perm_onboarding_shizuku_cmd_nfc_status
            ),
            optional = true,
        ),
        PermissionGroup(
            id = "root",
            titleRes = R.string.perm_onboarding_root_title,
            rationaleRes = R.string.perm_onboarding_root_why,
            access = PermissionAccess.MANUAL,
            instructionsRes = R.string.perm_onboarding_root_steps,
            commandRes = listOf(
                R.string.perm_onboarding_root_cmd_identity,
                R.string.perm_onboarding_root_cmd_identity_details,
                R.string.perm_onboarding_root_cmd_which,
                R.string.perm_onboarding_root_cmd_exists,
                R.string.perm_onboarding_root_cmd_list,
                R.string.perm_onboarding_root_cmd_stat,
                R.string.perm_onboarding_root_cmd_read,
                R.string.perm_onboarding_root_cmd_read_base64,
                R.string.perm_onboarding_root_cmd_write_base64,
                R.string.perm_onboarding_root_cmd_mkdir,
                R.string.perm_onboarding_root_cmd_rm_file,
                R.string.perm_onboarding_root_cmd_rm_recursive,
                R.string.perm_onboarding_root_cmd_copy,
                R.string.perm_onboarding_root_cmd_move,
                R.string.perm_onboarding_root_cmd_chmod,
                R.string.perm_onboarding_root_cmd_chown,
                R.string.perm_onboarding_root_cmd_getprop_all,
                R.string.perm_onboarding_root_cmd_getprop_key,
                R.string.perm_onboarding_root_cmd_setprop,
                R.string.perm_onboarding_root_cmd_wifi_enable,
                R.string.perm_onboarding_root_cmd_wifi_disable,
                R.string.perm_onboarding_root_cmd_bluetooth_enable,
                R.string.perm_onboarding_root_cmd_bluetooth_disable,
                R.string.perm_onboarding_root_cmd_nfc_enable,
                R.string.perm_onboarding_root_cmd_nfc_disable,
                R.string.perm_onboarding_root_cmd_wifi_status,
                R.string.perm_onboarding_root_cmd_wifi_connect_network,
                R.string.perm_onboarding_root_cmd_wifi_list_networks,
                R.string.perm_onboarding_root_cmd_wifi_forget_network,
                R.string.perm_onboarding_root_cmd_bluetooth_status,
                R.string.perm_onboarding_root_cmd_nfc_status,
                R.string.perm_onboarding_root_cmd_wifi_scan,
                R.string.perm_onboarding_root_cmd_bluetooth_diagnostics,
                R.string.perm_onboarding_root_cmd_package_list,
                R.string.perm_onboarding_root_cmd_package_details,
                R.string.perm_onboarding_root_cmd_package_install,
                R.string.perm_onboarding_root_cmd_package_uninstall,
                R.string.perm_onboarding_root_cmd_package_disable,
                R.string.perm_onboarding_root_cmd_package_enable,
                R.string.perm_onboarding_root_cmd_package_clear,
                R.string.perm_onboarding_root_cmd_package_grant,
                R.string.perm_onboarding_root_cmd_package_revoke,
                R.string.perm_onboarding_root_cmd_activity_dump,
                R.string.perm_onboarding_root_cmd_activity_force_stop,
                R.string.perm_onboarding_root_cmd_activity_kill_all,
                R.string.perm_onboarding_root_cmd_activity_input_home,
                R.string.perm_onboarding_root_cmd_activity_start,
                R.string.perm_onboarding_root_cmd_activity_broadcast,
                R.string.perm_onboarding_root_cmd_settings_get,
                R.string.perm_onboarding_root_cmd_settings_put,
                R.string.perm_onboarding_root_cmd_mount_rw,
                R.string.perm_onboarding_root_cmd_mount_ro,
                R.string.perm_onboarding_root_cmd_mounts,
                R.string.perm_onboarding_root_cmd_disk,
                R.string.perm_onboarding_root_cmd_processes,
                R.string.perm_onboarding_root_cmd_kill_pid,
                R.string.perm_onboarding_root_cmd_kill_name,
                R.string.perm_onboarding_root_cmd_dmesg,
                R.string.perm_onboarding_root_cmd_logcat,
                R.string.perm_onboarding_root_cmd_services,
                R.string.perm_onboarding_root_cmd_iptables,
                R.string.perm_onboarding_root_cmd_ip,
                R.string.perm_onboarding_root_cmd_ifconfig,
                R.string.perm_onboarding_root_cmd_sysctl_read,
                R.string.perm_onboarding_root_cmd_sysctl_write,
                R.string.perm_onboarding_root_cmd_reboot,
                R.string.perm_onboarding_root_cmd_reboot_recovery,
                R.string.perm_onboarding_root_cmd_reboot_bootloader,
                R.string.perm_onboarding_root_cmd_reboot_download,
                R.string.perm_onboarding_root_cmd_restart_zygote,
                R.string.perm_onboarding_root_cmd_ethdos
            ),
            optional = true,
        ),
        PermissionGroup(
            id = "adb",
            titleRes = R.string.perm_onboarding_adb_title,
            rationaleRes = R.string.perm_onboarding_adb_why,
            access = PermissionAccess.MANUAL,
            instructionsRes = R.string.perm_onboarding_adb_steps,
            commandRes = listOf(
                R.string.perm_onboarding_adb_cmd_devices,
                R.string.perm_onboarding_adb_cmd_shell_id,
                R.string.perm_onboarding_adb_cmd_pair,
                R.string.perm_onboarding_adb_cmd_connect,
                R.string.perm_onboarding_adb_cmd_install,
                R.string.perm_onboarding_adb_cmd_push,
                R.string.perm_onboarding_adb_cmd_chmod_ethdos,
                R.string.perm_onboarding_adb_cmd_shizuku_start
            ),
            optional = true,
        ),
        PermissionGroup(
            id = "system_services",
            titleRes = R.string.perm_onboarding_system_services_title,
            rationaleRes = R.string.perm_onboarding_system_services_why,
            access = PermissionAccess.SYSTEM,
            permissions = listOf(Manifest.permission.BIND_NFC_SERVICE, Manifest.permission.BIND_QUICK_SETTINGS_TILE),
            optional = true,
        ),
        PermissionGroup(
            id = "write_settings",
            titleRes = R.string.perm_onboarding_system_title,
            rationaleRes = R.string.perm_onboarding_system_why,
            access = PermissionAccess.SPECIAL,
            permissions = listOf(Manifest.permission.WRITE_SETTINGS),
            settingsAction = android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS,
            optional = true,
        ),
        PermissionGroup(
            id = "exact_alarms",
            titleRes = R.string.perm_onboarding_alarms_title,
            rationaleRes = R.string.perm_onboarding_alarms_why,
            access = PermissionAccess.SPECIAL,
            permissions = listOf(Manifest.permission.SCHEDULE_EXACT_ALARM),
            settingsAction = android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
            minSdk = API_S,
            optional = true,
        ),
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
}
