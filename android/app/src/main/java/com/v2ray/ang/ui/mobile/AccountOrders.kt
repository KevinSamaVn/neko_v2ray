package com.v2ray.ang.ui.mobile

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.dto.OrderAlert
import com.v2ray.ang.dto.OrderKey
import com.v2ray.ang.dto.OrderRenewal
import com.v2ray.ang.dto.PortalOrder
import com.v2ray.ang.extension.toTrafficString
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.ui.mobile.compose.LocalPixelColors
import com.v2ray.ang.ui.mobile.compose.PixelButton
import com.v2ray.ang.ui.mobile.compose.PixelCard
import com.v2ray.ang.ui.mobile.compose.PixelPanel
import com.v2ray.ang.ui.mobile.compose.PixelTag
import com.v2ray.ang.ui.mobile.compose.pixelDialogBorder
import com.v2ray.ang.util.Utils
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

private enum class OrderFilter(@StringRes val label: Int, vararg val statuses: String) {
    All(R.string.order_all),
    Completed(R.string.order_completed, "completed"),
    Processing(R.string.order_processing, "processing"),
    Pending(R.string.order_pending, "pending"),
    Cancelled(R.string.order_cancelled, "cancelled", "cancelled_no_refund"),
}

private fun money(amount: Double) = NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(amount) + " đ"

/** "2026-12-01 10:05:00" of the shop as "01/12/2026 10:05". */
internal fun orderTime(raw: String?): String =
    raw.orEmpty().let { if (it.length < 16) it else "${it.substring(8, 10)}/${it.substring(5, 7)}/${it.substring(0, 4)} ${it.substring(11, 16)}" }

@Composable
private fun remaining(seconds: Long): String = when {
    seconds < 3600 -> stringResource(R.string.order_left_minutes, (seconds / 60).coerceAtLeast(1))
    seconds < 86_400 -> stringResource(R.string.order_left_hours, seconds / 3600, seconds % 3600 / 60)
    else -> stringResource(R.string.order_left_days, seconds / 86_400, seconds % 86_400 / 3600)
}

