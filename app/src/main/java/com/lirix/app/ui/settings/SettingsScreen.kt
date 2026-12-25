package com.lirix.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.lirix.app.ui.components.LirixIcons
import com.lirix.app.ui.components.softLine
import com.lirix.app.ui.theme.GolosTextFontFamily
import com.lirix.app.R
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import com.lirix.app.storage.AppDatabase
import com.lirix.app.storage.ThemePreferencesRepository
import com.lirix.app.ui.blacklist.BlacklistViewModel
import com.lirix.app.ui.i18n.findHostActivity
import com.lirix.app.ui.blacklist.BlacklistSettingsScreen
import com.lirix.app.ui.components.LanguageSelectionDialog
import com.lirix.app.ui.components.ThemeSelectionDialog
import com.lirix.app.ui.i18n.LanguageManager
import com.lirix.app.update.UpdateActivity
import com.lirix.app.ui.theme.LirixThemeTokens

/**
 * Reuses the existing persisted preferences, dialogs and blacklist screen without a media engine.
 * [onBack] is null for the hub tab, which has nothing to go back to.
 */
@Composable
fun SettingsContent(onBack: (() -> Unit)?) {
    val context = LocalContext.current
    val repository = remember(context.applicationContext) { ThemePreferencesRepository.getInstance(context) }
    val theme by repository.selectedTheme.collectAsState()
    val language by LanguageManager.language(context).collectAsState()
    val version = remember(context.applicationContext) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    var showTheme by rememberSaveable { mutableStateOf(false) }
    var showLanguage by rememberSaveable { mutableStateOf(false) }
    var blacklistOpen by rememberSaveable { mutableStateOf(false) }
    var showTrackData by rememberSaveable { mutableStateOf(false) }
    var hubOpen by rememberSaveable { mutableStateOf(false) }
    var sourcesOpen by rememberSaveable { mutableStateOf(false) }
    var showLrcHub by rememberSaveable { mutableStateOf(false) }
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }
    var showTransfer by rememberSaveable { mutableStateOf(false) }
    val lrcHub = remember(context.applicationContext) { com.lirix.app.feature.lrchub.LrcHubSettings.of(context) }
    val trackData = remember(context.applicationContext) { com.lirix.app.feature.metadata.TrackMetadataSettings.of(context) }
    val trackDataEnabled by trackData.enabled.collectAsState()
    val listScroll = rememberScrollState()
    BackHandler(enabled = blacklistOpen) { blacklistOpen = false }
    BackHandler(enabled = hubOpen) { hubOpen = false }
    BackHandler(enabled = sourcesOpen) { sourcesOpen = false }
    if (sourcesOpen) {
        val db = remember(context.applicationContext) { AppDatabase.getInstance(context) }
        val owner = context.findHostActivity() as ViewModelStoreOwner
        val viewModel = remember(owner, db) {
            ViewModelProvider(owner, com.lirix.app.ui.rules.SiteRulesViewModel.provideFactory(context.applicationContext, db))[com.lirix.app.ui.rules.SiteRulesViewModel::class.java]
        }
        Box(Modifier.fillMaxSize().background(LirixThemeTokens.colors.appBackground).testTag("settings-sources-screen")) {
            com.lirix.app.ui.rules.SiteRulesScreen(viewModel, onBack = { sourcesOpen = false })
        }
    } else if (hubOpen) {
        // The hub's view model (and its network client) exists only once this screen is opened (A1).
        val db = remember(context.applicationContext) { AppDatabase.getInstance(context) }
        val owner = context.findHostActivity() as ViewModelStoreOwner
        val versionCode = remember(context.applicationContext) {
            androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0)).toInt()
        }
        val viewModel = remember(owner, db) {
            ViewModelProvider(owner, com.lirix.app.ui.hub.RulesHubViewModel.provideFactory(context.applicationContext, db, versionCode))[com.lirix.app.ui.hub.RulesHubViewModel::class.java]
        }
        Box(Modifier.fillMaxSize().background(LirixThemeTokens.colors.appBackground).testTag("settings-hub-screen")) {
            com.lirix.app.ui.hub.RulesHubScreen(viewModel, onBack = { hubOpen = false })
        }
    } else if (blacklistOpen) {
        val db = remember(context.applicationContext) { AppDatabase.getInstance(context) }
        val owner = context.findHostActivity() as ViewModelStoreOwner
        val viewModel = remember(owner, db) { ViewModelProvider(owner, BlacklistViewModel.provideFactory(db))[BlacklistViewModel::class.java] }
        Box(Modifier.fillMaxSize().background(LirixThemeTokens.colors.appBackground)) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                .testTag("settings-blacklist-screen")) {
                BlacklistSettingsScreen(onBack = { blacklistOpen = false }, db = db, viewModel = viewModel)
            }
        }
    } else SettingsScreen(themeName = theme.title, languageName = stringResource(language.titleRes), version = version,
        onTheme = { showTheme = true }, onLanguage = { showLanguage = true },
        onUpdates = { UpdateActivity.open(context) }, onBlacklist = { blacklistOpen = true }, onBack = onBack,
        onRulesHub = { hubOpen = true },
        onSources = { sourcesOpen = true },
        scrollState = listScroll,
        trackDataState = stringResource(if (trackDataEnabled) R.string.track_data_on else R.string.track_data_off),
        onTrackData = { showTrackData = true },
        lrcHubState = lrcHubSettingsState(lrcHub),
        onLrcHub = { showLrcHub = true },
        onDiagnostics = { showDiagnostics = true },
        onTransfer = { showTransfer = true })
    if (showTrackData) TrackDataSettingsDialog(trackData) { showTrackData = false }
    if (showLrcHub) LrcHubSettingsDialog(lrcHub, onDismiss = { showLrcHub = false })
    if (showDiagnostics) DiagnosticsDialog(onDismiss = { showDiagnostics = false })
    if (showTransfer) LibraryTransferDialog(onDismiss = { showTransfer = false })
    if (showTheme) ThemeSelectionDialog(theme, { repository.setTheme(it) }, { showTheme = false })
    if (showLanguage) LanguageSelectionDialog(onDismiss = { showLanguage = false })
}

