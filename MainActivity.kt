package com.takasay.tunnel

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.compose.material.icons.outlined.WifiTethering
import com.takasay.tunnel.net.LocalHttpProxyServer
import androidx.compose.material3.Switch
import androidx.compose.material.icons.outlined.Edit
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Spring
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.ListAlt
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.takasay.tunnel.data.ConfigFileManager
import com.takasay.tunnel.data.ProfileStore
import com.takasay.tunnel.model.ConfigParser
import com.takasay.tunnel.model.SshMode
import com.takasay.tunnel.model.TunnelProfile
import com.takasay.tunnel.model.TunnelProtocol
import com.takasay.tunnel.net.CoreEngineManager
import com.takasay.tunnel.net.SshTunnelClient
import com.takasay.tunnel.ui.theme.*
import com.takasay.tunnel.vpn.TakasayVpnService
import hev.htproxy.TProxyService
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val incomingUriState = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!isTaskRoot && intent?.action == Intent.ACTION_VIEW && (intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) == 0) {
            val standalone = Intent(intent).apply {
                setClass(this@MainActivity, MainActivity::class.java)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            startActivity(standalone)
            finish()
            return
        }
        enableEdgeToEdge()
        incomingUriState.value = extractConfigUri(intent)
        setContent {
            TakasayTunnelTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = AmoledBlack
                ) {
                    TakasayTunnelApp(
                        incomingConfigUri = incomingUriState.value,
                        onIncomingUriConsumed = { incomingUriState.value = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingUriState.value = extractConfigUri(intent)
    }

    private fun extractConfigUri(intent: Intent?): Uri? {
        return when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            else -> null
        }
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Outlined.Home),
    PROFILES("Profiles", Icons.Outlined.ListAlt),
    LOGS("Logs", Icons.Outlined.Terminal)
}

private fun timestamp(): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

@Composable
fun TakasayTunnelApp(
    incomingConfigUri: Uri? = null,
    onIncomingUriConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val store = remember { ProfileStore(context) }

    var activeTab by remember { mutableStateOf(Tab.HOME) }
    var profiles by remember { mutableStateOf(store.loadProfiles()) }
    var selectedId by remember { mutableStateOf(store.loadSelectedId() ?: profiles.firstOrNull()?.id) }
    var isConnected by remember { mutableStateOf(TakasayVpnService.isRunning) }
    var isConnecting by remember { mutableStateOf(false) }
    var islandExpanded by remember { mutableStateOf(false) }
    var trafficStats by remember { mutableStateOf(VpnTrafficStats()) }
    var showImportDialog by remember { mutableStateOf(false) }
    var dialogInitialTab by remember { mutableStateOf(0) }
    var editingProfile by remember { mutableStateOf<TunnelProfile?>(null) }
    var hotspotEnabled by remember { mutableStateOf(store.loadHotspotEnabled()) }
    var rootHotspotEnabled by remember { mutableStateOf(store.loadRootHotspotEnabled()) }
    var httpProxyPort by remember { mutableStateOf(store.loadHttpProxyPort()) }
    var customDns by remember { mutableStateOf(store.loadCustomDns()) }
    var showNetworkDialog by remember { mutableStateOf(false) }
    var pendingExportProfile by remember { mutableStateOf<TunnelProfile?>(null) }
    var pendingProfile by remember { mutableStateOf<TunnelProfile?>(null) }
    var logs by remember {
        mutableStateOf(
            listOf(
                "[${timestamp()}] Takasay X v1.6.1 ready.",
                "[${timestamp()}] Engine: SSH + Payload -> SOCKS5 (127.0.0.1:${SshTunnelClient.SOCKS_PORT}) -> tun0",
                "[${timestamp()}] Mendukung file .tks, paste JSON SSH, dan Dynamic Island VPN."
            )
        )
    }

    LaunchedEffect(Unit) {
        if (TakasayVpnService.isRunning && !isConnected) {
            isConnected = true
            isConnecting = false
        }
    }

    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun appendLog(message: String) {
        mainHandler.post {
            logs = (logs + "[${timestamp()}] $message").takeLast(180)
        }
    }

    fun startVpnService() {
        val vpnIntent = Intent(context, TakasayVpnService::class.java).apply {
            action = TakasayVpnService.ACTION_START
            putExtra(TakasayVpnService.EXTRA_SOCKS_PORT, SshTunnelClient.SOCKS_PORT)
            putExtra(TakasayVpnService.EXTRA_DNS_SERVER, customDns)
            putExtra(TakasayVpnService.EXTRA_ROOT_HOTSPOT, rootHotspotEnabled)
        }
        ContextCompat.startForegroundService(context, vpnIntent)
    }

    fun stopVpnService() {
        if (!TakasayVpnService.isRunning) return
        val vpnIntent = Intent(context, TakasayVpnService::class.java).apply {
            action = TakasayVpnService.ACTION_STOP
        }
        context.startService(vpnIntent)
    }

    val sshClient = remember {
        SshTunnelClient(
            onLog = { msg -> appendLog(msg) },
            onStateChanged = { connected ->
                mainHandler.post {
                    isConnecting = false
                    isConnected = connected
                    if (connected) {
                        startVpnService()
                    } else {
                        islandExpanded = false
                        trafficStats = VpnTrafficStats()
                        stopVpnService()
                    }
                }
            }
        )
    }

    // Live traffic & duration poller for Dynamic Island
    LaunchedEffect(isConnected) {
        if (!isConnected) {
            trafficStats = VpnTrafficStats()
            return@LaunchedEffect
        }
        var lastTx = -1L
        var lastRx = -1L
        var elapsed = 0L
        while (isConnected) {
            val rawStats = runCatching { TProxyService.TProxyGetStats() }.getOrNull()
            if (rawStats != null && rawStats.size >= 4) {
                val txTotal = rawStats[1].coerceAtLeast(0L)
                val rxTotal = rawStats[3].coerceAtLeast(0L)
                val txBps = if (lastTx >= 0L) (txTotal - lastTx).coerceAtLeast(0L) else 0L
                val rxBps = if (lastRx >= 0L) (rxTotal - lastRx).coerceAtLeast(0L) else 0L
                lastTx = txTotal
                lastRx = rxTotal
                trafficStats = VpnTrafficStats(
                    rxBps = rxBps,
                    txBps = txBps,
                    rxTotal = rxTotal,
                    txTotal = txTotal,
                    elapsedSec = elapsed
                )
            } else {
                trafficStats = trafficStats.copy(elapsedSec = elapsed)
            }
            elapsed += 1L
            delay(1000L)
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Notification optional */ }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val profile = pendingProfile
        pendingProfile = null
        if (result.resultCode == Activity.RESULT_OK && profile != null) {
            isConnecting = true
            sshClient.connect(profile, hotspotEnabled, httpProxyPort)
        } else {
            appendLog("Izin VPN ditolak.")
        }
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            ConfigFileManager.importFromUri(context, uri)
                .onSuccess { profile ->
                    profiles = listOf(profile) + profiles
                    selectedId = profile.id
                    store.saveProfiles(profiles)
                    store.saveSelectedId(profile.id)
                    val extra = if (profile.protocol == TunnelProtocol.SSH) " [${profile.sshMode.label}]" else ""
                    appendLog("Imported file ${profile.protocol.label}$extra: ${profile.name}")
                    Toast.makeText(context, "Config diimpor: ${profile.name}", Toast.LENGTH_SHORT).show()
                    showImportDialog = false
                }
                .onFailure { err ->
                    val msg = err.message ?: "Gagal membaca file."
                    appendLog("Import file error: $msg")
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
        }
    }

    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val profile = pendingExportProfile
        pendingExportProfile = null
        if (uri != null && profile != null) {
            ConfigFileManager.exportToUri(context, uri, profile)
                .onSuccess {
                    appendLog("Exported config: ${profile.name} (.${ConfigFileManager.FILE_EXTENSION})")
                    Toast.makeText(
                        context,
                        "Config diekspor: ${ConfigFileManager.suggestedFileName(profile)}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                .onFailure { err ->
                    val msg = err.message ?: "Gagal menyimpan file."
                    appendLog("Export error: $msg")
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
        }
    }

    fun openImportDialog(initialTab: Int = 0) {
        editingProfile = null
        dialogInitialTab = initialTab
        showImportDialog = true
    }

    fun launchImportFile() {
        importFileLauncher.launch(arrayOf("*/*"))
    }

    fun launchExportFile(profile: TunnelProfile) {
        pendingExportProfile = profile
        exportFileLauncher.launch(ConfigFileManager.suggestedFileName(profile))
    }

    LaunchedEffect(incomingConfigUri) {
        val uri = incomingConfigUri ?: return@LaunchedEffect
        ConfigFileManager.importFromUri(context, uri)
            .onSuccess { profile ->
                profiles = listOf(profile) + profiles
                selectedId = profile.id
                store.saveProfiles(profiles)
                store.saveSelectedId(profile.id)
                val extra = if (profile.protocol == TunnelProtocol.SSH) " [${profile.sshMode.label}]" else ""
                appendLog("Auto-imported ${profile.protocol.label}$extra: ${profile.name}")
                Toast.makeText(context, "Config diimpor: ${profile.name}", Toast.LENGTH_SHORT).show()
                activeTab = Tab.HOME
            }
            .onFailure { err ->
                val msg = err.message ?: "File bukan config Takasay yang valid."
                appendLog("Auto-import gagal: $msg")
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
        onIncomingUriConsumed()
    }

    fun connectWithVpnPermission(profile: TunnelProfile) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        val prepareIntent = VpnService.prepare(context)
        if (prepareIntent != null) {
            pendingProfile = profile
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            isConnecting = true
            sshClient.connect(profile, hotspotEnabled, httpProxyPort)
        }
    }

    fun disconnectAll() {
        stopVpnService()
        sshClient.disconnect()
        isConnecting = false
        isConnected = false
        islandExpanded = false
        trafficStats = VpnTrafficStats()
        appendLog("Session stopped.")
    }

    DisposableEffect(Unit) {
        TakasayVpnService.onLogListener = { msg -> appendLog(msg) }
        TakasayVpnService.onStoppedListener = {
            mainHandler.post {
                if (isConnected || isConnecting) {
                    sshClient.disconnect()
                    isConnecting = false
                    isConnected = false
                    islandExpanded = false
                    trafficStats = VpnTrafficStats()
                    appendLog("Session stopped from notification.")
                }
            }
        }
        onDispose {
            TakasayVpnService.onLogListener = null
            TakasayVpnService.onStoppedListener = null
        }
    }

    // Request "Allow running in background" automatically on first app launch
    LaunchedEffect(Unit) {
        val prefs = context.getSharedPreferences("takasay_x_prefs", android.content.Context.MODE_PRIVATE)
        if (!prefs.getBoolean("asked_bg_opt_once", false)) {
            prefs.edit().putBoolean("asked_bg_opt_once", true).apply()
            val pm = context.getSystemService(PowerManager::class.java)
            val alreadyIgnored = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
            if (!alreadyIgnored) {
                val reqIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
                runCatching { context.startActivity(reqIntent) }.onFailure {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                }
            }
        }
    }

    val selectedProfile = profiles.firstOrNull { it.id == selectedId }

    fun saveAndSelect(profile: TunnelProfile) {
        profiles = listOf(profile) + profiles
        selectedId = profile.id
        store.saveProfiles(profiles)
        store.saveSelectedId(profile.id)
        val extra = if (profile.protocol == TunnelProtocol.SSH) " [${profile.sshMode.label}]" else ""
        appendLog("Added ${profile.protocol.label}$extra: ${profile.name}")
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AmoledBlack)
    ) {
        // Pure solid AMOLED black (#000000) for minimal overhead

        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Dynamic Island removed per v1.5.0

                    // Liquid Glass Top Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlass(shape = RoundedCornerShape(22.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .liquidGlass(shape = CircleShape, elevated = true),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(painter = painterResource(id = R.mipmap.ic_launcher_foreground), contentDescription = "Takasay X", contentScale = ContentScale.Fit, modifier = Modifier.size(26.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "TAKASAY X",
                                    color = PureWhite,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.6.sp
                                )
                                Text(
                                    text = "v1.6.1",
                                    color = SilverMuted,
                                    fontSize = 10.sp
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .liquidGlassPill()
                                .clickable { showNetworkDialog = true }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.WifiTethering,
                                contentDescription = "Hotspot & DNS",
                                tint = PureWhite,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                if (hotspotEnabled || rootHotspotEnabled) "Hotspot" else "DNS",
                                color = PureWhite,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(Modifier.width(6.dp))

                        Row(
                            modifier = Modifier
                                .liquidGlassPill()
                                .clickable { openImportDialog(0) }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, tint = PureWhite, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Import", color = PureWhite, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            },
            bottomBar = {
                // Floating Liquid Glass Bottom Navigation Pill
                OpticalGlassDraggableNav(
                    activeTab = activeTab,
                    onSelectTab = { activeTab = it }
                )
            }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp)
            ) {
                when (activeTab) {
                    Tab.HOME -> HomeScreen(
                        selectedProfile = selectedProfile,
                        isConnected = isConnected,
                        isConnecting = isConnecting,
                        stats = trafficStats,
                        onToggleConnect = {
                            if (selectedProfile == null) {
                                appendLog("No profile selected. Tap Import to add a config.")
                                openImportDialog(0)
                            } else if (isConnected || isConnecting) {
                                disconnectAll()
                            } else if (selectedProfile.protocol == TunnelProtocol.SSH) {
                                connectWithVpnPermission(selectedProfile)
                            } else if (CoreEngineManager.isNativeEngineAvailable(selectedProfile.protocol)) {
                                connectWithVpnPermission(selectedProfile)
                            } else {
                                appendLog(CoreEngineManager.missingCoreMessage(selectedProfile))
                            }
                        },
                        onOpenProfiles = { activeTab = Tab.PROFILES },
                        recentLogs = logs.takeLast(4)
                    )

                    Tab.PROFILES -> ProfilesScreen(
                        profiles = profiles,
                        selectedId = selectedId,
                        onSelect = { profile ->
                            selectedId = profile.id
                            store.saveSelectedId(profile.id)
                            appendLog("Selected profile: ${profile.name} (${profile.protocol.label})")
                        },
                        onEdit = { profile ->
                            editingProfile = profile
                            dialogInitialTab = 1
                            showImportDialog = true
                        },
                        onExport = { profile -> launchExportFile(profile) },
                        onDelete = { profile ->
                            profiles = profiles.filterNot { it.id == profile.id }
                            store.saveProfiles(profiles)
                            if (selectedId == profile.id) {
                                disconnectAll()
                                selectedId = profiles.firstOrNull()?.id
                                store.saveSelectedId(selectedId)
                            }
                            appendLog("Removed profile: ${profile.name}")
                        },
                        onCreateClick = { openImportDialog(1) },
                        onImportFileClick = { launchImportFile() }
                    )

                    Tab.LOGS -> LogsScreen(
                        logs = logs,
                        onClear = { logs = listOf("[${timestamp()}] Logs cleared.") }
                    )
                }
            }
        }

        if (showNetworkDialog) {
            NetworkSettingsDialog(
                hotspotEnabled = hotspotEnabled,
                rootHotspotEnabled = rootHotspotEnabled,
                httpProxyPort = httpProxyPort,
                customDns = customDns,
                onDismiss = { showNetworkDialog = false },
                onSave = { newHotspot, newRootHotspot, newHttpPort, newDns ->
                    hotspotEnabled = newHotspot
                    rootHotspotEnabled = newRootHotspot
                    httpProxyPort = newHttpPort
                    customDns = newDns
                    store.saveHotspotEnabled(newHotspot)
                    store.saveRootHotspotEnabled(newRootHotspot)
                    store.saveHttpProxyPort(newHttpPort)
                    store.saveCustomDns(newDns)
                    appendLog(
                        "Pengaturan disimpan -> RootHotspot=${if (newRootHotspot) "ON" else "OFF"}, " +
                            "ProxyHotspot=${if (newHotspot) "ON (:$newHttpPort)" else "OFF"}, " +
                            "DNS=${newDns.ifBlank { "Default" }}"
                    )
                    Toast.makeText(
                        context,
                        "Disimpan! Reconnect VPN jika sedang aktif.",
                        Toast.LENGTH_SHORT
                    ).show()
                    showNetworkDialog = false
                }
            )
        }

        if (showImportDialog) {
            ImportConfigDialog(
                initialMode = dialogInitialTab,
                editingProfile = editingProfile,
                onDismiss = {
                    showImportDialog = false
                    editingProfile = null
                },
                onPickFile = { launchImportFile() },
                onImportRaw = { raw ->
                    val result = ConfigParser.parse(raw)
                    result.onSuccess { profile ->
                        saveAndSelect(profile)
                        showImportDialog = false
                        editingProfile = null
                    }.onFailure { err ->
                        appendLog("Import error: ${err.message}")
                    }
                    result.exceptionOrNull()?.message
                },
                onCreateManualSsh = { profile ->
                    val existing = editingProfile
                    if (existing != null) {
                        val updated = profile.copy(id = existing.id)
                        profiles = profiles.map { if (it.id == existing.id) updated else it }
                        selectedId = updated.id
                        store.saveProfiles(profiles)
                        store.saveSelectedId(updated.id)
                        appendLog("Profil diperbarui: ${updated.name} (UDP=${if (updated.udpEnabled) ":${updated.udpgwPort}" else "OFF"})")
                        Toast.makeText(context, "Profil disimpan: ${updated.name}", Toast.LENGTH_SHORT).show()
                    } else {
                        saveAndSelect(profile)
                    }
                    showImportDialog = false
                    editingProfile = null
                }
            )
        }

        FlyingButterflyOverlay(visible = isConnected)
    }
}

