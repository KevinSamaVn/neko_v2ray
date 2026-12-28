package com.v2ray.ang.ui.mobile.main.component

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.SpoofSni
import com.v2ray.ang.dto.LocateTarget
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.extension.moveItem
import com.v2ray.ang.extension.nullIfBlank
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.NekoAccount
import com.v2ray.ang.handler.SoundFx
import com.v2ray.ang.ui.mobile.compose.DelayTag
import com.v2ray.ang.ui.mobile.compose.LocalPixelColors
import com.v2ray.ang.ui.mobile.compose.PixelButton
import com.v2ray.ang.ui.mobile.compose.PixelPanel
import com.v2ray.ang.ui.mobile.compose.PixelTag
import com.v2ray.ang.ui.mobile.compose.ReorderableGridItem
import com.v2ray.ang.ui.mobile.compose.ReorderableListItem
import com.v2ray.ang.ui.mobile.compose.bouncy
import com.v2ray.ang.ui.mobile.compose.colorConfigType
import com.v2ray.ang.ui.mobile.compose.dropIn
import com.v2ray.ang.ui.mobile.compose.floating
import com.v2ray.ang.ui.mobile.compose.pixelBorder
import com.v2ray.ang.ui.mobile.compose.sparks
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.tour.TourSpot
import com.v2ray.ang.ui.mobile.tour.tourSpot
import com.v2ray.ang.vm.MainViewModel
import kotlin.math.abs
import kotlinx.coroutines.delay
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import sh.calvin.reorderable.rememberReorderableLazyListState

internal data class ServerRowUiModel(
    val guid: String,
    val profile: ProfileItem,
    val remarks: String,
    val statistics: String,
    val typeDescription: String,
    val testDelayMillis: Long,
    val subscriptionBadge: String,
    val hasSpoof: Boolean = false,
    val isUnencrypted: Boolean = false,
)

internal data class ServerGroupUiState(
    val servers: List<ServersCache> = emptyList(),
    val rows: List<ServerRowUiModel> = emptyList(),
    val isFiltered: Boolean = false,
) {
    fun canReorder(groupId: String, searchQuery: String): Boolean =
        groupId.isNotEmpty() && searchQuery.isEmpty() && !isFiltered

    fun moveServer(fromGuid: String, toGuid: String): ServerGroupUiState? {
        if (isFiltered) return null
        val from = servers.indexOfFirst { it.guid == fromGuid }
        val to = servers.indexOfFirst { it.guid == toGuid }
        if (from == to || from < 0 || to < 0) return null
        return ServerGroupUiState(
            servers = servers.toMutableList().apply { moveItem(from, to) },
            rows = rows.toMutableList().apply { moveItem(from, to) }
        )
    }
}

internal fun buildServerRowUiModel(
    server: ServersCache,
    subscriptionRemarks: String,
): ServerRowUiModel {
    val profile = server.profile
    return ServerRowUiModel(
        guid = server.guid,
        profile = profile,
        remarks = profile.remarks,
        statistics = profile.description.nullIfBlank()
            ?: AngConfigManager.generateDescription(profile),
        typeDescription = serverProtocolDescription(profile),
        testDelayMillis = server.testDelayMillis,
        subscriptionBadge = subscriptionRemarks.firstOrNull()?.toString().orEmpty(),
        hasSpoof = profile.security == AppConfig.TLS && !profile.spoof.isNullOrBlank() || SpoofSni.isPreset(profile),
        isUnencrypted = isUnencrypted(profile),
    )
}

/** Neither TLS nor an encryption of its own: whoever carries the traffic can read it. */
internal fun isUnencrypted(profile: ProfileItem): Boolean {
    fun String?.isNone() = isNullOrBlank() || this in listOf("none", "zero", "plain")
    return profile.security.isNone() && when (profile.configType) {
        EConfigType.TROJAN, EConfigType.SOCKS, EConfigType.HTTP -> true
        EConfigType.VLESS -> profile.method.isNone()
        EConfigType.VMESS, EConfigType.SHADOWSOCKS -> !profile.method.isNullOrBlank() && profile.method.isNone()
        else -> false
    }
}

