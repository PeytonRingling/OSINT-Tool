package vip.ringling.recon.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import vip.ringling.recon.domain.ModuleStatus
import vip.ringling.recon.ui.components.LocalSharedScopes
import vip.ringling.recon.ui.components.LocalUserLocation
import vip.ringling.recon.ui.map.LocalMapLayer
import vip.ringling.recon.ui.map.MapLayerState
import vip.ringling.recon.ui.components.SharedScopes
import vip.ringling.recon.ui.detail.FindingDetail
import vip.ringling.recon.data.update.UpdateState
import vip.ringling.recon.domain.Finding
import vip.ringling.recon.domain.ScanRecord
import vip.ringling.recon.ui.settings.SettingsActions
import vip.ringling.recon.ui.settings.SettingsScreen
import vip.ringling.recon.ui.settings.SettingsViewModel
import vip.ringling.recon.ui.theme.ReconMotion
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.signal.Tab
import vip.ringling.recon.ui.signal.ReconBottomBar
import vip.ringling.recon.ui.signal.ReconRail

@Composable
fun ReconRoot(vm: MainViewModel = hiltViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    ReconTheme(settings.themeMode, settings.dynamicColor) {
        val haptic = LocalHapticFeedback.current
        LaunchedEffect(Unit) {
            vm.scanCompleted.collect {
                if (vm.settings.value.haptics) haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            }
        }
        val me by vm.me.collectAsStateWithLifecycle()
        CompositionLocalProvider(LocalUserLocation provides me, vip.ringling.recon.ui.map.LocalPinMode provides (settings.pinMode to vm::setPinMode),
            vip.ringling.recon.ui.map.LocalMapHaptics provides settings.haptics,
            vip.ringling.recon.ui.map.LocalLight provides vip.ringling.recon.ui.map.MapLight(settings.streetLight, settings.satelliteLight, vm::setLight),
            LocalMapLayer provides MapLayerState(settings.mapSatellite, vm::setMapSatellite), vip.ringling.recon.ui.components.LocalOpsecImages provides settings.opsec) {
            val session by vip.ringling.recon.data.TemporarySession.database.collectAsStateWithLifecycle()
            androidx.compose.foundation.layout.Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                if (session != null) Text("Temporary session · End in System")
                androidx.compose.runtime.key(session) { ReconApp() }
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ReconApp() {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val main: MainViewModel = hiltViewModel(androidx.activity.compose.LocalActivity.current as androidx.activity.ComponentActivity)
    val preferences by main.settings.collectAsStateWithLifecycle()
    var systemPart by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<vip.ringling.recon.ui.settings.SysPart?>(null) }
    fun openSystem(part: vip.ringling.recon.ui.settings.SysPart) { systemPart = part; nav.goTab(Tab.SETTINGS) }
    val due = preferences.backupDue(System.currentTimeMillis())
    var reminded by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(due) {
        if (due && !reminded) {
            reminded = true
            if (snackbar.showSnackbar("Encrypted backup due", actionLabel = "Open System") == androidx.compose.material3.SnackbarResult.ActionPerformed) openSystem(vip.ringling.recon.ui.settings.SysPart.DATA)
        }
    }
    // A link shared into Recon opens the Lab's link inspector.
    val sharedLink by main.pendingLink.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(sharedLink) { if (sharedLink != null) nav.goTab(Tab.LAB) }
    // A shared picture opens its photo cleaner.
    val sharedPhoto by main.pendingPhoto.collectAsStateWithLifecycle()
    LaunchedEffect(sharedPhoto) { if (sharedPhoto != null) nav.goTab(Tab.LAB) }
    // A tapped notification.
    val openPage by main.openPage.collectAsStateWithLifecycle()
    LaunchedEffect(openPage) { openPage?.let { main.consumePage(); nav.navigate(it) { launchSingleTop = true } } }
    val actions = rememberReconActions(snackbar, redact = preferences.redactReports, onBackupSaved = main::backupSaved, onPivot = { q -> main.requestSearch(q); nav.goTab(Tab.HOME) }, onRunPaid = main::runPaid)
    val updateState by main.update.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { main.checkForUpdateQuietly() }
    LaunchedEffect((updateState as? UpdateState.Available)?.info?.build) {
        val u = updateState as? UpdateState.Available ?: return@LaunchedEffect
        val r = snackbar.showSnackbar("Update available: build ${u.info.build}", actionLabel = "View", withDismissAction = true)
        if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) openSystem(vip.ringling.recon.ui.settings.SysPart.APP)
    }
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val topLevel = Tab.entries.firstOrNull { it.route == currentRoute }
    var showLoadout by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    var pinInput by remember { androidx.compose.runtime.mutableStateOf<vip.ringling.recon.domain.ScanInput?>(null) }
    var newCaseFor by remember { androidx.compose.runtime.mutableStateOf<vip.ringling.recon.domain.ScanInput?>(null) }
    val pinCases: vip.ringling.recon.ui.cases.CasesViewModel = hiltViewModel(androidx.activity.compose.LocalActivity.current as androidx.activity.ComponentActivity)
    val radarVm: vip.ringling.recon.ui.radar.RadarViewModel = hiltViewModel(androidx.activity.compose.LocalActivity.current as androidx.activity.ComponentActivity)
    // Only the armed count is needed out here; collecting the whole state recomposed the app on every keystroke in the search box.
    val armed by radarVm.armed.collectAsStateWithLifecycle()
    // Shared text, selected text, mailto:/tel: links and the clipboard shortcut fill the Radar's search box (never searched on their own).
    val incomingText by main.prefill.collectAsStateWithLifecycle()
    LaunchedEffect(incomingText) { incomingText?.let { radarVm.prefill(it); main.consumePrefill(); nav.goTab(Tab.HOME) } }
    LaunchedEffect(Unit) {
        radarVm.events.collect { e ->
            when (e) {
                vip.ringling.recon.ui.radar.RadarEvent.OpenLive -> nav.navigate("results") { launchSingleTop = true }
                is vip.ringling.recon.ui.radar.RadarEvent.OpenRecord -> nav.navigate("results/${e.id}") { launchSingleTop = true }
            }
        }
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    pinInput?.let { input ->
        val pinState by pinCases.state.collectAsStateWithLifecycle()
        vip.ringling.recon.ui.cases.PinToCaseSheet(
            input.raw, input.type, pinState.cases,
            onPick = { c -> main.pin(c.file.id, input); pinInput = null; scope.launch { snackbar.showSnackbar("Pinned to ${c.file.name}") } },
            onNew = { newCaseFor = input; pinInput = null }, onDismiss = { pinInput = null },
        )
    }
    newCaseFor?.let { input ->
        vip.ringling.recon.ui.cases.NewCaseDialog(onDismiss = { newCaseFor = null }, onCreate = { name -> main.createCaseWith(name, input); newCaseFor = null })
    }
    val firstRun by main.firstRun.collectAsStateWithLifecycle()
    if (firstRun) vip.ringling.recon.ui.settings.WelcomeDialog(onSetupKeys = { main.dismissWelcome(); openSystem(vip.ringling.recon.ui.settings.SysPart.SOURCES) }, onSkip = main::dismissWelcome)
    val batch by main.batch.collectAsStateWithLifecycle()
    // Swiped away while running: the scans go on, and the sheet comes back with the results.
    var batchHidden by remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(batch.running) { batchHidden = false }
    if (batch.active && !batchHidden) vip.ringling.recon.ui.log.RescanSheet(batch, onClose = main::dismissBatch, onCancel = main::cancelBatch, onHide = { batchHidden = true }, onOpen = { id -> main.dismissBatch(); batchHidden = true; nav.navigate("results/$id") { launchSingleTop = true } })
    fun rescan(inputs: List<vip.ringling.recon.domain.ScanInput>) { batchHidden = false; main.rescanAll(inputs) }
    if (showLoadout) {
        val radarState by radarVm.state.collectAsStateWithLifecycle()
        vip.ringling.recon.ui.radar.LoadoutSheet(radarState.enabled, radarState.autoPick, radarVm::toggle, radarVm::setAuto, onDismiss = { showLoadout = false })
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth
        val expanded = width >= 840.dp
        val useRail = width >= 600.dp
        val content: @Composable (PaddingValues) -> Unit = { pad ->
            val tabletop = vip.ringling.recon.ui.signal.rememberTabletop()
            androidx.compose.runtime.CompositionLocalProvider(vip.ringling.recon.ui.signal.LocalTabletop provides tabletop) {
            Box(Modifier.fillMaxSize().imePadding()) {
            SharedTransitionLayout {
                NavHost(
                    nav, startDestination = Tab.HOME.route,
                    enterTransition = { fadeIn(tween(220)) },
                    exitTransition = { fadeOut(tween(160)) },
                    popEnterTransition = { fadeIn(tween(220)) },
                    popExitTransition = { fadeOut(tween(90)) },
                ) {
                    composable(Tab.HOME.route) {
                        RadarRoute(nav, expanded, pad, onStorage = { openSystem(vip.ringling.recon.ui.settings.SysPart.DATA) }, onLoadout = { showLoadout = true })
                    }
                    composable("results") { ResultsEntry(nav, actions, pad, expanded, null) { pinInput = it } }
                    composable("results/{id}") { entry -> ResultsEntry(nav, actions, pad, expanded, entry.arguments?.getString("id")) { pinInput = it } }
                    composable(Tab.HISTORY.route) {
                        val vm: vip.ringling.recon.ui.log.LogViewModel = hiltViewModel()
                        val st by vm.state.collectAsStateWithLifecycle()
                        vip.ringling.recon.ui.log.LogScreen(
                            st,
                            vip.ringling.recon.ui.log.LogActions(
                                onMode = vm::setMode,
                                onOpenTarget = { t -> if (t.isArea) radarVm.rerun(vip.ringling.recon.domain.ScanInput(t.value, t.type)) else nav.navigate("results/${t.latest.id}") { launchSingleTop = true } },
                                onOpenScan = { sn -> if (sn.isArea) radarVm.rerun(vip.ringling.recon.domain.ScanInput(sn.value, sn.type)) else nav.navigate("results/${sn.id}") { launchSingleTop = true } },
                                onDelete = { vm.deleteTarget(it) }, onClearAll = vm::clearAll, onUndoClear = vm::undoClear,
                                onPlan = { nav.navigate("plan") { launchSingleTop = true } }, onHistory = { t -> nav.openHistory(vip.ringling.recon.domain.ScanInput(t.value, t.type)) },
                                onQuery = vm::search, onFinding = { h -> nav.navigate("finding/${android.net.Uri.encode(h.finding.id)}?record=${android.net.Uri.encode(h.recordId)}") { launchSingleTop = true } },
                                onRescanAll = { rescan(st.targets.map { t -> vip.ringling.recon.domain.ScanInput(t.value, t.type) }) },
                            ),
                            contentPadding = pad,
                        )
                    }
                    composable(Tab.LAB.route) {
                        vip.ringling.recon.ui.lab.LabScreen(
                            hiltViewModel(),
                            vip.ringling.recon.ui.lab.LabActions(
                                onPivot = { q -> main.requestSearch(q); nav.goTab(Tab.HOME) }, onPasswords = { nav.navigate("passwords") { launchSingleTop = true } },
                                onGuides = { nav.navigate("guides") { launchSingleTop = true } }, onSave = actions.saveFile,
                            ),
                            incoming = vip.ringling.recon.ui.lab.LabIncoming(sharedLink, sharedPhoto) { main.consumeLink(); main.consumePhoto() }, contentPadding = pad,
                        )
                    }
                    composable(Tab.SETTINGS.route) {
                        val vm: SettingsViewModel = hiltViewModel()
                        val st by vm.state.collectAsStateWithLifecycle()
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        val scope = androidx.compose.runtime.rememberCoroutineScope()
                        // Backups are always encrypted with a passphrase; an older plaintext backup still imports without one.
                        var partial by remember { androidx.compose.runtime.mutableStateOf<vip.ringling.recon.data.BackupExport?>(null) }
                        fun saveBackup(file: vip.ringling.recon.data.BackupExport) {
                            actions.saveBackup("recon-backup-${java.time.LocalDate.now()}.recon", file.contents.toByteArray(), file.skipped > 0)
                        }
                        var exportPass by remember { androidx.compose.runtime.mutableStateOf(false) }
                        var importText by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
                        var importError by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
                        var plan by remember { androidx.compose.runtime.mutableStateOf<vip.ringling.recon.data.RestorePlan?>(null) }
                        var task by remember { androidx.compose.runtime.mutableStateOf<kotlinx.coroutines.Job?>(null) }
                        var progress by remember { androidx.compose.runtime.mutableStateOf("") }
                        fun work(label: String, block: suspend () -> Unit) {
                            progress = label
                            task = scope.launch {
                                try {
                                    block()
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (changed: vip.ringling.recon.data.ReviewChanged) {
                                    plan = changed.updated
                                } catch (_: vip.ringling.recon.data.BackupLimit) {
                                    scope.launch { snackbar.showSnackbar("Backup exceeds the 16 MiB limit.") }
                                } catch (_: Exception) {
                                    scope.launch { snackbar.showSnackbar("Could not open or restore this backup.") }
                                } finally { progress = "" }
                            }
                        }
                        suspend fun inspect(text: String, pass: CharArray?) {
                            val result = vm.preview(text, pass)
                            val error = result.exceptionOrNull()
                            if (error is vip.ringling.recon.data.BackupManager.PassphraseNeeded || error is vip.ringling.recon.data.BackupCrypto.WrongPassphrase) {
                                importText = text
                                importError = if (pass == null) null else error.message
                            } else {
                                importText = null
                                importError = null
                                plan = result.getOrThrow()
                            }
                        }
                        val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
                            if (uri != null) work("Reading and checking backup…") {
                                val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    requireNotNull(ctx.contentResolver.openInputStream(uri)).use { vip.ringling.recon.data.readBackup(it) }
                                }
                                inspect(text, null)
                            }
                        }
                        if (progress.isNotEmpty()) vip.ringling.recon.ui.signal.SignalAlert(
                            onDismissRequest = { task?.cancel() }, title = { Text(progress) },
                            text = { androidx.compose.material3.LinearProgressIndicator() },
                            confirmButton = { androidx.compose.material3.TextButton(onClick = { task?.cancel() }) { Text("Cancel") } },
                        )
                        plan?.let { preview ->
                            fun applyPlan(merge: Boolean) {
                                plan = null
                                work("Restoring backup…") {
                                    val summary = vm.restore(preview, merge).getOrThrow()
                                    scope.launch { snackbar.showSnackbar("Imported ${summary.scans} scans, ${summary.cases} cases, ${summary.watch} watches." +
                                        (if (summary.schedulingFailed) " Watch scheduling failed. Retry the import." else "") +
                                        (if (summary.marksFailed) " Your done marks could not be saved. Retry the import." else "")) }
                                }
                            }
                            vip.ringling.recon.ui.signal.SignalAlert(
                                onDismissRequest = { plan = null },
                                title = { Text(if (preview.refreshed) "Local records changed. Review again" else "Review backup") },
                                text = { Text(preview.description) },
                                dismissButton = { androidx.compose.material3.TextButton(onClick = { plan = null }) { Text("Cancel") } },
                                confirmButton = {
                                    androidx.compose.foundation.layout.Column {
                                        androidx.compose.material3.TextButton(onClick = { applyPlan(false) }) { Text("Import new only") }
                                        if (preview.conflicts > 0) androidx.compose.material3.TextButton(onClick = { applyPlan(true) }) { Text("Merge matching records") }
                                    }
                                },
                            )
                        }
                        if (exportPass) vip.ringling.recon.ui.settings.PassphraseDialog(
                            "Encrypt backup", "Scans, cases, notes, the watchlist and what you marked done are encrypted with this passphrase. You'll need it to restore.", confirm = true,
                            onDismiss = { exportPass = false },
                        ) { pass ->
                            exportPass = false
                            scope.launch {
                                try {
                                    val file = vm.encryptedBackup(pass)
                                    if (file.skipped == 0) saveBackup(file) else partial = file
                                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                    throw cancelled
                                } catch (_: vip.ringling.recon.data.BackupLimit) {
                                    snackbar.showSnackbar("Backup exceeds the 16 MiB restore limit. No file was written.")
                                } catch (_: Exception) {
                                    snackbar.showSnackbar("Could not prepare the backup. No file was written.")
                                }
                            }
                        }
                        partial?.let { file ->
                            vip.ringling.recon.ui.signal.SignalAlert(
                                onDismissRequest = { partial = null },
                                title = { Text("Incomplete backup") },
                                text = { Text("Skipped ${file.skipped} invalid records. They remain on this device. Save the remaining data?") },
                                confirmButton = { androidx.compose.material3.TextButton(onClick = {
                                    partial = null
                                    saveBackup(file)
                                }) { Text("Save remaining data") } },
                                dismissButton = { androidx.compose.material3.TextButton(onClick = { partial = null }) { Text("Cancel") } },
                            )
                        }
                        if (progress.isEmpty()) importText?.let { text ->
                            vip.ringling.recon.ui.settings.PassphraseDialog(
                                "Open backup", "This backup is encrypted. Enter the passphrase it was saved with.", confirm = false, error = importError,
                                onDismiss = { importText = null; importError = null },
                            ) { pass -> work("Decrypting and checking backup…") { inspect(text, pass) } }
                        }
                        SettingsScreen(
                            st,
                            SettingsActions(vm::setTheme, vm::setDynamic, vm::setHaptics, vm::setKey, vm::clearHistory, vm::checkUpdate, vm::installUpdate, vm::dismissUpdateError, vm::setProxyMode, vm::setProxyHost, vm::setProxyPort, vm::setAppLock,
                                onExportBackup = { exportPass = true },
                                onImportBackup = { picker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                                onTestRoute = vm::testRoute, onRetention = vm::setRetention, onAutoRescan = vm::setAutoRescan, onWipe = vm::wipeEverything, onOpsec = vm::setOpsec, onSecureScreen = vm::setSecureScreen, onReminders = vm::setReminders, onLockDelay = vm::setLockDelay, onWidget = vm::setWidget, onTemporary = { enabled -> radarVm.onQueryChange(""); vm.setTemporary(enabled) }, onRedaction = vm::setRedaction, onSites = { nav.navigate("settings/sites") },
                                onOpenLink = { u -> LinkOpener.openOrCopy(ctx, u)?.let { scope.launch { snackbar.showSnackbar(it) } } }, onTestKey = vm::testKey),
                            openPart = systemPart, onOpened = { systemPart = null }, contentPadding = pad,
                        )
                    }
                    composable(Tab.CASES.route) {
                        if (expanded) vip.ringling.recon.ui.cases.CasesWorkspace(pad, null, { id -> nav.navigate("cases/$id") }, nav::openWatchlist) {}
                        else vip.ringling.recon.ui.cases.CasesRoute(pad, nav::openWatchlist) { id -> nav.navigate("cases/$id") { launchSingleTop = true } }
                    }
                    composable("cases/{id}") { entry ->
                        val id = entry.arguments?.getString("id")
                        val detail: @Composable () -> Unit = {
                            vip.ringling.recon.ui.cases.CaseDetailRoute(
                                if (expanded) PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding()) else pad, actions,
                                onBack = { nav.back() }, onChanges = { cid -> nav.navigate("cases/$cid/changes") { launchSingleTop = true } },
                                onOpenScan = { st -> if (st.latest == null || st.isArea) radarVm.rerun(vip.ringling.recon.domain.ScanInput(st.target.value, st.target.type)) else nav.navigate("results/${st.latest!!.id}") { launchSingleTop = true } },
                                onRun = { q -> main.requestSearch(q) }, wide = expanded, onRescan = ::rescan,
                            )
                        }
                        if (expanded) {
                            vip.ringling.recon.ui.cases.CasesWorkspace(pad, id, { cid -> nav.navigate("cases/$cid") { popUpTo(Tab.CASES.route) } }, nav::openWatchlist, detail)
                        } else detail()
                    }
                    composable(vip.ringling.recon.ui.log.HistoryRoute.PATTERN, arguments = vip.ringling.recon.ui.log.HistoryRoute.arguments) {
                        vip.ringling.recon.ui.log.TargetHistoryRoute(pad, onBack = { nav.back() }, onOpen = { id -> nav.navigate("results/$id") { launchSingleTop = true } }, onRescan = radarVm::rerun)
                    }
                    composable("plan") {
                        vip.ringling.recon.ui.plan.PlanRoute(pad, onBack = { nav.back() }, onOpen = { i -> nav.navigate("finding/${android.net.Uri.encode(i.finding.id)}?record=${android.net.Uri.encode(i.recordId)}") { launchSingleTop = true } }, onGuides = { nav.navigate("guides") { launchSingleTop = true } }, onTwoStep = { nav.navigate("twostep") { launchSingleTop = true } })
                    }
                    composable("twostep") { vip.ringling.recon.ui.twostep.TwoStepRoute(pad, onBack = { nav.back() }, onOpenLink = actions.detail.onOpenUrl) }
                    composable("guides") { vip.ringling.recon.ui.guides.GuidesRoute(pad, onBack = { nav.back() }, onOpen = { nav.navigate("guides/$it") { launchSingleTop = true } }) }
                    composable("guides/{id}") { entry -> vip.ringling.recon.ui.guides.GuideRoute(entry.arguments?.getString("id"), pad, onBack = { nav.back() }, onOpenLink = actions.detail.onOpenUrl) }
                    composable("known") {
                        vip.ringling.recon.ui.known.KnownRoute(pad, onBack = { nav.back() }, onOpen = { s -> nav.navigate("finding/${android.net.Uri.encode(s.finding.id)}?record=${android.net.Uri.encode(s.recordId)}") { launchSingleTop = true } })
                    }
                    composable("watch") {
                        vip.ringling.recon.ui.watch.WatchRoute(pad, onBack = { nav.back() }, onOpen = nav::openHistory, askNotifications = vip.ringling.recon.ui.cases.rememberNotificationRequest())
                    }
                    composable("phone") { vip.ringling.recon.ui.phone.PhoneRoute(pad, onBack = { nav.back() }, onSpied = { nav.navigate("guides/spied") { launchSingleTop = true } }) }
                    composable("passwords") {
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        vip.ringling.recon.ui.passwords.PasswordAuditRoute(pad, onBack = { nav.back() }, onOpenLink = { u -> LinkOpener.openOrCopy(ctx, u)?.let { scope.launch { snackbar.showSnackbar(it) } } })
                    }
                    composable("cleanup") {
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        vip.ringling.recon.ui.cleanup.CleanupRoute(
                            pad, onBack = { nav.back() }, onOpen = { u -> LinkOpener.openOrCopy(ctx, u)?.let { scope.launch { snackbar.showSnackbar(it) } } },
                            onMessage = { scope.launch { snackbar.showSnackbar(it) } }, askNotifications = vip.ringling.recon.ui.cases.rememberNotificationRequest(),
                        )
                    }
                    composable("breaches") {
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        vip.ringling.recon.ui.breaches.BreachFeedRoute(pad, onBack = { nav.back() }, onRescan = ::rescan, onOpenLink = { u -> LinkOpener.openOrCopy(ctx, u)?.let { scope.launch { snackbar.showSnackbar(it) } } }, askNotifications = vip.ringling.recon.ui.cases.rememberNotificationRequest())
                    }
                    composable("settings/sites") { vip.ringling.recon.ui.settings.SitesRoute(pad, onBack = { nav.back() }) }
                    composable("cases/{id}/changes") { vip.ringling.recon.ui.cases.CaseTimelineRoute(pad, actions, onBack = { nav.back() }) }
                    composable("finding/{id}?record={record}", arguments = listOf(androidx.navigation.navArgument("record") { nullable = true; defaultValue = null })) {
                        val vm: DetailViewModel = hiltViewModel()
                        val f by vm.finding.collectAsStateWithLifecycle()
                        val handled by vm.handled.collectAsStateWithLifecycle()
                        val doneSteps by vm.doneSteps.collectAsStateWithLifecycle()
                        val revealFor by vm.revealTarget.collectAsStateWithLifecycle()
                        val reveal = vip.ringling.recon.ui.detail.rememberLeakReveal(hiltViewModel(), revealFor)
                        CompositionLocalProvider(LocalSharedScopes provides SharedScopes(this@SharedTransitionLayout, this)) {
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                                f?.let { FindingDetail(it, actions.detail.copy(onHandled = vm::setHandled, onStep = vm::setStep, onGuide = { nav.navigate("guides/$it") { launchSingleTop = true } }), onBack = { nav.back() }, contentPadding = pad, handled = handled, doneSteps = doneSteps, reveal = reveal) }
                            }
                        }
                    }
                }
            }
            }
            }
        }

        AppShell(
            selected = topLevel, useRail = useRail, snackbar = snackbar,
            onTab = { nav.goTab(it) }, armed = armed, onLoadout = { showLoadout = true }, content = content,
        )
    }
}