@Composable
private fun HomeScreen(
    selectedProfile: TunnelProfile?,
    isConnected: Boolean,
    isConnecting: Boolean,
    stats: VpnTrafficStats,
    onToggleConnect: () -> Unit,
    onOpenProfiles: () -> Unit,
    recentLogs: List<String>
) {
    val badgeText = when {
        isConnecting -> "CONNECTING..."
        isConnected && selectedProfile?.protocol == TunnelProtocol.SSH -> "VPN ACTIVE · ${formatDuration(stats.elapsedSec)}"
        isConnected -> "CONNECTED"
        else -> "DISCONNECTED"
    }

    val haloTransition = rememberInfiniteTransition(label = "orb_halo")
    val haloAlpha by haloTransition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.72f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_halo_alpha"
    )

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Liquid Glass Status Pill
            Row(
                modifier = Modifier
                    .liquidGlass(shape = RoundedCornerShape(999.dp), elevated = isConnected || isConnecting)
                    .padding(horizontal = 16.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(
                            color = when {
                                isConnected -> ConnectedMint
                                isConnecting -> ConnectingAmber
                                else -> SilverSubtle
                            },
                            shape = CircleShape
                        )
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = badgeText,
                    color = if (isConnected || isConnecting) PureWhite else SilverMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp
                )
            }

            Spacer(Modifier.height(26.dp))

            // Liquid Glass Connect Orb with Halo
            Box(
                modifier = Modifier.size(196.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isConnected || isConnecting) {
                    Box(
                        modifier = Modifier
                            .size(196.dp)
                            .alpha(haloAlpha)
                            .clip(CircleShape)
                            .border(
                                width = 1.5.dp,
                                color = if (isConnected) ConnectedMint else ConnectingAmber,
                                shape = CircleShape
                            )
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        if (isConnected) Color(0x284ADE80) else Color(0x28FBBF24),
                                        Color.Transparent
                                    )
                                )
                            )
                    )
                }

                Box(
                    modifier = Modifier
                        .size(168.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF0A0A0A))
                        .border(
                            width = if (isConnected) 2.2.dp else 1.5.dp,
                            brush = Brush.linearGradient(
                                if (isConnected) listOf(PureWhite, Color(0xFFC0C0C0), PureWhite)
                                else listOf(GlassBorderTop, GlassBorderMid, GlassBorderBottom)
                            ),
                            shape = CircleShape
                        )
                        .clickable(onClick = onToggleConnect),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Image(
                            painter = painterResource(id = R.mipmap.ic_launcher_foreground),
                            contentDescription = "Takasay Logo",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(102.dp)
                        )
                        Text(
                            text = if (isConnected || isConnecting) "STOP" else "START",
                            color = PureWhite,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.8.sp
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = if (isConnected) {
                    "↓ ${formatSpeed(stats.rxBps)}  ·  ↑ ${formatSpeed(stats.txBps)}"
                } else {
                    "SSH · Payload · hev-socks5-tunnel"
                },
                color = if (isConnected) PureWhite else SilverMuted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )

        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Active Profile Liquid Glass Card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(shape = RoundedCornerShape(22.dp))
                    .clickable(onClick = onOpenProfiles)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ACTIVE PROFILE",
                        color = SilverSubtle,
                        fontSize = 10.sp,
                        letterSpacing = 1.2.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = selectedProfile?.name ?: "Belum ada config dipilih",
                        color = PureWhite,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = selectedProfile?.let {
                            if (it.protocol == TunnelProtocol.SSH && it.username.isNotBlank())
                                "${it.username}@${it.server}:${it.port}"
                            else
                                "${it.server}:${it.port}"
                        } ?: "Tap Import untuk tambah SSH atau file .tks",
                        color = SilverMuted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (selectedProfile != null) {
                    Spacer(Modifier.width(10.dp))
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            modifier = Modifier
                                .liquidGlass(shape = RoundedCornerShape(8.dp), elevated = true)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = selectedProfile.protocol.label,
                                color = PureWhite,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (selectedProfile.protocol == TunnelProtocol.SSH) {
                            Text(
                                text = selectedProfile.sshMode.label,
                                color = SilverMuted,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            }

            // Recent Logs Liquid Glass Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlass(shape = RoundedCornerShape(20.dp))
                    .padding(14.dp)
            ) {
                Text(
                    text = "RECENT LOGS",
                    color = SilverSubtle,
                    fontSize = 10.sp,
                    letterSpacing = 1.2.sp
                )
                Spacer(Modifier.height(6.dp))
                recentLogs.forEach { line ->
                    Text(
                        text = colorizeLogLine(line),
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfilesScreen(
    profiles: List<TunnelProfile>,
    selectedId: String?,
    onSelect: (TunnelProfile) -> Unit,
    onEdit: (TunnelProfile) -> Unit,
    onExport: (TunnelProfile) -> Unit,
    onDelete: (TunnelProfile) -> Unit,
    onCreateClick: () -> Unit,
    onImportFileClick: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .liquidGlass(shape = RoundedCornerShape(14.dp), elevated = true)
                    .clickable(onClick = onCreateClick)
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, tint = PureWhite, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Buat Config", color = PureWhite, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .liquidGlass(shape = RoundedCornerShape(14.dp))
                    .clickable(onClick = onImportFileClick)
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = PureWhite, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Impor File", color = PureWhite, fontSize = 12.sp)
            }
        }

        if (profiles.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    modifier = Modifier
                        .liquidGlass(shape = RoundedCornerShape(22.dp))
                        .padding(horizontal = 24.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Belum ada profil config", color = PureWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text("Buat manual SSH atau impor file .tks / .json", color = SilverMuted, fontSize = 12.sp)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                items(profiles, key = { it.id }) { profile ->
                    val isSelected = profile.id == selectedId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlass(
                                shape = RoundedCornerShape(18.dp),
                                elevated = isSelected,
                                borderWidth = if (isSelected) 1.5.dp else 1.dp
                            )
                            .clickable { onSelect(profile) }
                            .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = profile.protocol.label,
                                    color = if (isSelected) AmoledBlack else PureWhite,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .background(
                                            if (isSelected) PureWhite else Color(0x28FFFFFF),
                                            RoundedCornerShape(6.dp)
                                        )
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                                if (profile.protocol == TunnelProtocol.SSH) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = profile.sshMode.label,
                                        color = SilverMuted,
                                        fontSize = 10.sp,
                                        modifier = Modifier
                                            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(6.dp))
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = profile.name,
                                    color = PureWhite,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (profile.protocol == TunnelProtocol.SSH && profile.username.isNotBlank())
                                    "${profile.username}@${profile.server}:${profile.port}"
                                else
                                    "${profile.server}:${profile.port}",
                                color = SilverMuted,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        IconButton(onClick = { onEdit(profile) }) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = "Edit Config / Payload",
                                tint = PureWhite
                            )
                        }
                        IconButton(onClick = { onExport(profile) }) {
                            Icon(
                                imageVector = Icons.Outlined.FileDownload,
                                contentDescription = "Ekspor Config",
                                tint = PureWhite
                            )
                        }
                        IconButton(onClick = { onDelete(profile) }) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Delete",
                                tint = SilverMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun colorizeLogLine(line: String): AnnotatedString {
    val lower = line.lowercase()
    val isError = lower.contains("error") || lower.contains("gagal") || lower.contains("failed") ||
        lower.contains("exception") || lower.contains("timeout") || lower.contains("refused")
    val isSuccess = lower.contains("authenticated") || lower.contains("aktif") || lower.contains("ready") ||
        lower.contains("berhasil") || lower.contains("handshake ok") || lower.contains("disimpan") ||
        lower.contains("connected")
    val isWarn = lower.contains("warn") || lower.contains("berhenti") || lower.contains("stopped") ||
        lower.contains("ditutup") || lower.contains("tidak")

    val bodyColor = when {
        isError -> Color(0xFFFF7B72)     // Coral red (errors)
        isSuccess -> Color(0xFF56D4DD)   // Cyan (OK / active)
        isWarn -> Color(0xFFE3B341)      // Amber (warnings / stopped)
        else -> Color(0xFFC9D1D9)        // Crisp code gray
    }

    return buildAnnotatedString {
        val tsEnd = line.indexOf(']')
        val restStart = if (line.startsWith("[") && tsEnd in 1..12) {
            withStyle(SpanStyle(color = Color(0xFF6E7681))) {
                append(line.substring(0, tsEnd + 1))
            }
            tsEnd + 1
        } else 0

        val rest = line.substring(restStart)
        val tagRegex = Regex("\\[[^\\]]+\\]|\\b(SSH|VPN|DNS|SOCKS5|UDPGW|TLS|SNI|Proxy|Hotspot|tun0|mapdns|hev-socks5-tunnel)\\b|\\b\\d{1,3}(?:\\.\\d{1,3}){3}(?::\\d+)?\\b|:\\d+")
        var cursor = 0
        for (m in tagRegex.findAll(rest)) {
            if (m.range.first > cursor) {
                withStyle(SpanStyle(color = bodyColor)) {
                    append(rest.substring(cursor, m.range.first))
                }
            }
            val token = m.value
            val tokenColor = when {
                token.startsWith("[") -> Color(0xFFD2A8FF) // Purple tags
                token[0].isDigit() || token.startsWith(":") -> Color(0xFFFFA657) // Orange IP/ports
                else -> Color(0xFF79C0FF) // Sky blue protocol keywords
            }
            withStyle(SpanStyle(color = tokenColor, fontWeight = FontWeight.Medium)) {
                append(token)
            }
            cursor = m.range.last + 1
        }
        if (cursor < rest.length) {
            withStyle(SpanStyle(color = bodyColor)) {
                append(rest.substring(cursor))
            }
        }
    }
}

@Composable
private fun LogsScreen(
    logs: List<String>,
    onClear: () -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) {
            listState.animateScrollToItem(logs.lastIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("SESSION LOGS", color = SilverMuted, fontSize = 11.sp, letterSpacing = 1.2.sp)
            Box(
                modifier = Modifier
                    .liquidGlassPill()
                    .clickable(onClick = onClear)
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
                Text("Clear", color = PureWhite, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(bottom = 8.dp)
                .liquidGlass(shape = RoundedCornerShape(20.dp))
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(logs) { line ->
                    Text(
                        text = colorizeLogLine(line),
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportConfigDialog(
    initialMode: Int = 0,
    editingProfile: TunnelProfile? = null,
    onDismiss: () -> Unit,
    onPickFile: () -> Unit,
    onImportRaw: (String) -> String?,
    onCreateManualSsh: (TunnelProfile) -> Unit
) {
    var mode by remember(initialMode) { mutableStateOf(initialMode) }
    var rawText by remember { mutableStateOf("") }
    var name by remember(editingProfile) { mutableStateOf(editingProfile?.name ?: "") }
    var host by remember(editingProfile) { mutableStateOf(editingProfile?.server ?: "") }
    var port by remember(editingProfile) { mutableStateOf(editingProfile?.port?.toString() ?: "443") }
    var username by remember(editingProfile) { mutableStateOf(editingProfile?.username ?: "") }
    var password by remember(editingProfile) { mutableStateOf(editingProfile?.password ?: "") }
    var sni by remember(editingProfile) { mutableStateOf(editingProfile?.sni ?: "") }
    var proxy by remember(editingProfile) { mutableStateOf(editingProfile?.proxy ?: "") }
    var payload by remember(editingProfile) { mutableStateOf(editingProfile?.payload ?: "") }
    var sshMode by remember(editingProfile) { mutableStateOf(editingProfile?.sshMode ?: SshMode.DIRECT_SNI) }
    var wsPath by remember(editingProfile) { mutableStateOf(editingProfile?.wsPath ?: "/") }
    var udpEnabled by remember(editingProfile) { mutableStateOf(editingProfile?.udpEnabled ?: true) }
    var udpgwPort by remember(editingProfile) { mutableStateOf(editingProfile?.udpgwPort?.toString() ?: "7300") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = PureWhite,
        unfocusedBorderColor = Color(0x38FFFFFF),
        focusedTextColor = PureWhite,
        unfocusedTextColor = PureWhite,
        focusedContainerColor = Color(0x14FFFFFF),
        unfocusedContainerColor = Color(0x0DFFFFFF)
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GlassModalBg,
        shape = RoundedCornerShape(26.dp),
        title = {
            Column {
                Text("Tambah Config", color = PureWhite, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mode == 0,
                        onClick = { mode = 0; errorMsg = null },
                        label = { Text("Paste URI / JSON", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = mode == 1,
                        onClick = { mode = 1; errorMsg = null },
                        label = { Text("Manual SSH", fontSize = 11.sp) }
                    )
                }
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (mode == 0) {
                    OutlinedTextField(
                        value = rawText,
                        onValueChange = { rawText = it; errorMsg = null },
                        placeholder = {
                            Text(
                                "host:port@user:pass, ssh://, vless://, vmess://, trojan://, ss://, hy2://, wg://, udp://, dnstt://, psiphon://, .ovpn, atau JSON...",
                                color = SilverSubtle,
                                fontSize = 12.sp
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = fieldColors
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlass(shape = RoundedCornerShape(12.dp))
                            .clickable(onClick = onPickFile)
                            .padding(vertical = 11.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = PureWhite, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pilih File (.tks / .json)", color = PureWhite, fontSize = 12.sp)
                    }
                } else {
                    Text("Mode Koneksi", color = SilverMuted, fontSize = 11.sp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SshMode.entries.forEach { m ->
                            FilterChip(
                                selected = sshMode == m,
                                onClick = { sshMode = m },
                                label = { Text(m.label, fontSize = 10.sp) }
                            )
                        }
                    }
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nama Profil") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(), colors = fieldColors)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(value = host, onValueChange = { host = it; errorMsg = null }, label = { Text("Host / Server") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(), colors = fieldColors)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(value = port, onValueChange = { port = it }, label = { Text("Port (443 / 80 / 22)") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(), colors = fieldColors)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(value = username, onValueChange = { username = it; errorMsg = null }, label = { Text("Username") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(), colors = fieldColors)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                        colors = fieldColors
                    )
                    if (sshMode == SshMode.DIRECT_SNI || sshMode == SshMode.PROXY_SNI || sshMode == SshMode.WSS) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(value = sni, onValueChange = { sni = it }, label = { Text("SNI (kosong = pakai host)") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(), colors = fieldColors)
                    }
                    if (sshMode == SshMode.WS || sshMode == SshMode.WSS) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(value = wsPath, onValueChange = { wsPath = it }, label = { Text("WebSocket Path (default /)") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(), colors = fieldColors)
                    }
                    if (sshMode == SshMode.PROXY || sshMode == SshMode.PROXY_SNI) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(value = proxy, onValueChange = { proxy = it }, label = { Text("Proxy host:port") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(), colors = fieldColors)
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(value = payload, onValueChange = { payload = it }, label = { Text("Payload ([crlf], [host], [split])") }, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp), colors = fieldColors)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("UDP Gaming (BadVPN UDPGW)", color = PureWhite, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Text("Aktifkan untuk MLBB / FF / PUBG", color = SilverMuted, fontSize = 10.sp)
                        }
                        Switch(checked = udpEnabled, onCheckedChange = { udpEnabled = it })
                    }
                    if (udpEnabled) {
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(
                            value = udpgwPort,
                            onValueChange = { udpgwPort = it.filter { ch -> ch.isDigit() } },
                            label = { Text("UDPGW Port (default 7300)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            colors = fieldColors
                        )
                    }
                }
                if (errorMsg != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(errorMsg!!, color = DangerSoft, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (mode == 0) {
                        errorMsg = onImportRaw(rawText)
                    } else {
                        val h = host.trim()
                        val u = username.trim()
                        val p = port.trim().toIntOrNull() ?: 443
                        if (h.isEmpty() || u.isEmpty()) {
                            errorMsg = "Host dan Username wajib diisi."
                        } else {
                            onCreateManualSsh(
                                TunnelProfile(
                                    name = name.trim().ifBlank { "$h:$p" },
                                    protocol = TunnelProtocol.SSH,
                                    server = h,
                                    port = p,
                                    rawConfig = "$h:$p@$u:$password",
                                    username = u,
                                    password = password,
                                    sni = sni.trim(),
                                    proxy = proxy.trim(),
                                    payload = payload.trim(),
                                    useTls = sshMode == SshMode.DIRECT_SNI || sshMode == SshMode.PROXY_SNI || sshMode == SshMode.WSS,
                                    sshMode = sshMode,
                                    udpEnabled = udpEnabled,
                                    udpgwPort = udpgwPort.toIntOrNull()?.coerceIn(1, 65535) ?: 7300,
                                    wsPath = wsPath.trim().ifBlank { "/" }
                                )
                            )
                        }
                    }
                },
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = PureWhite, contentColor = AmoledBlack)
            ) {
                Text("Simpan", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", color = SilverMuted)
            }
        }
    )
}

@Composable
private fun ButterflyEmblem(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val leftWing = Path().apply {
            moveTo(w * 0.5f, h * 0.52f)
            cubicTo(w * 0.12f, h * 0.08f, w * 0.02f, h * 0.45f, w * 0.44f, h * 0.62f)
            cubicTo(w * 0.18f, h * 0.72f, w * 0.25f, h * 0.94f, w * 0.5f, h * 0.68f)
        }
        val rightWing = Path().apply {
            moveTo(w * 0.5f, h * 0.52f)
            cubicTo(w * 0.88f, h * 0.08f, w * 0.98f, h * 0.45f, w * 0.56f, h * 0.62f)
            cubicTo(w * 0.82f, h * 0.72f, w * 0.75f, h * 0.94f, w * 0.5f, h * 0.68f)
        }
        drawPath(leftWing, color = PureWhite, style = Stroke(width = w * 0.06f, cap = StrokeCap.Round))
        drawPath(rightWing, color = PureWhite, style = Stroke(width = w * 0.06f, cap = StrokeCap.Round))
    }
}

@Composable
private fun OpticalGlassDraggableNav(
    activeTab: Tab,
    onSelectTab: (Tab) -> Unit
) {
    val tabs = Tab.entries
    val density = LocalDensity.current
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf(tabs.indexOf(activeTab).toFloat()) }

    val targetIndex = if (isDragging) dragFraction else tabs.indexOf(activeTab).toFloat()
    val animatedIndex by animateFloatAsState(
        targetValue = targetIndex,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = if (isDragging) Spring.StiffnessHigh else Spring.StiffnessMediumLow
        ),
        label = "nav_lens_index"
    )
    val lensScaleX by animateFloatAsState(
        targetValue = if (isDragging) 1.07f else 1.0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "nav_lens_scale_x"
    )
    val lensScaleY by animateFloatAsState(
        targetValue = if (isDragging) 0.93f else 1.0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "nav_lens_scale_y"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 22.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .liquidGlass(shape = RoundedCornerShape(999.dp), elevated = true, borderWidth = 1.2.dp)
                .padding(5.dp)
        ) {
            val slotWidth = maxWidth / tabs.size
            val slotWidthPx = with(density) { slotWidth.toPx() }
            val maxIndex = (tabs.size - 1).toFloat()

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .pointerInput(tabs.size, slotWidthPx) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                isDragging = true
                                val frac = (offset.x / slotWidthPx - 0.5f).coerceIn(0f, maxIndex)
                                dragFraction = frac
                                onSelectTab(tabs[frac.roundToInt().coerceIn(0, tabs.lastIndex)])
                            },
                            onDragEnd = {
                                val snapped = dragFraction.roundToInt().coerceIn(0, tabs.lastIndex)
                                onSelectTab(tabs[snapped])
                                isDragging = false
                            },
                            onDragCancel = {
                                isDragging = false
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                val delta = dragAmount / slotWidthPx
                                val next = (dragFraction + delta).coerceIn(0f, maxIndex)
                                dragFraction = next
                                onSelectTab(tabs[next.roundToInt().coerceIn(0, tabs.lastIndex)])
                            }
                        )
                    }
            ) {
                // Sliding clear optical meniscus glass droplet lens
                Box(
                    modifier = Modifier
                        .offset { IntOffset((animatedIndex * slotWidthPx).roundToInt(), 0) }
                        .width(slotWidth)
                        .fillMaxHeight()
                        .graphicsLayer {
                            scaleX = lensScaleX
                            scaleY = lensScaleY
                        }
                        .liquidGlassPill()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    tabs.forEach { tab ->
                        val selected = activeTab == tab
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onSelectTab(tab) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = if (selected) PureWhite else SilverMuted,
                                modifier = Modifier.size(19.dp)
                            )
                            Text(
                                text = tab.label,
                                color = if (selected) PureWhite else SilverMuted,
                                fontSize = 10.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NetworkSettingsDialog(
    hotspotEnabled: Boolean,
    rootHotspotEnabled: Boolean,
    httpProxyPort: Int,
    customDns: String,
    onDismiss: () -> Unit,
    onSave: (Boolean, Boolean, Int, String) -> Unit
) {
    var hsEnabled by remember { mutableStateOf(hotspotEnabled) }
    var rootHsEnabled by remember { mutableStateOf(rootHotspotEnabled) }
    var portText by remember { mutableStateOf(httpProxyPort.toString()) }
    var dnsText by remember { mutableStateOf(customDns) }
    val detectedIps = remember { LocalHttpProxyServer.getHotspotIps() }
    val ipDisplay = detectedIps.firstOrNull() ?: "192.168.43.1"

    val dnsPresets = listOf(
        "Default" to "",
        "1.1.1.1" to "1.1.1.1",
        "8.8.8.8" to "8.8.8.8",
        "9.9.9.9" to "9.9.9.9",
        "AdGuard" to "94.140.14.14"
    )

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Color(0x88FFFFFF),
        unfocusedBorderColor = Color(0x33FFFFFF),
        focusedTextColor = PureWhite,
        unfocusedTextColor = PureWhite,
        focusedLabelColor = SilverMuted,
        unfocusedLabelColor = SilverSubtle,
        cursorColor = PureWhite
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF0A0D12),
        title = {
            Text(
                "Hotspot VPN & DNS",
                color = PureWhite,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Hotspot VPN Otomatis (Root)", color = PureWhite, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "Magisk / KernelSU / APatch — langsung connect tanpa setting proxy",
                            color = Color(0xFF9CE6FF),
                            fontSize = 10.sp
                        )
                    }
                    Switch(checked = rootHsEnabled, onCheckedChange = { rootHsEnabled = it })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Bagikan VPN via Proxy (Non-Root)", color = PureWhite, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "Fallback via Proxy HTTP & SOCKS5 manual",
                            color = SilverMuted,
                            fontSize = 10.sp
                        )
                    }
                    Switch(checked = hsEnabled, onCheckedChange = { hsEnabled = it })
                }

                if (hsEnabled) {
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("HTTP Proxy Port (default 8080)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                        colors = fieldColors
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlass(shape = RoundedCornerShape(14.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            "Cara pakai di HP teman (tersambung Hotspot):",
                            color = Color(0xFF9CE6FF),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Wi-Fi → Proxy Manual → Host: $ipDisplay • Port: ${portText.ifBlank { "8080" }}",
                            color = PureWhite,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(
                            "SOCKS5: $ipDisplay:${SshTunnelClient.SOCKS_PORT}",
                            color = SilverMuted,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
                Text("Custom DNS", color = PureWhite, fontSize = 13.sp, fontWeight = FontWeight.Medium)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    dnsPresets.take(3).forEach { (label, ip) ->
                        val active = dnsText.trim() == ip
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (active) Color(0x3338F2A2) else Color(0x14FFFFFF))
                                .border(
                                    1.dp,
                                    if (active) Color(0xFF38F2A2) else Color(0x28FFFFFF),
                                    RoundedCornerShape(999.dp)
                                )
                                .clickable { dnsText = ip }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, color = PureWhite, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    dnsPresets.drop(3).forEach { (label, ip) ->
                        val active = dnsText.trim() == ip
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (active) Color(0x3338F2A2) else Color(0x14FFFFFF))
                                .border(
                                    1.dp,
                                    if (active) Color(0xFF38F2A2) else Color(0x28FFFFFF),
                                    RoundedCornerShape(999.dp)
                                )
                                .clickable { dnsText = ip }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, color = PureWhite, fontSize = 10.5.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                OutlinedTextField(
                    value = dnsText,
                    onValueChange = { dnsText = it.trim() },
                    label = { Text("IP DNS Custom (kosong = default)") },
                    placeholder = { Text("Contoh: 1.1.1.1") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = fieldColors
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", color = SilverMuted)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val safePort = portText.toIntOrNull()?.coerceIn(1024, 65535) ?: 8080
                    onSave(hsEnabled, rootHsEnabled, safePort, dnsText.trim())
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF38F2A2),
                    contentColor = Color.Black
                )
            ) {
                Text("Simpan", fontWeight = FontWeight.SemiBold)
            }
        }
    )
}


@Composable
private fun FlyingButterflyOverlay(visible: Boolean) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(600)),
        exit = fadeOut(tween(500))
    ) {
        val transition = rememberInfiniteTransition(label = "butterfly_orbit")
        val progress by transition.animateFloat(
            initialValue = 0f,
            targetValue = (Math.PI * 2.0).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 12000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "orbit_angle"
        )
        val flapPhase by transition.animateFloat(
            initialValue = 0f,
            targetValue = (Math.PI * 2.0).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 360, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "wing_flap"
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val cy = h / 2f
            val rx = (w * 0.42f).coerceAtLeast(80f)
            val ry = (h * 0.38f).coerceAtLeast(120f)

            fun pointAt(theta: Float): Offset {
                val x = cx + rx * sin(theta)
                val y = cy - ry * cos(theta) + 18f * sin(theta * 2f)
                return Offset(x, y)
            }

            // Soft glowing dust trail behind the butterfly
            for (i in 1..6) {
                val p = pointAt(progress - i * 0.08f)
                val alpha = (0.34f - i * 0.05f).coerceAtLeast(0.03f)
                drawCircle(
                    color = PureWhite.copy(alpha = alpha),
                    radius = (4.8f - i * 0.55f).coerceAtLeast(1.4f),
                    center = p
                )
            }

            val pos = pointAt(progress)
            val next = pointAt(progress + 0.03f)
            val headingDeg = Math.toDegrees(atan2((next.y - pos.y).toDouble(), (next.x - pos.x).toDouble())).toFloat() + 90f
            val flapScale = 0.25f + 0.75f * kotlin.math.abs(sin(flapPhase))

            withTransform({
                translate(left = pos.x, top = pos.y)
                rotate(degrees = headingDeg, pivot = Offset.Zero)
            }) {
                // Soft ambient halo
                drawCircle(
                    color = PureWhite.copy(alpha = 0.14f),
                    radius = 28f,
                    center = Offset.Zero
                )

                // Left & right wings with flapping horizontal scale
                withTransform({ scale(scaleX = flapScale, scaleY = 1f, pivot = Offset.Zero) }) {
                    val leftUpper = Path().apply {
                        moveTo(0f, -2f)
                        cubicTo(-14f, -20f, -30f, -10f, -24f, 4f)
                        cubicTo(-18f, 12f, -6f, 6f, 0f, 3f)
                        close()
                    }
                    val leftLower = Path().apply {
                        moveTo(0f, 4f)
                        cubicTo(-12f, 8f, -22f, 20f, -10f, 22f)
                        cubicTo(-4f, 22f, -2f, 14f, 0f, 10f)
                        close()
                    }
                    val rightUpper = Path().apply {
                        moveTo(0f, -2f)
                        cubicTo(14f, -20f, 30f, -10f, 24f, 4f)
                        cubicTo(18f, 12f, 6f, 6f, 0f, 3f)
                        close()
                    }
                    val rightLower = Path().apply {
                        moveTo(0f, 4f)
                        cubicTo(12f, 8f, 22f, 20f, 10f, 22f)
                        cubicTo(4f, 22f, 2f, 14f, 0f, 10f)
                        close()
                    }
                    drawPath(leftUpper, color = PureWhite.copy(alpha = 0.94f))
                    drawPath(leftLower, color = PureWhite.copy(alpha = 0.80f))
                    drawPath(rightUpper, color = PureWhite.copy(alpha = 0.94f))
                    drawPath(rightLower, color = PureWhite.copy(alpha = 0.80f))
                }

                // Body & antennae
                drawLine(
                    color = PureWhite,
                    start = Offset(0f, -10f),
                    end = Offset(0f, 12f),
                    strokeWidth = 2.6f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = PureWhite.copy(alpha = 0.9f),
                    start = Offset(0f, -9f),
                    end = Offset(-6f, -17f),
                    strokeWidth = 1.4f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = PureWhite.copy(alpha = 0.9f),
                    start = Offset(0f, -9f),
                    end = Offset(6f, -17f),
                    strokeWidth = 1.4f,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}