private fun serverProtocolDescription(profile: ProfileItem): String {
    if (profile.configType.isComplexType()) return profile.configType.name
    val parts = mutableListOf(profile.configType.name)
    profile.network?.let { network ->
        if (network.isNotBlank() && !network.equals("tcp", ignoreCase = true)) {
            parts.add(network)
        }
    }
    profile.security?.let { security ->
        if (security.isNotBlank()) {
            parts.add(
                if (profile.insecure == true && security.equals("tls", ignoreCase = true)) {
                    "$security insecure"
                } else {
                    security
                }
            )
        }
    }
    return parts.joinToString(" / ")
}

@Composable
fun GroupPagerPage(
    groupId: String,
    mainViewModel: MainViewModel,
    selectedGuid: String?,
    locateTarget: LocateTarget?,
    doubleColumnDisplay: Boolean,
    searchQuery: String,
    onSelectServer: (String) -> Unit,
    onEditServer: (String, ProfileItem) -> Unit,
    onShareServer: (String, ProfileItem) -> Unit,
    onMoreServer: (String, ProfileItem) -> Unit,
    onRemoveServer: (String, String) -> Unit,
    onImportClipboard: () -> Unit,
    onSignIn: () -> Unit,
    contentPadding: PaddingValues
) {
    val groupStateFlow = remember(groupId) {
        mainViewModel.serverGroupState(groupId)
    }
    val groupState by groupStateFlow.collectAsStateWithLifecycle()
    val canReorder = groupState.canReorder(groupId, searchQuery)
    val groupLocateTarget = locateTarget?.takeIf { it.groupId == groupId }
    val actions = remember(
        onSelectServer,
        onEditServer,
        onShareServer,
        onMoreServer,
        onRemoveServer,
    ) {
        ServerRowActions(
            select = onSelectServer,
            edit = onEditServer,
            share = onShareServer,
            more = onMoreServer,
            remove = onRemoveServer,
        )
    }

    if (groupState.rows.isEmpty() && searchQuery.isEmpty()) {
        EmptyServerList(onImportClipboard, onSignIn, contentPadding)
        return
    }

    ServerListPage(
        rows = groupState.rows,
        selectedGuid = selectedGuid,
        locateTarget = groupLocateTarget,
        canReorder = canReorder,
        doubleColumnDisplay = doubleColumnDisplay,
        actions = actions,
        onLocateHandled = { groupLocateTarget?.let { mainViewModel.onAction(MainAction.LocateHandled(it)) } },
        onMoveServer = { from, to ->
            mainViewModel.onAction(MainAction.MoveServer(groupId, from, to))
        },
        contentPadding = contentPadding
    )
}

private class ServerRowActions(
    val select: (String) -> Unit,
    val edit: (String, ProfileItem) -> Unit,
    val share: (String, ProfileItem) -> Unit,
    val more: (String, ProfileItem) -> Unit,
    val remove: (String, String) -> Unit,
)

@Composable
private fun ServerListPage(
    rows: List<ServerRowUiModel>,
    selectedGuid: String?,
    locateTarget: LocateTarget?,
    canReorder: Boolean,
    doubleColumnDisplay: Boolean,
    actions: ServerRowActions,
    onLocateHandled: () -> Unit,
    onMoveServer: (String, String) -> Unit,
    contentPadding: PaddingValues
) {
    fun move(from: Any?, to: Any?) {
        if (from is String && to is String) onMoveServer(from, to)
    }

    // Only the rows that are there when the page opens drop in, not the ones scrolled to later.
    var opening by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(600)
        opening = false
    }

    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    if (doubleColumnDisplay) {
        val reorderableGridState = if (canReorder) {
            rememberReorderableLazyGridState(gridState) { from, to ->
                move(from.key, to.key)
            }
        } else null

        LocateTargetEffect(locateTarget, rows, gridState, onLocateHandled)

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = gridState,
            modifier = Modifier
                .fillMaxSize()
                .verticalScrollbar(gridState),
            contentPadding = contentPadding
        ) {
            itemsIndexed(items = rows, key = { _, item -> item.guid }) { index, row ->
                val content: @Composable () -> Unit = {
                    ServerItemColumn(
                        row = row,
                        isSelected = row.guid == selectedGuid,
                        doubleColumnDisplay = true,
                        actions = actions,
                        modifier = Modifier.dropIn(index, opening)
                    )
                }
                if (canReorder && reorderableGridState != null) {
                    ReorderableItem(
                        reorderableGridState,
                        key = row.guid
                    ) { isDragging ->
                        ReorderableGridItem(
                            scope = this,
                            isDragging = isDragging
                        ) { content() }
                    }
                } else {
                    Box(Modifier.animateItem()) { content() }
                }
            }
        }
    } else {
        val reorderableState = if (canReorder) {
            rememberReorderableLazyListState(listState) { from, to ->
                move(from.key, to.key)
            }
        } else null

        LocateTargetEffect(locateTarget, rows, listState, onLocateHandled)

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .verticalScrollbar(listState),
            contentPadding = contentPadding
        ) {
            itemsIndexed(items = rows, key = { _, item -> item.guid }) { index, row ->
                if (canReorder && reorderableState != null) {
                    ReorderableItem(
                        reorderableState,
                        key = row.guid
                    ) { isDragging ->
                        val itemScope = this
                        ReorderableListItem(
                            scope = itemScope,
                            isDragging = isDragging,
                            card = false
                        ) {
                            ServerItemRow(
                                row = row,
                                isSelected = row.guid == selectedGuid,
                                actions = actions,
                                modifier = Modifier.dropIn(index, opening)
                            )
                        }
                    }
                } else {
                    ServerItemRow(
                        row = row,
                        isSelected = row.guid == selectedGuid,
                        actions = actions,
                        modifier = Modifier.animateItem().dropIn(index, opening)
                    )
                }
            }
        }
    }
}