/** The orders of the account as in "Đơn hàng" on the website. [orders] is null until they came. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Orders(orders: List<PortalOrder>?, more: Boolean, problem: String?, onOpen: (PortalOrder) -> Unit, onMore: () -> Unit) = PixelCard {
    val pixel = LocalPixelColors.current
    var filter by rememberSaveable { mutableStateOf(OrderFilter.All) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(12.dp)
            .animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(stringResource(R.string.order_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.order_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OrderFilter.entries.forEach {
                PixelButton(
                    onClick = { filter = it },
                    color = if (it == filter) pixel.pink else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (it == filter) pixel.onAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    minHeight = 40.dp,
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) { Text(stringResource(it.label)) }
            }
        }
        if (orders == null) {
            if (problem == null) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            else Text(problem, color = pixel.pingBad, style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        val shown = orders.filter { filter == OrderFilter.All || it.status in filter.statuses }
        if (shown.isEmpty()) Text(stringResource(R.string.order_none), style = MaterialTheme.typography.bodyMedium)
        shown.forEach { OrderRow(it) { onOpen(it) } }
        if (more) TextButton(onClick = onMore) { Text(stringResource(R.string.order_more), color = pixel.accentText) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OrderRow(order: PortalOrder, onClick: () -> Unit) = PixelPanel(
    modifier = Modifier.fillMaxWidth(),
    color = MaterialTheme.colorScheme.surfaceVariant,
    onClick = onClick,
    contentPadding = PaddingValues(8.dp)
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(order.plan?.ifBlank { null } ?: order.product.orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(order.product?.takeIf { it.isNotBlank() && !order.plan.isNullOrBlank() }, orderTime(order.created)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                StatusTag(order.status)
                if (order.renewed > 0) PixelTag(stringResource(R.string.order_renewed, order.renewed), LocalPixelColors.current.sky)
                order.alerts.orEmpty().distinctBy { it.kind }.forEach { AlertTag(it) }
            }
        }
        Text(money(order.amount), style = MaterialTheme.typography.titleSmall, color = LocalPixelColors.current.accentText)
    }
}

@Composable
private fun StatusTag(status: String?) {
    val pixel = LocalPixelColors.current
    when (status) {
        "completed" -> PixelTag(stringResource(R.string.order_completed), pixel.mint)
        "processing" -> PixelTag(stringResource(R.string.order_processing), pixel.gold)
        "pending" -> PixelTag(stringResource(R.string.order_pending), pixel.gold)
        "cancelled", "cancelled_no_refund" -> PixelTag(stringResource(R.string.order_cancelled), pixel.pink)
        else -> PixelTag(status.orEmpty(), pixel.sky)
    }
}

@Composable
private fun AlertTag(alert: OrderAlert) {
    val text = when {
        alert.kind == "data" -> if (alert.level >= 2) stringResource(R.string.order_data_out) else stringResource(R.string.order_data_used, alert.pct)
        alert.level >= 2 -> stringResource(R.string.sub_panel_expired)
        else -> remaining(alert.left)
    }
    PixelTag(text, if (alert.level > 0) LocalPixelColors.current.pink else LocalPixelColors.current.gold)
}

/** Everything of one order. [order] holds only what the list knew until the rest has come. */
@Composable
fun OrderDialog(
    order: PortalOrder,
    isLoading: Boolean,
    problem: String?,
    onSync: () -> Unit,
    onDismiss: () -> Unit
) = AlertDialog(
    modifier = Modifier.pixelDialogBorder(),
    onDismissRequest = onDismiss,
    title = { Text(order.plan?.ifBlank { null } ?: order.product.orEmpty()) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Facts(order)
            AnimatedContent(order.keys, label = "order") { keys ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (keys == null) {
                        if (problem == null) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                    } else {
                        if (keys.isEmpty() && order.texts.isNullOrEmpty()) {
                            Text(stringResource(if (order.status == "completed") R.string.order_no_key else R.string.order_key_later), style = MaterialTheme.typography.bodyMedium)
                        }
                        keys.forEach { key -> KeyCard(key) }
                        // A plan that ended brings no servers.
                        if (keys.any { it.status !in NO_SERVERS }) {
                            Text(stringResource(R.string.order_sync_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            PixelButton(onClick = onSync, enabled = !isLoading, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.account_sync)) }
                        }
                        order.texts.orEmpty().forEach { CopyLine(stringResource(R.string.order_info), it) }
                        Renewals(order.renewals.orEmpty())
                    }
                }
            }
            if (problem != null) Text(problem, color = LocalPixelColors.current.pingBad, style = MaterialTheme.typography.bodyMedium)
        }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    containerColor = MaterialTheme.colorScheme.surface
)

@Composable
private fun Facts(order: PortalOrder) = Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Fact(R.string.order_code, order.trans_id?.ifBlank { null } ?: "#${order.id}")
    Row(verticalAlignment = Alignment.CenterVertically) {
        FactName(R.string.order_status)
        StatusTag(order.status)
    }
    Fact(R.string.order_quantity, order.quantity.toString())
    Fact(R.string.order_paid, money(order.amount))
    Fact(R.string.order_created, orderTime(order.created))
    if (!order.completed.isNullOrBlank()) Fact(R.string.order_done_at, orderTime(order.completed))
    if (order.lifetime) Fact(R.string.order_ends, stringResource(R.string.order_lifetime))
    else if (!order.ends.isNullOrBlank()) Fact(R.string.order_ends, orderTime(order.ends))
}

@Composable
private fun FactName(@StringRes name: Int) = Text(
    stringResource(name), Modifier.size(width = 112.dp, height = 22.dp),
    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1
)

@Composable
private fun Fact(@StringRes name: Int, value: String) = Row {
    FactName(name)
    Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
}

