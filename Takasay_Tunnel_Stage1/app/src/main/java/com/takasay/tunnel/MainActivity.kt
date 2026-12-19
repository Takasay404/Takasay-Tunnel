package com.takasay.tunnel

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.takasay.tunnel.data.ConfigFileManager
import com.takasay.tunnel.data.ProfileStore
import com.takasay.tunnel.model.ConfigParser
import com.takasay.tunnel.model.SshMode
import com.takasay.tunnel.model.TunnelProfile
import com.takasay.tunnel.model.TunnelProtocol
import com.takasay.tunnel.net.SshTunnelClient
import com.takasay.tunnel.vpn.TakasayVpnService
import com.takasay.tunnel.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val incomingUriState = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

private enum class Tab(val label: String) {
    HOME("Home"),
    PROFILES("Profiles"),
    LOGS("Logs")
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
    var isConnected by remember { mutableStateOf(false) }
    var isConnecting by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var dialogInitialTab by remember { mutableStateOf(0) }
    var pendingExportProfile by remember { mutableStateOf<TunnelProfile?>(null) }
    var logs by remember {
        mutableStateOf(
            listOf(
                "[${timestamp()}] Takasay Tunnel Stage 3B ready.",
                "[${timestamp()}] Engine: SSH + Payload -> SOCKS5 (127.0.0.1:${SshTunnelClient.SOCKS_PORT}) -> tun0",
                "[${timestamp()}] Mendukung paste JSON SSH (host, port, user, pass, proxy, payload)"
            )
        )
    }

    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun appendLog(message: String) {
        mainHandler.post {
            logs = (logs + "[${timestamp()}] $message").takeLast(180)
        }
    }

    var pendingProfile by remember { mutableStateOf<TunnelProfile?>(null) }