@Composable
private fun LocateTargetEffect(
    target: LocateTarget?,
    rows: List<ServerRowUiModel>,
    state: LazyListState,
    onHandled: () -> Unit,
) {
    if (target == null) return
    LaunchedEffect(target, rows) {
        val index = rows.indexOfFirst { it.guid == target.serverGuid }
        if (index < 0) return@LaunchedEffect
        val offset = if (index == 0) 0 else -state.layoutInfo.viewportSize.height / 3
        state.scrollToItem(index, offset)
        onHandled()
    }
}

@Composable
private fun LocateTargetEffect(
    target: LocateTarget?,
    rows: List<ServerRowUiModel>,
    state: LazyGridState,
    onHandled: () -> Unit,
) {
    if (target == null) return
    LaunchedEffect(target, rows) {
        val index = rows.indexOfFirst { it.guid == target.serverGuid }
        if (index < 0) return@LaunchedEffect
        val offset = if (index == 0) 0 else -state.layoutInfo.viewportSize.height / 3
        state.scrollToItem(index, offset)
        onHandled()
    }
}

@Composable
private fun ServerItemRow(
    row: ServerRowUiModel,
    isSelected: Boolean,
    actions: ServerRowActions,
    modifier: Modifier = Modifier
) {
    ServerListItem(
        row = row,
        isSelected = isSelected,
        doubleColumnDisplay = false,
        actions = actions,
        modifier = modifier
    )
}

@Composable
private fun ServerItemColumn(
    row: ServerRowUiModel,
    isSelected: Boolean,
    doubleColumnDisplay: Boolean,
    actions: ServerRowActions,
    modifier: Modifier = Modifier
) {
    ServerListItem(
        row = row,
        isSelected = isSelected,
        doubleColumnDisplay = doubleColumnDisplay,
        actions = actions,
        modifier = modifier
    )
}

