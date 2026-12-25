package com.noterush

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.noterush.ui.AppViewModel
import com.noterush.ui.FluteScreen
import com.noterush.ui.HomeScreen
import com.noterush.ui.PlayScreen
import com.noterush.ui.ScoresScreen
import com.noterush.ui.SettingsScreen
import com.noterush.ui.WarmupScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            com.noterush.ui.NoteRushTheme { App() }
        }
    }
}

private enum class Tab(val label: String, val icon: String) {
    HOME("Accueil", "★"), PLAY("Partitions", "♪"), WARMUP("Voix", "♫"), FLUTE("Ma flûte", "⦾"), SETTINGS("Réglages", "⚙")
}

@Composable
private fun App(vm: AppViewModel = viewModel()) {
    val ctx = LocalContext.current
    var hasMic by rememberSaveable {
        mutableStateOf(ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasMic = it }
    LaunchedEffect(Unit) { if (!hasMic) askMic.launch(Manifest.permission.RECORD_AUDIO) }

    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var playingIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    // Partition à jouer, préparée pour l'instrument choisi (voix ou flûte) au moment où on la lance
    var editRequest by rememberSaveable { mutableStateOf<Int?>(null) }
    val playing = remember(playingIndex) { playingIndex?.let { vm.playData(it) } }

    // Touche retour : depuis un morceau ou un autre onglet, on revient au menu (Partitions).
    // Depuis le menu, il faut 3 appuis rapprochés pour quitter l'application.
    var backPresses by remember { mutableIntStateOf(0) }
    var lastBack by remember { mutableLongStateOf(0L) }
    var toast by remember { mutableStateOf<Toast?>(null) }
    BackHandler {
        when {
            playing != null -> playingIndex = null
            tab != Tab.HOME -> tab = Tab.HOME
            else -> {
                val now = System.currentTimeMillis()
                backPresses = if (now - lastBack < 2500) backPresses + 1 else 1
                lastBack = now
                toast?.cancel()
                if (backPresses >= 3) {
                    backPresses = 0
                    (ctx as? Activity)?.finish()
                } else {
                    val left = 3 - backPresses
                    toast = Toast.makeText(
                        ctx,
                        if (left == 1) "Appuyez encore une fois pour quitter" else "Appuyez encore $left fois pour quitter",
                        Toast.LENGTH_SHORT,
                    ).also { it.show() }
                }
            }
        }
    }

    if (playing != null && hasMic) {
        Scaffold { pad -> Box(Modifier.padding(pad)) { PlayScreen(vm, playing, onEdit = { val i = playingIndex; playingIndex = null; tab = Tab.PLAY; editRequest = i }) { playingIndex = null } } }
        return
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t, onClick = { tab = t },
                        icon = { Text(t.icon) }, label = { Text(t.label, maxLines = 1, softWrap = false) },
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (!hasMic && tab != Tab.SETTINGS && tab != Tab.PLAY && tab != Tab.HOME) {
                Column(Modifier.padding(24.dp)) {
                    Text("L'app a besoin du micro pour entendre votre flûte. Rien n'est enregistré ni envoyé.")
                    Button(onClick = { askMic.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Autoriser le micro") }
                }
            } else when (tab) {
                Tab.HOME -> HomeScreen(vm) { i -> if (hasMic) playingIndex = i else askMic.launch(Manifest.permission.RECORD_AUDIO) }
                Tab.PLAY -> ScoresScreen(vm, editRequest, { editRequest = null }) { i -> if (hasMic) playingIndex = i else askMic.launch(Manifest.permission.RECORD_AUDIO) }
                Tab.WARMUP -> WarmupScreen(vm)
                Tab.FLUTE -> FluteScreen(vm)
                Tab.SETTINGS -> SettingsScreen(vm)
            }
        }
    }
}
