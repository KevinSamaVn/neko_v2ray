package com.v2ray.ang.ui.mobile

import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.ThemeManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.AppBackground
import com.v2ray.ang.handler.AccountBackup
import com.v2ray.ang.dto.PortalBackup
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.EndedPlan
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.extension.toTrafficString
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.NekoAccount
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.ConfirmDialog
import com.v2ray.ang.ui.mobile.compose.FormTextField
import com.v2ray.ang.ui.mobile.compose.LocalPixelColors
import com.v2ray.ang.ui.mobile.compose.NavigationBarsSpacer
import com.v2ray.ang.ui.mobile.compose.NekoAvatar
import com.v2ray.ang.ui.mobile.compose.PixelButton
import com.v2ray.ang.ui.mobile.compose.PixelCard
import com.v2ray.ang.ui.mobile.compose.SettingsSwitchItem
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.AccountViewModel

/** Signs in with the account of you.nekovpn.org, whose plans the app then keeps up to date. */
class AccountActivity : BaseComponentActivity() {
    private val viewModel: AccountViewModel by viewModels()

    private val avatarFile = registerForActivityResult(ActivityResultContracts.CreateDocument("image/*")) { it?.let(viewModel::writeAvatar) }

    @Composable
    override fun ScreenContent() {
        var showAvatar by rememberSaveable { mutableStateOf(false) }
        val state by NekoAccount.state.collectAsStateWithLifecycle()
        val revision by NekoAccount.revision.collectAsStateWithLifecycle()
        val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
        val problem by viewModel.problem.collectAsStateWithLifecycle()
        val needOtp by viewModel.needOtp.collectAsStateWithLifecycle()
        val orders by viewModel.orders.collectAsStateWithLifecycle()
        val more by viewModel.more.collectAsStateWithLifecycle()
        val ordersProblem by viewModel.ordersProblem.collectAsStateWithLifecycle()
        val order by viewModel.order.collectAsStateWithLifecycle()
        val orderProblem by viewModel.orderProblem.collectAsStateWithLifecycle()
        val askRestore by viewModel.askRestore.collectAsStateWithLifecycle()
        val backups by AccountBackup.list.collectAsStateWithLifecycle()
        val backupProblem by viewModel.backupProblem.collectAsStateWithLifecycle()
        LaunchedEffect(state?.user, state?.ended) {
            if (state?.ended != false) return@LaunchedEffect
            viewModel.loadOrders()
            viewModel.loadBackup()
        }
        val plans = remember(state, revision, isLoading) {
            MmkvManager.decodeSubscriptions().map { it.subscription }.filter { it.accountPlan != null }
        }
        AccountScreen(
            state = state,
            stateProblem = state?.problem?.let(viewModel::text),
            plans = plans,
            isLoading = isLoading,
            problem = problem,
            needOtp = needOtp,
            onBackClick = ::finish,
            onSignIn = viewModel::signIn,
            onSync = viewModel::sync,
            onSignOut = viewModel::signOut,
            onOpenSite = { Utils.openUri(this, BuildConfig.PORTAL_URL) },
            onAvatar = { showAvatar = true },
            onEditAvatar = viewModel::openAvatarEditor,
            orders = { Orders(orders, more, ordersProblem, viewModel::openOrder) { viewModel.loadOrders(next = true) } },
            backup = {
                BackupCard(backups, backupProblem, !isLoading, onMake = viewModel::makeBackup, onRestore = viewModel::askRestore, onDelete = viewModel::deleteBackup)
            }
        )
        askRestore?.let { saved -> ConfirmDialog(
            title = stringResource(R.string.backup_restore),
            message = stringResource(R.string.backup_restore_question, Utils.formatTimestamp(saved.at * 1000), saved.device.orEmpty()),
            confirmText = stringResource(R.string.backup_restore),
            dismissText = stringResource(R.string.battery_prompt_later),
            onConfirm = {
                viewModel.restoreBackup(saved) {
                    SettingsManager.initApp(applicationContext)
                    ThemeManager.refresh()
                    AppBackground.load(applicationContext)
                }
            },
            onDismiss = { viewModel.askRestore(null) }
        ) }
        order?.let { OrderDialog(it, isLoading, orderProblem, viewModel::syncPlans, viewModel::closeOrder) }
        val avatar = state?.avatar
        if (showAvatar && avatar != null) AvatarDialog(
            avatar = avatar,
            onSave = { if (!viewModel.saveAvatarToGallery()) viewModel.avatarName().let { (name, _) -> avatarFile.launch(name) } },
            onDismiss = { showAvatar = false }
        )
        val edit by viewModel.avatarEdit.collectAsStateWithLifecycle()
        edit?.let {
            AvatarEditor(
                current = avatar, edit = it, isLoading = isLoading, onRandom = viewModel::randomCat, onDefault = viewModel::defaultCat,
                onTry = viewModel::tryPicture, onSave = viewModel::saveAvatar, onDismiss = viewModel::closeAvatarEditor
            )
        }
    }
}

