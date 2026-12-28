package com.v2ray.ang.ui.mobile.setup

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.enums.Language
import com.v2ray.ang.enums.PermissionType
import com.v2ray.ang.enums.RoutingType
import com.v2ray.ang.handler.AppBackground
import com.v2ray.ang.handler.AppLocaleManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.Terms
import com.v2ray.ang.helper.AutoStartPermission
import com.v2ray.ang.helper.BackgroundPermission
import com.v2ray.ang.ui.mobile.BackgroundActivity
import com.v2ray.ang.ui.mobile.PictureActivity
import com.v2ray.ang.ui.mobile.compose.AppBackgroundImage
import com.v2ray.ang.ui.mobile.compose.AppFont
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.DelayTag
import com.v2ray.ang.ui.mobile.compose.LocalPixelColors
import com.v2ray.ang.ui.mobile.compose.PixelButton
import com.v2ray.ang.ui.mobile.compose.PixelCard
import com.v2ray.ang.ui.mobile.compose.PixelPanel
import com.v2ray.ang.ui.mobile.compose.SettingsMenuItem
import com.v2ray.ang.ui.mobile.compose.SettingsSwitchItem
import com.v2ray.ang.ui.mobile.compose.ThemeManager
import com.v2ray.ang.ui.mobile.compose.dropIn
import com.v2ray.ang.ui.mobile.compose.pixelBorder
import com.v2ray.ang.ui.mobile.main.MainActivity

private enum class Step(@StringRes val title: Int, @StringRes val hint: Int) {
    LANGUAGE(R.string.setup_language, R.string.setup_language_hint),
    COUNTRY(R.string.setup_country, R.string.setup_country_hint),
    PERMISSIONS(R.string.setup_permissions, R.string.setup_permissions_hint),
    LOOK(R.string.setup_look, R.string.setup_look_hint),
    TEXT(R.string.setup_text, R.string.setup_text_hint),
    TERMS(R.string.terms_title, R.string.terms_hint),
}

private val COUNTRIES = listOf(
    Triple("🇻🇳", R.string.country_vietnam, RoutingType.VIETNAM),
    Triple("🇨🇳", R.string.country_china, RoutingType.WHITE),
    Triple("🇮🇷", R.string.country_iran, RoutingType.WHITE_IRAN),
    Triple("🇷🇺", R.string.country_russia, RoutingType.WHITE_RUSSIA),
    Triple("🌏", R.string.country_other, RoutingType.GLOBAL),
)

/** Shown once before the main screen, and again from the settings, then without the terms. */
class SetupActivity : PictureActivity() {

    private val isFirst by lazy { !MmkvManager.decodeSettingsBool(AppConfig.PREF_SETUP_DONE, false) }