    fun startVpnService() {
        val vpnIntent = Intent(context, TakasayVpnService::class.java).apply {
            action = TakasayVpnService.ACTION_START
            putExtra(TakasayVpnService.EXTRA_SOCKS_PORT, SshTunnelClient.SOCKS_PORT)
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
                        stopVpnService()
                    }
                }
            }
        )
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Notification is optional for VPN operation */ }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val profile = pendingProfile
        pendingProfile = null
        if (result.resultCode == Activity.RESULT_OK && profile != null) {
            isConnecting = true
            sshClient.connect(profile)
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
                    Toast.makeText(context, "Config diekspor: ${ConfigFileManager.suggestedFileName(profile)}", Toast.LENGTH_SHORT).show()
                }
                .onFailure { err ->
                    val msg = err.message ?: "Gagal menyimpan file."
                    appendLog("Export error: $msg")
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
        }
    }

    fun openImportDialog(initialTab: Int = 0) {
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
            sshClient.connect(profile)
        }
    }

    DisposableEffect(Unit) {
        TakasayVpnService.onLogListener = { msg -> appendLog(msg) }
        TakasayVpnService.onStoppedListener = {
            mainHandler.post {
                if (isConnected || isConnecting) {
                    sshClient.disconnect()
                    isConnecting = false
                    isConnected = false
                    appendLog("Session stopped from notification.")
                }
            }
        }
        onDispose {
            TakasayVpnService.onLogListener = null
            TakasayVpnService.onStoppedListener = null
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

    Box(modifier = Modifier.fillMaxSize().background(AmoledBlack)) {
        Image(
            painter = painterResource(id = R.drawable.app_bg),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Scaffold(
            containerColor = Color.Transparent,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ButterflyEmblem(modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "TAKASAY TUNNEL",
                            color = PureWhite,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.6.sp
                        )
                        Text(
                            text = "v1.3.3 · Stage 3B Full VPN",
                            color = SilverMuted,
                            fontSize = 11.sp
                        )
                    }
                }
                OutlinedButton(
                    onClick = { openImportDialog(0) },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, BorderSilver),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PureWhite)
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Import", fontSize = 12.sp)
                }
            }
        },
        bottomBar = {
            NavigationBar(
                containerColor = Color(0xE60B0B0B),
                tonalElevation = 0.dp
            ) {
                NavigationBarItem(
                    selected = activeTab == Tab.HOME,
                    onClick = { activeTab = Tab.HOME },
                    icon = { Icon(Icons.Outlined.Home, contentDescription = "Home") },
                    label = { Text("Home") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = AmoledBlack,
                        selectedTextColor = PureWhite,
                        indicatorColor = PureWhite,
                        unselectedIconColor = SilverMuted,
                        unselectedTextColor = SilverMuted
                    )
                )
                NavigationBarItem(
                    selected = activeTab == Tab.PROFILES,
                    onClick = { activeTab = Tab.PROFILES },
                    icon = { Icon(Icons.Outlined.ListAlt, contentDescription = "Profiles") },
                    label = { Text("Profiles") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = AmoledBlack,
                        selectedTextColor = PureWhite,
                        indicatorColor = PureWhite,
                        unselectedIconColor = SilverMuted,
                        unselectedTextColor = SilverMuted
                    )
                )
                NavigationBarItem(
                    selected = activeTab == Tab.LOGS,
                    onClick = { activeTab = Tab.LOGS },
                    icon = { Icon(Icons.Outlined.Terminal, contentDescription = "Logs") },
                    label = { Text("Logs") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = AmoledBlack,
                        selectedTextColor = PureWhite,
                        indicatorColor = PureWhite,
                        unselectedIconColor = SilverMuted,
                        unselectedTextColor = SilverMuted
                    )
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp)
        ) {
            when (activeTab) {
                Tab.HOME -> HomeScreen(
                    selectedProfile = selectedProfile,
                    isConnected = isConnected,
                    isConnecting = isConnecting,
                    onToggleConnect = {
                        if (selectedProfile == null) {
                            appendLog("No profile selected. Tap Import to add a config.")
                            showImportDialog = true
                        } else if (isConnected || isConnecting) {
                            stopVpnService()
                            sshClient.disconnect()
                            isConnecting = false
                            isConnected = false
                            appendLog("Session stopped.")
                        } else if (selectedProfile.protocol == TunnelProtocol.SSH) {
                            connectWithVpnPermission(selectedProfile)
                        } else {
                            isConnected = true
                            appendLog("UI preview active for ${selectedProfile.protocol.label} (${selectedProfile.server}:${selectedProfile.port}). sing-box core planned for Stage 4.")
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
                    onExport = { profile -> launchExportFile(profile) },
                    onDelete = { profile ->
                        profiles = profiles.filterNot { it.id == profile.id }
                        store.saveProfiles(profiles)
                        if (selectedId == profile.id) {
                            stopVpnService()
                            sshClient.disconnect()
                            selectedId = profiles.firstOrNull()?.id
                            store.saveSelectedId(selectedId)
                            isConnected = false
                            isConnecting = false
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

    if (showImportDialog) {
        ImportConfigDialog(
            initialMode = dialogInitialTab,
            onDismiss = { showImportDialog = false },
            onPickFile = { launchImportFile() },
            onImportRaw = { raw ->
                val result = ConfigParser.parse(raw)
                result.onSuccess { profile ->
                    saveAndSelect(profile)
                    showImportDialog = false
                }.onFailure { err ->
                    appendLog("Import error: ${err.message}")
                }
                result.exceptionOrNull()?.message
            },
            onCreateManualSsh = { profile ->
                saveAndSelect(profile)
                showImportDialog = false
            }
        )
    }
    }
}

@Composable
private fun HomeScreen(
    selectedProfile: TunnelProfile?,
    isConnected: Boolean,
    isConnecting: Boolean,
    onToggleConnect: () -> Unit,
    onOpenProfiles: () -> Unit,
    recentLogs: List<String>
) {
    val badgeText = when {
        isConnecting -> "CONNECTING..."
        isConnected && selectedProfile?.protocol == TunnelProtocol.SSH -> "VPN ACTIVE · SOCKS5 ${SshTunnelClient.SOCKS_PORT}"
        isConnected -> "CONNECTED"
        else -> "DISCONNECTED"
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (isConnected) PureWhite else SurfaceCard,
                border = BorderStroke(1.dp, if (isConnected || isConnecting) PureWhite else BorderSilver)
            ) {
                Text(
                    text = badgeText,
                    color = if (isConnected) AmoledBlack else if (isConnecting) PureWhite else SilverMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
            Spacer(Modifier.height(34.dp))

            Box(
                modifier = Modifier
                    .size(168.dp)
                    .clip(CircleShape)
                    .background(if (isConnected) PureWhite else SurfaceCard)
                    .border(
                        width = if (isConnected || isConnecting) 2.dp else 1.5.dp,
                        color = if (isConnected || isConnecting) PureWhite else SilverMuted,
                        shape = CircleShape
                    )
                    .clickable(onClick = onToggleConnect),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Outlined.PowerSettingsNew,
                        contentDescription = "Connect",
                        tint = if (isConnected) AmoledBlack else PureWhite,
                        modifier = Modifier.size(46.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (isConnected || isConnecting) "STOP" else "START",
                        color = if (isConnected) AmoledBlack else PureWhite,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.6.sp
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Stage 3B: SSH + Payload + hev-socks5-tunnel VPN",
                color = SilverSubtle,
                fontSize = 11.sp
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenProfiles),
                shape = RoundedCornerShape(14.dp),
                color = SurfaceCard,
                border = BorderStroke(1.dp, BorderSilver)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ACTIVE PROFILE",
                            color = SilverMuted,
                            fontSize = 10.sp,
                            letterSpacing = 1.1.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = selectedProfile?.name ?: "Belum ada config dipilih",
                            color = PureWhite,
                            fontSize = 14.sp,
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
                            } ?: "Tap Import untuk tambah SSH atau V2Ray config",
                            color = SilverMuted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (selectedProfile != null) {
                        Spacer(Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = AmoledBlack,
                                border = BorderStroke(1.dp, BorderSilver)
                            ) {
                                Text(
                                    text = selectedProfile.protocol.label,
                                    color = PureWhite,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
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
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = SurfaceDark,
                border = BorderStroke(1.dp, BorderSilver)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "RECENT LOGS",
                        color = SilverMuted,
                        fontSize = 10.sp,
                        letterSpacing = 1.1.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    recentLogs.forEach { line ->
                        Text(
                            text = line,
                            color = SilverMuted,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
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
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onCreateClick,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = PureWhite, contentColor = AmoledBlack),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Buat Config", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = onImportFileClick,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, BorderSilver),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = PureWhite)
            ) {
                Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Impor File", fontSize = 12.sp)
            }
        }

        if (profiles.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Belum ada profil config", color = PureWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text("Buat manual SSH atau impor file .tks / .json", color = SilverMuted, fontSize = 12.sp)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                items(profiles, key = { it.id }) { profile ->
                val isSelected = profile.id == selectedId
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(profile) },
                    shape = RoundedCornerShape(12.dp),
                    color = SurfaceCard,
                    border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) PureWhite else BorderSilver)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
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
                                            if (isSelected) PureWhite else AmoledBlack,
                                            RoundedCornerShape(4.dp)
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
                                            .border(1.dp, BorderSilver, RoundedCornerShape(4.dp))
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
}

@Composable
private fun LogsScreen(
    logs: List<String>,
    onClear: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("SESSION LOGS", color = SilverMuted, fontSize = 11.sp, letterSpacing = 1.2.sp)
            TextButton(onClick = onClear) {
                Text("Clear", color = PureWhite, fontSize = 12.sp)
            }
        }
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(bottom = 12.dp),
            shape = RoundedCornerShape(12.dp),
            color = SurfaceDark,
            border = BorderStroke(1.dp, BorderSilver)
        ) {
            LazyColumn(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(logs) { line ->
                    Text(
                        text = line,
                        color = SilverMuted,
                        fontSize = 11.sp,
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
    onDismiss: () -> Unit,
    onPickFile: () -> Unit,
    onImportRaw: (String) -> String?,
    onCreateManualSsh: (TunnelProfile) -> Unit
) {
    var mode by remember(initialMode) { mutableStateOf(initialMode) }
    var rawText by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("443") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var sni by remember { mutableStateOf("") }
    var proxy by remember { mutableStateOf("") }
    var payload by remember { mutableStateOf("") }
    var sshMode by remember { mutableStateOf(SshMode.DIRECT_SNI) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = PureWhite,
        unfocusedBorderColor = BorderSilver,
        focusedTextColor = PureWhite,
        unfocusedTextColor = PureWhite
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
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
                                "host:port@user:pass, ssh://, vless://, vmess://, trojan://, ss://, atau JSON...",
                                color = SilverSubtle,
                                fontSize = 12.sp
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp),
                        colors = fieldColors
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onPickFile,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, BorderSilver),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = PureWhite)
                    ) {
                        Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pilih File (.tks / .json)", fontSize = 12.sp)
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
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nama Profil") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = fieldColors)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(value = host, onValueChange = { host = it; errorMsg = null }, label = { Text("Host / Server") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = fieldColors)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(value = port, onValueChange = { port = it }, label = { Text("Port (443 / 80 / 22)") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = fieldColors)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(value = username, onValueChange = { username = it; errorMsg = null }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = fieldColors)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        colors = fieldColors
                    )
                    if (sshMode == SshMode.DIRECT_SNI || sshMode == SshMode.PROXY_SNI) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(value = sni, onValueChange = { sni = it }, label = { Text("SNI (kosong = pakai host)") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = fieldColors)
                    }
                    if (sshMode == SshMode.PROXY || sshMode == SshMode.PROXY_SNI) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(value = proxy, onValueChange = { proxy = it }, label = { Text("Proxy host:port") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = fieldColors)
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(value = payload, onValueChange = { payload = it }, label = { Text("Payload ([crlf], [host], [split])") }, modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp), colors = fieldColors)
                    }
                }
                if (errorMsg != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(errorMsg!!, color = Color(0xFFFF8A80), fontSize = 12.sp)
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
                                    useTls = sshMode == SshMode.DIRECT_SNI || sshMode == SshMode.PROXY_SNI,
                                    sshMode = sshMode
                                )
                            )
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = PureWhite, contentColor = AmoledBlack)
            ) {
                Text("Simpan")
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
