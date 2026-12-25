package com.v2ray.ang.ui.mobile

import android.net.VpnService
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.fmt.SocksFmt
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SoundFx
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.LocalPixelColors
import com.v2ray.ang.ui.mobile.compose.NavigationBarsSpacer
import com.v2ray.ang.ui.mobile.compose.PixelButton
import com.v2ray.ang.ui.mobile.compose.PixelCard
import com.v2ray.ang.ui.mobile.compose.PreferenceGroup
import com.v2ray.ang.ui.mobile.compose.SettingsEditItem
import com.v2ray.ang.ui.mobile.compose.SettingsSwitchItem
import com.v2ray.ang.ui.mobile.compose.pixelBorder
import com.v2ray.ang.util.LanAddress
import com.v2ray.ang.util.QRCodeDecoder
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom

/** One switch that opens the app's proxy to the other devices of the network, and what to type in there. */
class LanShareActivity : BaseComponentActivity() {
    data class State(
        val isOn: Boolean = false,
        /** Whether the proxy really answers on the address of the network. */
        val isOpen: Boolean = false,
        val places: List<LanAddress.Place> = emptyList(),
        val port: Int = 0,
        val user: String = "",
        val password: String = "",
    )

    private var state by mutableStateOf(State())
    private val requestVpn = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) LauncherManager.startService(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    refresh()
                    delay(2000)
                }
            }
        }
    }

    private suspend fun refresh() {
        state = withContext(Dispatchers.IO) {
            val on = MmkvManager.decodeSettingsBool(AppConfig.PREF_PROXY_SHARING, false)
            val port = SettingsManager.getSocksPort()
            val places = LanAddress.all()
            State(
                isOn = on,
                isOpen = on && answers(places.firstOrNull()?.address ?: AppConfig.LOOPBACK, port),
                places = places,
                port = port,
                user = SettingsManager.getSocksUsername().orEmpty(),
                password = SettingsManager.getSocksPassword().orEmpty(),
            )
        }
    }

    private fun answers(address: String, port: Int) =
        runCatching { Socket().use { it.connect(InetSocketAddress(address, port), 700) } }.isSuccess

    @Composable
    override fun ScreenContent() = LanShareScreen(
        state = state,
        onBackClick = ::finish,
        onToggle = ::share,
        onPort = { text ->
            text.trim().toIntOrNull()?.takeIf { it in 1024..65535 }?.let { port ->
                change { MmkvManager.encodeSettings(AppConfig.PREF_SOCKS_PORT, port.toString()) }
            }
        },
        onProtect = { on ->
            change {
                MmkvManager.encodeSettings(AppConfig.PREF_SOCKS_USERNAME, if (on) "neko" else "")
                MmkvManager.encodeSettings(AppConfig.PREF_SOCKS_PASSWORD, if (on) "%08d".format(SecureRandom().nextInt(100_000_000)) else "")
            }
        },
        onCopy = {
            Utils.setClipboard(this, it)
            toastSuccess(R.string.lan_copied)
        }
    )

    /** Everything the sharing needs is set here, so that no other setting has to be looked for. */
    private fun share(on: Boolean) {
        SoundFx.play(if (on) SoundFx.Sound.Connect else SoundFx.Sound.Disconnect)
        MmkvManager.encodeSettings(AppConfig.PREF_PROXY_SHARING, on)
        if (on) {
            MmkvManager.encodeSettings(AppConfig.PREF_ENABLE_LOCAL_PROXY, true)
            // The other devices need a port that stays.
            MmkvManager.encodeSettings(AppConfig.PREF_DYNAMIC_SOCKS_PORT, false)
        }
        state = state.copy(isOn = on, isOpen = false)
        if (on) LauncherManager.restartServiceOrStart(this, ::start) else LauncherManager.restartService(this)
    }

    private fun change(edit: () -> Unit) {
        edit()
        if (state.isOn) LauncherManager.restartService(this)
        lifecycleScope.launch { refresh() }
    }

    private fun start() {
        val intent = if (SettingsManager.isVpnMode()) VpnService.prepare(this) else null
        if (intent == null) LauncherManager.startService(this) else requestVpn.launch(intent)
    }
}

/** Another phone with this app scans this and has the shared connection as a server. */
private fun shareLink(state: LanShareActivity.State, address: String, name: String): String {
    val profile = ProfileItem.create(EConfigType.SOCKS).apply {
        remarks = name
        server = address
        serverPort = state.port.toString()
        username = state.user.ifEmpty { null }
        password = state.password.ifEmpty { null }
    }
    return EConfigType.SOCKS.protocolScheme + SocksFmt.toUri(profile)
}