/** Bottom bar on phones, 72dp rail from 600dp up. Stateless so screenshot tests render the real thing. */
@Composable
fun AppShell(
    selected: Tab?,
    useRail: Boolean,
    snackbar: SnackbarHostState,
    onTab: (Tab) -> Unit,
    armed: Int = vip.ringling.recon.domain.ModuleId.entries.size,
    onLoadout: () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    if (useRail) {
        Row(Modifier.fillMaxSize()) {
            ReconRail(selected ?: Tab.HOME, onTab, armed, vip.ringling.recon.domain.ModuleId.entries.size, onLoadout)
            Scaffold(
                Modifier.weight(1f), containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbar) },
            ) { content(it) }
        }
    } else {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = { if (selected != null) ReconBottomBar(selected, onTab) },
        ) { content(it) }
    }
}

private fun NavHostController.goTab(tab: Tab) = navigate(tab.route) {
    popUpTo(Tab.HOME.route) { saveState = true }
    launchSingleTop = true
    // Radar is the start destination, so "restoring" it would bring back the results that were open on top of it instead of the radar itself.
    restoreState = tab != Tab.HOME
}

private fun NavHostController.openWatchlist() = navigate("watch") { launchSingleTop = true }

private fun NavHostController.openHistory(input: vip.ringling.recon.domain.ScanInput) = navigate(vip.ringling.recon.ui.log.HistoryRoute.of(input)) { launchSingleTop = true }

