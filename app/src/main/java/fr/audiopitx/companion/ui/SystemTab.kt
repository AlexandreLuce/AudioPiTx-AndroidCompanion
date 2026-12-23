package fr.audiopitx.companion.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import fr.audiopitx.companion.ServerViewModel
import kotlinx.coroutines.delay
import org.json.JSONObject

@Composable
fun SystemTab(vm: ServerViewModel, st: JSONObject) {
    val busy by vm.busy.collectAsState()
    val ctx = LocalContext.current
    // carte des mises à jour en tête quand il y a quelque chose à faire (bandeau « Voir » des autres onglets)
    val upFirst = st.obj("update")?.let { it.optBoolean("available") || it.str("job") == "running" } == true
    if (upFirst) UpdateSection(vm, st)
    HostSection(st)
    if (!upFirst) UpdateSection(vm, st)
    PluginsSection(vm, busy)
    LogSection(vm, st)

    var confirm by remember { mutableStateOf<String?>(null) }
    Section("Alimentation", Icons.Default.PowerSettingsNew, Pal.bad, subtitle = "Raspberry Pi complet (tous les services)") {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { confirm = "reboot" }, enabled = "power" !in busy, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.RestartAlt, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Redémarrer")
            }
            OutlinedButton(onClick = { confirm = "poweroff" }, enabled = "power" !in busy, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.PowerSettingsNew, null, Modifier.size(18.dp), tint = Pal.bad); Spacer(Modifier.width(6.dp))
                Text("Éteindre", color = Pal.bad)
            }
        }
        TextButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(vm.server.baseUrl + "/"))) },
            modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.OpenInBrowser, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text("Page web complète : Wi-Fi, sauvegarde, installation de plugins…")
        }
    }
    when (confirm) {
        "reboot" -> Confirm("Redémarrer le Pi ?", "Le son est coupé pendant environ une minute.", "Redémarrer",
            onOk = { vm.power("reboot") }, onDismiss = { confirm = null })
        "poweroff" -> Confirm("Éteindre le Pi ?", "Il faudra le débrancher et le rebrancher pour le rallumer.", "Éteindre",
            onOk = { vm.power("poweroff") }, onDismiss = { confirm = null })
    }
}

