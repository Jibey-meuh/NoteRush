package com.noterush.ui

import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.font.FontWeight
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
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noterush.core.NoteNames
import com.noterush.core.NoteNaming
import com.noterush.core.SargamParser
import com.noterush.core.Swara
import com.noterush.core.Score

/** Liste des partitions : jouer, modifier, créer. */
@Composable
fun ScoresScreen(vm: AppViewModel, editRequest: Int? = null, onEditHandled: () -> Unit = {}, onPlay: (Int) -> Unit) {
    val scores by vm.scores.collectAsStateWithLifecycle()
    val sheets by vm.sheets.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val flute by vm.flute.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Int?>(null) }
    var composing by remember { mutableStateOf<Int?>(null) }
    // « Modifier » demandé depuis la fin d'une lecture : on ouvre directement l'éditeur
    androidx.compose.runtime.LaunchedEffect(editRequest) { if (editRequest != null) { composing = editRequest; onEditHandled() } }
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
    var onlyFavorites by remember { mutableStateOf(false) }
    var pasteCode by remember { mutableStateOf(false) }
    var voiceRange by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Int?>(null) }
    var analysing by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    var transposing by remember { mutableStateOf<Int?>(null) }
    val chosen = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    var confirmMulti by remember { mutableStateOf(false) }
    var adaptMsg by remember { mutableStateOf<String?>(null) }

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
            Text("Bibliothèque", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp))
            // Instrument : les mêmes partitions se jouent à la voix ou à la flûte
            Text("Jouer avec", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
            val fluteList by vm.fluteList.collectAsStateWithLifecycle()
            val instSel = if (settings.voiceSelected) 0 else 1 + fluteList.indexOfFirst { it.uid == flute.uid }.coerceAtLeast(0)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (listOf("🎤 Ma voix") + fluteList.map { "🪈 " + it.name.ifBlank { it.type.label } }).forEachIndexed { k, label ->
                    androidx.compose.material3.FilterChip(selected = k == instSel, onClick = {
                        if (k == 0) vm.updateSettings(settings.copy(instrument = "voice"))
                        else {
                            vm.switchFlute(k - 1)
                            if (settings.voiceSelected) vm.updateSettings(settings.copy(instrument = "flute"))
                        }
                    }, label = { Text(label) })
                }
            }
            if (settings.voiceSelected) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("Tessiture : " + NoteNames.western(settings.voiceLow, settings.naming.takeIf { it != NoteNaming.SARGAM } ?: NoteNaming.SOLFEGE) +
                    " à " + NoteNames.western(settings.voiceHigh, settings.naming.takeIf { it != NoteNaming.SARGAM } ?: NoteNaming.SOLFEGE),
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { voiceRange = true }) { Text("Changer") }
                TextButton(onClick = { analysing = true }) { Text("🎙 Analyser") }
            }
            Seg(listOf("Toutes", "★ Favorites"), if (onlyFavorites) 1 else 0, { onlyFavorites = it == 1 }, Modifier.fillMaxWidth())
            if (!selecting) TextButton(onClick = { selecting = true; chosen.clear() }) { Text("☑ Sélectionner pour supprimer") }
            else Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${chosen.size} choisie(s)", modifier = Modifier.weight(1f))
                TextButton(onClick = { chosen.clear(); chosen.addAll(sheets.map { it.id }) }) { Text("Tout") }
                Button(enabled = chosen.isNotEmpty(), onClick = { confirmMulti = true }) { Text("🗑 Supprimer") }
                TextButton(onClick = { selecting = false; chosen.clear() }) { Text("Annuler") }
            }
            Button(onClick = { composing = -1 }) { Text("+ Composer une partition") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { discover = 0 }) { Text("✨ Idées et recherche") }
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
            OutlinedButton(onClick = { pasteCode = true }) { Text("📋 Coller un code simple (avec paroles)") }
            Text(
                "Fichiers acceptés : MIDI (.mid), MusicXML (.musicxml, .mxl), texte en lettres (C4 D4:0.5 E4 r…). Les partitions " +
                    "restent telles qu'elles sont écrites ; « Transposer » en crée une copie pour l'instrument choisi en haut.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        // Favoris d'abord, puis le reste dans l'ordre de la bibliothèque
        val shown = scores.indices.filter { !onlyFavorites || sheets.getOrNull(it)?.favorite == true }
            .sortedBy { if (sheets.getOrNull(it)?.favorite == true) 0 else 1 }
        if (shown.isEmpty() && onlyFavorites) item {
            Text("Aucune partition favorite pour l'instant. Touchez ☆ sur une partition pour l'ajouter ici.", style = MaterialTheme.typography.bodyMedium)
        }
        items(shown, key = { sheets.getOrNull(it)?.id ?: it.toString() }) { i ->
            val s = scores[i]
            val sheet = sheets.getOrNull(i)
            val instrument = if (settings.voiceSelected) "voice" else com.noterush.core.Progress.fluteKey(flute.uid)
            val best = com.noterush.core.Progress.best(progress, s.title, instrument)
            val sid = sheet?.id ?: i.toString()
            Card(Modifier.fillMaxWidth().clickable {
                if (selecting) { if (sid in chosen) chosen.remove(sid) else chosen.add(sid) } else onPlay(i)
            }) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        if (selecting) androidx.compose.material3.Checkbox(checked = sid in chosen,
                            onCheckedChange = { c -> if (c) chosen.add(sid) else chosen.remove(sid) })
                        Text(s.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        com.noterush.core.Progress.medal(best)?.let { Text(it, style = MaterialTheme.typography.titleLarge) }
                        TextButton(onClick = { vm.toggleFavorite(i) }) {
                            Text(if (sheet?.favorite == true) "★" else "☆", style = MaterialTheme.typography.titleLarge)
                        }
                    }
                    if (sheet?.hasLyrics == true) Text("🎤 " + sheet.lyricsText().take(60) + if (sheet.lyricsText().length > 60) "…" else "",
                        style = MaterialTheme.typography.bodySmall)
                    best?.let { Text("Record ${com.noterush.core.Progress.instrumentIcon(instrument)} : ${it.points} pts · justesse ${it.pitch} % · rythme ${it.rhythm} %",
                        style = MaterialTheme.typography.bodySmall) }
                    Text("♩ ${s.bpm} BPM · ${sheet?.pitched?.size ?: runCatching { s.notes.size }.getOrDefault(0)} notes · " +
                        com.noterush.core.SheetLevel.label(sheet?.difficulty ?: 0), style = MaterialTheme.typography.bodyMedium)
                    if (!selecting) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onPlay(i) }) { Text("Jouer") }
                        OutlinedButton(onClick = { composing = i }) { Text("Modifier") }
                        OutlinedButton(onClick = { exporting = i }) { Text("Exporter") }
                    }
                    if (!selecting) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        TextButton(onClick = { vm.duplicateScore(i); adaptMsg = "« ${s.title} » dupliquée : la copie est juste en dessous." }) { Text("⧉ Dupliquer") }
                        // Transposer vers l'instrument choisi en haut (voix ou flûte)
                        TextButton(onClick = { transposing = i }) { Text("🔀 Transposer") }
                        Box(Modifier.weight(1f))
                        TextButton(onClick = { deleting = i }) { Text("🗑", fontSize = 22.sp) }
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
            initialLyrics = st.fitted.lyrics,
            info = st.fitted.report() + " Vérifiez les notes, corrigez si besoin, puis enregistrez.",
            onSave = { s, ly -> vm.addScore(s, com.noterush.core.SheetOrigin.IMPORTED, ly); vm.clearImport() },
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


    deleting?.let { di ->
        val t = scores.getOrNull(di)?.title ?: ""
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Supprimer « $t » ?") },
            text = { Text("La partition sera retirée de ta bibliothèque. Cette action est définitive.") },
            confirmButton = { TextButton(onClick = { vm.deleteScore(di); deleting = null }) { Text("Supprimer") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Annuler") } },
        )
    }

    adaptMsg?.let { msg ->
        AlertDialog(onDismissRequest = { adaptMsg = null }, text = { Text(msg) },
            confirmButton = { TextButton(onClick = { adaptMsg = null }) { Text("OK") } })
    }
    if (pasteCode) PasteCodeDialog(onAdd = { sh -> vm.addSheet(sh); pasteCode = false }, onClose = { pasteCode = false })
    if (analysing) VoiceAnalysisDialog(vm, onClose = { analysing = false })
    transposing?.let { ti ->
        AlertDialog(
            onDismissRequest = { transposing = null },
            title = { Text("Transposer « ${scores.getOrNull(ti)?.title ?: ""} »") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Une copie est créée, l'original ne change pas.", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { adaptMsg = vm.transposeOctave(ti, -12); transposing = null }, modifier = Modifier.fillMaxWidth()) { Text("⬇ Octave en dessous") }
                    OutlinedButton(onClick = { adaptMsg = vm.transposeOctave(ti, 12); transposing = null }, modifier = Modifier.fillMaxWidth()) { Text("⬆ Octave au-dessus") }
                    OutlinedButton(onClick = {
                        adaptMsg = if (settings.voiceSelected) vm.transposeForVoice(ti) else vm.adaptScoreToFlute(ti); transposing = null
                    }, modifier = Modifier.fillMaxWidth()) { Text(if (settings.voiceSelected) "🎯 Dans ma tessiture (auto)" else "🪈 Adapter à ${flute.name}") }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { transposing = null }) { Text("Annuler") } },
        )
    }
    if (confirmMulti) AlertDialog(
        onDismissRequest = { confirmMulti = false },
        title = { Text("Supprimer ${chosen.size} partition(s) ?") },
        text = { Text("Elles seront retirées de ta bibliothèque. C'est définitif.") },
        confirmButton = { TextButton(onClick = {
            vm.deleteSheets(chosen.toSet()); chosen.clear(); selecting = false; confirmMulti = false
        }) { Text("Supprimer") } },
        dismissButton = { TextButton(onClick = { confirmMulti = false }) { Text("Annuler") } },
    )
    if (voiceRange) VoiceRangeDialog(settings.voiceLow, settings.voiceHigh, settings.naming, onPick = { lo, hi ->
        vm.updateSettings(settings.copy(voiceLow = lo, voiceHigh = hi)); voiceRange = false
    }, onClose = { voiceRange = false })

    exporting?.let { idx ->
        scores.getOrNull(idx)?.let { sc -> ExportDialog(sc, flute, settings, sheets.getOrNull(idx)) { exporting = null } }
    }
    discover?.let { t -> DiscoverDialog(vm, t, onPlay = { i -> discover = null; onPlay(i) }, onClose = { discover = null }) }

    editing?.let { idx ->
        ScoreEditor(
            saMidi = flute.saMidi,
            naming = settings.naming,
            initial = textDraft ?: scores.getOrNull(idx) ?: Score("Nouvelle partition", 70, "S R G m P"),
            initialLyrics = sheets.getOrNull(idx)?.lyrics,
            onSave = { s, ly ->
                if (idx < 0) vm.addScore(s, lyrics = ly) else vm.replaceScore(idx, s, ly)
                editing = null; textDraft = null
            },
            onDelete = if (idx >= 0) ({ vm.deleteScore(idx); editing = null; textDraft = null }) else null,
            onClose = { editing = null; textDraft = null },
        )
    }
    composing?.let { idx ->
        ScoreComposer(
            vm = vm,
            initial = scores.getOrNull(idx) ?: Score("Ma partition", 80, ""),
            initialLevel = sheets.getOrNull(idx)?.level,
            autoLevel = sheets.getOrNull(idx)?.difficulty ?: 0,
            onSave = { s, lvl ->
                if (idx < 0) { vm.addScore(s); vm.setLevel(vm.sheets.value.lastIndex, lvl) }
                else { vm.replaceScore(idx, s); vm.setLevel(idx, lvl) }
                composing = null
            },
            onDelete = if (idx >= 0) ({ vm.deleteScore(idx); composing = null }) else null,
            onOpenText = { s -> textDraft = s; editing = idx; composing = null },
            onClose = { composing = null },
        )
    }
}

