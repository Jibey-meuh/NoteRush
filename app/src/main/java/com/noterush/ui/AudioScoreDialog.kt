package com.noterush.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noterush.core.NoteNames
import kotlinx.coroutines.delay

/**
 * Créer une partition à partir d'un son : on enregistre au micro (flûte, voix, sifflement…)
 * ou on choisit un fichier audio du téléphone. L'analyse se fait sur le téléphone ;
 * la partition s'ouvre ensuite dans l'éditeur pour la vérifier.
 */
@Composable
fun AudioScoreDialog(vm: AppViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val live by vm.live.collectAsStateWithLifecycle()
    val flute by vm.flute.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var recording by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(0) }
    val hasMic = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { vm.scoreFromAudio(uri); onClose() }
    }

    fun stopRec() {
        vm.setTakeRecording(false)
        vm.stopListening()
        recording = false
    }

    DisposableEffect(Unit) { onDispose { if (recording) stopRec() } }
    LaunchedEffect(recording) {
        seconds = 0
        while (recording) { delay(1000); seconds++ }
    }

    AlertDialog(
        onDismissRequest = { if (!recording) onClose() },
        title = { Text("Partition depuis un son") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!recording) {
                    Text(
                        "Jouez ou chantez une mélodie, une note à la fois, au calme. L'app repère les notes et le rythme, " +
                            "puis adapte la partition à votre flûte. Vous pourrez corriger avant d'enregistrer.",
                    )
                    Button(
                        enabled = hasMic,
                        onClick = {
                            vm.startListening(); vm.newTake(); vm.setTakeRecording(true); recording = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("🎤 Enregistrer maintenant") }
                    if (!hasMic) Text("Autorisez d'abord le micro (écran d'accueil).", color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { pickAudio.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
                        Text("📁 Choisir un fichier audio")
                    }
                    Text("mp3, m4a, wav, ogg, flac… jusqu'à 10 minutes. Marche mieux avec un seul instrument, sans accompagnement.",
                        style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("● Enregistrement… ${seconds / 60}:${"%02d".format(seconds % 60)}",
                        color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Text(
                        live.match?.let { "Entendu : " + NoteNames.display(it.fingering.swara, it.fingering.octave, flute.saMidi, settings.naming) }
                            ?: live.hz?.let { "Entendu : ${it.toInt()} Hz" } ?: "J'écoute…",
                    )
                    Button(
                        onClick = { stopRec(); vm.scoreFromTake("Mon enregistrement"); onClose() },
                        enabled = seconds >= 1,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("⏹ Terminer et créer la partition") }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { if (recording) stopRec(); onClose() }) { Text("Annuler") }
        },
    )
}