/** A long value that is copied by a tap. */
@Composable
private fun CopyLine(name: String, value: String) {
    val context = LocalContext.current
    Column {
        Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClickLabel = stringResource(R.string.order_copy)) {
                    Utils.setClipboard(context, value)
                    context.toastSuccess(R.string.toast_success)
                }
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Icon(painterResource(R.drawable.ic_copy), null, Modifier.size(20.dp), tint = LocalPixelColors.current.accentText)
        }
    }
}

@Composable
private fun KeyCard(key: OrderKey) {
    val pixel = LocalPixelColors.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CopyLine("UUID", key.uuid.orEmpty())
        val now = System.currentTimeMillis() / 1000
        val (text, color) = when (key.status) {
            "pending" -> stringResource(R.string.order_key_pending, key.days) to pixel.accentText
            "active", "blocked" -> stringResource(
                R.string.order_key_active, remaining(key.expires - now),
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(key.expires * 1000))
            ) to if (key.expires - now < 86_400) pixel.pingBad else pixel.ping

            "expired" -> stringResource(R.string.sub_panel_expired) to pixel.pingBad
            "depleted" -> stringResource(R.string.order_data_out) to pixel.pingBad
            "busy" -> stringResource(R.string.order_key_busy) to pixel.accentText
            "gone" -> stringResource(R.string.account_why_gone) to pixel.pingBad
            else -> stringResource(R.string.account_why_disabled) to pixel.pingBad
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
        if (key.status !in listOf("busy", "gone")) {
            val total = if (key.quota > 0) key.quota.toTrafficString() else stringResource(R.string.sub_info_unlimited)
            Text("${stringResource(R.string.sub_panel_data)}: ${key.used.toTrafficString()} / $total", style = MaterialTheme.typography.bodySmall)
        }
        if (!key.region.isNullOrBlank()) Text(stringResource(R.string.order_region, key.region), style = MaterialTheme.typography.bodySmall)
        if (key.url.isNullOrBlank()) return@Column
        val groups = key.groups.orEmpty().filter { !it.url.isNullOrBlank() }
        if (groups.isEmpty()) CopyLine(stringResource(R.string.order_link), key.url)
        else groups.forEach { CopyLine("${it.key?.uppercase()} · ${stringResource(R.string.order_servers, it.count)}", it.url.orEmpty()) }
    }
}

private val NO_SERVERS = listOf("expired", "gone", "disabled")

@Composable
private fun Renewals(renewals: List<OrderRenewal>) {
    if (renewals.isEmpty()) return
    var all by remember { mutableStateOf(false) }
    Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.order_renewals, renewals.size), style = MaterialTheme.typography.titleSmall)
        renewals.take(if (all) renewals.size else 1).forEach { r ->
            val what = if (r.kind == "reset") stringResource(R.string.order_reset) else stringResource(R.string.order_more_days, r.days)
            val state = when {
                r.refunded -> R.string.order_refunded
                r.status == "completed" -> R.string.order_success
                else -> R.string.order_processing
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(8.dp)
            ) {
                Column {
                    Text("$what · ${money(r.amount)} · ${stringResource(state)}", style = MaterialTheme.typography.bodyMedium)
                    Text("${orderTime(r.at)} · ${r.trans_id} · UUID ${r.uuid8}…", style = MaterialTheme.typography.bodySmall)
                    if (!r.expires.isNullOrBlank()) Text(stringResource(R.string.order_new_end, orderTime(r.expires)), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Text(
            stringResource(R.string.order_total_paid, money(renewals.filter { !it.refunded && it.status == "completed" }.sumOf { it.amount })),
            style = MaterialTheme.typography.bodySmall
        )
        if (renewals.size > 1 && !all) TextButton(onClick = { all = true }) {
            Text(stringResource(R.string.order_older_renewals, renewals.size - 1), color = LocalPixelColors.current.accentText)
        }
    }
}