@Composable
private fun ScoreEditor(
    saMidi: Int, naming: NoteNaming, initial: Score, info: String? = null, initialLyrics: List<String?>? = null,
    onSave: (Score, List<String?>) -> Unit, onDelete: (() -> Unit)?, onClose: () -> Unit,
) {
    var title by remember { mutableStateOf(initial.title) }
    var bpm by remember { mutableStateOf(initial.bpm.toString()) }
    // Les notes s'écrivent en code simple (C4 D4:0.5 E4/syllabe r), comme à l'import et à l'export
    var text by remember {
        val sheet = runCatching { com.noterush.core.Sheet.fromFluteScore(initial, saMidi) }.getOrNull()
        val withLyrics = sheet?.let { sh ->
            if (initialLyrics != null && initialLyrics.size == sh.notes.size) sh.copy(notes = sh.notes.mapIndexed { i, n -> n.copy(lyric = initialLyrics[i]) }) else sh
        }
        mutableStateOf(withLyrics?.let { com.noterush.core.SimpleCode.format(it).lines().drop(2).joinToString("\n").trim() } ?: "")
    }
    val parsed = runCatching { com.noterush.core.SimpleCode.parse(text) }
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
                parsed.getOrNull()?.let { sh ->
                    Text("Aperçu : " + NoteNames.preview(sh.relativeTo(saMidi).notes, saMidi, naming, max = 40), style = MaterialTheme.typography.bodyMedium)
                    if (sh.hasLyrics) Text("Paroles : " + sh.lyricsText(), style = MaterialTheme.typography.bodySmall)
                }
                Text(error ?: "✓ Partition valide", color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                Text(
                    "Aide : C D E F G A B = Do Ré Mi Fa Sol La Si, suivis de l'octave (C4 = Do du milieu ; Do4 marche aussi) · " +
                        "F#4 = dièse, Bb3 = bémol · C4:2 = 2 temps, C4:0.5 = demi-temps · C4/Au = syllabe chantée (lu- = mot coupé) · " +
                        "r = silence · « - » prolonge d'un temps · | = barre de mesure",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = error == null, onClick = {
                val sh = parsed.getOrNull() ?: return@TextButton
                onSave(sh.relativeTo(saMidi).copy(title = title.ifBlank { "Sans titre" }, bpm = bpm.toIntOrNull()?.coerceIn(20, 300) ?: 70), sh.lyrics)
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
    sheet: com.noterush.core.Sheet?,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showCode by remember { mutableStateOf(false) }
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
                Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { showCode = true }) {
                    Text("👁 Afficher le code simple")
                }
                OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { run {
                    val t = ScoreExport.appText(score, flute, settings, sheet)
                    ScoreExport.share(ctx, ScoreExport.textFile(ctx, score, t, "txt"), "text/plain", score.title, t)
                } }) { Text(if (sheet?.hasLyrics == true) "Code simple (lettres C D E + paroles)" else "Code simple (lettres C D E)") }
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
    if (showCode) {
        val code = remember { ScoreExport.appText(score, flute, settings, sheet) }
        val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
        var copied by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showCode = false },
            title = { Text("Code simple de « ${score.title} »") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Texte sélectionnable : on peut aussi en copier un morceau à la main
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(code, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                    if (copied) Text("✓ Copié : vous pouvez le coller où vous voulez.", color = MaterialTheme.colorScheme.primary)
                }
            },
            confirmButton = {
                TextButton(onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(code)); copied = true }) { Text("📋 Copier") }
            },
            dismissButton = { TextButton(onClick = { showCode = false }) { Text("Fermer") } },
        )
    }
}


