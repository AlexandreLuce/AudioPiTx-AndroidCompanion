package fr.audiopitx.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.audiopitx.companion.ServerViewModel
import org.json.JSONObject

/** « 0.9.2 · page 2.29.0 » : numéro du projet et version de la page, d'un manifeste release.json. */
private fun manifestLabel(m: JSONObject?): String {
    if (m == null) return "—"
    val page = m.obj("components")?.str("page").orEmpty()
    return listOf(m.str("release"), page.takeIf { it.isNotBlank() }?.let { "page $it" })
        .filter { !it.isNullOrBlank() }.joinToString(" · ").ifBlank { "—" }
}

private fun ago(epoch: Double): String {
    if (epoch <= 0) return "jamais"
    val s = (System.currentTimeMillis() / 1000.0 - epoch).toLong().coerceAtLeast(0)
    return when {
        s < 60 -> "à l'instant"
        s < 3600 -> "il y a ${s / 60} min"
        s < 86400 -> "il y a ${s / 3600} h"
        else -> "il y a ${s / 86400} j"
    }
}

/** « 2026-12-23T17:39:41Z » → « 23/12/2026 ». */
private fun day(iso: String) = Regex("^(\\d{4})-(\\d\\d)-(\\d\\d)").find(iso)?.destructured?.let { (y, m, d) -> "$d/$m/$y" } ?: iso

