package com.noterush.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noterush.core.Breath
import com.noterush.core.DefaultFingerings
import com.noterush.core.Fingering
import com.noterush.core.FluteConfig
import com.noterush.core.HoleState
import com.noterush.core.NoteMatcher
import com.noterush.core.NoteNames
import com.noterush.core.NoteNaming
import com.noterush.core.Octave
import com.noterush.core.Swara
import kotlin.math.roundToInt

/**
 * "Ma flûte" : tonalité, nombre de trous et tableau des doigtés.
 * Chaque doigté peut être étalonné : on joue la note, on appuie sur "Étalonner",
 * et l'app retient la justesse réelle de VOTRE flûte pour ce doigté.
 */
@Composable
fun FluteScreen(vm: AppViewModel) {
    val flute by vm.flute.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    var showExport by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val recording by vm.recording.collectAsStateWithLifecycle()
    val sampleVersion by vm.sampleVersion.collectAsStateWithLifecycle()
    var recordMsg by remember { mutableStateOf<String?>(null) }
    var guided by remember { mutableStateOf(false) }

    fun setFingering(i: Int, f: Fingering) =
        vm.updateFlute(flute.copy(fingerings = flute.fingerings.toMutableList().also { it[i] = f }))

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text("Mes instruments", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp))
            InstrumentsBar(vm)
        }
        item {
            Text("Ma flûte", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = flute.name, onValueChange = { vm.updateFlute(flute.copy(name = it)) },
                label = { Text("Nom") }, modifier = Modifier.fillMaxWidth(),
            )
            FluteTypePicker(flute, onPick = { t ->
                vm.updateFlute(
                    flute.copy(
                        type = t, holeCount = t.holeCount, saMidi = t.saMidi, saCents = 0,
                        name = if (flute.name == flute.type.defaultName) t.defaultName else flute.name,
                        fingerings = com.noterush.core.DefaultFingerings.forType(t),
                    )
                )
            })
        }
        item {
            Stepper(
                "Tonalité (note de base)",
                NoteNames.tonic(flute.saMidi, settings.naming),
                onMinus = { vm.updateFlute(flute.copy(saMidi = flute.saMidi - 1)) },
                onPlus = { vm.updateFlute(flute.copy(saMidi = flute.saMidi + 1)) },
            )
            Stepper(
                "Réglage fin (cents)", "${flute.saCents}",
                onMinus = { vm.updateFlute(flute.copy(saCents = flute.saCents - 5)) },
                onPlus = { vm.updateFlute(flute.copy(saCents = flute.saCents + 5)) },
            )
            Stepper(
                "Diapason La4 (Hz)", "${flute.a4Hz.roundToInt()}",
                onMinus = { vm.updateFlute(flute.copy(a4Hz = flute.a4Hz - 1)) },
                onPlus = { vm.updateFlute(flute.copy(a4Hz = flute.a4Hz + 1)) },
            )
            Stepper(
                "Nombre de trous", "${flute.holeCount}",
                onMinus = { if (flute.holeCount > 4) vm.updateFlute(flute.withHoleCount(flute.holeCount - 1)) },
                onPlus = { if (flute.holeCount < 10) vm.updateFlute(flute.withHoleCount(flute.holeCount + 1)) },
            )
            Text(
                "${NoteNames.tonic(flute.saMidi, settings.naming)} = ${flute.saHz.roundToInt()} Hz. Astuce : allumez l'écoute (bouton ci-dessous), jouez une note, " +
                    "puis touchez « Étalonner » sur son doigté.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { if (live.listening) vm.stopListening() else vm.startListening() }) {
                    Text(if (live.listening) "Arrêter l'écoute" else "Écouter")
                }
                OutlinedButton(onClick = { showExport = true }) { Text("Exporter / importer") }
            }
            if (live.listening) {
                Text(
                    live.match?.let {
                        "Entendu : ${NoteNames.display(it.fingering.swara, it.fingering.octave, flute.saMidi, settings.naming)} (${it.cents} cents)"
                    } ?: live.hz?.let { "Entendu : ${it.roundToInt()} Hz" } ?: "Jouez une note…",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            // Vérification : il manque des notes essentielles ?
            val missing = flute.defaults()
                .filter { d -> d.breath == Breath.NORMAL && d.octave == Octave.MADHYA && flute.fingeringFor(d.swara, d.octave) == null }
            if (missing.isNotEmpty()) Text(
                "⚠ Il manque ${missing.size} note(s) du médium : " +
                    missing.joinToString(", ") { NoteNames.display(it.swara, it.octave, flute.saMidi, settings.naming) } +
                    ". Les partitions afficheront la note la plus proche. Vérifiez la tonalité, relancez « Enregistrer ma flûte trou par trou », " +
                    "ou touchez « Doigtés par défaut » en bas.",
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
            )
            HorizontalDivider()
            Text("Doigtés (touchez un trou pour le changer)", style = MaterialTheme.typography.titleMedium)
            Text(
                "« Enregistrer le son » : touchez, puis jouez la note pendant 10 secondes (l'app n'en garde que le passage le plus régulier, 1,5 s). Ces sons servent " +
                    "d'accompagnement « Mes enregistrements » pendant le jeu.",
                style = MaterialTheme.typography.bodySmall,
            )
            androidx.compose.material3.Button(
                enabled = recording == null,
                onClick = { guided = true },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("🎙 Enregistrer ma flûte trou par trou") }
            recordMsg?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        }
        itemsIndexed(flute.fingerings) { i, f ->
            FingeringCard(
                f, flute, settings.naming,
                liveHz = live.hz,
                onChange = { setFingering(i, it) },
                onDelete = { vm.updateFlute(flute.copy(fingerings = flute.fingerings.filterIndexed { j, _ -> j != i })) },
                hasSample = sampleVersion >= 0 && vm.samples.has(f),
                isRecording = recording == vm.samples.key(f),
                anyRecording = recording != null,
                onRecord = { vm.recordSample(f) { err -> recordMsg = err ?: "Son enregistré ✓" } },
                onListen = { vm.previewSample(f) },
                onDeleteSample = { vm.deleteSample(f) },
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 24.dp)) {
                OutlinedButton(onClick = {
                    val new = Fingering(List(flute.holeCount) { HoleState.OPEN }, Swara.SA, Octave.MADHYA)
                    vm.updateFlute(flute.copy(fingerings = flute.fingerings + new))
                }) { Text("+ Ajouter un doigté") }
                TextButton(onClick = { confirmReset = true }) { Text("Doigtés par défaut") }
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Remettre les doigtés par défaut ?") },
            text = { Text("Vos doigtés et étalonnages seront remplacés.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.updateFlute(flute.copy(fingerings = flute.defaults()))
                    confirmReset = false
                }) { Text("Remettre") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Annuler") } },
        )
    }
    if (showExport) ExportDialog(vm) { showExport = false }
    if (guided) GuidedRecordingDialog(vm) { guided = false }
}