/** Coller une partition en code simple (C4/Au C4/clair…), paroles comprises. */
@Composable
private fun PasteCodeDialog(onAdd: (com.noterush.core.Sheet) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Coller un code simple") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Exemple :\n# Au clair de la lune\n# 100 BPM\nC4/Au C4/clair C4/de D4/la | E4:2/lu- D4:2/ne",
                    style = MaterialTheme.typography.bodySmall)
                Text("Note (C4 = Do du milieu), « :2 » = durée en temps, « /syllabe » = parole, « r » = silence.",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(text, { text = it; error = null }, Modifier.fillMaxWidth(), minLines = 5, label = { Text("Code") })
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                runCatching { com.noterush.core.SimpleCode.parse(text, "Ma partition", origin = com.noterush.core.SheetOrigin.IMPORTED) }
                    .onSuccess(onAdd).onFailure { error = it.message ?: "Code illisible" }
            }) { Text("Ajouter") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Annuler") } },
    )
}

/** Réglage de la tessiture : un type de voix en un geste, ou note la plus grave / la plus aiguë à la main. */
@Composable
private fun VoiceRangeDialog(low: Int, high: Int, naming: NoteNaming, onPick: (Int, Int) -> Unit, onClose: () -> Unit) {
    var lo by remember { mutableStateOf(low) }
    var hi by remember { mutableStateOf(high) }
    val nm = if (naming == NoteNaming.SARGAM) NoteNaming.SOLFEGE else naming
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Ma tessiture") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Choisissez votre type de voix, ou réglez votre note la plus grave et la plus aiguë. " +
                    "Les partitions seront transposées pour tomber dans cette zone.", style = MaterialTheme.typography.bodySmall)
                com.noterush.core.VoiceRange.entries.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { v ->
                            OutlinedButton(onClick = { lo = v.low; hi = v.high }, modifier = Modifier.weight(1f),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp)) { Text(v.label) }
                        }
                    }
                }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Plus grave : " + NoteNames.western(lo, nm), modifier = Modifier.weight(1f))
                    TextButton(onClick = { lo = (lo - 1).coerceAtLeast(28) }) { Text("−") }
                    TextButton(onClick = { lo = (lo + 1).coerceAtMost(hi - 12) }) { Text("+") }
                }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Plus aiguë : " + NoteNames.western(hi, nm), modifier = Modifier.weight(1f))
                    TextButton(onClick = { hi = (hi - 1).coerceAtLeast(lo + 12) }) { Text("−") }
                    TextButton(onClick = { hi = (hi + 1).coerceAtMost(96) }) { Text("+") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(lo, hi) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Annuler") } },
    )
}

