package com.noterush.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noterush.core.NoteNaming
import com.noterush.core.offered
import com.noterush.core.Swara
import com.noterush.data.AppSettings
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val flute by vm.flute.collectAsStateWithLifecycle()
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    var pickLane by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Int?>(null) }
    val laneSwaras = listOf(Swara.SA, Swara.RE, Swara.GA, Swara.MA, Swara.PA, Swara.DHA, Swara.NI)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Réglages", style = MaterialTheme.typography.headlineSmall)

        Text("Nom des notes (partout dans l'app)", style = MaterialTheme.typography.titleMedium)
        NoteNaming.offered.forEach { n ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { vm.updateSettings(s.copy(naming = n)) }) {
                RadioButton(selected = s.naming == n, onClick = { vm.updateSettings(s.copy(naming = n)) })
                Text(if (n == NoteNaming.SOLFEGE) "Solfège français (Do Ré Mi)" else "Notation internationale (C D E)")
            }
        }
        Text("Seconde notation, entre parenthèses à côté", style = MaterialTheme.typography.titleMedium)
        (listOf<NoteNaming?>(null) + NoteNaming.offered.filter { it != s.naming }).forEach { n ->
            val pick = { vm.updateSettings(s.copy(secondaryNaming = n)) }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { pick() }) {
                RadioButton(selected = (s.secondaryNaming?.takeIf { it != s.naming }) == n, onClick = { pick() })
                Text(when (n) { null -> "Aucune"; NoteNaming.SOLFEGE -> "Solfège français (Do Ré Mi)"; else -> "Notation internationale (C D E)" })
            }
        }
        Text("Exemple : " + com.noterush.core.NoteNames.display(Swara.RE, 0, 60, s.naming) +
            " · C4 = Do4 = Do du milieu du piano", style = MaterialTheme.typography.bodySmall)

        Text("Couleurs des notes", style = MaterialTheme.typography.titleMedium)
        Text("Touchez une pastille pour changer sa couleur.", style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            "CDEFGAB".forEachIndexed { i, letter ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val current = s.noteColors.getOrNull(i) ?: com.noterush.data.AppSettings.RAINBOW[i]
                    Box(
                        Modifier.size(40.dp).background(Color(current.toInt()), CircleShape)
                            .border(1.dp, Color.Gray, CircleShape)
                            .clickable { pickLane = i },
                    )
                    Text(com.noterush.core.NoteNames.western(intArrayOf(60, 62, 64, 65, 67, 69, 71)[i], s.naming).dropLast(1),
                        style = MaterialTheme.typography.titleSmall, maxLines = 1)
                }
            }
        }
        TextButton(onClick = { vm.updateSettings(s.withDefaultColors()) }) { Text("Revenir à l'arc-en-ciel") }
        Text("Par défaut : C rouge, D orange, E jaune, F vert, G bleu, A indigo, B violet. Les dièses prennent la couleur " +
            "entre deux notes. Plus clair dans l'aigu, plus foncé dans le grave.", style = MaterialTheme.typography.bodySmall)

        Text("Sensibilité du micro : ${"%.3f".format(s.minRms)}", style = MaterialTheme.typography.titleMedium)
        Text("Plus à gauche = réagit aux sons faibles ; plus à droite = ignore le bruit de fond.", style = MaterialTheme.typography.bodySmall)
        Slider(value = s.minRms.toFloat(), onValueChange = { vm.updateSettings(s.copy(minRms = it.toDouble())) }, valueRange = 0.002f..0.08f)

        Text("Niveau de jeu", style = MaterialTheme.typography.titleMedium)
        Text(
            "Facile : pas besoin d'être pile dans le temps, moins de points. Moyen : équilibré. " +
                "Difficile : il faut attaquer exactement au bon moment, beaucoup plus de points.",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            com.noterush.core.Difficulty.entries.forEach { d ->
                val sel = s.difficulty == d
                androidx.compose.material3.OutlinedButton(
                    onClick = { vm.updateSettings(s.copy(difficulty = d)) },
                    colors = if (sel) androidx.compose.material3.ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer) else androidx.compose.material3.ButtonDefaults.outlinedButtonColors(),
                ) { Text(d.label + if (sel) " ✓" else "") }
            }
        }

        Text("Tolérance de justesse : ${s.toleranceCents} cents", style = MaterialTheme.typography.titleMedium)
        Slider(value = s.toleranceCents.toFloat(), onValueChange = { vm.updateSettings(s.copy(toleranceCents = it.roundToInt())) }, valueRange = 10f..50f)

        Text("Espacement des notes (vitesse visuelle) : ${s.pixelsPerBeat}", style = MaterialTheme.typography.titleMedium)
        Slider(value = s.pixelsPerBeat.toFloat(), onValueChange = { vm.updateSettings(s.copy(pixelsPerBeat = it.roundToInt())) }, valueRange = 50f..250f)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Afficher le doigté pendant le jeu", Modifier.weight(1f))
            Switch(checked = s.showFingeringsInPlay, onCheckedChange = { vm.updateSettings(s.copy(showFingeringsInPlay = it)) })
        }

        Text("IA", style = MaterialTheme.typography.titleMedium)
        Text(
            "Lecture des photos de partitions : Google Gemini Flash, avec ta clé gratuite. " +
                "Inventer des airs et chercher : l'IA gratuite de Groq, déjà intégrée.",
            style = MaterialTheme.typography.bodySmall,
        )
        val keyState = androidx.compose.runtime.remember(s.geminiApiKey) { androidx.compose.runtime.mutableStateOf(s.geminiApiKey) }
        androidx.compose.material3.OutlinedTextField(
            value = keyState.value, onValueChange = { keyState.value = it.trim() },
            label = { Text("Ma clé Gemini (facultatif)") }, singleLine = true,
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.OutlinedButton(onClick = {
                uriHandler.openUri("https://aistudio.google.com/apikey")
            }) { Text("🔑 Obtenir ma clé gratuite") }
            androidx.compose.material3.Button(onClick = { vm.updateSettings(s.copy(geminiApiKey = keyState.value)) }) { Text("Enregistrer") }
        }
        Text(
            if (s.geminiApiKey.isNotBlank()) "✓ Clé Gemini enregistrée : les photos sont lues par Gemini Flash."
            else "Sans clé, les photos sont lues par l'IA intégrée (moins fiable sur les longues partitions).",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    pickLane?.let { letter ->
        ColorPickerDialog(
            title = "Couleur de " + "CDEFGAB"[letter],
            initial = s.noteColors.getOrNull(letter) ?: com.noterush.data.AppSettings.RAINBOW[letter],
            onPick = { c -> vm.updateSettings(s.withNoteColor(letter, c)) },
            onClose = { pickLane = null },
        )
    }

}