@Composable
private fun FingeringCard(
    f: Fingering,
    flute: FluteConfig,
    naming: NoteNaming,
    liveHz: Double?,
    onChange: (Fingering) -> Unit,
    onDelete: () -> Unit,
    hasSample: Boolean,
    isRecording: Boolean,
    anyRecording: Boolean,
    onRecord: () -> Unit,
    onListen: () -> Unit,
    onDeleteSample: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FingeringDiagram(f.holes, onHoleClick = { h ->
                onChange(f.copy(holes = f.holes.toMutableList().also { it[h] = it[h].next() }))
            })
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { menu = true }) { Text(NoteNames.pitchName(f.swara, flute.saMidi, naming)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    Swara.entries.forEach { s ->
                        DropdownMenuItem(text = { Text(NoteNames.pitchName(s, flute.saMidi, naming)) }, onClick = { onChange(f.copy(swara = s)); menu = false })
                    }
                }
                OutlinedButton(onClick = {
                    onChange(f.copy(octave = if (f.octave >= Octave.TAR) Octave.MANDRA else f.octave + 1))
                }) { Text(Octave.label(f.octave)) }
                OutlinedButton(onClick = {
                    onChange(f.copy(breath = if (f.breath == Breath.NORMAL) Breath.STRONG else Breath.NORMAL))
                }) { Text(if (f.breath == Breath.NORMAL) "normal" else "fort") }
            }
            Text(
                "${NoteNames.display(f.swara, f.octave, flute.saMidi, naming)} · attendu ${flute.expectedHz(f).roundToInt()} Hz · " +
                    "ajustement ${if (f.centsOffset >= 0) "+" else ""}${f.centsOffset} cents",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { onChange(f.copy(centsOffset = f.centsOffset - 5)) }) { Text("−5") }
                OutlinedButton(onClick = { onChange(f.copy(centsOffset = f.centsOffset + 5)) }) { Text("+5") }
                OutlinedButton(
                    enabled = liveHz != null,
                    onClick = {
                        // On mesure l'écart entre la note jouée et la note théorique (sans ajustement)
                        val nominal = flute.expectedHz(f.copy(centsOffset = 0))
                        val c = NoteMatcher.centsBetween(liveHz!!, nominal).roundToInt()
                        if (c in -60..60) onChange(f.copy(centsOffset = c))
                    },
                ) { Text("Étalonner") }
                TextButton(onClick = onDelete) { Text("Suppr.") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(enabled = !anyRecording, onClick = onRecord) {
                    Text(if (isRecording) "● Jouez la note 10 s…" else if (hasSample) "Réenregistrer" else "Enregistrer le son")
                }
                OutlinedButton(onClick = onListen) { Text("▶ Écouter") }
                if (hasSample) TextButton(onClick = onDeleteSample) { Text("Effacer le son") }
            }
            Text(
                if (hasSample) "Son : votre enregistrement" else "Son : flûte synthétisée (pas encore d'enregistrement)",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ExportDialog(vm: AppViewModel, onClose: () -> Unit) {
    var text by remember { mutableStateOf(vm.exportFlute()) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Configuration de la flûte") },
        text = {
            Column {
                Text("Copiez ce texte pour le sauvegarder, ou collez une configuration puis « Importer ».",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 6, maxLines = 12)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (vm.importFlute(text)) onClose() else error = "Texte non reconnu" }) { Text("Importer") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Fermer") } },
    )
}

/** Menu déroulant du type de flûte. Changer de type remplace les doigtés (après confirmation). */
@Composable
private fun FluteTypePicker(flute: com.noterush.core.FluteConfig, onPick: (com.noterush.core.FluteType) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<com.noterush.core.FluteType?>(null) }
    Box(Modifier.padding(top = 8.dp)) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Type : " + flute.type.label + "  ▾")
        }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            com.noterush.core.FluteType.entries.forEach { t ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text((if (t == flute.type) "✓ " else "") + t.label) },
                    onClick = { open = false; if (t != flute.type) pending = t },
                )
            }
        }
    }
    if (flute.type == com.noterush.core.FluteType.TRAVERSIERE || flute.type == com.noterush.core.FluteType.FLUTE_A_BEC)
        Text("Ordre des trous/clés : " + flute.type.holeNames.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
    pending?.let { t ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Passer à : ${t.label} ?") },
            text = { Text("La tonalité, le nombre de trous et les doigtés seront remplacés par ceux d'une ${t.label.lowercase()} classique. Vous pourrez tout ajuster ensuite, ou relancer « trou par trou ».") },
            confirmButton = { TextButton(onClick = { onPick(t); pending = null }) { Text("Changer") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Annuler") } },
        )
    }
}

/** Instruments du profil : on choisit celui qui est joué, on en ajoute ou on retire le courant. */
@Composable
private fun InstrumentsBar(vm: AppViewModel) {
    val list by vm.fluteList.collectAsStateWithLifecycle()
    val current by vm.flute.collectAsStateWithLifecycle()   // se met à jour quand on change d'instrument
    var adding by remember { mutableStateOf(false) }
    val names = list.map { it.name.ifBlank { it.type.label } } + "+ Ajouter"
    val selected = list.indexOfFirst { it == current }.coerceAtLeast(0)
    Seg(names, selected, { i -> if (i == list.size) adding = true else vm.switchFlute(i) }, Modifier.fillMaxWidth())
    Text("Le jeu, les doigtés et l'accordeur utilisent l'instrument choisi. Les partitions sont communes à tous.",
        style = MaterialTheme.typography.bodySmall)
    if (list.size > 1) TextButton(onClick = { vm.removeFlute(selected) }) { Text("Retirer cet instrument") }
    if (adding) AlertDialog(
        onDismissRequest = { adding = false },
        title = { Text("Ajouter un instrument") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                com.noterush.core.FluteType.entries.forEach { t ->
                    OutlinedButton(onClick = {
                        adding = false
                        vm.addFlute(com.noterush.core.FluteConfig(
                            name = t.defaultName, type = t, holeCount = t.holeCount, saMidi = t.saMidi, saCents = 0,
                            fingerings = com.noterush.core.DefaultFingerings.forType(t),
                        ))
                    }, modifier = Modifier.fillMaxWidth()) { Text(t.label) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { adding = false }) { Text("Annuler") } },
    )
}