/** Analyse de la tessiture : on chante du plus grave au plus aigu, l'app retient le registre utile. */
@Composable
private fun VoiceAnalysisDialog(vm: AppViewModel, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var phase by remember { mutableStateOf(0) }   // 0 = consigne, 1 = enregistrement, 2 = résultat
    var left by remember { mutableStateOf(12) }
    var result by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val nm = if (settings.naming == NoteNaming.SARGAM) NoteNaming.SOLFEGE else settings.naming
    AlertDialog(
        onDismissRequest = { if (phase != 1) onClose() },
        title = { Text("Analyser ma voix") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (phase) {
                    0 -> Text("Appuie sur Commencer, puis chante « a » doucement, de ta note la plus grave à ta note la plus aiguë, " +
                        "en glissant pendant 12 secondes. Ne force pas.")
                    1 -> Text("Chante maintenant… encore $left s", fontWeight = FontWeight.Bold)
                    else -> result?.let { (lo, hi) ->
                        Text("Ta tessiture : de ${NoteNames.western(lo, nm)} à ${NoteNames.western(hi, nm)}.\n" +
                            "Les partitions copiées « pour ma voix » seront transposées dans cette zone.")
                    } ?: Text("Pas assez de notes chantées. Réessaie en chantant plus fort et plus longtemps.")
                }
            }
        },
        confirmButton = {
            when (phase) {
                0 -> TextButton(onClick = {
                    phase = 1; left = 12
                    scope.launch {
                        val heard = vm.sampleVoice(12) { left = it }
                        val r = com.noterush.core.VoiceFit.range(heard)
                        result = r; phase = 2
                    }
                }) { Text("Commencer") }
                1 -> {}
                else -> TextButton(onClick = {
                    result?.let { (lo, hi) -> vm.updateSettings(settings.copy(voiceLow = lo, voiceHigh = hi)) }
                    onClose()
                }, enabled = result != null) { Text("Appliquer") }
            }
        },
        dismissButton = { if (phase != 1) TextButton(onClick = onClose) { Text("Fermer") } },
    )
}
