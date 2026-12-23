package fr.audiopitx.companion.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.SettingsInputAntenna
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.audiopitx.companion.AppViewModel
import fr.audiopitx.companion.ServerViewModel
import kotlinx.coroutines.launch
import org.json.JSONObject

private data class Tab(val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab("Direct", Icons.Default.GraphicEq),
    Tab("Égaliseur", Icons.Default.Tune),
    Tab("Flux", Icons.Default.SettingsInputAntenna),
    Tab("Système", Icons.Default.Memory),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerScreen(vm: ServerViewModel, app: AppViewModel, onBack: () -> Unit) {
    val probe by vm.status.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val st = probe.status

    WhileVisible(vm) { vm.pollLoop() }
    LaunchedEffect(vm) { vm.messages.collect { snack.showSnackbar(it) } }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Dot(when { st == null -> Pal.faint; probe.error != null -> Pal.bad; else -> emitterState(st).color })
                        Column(Modifier.padding(start = 10.dp)) {
                            Text(vm.server.label(st?.obj("host")?.str("hostname")), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(vm.server.host, st?.str("version")?.let { "page $it" }).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = Pal.muted, maxLines = 1)
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(vm.server.baseUrl + "/"))) }) {
                        Icon(Icons.Default.OpenInBrowser, "Ouvrir la page web")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Pal.bg),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Pal.card) {
                TABS.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i, onClick = { tab = i },
                        icon = { Icon(t.icon, null) }, label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = Pal.acc.copy(alpha = 0.18f),
                            selectedIconColor = Pal.acc, selectedTextColor = Pal.acc),
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        when {
            st == null && probe.loading -> Centered(pad) { CircularProgressIndicator() }
            st == null -> Offline(pad, probe.error) { scope.launch { vm.refresh() } }
            else -> {
                // bandeau de mise à jour en haut des onglets, sauf Système qui a la carte complète
                val banner: @Composable () -> Unit = { if (tab != 3) UpdateBanner(st) { tab = 3 } }
                when (tab) {
                    0 -> TabPage(pad, probe.error, banner) { LiveTab(vm, st) }
                    1 -> TabPage(pad, probe.error, banner) { EqTab(vm, st) }
                    2 -> TabPage(pad, probe.error, banner) { OutputsTab(vm, st) }
                    else -> TabPage(pad, probe.error, banner) { SystemTab(vm, st) }
                }
            }
        }
    }
}

@Composable
private fun Centered(pad: PaddingValues, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun Offline(pad: PaddingValues, error: String?, onRetry: () -> Unit) = Centered(pad) {
    Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Default.CloudOff, null, tint = Pal.bad, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(12.dp))
        Text("Émetteur injoignable", style = MaterialTheme.typography.titleLarge)
        Text(error ?: "", color = Pal.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(20.dp))
        Button(onClick = onRetry) { Text("Réessayer") }
    }
}

@Composable
private fun TabPage(pad: PaddingValues, error: String?, banner: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    val ts = remember(scroll) { TabScroll(scroll) }         // pour les cartes rangeables (défilement près des bords)
    CompositionLocalProvider(LocalTabScroll provides ts) {
        Column(
            Modifier.fillMaxSize().padding(pad).onGloballyPositioned { ts.viewport = it }.verticalScroll(scroll).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (error != null) Pill("Connexion perdue : $error · nouvel essai toutes les 2 s", Pal.bad, Modifier.fillMaxWidth())
            banner()
            content()
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Ligne de deux mesures côte à côte. */
@Composable
fun MetricRow(vararg m: Triple<String, String, String?>) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        m.forEach { (l, v, s) -> Metric(l, v, Modifier.weight(1f), s) }
    }
}

fun JSONObject.long(k: String): Long? = if (has(k) && !isNull(k)) optLong(k) else null
