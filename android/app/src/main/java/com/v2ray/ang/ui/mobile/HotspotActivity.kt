package com.v2ray.ang.ui.mobile

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.MmkvManager.rememberMmkvBool
import com.v2ray.ang.handler.SoundFx
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.LocalPixelColors
import com.v2ray.ang.ui.mobile.compose.NavigationBarsSpacer
import com.v2ray.ang.ui.mobile.compose.PixelButton
import com.v2ray.ang.ui.mobile.compose.PixelCard
import com.v2ray.ang.ui.mobile.compose.PreferenceGroup
import com.v2ray.ang.ui.mobile.compose.SettingsSwitchItem
import com.v2ray.ang.ui.mobile.compose.pixelBorder
import com.v2ray.ang.ui.mobile.compose.spriteFrame
import com.v2ray.ang.util.Utils
import dev.shizzi.SessionError
import dev.shizzi.SessionService
import dev.shizzi.SessionStatusPoller
import dev.shizzi.SessionUiState
import dev.shizzi.ShizukuGate
import dev.shizzi.ShizukuState
import dev.shizzi.Traffic
import dev.shizzi.UiStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Shares the VPN over the phone's Wi-Fi hotspot, with the rights that Shizuku lends. */
class HotspotActivity : BaseComponentActivity() {

    private var shizuku by mutableStateOf<ShizukuState>(ShizukuState.NotRunning)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            // The user goes back and forth between this screen and Shizuku while setting it up.
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                SessionStatusPoller.isWatched.value = true
                try {
                    while (true) {
                        shizuku = ShizukuGate.currentState()
                        delay(1000)
                    }
                } finally {
                    SessionStatusPoller.isWatched.value = false
                }
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        val session by SessionService.liveState.collectAsStateWithLifecycle()
        HotspotScreen(
            supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,
            shizuku = shizuku,
            session = session,
            onBackClick = ::finish,
            onShizuku = { ShizukuGate.remedy(shizuku) },
            onWirelessDebugging = ::openDeveloperOptions,
            onHotspotSettings = ::openHotspotSettings,
            onGuide = { Utils.openUri(this, "https://shizuku.rikka.app/guide/setup/") },
            onToggle = ::toggle
        )
    }

    private fun toggle() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        if (SessionService.isSessionUp || SessionService.isSessionBusy || SessionService.isSessionRecovering) {
            SessionService.stop(this)
        } else {
            SessionService.start(this)
        }
    }

    private fun openDeveloperOptions() = openFirst(
        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), Intent(Settings.ACTION_SETTINGS)
    )

    private fun openHotspotSettings() = openFirst(
        Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings"),
        Intent("android.settings.TETHER_SETTINGS"),
        Intent(Settings.ACTION_WIRELESS_SETTINGS)
    )

    private fun openFirst(vararg intents: Intent) {
        intents.firstOrNull { runCatching { startActivity(it) }.isSuccess }
    }
}