/**
 * Settings of the mockup: a plain list under accent group titles, one hairline per row, the state
 * of each setting under its name. No icons: the words are enough.
 */
@Composable
fun SettingsScreen(themeName: String, languageName: String, version: String,
    onTheme: () -> Unit, onLanguage: () -> Unit, onUpdates: () -> Unit, onBlacklist: () -> Unit, onBack: (() -> Unit)?,
    scrollState: ScrollState = rememberScrollState(),
    trackDataState: String? = null, onTrackData: (() -> Unit)? = null, onRulesHub: (() -> Unit)? = null,
    onSources: (() -> Unit)? = null,
    lrcHubState: String? = null, onLrcHub: (() -> Unit)? = null,
    onDiagnostics: (() -> Unit)? = null, onTransfer: (() -> Unit)? = null) {
    val colors = LirixThemeTokens.colors
    Scaffold(containerColor = colors.appBackground, contentColor = colors.textPrimary,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Row(Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .heightIn(min = 56.dp)
                .padding(start = if (onBack == null) 18.dp else 4.dp, end = 18.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("settings-back")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = colors.textSecondary)
                }
                Text(stringResource(R.string.settings_title), modifier = Modifier.weight(1f).semantics { heading() }.testTag("settings-title"),
                    style = HubTitleStyle, color = colors.textPrimary)
            }
        }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).testTag("settings-viewport"), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().verticalScroll(scrollState).padding(bottom = 16.dp)) {
                SettingsGroup(stringResource(R.string.settings_appearance))
                SettingsRow("theme", stringResource(R.string.menu_theme), themeName, onTheme)
                SettingsRow("language", stringResource(R.string.menu_language), languageName, onLanguage)
                SettingsGroup(stringResource(R.string.settings_lyrics))
                onSources?.let {
                    SettingsRow("sources", stringResource(R.string.sources_title), stringResource(R.string.sources_settings_subtitle), it)
                }
                onLrcHub?.let { SettingsRow("lrc-hub", stringResource(R.string.lrc_hub_title), lrcHubState, it) }
                onTrackData?.let { SettingsRow("track-data", stringResource(R.string.track_data_title), trackDataState, it) }
                onRulesHub?.let {
                    SettingsRow("rules-hub", stringResource(R.string.hub_title), stringResource(R.string.hub_settings_subtitle), it)
                }
                SettingsRow("blacklist", stringResource(R.string.menu_blacklist), null, onBlacklist)
                SettingsGroup(stringResource(R.string.settings_application))
                onTransfer?.let {
                    SettingsRow("transfer", stringResource(R.string.transfer_title), stringResource(R.string.transfer_settings_subtitle), it)
                }
                SettingsRow("updates", stringResource(R.string.settings_updates), stringResource(R.string.settings_version, version), onUpdates)
                onDiagnostics?.let {
                    SettingsRow("diagnostics", stringResource(R.string.diagnostics_title), stringResource(R.string.diagnostics_settings_subtitle), it)
                }
            }
        }
    }
}

/** Title of a hub page: «Медиатека», «Настройки». */
internal val HubTitleStyle = TextStyle(fontFamily = GolosTextFontFamily, fontSize = 25.sp, lineHeight = 30.sp,
    fontWeight = FontWeight.SemiBold, letterSpacing = (-0.02).em)
private val GroupStyle = TextStyle(fontFamily = GolosTextFontFamily, fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
private val RowTitleStyle = TextStyle(fontFamily = GolosTextFontFamily, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
private val RowNoteStyle = TextStyle(fontFamily = GolosTextFontFamily, fontSize = 13.5.sp, lineHeight = 18.sp)

@Composable
private fun SettingsGroup(title: String) {
    Text(title, modifier = Modifier.fillMaxWidth().semantics { heading() }.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 4.dp),
        style = GroupStyle, color = LirixThemeTokens.colors.accentPrimary)
}

@Composable
private fun SettingsRow(id: String, title: String, subtitle: String?, onClick: () -> Unit) {
    val colors = LirixThemeTokens.colors
    Row(Modifier.fillMaxWidth().testTag("settings-$id")
        .clickable(role = Role.Button, onClick = onClick)
        .drawBehind {
            val inset = 18.dp.toPx()
            val y = size.height - 0.5.dp.toPx()
            drawLine(colors.softLine, Offset(inset, y), Offset(size.width - inset, y), 1.dp.toPx())
        }
        .heightIn(min = 58.dp).padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, modifier = Modifier.fillMaxWidth().testTag("settings-$id-title"), style = RowTitleStyle, color = colors.textPrimary)
            subtitle?.let {
                Text(it, modifier = Modifier.fillMaxWidth().testTag("settings-$id-subtitle"), style = RowNoteStyle, color = colors.textSecondary)
            }
        }
        Spacer(Modifier.width(12.dp))
        Icon(LirixIcons.ChevronRight, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(18.dp))
    }
}
