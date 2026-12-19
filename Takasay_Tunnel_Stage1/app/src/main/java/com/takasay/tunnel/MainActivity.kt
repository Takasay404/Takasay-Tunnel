package com.takasay.tunnel

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.takasay.tunnel.data.ProfileStore
import com.takasay.tunnel.model.ConfigParser
import com.takasay.tunnel.model.TunnelProfile
import com.takasay.tunnel.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TakasayTunnelTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = AmoledBlack
                ) {
                    TakasayTunnelApp()
                }
            }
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
fun TakasayTunnelApp() {
    val context = LocalContext.current
    val store = remember { ProfileStore(context) }

    var activeTab by remember { mutableStateOf(Tab.HOME) }
    var profiles by remember { mutableStateOf(store.loadProfiles()) }
    var selectedId by remember { mutableStateOf(store.loadSelectedId() ?: profiles.firstOrNull()?.id) }
    var isConnected by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var logs by remember {
        mutableStateOf(
            listOf(
                "[${timestamp()}] Takasay Tunnel Stage 1 ready.",
                "[${timestamp()}] Supported: vless://, vmess://, trojan://, ss://, JSON",
                "[${timestamp()}] Note: Core VPN engine (Xray/Sing-box) scheduled for Stage 2."
            )
        )
    }

    val selectedProfile = profiles.firstOrNull { it.id == selectedId }

    fun appendLog(message: String) {
        logs = (logs + "[${timestamp()}] $message").takeLast(120)
    }

    Scaffold(
        containerColor = AmoledBlack,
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
                            text = "v1.0.0 · Stage 1 UI",
                            color = SilverMuted,
                            fontSize = 11.sp
                        )
                    }
                }
                OutlinedButton(
                    onClick = { showImportDialog = true },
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
                containerColor = SurfaceDark,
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
                    onToggleConnect = {
                        if (selectedProfile == null) {
                            appendLog("No profile selected. Tap Import to add a config.")
                            showImportDialog = true
                        } else {
                            isConnected = !isConnected
                            if (isConnected) {
                                appendLog("UI preview CONNECTED -> ${selectedProfile.protocol.label} (${selectedProfile.server}:${selectedProfile.port})")
                            } else {
                                appendLog("Session stopped.")
                            }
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
                    onDelete = { profile ->
                        profiles = profiles.filterNot { it.id == profile.id }
                        store.saveProfiles(profiles)
                        if (selectedId == profile.id) {
                            selectedId = profiles.firstOrNull()?.id
                            store.saveSelectedId(selectedId)
                            isConnected = false
                        }
                        appendLog("Removed profile: ${profile.name}")
                    },
                    onImportClick = { showImportDialog = true }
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
            onDismiss = { showImportDialog = false },
            onImport = { raw ->
                val result = ConfigParser.parse(raw)
                result.onSuccess { profile ->
                    profiles = listOf(profile) + profiles
                    selectedId = profile.id
                    store.saveProfiles(profiles)
                    store.saveSelectedId(profile.id)
                    appendLog("Imported ${profile.protocol.label}: ${profile.name}")
                    showImportDialog = false
                }.onFailure { err ->
                    appendLog("Import error: ${err.message}")
                }
                result.exceptionOrNull()?.message
            }
        )
    }
}

@Composable
private fun HomeScreen(
    selectedProfile: TunnelProfile?,
    isConnected: Boolean,
    onToggleConnect: () -> Unit,
    onOpenProfiles: () -> Unit,
    recentLogs: List<String>
) {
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
                border = BorderStroke(1.dp, if (isConnected) PureWhite else BorderSilver)
            ) {
                Text(
                    text = if (isConnected) "PREVIEW ACTIVE" else "DISCONNECTED",
                    color = if (isConnected) AmoledBlack else SilverMuted,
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
                        width = if (isConnected) 2.dp else 1.5.dp,
                        color = if (isConnected) PureWhite else SilverMuted,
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
                        text = if (isConnected) "STOP" else "START",
                        color = if (isConnected) AmoledBlack else PureWhite,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.6.sp
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Stage 1: UI + Config Parser (VPN core in Stage 2)",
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
                            text = selectedProfile?.let { "${it.server}:${it.port}" }
                                ?: "Tap Import untuk tambah vless/vmess/trojan/ss/JSON",
                            color = SilverMuted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (selectedProfile != null) {
                        Spacer(Modifier.width(8.dp))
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
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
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
    onDelete: (TunnelProfile) -> Unit,
    onImportClick: () -> Unit
) {
    if (profiles.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Belum ada profil config", color = PureWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("Mendukung vless://, vmess://, trojan://, ss://, JSON", color = SilverMuted, fontSize = 12.sp)
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onImportClick,
                colors = ButtonDefaults.buttonColors(containerColor = PureWhite, contentColor = AmoledBlack),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Import Config")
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
                                text = "${profile.server}:${profile.port}",
                                color = SilverMuted,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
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
    onDismiss: () -> Unit,
    onImport: (String) -> String?
) {
    var text by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        title = { Text("Import Config", color = PureWhite, fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        errorMsg = null
                    },
                    placeholder = {
                        Text(
                            "Paste vless://, vmess://, trojan://, ss://, atau JSON...",
                            color = SilverSubtle,
                            fontSize = 12.sp
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PureWhite,
                        unfocusedBorderColor = BorderSilver,
                        focusedTextColor = PureWhite,
                        unfocusedTextColor = PureWhite
                    )
                )
                if (errorMsg != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(errorMsg!!, color = Color(0xFFFF8A80), fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { errorMsg = onImport(text) },
                colors = ButtonDefaults.buttonColors(containerColor = PureWhite, contentColor = AmoledBlack)
            ) {
                Text("Import")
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
