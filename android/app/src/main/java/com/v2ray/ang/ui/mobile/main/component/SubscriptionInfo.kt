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
import androidx.compose.ui.graphics.layer.GraphicsLayer
import com.v2ray.ang.ui.mobile.compose.LocalPictureLayer
import com.v2ray.ang.ui.mobile.compose.canBlur
import com.v2ray.ang.ui.mobile.compose.frosted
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

/**
 * Data allowance, expiry and website of the subscription whose tab is selected. See-through white with a
 * gold frame in both themes, so that it cannot be taken for one more server.
 */
@Composable
fun SubscriptionInfoPanel(info: SubscriptionSummary, /** The list that scrolls below it. */ behind: GraphicsLayer? = null, modifier: Modifier = Modifier) {
    PixelPanel(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .frosted(LocalPictureLayer.current, behind),
        // Without the blur the rows below would mix with the text.
        color = Color.White.copy(alpha = if (canBlur) 0.72f else 0.93f),
        borderColor = Gold,
        solid = true,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
    ) {
        AnimatedContent(
            targetState = info,
            transitionSpec = { (fadeIn(tween(180)) + slideInVertically { it / 4 }) togetherWith fadeOut(tween(90)) },
            label = "subscription"
        ) { shown ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DataStat(shown, Modifier.weight(1f))
                    ExpiryStat(shown, Modifier.weight(1f))
                }
                if (shown.total > 0) UsageBar(shown.usedShare)
                WebsiteRow(shown)
                if (!shown.knowsData || !shown.knowsExpiry) {
                    Text(stringResource(R.string.sub_panel_note), style = MaterialTheme.typography.bodySmall, color = Soft)
                }
            }
        }
    }
}

private val Gold = Color(0xFFFFC21A)
private val Mint = Color(0xFF2FC884)
private val Alarm = Color(0xFFB3152F)

// The panel stays light in the dark theme too, so its text has colours of its own.
private val Ink = Color(0xFF2A1830)
private val Label = Color(0xFF7A4300)
private val Soft = Color(0xFF52405E)
private val Link = Color(0xFF0B4F94)

private val SubscriptionSummary.usedShare: Float
    get() = if (total > 0) (used.toFloat() / total).coerceIn(0f, 1f) else 0f

private val SubscriptionSummary.knowsData get() = hasUsage && total >= 0
private val SubscriptionSummary.knowsExpiry get() = hasUsage && expire >= 0

@Composable
private fun DataStat(info: SubscriptionSummary, modifier: Modifier) = Stat(
    icon = R.drawable.ic_database_24dp,
    label = stringResource(R.string.sub_panel_data),
    value = if (info.knowsData) info.used.toTrafficString() else stringResource(R.string.sub_panel_unknown),
    detail = when {
        !info.knowsData -> ""
        info.total > 0 -> "/ ${info.total.toTrafficString()}"
        else -> "/ ${stringResource(R.string.sub_info_unlimited)}"
    },
    valueColor = if (info.usedShare >= 0.9f) Alarm else Ink,
    modifier = modifier
)

@Composable
private fun ExpiryStat(info: SubscriptionSummary, modifier: Modifier) {
    val now = remember(info) { System.currentTimeMillis() / 1000 }
    val daysLeft = ((info.expire - now) / 86_400).toInt()
    val date = remember(info.expire) { DateFormat.getDateInstance(DateFormat.SHORT).format(Date(info.expire * 1000)) }
    Stat(
        icon = R.drawable.ic_calendar_24dp,
        label = stringResource(R.string.sub_panel_expiry),
        value = when {
            !info.knowsExpiry -> stringResource(R.string.sub_panel_unknown)
            info.expire == 0L -> stringResource(R.string.sub_panel_no_expiry)
            info.expire <= now -> stringResource(R.string.sub_panel_expired)
            daysLeft < 1 -> stringResource(R.string.sub_panel_expires_today)
            else -> stringResource(R.string.sub_panel_days_left, daysLeft)
        },
        detail = if (info.knowsExpiry && info.expire > 0) date else "",
        valueColor = if (info.knowsExpiry && info.expire > 0 && daysLeft < 3) Alarm else Ink,
        modifier = modifier
    )
}

/** One large value with its name above and a detail below. */
@Composable
private fun Stat(@DrawableRes icon: Int, label: String, value: String, detail: String, valueColor: Color, modifier: Modifier) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(painterResource(icon), contentDescription = null, tint = Label, modifier = Modifier.size(20.dp))
            Text(label.uppercase(), style = MaterialTheme.typography.bodySmall, color = Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // "Chưa kích hoạt" has to fit in half of a narrow phone.
        Text(value, style = MaterialTheme.typography.run { if (value.length > 12) titleMedium else titleLarge }, color = valueColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A health bar made of blocks, filling up when it appears. */
@Composable
private fun UsageBar(share: Float) {
    var target by remember { mutableStateOf(0f) }
    LaunchedEffect(share) { target = share }
    val shown by animateFloatAsState(target, tween(700), label = "usage")
    val color = when {
        share >= 0.9f -> Alarm
        share >= 0.7f -> Gold
        else -> Mint
    }
    val empty = Color(0xFFE6DCEB)
    Box(
        Modifier
            .fillMaxWidth()
            .height(16.dp)
            .background(Ink)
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
private fun WebsiteRow(info: SubscriptionSummary) {
    val context = LocalContext.current
    val open = info.websiteUrl
    Row(
        modifier = if (open != null) Modifier.clickable { Utils.openUri(context, open) } else Modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(painterResource(R.drawable.ic_globe_24dp), stringResource(R.string.sub_panel_website), Modifier.size(20.dp), tint = Label)
        Text(
            info.website.ifEmpty { "—" },
            style = MaterialTheme.typography.bodyMedium,
            color = if (open != null) Link else Soft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
