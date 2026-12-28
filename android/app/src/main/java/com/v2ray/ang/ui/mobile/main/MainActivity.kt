package com.v2ray.ang.ui.mobile.main

import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.CoreConfigManager
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.enums.PermissionType
import com.v2ray.ang.extension.toast
import com.v2ray.ang.handler.AddressChange
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.AppUpdate
import com.v2ray.ang.handler.LogBook
import com.v2ray.ang.handler.NekoAccount
import com.v2ray.ang.ui.mobile.UpdateDialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SoundFx
import com.v2ray.ang.helper.BackgroundPermission
import com.v2ray.ang.helper.QRCodeScanContract
import com.v2ray.ang.ui.mobile.AboutActivity
import com.v2ray.ang.ui.mobile.AccountActivity
import com.v2ray.ang.ui.mobile.BackupActivity
import com.v2ray.ang.ui.mobile.HotspotActivity
import com.v2ray.ang.ui.mobile.LanShareActivity
import com.v2ray.ang.ui.mobile.LogcatActivity
import com.v2ray.ang.ui.mobile.PerAppProxyActivity
import com.v2ray.ang.ui.mobile.ResourceDialog
import com.v2ray.ang.ui.mobile.isResourceCheckDue
import com.v2ray.ang.ui.mobile.RoutingSettingActivity
import com.v2ray.ang.ui.mobile.SettingsActivity
import com.v2ray.ang.ui.mobile.SubSettingActivity
import com.v2ray.ang.ui.mobile.UserAssetActivity
import com.v2ray.ang.ui.mobile.base.HelperBaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.ConfirmDialog
import com.v2ray.ang.ui.mobile.setup.SetupActivity
import com.v2ray.ang.ui.mobile.setup.TermsActivity
import com.v2ray.ang.ui.mobile.main.component.MainDestination
import com.v2ray.ang.ui.mobile.main.component.MainScreen
import com.v2ray.ang.ui.mobile.server.ProfileEditorResult
import com.v2ray.ang.ui.mobile.server.ServerCustomConfigActivity
import com.v2ray.ang.ui.mobile.server.ServerGroupActivity
import com.v2ray.ang.ui.mobile.server.ServerHttpActivity
import com.v2ray.ang.ui.mobile.server.ServerHysteria2Activity
import com.v2ray.ang.ui.mobile.server.ServerMasqueActivity
import com.v2ray.ang.ui.mobile.server.ServerProxyChainActivity
import com.v2ray.ang.ui.mobile.server.ServerShadowsocksActivity
import com.v2ray.ang.ui.mobile.server.ServerSocksActivity
import com.v2ray.ang.ui.mobile.server.ServerTrojanActivity
import com.v2ray.ang.ui.mobile.server.ServerVlessActivity
import com.v2ray.ang.ui.mobile.server.ServerVmessActivity
import com.v2ray.ang.ui.mobile.server.ServerWireguardActivity
import com.v2ray.ang.receiver.AutoConnectReceiver
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

open class MainActivity : HelperBaseComponentActivity() {

    /** The first start begins with the setup screens; they open this one when done. */
    protected open val needsSetup get() = !MmkvManager.decodeSettingsBool(AppConfig.PREF_SETUP_DONE, false)

    protected open val needsResources get() = isResourceCheckDue

    protected val mainViewModel: MainViewModel by viewModels {
        MainViewModel.Factory(application)
    }

    private var askToRunInBackground by mutableStateOf(false)
    private var askForResources by mutableStateOf(false)
    private var askForTerms by mutableStateOf(false)

    private val qrScanner = registerForActivityResult(QRCodeScanContract()) { text ->
        if (text != null) mainViewModel.onAction(MainAction.ImportBatchConfig(text))
    }

