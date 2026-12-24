package vip.ringling.recon.ui.phone

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vip.ringling.recon.domain.BreachedApp
import vip.ringling.recon.domain.FlaggedApp
import vip.ringling.recon.domain.GrantRow
import vip.ringling.recon.domain.PhoneReport
import vip.ringling.recon.domain.PhoneSetting
import vip.ringling.recon.domain.Power
import vip.ringling.recon.domain.SettingCheck
import vip.ringling.recon.ui.guides.GuideRow
import vip.ringling.recon.ui.signal.BracketPanel
import vip.ringling.recon.ui.signal.HairPanel
import vip.ringling.recon.ui.signal.SignalButton
import vip.ringling.recon.ui.signal.SignalLabel
import vip.ringling.recon.ui.signal.StatusTag
import vip.ringling.recon.ui.signal.SubHeader
import vip.ringling.recon.ui.signal.Tone
import vip.ringling.recon.ui.theme.ReconTheme
import vip.ringling.recon.ui.theme.ReconType

class PhoneActions(
    val onApp: (String) -> Unit = {}, val onAccess: (Power) -> Unit = {}, val onSetting: (PhoneSetting) -> Unit = {}, val onKnown: (FlaggedApp, Boolean) -> Unit = { _, _ -> },
    val onCompare: () -> Unit = {}, val onSpied: () -> Unit = {}, val onRetry: () -> Unit = {},
)

@Composable
fun PhoneRoute(pad: PaddingValues, onBack: () -> Unit, onSpied: () -> Unit) {
    val vm: PhoneViewModel = hiltViewModel()
    val st by vm.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    LifecycleResumeEffect(Unit) { vm.refresh(); onPauseOrDispose { } }
    PhoneScreen(
        st, PhoneActions(
            onApp = { ctx.openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$it".toUri())) },
            onAccess = { ctx.openSettings(Intent(if (it == Power.SCREEN) Settings.ACTION_ACCESSIBILITY_SETTINGS else Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
            onSetting = { s ->
                ctx.openSettings(Intent(when (s) { PhoneSetting.LOCK -> Settings.ACTION_SECURITY_SETTINGS; PhoneSetting.UPDATE -> "android.settings.SYSTEM_UPDATE_SETTINGS"; PhoneSetting.DEBUGGING -> Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS }))
            },
            onKnown = vm::setKnown, onCompare = vm::compare, onSpied = onSpied, onRetry = vm::refresh,
        ), onBack, contentPadding = pad,
    )
}

/** Not every phone has every settings page; the main one always exists. */
private fun Context.openSettings(i: Intent) {
    if (runCatching { startActivity(i) }.isFailure) runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
}

/** What this phone's apps and settings give away. Everything is read here and shown here. */
@Composable
fun PhoneScreen(state: PhoneUiState, actions: PhoneActions, onBack: () -> Unit, modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues()) {
    val sig = ReconTheme.signal
    val r = state.report
    var showKnown by rememberSaveable { mutableStateOf(false) }
    Box(modifier.fillMaxSize().background(sig.ground), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 720.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "header") { SubHeader("Read on this phone, never sent", "Phone check-up", onBack) }
            if (state.failed) item(key = "failed") {
                Column(Modifier.padding(horizontal = 4.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (r == null) "Couldn\u2019t read this phone\u2019s apps, so nothing was checked." else "Couldn\u2019t check again. This is the result from before.", color = sig.alertText, style = MaterialTheme.typography.bodyMedium)
                    SignalButton("Try again", actions.onRetry, Modifier.fillMaxWidth())
                }
            }
            if (r == null) { if (!state.failed) item(key = "wait") { Text("Looking at your apps\u2026", color = sig.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(4.dp)) }; return@LazyColumn }
            item(key = "summary") { Summary(r) }
            item(key = "spied") { GuideRow("Think someone is watching this phone?", "Read this before you remove anything: they may notice", actions.onSpied, alert = true) }
            if (r.toReview.isNotEmpty()) {
                item(key = "apps") { SignalLabel("Apps to look at \u00b7 ${r.toReview.size}", Modifier.padding(top = 6.dp, start = 2.dp)) }
                items(r.toReview, key = { "a-${it.app.id}" }) { AppCard(it, state.canMark, actions) }
            }
            item(key = "settings") { SignalLabel("Settings", Modifier.padding(top = 6.dp, start = 2.dp)) }
            item(key = "settings-list") { HairPanel(Modifier.fillMaxWidth()) { Column { r.settings.forEachIndexed { i, s -> if (i > 0) Line(); SettingRow(s, actions.onSetting) } } } }
            if (r.grants.isNotEmpty()) {
                item(key = "grants") { SignalLabel("What your apps may use", Modifier.padding(top = 6.dp, start = 2.dp)) }
                item(key = "grants-list") { HairPanel(Modifier.fillMaxWidth()) { Column { r.grants.forEachIndexed { i, g -> if (i > 0) Line(); GrantLine(g, actions.onApp) } } } }
            }
            item(key = "breached") { SignalLabel("Breached services", Modifier.padding(top = 6.dp, start = 2.dp)) }
            breached(state.breaches, actions)
            if (r.known.isNotEmpty()) {
                item(key = "known") { SignalButton(if (showKnown) "Hide apps you know" else "Apps you know \u00b7 ${r.known.size}", { showKnown = !showKnown }, Modifier.fillMaxWidth()) }
                if (showKnown) items(r.known, key = { "k-${it.app.id}" }) { AppCard(it, state.canMark, actions) }
            }
            item(key = "note") { Text("Apps that came with the phone are left out. Android decides what Recon can see, and spyware can be built to hide, so a clean result isn\u2019t proof.", color = sig.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 4.dp)) }
        }
    }
}

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().height(1.dp).background(ReconTheme.signal.hairline))