@Composable
fun LanShareScreen(
    state: LanShareActivity.State,
    onBackClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onPort: (String) -> Unit,
    onProtect: (Boolean) -> Unit,
    onCopy: (String) -> Unit
) {
    val pixel = LocalPixelColors.current
    var guide by rememberSaveable { mutableStateOf(0) }
    val place = state.places.firstOrNull()

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { AppTopBar(title = stringResource(R.string.lan_title), onBackClick = onBackClick, isLoading = state.isOn && !state.isOpen) }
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
                        Box(
                            Modifier
                                .size(56.dp)
                                .background(if (state.isOpen) pixel.mint else MaterialTheme.colorScheme.surfaceVariant)
                                .border(pixelBorder()),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_share_24dp),
                                contentDescription = null,
                                tint = if (state.isOpen) pixel.onAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(if (state.isOpen) R.string.lan_on else if (state.isOn) R.string.lan_opening else R.string.lan_off),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                stringResource(if (state.isOn && !state.isOpen) R.string.lan_opening_hint else R.string.lan_intro),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    PixelButton(
                        onClick = { onToggle(!state.isOn) },
                        color = if (state.isOn) pixel.pink else pixel.gold,
                        minHeight = 56.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(if (state.isOn) R.string.lan_stop else R.string.lan_start), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }

            AnimatedVisibility(state.isOn) {
                Column {
                    PixelCard {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                stringResource(R.string.lan_type_in),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (place == null) Text(stringResource(R.string.lan_no_network), color = pixel.pingBad, style = MaterialTheme.typography.bodyMedium)
                            state.places.forEach { CopyRow("${stringResource(R.string.lan_server)} (${stringResource(wayName(it.way))})", it.address, onCopy) }
                            CopyRow(stringResource(R.string.lan_port), state.port.toString(), onCopy)
                            if (state.user.isNotEmpty() && state.password.isNotEmpty()) {
                                CopyRow(stringResource(R.string.lan_user), state.user, onCopy)
                                CopyRow(stringResource(R.string.lan_password), state.password, onCopy)
                            }
                        }
                    }
                    PixelCard {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Two in a row: with four the names do not fit on a phone.
                            GUIDES.indices.chunked(2).forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    row.forEach { i ->
                                        PixelButton(
                                            onClick = { guide = i },
                                            color = if (guide == i) pixel.gold else MaterialTheme.colorScheme.surfaceVariant,
                                            contentColor = if (guide == i) pixel.onAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        ) { Text(stringResource(GUIDES[i].first), maxLines = 1, style = MaterialTheme.typography.bodyMedium) }
                                    }
                                }
                            }
                            Text(stringResource(GUIDES[guide].second, place?.address ?: "…", state.port), style = MaterialTheme.typography.bodyMedium)
                            if (guide == 0 && place != null) {
                                val name = stringResource(R.string.lan_link_name)
                                val image = remember(state, name) { QRCodeDecoder.createQRCode(shareLink(state, place.address, name), 200)?.asImageBitmap() }
                                if (image != null) {
                                    Image(
                                        bitmap = image,
                                        contentDescription = stringResource(R.string.title_qr_code),
                                        filterQuality = FilterQuality.None,
                                        modifier = Modifier
                                            .align(Alignment.CenterHorizontally)
                                            .size(220.dp)
                                            .border(pixelBorder())
                                    )
                                }
                            }
                        }
                    }
                }
            }

            PreferenceGroup {
                SettingsSwitchItem(
                    title = stringResource(R.string.lan_protect),
                    summary = stringResource(R.string.lan_protect_hint),
                    checked = state.user.isNotEmpty() && state.password.isNotEmpty(),
                    onCheckedChange = onProtect
                )
                SettingsEditItem(
                    title = stringResource(R.string.lan_change_port),
                    value = state.port.toString(),
                    keyboardNumber = true,
                    onValueChanged = onPort
                )
            }
            PixelCard {
                Text(
                    stringResource(R.string.lan_notes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
            NavigationBarsSpacer()
        }
    }
}

private val GUIDES = listOf(
    R.string.lan_with_neko to R.string.lan_guide_neko,
    R.string.lan_with_android to R.string.lan_guide_android,
    R.string.lan_with_iphone to R.string.lan_guide_iphone,
    R.string.lan_with_windows to R.string.lan_guide_windows,
)

private fun wayName(way: LanAddress.Way) = when (way) {
    LanAddress.Way.Wifi -> R.string.lan_way_wifi
    LanAddress.Way.Hotspot -> R.string.lan_way_hotspot
    LanAddress.Way.Usb -> R.string.lan_way_usb
    LanAddress.Way.Bluetooth -> R.string.lan_way_bluetooth
    LanAddress.Way.Other -> R.string.lan_way_other
}

@Composable
private fun CopyRow(name: String, value: String, onCopy: (String) -> Unit) =
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge)
        }
        PixelButton(onClick = { onCopy(value) }, color = LocalPixelColors.current.sky) {
            Icon(painterResource(R.drawable.ic_copy), contentDescription = stringResource(R.string.logcat_copy), modifier = Modifier.size(22.dp))
        }
    }
