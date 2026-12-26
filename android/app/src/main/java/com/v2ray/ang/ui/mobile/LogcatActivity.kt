package com.v2ray.ang.ui.mobile

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.handler.LogGroup
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.LocalPixelColors
import com.v2ray.ang.ui.mobile.compose.NavigationBarsBottomPadding
import com.v2ray.ang.ui.mobile.compose.PixelButton
import com.v2ray.ang.ui.mobile.compose.PixelPanel
import com.v2ray.ang.ui.mobile.compose.PixelTag
import com.v2ray.ang.ui.mobile.compose.dropIn
import com.v2ray.ang.ui.mobile.compose.pixelDialogBorder
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import com.v2ray.ang.vm.LogcatViewModel
import kotlinx.coroutines.launch

class LogcatActivity : BaseComponentActivity() {
    private val viewModel: LogcatViewModel by viewModels()
    private val saveFile = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) viewModel.saveLogcat(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        observeViewModel()
        if (savedInstanceState == null) viewModel.loadLogcat()
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.viewModelEvent.collect { event ->
                    when (event) {
                        is LogcatViewModel.LogcatViewModelEvent.ShareLogcat -> {
                            handleShareLogcat(event.uri, event.title)
                        }

                        else -> {}
                    }
                }
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        LogcatScreen(
            viewModel = viewModel,
            onBackClick = { finish() },
            onSave = { saveFile.launch(viewModel.fileName()) },
            onShare = { viewModel.shareLogcat(cacheDir) }
        )
    }

    private fun handleShareLogcat(uri: Uri, title: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TITLE, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(contentResolver, title, uri)
        }

        startActivity(
            Intent.createChooser(
                shareIntent,
                getString(R.string.logcat_share)
            )
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogcatScreen(
    viewModel: LogcatViewModel,
    onBackClick: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit
) {
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    var showSearch by remember { mutableStateOf(false) }
    var showExport by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            AppTopBar(
                title = stringResource(R.string.log_title),
                onBackClick = onBackClick,
                isLoading = isLoading,
                isSearchActive = showSearch,
                searchQuery = searchQuery,
                onSearchQueryChange = viewModel::filter,
                onSearchClose = {
                    viewModel.filter("")
                    showSearch = false
                },
                searchPlaceholder = stringResource(R.string.menu_item_search),
                actions = {
                    if (!showSearch) BarButton(R.drawable.ic_search_24dp, R.string.acc_search) { showSearch = true }
                    BarButton(R.drawable.ic_copy, R.string.acc_copy_log, viewModel::copyLogcat)
                    BarButton(R.drawable.ic_save_24dp, R.string.log_export) { showExport = true }
                    BarButton(R.drawable.ic_delete_24dp, R.string.acc_clear_log, viewModel::clearLogcat)
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = viewModel::loadLogcat, modifier = Modifier.navigationBarsPadding()) {
                Icon(painterResource(R.drawable.ic_refresh_24dp), contentDescription = stringResource(R.string.acc_refresh))
            }
        }
    ) { innerPadding ->
        groups?.let { LogList(it, Modifier.padding(innerPadding)) }
    }
    if (showExport) AlertDialog(
        modifier = Modifier.pixelDialogBorder(),
        onDismissRequest = { showExport = false },
        title = { Text(stringResource(R.string.log_export)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.log_export_hint), style = MaterialTheme.typography.bodyMedium)
                PixelButton(onClick = { showExport = false; onSave() }, modifier = Modifier.fillMaxWidth()) {
                    Icon(painterResource(R.drawable.ic_save_24dp), null)
                    Text(stringResource(R.string.log_save))
                }
                PixelButton(onClick = { showExport = false; onShare() }, modifier = Modifier.fillMaxWidth(), color = LocalPixelColors.current.sky) {
                    Icon(painterResource(R.drawable.ic_share_24dp), null)
                    Text(stringResource(R.string.log_share))
                }
            }
        },
        confirmButton = { TextButton(onClick = { showExport = false }) { Text(stringResource(R.string.action_cancel)) } },
        containerColor = MaterialTheme.colorScheme.surface
    )
}

@Composable
private fun BarButton(@DrawableRes icon: Int, @StringRes label: Int, onClick: () -> Unit) = IconButton(onClick = onClick) {
    Icon(painterResource(icon), contentDescription = stringResource(label))
}

/** Errors with their cause and what to do, then the usual lines folded away. */
@Composable
internal fun LogList(groups: List<LogGroup>, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    val (errors, normal) = remember(groups) { groups.partition { it.cause != null } }
    var showNormal by rememberSaveable { mutableStateOf(false) }
    val padding = NavigationBarsBottomPadding()
    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .verticalScrollbar(listState),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = padding.calculateBottomPadding() + 80.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item("title") {
            Text(
                if (errors.isEmpty()) stringResource(R.string.log_no_errors) else stringResource(R.string.log_errors, errors.size),
                style = MaterialTheme.typography.titleMedium,
                color = if (errors.isEmpty()) LocalPixelColors.current.ping else MaterialTheme.colorScheme.primary
            )
        }
        itemsIndexed(errors, key = { _, group -> group.key }) { index, group -> ErrorCard(group, Modifier.animateItem().dropIn(index)) }
        if (normal.isNotEmpty()) item("normal") {
            PixelPanel(
                modifier = Modifier.fillMaxWidth(),
                onClick = { showNormal = !showNormal },
                contentPadding = PaddingValues(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.log_normal, normal.sumOf { it.messages.size }), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    val turn by animateFloatAsState(if (showNormal) 180f else 0f, label = "fold")
                    Icon(painterResource(R.drawable.ic_expand_more_24dp), null, Modifier.rotate(turn))
                }
            }
        }
        if (showNormal) items(normal, key = { it.key }) { NormalRow(it, Modifier.animateItem()) }
    }
}

@Composable
private fun ErrorCard(group: LogGroup, modifier: Modifier) {
    val cause = group.cause ?: return
    val pixel = LocalPixelColors.current
    var open by rememberSaveable { mutableStateOf(false) }
    PixelPanel(modifier = modifier.fillMaxWidth(), onClick = { open = !open }, contentPadding = PaddingValues(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(cause.title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = pixel.pingBad)
                if (group.messages.size > 1) PixelTag("×${group.messages.size}", pixel.pink)
            }
            Text(stringResource(R.string.log_fix, stringResource(cause.fix)), style = MaterialTheme.typography.bodyMedium)
            Details(group, open)
        }
    }
}

@Composable
private fun NormalRow(group: LogGroup, modifier: Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier
            .fillMaxWidth()
            .clickable { open = !open }
            .padding(horizontal = 4.dp, vertical = 6.dp)
    ) { Details(group, open, showCount = true) }
}

private const val SHOWN_MESSAGES = 5

/** The newest message on one line, or the last few in full. */
@Composable
private fun Details(group: LogGroup, open: Boolean, showCount: Boolean = false) = Column(Modifier.animateContentSize()) {
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall
    val count = if (showCount && group.messages.size > 1) " · ×${group.messages.size}" else ""
    if (!open) {
        Text(group.last.time.substringBefore('.') + count, style = small, color = soft)
        Text(group.last.text, style = small, maxLines = 1, overflow = TextOverflow.Ellipsis)
    } else SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            group.messages.take(SHOWN_MESSAGES).forEach { Text("${it.time}\n${it.text}", style = small) }
            if (group.messages.size > SHOWN_MESSAGES) Text(stringResource(R.string.log_older, group.messages.size - SHOWN_MESSAGES), style = small, color = soft)
        }
    }
}
