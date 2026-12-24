package fr.audiopitx.companion.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.audiopitx.companion.AppViewModel
import fr.audiopitx.companion.Probe
import fr.audiopitx.companion.data.Found
import fr.audiopitx.companion.data.Server
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServersScreen(vm: AppViewModel, onOpen: (Server) -> Unit) {
    val servers by vm.servers.collectAsState()
    val probes by vm.probes.collectAsState()
    var edit by remember { mutableStateOf<Server?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Server?>(null) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val bar = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    WhileVisible { vm.pollLoop() }
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }

    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        Text("AudioPiTx")
                        val on = probes.values.count { it.online }
                        if (servers.isNotEmpty()) Text("$on / ${servers.size} émetteur${if (servers.size > 1) "s" else ""} en ligne",
                            style = MaterialTheme.typography.bodySmall, color = Pal.muted)
                    }
                },
                actions = {
                    IconButton(onClick = { scope.launch { vm.refreshAll() } }) { Icon(Icons.Default.Refresh, "Actualiser") }
                    IconButton(onClick = { scanning = true; vm.startScan() }) { Icon(Icons.Default.Radar, "Rechercher sur le réseau") }
                },
                scrollBehavior = bar,
                colors = TopAppBarDefaults.largeTopAppBarColors(containerColor = Pal.bg, scrolledContainerColor = Pal.card),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { edit = Server(host = "") }, icon = { Icon(Icons.Default.Add, null) },
                text = { Text("Ajouter") })
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        if (servers.isEmpty()) {
            Empty(Modifier.padding(pad), onScan = { scanning = true; vm.startScan() }, onAdd = { edit = Server(host = "") })
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp,
                    bottom = pad.calculateBottomPadding() + 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(servers, key = { it.id }) { s ->
                    ServerCard(s, probes[s.id] ?: Probe(),
                        onOpen = { onOpen(s) },
                        onVban = { vm.setVban(s, it) },
                        onEdit = { edit = s },
                        onMove = { vm.move(s, it) },
                        onDelete = { deleting = s })
                }
            }
        }
    }

    edit?.let { s -> ServerDialog(s, onDismiss = { edit = null }, onSave = { vm.upsert(it); edit = null }) }
    deleting?.let { s ->
        Confirm("Retirer ${s.label()} ?", "Le serveur est seulement retiré de l'appli ; le Pi n'est pas modifié.", "Retirer",
            onOk = { vm.remove(s) }, onDismiss = { deleting = null })
    }
    // Fiche laissée ouverte après un ajout : plusieurs émetteurs s'ajoutent d'affilée ; un Pi protégé par mot de
    // passe ouvre la fiche de saisie
    if (scanning) ScanSheet(vm, servers, onDismiss = { vm.stopScan(); scanning = false }, onPick = { f ->
        val s = Server(host = f.host)
        if (f.locked) { vm.stopScan(); scanning = false; edit = s } else vm.upsert(s)
    })
}