    private val requestVpnPermission =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK) startV2Ray()
        }

    private val profileEditorLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val data = result.data ?: return@registerForActivityResult
            val action = data.getStringExtra(ProfileEditorResult.EXTRA_ACTION)
                ?: return@registerForActivityResult
            if (action != ProfileEditorResult.ACTION_SAVED &&
                action != ProfileEditorResult.ACTION_DELETED
            ) return@registerForActivityResult
            val restartService = data.getBooleanExtra(
                ProfileEditorResult.EXTRA_RESTART_SERVICE, false
            )
            val selectedProfileSaved = action == ProfileEditorResult.ACTION_SAVED &&
                    data.getStringExtra(ProfileEditorResult.EXTRA_GUID) == mainViewModel.uiState.value.selectedGuid
            mainViewModel.onAction(MainAction.RefreshGroups)
            if (restartService || selectedProfileSaved) LauncherManager.restartService(this)
        }

    protected val settingsActivityLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val restartService = SettingsChangeManager.consumeRestartService()
            val refreshGroups = SettingsChangeManager.consumeSetupGroupTab()
            mainViewModel.refreshUiSettings()
            if (refreshGroups) mainViewModel.onAction(MainAction.RefreshGroups)
            if (restartService) LauncherManager.restartService(this)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (needsSetup) {
            startActivity(Intent(this, SetupActivity::class.java))
            finish()
            return
        }
        mainViewModel.onAction(MainAction.Initialize)

        checkAndRequestPermission(PermissionType.POST_NOTIFICATIONS) {}
        if (savedInstanceState == null) {
            askToRunInBackground = BackgroundPermission.shouldAsk(this)
            askForResources = needsResources
            AutoConnectReceiver.arm(applicationContext)
        }
        handleRefreshIntent(intent)
        lifecycleScope.launch {
            // Plans of the Neko account that came or went while this screen was open.
            NekoAccount.revision.flowWithLifecycle(lifecycle).distinctUntilChanged().drop(1).collect {
                mainViewModel.onAction(MainAction.RefreshGroups)
                mainViewModel.refreshSelectedGuid()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        NekoAccount.syncIfOld()
        AppUpdate.checkIfOld(applicationContext)
        lifecycleScope.launch(Dispatchers.IO) {
            LogBook.open(applicationContext)
            LogBook.collect(applicationContext)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleRefreshIntent(intent)
    }

    private fun handleRefreshIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(AppConfig.EXTRA_REFRESH_AFTER_IMPORT, false) == true) {
            intent.removeExtra(AppConfig.EXTRA_REFRESH_AFTER_IMPORT)
            mainViewModel.onAction(MainAction.RefreshGroups)
        }
    }

    @Composable
    override fun ScreenContent() {
        BackHandler { moveTaskToBack(false) }
        MainContent(mainViewModel, ::handleMainAction, ::navigateTo)
        if (askForTerms) {
            ConfirmDialog(
                title = stringResource(R.string.terms_title),
                message = stringResource(R.string.terms_needed),
                confirmText = stringResource(R.string.terms_read),
                dismissText = stringResource(R.string.battery_prompt_later),
                onConfirm = { startActivity(Intent(this, TermsActivity::class.java)) },
                onDismiss = { askForTerms = false }
            )
        }
        if (askToRunInBackground) {
            ConfirmDialog(
                title = stringResource(R.string.battery_prompt_title),
                message = stringResource(R.string.battery_prompt_message),
                confirmText = stringResource(R.string.battery_prompt_allow),
                dismissText = stringResource(R.string.battery_prompt_later),
                onConfirm = { BackgroundPermission.request(this) },
                onDismiss = { askToRunInBackground = false }
            )
        }
        if (askForResources && !askToRunInBackground) ResourceDialog { askForResources = false }
        val newServers by NekoAccount.newServers.collectAsStateWithLifecycle()
        if (newServers.isNotEmpty() && !askToRunInBackground && !askForResources) {
            ConfirmDialog(
                title = stringResource(R.string.new_servers_title),
                message = stringResource(R.string.new_servers_text, newServers.joinToString()),
                confirmText = stringResource(R.string.account_sync),
                dismissText = stringResource(R.string.battery_prompt_later),
                onConfirm = {
                    lifecycleScope.launch {
                        when (val outcome = NekoAccount.sync(all = true)) {
                            is NekoAccount.Outcome.Done -> toast(outcome.problem?.res?.takeIf { it != 0 } ?: R.string.new_servers_done)
                            is NekoAccount.Outcome.Failed -> toast(outcome.problem.text ?: getString(outcome.problem.res))
                            else -> Unit
                        }
                    }
                },
                onDismiss = NekoAccount::laterNewServers
            )
        }
        val update by AppUpdate.found.collectAsStateWithLifecycle()
        if (!askToRunInBackground && !askForResources) update?.let { UpdateDialog(it, AppUpdate::later) }
    }

    @Composable
    protected open fun MainContent(
        mainViewModel: MainViewModel,
        onAction: (MainAction) -> Unit,
        onNavigate: (MainDestination) -> Unit
    ) {
        MainScreen(mainViewModel, onAction, onNavigate, canShowTour = !askToRunInBackground && !askForResources && AppUpdate.found.collectAsStateWithLifecycle().value == null)
    }

    private fun handleMainAction(action: MainAction) {
        when (action) {
            MainAction.TestCurrentServer, MainAction.TestAllServers, MainAction.TestRealAllServers -> SoundFx.play(SoundFx.Sound.Test)
            is MainAction.SelectServer -> SoundFx.play(SoundFx.Sound.Select)
            is MainAction.RemoveServer, MainAction.RemoveAllServers,
            MainAction.RemoveDuplicateServers, MainAction.RemoveInvalidServers -> SoundFx.play(SoundFx.Sound.Delete)

            else -> Unit
        }
        when (action) {
            MainAction.ToggleService -> handleFabAction()
            MainAction.TestCurrentServer -> handleLayoutTestClick()
            MainAction.ImportQRcode -> qrScanner.launch(Unit)
            MainAction.ImportConfigLocal -> importConfigLocal()
            is MainAction.ImportManually -> importManually(action.type)
            MainAction.RestartService -> LauncherManager.restartServiceOrStart(this, ::requestServiceStart)
            MainAction.LocateSelectedServer -> mainViewModel.triggerLocateSelectedServer()
            MainAction.Exit -> {
                LauncherManager.stopService(this)
                finishAndRemoveTask()
            }

            is MainAction.SelectServer -> setSelectServer(action.guid)
            is MainAction.ChangeAddress -> changeAddress(action.guids, action.address)
            is MainAction.EditServer -> editServer(action.guid, action.profile)
            else -> mainViewModel.onAction(action)
        }
    }

    private fun navigateTo(destination: MainDestination) {
        if (destination == MainDestination.Website) {
            Utils.openUri(this, AppConfig.NEKO_WEBSITE_URL)
            return
        }
        val intent = when (destination) {
            MainDestination.Account -> Intent(this, AccountActivity::class.java)
            MainDestination.Subscriptions -> Intent(this, SubSettingActivity::class.java)
            MainDestination.PerAppProxy -> Intent(this, PerAppProxyActivity::class.java)
            MainDestination.Routing -> Intent(this, RoutingSettingActivity::class.java)
            MainDestination.UserAssets -> Intent(this, UserAssetActivity::class.java)
            MainDestination.Settings -> Intent(this, SettingsActivity::class.java)
            MainDestination.Logcat -> Intent(this, LogcatActivity::class.java)
            MainDestination.BackupRestore -> Intent(this, BackupActivity::class.java)
            MainDestination.About -> Intent(this, AboutActivity::class.java)
            MainDestination.LanShare -> Intent(this, LanShareActivity::class.java)
            MainDestination.Hotspot -> Intent(this, HotspotActivity::class.java)
            MainDestination.ChangeAddress, MainDestination.Website -> return
        }
        settingsActivityLauncher.launch(intent)
    }

    private fun handleFabAction() {
        if (mainViewModel.uiState.value.isRunning) {
            LauncherManager.stopService(this)
        } else {
            requestServiceStart()
        }
    }

    private fun requestServiceStart() {
        if (!SettingsManager.isVpnMode()) {
            startV2Ray()
            return
        }
        val intent = VpnService.prepare(this)
        if (intent == null) startV2Ray() else requestVpnPermission.launch(intent)
    }

    private fun handleLayoutTestClick() {
        if (mainViewModel.uiState.value.isRunning) {
            mainViewModel.testCurrentServerRealPing()
        }
    }

    private fun startV2Ray() {
        if (mainViewModel.uiState.value.selectedGuid.isNullOrEmpty()) {
            toast(R.string.title_file_chooser)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN
        ) {
            checkAndRequestPermission(PermissionType.ACCESS_LOCAL_NETWORK) {}
        }
        connectIfAllowed { LauncherManager.startService(this) }
    }

    /** Without the terms a server they cover is explained, not started. */
    private fun connectIfAllowed(guid: String? = mainViewModel.uiState.value.selectedGuid, connect: () -> Unit) {
        lifecycleScope.launch {
            val refused = guid != null && withContext(Dispatchers.IO) { CoreConfigManager.needsTerms(applicationContext, guid) }
            if (refused) askForTerms = true else connect()
        }
    }

    private fun importManually(createConfigType: Int) {
        val intent = when (createConfigType) {
            EConfigType.POLICYGROUP.value -> Intent(this, ServerGroupActivity::class.java)
            EConfigType.PROXYCHAIN.value -> Intent(this, ServerProxyChainActivity::class.java)
            EConfigType.VMESS.value -> Intent(this, ServerVmessActivity::class.java)
            EConfigType.VLESS.value -> Intent(this, ServerVlessActivity::class.java)
            EConfigType.SHADOWSOCKS.value -> Intent(this, ServerShadowsocksActivity::class.java)
            EConfigType.SOCKS.value -> Intent(this, ServerSocksActivity::class.java)
            EConfigType.HTTP.value -> Intent(this, ServerHttpActivity::class.java)
            EConfigType.TROJAN.value -> Intent(this, ServerTrojanActivity::class.java)
            EConfigType.WIREGUARD.value -> Intent(this, ServerWireguardActivity::class.java)
            EConfigType.HYSTERIA2.value -> Intent(this, ServerHysteria2Activity::class.java)
            EConfigType.MASQUE.value -> Intent(this, ServerMasqueActivity::class.java)
            else -> Intent(this, ServerHttpActivity::class.java).apply {
                putExtra("createConfigType", createConfigType)
            }
        }.apply {
            putExtra("subscriptionId", mainViewModel.uiState.value.selectedGroupId)
        }
        profileEditorLauncher.launch(intent)
    }

    private fun importConfigLocal() {
        launchFileChooser { uri ->
            if (uri == null) return@launchFileChooser
            try {
                contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                    mainViewModel.onAction(MainAction.ImportBatchConfig(reader.readText()))
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to read content from URI", e)
            }
        }
    }

    private fun editServer(guid: String, profile: ProfileItem) {
        val activityClass = when (profile.configType) {
            EConfigType.CUSTOM, EConfigType.CUSTOM_OUTBOUND -> ServerCustomConfigActivity::class.java
            EConfigType.POLICYGROUP -> ServerGroupActivity::class.java
            EConfigType.PROXYCHAIN -> ServerProxyChainActivity::class.java
            EConfigType.VMESS -> ServerVmessActivity::class.java
            EConfigType.VLESS -> ServerVlessActivity::class.java
            EConfigType.SHADOWSOCKS -> ServerShadowsocksActivity::class.java
            EConfigType.SOCKS -> ServerSocksActivity::class.java
            EConfigType.HTTP -> ServerHttpActivity::class.java
            EConfigType.TROJAN -> ServerTrojanActivity::class.java
            EConfigType.WIREGUARD -> ServerWireguardActivity::class.java
            EConfigType.HYSTERIA2 -> ServerHysteria2Activity::class.java
            EConfigType.MASQUE -> ServerMasqueActivity::class.java
            else -> ServerHttpActivity::class.java
        }
        val intent = Intent(this, activityClass).apply {
            putExtra("guid", guid)
            putExtra("isRunning", mainViewModel.uiState.value.isRunning)
            putExtra("createConfigType", profile.configType.value)
            putExtra("subscriptionId", mainViewModel.uiState.value.selectedGroupId)
        }
        profileEditorLauncher.launch(intent)
    }

    private fun changeAddress(guids: List<String>, address: String) {
        lifecycleScope.launch {
            val count = withContext(Dispatchers.IO) { AddressChange.save(guids, address) }
            toast(getString(R.string.change_address_done, count, address))
            mainViewModel.onAction(MainAction.RefreshGroups)
            // A policy group or chain may use one of the changed servers without being picked itself.
            val state = mainViewModel.uiState.value
            val selected = state.selectedGuid ?: return@launch
            val usesOthers = MmkvManager.decodeServerConfig(selected)?.configType?.isComplexType() == true
            if (state.isRunning && (selected in guids || usesOthers)) LauncherManager.restartService(this@MainActivity)
        }
    }

    private fun setSelectServer(guid: String) {
        val selected = mainViewModel.uiState.value.selectedGuid
        if (guid == selected) return
        fun select() {
            mainViewModel.updateSelectedGuid(guid)
            LauncherManager.restartService(this)
        }
        // While connected, picking a server connects to it.
        if (mainViewModel.uiState.value.isRunning) connectIfAllowed(guid, ::select) else select()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BUTTON_B) {
            moveTaskToBack(false)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
