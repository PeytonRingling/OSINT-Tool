package vip.ringling.recon.ui.cases

import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import vip.ringling.recon.ui.signal.SegmentedControl
import vip.ringling.recon.ui.theme.ReconTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vip.ringling.recon.data.PdfWriter
import vip.ringling.recon.domain.CaseReport
import vip.ringling.recon.domain.CaseTargetState
import vip.ringling.recon.domain.InputDetector
import vip.ringling.recon.domain.ScanInput
import vip.ringling.recon.ui.ReconActions

/** Cases list (phone). Large screens use [vip.ringling.recon.ui.cases.CasesWorkspace]. */
@Composable
fun CasesRoute(pad: PaddingValues, newCaseSignal: Int, onOpen: (String) -> Unit) {
    val vm: CasesViewModel = hiltViewModel()
    val st by vm.state.collectAsStateWithLifecycle()
    var showNew by rememberSaveable { mutableStateOf(false) }
    var showWatch by rememberSaveable { mutableStateOf(false) }
    val askNotifications = rememberNotificationRequest()
    var handledSignal by rememberSaveable { mutableStateOf(newCaseSignal) }
    LaunchedEffect(newCaseSignal) { if (newCaseSignal != handledSignal) { handledSignal = newCaseSignal; showNew = true } }
    if (showNew) NewCaseDialog(onDismiss = { showNew = false }, onCreate = { name -> showNew = false; vm.create(name, null, onOpen) })
    if (showWatch) AddWatchDialog(onDismiss = { showWatch = false }, onAdd = { vm.addWatch(it); askNotifications(); showWatch = false })
    CasesScreen(st, CasesActions(onOpen = { onOpen(it.file.id) }, onNewCase = { showNew = true }, onAddWatch = { showWatch = true }, onRemoveWatch = vm::removeWatch), contentPadding = pad)
}