@Composable
fun AccountScreen(
    state: NekoAccount.State?,
    stateProblem: String?,
    plans: List<SubscriptionItem>,
    isLoading: Boolean,
    problem: String?,
    needOtp: Boolean,
    onBackClick: () -> Unit,
    onSignIn: (user: String, password: String, otp: String) -> Unit,
    onSync: () -> Unit,
    onSignOut: (everywhere: Boolean) -> Unit,
    onOpenSite: () -> Unit,
    onAvatar: () -> Unit = {},
    onEditAvatar: () -> Unit = {},
    orders: @Composable () -> Unit = {},
    backup: @Composable () -> Unit = {}
) {
    val pixel = LocalPixelColors.current
    var signOut by rememberSaveable { mutableStateOf<Boolean?>(null) }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = { AppTopBar(title = stringResource(R.string.account_title), onBackClick = onBackClick, isLoading = isLoading) }
    ) { innerPadding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PixelCard {
                Row(
                    Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val avatar = state?.avatar
                    // Bounces and sparkles when another one has come.
                    var changes by remember { mutableIntStateOf(0) }
                    var before by remember { mutableStateOf(avatar) }
                    LaunchedEffect(avatar) {
                        if (before != null && avatar != before) changes++
                        before = avatar
                    }
                    val look = stringResource(R.string.avatar_view)
                    NekoAvatar(
                        avatar, 72.dp,
                        Modifier
                            .poppedBy(changes)
                            .then(if (avatar != null) Modifier.clickable(onClickLabel = look, role = Role.Image, onClick = onAvatar) else Modifier)
                    )
                    Column(Modifier.weight(1f)) {
                        Text(state?.name ?: stringResource(R.string.account_sign_in_neko), style = MaterialTheme.typography.titleMedium)
                        val trouble = if (state?.ended == true) stringResource(R.string.account_ended) else stateProblem
                        Text(
                            text = when {
                                trouble != null -> trouble
                                state == null -> stringResource(R.string.account_intro)
                                state.synced > 0 -> stringResource(R.string.account_synced, Utils.formatTimestamp(state.synced))
                                else -> state.user
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (trouble != null) pixel.pingBad else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (state?.ended == false) PixelButton(
                            onClick = onEditAvatar, enabled = !isLoading, color = pixel.sky, minHeight = 40.dp,
                            contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.padding(top = 6.dp)
                        ) {
                            Icon(painterResource(R.drawable.ic_edit_24dp), null, Modifier.size(18.dp))
                            Text(stringResource(R.string.account_avatar))
                        }
                    }
                }
            }
            if (state == null || state.ended) SignInForm(state?.user.orEmpty(), problem, needOtp, isLoading, onSignIn, onOpenSite)
            if (state != null) {
                if (!state.ended) {
                    WideButton(stringResource(R.string.account_sync), !isLoading, onSync)
                    orders()
                    Plans(plans, state.unusable)
                    backup()
                    TextButton(onClick = onOpenSite, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text(stringResource(R.string.account_open_site), color = pixel.accentText)
                    }
                }
                Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PixelButton(onClick = { signOut = false }, enabled = !isLoading, color = pixel.pink, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.account_sign_out))
                    }
                    if (!state.ended) PixelButton(onClick = { signOut = true }, enabled = !isLoading, color = pixel.pink, modifier = Modifier.weight(1.5f)) {
                        Text(stringResource(R.string.account_sign_out_all))
                    }
                }
            }
            NavigationBarsSpacer()
        }
    }
    signOut?.let { everywhere ->
        ConfirmDialog(
            title = stringResource(if (everywhere) R.string.account_sign_out_all else R.string.account_sign_out),
            message = stringResource(R.string.account_sign_out_question),
            confirmText = stringResource(R.string.account_sign_out),
            onConfirm = {
                signOut = null
                onSignOut(everywhere)
            },
            onDismiss = { signOut = null }
        )
    }
}

