package com.erikraft.tool

import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Nfc
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import com.erikraft.tool.hid.HidKeyboardActivity
import com.erikraft.tool.plugin.PluginIcons
import com.erikraft.tool.plugin.PluginRegistry
import com.erikraft.tool.plugin.model.OtherSections

data class FunctionDestination(
    val icon: ImageVector,
    val title: String,
    val description: String,
    val route: String,
    val section: String,
    val requiresRoot: Boolean = false,
    val isPlugin: Boolean = false,
    val pluginId: String = "",
    val screenId: String = "",
)

@Composable
fun functionDestinationSections(): List<Pair<String, List<FunctionDestination>>> {
    val revision by PluginRegistry.revision.collectAsState()
    val pluginCards by PluginRegistry.otherCards.collectAsState()
    val bySection = androidx.compose.runtime.remember(revision, pluginCards) { PluginRegistry.otherBySection() }

    val irFlipperTitle = stringResource(R.string.ir_flipper_remotes)
    val irFlipperDesc = stringResource(R.string.other_ir_flipper_desc)
    val irStormTitle = stringResource(R.string.ir_storm)
    val irStormDesc = stringResource(R.string.other_ir_storm_desc)
    val irJammerTitle = stringResource(R.string.ir_jammer)
    val irJammerDesc = stringResource(R.string.other_ir_jammer_desc)
    val irUnivTitle = stringResource(R.string.ir_universal_remotes)
    val irUnivDesc = stringResource(R.string.other_ir_universal_desc)

    val audioScanTitle = stringResource(R.string.audio_scanner_title)
    val audioScanDesc = stringResource(R.string.audio_scanner_desc)
    val scooterTitle = stringResource(R.string.scooter_hack_title)
    val scooterDesc = stringResource(R.string.scooter_hack_card_desc)
    val nrfDesc = stringResource(R.string.nrf_scanner_description)
    val chatDesc = stringResource(R.string.other_dolphy_chat_desc)
    val hidTitle = stringResource(R.string.other_hid)
    val hidDesc = stringResource(R.string.other_hid_desc)

    val nfcTitle = stringResource(R.string.other_nfc)
    val nfcDesc = stringResource(R.string.other_nfc_desc)
    val qrTitle = stringResource(R.string.other_qr_tools)
    val qrDesc = stringResource(R.string.other_qr_tools_desc)
    val netHubDesc = stringResource(R.string.network_hub_card_description)
    val tvCastTitle = stringResource(R.string.smarttv_cast_title)
    val tvCastDesc = stringResource(R.string.smarttv_cast_card_description)
    val lanTitle = stringResource(R.string.lan_tools_title)
    val lanDesc = stringResource(R.string.lan_tools_subtitle)

    return run {
        fun plugins(section: String): List<FunctionDestination> {
            return bySection[section].orEmpty().map { card ->
                FunctionDestination(
                    icon = PluginIcons.resolve(card.icon),
                    title = card.title,
                    description = card.description,
                    route = "plugin/${card.pluginId}/${card.screenId}",
                    section = section,
                    isPlugin = true,
                    pluginId = card.pluginId,
                    screenId = card.screenId,
                )
            }
        }

        val sections = mutableListOf<Pair<String, List<FunctionDestination>>>()
        sections += OtherSections.INFRARED to listOf(
            FunctionDestination(Icons.Default.Computer, irFlipperTitle, irFlipperDesc, "other/ir_flipper_home", OtherSections.INFRARED),
            FunctionDestination(Icons.Default.Warning, irStormTitle, irStormDesc, "other/ir_storm", OtherSections.INFRARED),
            FunctionDestination(Icons.Default.WifiTethering, irJammerTitle, irJammerDesc, "other/ir_jammer", OtherSections.INFRARED),
            FunctionDestination(Icons.Default.Tv, irUnivTitle, irUnivDesc, "other/universal_remotes_home", OtherSections.INFRARED),
        ) + plugins(OtherSections.INFRARED)
        val compactStyle = LocalContext.current
            .getSharedPreferences("DolphyPrefs", android.content.Context.MODE_PRIVATE)
            .getInt("app_style_mode", APP_STYLE_MODE_COMPACT) == APP_STYLE_MODE_COMPACT
        val bleSpamCards = if (compactStyle) listOf(
            FunctionDestination(Icons.Default.BluetoothSearching, stringResource(R.string.catalog_ble_spam_title), stringResource(R.string.catalog_ble_desc), "ble_spam_screen", OtherSections.BLUETOOTH),
            FunctionDestination(Icons.Default.BluetoothConnected, "Bond Spam", stringResource(R.string.catalog_bond_desc), "bond_spam_screen", OtherSections.BLUETOOTH),
        ) else emptyList()
        sections += OtherSections.BLUETOOTH to (bleSpamCards + listOf(
            FunctionDestination(Icons.Default.BluetoothAudio, audioScanTitle, audioScanDesc, "other/audio_scanner", OtherSections.BLUETOOTH),
            FunctionDestination(Icons.Default.Share, stringResource(R.string.ble_contact_share_title), stringResource(R.string.ble_contact_share_description), "other/ble_contact_share", OtherSections.BLUETOOTH),
            FunctionDestination(Icons.Default.Bluetooth, stringResource(R.string.ble_custom_title), stringResource(R.string.catalog_ble_custom_desc), "other/ble_custom_beacon", OtherSections.BLUETOOTH),
            FunctionDestination(Icons.Default.ElectricScooter, scooterTitle, scooterDesc, "other/scooter_hack", OtherSections.BLUETOOTH),
            FunctionDestination(Icons.Default.Bluetooth, "NRF Scanner", nrfDesc, "other/nrf_scanner", OtherSections.BLUETOOTH),
            FunctionDestination(Icons.Default.Chat, "ErikrafT Chat", chatDesc, "other/dolphy_chat_global", OtherSections.BLUETOOTH),
            FunctionDestination(Icons.Default.Keyboard, hidTitle, hidDesc, "hid", OtherSections.BLUETOOTH),
            FunctionDestination(Icons.Default.BluetoothDisabled, stringResource(R.string.catalog_bluetooth_jammer_title), stringResource(R.string.catalog_bluetooth_jammer_desc), "other/bluetooth_jammer", OtherSections.BLUETOOTH),
            FunctionDestination(Icons.Default.Bluetooth, stringResource(R.string.link_title), stringResource(R.string.catalog_link_desc), "other/bluetooth_link_switcher", OtherSections.BLUETOOTH),
        ) + plugins(OtherSections.BLUETOOTH))
        sections += OtherSections.OTHER to listOf(
            FunctionDestination(Icons.Outlined.Nfc, nfcTitle, nfcDesc, "other/nfc_tools", OtherSections.OTHER),
            FunctionDestination(Icons.Default.CreditCard, stringResource(R.string.lab_nfc_title), stringResource(R.string.lab_nfc_catalog_desc), "other/nfc_card_lab", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Security, stringResource(R.string.lab_mitm_title), stringResource(R.string.lab_mitm_catalog_desc), "other/mitm_lab", OtherSections.OTHER),
            FunctionDestination(Icons.Default.BugReport, stringResource(R.string.lab_inject_title), stringResource(R.string.lab_inject_catalog_desc), "other/web_injector", OtherSections.OTHER),
            FunctionDestination(Icons.Default.QrCodeScanner, qrTitle, qrDesc, "other/qr_tools", OtherSections.OTHER),
            FunctionDestination(Icons.Filled.WifiOff, "WI-FI Attacks", netHubDesc, "other/network_diagnostic_hub", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Cast, tvCastTitle, tvCastDesc, "other/smarttv_cast", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Router, lanTitle, lanDesc, "other/lan_scanner", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Memory, stringResource(R.string.hardware_bridge_title), stringResource(R.string.hardware_bridge_description), "other/hardware_bridge", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Archive, stringResource(R.string.vault_title), stringResource(R.string.vault_catalog_desc), "other/vault", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Speed, stringResource(R.string.signal_lab_title), stringResource(R.string.signal_lab_desc), "other/signal_lab", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Usb, stringResource(R.string.ducky_title), stringResource(R.string.ducky_desc), "other/ducky_scripts", OtherSections.OTHER),
            FunctionDestination(Icons.Default.WifiTethering, stringResource(R.string.captive_title), stringResource(R.string.captive_desc), "other/captive_portal", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Wifi, stringResource(R.string.wifi_analyzer_title), stringResource(R.string.wifi_analyzer_desc), "other/wifi_analyzer", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Bluetooth, stringResource(R.string.ble_bridge_title), stringResource(R.string.ble_bridge_desc), "other/flipper_bridge", OtherSections.OTHER),
            FunctionDestination(Icons.Default.PictureAsPdf, stringResource(R.string.pdf_tools_title), stringResource(R.string.catalog_pdf_desc), "other/pdf_tools", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Radio, stringResource(R.string.sstv_title), stringResource(R.string.sstv_desc), "other/sstv", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Code, stringResource(R.string.terminal_title), stringResource(R.string.terminal_desc), "other/terminal", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Download, stringResource(R.string.downloads_title), stringResource(R.string.downloads_desc), "other/downloads", OtherSections.OTHER),
            FunctionDestination(Icons.Default.WorkspacePremium, stringResource(R.string.cert_tools_title), stringResource(R.string.catalog_cert_desc), "other/certificate_tools", OtherSections.OTHER),
            FunctionDestination(Icons.Default.SettingsEthernet, stringResource(R.string.ethernet_std_title), stringResource(R.string.catalog_ethernet_std_desc), "other/ethernet_standards", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Cable, stringResource(R.string.ethdos_title), stringResource(R.string.catalog_ethdos_desc), "other/ethernet_dos", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Speed, stringResource(R.string.http_stress_title), stringResource(R.string.catalog_http_stress_desc), "other/http_stress", OtherSections.OTHER),
            FunctionDestination(Icons.Default.PowerSettingsNew, stringResource(R.string.smart_plug_title), stringResource(R.string.catalog_smart_plug_desc), "other/smart_plug", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Archive, "Zip Bomb", stringResource(R.string.catalog_zipbomb_desc), "other/zipbomb", OtherSections.OTHER),
            FunctionDestination(Icons.Default.BugReport, stringResource(R.string.catalog_vuln_title), stringResource(R.string.catalog_vuln_desc), "other/vulnerabilities", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Usb, stringResource(R.string.catalog_omg_title), stringResource(R.string.catalog_omg_desc), "other/omg_cable", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Nfc, stringResource(R.string.catalog_beam_title), stringResource(R.string.catalog_beam_desc), "other/android_beam", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Share, stringResource(R.string.catalog_quickshare_title), stringResource(R.string.catalog_quickshare_desc), "other/quickshare", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Code, stringResource(R.string.textlab_title), stringResource(R.string.catalog_textlab_desc), "other/text_lab", OtherSections.OTHER),
            FunctionDestination(Icons.Default.EmojiEmotions, stringResource(R.string.emoji_encoder_title), stringResource(R.string.emoji_encoder_desc), "other/emoji_encoder", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Notifications, stringResource(R.string.archive_title), stringResource(R.string.catalog_archive_desc), "other/message_archive", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Folder, stringResource(R.string.whatsapp_media_title), stringResource(R.string.whatsapp_media_catalog_desc), "other/whatsapp_media", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Warning, stringResource(R.string.advisories_title), stringResource(R.string.catalog_advisories_desc), "other/protocol_advisories", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Language, stringResource(R.string.osint_title), stringResource(R.string.catalog_osint_desc), "other/osint_console", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Security, stringResource(R.string.perm_onboarding_catalog_title), stringResource(R.string.perm_onboarding_catalog_desc), "other/permissions_onboarding", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Key, stringResource(R.string.winkey_generator_title), stringResource(R.string.winkey_generator_desc), "other/winkey_generator", OtherSections.OTHER),
            FunctionDestination(Icons.Default.VpnKey, stringResource(R.string.tor_search_title), stringResource(R.string.tor_search_desc), "other/tor_search", OtherSections.OTHER),
            FunctionDestination(Icons.Default.Language, stringResource(R.string.jailbreaks_title), stringResource(R.string.jailbreaks_catalog_desc), "other/jailbreaks", OtherSections.OTHER),
        ) + plugins(OtherSections.OTHER)

        val pluginSection = plugins(OtherSections.PLUGINS)
        if (pluginSection.isNotEmpty()) sections += OtherSections.PLUGINS to pluginSection
        bySection.keys.filter { !OtherSections.isBuiltin(it) }.sorted().forEach { section ->
            sections += section to plugins(section)
        }
        sections.filter { it.second.isNotEmpty() }
    }
}

fun openFunctionDestination(destination: FunctionDestination, navController: NavController, context: android.content.Context) {
    if (destination.route == "hid") {
        context.startActivity(Intent(context, HidKeyboardActivity::class.java))
    } else {
        navController.navigate(destination.route)
    }
}