/** Back, once: a second tap while the screen is still sliding away must not close the one below it too (or leave an empty app). */
private fun NavHostController.back() {
    if (previousBackStackEntry != null && currentBackStackEntry?.lifecycle?.currentState == androidx.lifecycle.Lifecycle.State.RESUMED) popBackStack()
}

fun recordStatuses(r: vip.ringling.recon.domain.ScanRecord) =
    r.findings.map { it.module }.distinct().sortedBy { it.ordinal }.associateWith { ModuleStatus.DONE }

@Composable
private fun ResultsEntry(nav: NavHostController, actions: ReconActions, pad: PaddingValues, wide: Boolean, recordId: String?, onPin: (vip.ringling.recon.domain.ScanInput) -> Unit) {
    vip.ringling.recon.ui.results.ResultsRoute(
        pad, onBack = { nav.back() }, onFinding = { f -> nav.navigate("finding/${android.net.Uri.encode(f.id)}" + recordId?.let { "?record=${android.net.Uri.encode(it)}" }.orEmpty()) { launchSingleTop = true } },
        onExport = { st -> st.input?.let { actions.exportScan(it, st.findings) } }, onPin = { st -> st.input?.let(onPin) }, onPivot = actions.detail.onPivot, onHistory = nav::openHistory,
        onReport = { st -> st.input?.let { i -> val now = System.currentTimeMillis(); if (actions.redacted) actions.buildFile("recon-summary.pdf") { vip.ringling.recon.data.PdfWriter.fromMarkdown(redactedSummary(st.findings)) } else actions.buildFile(vip.ringling.recon.domain.ScanReport.fileName(i, now)) { vip.ringling.recon.data.PdfWriter.fromMarkdown(vip.ringling.recon.domain.ScanReport.markdown(i, st.findings, now), vip.ringling.recon.domain.ScanReport.cover(i, st.findings, now)) } } },
        wide = wide,
    )
}