/** Notes de version (Markdown de GitHub) en texte lisible. */
private fun plainNotes(md: String) = md.lines().joinToString("\n") { l ->
    l.replace(Regex("^#+\\s*"), "").replace("**", "").replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1").replace("`", "")
}.replace(Regex("\n{3,}"), "\n\n").trim()

/** Bandeau en haut des onglets : mise à jour publiée, ou installation en cours. Indice `update` de /api/status
 *  (page 2.29.0 ou plus, relu toutes les 30 s par le Pi) ; rien avec une page plus ancienne. */
@Composable
fun UpdateBanner(st: JSONObject, onOpen: () -> Unit) {
    val u = st.obj("update") ?: return
    val running = u.str("job") == "running"
    if (!running && !u.optBoolean("available")) return
    val c = if (running) Pal.warn else Pal.ok
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.copy(alpha = 0.12f))
            .border(1.dp, c.copy(alpha = 0.35f), RoundedCornerShape(14.dp)).clickable(onClick = onOpen)
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.SystemUpdate, null, tint = c, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(if (running) "Mise à jour en cours…" else "Mise à jour disponible", color = c,
                style = MaterialTheme.typography.titleSmall)
            u.str("name").takeIf { it.isNotBlank() && !running }?.let {
                Text(it, color = Pal.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        TextButton(onClick = onOpen) { Text(if (running) "Suivre" else "Voir", color = c) }
    }
}

/** Carte « Mises à jour » de l'onglet Système, comme la zone du même nom de la page web. */
@Composable
fun UpdateSection(vm: ServerViewModel, st: JSONObject) {
    if (!st.has("update")) return                                        // page antérieure à 2.29.0
    WhileVisible(vm, "update") { vm.updateLoop() }
    val uState by vm.update.collectAsState()
    val u = uState
    val lost by vm.updateLost.collectAsState()
    val busy by vm.busy.collectAsState()
    var confirm by remember { mutableStateOf<String?>(null) }
    var notes by remember { mutableStateOf(false) }
    var log by remember { mutableStateOf(false) }

    val job = u?.obj("job")
    val state = job?.str("state").orEmpty()
    val running = state == "running"
    val available = u?.optBoolean("available") == true
    val latest = u?.obj("latest")
    val previous = u?.obj("previous")
    val err = u?.str("error").orEmpty()
    val busyNow = "upd" in busy || running

    Section("Mises à jour", Icons.Default.SystemUpdate, Pal.ok,
        subtitle = when {
            u == null -> "Chargement…"
            running -> if (job?.str("action") == "rollback") "Retour à la version précédente en cours" else "Installation en cours"
            available -> "Nouvelle version disponible"
            err.isNotBlank() -> "Vérification impossible"
            else -> "À jour"
        },
        subtitleColor = when {
            running -> Pal.warn
            available -> Pal.ok
            err.isNotBlank() -> Pal.bad
            else -> Pal.muted
        },
        borderColor = if (available || running) Pal.ok.copy(alpha = 0.35f) else Pal.line,
    ) {
        if (u == null) return@Section
        Kv("Installé", manifestLabel(u.obj("installed")))
        if (latest != null) Kv("Dernière publiée", latest.str("name").ifBlank { latest.str("tag") } +
            latest.str("published").takeIf { it.isNotBlank() }?.let { " · " + day(it) }.orEmpty())
        if (previous != null) Kv("Précédente", manifestLabel(previous) +
            if (manifestLabel(previous) == manifestLabel(u.obj("installed"))) " · même numéro, sources d'avant" else " · gardée sur le Pi")
        Kv("Vérifiée", ago(u.optDouble("checked", 0.0)) +
            if (u.optBoolean("enabled")) "" else " · vérification quotidienne coupée")
        if (err.isNotBlank()) Pill(err, Pal.bad, Modifier.fillMaxWidth())

        // ce que la nouvelle version change
        val ch = u.optJSONArray("changes")
        val newer = (0 until (ch?.length() ?: 0)).mapNotNull { ch!!.optJSONObject(it) }.filter { it.str("kind") in setOf("up", "new") }
        if (available && newer.isNotEmpty()) Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Pal.card2).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text("Ce qui change", style = MaterialTheme.typography.labelMedium, color = Pal.muted)
            newer.forEach { c ->
                Row {
                    Text(c.str("name"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text(if (c.str("kind") == "new") "nouveau · ${c.str("remote")}" else "${c.str("local")} → ${c.str("remote")}",
                        style = Mono, color = Pal.ok)
                }
            }
        }
        val body = latest?.str("body").orEmpty()
        if (available && body.isNotBlank()) {
            TextButton(onClick = { notes = !notes }) { Text(if (notes) "Masquer les notes de version" else "Notes de version") }
            if (notes) Text(plainNotes(body), style = MaterialTheme.typography.bodySmall, color = Pal.muted)
        }

        // installation en cours ou terminée
        // une installation réussie n'est rappelée qu'une heure ; un échec reste affiché
        val fresh = state != "ok" || System.currentTimeMillis() / 1000.0 - (job?.optDouble("finished", 0.0) ?: 0.0) < 3600
        if (job != null && state.isNotBlank() && fresh) {
            val what = if (job.str("action") == "rollback") "Retour à la version précédente" else "Installation"
            when (state) {
                "running" -> {
                    Text(job.str("step").ifBlank { "démarrage" }.replaceFirstChar { it.uppercase() },
                        color = Pal.warn, style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = Pal.warn, trackColor = Pal.card2)
                    if (lost) Text("La page du Pi redémarre : reprise dans quelques secondes…", color = Pal.muted,
                        style = MaterialTheme.typography.bodySmall)
                }
                "ok" -> Pill("$what terminée", Pal.ok)
                "error" -> Pill("$what : ${job.str("error").ifBlank { "échec" }}", Pal.bad, Modifier.fillMaxWidth())
            }
            if (job.str("log").isNotBlank()) {
                TextButton(onClick = { log = !log }) { Text(if (log) "Masquer le journal" else "Journal de l'installation") }
                if (log) Text(job.str("log").lines().takeLast(30).joinToString("\n"), style = Code, color = Pal.muted, softWrap = false,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Pal.ink)
                        .horizontalScroll(rememberScrollState()).padding(10.dp))
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { vm.updateAction("check") }, enabled = !busyNow, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Vérifier")
            }
            if (available) Button(onClick = { confirm = "install" }, enabled = !busyNow, modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Pal.ok, contentColor = Pal.ink)) {
                Icon(Icons.Default.SystemUpdate, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text("Installer", fontWeight = FontWeight.SemiBold)
            }
        }
        if (previous != null) TextButton(onClick = { confirm = "rollback" }, enabled = !busyNow, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.History, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text("Réinstaller la version précédente")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Vérifier chaque jour", style = MaterialTheme.typography.bodyMedium)
                Text("Le Pi regarde sur GitHub s'il y a une version plus récente ; il n'installe rien seul",
                    style = MaterialTheme.typography.bodySmall, color = Pal.muted)
            }
            Switch(u.optBoolean("enabled"), { vm.updateAction("settings", it) }, enabled = "upd" !in busy)
        }
    }

    when (confirm) {
        "install" -> Confirm("Installer ${latest?.str("name")?.ifBlank { null } ?: "la mise à jour"} ?",
            "Le Pi télécharge la version depuis GitHub et l'installe : quelques minutes, avec une courte coupure du son. " +
                "Les réglages sont gardés, et la version actuelle reste sur le Pi pour y revenir.",
            "Installer", onOk = { vm.updateAction("install") }, onDismiss = { confirm = null }, danger = false)
        "rollback" -> Confirm("Réinstaller la version précédente ?",
            "Le Pi réinstalle ${manifestLabel(previous)} : quelques minutes, avec une courte coupure du son. Les réglages sont gardés.",
            "Réinstaller", onOk = { vm.updateAction("rollback") }, onDismiss = { confirm = null })
    }
}