    /** Permissions are given on other screens. Counting the returns has them read again. */
    private var returns by mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        returns++
    }

    @Composable
    override fun ScreenContent() {
        // The language starts this screen anew, on the same step.
        var at by rememberSaveable { mutableIntStateOf(0) }
        val steps = if (isFirst) Step.entries else Step.entries - Step.TERMS
        val step = steps[at]
        BackHandler(at > 0) { at-- }
        Scaffold(
            topBar = {
                AppTopBar(
                    title = stringResource(R.string.setup_title),
                    subtitle = stringResource(R.string.setup_step, at + 1, steps.size),
                    onBackClick = { if (at > 0) at-- else finish() },
                    isLoading = loading
                )
            }
        ) { innerPadding ->
            Column(Modifier.fillMaxSize().padding(innerPadding)) {
                Progress(at, steps.size)
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text(stringResource(step.title), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(step.hint), style = MaterialTheme.typography.bodyMedium)
                }
                if (step == Step.TERMS) {
                    TermsPane(Modifier.weight(1f)) { accepted ->
                        Terms.answer(accepted)
                        end()
                    }
                    return@Column
                }
                key(step) {
                    Column(
                        Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .dropIn(0)
                    ) {
                        when (step) {
                            Step.LANGUAGE -> LanguageStep()
                            Step.COUNTRY -> CountryStep()
                            Step.PERMISSIONS -> PermissionStep()
                            Step.LOOK -> LookStep()
                            else -> TextStep()
                        }
                    }
                }
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (at > 0) PixelButton(onClick = { at-- }, color = LocalPixelColors.current.sky, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.setup_back), maxLines = 1)
                    }
                    val isLast = at == steps.lastIndex
                    PixelButton(onClick = { if (isLast) end() else at++ }, modifier = Modifier.weight(1.6f)) {
                        Text(stringResource(if (isLast) R.string.setup_done else R.string.setup_next), maxLines = 1)
                    }
                }
            }
        }
    }

    private fun end() {
        if (isFirst) {
            MmkvManager.encodeSettings(AppConfig.PREF_SETUP_DONE, true)
            // It was offered here.
            MmkvManager.encodeSettings(AppConfig.PREF_BATTERY_PROMPT_SHOWN, true)
            startActivity(Intent(this, MainActivity::class.java))
        }
        finish()
    }

    @Composable
    private fun LanguageStep() {
        Preview()
        val chosen = MmkvManager.decodeSettingsString(AppConfig.PREF_LANGUAGE) ?: Language.AUTO.code
        // The two languages most users read come first.
        val first = listOf(Language.AUTO, Language.VIETNAMESE, Language.ENGLISH)
        Choices(first + (Language.entries - first.toSet()), { it.code == chosen }, { AppLocaleManager.setApplicationLanguage(it.code) }) {
            Text(if (it == Language.AUTO) stringResource(R.string.language_auto) else it.nativeName)
        }
    }

    @Composable
    private fun CountryStep() {
        var chosen by remember { mutableStateOf(MmkvManager.decodeSettingsString(AppConfig.PREF_COUNTRY, RoutingType.VIETNAM.name)) }
        Choices(COUNTRIES, { it.third.name == chosen }, {
            SettingsManager.setCountry(this@SetupActivity, it.third)
            chosen = it.third.name
        }) { (flag, name) ->
            Text("$flag  ${stringResource(name)}")
        }
    }

    @Composable
    private fun PermissionStep() {
        var asked by rememberSaveable { mutableStateOf(false) }
        val (canNotify, runsInBackground) = remember(returns) {
            NotificationManagerCompat.from(this@SetupActivity).areNotificationsEnabled() to BackgroundPermission.isGranted(this@SetupActivity)
        }
        NotificationPreview()
        Permission(R.drawable.ic_feedback_24dp, R.string.setup_notifications, R.string.setup_notifications_hint, canNotify) {
            // Android asks only so many times. After that only its settings help.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !asked) checkAndRequestPermission(PermissionType.POST_NOTIFICATIONS) { returns++ }
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            asked = true
        }
        Permission(R.drawable.ic_battery_24dp, R.string.battery_setting_title, R.string.battery_setting_summary, runsInBackground) {
            BackgroundPermission.request(this@SetupActivity)
        }
        Permission(R.drawable.ic_play_24dp, R.string.setup_autostart, R.string.setup_autostart_hint, false, R.string.setup_open) {
            AutoStartPermission.open(this@SetupActivity)
        }
    }

    @Composable
    private fun LookStep() {
        val picture by AppBackground.state.collectAsStateWithLifecycle()
        Preview()
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PixelButton(onClick = ::pickPicture, enabled = !loading, modifier = Modifier.weight(1f)) {
                Icon(painterResource(R.drawable.ic_image_24dp), contentDescription = null, modifier = Modifier.size(24.dp))
                Text(stringResource(R.string.background_gallery), maxLines = 1)
            }
            PixelButton(onClick = ::clearPicture, enabled = picture.file != null && !loading, color = LocalPixelColors.current.pink, modifier = Modifier.weight(1f)) {
                Icon(painterResource(R.drawable.ic_delete_24dp), contentDescription = null, modifier = Modifier.size(24.dp))
                Text(stringResource(R.string.background_clear), maxLines = 1)
            }
        }
        PixelCard {
            Column {
                SettingsSwitchItem(
                    title = stringResource(R.string.background_theme),
                    summary = stringResource(
                        if (picture.file != null && picture.seed == null) R.string.background_theme_grey else R.string.background_theme_hint
                    ),
                    checked = picture.useImageColor,
                    enabled = picture.file != null && picture.seed != null,
                    onCheckedChange = AppBackground::setUseImageColor
                )
                SettingsMenuItem(
                    icon = painterResource(R.drawable.ic_link_24dp),
                    title = stringResource(R.string.setup_look_more),
                    onClick = { startActivity(Intent(this@SetupActivity, BackgroundActivity::class.java)) }
                )
            }
        }
    }

    @Composable
    private fun TextStep() {
        val font by ThemeManager.font.collectAsStateWithLifecycle()
        val size by ThemeManager.textSize.collectAsStateWithLifecycle()
        Preview()
        Header(R.string.setup_font)
        Choices(AppFont.entries, { it == font }, ThemeManager::setFont) {
            val style = MaterialTheme.typography.bodyLarge
            Column {
                Text(stringResource(R.string.font_sample), style = style.copy(fontFamily = it.family, fontSize = style.fontSize * (it.scale / font.scale)))
                Text(stringResource(it.label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Header(R.string.setup_text_size)
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ThemeManager.TEXT_SIZES.forEach { percent ->
                PixelButton(
                    onClick = { ThemeManager.setTextSize(percent) },
                    color = if (percent == size) LocalPixelColors.current.gold else MaterialTheme.colorScheme.surface,
                    contentColor = if (percent == size) LocalPixelColors.current.onAccent else MaterialTheme.colorScheme.onSurface,
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    modifier = Modifier.weight(1f)
                ) { Text("$percent%", maxLines = 1) }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Header(@StringRes text: Int) =
    Text(stringResource(text), Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.titleMedium)

/** One block for each step, like a loading bar of an old game. */
@Composable
private fun Progress(at: Int, count: Int) {
    val pixel = LocalPixelColors.current
    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(count) {
            Box(
                Modifier
                    .weight(1f)
                    .height(12.dp)
                    .background(if (it <= at) pixel.gold else MaterialTheme.colorScheme.surfaceVariant)
                    .border(pixelBorder())
            )
        }
    }
}

@Composable
private fun <T> Choices(options: List<T>, isChosen: (T) -> Boolean, onChoose: (T) -> Unit, label: @Composable (T) -> Unit) = PixelCard {
    Column {
        options.forEach { option ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(isChosen(option), role = Role.RadioButton) { onChoose(option) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                RadioButton(selected = isChosen(option), onClick = null)
                label(option)
            }
        }
    }
}

@Composable
private fun Permission(
    @DrawableRes icon: Int, @StringRes title: Int, @StringRes hint: Int, isGranted: Boolean, @StringRes action: Int = R.string.setup_allow, onAsk: () -> Unit
) = PixelCard {
    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(28.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (isGranted) Text(stringResource(R.string.setup_granted), color = LocalPixelColors.current.ping)
        else PixelButton(onClick = onAsk, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(stringResource(action), maxLines = 1) }
    }
}

/** A small picture of something else; a screen reader names it and passes on. */
@Composable
private fun Picture(content: @Composable ColumnScope.() -> Unit) {
    val name = stringResource(R.string.setup_preview)
    val picture by AppBackground.state.collectAsStateWithLifecycle()
    val pixel = LocalPixelColors.current
    Box(
        Modifier
            .padding(horizontal = 40.dp, vertical = 6.dp)
            .fillMaxWidth()
            .background(pixel.page)
            .clipToBounds()
            .clearAndSetSemantics { contentDescription = name }
    ) {
        picture.file?.let { AppBackgroundImage(it, pixel.page, picture.dim / 100f, Modifier.matchParentSize()) }
        Column(Modifier.border(pixelBorder()).padding(3.dp), content = content)
    }
}

/** The main screen in small. It is made of the real parts, so every choice shows at once. */
@Composable
private fun Preview() = Picture {
    val pixel = LocalPixelColors.current
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .background(scheme.surface)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(painterResource(R.drawable.ic_menu_24dp), contentDescription = null, modifier = Modifier.size(20.dp))
        Text(stringResource(R.string.app_name).uppercase(), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMedium, color = scheme.primary)
    }
    listOf("Neko VN 1" to 86L, "Neko VN 2" to 142L).forEachIndexed { index, (name, delay) ->
        PixelPanel(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 3.dp),
            color = if (index == 0) scheme.primaryContainer else scheme.surface,
            borderColor = if (index == 0) scheme.secondary else pixel.ink,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = if (index == 0) scheme.onPrimaryContainer else scheme.onSurface)
                DelayTag(delay)
            }
        }
    }
    PixelPanel(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 5.dp),
        contentPadding = PaddingValues(6.dp)
    ) {
        Column {
            Text(stringResource(R.string.main_status_off), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Sample(stringResource(R.string.main_test), pixel.sky, Modifier.weight(1f))
                Sample(stringResource(R.string.main_connect), pixel.gold, Modifier.weight(1.5f))
            }
        }
    }
}

@Composable
private fun Sample(text: String, color: Color, modifier: Modifier) = PixelPanel(modifier, color = color, solid = true, contentPadding = PaddingValues(5.dp)) {
    Text(text, Modifier.align(Alignment.Center), style = MaterialTheme.typography.bodySmall, color = LocalPixelColors.current.onAccent, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** What a notification of the app looks like. */
@Composable
private fun NotificationPreview() = Picture {
    PixelPanel(Modifier.fillMaxWidth().padding(8.dp), contentPadding = PaddingValues(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(R.drawable.ic_stat_proxy), contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(24.dp))
            Column {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.auto_on_mobile), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