@Composable
private fun ServerListItem(
    row: ServerRowUiModel,
    isSelected: Boolean,
    doubleColumnDisplay: Boolean,
    actions: ServerRowActions,
    modifier: Modifier = Modifier
) {
    val selectedStateDescription = if (isSelected) {
        stringResource(R.string.acc_selected_server)
    } else {
        null
    }
    val pixel = LocalPixelColors.current
    val scheme = MaterialTheme.colorScheme
    PixelPanel(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = if (doubleColumnDisplay) 6.dp else 12.dp, vertical = 4.dp)
            .tourSpot(TourSpot.Server)
            .semantics {
                if (selectedStateDescription != null) {
                    stateDescription = selectedStateDescription
                }
            },
        color = if (isSelected) scheme.primaryContainer else scheme.surface,
        borderColor = if (isSelected) scheme.secondary else pixel.ink,
        onClick = { actions.select(row.guid) },
        contentPadding = PaddingValues(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 4.dp)
    ) {
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                AnimatedVisibility(
                    visible = isSelected,
                    enter = expandHorizontally() + scaleIn(bouncy(), initialScale = 0.2f),
                    exit = shrinkHorizontally() + fadeOut()
                ) {
                    Icon(
                        painterResource(R.drawable.ic_stat_proxy),
                        contentDescription = null,
                        tint = scheme.secondary,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .size(22.dp)
                    )
                }
                if (!isSelected && row.subscriptionBadge.isNotBlank()) {
                    PixelTag(
                        row.subscriptionBadge.uppercase(),
                        color = pixel.sky,
                        modifier = Modifier.padding(end = 6.dp)
                    )
                }
                Text(
                    row.remarks,
                    Modifier
                        .weight(1f)
                        .padding(vertical = 4.dp)
                        // One line whatever the length; a name that does not fit scrolls past.
                        .basicMarquee(
                            iterations = Int.MAX_VALUE,
                            repeatDelayMillis = 1500,
                            initialDelayMillis = 1500,
                            spacing = MarqueeSpacing(40.dp),
                            velocity = 34.dp
                        ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isSelected) scheme.onPrimaryContainer else scheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
                if (row.testDelayMillis != 0L) DelayTag(row.testDelayMillis, Modifier.padding(horizontal = 6.dp))
            }
            Text(
                row.statistics,
                style = MaterialTheme.typography.bodySmall,
                color = if (isSelected) scheme.onPrimaryContainer.copy(alpha = 0.8f) else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        row.typeDescription.uppercase(),
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isSelected) scheme.onPrimaryContainer else colorConfigType,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (row.hasSpoof) PixelTag("SPOOF", color = pixel.mint)
                    if (row.isUnencrypted) PixelTag("N.T/E", color = pixel.gold)
                }
                if (doubleColumnDisplay) {
                    RowButton(R.drawable.ic_more_vert_24dp, R.string.acc_more) { actions.more(row.guid, row.profile) }
                } else {
                    Row(Modifier.tourSpot(TourSpot.Edit)) {
                        RowButton(R.drawable.ic_share_24dp, R.string.title_configuration_share) { actions.share(row.guid, row.profile) }
                        RowButton(R.drawable.ic_edit_24dp, R.string.acc_edit) { actions.edit(row.guid, row.profile) }
                        RowButton(R.drawable.ic_delete_24dp, R.string.acc_delete) { actions.remove(row.guid, row.remarks) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowButton(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(42.dp)) {
        Icon(painterResource(icon), stringResource(label), Modifier.size(24.dp))
    }
}

/** Shown in place of an empty list: the mascot and the quickest way to add a server. */
@Composable
private fun EmptyServerList(onImportClipboard: () -> Unit, onSignIn: () -> Unit, contentPadding: PaddingValues) {
    // The pager keeps the tabs beside this one ready. The mascot must not have the screen drawn on and on for them.
    var isInView by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { isInView = !it.boundsInWindow().isEmpty }
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
    ) {
        var pets by remember { mutableIntStateOf(0) }
        val hop = remember { Animatable(1f) }
        LaunchedEffect(pets) {
            if (pets == 0) return@LaunchedEffect
            hop.animateTo(1.14f, tween(90))
            hop.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = Spring.StiffnessMediumLow))
        }
        Image(
            painter = painterResource(R.drawable.neko_logo),
            contentDescription = null,
            modifier = Modifier
                .padding(vertical = 20.dp)
                .then(if (isInView) Modifier.floating() else Modifier)
                .sparks(pets)
                .graphicsLayer {
                    scaleX = hop.value
                    scaleY = hop.value
                }
                .size(180.dp)
                .border(pixelBorder())
                .clickable(remember { MutableInteractionSource() }, indication = null) {
                    pets++
                    SoundFx.play(SoundFx.Sound.Select)
                }
        )
        Text(
            stringResource(R.string.main_empty_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            stringResource(R.string.main_empty_hint),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
        PixelButton(onClick = onImportClipboard, color = LocalPixelColors.current.mint, modifier = Modifier.tourSpot(TourSpot.Paste)) {
            Icon(painterResource(R.drawable.ic_copy), contentDescription = null, modifier = Modifier.size(24.dp))
            Text(stringResource(R.string.main_empty_paste))
        }
        val account by NekoAccount.state.collectAsStateWithLifecycle()
        if (account?.ended != false) {
            PixelButton(onClick = onSignIn, color = LocalPixelColors.current.gold) {
                Icon(painterResource(R.drawable.ic_account_24dp), contentDescription = null, modifier = Modifier.size(24.dp))
                Text(stringResource(R.string.account_sign_in_neko))
            }
        }
    }
}