/** The backups of the account: when each was made, and what can be done with it. */
@Composable
private fun BackupCard(
    backups: List<PortalBackup>?, problem: String?, enabled: Boolean, onMake: () -> Unit, onRestore: (PortalBackup) -> Unit, onDelete: (PortalBackup) -> Unit
) = PixelCard {
    val pixel = LocalPixelColors.current
    var isAutomatic by remember(backups) { mutableStateOf(AccountBackup.isAutomatic) }
    var askDelete by remember { mutableStateOf<PortalBackup?>(null) }
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.padding(horizontal = 12.dp)) {
            Text(stringResource(R.string.backup_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            if (problem != null || backups.isNullOrEmpty()) Text(
                problem ?: if (backups == null) "…" else stringResource(R.string.backup_none),
                style = MaterialTheme.typography.bodyMedium,
                color = if (problem != null) pixel.pingBad else MaterialTheme.colorScheme.onSurface
            )
        }
        backups?.forEach { backup ->
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(Utils.formatTimestamp(backup.at * 1000), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        listOfNotNull(backup.device?.ifBlank { null }, if (AccountBackup.isOwn(backup)) null else stringResource(R.string.backup_foreign)).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                PixelButton(onClick = { onRestore(backup) }, enabled = enabled, color = pixel.sky, contentPadding = PaddingValues(horizontal = 10.dp)) {
                    Text(stringResource(R.string.backup_restore), maxLines = 1)
                }
                IconButton(onClick = { askDelete = backup }, enabled = enabled) {
                    Icon(painterResource(R.drawable.ic_delete_24dp), stringResource(R.string.backup_delete), Modifier.size(24.dp))
                }
            }
        }
        SettingsSwitchItem(
            title = stringResource(R.string.backup_auto),
            summary = stringResource(R.string.backup_auto_hint),
            checked = isAutomatic,
            onCheckedChange = {
                isAutomatic = it
                MmkvManager.encodeSettings(AppConfig.PREF_ACCOUNT_BACKUP, it)
            }
        )
        PixelButton(
            onClick = onMake, enabled = enabled, color = pixel.mint, contentPadding = PaddingValues(horizontal = 6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
        ) { Text(stringResource(R.string.backup_now), maxLines = 1) }
    }
    askDelete?.let { backup ->
        ConfirmDialog(
            message = stringResource(R.string.backup_delete_question, Utils.formatTimestamp(backup.at * 1000)),
            confirmText = stringResource(R.string.action_delete),
            onConfirm = { onDelete(backup) },
            onDismiss = { askDelete = null }
        )
    }
}

@Composable
private fun WideButton(text: String, enabled: Boolean, onClick: () -> Unit) = PixelButton(
    onClick = onClick,
    enabled = enabled,
    minHeight = 52.dp,
    modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 4.dp)
) { Text(text, style = MaterialTheme.typography.titleMedium) }