@Composable
private fun HostSection(st: JSONObject) {
    val h = st.obj("host") ?: return
    Section("Raspberry Pi", Icons.Default.Memory, Pal.acc2, subtitle = h.str("model")) {
        val temp = h.optDouble("temp_c")
        val load = h.optJSONArray("load")
        val memT = h.optInt("mem_total_mb")
        val memA = h.optInt("mem_avail_mb")
        MetricRow(
            Triple("Température", if (temp.isNaN()) "—" else nf(temp, 1) + " °C", null),
            Triple("Charge", load?.optString(0) ?: "—", load?.let { "${it.optString(1)} · ${it.optString(2)}" }),
        )
        MetricRow(
            Triple("Mémoire libre", if (memT > 0) "$memA Mo" else "—", if (memT > 0) "sur $memT Mo" else null),
            Triple("Carte SD libre", nf(h.optDouble("disk_free_gb"), 1) + " Go", "sur ${nf(h.optDouble("disk_total_gb"), 1)} Go"),
        )
        if (!h.isNull("throttled")) throttledText(h.optInt("throttled"))?.let { Pill(it.text, it.color, Modifier.fillMaxWidth()) }
        Kv("Nom", h.str("hostname"))
        Kv("Adresse", h.str("ip"))
        Kv("Allumé depuis", duration(h.long("uptime_s")))
        Kv("Système", h.str("os"))
        Kv("Noyau", h.str("kernel"))
        Kv("Page web", st.str("version"))
        st.obj("emitter")?.str("version")?.takeIf { it.isNotBlank() }?.let { Kv("Émetteur", it) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PluginsSection(vm: ServerViewModel, busy: Set<String>) {
    val data by vm.plugins.collectAsState()
    val ctx = LocalContext.current
    var ask by remember { mutableStateOf<Triple<String, String, JSONObject>?>(null) }   // action à confirmer
    WhileVisible(vm) { while (true) { vm.loadPlugins(); delay(5000) } }
    val list = data?.optJSONArray("plugins")
    Section("Plugins", Icons.Default.Extension, Pal.plugins,
        subtitle = when {
            data == null -> "Chargement…"
            list == null || list.length() == 0 -> "Aucun plugin installé (catalogue dans la page web)"
            else -> "${list.length()} installé${if (list.length() > 1) "s" else ""}"
        }) {
        for (i in 0 until (list?.length() ?: 0)) {
            val p = list!!.getJSONObject(i)
            val id = p.str("id")
            val svc = p.obj("service") ?: JSONObject()
            val act = svc.str("ActiveState") == "active"
            val en = svc.str("UnitFileState") == "enabled"
            val stt = when {
                svc.str("ActiveState") == "failed" || (svc.str("ActiveState") == "inactive" && svc.str("Result").let { it.isNotBlank() && it != "success" }) ->
                    St(Pal.bad, "Arrêté sur erreur")
                act -> St(Pal.ok, "En marche")
                svc.str("ActiveState") == "activating" -> St(Pal.warn, "Démarrage…")
                else -> St(Pal.faint, "Arrêté")
            }
            val status = p.obj("status")
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Pal.card2).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.str("name").ifBlank { id } + "  " + p.str("version"), style = MaterialTheme.typography.titleSmall)
                        if (p.str("description").isNotBlank()) Text(p.str("description"), style = MaterialTheme.typography.bodySmall,
                            color = Pal.muted, maxLines = 2)
                    }
                    if (act) IconButton(onClick = { vm.plugin(id, "restart", done = "${p.str("name")} redémarré") },
                        enabled = "pl:$id:restart" !in busy) { Icon(Icons.Default.RestartAlt, "Redémarrer") }
                    Switch(en || act, { vm.plugin(id, if (it) "enable" else "disable") },
                        enabled = busy.none { b -> b.startsWith("pl:$id:") } && p.str("error").isBlank())
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(stt.text, stt.color)
                    if (act && status != null) Text(status.str("text") + if (status.optBoolean("stale")) " (état ancien)" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = when { status.isNull("ok") -> Pal.muted; status.optBoolean("ok") -> Pal.ok; else -> Pal.warn })
                }
                if (p.str("error").isNotBlank()) Text("plugin.json invalide : " + p.str("error"), color = Pal.bad,
                    style = MaterialTheme.typography.bodySmall)
                val apt = p.optJSONArray("missing_apt")
                if (apt != null && apt.length() > 0) Text("Paquets système manquants : " +
                    (0 until apt.length()).joinToString(", ") { apt.optString(it) } +
                    ". Réinstaller le plugin depuis la page web pour les installer.", color = Pal.warn,
                    style = MaterialTheme.typography.bodySmall)
                val items = status?.optJSONArray("items")
                if (act && items != null) for (j in 0 until items.length()) {
                    items.optJSONArray(j)?.let { Kv(it.optString(0), it.optString(1)) }
                }
                val actions = p.optJSONArray("actions")
                val port = p.optInt("web_port", 0)
                if (act && (port > 0 || (actions != null && actions.length() > 0))) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (port > 0) TextButton(onClick = {
                        val host = Uri.parse(vm.server.baseUrl).host ?: return@TextButton
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://$host:$port/")))
                    }) {
                        Icon(Icons.Default.OpenInBrowser, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Ouvrir sa page")
                    }
                    for (j in 0 until (actions?.length() ?: 0)) {
                        val a = actions!!.getJSONObject(j)
                        OutlinedButton(onClick = {
                            if (a.str("confirm").isNotBlank()) ask = Triple(id, p.str("name").ifBlank { id }, a)
                            else vm.plugin(id, "command", "command" to a.str("id"), done = "${a.str("label")} : demande envoyée")
                        }, enabled = "pl:$id:command" !in busy) { Text(a.str("label")) }
                    }
                }
            }
        }
    }
    ask?.let { (id, name, a) ->
        Confirm("$name : ${a.str("label")} ?", a.str("confirm"), "Continuer", danger = false,
            onOk = { vm.plugin(id, "command", "command" to a.str("id"), done = "${a.str("label")} : demande envoyée") },
            onDismiss = { ask = null })
    }
}

@Composable
private fun LogSection(vm: ServerViewModel, st: JSONObject) {
    var open by remember { mutableStateOf(false) }
    // Le journal n'est demandé au Pi que pendant qu'il est affiché
    if (open) WhileVisible(vm, "log") {
        vm.wantLog = true
        try { vm.refresh(); kotlinx.coroutines.awaitCancellation() } finally { vm.wantLog = false }
    }
    val log = st.str("log").trim()
    Section("Journal de l'émetteur", Icons.AutoMirrored.Filled.Article, Pal.muted,
        subtitle = "30 dernières lignes de audiopitx-emitter",
        trailing = { TextButton(onClick = { open = !open }) { Text(if (open) "Masquer" else "Afficher") } }) {
        if (open) Text(
            log.lines().joinToString("\n") { it.replace(Regex("^\\S+T(\\d\\d:\\d\\d:\\d\\d)\\S*\\s+\\S+\\s+"), "$1 ") }
                .ifBlank { if (st.has("log")) "(vide)" else "Chargement…" },
            style = Code, color = Pal.muted,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Pal.ink)
                .horizontalScroll(rememberScrollState()).padding(10.dp),
            softWrap = false,
        )
    }
}