@Composable
private fun Summary(r: PhoneReport) {
    val sig = ReconTheme.signal
    val fresh = r.toReview.count { it.isNew }
    val risky = r.toReview.any { it.risky } || r.settings.any { it.risky }
    BracketPanel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("${r.open}", color = if (r.open == 0) sig.safeText else if (risky) sig.alertText else sig.text, style = ReconType.numeral.copy(fontSize = 56.sp, lineHeight = 52.sp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(when (r.open) { 0 -> "Nothing to look at"; 1 -> "thing to look at"; else -> "things to look at" }, color = sig.text, style = MaterialTheme.typography.titleMedium)
                Text(if (fresh > 0) "$fresh new since your last check-up" else "Most have a good reason. Check that you know each one.".takeIf { r.toReview.isNotEmpty() } ?: "No app stands out.", color = if (fresh > 0) sig.signal else sig.muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppCard(a: FlaggedApp, canMark: Boolean, actions: PhoneActions) {
    val sig = ReconTheme.signal
    HairPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.app.label, color = if (a.risky && !a.known) sig.alertText else sig.text, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(a.app.id, color = sig.muted, style = ReconType.value.copy(fontSize = 11.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (a.isNew && !a.known) StatusTag("New", Tone.SIGNAL)
                if (a.risky && !a.known) StatusTag("Unusual", Tone.ALERT)
            }
            a.powers.forEach { Text(it.text, color = sig.text, style = MaterialTheme.typography.bodyMedium) }
            if (a.app.grants.isNotEmpty()) Text("Also allowed: " + a.app.grants.sorted().joinToString { it.label.lowercase() }, color = sig.muted, style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                a.powers.firstOrNull { it == Power.SCREEN || it == Power.NOTIFICATIONS }?.let { p -> SignalButton("Change access", { actions.onAccess(p) }) }
                SignalButton("App settings", { actions.onApp(a.app.id) })
                if (canMark) SignalButton(if (a.known) "Look at it again" else "I know it", { actions.onKnown(a, !a.known) })
            }
        }
    }
}

@Composable
private fun SettingRow(s: SettingCheck, onOpen: (PhoneSetting) -> Unit) {
    val sig = ReconTheme.signal
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Open settings") { onOpen(s.setting) }.heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(if (s.ok) sig.safe else if (s.risky) sig.alert else sig.info))
        Column(Modifier.weight(1f)) {
            Text(s.title, color = if (s.risky) sig.alertText else sig.text, style = MaterialTheme.typography.titleSmall)
            Text(s.text, color = sig.muted, style = MaterialTheme.typography.bodySmall)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = sig.muted)
    }
}

@Composable
private fun GrantLine(g: GrantRow, onApp: (String) -> Unit) {
    val sig = ReconTheme.signal
    var open by rememberSaveable(g.grant.name) { mutableStateOf(false) }
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Hide apps" else "Show apps") { open = !open }.heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(g.grant.label, color = sig.text, style = MaterialTheme.typography.titleSmall)
                Text(g.apps.take(3).joinToString { it.label } + if (g.apps.size > 3) " and ${g.apps.size - 3} more" else "", color = sig.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("${g.apps.size}", color = sig.text, style = ReconType.value)
            Icon(if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, tint = sig.muted)
        }
        if (open) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp)) {
            g.apps.forEach { a ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = "Open app settings") { onApp(a.id) }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(a.label, Modifier.weight(1f), color = sig.text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = sig.muted, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.breached(state: AppBreaches, actions: PhoneActions) {
    if (state !is AppBreaches.Ready) {
        item(key = "compare") {
            val sig = ReconTheme.signal
            HairPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (state is AppBreaches.Failed) "Couldn\u2019t load the breach list, so nothing was compared." else "See which of your apps belong to a service that was breached. Recon downloads the public list and compares it here; your apps aren\u2019t sent.",
                        color = if (state is AppBreaches.Failed) sig.alertText else sig.muted, style = MaterialTheme.typography.bodyMedium,
                    )
                    SignalButton(if (state is AppBreaches.Loading) "Comparing\u2026" else if (state is AppBreaches.Failed) "Try again" else "Compare my apps", actions.onCompare, Modifier.fillMaxWidth(), enabled = state !is AppBreaches.Loading)
                }
            }
        }
        return
    }
    if (state.apps.isEmpty()) { item(key = "none") { Text("None of your apps belong to a listed service. Apps published under another name can\u2019t be matched.", color = ReconTheme.signal.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 4.dp)) }; return }
    item(key = "breached-list") { HairPanel(Modifier.fillMaxWidth()) { Column { state.apps.forEachIndexed { i, b -> if (i > 0) Line(); BreachedRow(b) } } } }
    item(key = "breached-note") { Text("The service was breached, which doesn\u2019t prove your account was. Scan the e-mail address you use there to find out.", color = ReconTheme.signal.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 4.dp)) }
}

@Composable
private fun BreachedRow(b: BreachedApp) {
    val sig = ReconTheme.signal
    val last = b.breaches.first()
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(b.app.label, color = sig.text, style = MaterialTheme.typography.titleSmall)
        val day = last.finding.facts.firstOrNull { it.label == BREACH_DATE }?.value
        Text(listOfNotNull(b.service, day, "${b.breaches.size} breaches".takeIf { b.breaches.size > 1 }).joinToString(" \u00b7 "), color = sig.muted, style = MaterialTheme.typography.bodySmall)
        if (last.finding.tags.isNotEmpty()) Text("Leaked: " + last.finding.tags.take(4).joinToString { it.lowercase() } + if (last.finding.tags.size > 4) " and ${last.finding.tags.size - 4} more" else "", color = if (last.finding.hotTags.isNotEmpty()) sig.alertText else sig.muted, style = MaterialTheme.typography.bodySmall)
    }
}

private const val BREACH_DATE = "Breach date"
