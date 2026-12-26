package com.v2ray.ang.ui.mobile.main.component

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.NekoAccount
import com.v2ray.ang.ui.mobile.compose.AppDivider
import com.v2ray.ang.ui.mobile.compose.LocalPixelColors
import com.v2ray.ang.ui.mobile.compose.NekoAvatar
import com.v2ray.ang.ui.mobile.compose.PixelPanel
import com.v2ray.ang.ui.mobile.compose.bouncy
import com.v2ray.ang.ui.mobile.compose.pixelBorder
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import com.v2ray.ang.ui.mobile.tour.TourSpot
import com.v2ray.ang.ui.mobile.tour.tourSpot

enum class MainDestination(@DrawableRes val iconRes: Int, @StringRes val labelRes: Int) {
    Account(R.drawable.ic_account_24dp, R.string.account_title),
    ChangeAddress(R.drawable.ic_link_24dp, R.string.change_address_title),
    Subscriptions(R.drawable.ic_subscriptions_24dp, R.string.title_sub_setting),
    PerAppProxy(R.drawable.ic_per_apps_24dp, R.string.per_app_proxy_settings),
    Routing(R.drawable.ic_routing_24dp, R.string.routing_settings_title),
    LanShare(R.drawable.ic_share_24dp, R.string.lan_title),
    Hotspot(R.drawable.ic_wifi_24dp, R.string.hotspot_title),
    UserAssets(R.drawable.ic_file_24dp, R.string.title_user_asset_setting),
    Settings(R.drawable.ic_settings_24dp, R.string.title_settings),
    Logcat(R.drawable.ic_logcat_24dp, R.string.title_logcat),
    BackupRestore(R.drawable.ic_restore_24dp, R.string.title_configuration_backup_restore),
    About(R.drawable.ic_about_24dp, R.string.title_about),
    Website(R.drawable.ic_globe_24dp, R.string.title_neko_website)
}

internal val primaryDrawerItems = listOf(
    MainDestination.Account,
    MainDestination.Subscriptions,
    MainDestination.ChangeAddress,
    MainDestination.PerAppProxy,
    MainDestination.Routing,
    MainDestination.LanShare,
    MainDestination.Hotspot,
    MainDestination.UserAssets,
    MainDestination.Settings
)

internal val drawerItems = primaryDrawerItems + listOf(
    MainDestination.Logcat,
    MainDestination.BackupRestore,
    MainDestination.About,
    MainDestination.Website
)

@Composable
fun MainDrawerContent(drawerState: DrawerState, onNavigate: (MainDestination) -> Unit) {
    val drawerScrollState = rememberScrollState()

    val pixel = LocalPixelColors.current
    val isOpen = drawerState.targetValue == DrawerValue.Open
    val account by NekoAccount.state.collectAsStateWithLifecycle()
    val logo by animateFloatAsState(if (isOpen) 1f else 0f, bouncy(), label = "logo")
    ModalDrawerSheet(
        drawerState = drawerState,
        modifier = Modifier
            .fillMaxWidth(0.8f)
            .widthIn(max = 340.dp),
        drawerShape = RectangleShape,
        drawerContainerColor = pixel.page
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(drawerScrollState)
                .verticalScrollbar(drawerScrollState)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PixelPanel(
                modifier = Modifier.fillMaxWidth(),
                solid = true,
                contentPadding = PaddingValues(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.neko_logo),
                        contentDescription = null,
                        modifier = Modifier
                            .graphicsLayer {
                                val s = 0.6f + 0.4f * logo
                                scaleX = s
                                scaleY = s
                                rotationZ = (1f - logo) * -12f
                            }
                            .size(84.dp)
                            .border(pixelBorder())
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.app_name).uppercase(),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            drawerItems.forEachIndexed { index, item ->
                val spot = when (item) {
                    MainDestination.Subscriptions -> TourSpot.Subscriptions
                    MainDestination.ChangeAddress -> TourSpot.Address
                    MainDestination.Settings -> TourSpot.Settings
                    MainDestination.Website -> TourSpot.Website
                    else -> null
                }
                if (index == primaryDrawerItems.size) AppDivider(Modifier.padding(vertical = 4.dp))
                // The entries slide in one after the other while the drawer opens.
                val shown by animateFloatAsState(
                    targetValue = if (isOpen) 1f else 0f,
                    animationSpec = tween(if (isOpen) 260 else 120, if (isOpen) 40 + index * 28 else 0),
                    label = "entry"
                )
                PixelPanel(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (spot != null) Modifier.tourSpot(spot) else Modifier)
                        .graphicsLayer {
                            translationX = (shown - 1f) * 48.dp.toPx()
                            alpha = shown
                        },
                    solid = true,
                    onClick = { onNavigate(item) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (item == MainDestination.Account && account != null) NekoAvatar(account?.avatar, 32.dp) else Box(
                            Modifier
                                .size(32.dp)
                                .background(if (index < primaryDrawerItems.size) pixel.gold else pixel.sky),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painterResource(item.iconRes),
                                contentDescription = null,
                                tint = pixel.onAccent,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Text(
                            text = account?.name.takeIf { item == MainDestination.Account } ?: stringResource(item.labelRes),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}