@Composable
fun CaseDetailRoute(
    pad: PaddingValues, actions: ReconActions, onBack: () -> Unit, onChanges: (String) -> Unit,
    onOpenScan: (CaseTargetState) -> Unit, onRun: (String) -> Unit, wide: Boolean = false, onRescan: (List<ScanInput>) -> Unit = {},
) {
    val vm: CaseDetailViewModel = hiltViewModel()
    val st by vm.state.collectAsStateWithLifecycle()
    val c = st.case ?: return
    var dialog by rememberSaveable { mutableStateOf("") }
    val stamp = remember { java.time.LocalDate.now().toString() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var inlineFilter by rememberSaveable(c.file.id) { mutableStateOf(ChangeFilter.ALL) }
    fun report() = if (actions.redacted) CaseReport.summary(c.file.targets.size, c.events) else CaseReport.markdown(c.file, c.states, c.events, c.pivots, stamp)
    fun cover(): PdfWriter.Cover {
        val exposure = vip.ringling.recon.domain.CaseLogic.exposure(c.states)
        val edges = vip.ringling.recon.domain.CaseLogic.edges(c.states.map { it.target }).count { it.kind != vip.ringling.recon.domain.EdgeKind.NONE }
        return PdfWriter.Cover(
            "Recon // Dossier", c.file.name, "${c.states.size} target${if (c.states.size == 1) "" else "s"} · generated $stamp",
            exposure?.toString(), if (exposure != null) "Case exposure · ${vip.ringling.recon.domain.Exposure.headline(exposure)}" else "",
            listOfNotNull("Status: ${vip.ringling.recon.domain.CaseLogic.status(c.states).label}", if (edges > 0) "$edges link${if (edges == 1) "" else "s"} between targets (shared handles or domains)" else null, "${c.events.size} recorded scan${if (c.events.size == 1) "" else "s"}"),
            "Compiled on-device from public sources and stored scans. Matching names or handles do not prove the same person.",
        )
    }
    when (dialog) {
        "notebook" -> Notebook(vm, actions.saveFile) { dialog = "" }
        "add" -> AddTargetDialog({ dialog = "" }, vm::addTarget)
        "tags" -> EditTagsDialog(c.file.tags, { dialog = "" }) { vm.setTags(it); dialog = "" }
        "rename" -> RenameCaseDialog(c.file.name, { dialog = "" }) { vm.rename(it); dialog = "" }
        "delete" -> ConfirmDialog("Delete ${c.file.name}?", "Removes the case, targets, notes and private notebook. The scans themselves stay in the Log.", "Delete", { dialog = "" }) { dialog = ""; vm.delete(onBack) }
    }
    CaseDetailScreen(
        c, st.tab,
        CaseDetailActions(
            redacted = actions.redacted,
            onBack = onBack, onTab = { t -> if (t == CaseTab.CHANGES && !wide) onChanges(vm.caseId) else vm.setTab(t) }, onOpenTarget = onOpenScan, onAddTarget = { dialog = "add" },
            onRemoveTarget = vm::removeTarget,
            onRunPivot = { p ->
                InputDetector.detect(p.query)?.let { vm.addTarget(it, InputDetector.normalize(p.query, it)) }
                onRun(p.query)
            },
            onNotebook = { dialog = "notebook" },
            onAddNote = vm::addNote, onDeleteNote = { vm.deleteNote(it.id) },
            onSaveMarkdown = { actions.saveFile(if (actions.redacted) "recon-summary.md" else "recon-case-${c.file.name.lowercase().replace(Regex("[^a-z0-9]+"), "-")}-$stamp.md", report().toByteArray()) },
            onSavePdf = { actions.saveFile(if (actions.redacted) "recon-summary.pdf" else "recon-case-${c.file.name.lowercase().replace(Regex("[^a-z0-9]+"), "-")}-$stamp.pdf", if (actions.redacted) PdfWriter.fromMarkdown(report()) else PdfWriter.fromMarkdown(report(), cover())) },
            onShareSummary = { actions.shareText("Recon case summary", CaseReport.summary(c.file.targets.size, c.events)) },
            onShare = { actions.shareText("Recon case report", report()) },
            onSaveEvidence = { if (!actions.redacted) scope.launch { vm.evidenceZip(report())?.let { (name, zip) -> actions.saveFile(name, zip) } } },
            onRescan = { onRescan(c.file.targets.map { ScanInput(it.value, it.type) }) },
            onTags = { dialog = "tags" },
            onExpand = {
                // Follow the leads this case has found, one level deep: add each as a target (max 8 new) and scan them.
                val have = c.file.targets.map { it.key }.toSet()
                val leads = c.pivots.asSequence().mapNotNull { p -> InputDetector.detect(p.query)?.let { t -> ScanInput(InputDetector.normalize(p.query, t), t) } }
                    .filter { !it.type.countsOnly && it.type != vip.ringling.recon.domain.InputType.IMAGE && "${it.type.name}:${it.raw}" !in have }.distinctBy { it.type to it.raw }.take(8).toList()
                vm.addTargets(leads); onRescan(leads)
            }, onRename = { dialog = "rename" }, onDelete = { dialog = "delete" }, onChanges = { onChanges(vm.caseId) },
        ),
        contentPadding = pad,
        graphHeight = if (wide) 380.dp else 300.dp,
        changesContent = if (wide) {
            {
                item { ExposurePanel(c) }
                item {
                    SegmentedControl(ChangeFilter.entries.map { it.label }, inlineFilter.ordinal,
                        { inlineFilter = ChangeFilter.entries[it] }, Modifier.padding(top = 12.dp))
                }
                item {
                    androidx.compose.material3.TextButton(onClick = {
                        actions.shareText("Recon case changes", CaseReport.timeline(c.events.filtered(inlineFilter), actions.redacted))
                    }) { Text(if (actions.redacted) "Share filtered counts" else "Share filtered timeline") }
                }
                timelineRows(c.events, System.currentTimeMillis(), inlineFilter)
            }
        } else null,
    )
}

@Composable
fun CaseTimelineRoute(pad: PaddingValues, actions: ReconActions, onBack: () -> Unit) {
    val vm: CaseDetailViewModel = hiltViewModel()
    val st by vm.state.collectAsStateWithLifecycle()
    val c = st.case ?: return
    var filter by rememberSaveable { mutableStateOf(ChangeFilter.ALL) }
    CaseTimelineScreen(
        c, filter, { filter = it }, onBack,
        onExport = { actions.shareText("Recon case changes", CaseReport.timeline(c.events.filtered(filter), actions.redacted)) },
        now = System.currentTimeMillis(), contentPadding = pad,
    )
}

/** Cases on large screens: 280dp list pane + the selected case's canvas (link graph, then Targets/Pivots/Notes/Changes below). Selection lives in the route ("cases/{id}"). */
@Composable
fun CasesWorkspace(pad: PaddingValues, newCaseSignal: Int, selectedId: String?, onSelect: (String) -> Unit, detail: @Composable () -> Unit) {
    val vm: CasesViewModel = hiltViewModel()
    val st by vm.state.collectAsStateWithLifecycle()
    val sig = ReconTheme.signal
    var showNew by rememberSaveable { mutableStateOf(false) }
    var showWatch by rememberSaveable { mutableStateOf(false) }
    val askNotifications = rememberNotificationRequest()
    var handledSignal by rememberSaveable { mutableStateOf(newCaseSignal) }
    LaunchedEffect(newCaseSignal) { if (newCaseSignal != handledSignal) { handledSignal = newCaseSignal; showNew = true } }
    if (showNew) NewCaseDialog(onDismiss = { showNew = false }, onCreate = { name -> showNew = false; vm.create(name, null, onSelect) })
    if (showWatch) AddWatchDialog(onDismiss = { showWatch = false }, onAdd = { vm.addWatch(it); askNotifications(); showWatch = false })
    var pane by rememberSaveable { mutableStateOf(280f) }
    val density = LocalDensity.current.density
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.width(pane.dp).fillMaxSize().border(1.dp, sig.hairline)) {
            CasesScreen(st, CasesActions(onOpen = { onSelect(it.file.id) }, onNewCase = { showNew = true }, onAddWatch = { showWatch = true }, onRemoveWatch = vm::removeWatch), contentPadding = pad, selectedId = selectedId, compact = true)
        }
        Box(Modifier.width(22.dp).fillMaxHeight().semantics { contentDescription = "Drag to resize case list" }
            .draggable(rememberDraggableState { pane = (pane + it / density).coerceIn(246f, 380f) }, Orientation.Horizontal),
            contentAlignment = Alignment.Center) {
            Box(Modifier.width(4.dp).height(54.dp).background(sig.muted))
        }
        Box(Modifier.weight(1f).fillMaxSize()) {
            if (selectedId == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Select a case", color = sig.muted) } else detail()
        }
    }
}