@Composable
private fun SignInForm(
    knownUser: String,
    problem: String?,
    needOtp: Boolean,
    isLoading: Boolean,
    onSignIn: (String, String, String) -> Unit,
    onOpenSite: () -> Unit
) {
    var user by rememberSaveable { mutableStateOf(knownUser) }
    // Not saveable: the system would write the password to its storage.
    var password by remember { mutableStateOf("") }
    var otp by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    val submit = { onSignIn(user, password, otp) }

    FormTextField(
        label = stringResource(R.string.account_user),
        value = user,
        onValueChange = { user = it },
        enabled = !isLoading,
        singleLine = true,
        keyboardType = KeyboardType.Email,
        imeAction = ImeAction.Next,
        contentType = ContentType.Username
    )
    FormTextField(
        label = stringResource(R.string.account_password),
        value = password,
        onValueChange = { password = it },
        enabled = !isLoading,
        singleLine = true,
        keyboardType = KeyboardType.Password,
        imeAction = if (needOtp) ImeAction.Next else ImeAction.Done,
        onDone = submit,
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        contentType = ContentType.Password
    )
    AnimatedVisibility(needOtp) {
        val focus = remember { FocusRequester() }
        // The fields are locked while the portal is asked, which also takes the focus away.
        LaunchedEffect(isLoading) { if (!isLoading) focus.requestFocus() }
        FormTextField(
            modifier = Modifier.focusRequester(focus),
            label = stringResource(R.string.account_otp),
            value = otp,
            onValueChange = { typed -> otp = typed.filter(Char::isDigit).take(6) },
            enabled = !isLoading,
            singleLine = true,
            keyboardType = KeyboardType.NumberPassword,
            imeAction = ImeAction.Done,
            onDone = submit,
            contentType = ContentType.SmsOtpCode
        )
    }
    SettingsSwitchItem(title = stringResource(R.string.account_show_password), checked = show, onCheckedChange = { show = it })
    if (problem != null) {
        Text(
            problem,
            color = LocalPixelColors.current.pingBad,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
    }
    WideButton(stringResource(R.string.account_sign_in), !isLoading, submit)
    TextButton(onClick = onOpenSite, modifier = Modifier.padding(horizontal = 8.dp)) {
        Text(stringResource(R.string.account_forgot), color = LocalPixelColors.current.accentText)
    }
}

@Composable
private fun Plans(plans: List<SubscriptionItem>, unusable: List<EndedPlan>) = PixelCard {
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.account_plans), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        if (plans.isEmpty()) Text(stringResource(R.string.account_no_plans), style = MaterialTheme.typography.bodyMedium)
        plans.forEach { plan ->
            Column(Modifier.fillMaxWidth()) {
                Text(plan.remarks, style = MaterialTheme.typography.bodyLarge)
                val usage = plan.usageInfo ?: return@Column
                val days = ((usage.expire - System.currentTimeMillis() / 1000) / 86400).toInt()
                val expiry = when {
                    usage.expire < 0 -> stringResource(R.string.sub_panel_unknown)
                    usage.expire == 0L -> stringResource(R.string.sub_panel_no_expiry)
                    days < 0 -> stringResource(R.string.sub_panel_expired)
                    days == 0 -> stringResource(R.string.sub_panel_expires_today)
                    else -> stringResource(R.string.sub_panel_days_left, days)
                }
                val total = if (usage.total > 0) usage.total.toTrafficString() else stringResource(R.string.sub_info_unlimited)
                Text(
                    "$expiry · ${usage.used.toTrafficString()} / $total",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (unusable.isEmpty()) return@Column
        Text(stringResource(R.string.account_unusable), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        unusable.forEach { plan ->
            val why = when (plan.why) {
                "expired" -> R.string.sub_panel_expired
                "disabled" -> R.string.account_why_disabled
                "empty" -> R.string.account_why_empty
                else -> R.string.account_why_gone
            }
            Text(
                "${plan.name.orEmpty()}: ${stringResource(why)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
