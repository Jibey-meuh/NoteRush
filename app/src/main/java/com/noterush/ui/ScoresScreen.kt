package com.noterush.ui

import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.noterush.ui.ImportState
import java.io.File
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noterush.core.NoteNames
import com.noterush.core.NoteNaming
import com.noterush.core.SargamParser
import com.noterush.core.Swara
import com.noterush.core.Score

/** Liste des partitions : jouer, modifier, créer. */
@Composable
fun ScoresScreen(vm: AppViewModel, onPlay: (Int) -> Unit) {
    val scores by vm.scores.collectAsStateWithLifecycle()
    val flute by vm.flute.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Int?>(null) }
    var composing by remember { mutableStateOf<Int?>(null) }
    var textDraft by remember { mutableStateOf<Score?>(null) }
    var exporting by remember { mutableStateOf<Int?>(null) }
    var discover by remember { mutableStateOf<Int?>(null) }  // onglet ouvert de « Idées pour ma flûte »   // -1 = nouvelle partition
    val importState by vm.importState.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var photoMenu by remember { mutableStateOf(false) }
    var fromSound by remember { mutableStateOf(false) }
    if (fromSound) AudioScoreDialog(vm, onClose = { fromSound = false })
    var noAi by remember { mutableStateOf(false) }
    var photoUri by remember { mutableStateOf<Uri?>(null) }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importFile(it) }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { vm.importPhoto(it) }
    }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) photoUri?.let { vm.importPhoto(it) }
    }
    fun withKey(action: () -> Unit) {
        if (!com.noterush.ai.AiClient.available(settings)) noAi = true else action()
    }
    fun launchCamera() {
        val dir = File(ctx.cacheDir, "photos").apply { mkdirs() }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", File(dir, "partition.jpg"))
        photoUri = uri
        takePhoto.launch(uri)
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Partitions", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp))
            Button(onClick = { composing = -1 }) { Text("+ Composer une partition") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { discover = 0 }) { Text("✨ Idées pour ma flûte") }
                OutlinedButton(onClick = { discover = 2 }) { Text("🔎 Chercher en ligne") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickFile.launch(arrayOf("*/*")) }) { Text("Importer un fichier") }
                Box {
                    OutlinedButton(onClick = { photoMenu = true }) { Text("Photo d'une partition") }
                    DropdownMenu(expanded = photoMenu, onDismissRequest = { photoMenu = false }) {
                        DropdownMenuItem(text = { Text("Prendre une photo") }, onClick = {
                            photoMenu = false; withKey { launchCamera() }
                        })
                        DropdownMenuItem(text = { Text("Choisir une image") }, onClick = {
                            photoMenu = false
                            withKey { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        })
                    }
                }
            }
            OutlinedButton(onClick = { fromSound = true }) { Text("🎤 Depuis un enregistrement sonore") }
            Text(
                "Fichiers acceptés : MIDI (.mid), MusicXML (.musicxml, .mxl), texte en lettres (C4 D4:0.5 E4 r…). La partition est adaptée " +
                    "automatiquement à la tonalité et aux notes de votre flûte.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        itemsIndexed(scores) { i, s ->
            Card(Modifier.fillMaxWidth().clickable { onPlay(i) }) {
                Column(Modifier.padding(12.dp)) {
                    Text(s.title, style = MaterialTheme.typography.titleMedium)
                    runCatching { s.notes }.getOrNull()?.let { notes ->
                        Text(NoteNames.preview(notes, flute.saMidi, settings.naming), style = MaterialTheme.typography.bodyMedium)
                    }
                    Text("${s.bpm} BPM · ${runCatching { s.notes.size }.getOrDefault(0)} notes", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onPlay(i) }) { Text("Jouer") }
                        OutlinedButton(onClick = { composing = i }) { Text("Modifier") }
                        OutlinedButton(onClick = { exporting = i }) { Text("Exporter") }
                    }
                }
            }
        }
    }

    when (val st = importState) {
        is ImportState.Busy -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Import en cours") },
            text = { Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { CircularProgressIndicator(); Text(st.message) } },
            confirmButton = {},
        )
        is ImportState.Failed -> AlertDialog(
            onDismissRequest = { vm.clearImport() },
            title = { Text("Import impossible") },
            text = { Text(st.message) },
            confirmButton = { TextButton(onClick = { vm.clearImport() }) { Text("OK") } },
        )
        is ImportState.Ready -> ScoreEditor(
            saMidi = flute.saMidi,
            naming = settings.naming,
            initial = st.fitted.score,
            info = st.fitted.report() + " Vérifiez les notes, corrigez si besoin, puis enregistrez.",
            onSave = { s -> vm.updateScores(scores + s); vm.clearImport() },
            onDelete = null,
            onClose = { vm.clearImport() },
        )
        ImportState.Idle -> {}
    }
    if (noAi) AlertDialog(
        onDismissRequest = { noAi = false },
        title = { Text("IA indisponible") },
        text = { Text("L'IA n'est pas disponible dans cette version de l'app.") },
        confirmButton = { TextButton(onClick = { noAi = false }) { Text("OK") } },
    )


    exporting?.let { idx ->
        scores.getOrNull(idx)?.let { sc -> ExportDialog(sc, flute, settings) { exporting = null } }
    }
    discover?.let { t -> DiscoverDialog(vm, t, onPlay = { i -> discover = null; onPlay(i) }, onClose = { discover = null }) }

    editing?.let { idx ->
        ScoreEditor(
            saMidi = flute.saMidi,
            naming = settings.naming,
            initial = textDraft ?: scores.getOrNull(idx) ?: Score("Nouvelle partition", 70, "S R G m P"),
            onSave = { s ->
                vm.updateScores(if (idx < 0) scores + s else scores.toMutableList().also { it[idx] = s })
                editing = null; textDraft = null
            },
            onDelete = if (idx >= 0) ({ vm.updateScores(scores.filterIndexed { j, _ -> j != idx }); editing = null; textDraft = null }) else null,
            onClose = { editing = null; textDraft = null },
        )
    }
    composing?.let { idx ->
        ScoreComposer(
            vm = vm,
            initial = scores.getOrNull(idx) ?: Score("Ma partition", 80, ""),
            onSave = { s ->
                vm.updateScores(if (idx < 0) scores + s else scores.toMutableList().also { it[idx] = s })
                composing = null
            },
            onDelete = if (idx >= 0) ({ vm.updateScores(scores.filterIndexed { j, _ -> j != idx }); composing = null }) else null,
            onOpenText = { s -> textDraft = s; editing = idx; composing = null },
            onClose = { composing = null },
        )
    }
}