@Composable
fun HotspotScreen(
    supported: Boolean,
    shizuku: ShizukuState,
    session: SessionUiState,
    onBackClick: () -> Unit,
    onShizuku: () -> Unit,
    onWirelessDebugging: () -> Unit,
    onHotspotSettings: () -> Unit,
    onGuide: () -> Unit,
    onToggle: () -> Unit
) {
    val pixel = LocalPixelColors.current
    var requireVpn by rememberMmkvBool(AppConfig.PREF_HOTSPOT_REQUIRE_VPN, true)
    var wired by rememberMmkvBool(AppConfig.PREF_HOTSPOT_WIRED, false)
    val on = session.status == UiStatus.CONNECTED
    val working = session.status == UiStatus.LOADING
    val ready = shizuku is ShizukuState.Ready

    val before = remember { mutableStateOf(on) }
    LaunchedEffect(on) {
        if (on != before.value) SoundFx.play(if (on) SoundFx.Sound.Connect else SoundFx.Sound.Disconnect)
        before.value = on
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { AppTopBar(title = stringResource(R.string.hotspot_title), onBackClick = onBackClick, isLoading = working) }
    ) { innerPadding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp)
        ) {
            PixelCard {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        // The signal bars blink while sharing.
                        val lit = !on || spriteFrame(700, 350) == 0
                        Box(
                            Modifier
                                .size(56.dp)
                                .background(if (on) pixel.mint else MaterialTheme.colorScheme.surfaceVariant)
                                .border(pixelBorder()),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_wifi_24dp),
                                contentDescription = null,
                                tint = (if (on) pixel.onAccent else MaterialTheme.colorScheme.onSurfaceVariant).copy(alpha = if (lit) 1f else 0.45f),
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(
                                    when {
                                        on -> R.string.hotspot_on
                                        session.isWaitingForShizuku -> R.string.hotspot_waiting_shizuku
                                        working -> R.string.hotspot_working
                                        else -> R.string.hotspot_off
                                    }
                                ),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                if (on) {
                                    stringResource(
                                        R.string.hotspot_traffic,
                                        session.clientCount,
                                        Traffic.format(session.traffic.down),
                                        Traffic.format(session.traffic.up)
                                    )
                                } else {
                                    stringResource(R.string.hotspot_intro)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    AnimatedVisibility(visible = on && !session.isVpnBound) {
                        Text(stringResource(R.string.hotspot_no_vpn), color = pixel.pingBad, style = MaterialTheme.typography.bodySmall)
                    }
                    AnimatedVisibility(visible = session.lastError.isNotEmpty()) {
                        Column {
                            Text(
                                stringResource(SessionError.describe(session.lastError.ifEmpty { "-" })),
                                color = pixel.pingBad,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            if (session.isHotspotPossiblyOn) {
                                Text(stringResource(R.string.hotspot_maybe_on), color = pixel.pingBad, style = MaterialTheme.typography.bodyMedium)
                            }
                            // The raw reason helps when asking for support.
                            Text(
                                session.lastError.take(300),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    if (supported) {
                        PixelButton(
                            onClick = onToggle,
                            enabled = ready || on || working,
                            color = if (on || working) pixel.pink else pixel.gold,
                            minHeight = 56.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                stringResource(if (on || working) R.string.hotspot_stop else R.string.hotspot_start),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    } else {
                        Text(stringResource(R.string.hotspot_unsupported), color = pixel.pingBad, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            if (supported) ShizukuCard(shizuku, onShizuku, onWirelessDebugging, onGuide)

            PreferenceGroup {
                SettingsSwitchItem(
                    title = stringResource(R.string.hotspot_require_vpn),
                    summary = stringResource(R.string.hotspot_require_vpn_hint),
                    checked = requireVpn,
                    enabled = !on && !working,
                    onCheckedChange = { requireVpn = it }
                )
                SettingsSwitchItem(
                    title = stringResource(R.string.hotspot_wired),
                    summary = stringResource(R.string.hotspot_wired_hint),
                    checked = wired,
                    enabled = !on && !working,
                    onCheckedChange = { wired = it }
                )
                PixelButton(
                    onClick = onHotspotSettings,
                    color = pixel.sky,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) { Text(stringResource(R.string.hotspot_name_password)) }
            }
            PixelCard {
                Text(
                    stringResource(R.string.hotspot_notes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
            NavigationBarsSpacer()
        }
    }
}

/** What Shizuku still needs, step by step; the steps fold away once it is ready. */
@Composable
private fun ShizukuCard(state: ShizukuState, onShizuku: () -> Unit, onWirelessDebugging: () -> Unit, onGuide: () -> Unit) {
    val pixel = LocalPixelColors.current
    val ready = state is ShizukuState.Ready
    @StringRes val status = when (state) {
        ShizukuState.NotInstalled -> R.string.shizuku_not_installed
        ShizukuState.NotRunning -> R.string.shizuku_not_running
        ShizukuState.PermissionRequired -> R.string.shizuku_no_permission
        is ShizukuState.Ready -> R.string.shizuku_ready
    }
    PixelCard {
        Column(
            Modifier
                .padding(12.dp)
                .animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Shizuku", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(
                    stringResource(status),
                    style = MaterialTheme.typography.bodyMedium,
                    color = pixel.onAccent,
                    modifier = Modifier
                        .background(if (ready) pixel.mint else pixel.red)
                        .padding(PaddingValues(horizontal = 8.dp, vertical = 2.dp))
                )
            }
            if (ready) return@Column
            listOf(R.string.shizuku_step_1, R.string.shizuku_step_2, R.string.shizuku_step_3, R.string.shizuku_step_4).forEachIndexed { i, step ->
                val done = when (i) {
                    0 -> state != ShizukuState.NotInstalled
                    1, 2 -> state == ShizukuState.PermissionRequired
                    else -> false
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (done) "✓" else "${i + 1}.", color = if (done) pixel.ping else pixel.accentText, style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(step), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
            }
            PixelButton(onClick = onShizuku, color = pixel.mint, modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(
                        when (state) {
                            ShizukuState.NotInstalled -> R.string.shizuku_install
                            ShizukuState.PermissionRequired -> R.string.shizuku_grant
                            else -> R.string.shizuku_open
                        }
                    )
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PixelButton(onClick = onWirelessDebugging, color = pixel.sky, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) {
                    Text(stringResource(R.string.shizuku_developer), maxLines = 1)
                }
                PixelButton(onClick = onGuide, color = pixel.sky, modifier = Modifier.weight(1f), contentPadding = PaddingValues(6.dp)) {
                    Text(stringResource(R.string.shizuku_guide), maxLines = 1)
                }
            }
        }
    }
}