@Composable
private fun Empty(modifier: Modifier, onScan: () -> Unit, onAdd: () -> Unit) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Default.Router, null, tint = Pal.acc, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(16.dp))
        Text("Aucun émetteur", style = MaterialTheme.typography.titleLarge)
        Text("Recherchez les Raspberry Pi AudioPiTx sur le Wi-Fi du téléphone, ou ajoutez-en un par son adresse.",
            color = Pal.muted, style = MaterialTheme.typography.bodyMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(24.dp))
        Button(onClick = onScan) { Icon(Icons.Default.Radar, null); Spacer(Modifier.size(8.dp)); Text("Rechercher sur le réseau") }
        TextButton(onClick = onAdd) { Text("Ajouter par adresse IP") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ServerCard(
    s: Server, p: Probe, onOpen: () -> Unit, onVban: (Boolean) -> Unit,
    onEdit: () -> Unit, onMove: (Int) -> Unit, onDelete: () -> Unit,
) {
    val st = p.status
    val host = st?.obj("host")
    val online = p.online
    val em = if (st != null && online) emitterState(st) else null
    var menu by remember { mutableStateOf(false) }

    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(20.dp),
        color = Pal.card,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (online) Pal.line else Pal.bad.copy(alpha = 0.25f)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(when { p.loading -> Pal.faint; !online -> Pal.bad; else -> em!!.color }, 12)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(s.label(host?.str("hostname")), style = MaterialTheme.typography.titleMedium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(s.host, host?.str("model")?.removePrefix("Raspberry Pi ")?.let { "Pi $it" })
                        .joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Pal.muted, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                if (s.password.isNotEmpty()) Icon(Icons.Default.Lock, "Protégé", tint = Pal.faint, modifier = Modifier.size(16.dp))
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Menu") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Modifier") }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                            onClick = { menu = false; onEdit() })
                        DropdownMenuItem(text = { Text("Monter") }, leadingIcon = { Icon(Icons.Default.ArrowUpward, null) },
                            onClick = { menu = false; onMove(-1) })
                        DropdownMenuItem(text = { Text("Descendre") }, leadingIcon = { Icon(Icons.Default.ArrowDownward, null) },
                            onClick = { menu = false; onMove(1) })
                        DropdownMenuItem(text = { Text("Retirer") }, leadingIcon = { Icon(Icons.Default.Delete, null) },
                            onClick = { menu = false; onDelete() })
                    }
                }
            }

            when {
                p.loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                !online -> Text(p.error ?: "Injoignable", color = Pal.bad, style = MaterialTheme.typography.bodyMedium)
                else -> {
                    st!!
                    val e = st.obj("emitter")
                    // Flux VBAN : la commande la plus utilisée, accessible sans ouvrir le serveur
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Flux VBAN", style = MaterialTheme.typography.labelLarge, color = Pal.vban)
                            Text(vbanTarget(st), style = MaterialTheme.typography.bodySmall, color = Pal.muted, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                        Switch(checked = vbanOn(st), onCheckedChange = onVban,
                            enabled = st.obj("service")?.str("ActiveState") == "active")
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill(em!!.text, em.color)
                        if (e != null) Pill(audioFmt(e.optInt("rate"), e.optInt("bits"), e.optInt("ch")), Pal.muted)
                        sendspinState(st)?.takeIf { it.color != Pal.faint }?.let { Pill("Sendspin · ${it.text.lowercase()}", Pal.sendspin) }
                        dlnaState(st)?.takeIf { it.color != Pal.faint }?.let { Pill("DLNA · ${it.text.lowercase()}", Pal.dlna) }
                        host?.optDouble("temp_c")?.takeIf { !it.isNaN() }?.let { Pill("${nf(it, 0)} °C", tempColor(it)) }
                        if (st.optInt("listeners") > 0) Pill("${st.optInt("listeners")} à l'écoute", Pal.acc2)
                    }
                    if (p.error != null) Text(p.error, color = Pal.warn, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun ServerDialog(s: Server, onDismiss: () -> Unit, onSave: (Server) -> Unit) {
    var host by remember { mutableStateOf(s.host) }
    var name by remember { mutableStateOf(s.name) }
    var pass by remember { mutableStateOf(s.password) }
    val valid = host.isNotBlank() && Regex("^[A-Za-z0-9.\\-:\\[\\]]+$").matches(host.trim().removePrefix("http://").trimEnd('/'))
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Pal.card2,
        title = { Text(if (s.host.isEmpty()) "Ajouter un émetteur" else "Modifier l'émetteur") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(host, { host = it }, label = { Text("Adresse IP ou nom") },
                    placeholder = { Text("192.168.1.30 ou audiopitx.local") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), isError = host.isNotEmpty() && !valid)
                OutlinedTextField(name, { name = it }, label = { Text("Nom affiché (facultatif)") }, singleLine = true)
                OutlinedTextField(pass, { pass = it }, label = { Text("Mot de passe de la page web") },
                    supportingText = { Text("Seulement si un mot de passe est choisi sur la page du Pi (onglet Système)") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onSave(s.copy(host = host.trim().removePrefix("http://").trimEnd('/'), name = name.trim(), password = pass))
            }) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScanSheet(vm: AppViewModel, known: List<Server>, onDismiss: () -> Unit, onPick: (Found) -> Unit) {
    val scan by vm.scan.collectAsState()
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Pal.card) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Recherche sur le réseau", style = MaterialTheme.typography.titleLarge)
            Text(
                if (scan.running) "Adresses ${scan.prefix}1 à 254 : ${scan.done} / 254 interrogées"
                else "Terminé : ${scan.found.size} émetteur${if (scan.found.size > 1) "s" else ""} trouvé${if (scan.found.size > 1) "s" else ""} sur ${scan.prefix ?: "—"}0/24",
                color = Pal.muted, style = MaterialTheme.typography.bodyMedium,
            )
            if (scan.running) LinearProgressIndicator(progress = { scan.done / 254f }, modifier = Modifier.fillMaxWidth())
            scan.found.sortedBy { it.host.substringAfterLast('.').toIntOrNull() ?: 0 }.forEach { f ->
                val already = known.any { it.host == f.host }
                ListItem(
                    headlineContent = { Text(f.hostname ?: f.host) },
                    supportingContent = {
                        Text(listOfNotNull(f.host, f.model, if (f.locked) "protégé par mot de passe" else null,
                            if (already) "déjà ajouté" else null).joinToString(" · "))
                    },
                    leadingContent = { Icon(if (f.locked) Icons.Default.Lock else Icons.Default.Router, null, tint = Pal.acc) },
                    trailingContent = { if (!already) OutlinedButton(onClick = { onPick(f) }) { Text("Ajouter") } },
                    colors = ListItemDefaults.colors(containerColor = Pal.card2),
                    modifier = Modifier.clickable(enabled = !already) { onPick(f) },
                )
            }
            if (!scan.running && scan.found.isEmpty())
                Text("Aucun émetteur répond sur le port 80. Vérifiez que le téléphone est sur le même Wi-Fi, ou ajoutez le Pi par son adresse.",
                    color = Pal.muted, style = MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (!scan.running) TextButton(onClick = { vm.startScan() }) { Text("Relancer") }
                TextButton(onClick = onDismiss) { Text("Fermer") }
            }
        }
    }
}
