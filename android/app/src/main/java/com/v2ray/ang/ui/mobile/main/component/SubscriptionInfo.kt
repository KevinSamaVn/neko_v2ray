package com.v2ray.ang.ui.mobile.main.component

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.dto.SubscriptionSummary
import com.v2ray.ang.extension.toTrafficString
import com.v2ray.ang.handler.FaviconStore
import com.v2ray.ang.ui.mobile.compose.LocalPixelColors
import com.v2ray.ang.ui.mobile.compose.PixelPanel
import com.v2ray.ang.ui.mobile.compose.PixelUnit
import com.v2ray.ang.util.Utils
import java.text.DateFormat
import java.util.Date

/** The site's own icon, or the pixel cat while there is none. */
@Composable
fun SiteIcon(host: String, tint: Color, size: Dp, modifier: Modifier = Modifier) {
    val icons by FaviconStore.icons.collectAsStateWithLifecycle()
    val icon = icons[host]
    if (icon != null) {
        Image(
            bitmap = icon,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            filterQuality = FilterQuality.Medium,
            modifier = modifier.size(size)
        )
    } else {
        Icon(painterResource(R.drawable.ic_stat_proxy), contentDescription = null, tint = tint, modifier = modifier.size(size))
    }
}

/** Data allowance, expiry and website of the subscription whose tab is selected. */
@Composable
fun SubscriptionInfoPanel(info: SubscriptionSummary, modifier: Modifier = Modifier) {
    PixelPanel(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
    ) {
        AnimatedContent(
            targetState = info,
            transitionSpec = { (fadeIn(tween(180)) + slideInVertically { it / 4 }) togetherWith fadeOut(tween(90)) },
            label = "subscription"
        ) { shown ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DataRow(shown)
                ExpiryRow(shown)
                WebsiteRow(shown)
            }
        }
    }
}

@Composable
private fun DataRow(info: SubscriptionSummary) {
    val pixel = LocalPixelColors.current
    val share = if (info.total > 0) (info.used.toFloat() / info.total).coerceIn(0f, 1f) else 0f
    InfoRow(
        icon = R.drawable.ic_database_24dp,
        label = stringResource(R.string.sub_panel_data),
        value = when {
            !info.hasUsage -> stringResource(R.string.sub_panel_unknown)
            info.total > 0 -> "${info.used.toTrafficString()} / ${info.total.toTrafficString()}"
            else -> "${info.used.toTrafficString()} / ${stringResource(R.string.sub_info_unlimited)}"
        },
        valueColor = if (info.total > 0 && share >= 0.9f) pixel.pingBad else MaterialTheme.colorScheme.onSurface
    )
    if (info.total > 0) UsageBar(share)
}

/** A health bar made of blocks, filling up when it appears. */
@Composable
private fun UsageBar(share: Float) {
    val pixel = LocalPixelColors.current
    var target by remember { mutableStateOf(0f) }
    LaunchedEffect(share) { target = share }
    val shown by animateFloatAsState(target, tween(700), label = "usage")
    val color = when {
        share >= 0.9f -> pixel.red
        share >= 0.7f -> pixel.gold
        else -> pixel.mint
    }
    val empty = MaterialTheme.colorScheme.surfaceVariant
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 28.dp)
            .height(12.dp)
            .background(pixel.ink)
            .padding(PixelUnit)
            .drawBehind {
                val gap = 2.dp.toPx()
                val count = 20
                val w = (size.width - gap * (count - 1)) / count
                val full = shown * count
                repeat(count) { i ->
                    // Any use at all lights the first block.
                    val lit = i < full && (i + 0.5f < full || i == 0)
                    drawRect(if (lit) color else empty, Offset(i * (w + gap), 0f), Size(w, size.height))
                }
            }
    )
}

@Composable
private fun ExpiryRow(info: SubscriptionSummary) {
    val pixel = LocalPixelColors.current
    val now = remember(info) { System.currentTimeMillis() / 1000 }
    val daysLeft = (info.expire - now) / 86_400
    val date = remember(info.expire) { DateFormat.getDateInstance(DateFormat.SHORT).format(Date(info.expire * 1000)) }
    InfoRow(
        icon = R.drawable.ic_calendar_24dp,
        label = stringResource(R.string.sub_panel_expiry),
        value = when {
            !info.hasUsage -> stringResource(R.string.sub_panel_unknown)
            info.expire <= 0 -> stringResource(R.string.sub_panel_no_expiry)
            info.expire <= now -> stringResource(R.string.sub_panel_expired, date)
            daysLeft < 1 -> stringResource(R.string.sub_panel_expires_today, date)
            else -> stringResource(R.string.sub_panel_days_left, date, daysLeft.toInt())
        },
        valueColor = if (info.expire > 0 && daysLeft < 3) pixel.pingBad else MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun WebsiteRow(info: SubscriptionSummary) {
    val context = LocalContext.current
    InfoRow(
        icon = R.drawable.ic_globe_24dp,
        label = stringResource(R.string.sub_panel_website),
        value = info.website.ifEmpty { stringResource(R.string.sub_panel_unknown) },
        valueColor = if (info.websiteUrl != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
        onClick = info.websiteUrl?.let { url -> { Utils.openUri(context, url) } }
    )
}

@Composable
private fun InfoRow(@DrawableRes icon: Int, label: String, value: String, valueColor: Color, onClick: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}