@Composable
private fun RadarRoute(nav: NavHostController, expanded: Boolean, pad: PaddingValues, onStorage: () -> Unit, onLoadout: () -> Unit) {
    val main: MainViewModel = hiltViewModel(androidx.activity.compose.LocalActivity.current as androidx.activity.ComponentActivity)
    val vm: vip.ringling.recon.ui.radar.RadarViewModel = hiltViewModel(androidx.activity.compose.LocalActivity.current as androidx.activity.ComponentActivity)
    val st by vm.state.collectAsStateWithLifecycle()
    val standing by vm.standing.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val db by vip.ringling.recon.data.db.DbEncryption.statusFlow.collectAsStateWithLifecycle()
    var showPerson by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    if (showPerson) vip.ringling.recon.ui.radar.PersonSearchDialog(onSearch = { showPerson = false; vm.searchPerson(it) }, onDismiss = { showPerson = false })
    var showAddress by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    if (showAddress) vip.ringling.recon.ui.radar.AddressSearchDialog(onSearch = { q -> showAddress = false; vm.searchAddress(q) }, onDismiss = { showAddress = false })
    var showSeveral by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val batch by main.batch.collectAsStateWithLifecycle()
    if (showSeveral) vip.ringling.recon.ui.radar.ScanSeveralDialog(onScan = { list, name -> showSeveral = false; main.scanSeveral(list, name) }, onDismiss = { showSeveral = false }, busy = batch.running)
    val pickPhoto = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.analyzePhoto(it.toString()) } }
    vip.ringling.recon.ui.radar.RadarScreen(
        st,
        vip.ringling.recon.ui.radar.RadarActions(
            onQuery = vm::onQueryChange, onSubmit = vm::submit, onTarget = vm::open, onLoadout = onLoadout,
            onPhoto = { pickPhoto.launch(arrayOf("image/*")) }, onBreaches = { nav.navigate("breaches") { launchSingleTop = true } }, onPlan = { nav.navigate("plan") { launchSingleTop = true } }, onCleanup = { nav.navigate("cleanup") { launchSingleTop = true } }, onKnown = { nav.navigate("known") { launchSingleTop = true } }, onAddress = { showAddress = true }, onPerson = { showPerson = true }, onSeveral = { showSeveral = true },
            onStorageDetails = onStorage, onWatch = nav::openWatchlist, onPhone = { nav.navigate("phone") { launchSingleTop = true } }, onPasswords = { nav.navigate("passwords") { launchSingleTop = true } }, onGuides = { nav.navigate("guides") { launchSingleTop = true } }, onTwoStep = { nav.navigate("twostep") { launchSingleTop = true } },
        ),
        contentPadding = pad, wide = expanded,
        storage = vip.ringling.recon.data.PrivacyCheck.storageWarning(db), standing = standing, status = status,
    )
}

private fun <S> paneTransition(): androidx.compose.animation.AnimatedContentTransitionScope<S>.() -> androidx.compose.animation.ContentTransform = {
    (fadeIn(ReconMotion.effects()) + scaleIn(ReconMotion.spatial(), 0.96f)) togetherWith (fadeOut(tween(120)) + scaleOut(targetScale = 0.98f))
}

/** Two-pane layout for the unfolded Pixel Fold / tablets: fixed-width list, flexible detail. */
@Composable
fun ListDetail(list: @Composable () -> Unit, detail: @Composable () -> Unit) {
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.width(380.dp).fillMaxSize()) { list() }
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 720.dp).fillMaxSize()) { detail() }
        }
    }
}

private fun PaddingValues.listInsets() = PaddingValues(top = calculateTopPadding() + 12.dp, bottom = calculateBottomPadding() + 24.dp)
