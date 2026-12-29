package fr.audiopitx.companion

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.audiopitx.companion.ui.AudioPiTxTheme
import fr.audiopitx.companion.ui.Pal
import fr.audiopitx.companion.ui.ServerScreen
import fr.audiopitx.companion.ui.ServersScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Appli toujours sombre : icônes système claires, même quand le téléphone est en thème clair
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContent {
            AudioPiTxTheme {
                // En paysage, la barre de navigation à trois boutons et l'encoche sont sur les côtés : rien dessous
                Box(
                    Modifier.fillMaxSize().background(Pal.bg)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                ) { App() }
            }
        }
    }
}

@Composable
private fun App() {
    val vm: AppViewModel = viewModel()
    val servers by vm.servers.collectAsState()
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val server = servers.firstOrNull { it.id == open }

    if (server == null) {
        ServersScreen(vm, onOpen = { open = it.id })
    } else {
        val ctx = LocalContext.current.applicationContext
        // Un ViewModel par serveur et par adresse / mot de passe : une modification repart d'un état neuf
        val svm: ServerViewModel = viewModel(key = "${server.id}|${server.host}|${server.password}") { ServerViewModel(server, ctx) }
        // L'écoute s'arrête en revenant à la liste ; elle continue appli réduite, écran éteint ou après une rotation
        val back = { svm.player.stop(); open = null }
        BackHandler { back() }
        ServerScreen(svm, vm, onBack = back)
    }
}
