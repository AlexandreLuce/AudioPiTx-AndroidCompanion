package fr.audiopitx.companion

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.audiopitx.companion.ui.AudioPiTxTheme
import fr.audiopitx.companion.ui.ServerScreen
import fr.audiopitx.companion.ui.ServersScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AudioPiTxTheme { App() } }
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
        BackHandler { open = null }
        // Un ViewModel par serveur et par adresse / mot de passe : une modification repart d'un état neuf
        val svm: ServerViewModel = viewModel(key = "${server.id}|${server.host}|${server.password}") { ServerViewModel(server) }
        ServerScreen(svm, vm, onBack = { open = null })
    }
}