@Composable
private fun ScoreEditor(saMidi: Int, naming: NoteNaming, initial: Score, info: String? = null, onSave: (Score) -> Unit, onDelete: (() -> Unit)?, onClose: () -> Unit) {
    var title by remember { mutableStateOf(initial.title) }
    var bpm by remember { mutableStateOf(initial.bpm.toString()) }
    var text by remember { mutableStateOf(initial.text) }
    val parsed = runCatching { SargamParser.parse(text) }
    val error = parsed.exceptionOrNull()?.message

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Partition") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                info?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                OutlinedTextField(title, { title = it }, label = { Text("Titre") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(bpm, { bpm = it.filter(Char::isDigit) }, label = { Text("Tempo (BPM)") })
                OutlinedTextField(text, { text = it }, label = { Text("Notes") }, minLines = 4, maxLines = 10, modifier = Modifier.fillMaxWidth())
                parsed.getOrNull()?.let { Text("Aperçu : " + NoteNames.preview(it, saMidi, naming, max = 40), style = MaterialTheme.typography.bodyMedium) }
                Text(error ?: "✓ Partition valide", color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                Text(
                    "Aide : S R G m P D N = " + listOf(Swara.SA, Swara.RE, Swara.GA, Swara.MA, Swara.PA, Swara.DHA, Swara.NI)
                        .joinToString(" ") { NoteNames.pitchName(it, saMidi, naming) } +
                        " · minuscule r g d n = un demi-ton plus bas (komal) · M = un demi-ton plus haut (tivra) · " +
                        "S' = aigu · .P = grave · « - » prolonge d'un temps · S:0.5 = demi-temps · _ = silence · | = barre",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = error == null, onClick = {
                onSave(Score(title.ifBlank { "Sans titre" }, bpm.toIntOrNull()?.coerceIn(20, 300) ?: 70, text))
            }) { Text("Enregistrer") }
        },
        dismissButton = {
            Row {
                onDelete?.let { TextButton(onClick = it) { Text("Supprimer") } }
                TextButton(onClick = onClose) { Text("Annuler") }
            }
        },
    )
}

/** Explique comment obtenir la clé gratuite et permet de la coller directement. */
@Composable
fun AiKeyDialog(current: String, onSave: (String) -> Unit, onClose: () -> Unit) {
    var key by remember { mutableStateOf(current) }
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Clé gratuite pour lire les photos") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Pour lire une photo de partition, l'app utilise l'IA gratuite de Google (Gemini). " +
                        "Il vous faut une clé personnelle, gratuite et sans carte bancaire :",
                )
                Text("1. Touchez « Créer ma clé » (connectez-vous avec votre compte Google).")
                Text("2. Touchez « Create API key » (Créer une clé API), puis copiez la clé (elle commence par AIza…).")
                Text("3. Revenez ici et collez-la ci-dessous.")
                OutlinedButton(onClick = { uriHandler.openUri("https://aistudio.google.com/apikey") }) { Text("Créer ma clé") }
                OutlinedTextField(key, { key = it }, label = { Text("Clé (AIza…)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(
                    "La clé reste sur votre téléphone. Les photos sont envoyées à Google uniquement quand vous " +
                        "utilisez cette fonction.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = { TextButton(enabled = key.isNotBlank(), onClick = { onSave(key) }) { Text("Enregistrer") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Annuler") } },
    )
}

@Composable
private fun ExportDialog(
    score: com.noterush.core.Score,
    flute: com.noterush.core.FluteConfig,
    settings: com.noterush.data.AppSettings,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun run(block: suspend () -> Unit) {
        scope.launch {
            busy = true; error = null
            runCatching { block() }.onFailure { error = "Export impossible : ${it.message ?: it.javaClass.simpleName}" }
            busy = false
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Exporter « ${score.title} »") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Choisissez le format, puis l'application où l'envoyer (mail, Drive, WhatsApp, impression…).",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { run {
                    val t = ScoreExport.appText(score, flute, settings)
                    ScoreExport.share(ctx, ScoreExport.textFile(ctx, score, t, "txt"), "text/plain", score.title, t)
                } }) { Text("Texte (lettres C D E)") }
                OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { run {
                    val t = ScoreExport.abc(score, flute, settings)
                    ScoreExport.share(ctx, ScoreExport.textFile(ctx, score, t, "abc"), "text/plain", score.title, t)
                } }) { Text("ABC (texte standard)") }
                OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { run {
                    val f = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { ScoreExport.pdf(ctx, score, flute, settings) }
                    ScoreExport.share(ctx, f, "application/pdf", score.title)
                } }) { Text("PDF (partition)") }
                OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { run {
                    val f = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { ScoreExport.jpg(ctx, score, flute, settings) }
                    ScoreExport.share(ctx, f, "image/jpeg", score.title)
                } }) { Text("Image JPG (partition)") }
                if (busy) CircularProgressIndicator()
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Fermer") } },
    )
}
