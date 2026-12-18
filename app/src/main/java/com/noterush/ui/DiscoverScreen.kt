package com.noterush.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noterush.core.FittedScore
import com.noterush.core.NoteNames
import com.noterush.core.Playability
import com.noterush.core.Repertoire
import com.noterush.core.ScaleMaker
import com.noterush.core.ScalePattern
import com.noterush.core.ScaleType
import com.noterush.core.SargamParser
import com.noterush.core.Score
import com.noterush.core.Suggestion
import com.noterush.online.FoundTune
import com.noterush.online.TuneSearch
import kotlinx.coroutines.launch

private fun levelColor(l: Playability) = when (l) {
    Playability.EASY -> Color(0xFF2E7D32)
    Playability.OK -> Color(0xFF1565C0)
    Playability.OCTAVE -> Color(0xFFB26A00)
    Playability.NO -> Color(0xFF9E9E9E)
}

/** Résultat d'une recherche en ligne, une fois adapté à la flûte. */
private data class OnlineRow(val tune: FoundTune, val fitted: FittedScore? = null, val level: Playability? = null, val error: String? = null)

/**
 * « Idées pour ma flûte » : airs faciles et gammes jouables avec les notes de VOTRE flûte,
 * et recherche d'airs gratuits en ligne, avec pour chacun : jouable ou non, et ajout au répertoire.
 */
@Composable
fun DiscoverDialog(vm: AppViewModel, initialTab: Int, onPlay: (Int) -> Unit, onClose: () -> Unit) {
    val flute by vm.flute.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val scores by vm.scores.collectAsStateWithLifecycle()
    val bc = LocalNoteRush.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(initialTab) }

    val extraTunes by vm.extraTunes.collectAsStateWithLifecycle()
    val tunes = remember(flute, extraTunes) { Repertoire.tunes(flute, extraTunes) }
    val scales = remember(flute) { com.noterush.core.ScaleMaker.suggestions(flute) }
    val available = remember(flute) {
        flute.fingerings.map { it.swara to it.octave }.distinct()
            .sortedBy { it.first.semitone + 12 * it.second }
            .joinToString(" ") { NoteNames.display(it.first, it.second, flute.saMidi, settings.naming) }
    }

    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val online = remember { mutableStateListOf<OnlineRow>() }

    fun add(score: Score, play: Boolean) {
        val existing = scores.indexOfFirst { it.title == score.title && it.text == score.text }
        if (existing >= 0) { if (play) onPlay(existing) else message = "« ${score.title} » est déjà dans vos partitions."; return }
        vm.addScore(score, com.noterush.core.SheetOrigin.IMPORTED)
        message = "« ${score.title} » ajouté à vos partitions ✓"
        if (play) onPlay(scores.size)
    }

    fun fitRow(row: OnlineRow): OnlineRow {
        val m = row.tune.melody ?: return row
        return runCatching { Repertoire.evaluate(m, flute) }
            .fold({ (f, l) -> row.copy(fitted = f, level = l) }, { row.copy(error = "Notes illisibles") })
    }

    fun searchSession() {
        if (query.isBlank()) return
        scope.launch {
            busy = "Recherche sur The Session…"; message = null; online.clear()
            runCatching { TuneSearch.searchSession(query) }.onSuccess { found ->
                if (found.isEmpty()) message = "Aucun air trouvé. Essayez le nom anglais ou irlandais (ex. « Kesh », « Butterfly »)."
                online.addAll(found.map { OnlineRow(it) })
                // On récupère les notes de chaque air, l'un après l'autre
                for (i in found.indices) {
                    busy = "Vérification des airs ${i + 1}/${found.size}…"
                    val r = runCatching { TuneSearch.loadSession(found[i]) }
                    if (i < online.size) online[i] = r.fold({ fitRow(OnlineRow(it)) }, { OnlineRow(found[i], error = it.message ?: "Partition illisible") })
                }
            }.onFailure { message = it.message }
            busy = null
        }
    }

    /** Va chercher d'autres airs faciles et libres, garde seulement ceux jouables avec la flûte. */
    fun findMoreEasy() {
        scope.launch {
            message = null
            val known = tunes.map { it.score.title }
            val found = ArrayList<com.noterush.core.Melody>()
            runCatching {
                if (com.noterush.ai.AiClient.available(settings)) {
                    busy = "L'IA cherche des airs faciles du domaine public…"
                    val pitches = flute.fingerings.filter { f -> f.holes.none { it == com.noterush.core.HoleState.HALF } }
                        .map { flute.saMidi + it.semitonesFromSa }.distinct().sorted()
                        .joinToString(" ") { com.noterush.core.NoteNames.midiName(it) }
                    val q = "very easy beginner melodies (children's songs, old popular songs, folk songs from around the world) " +
                        "with a small range, that can be played using only these pitches after transposition: $pitches. " +
                        "Different from: " + known.joinToString(", ")
                    TuneSearch.searchAi(settings, q).mapNotNullTo(found) { it.melody }
                } else {
                    val queries = listOf("waltz", "polka", "air", "march", "lullaby", "slow air")
                    val q = queries[(extraTunes.size / 3) % queries.size]
                    busy = "Recherche d'airs simples sur The Session…"
                    val list = TuneSearch.searchSession(q).filter { t -> known.none { it.equals(t.title, true) } }.take(8)
                    list.forEachIndexed { i, t ->
                        busy = "Vérification des airs ${i + 1}/${list.size}…"
                        runCatching { TuneSearch.loadSession(t) }.getOrNull()?.melody?.let { found += it }
                    }
                }
            }.onFailure { message = it.message }
            val keep = found.filter { m ->
                m.notes.size <= 90 && runCatching { Repertoire.evaluate(m, flute).second }.getOrNull()
                    .let { it != null && it != Playability.NO }
            }
            if (found.isNotEmpty() && keep.isEmpty() && message == null) message =
                "J'ai trouvé ${found.size} air(s) (${found.joinToString(", ") { it.title }}), mais il leur manque des notes sur votre flûte. " +
                    "Vérifiez « Ma flûte » : il faut au moins une octave complète de Sa à Sa'."
            vm.addExtraTunes(keep.map { Repertoire.toCSargam(it) })
            if (message == null) message = if (keep.isEmpty()) "Pas de nouvel air jouable trouvé cette fois. Réessayez : la recherche change à chaque fois."
                else "${keep.size} nouvel${if (keep.size > 1) "s" else ""} air${if (keep.size > 1) "s" else ""} facile${if (keep.size > 1) "s" else ""} ajouté${if (keep.size > 1) "s" else ""} à la liste ✓" +
                    if (!com.noterush.ai.AiClient.available(settings)) "" else ""
            busy = null
        }
    }

    val invented = remember { mutableStateListOf<Suggestion>() }

    /** Fait inventer un air facile par l'IA avec les notes de la flûte (tirage au sort si l'IA ne répond pas). */
    fun inventTune() {
        scope.launch {
            message = null
            val sheet = runCatching {
                if (!com.noterush.ai.AiClient.available(settings)) error("IA indisponible")
                busy = "L'IA invente un air facile pour ta flûte…"
                val seed = kotlin.random.Random.nextInt(1, 100000)
                val answer = com.noterush.ai.AiClient.ask(settings, com.noterush.core.TuneMaker.prompt(flute, seed))
                com.noterush.core.TuneMaker.fromAi(com.noterush.ai.AiClient.clean(answer), flute)
            }.getOrElse {
                message = "L'IA n'a pas pu répondre (${it.message}) : voici un air tiré au sort à la place."
                com.noterush.core.TuneMaker.random(flute)
            }
            busy = null
            val score = sheet.toFluteScore(flute)
            val level = runCatching { Repertoire.evaluate(sheet.toMelody(), flute).second }.getOrDefault(Playability.OK)
            invented.add(0, Suggestion(score, level, "Air original inventé pour ta flûte, avec ses notes faciles.", false))
            if (message == null) message = "« ${score.title} » est prêt, juste en dessous ✓"
        }
    }

    fun searchAi() {
        if (query.isBlank()) return
        if (!com.noterush.ai.AiClient.available(settings)) { message = "L'IA n'est pas disponible dans cette version de l'app."; return }
        scope.launch {
            busy = "L'IA cherche des airs du domaine public…"; message = null; online.clear()
            runCatching { TuneSearch.searchAi(settings, query) }
                .onSuccess { found ->
                    if (found.isEmpty()) message = "L'IA n'a rien trouvé de libre de droits pour cette recherche."
                    online.addAll(found.map { fitRow(OnlineRow(it)) })
                }
                .onFailure { message = it.message }
            busy = null
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(bc.bg)) {
            Column(Modifier.fillMaxSize().padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Idées pour ma flûte", fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 24.sp, color = bc.ink,
                        modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose) { Text("Fermer", color = bc.ink) }
                }
                Seg(listOf("Airs faciles", "Gammes", "En ligne"), tab, { tab = it; message = null }, Modifier.fillMaxWidth())
                Text("Notes de votre flûte : $available", fontSize = 13.sp, color = bc.ink, modifier = Modifier.padding(vertical = 6.dp))
                message?.let { Text(it, color = bc.num, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp)) }

                when (tab) {
                    0, 1 -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (tab == 0) item {
                            androidx.compose.material3.Button(enabled = busy == null, onClick = ::inventTune, modifier = Modifier.fillMaxWidth()) {
                                Text("🎲 Inventer un air facile pour ma flûte")
                            }
                            OutlinedButton(enabled = busy == null, onClick = ::findMoreEasy, modifier = Modifier.fillMaxWidth()) {
                                Text("🔄 Chercher d'autres airs faciles et libres")
                            }
                            busy?.let {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CircularProgressIndicator(Modifier.padding(2.dp), color = bc.hot)
                                    Text(it, color = bc.ink)
                                }
                            }
                        }
                        if (tab == 1) item { ScaleMakerCard(flute, settings, ::add) }
                        if (tab == 1) item {
                            Text("Gammes complètes sur ta flûte (${scales.size})", fontFamily = Baloo, fontWeight = FontWeight.Bold,
                                fontSize = 18.sp, color = bc.ink, modifier = Modifier.padding(top = 6.dp))
                        }
                        if (tab == 0) items(invented) { s -> SuggestionCard(s, settings, flute.saMidi, ::add) }
                        items(if (tab == 0) tunes else scales) { s -> SuggestionCard(s, settings, flute.saMidi, ::add) }
                    }
                    else -> Column {
                        OutlinedTextField(query, { query = it }, label = { Text("Nom d'un air (ex. Greensleeves, berceuse, Kesh)") },
                            singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                            OutlinedButton(enabled = busy == null, onClick = ::searchSession, modifier = Modifier.weight(1f)) { Text("Airs traditionnels") }
                            OutlinedButton(enabled = busy == null, onClick = ::searchAi, modifier = Modifier.weight(1f)) { Text("Airs connus (IA)") }
                        }
                        Text(
                            "« Airs traditionnels » cherche sur thesession.org (airs irlandais, écossais… en accès libre). " +
                                "« Airs connus » demande à votre IA gratuite des mélodies du domaine public : vérifiez-les à l'oreille.",
                            fontSize = 12.sp, color = bc.ink,
                        )
                        busy?.let {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(vertical = 6.dp)) {
                                CircularProgressIndicator(Modifier.padding(2.dp), color = bc.hot)
                                Text(it, color = bc.ink)
                            }
                        }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                            items(online) { row -> OnlineCard(row, ::add) }
                        }
                    }
                }
            }
        }
    }
}

/** Créateur de gamme : note de départ, type, exercice, octaves et tempo, avec les notes de la flûte. */
@Composable
private fun ScaleMakerCard(flute: com.noterush.core.FluteConfig, settings: com.noterush.data.AppSettings, onAdd: (Score, Boolean) -> Unit) {
    val bc = LocalNoteRush.current
    val avail = remember(flute) { ScaleMaker.available(flute) }
    var tonic by remember(flute) { mutableIntStateOf(if (0 in avail) 0 else avail.firstOrNull() ?: 0) }
    var type by remember { mutableStateOf(ScaleType.MAJOR) }
    var pattern by remember { mutableStateOf(ScalePattern.UP_DOWN) }
    var octaves by remember { mutableIntStateOf(1) }
    var bpm by remember { mutableIntStateOf(70) }
    if (avail.isEmpty()) return
    val made = remember(flute, tonic, type, pattern, octaves, bpm) { ScaleMaker.make(flute, tonic, type, pattern, octaves, bpm) }
    val possible = remember(flute, type, octaves) {
        avail.filter { t -> ScaleMaker.degrees(t, type, octaves).all { it in avail } }.toSet()
    }

    @Composable
    fun Label(t: String) = Text(t, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = bc.ink, modifier = Modifier.padding(top = 4.dp))

    Column(Modifier.fillMaxWidth().background(bc.cell, RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("🎼 Créer ma gamme", fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = bc.ink)
        Text("Choisis la note de départ, le type et l'exercice. Les notes en ✓ permettent une gamme complète sur ta flûte.",
            fontSize = 12.sp, color = bc.ink)
        Label("Note de départ")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            avail.forEach { t ->
                FilterChip(selected = t == tonic, onClick = { tonic = t },
                    label = { Text((if (t in possible) "✓ " else "") + ScaleMaker.noteName(flute, t)) })
            }
        }
        Label("Type de gamme")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ScaleType.entries.forEach { t -> FilterChip(selected = t == type, onClick = { type = t }, label = { Text(t.label) }) }
        }
        Text(type.hint, fontSize = 12.sp, color = bc.ink)
        Label("Exercice")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ScalePattern.entries.forEach { p -> FilterChip(selected = p == pattern, onClick = { pattern = p }, label = { Text(p.label) }) }
        }
        Text(pattern.hint, fontSize = 12.sp, color = bc.ink)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Octaves", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = bc.ink)
            (1..2).forEach { o -> FilterChip(selected = o == octaves, onClick = { octaves = o }, label = { Text("$o") }) }
            Text("  Tempo", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = bc.ink)
            TextButton(onClick = { bpm = (bpm - 10).coerceAtLeast(40) }) { Text("−", color = bc.ink, fontSize = 18.sp) }
            Text("$bpm", color = bc.ink)
            TextButton(onClick = { bpm = (bpm + 10).coerceAtMost(160) }) { Text("+", color = bc.ink, fontSize = 18.sp) }
        }
        Text(made.score.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = bc.ink)
        Text(NoteNames.preview(SargamParser.parse(made.score.text), flute.saMidi, settings.naming, max = 18), fontSize = 13.sp, color = bc.ink)
        when {
            made.missing.isNotEmpty() -> Text(
                "Pas sur ta flûte : " + made.missing.joinToString(", ") { ScaleMaker.noteName(flute, it) } +
                    " (tu peux quand même la créer, par exemple pour la chanter)",
                fontSize = 12.sp, color = bc.ink)
            made.needsHalfHoles -> Text("✓ Toutes les notes existent sur ta flûte (avec des demi-trous)", fontSize = 13.sp, color = bc.num)
            else -> Text("✓ Toutes les notes existent sur ta flûte, sans demi-trou", fontSize = 13.sp, color = bc.num, fontWeight = FontWeight.Bold)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onAdd(made.score, true) }) { Text("▶ Jouer") }
            OutlinedButton(onClick = { onAdd(made.score, false) }) { Text("+ Au répertoire") }
        }
    }
}

@Composable
private fun LevelBadge(l: Playability) {
    Text(l.label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.background(levelColor(l), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 2.dp))
}

@Composable
private fun SuggestionCard(s: Suggestion, settings: com.noterush.data.AppSettings, saMidi: Int, onAdd: (Score, Boolean) -> Unit) {
    val bc = LocalNoteRush.current
    Column(Modifier.fillMaxWidth().background(bc.cell, RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(s.score.title, fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = bc.ink)
        LevelBadge(s.level)
        if (s.detail.isNotBlank()) Text(s.detail, fontSize = 13.sp, color = bc.ink)
        if (s.level != Playability.NO) {
            Text(NoteNames.preview(SargamParser.parse(s.score.text), saMidi, settings.naming, max = 16), fontSize = 13.sp, color = bc.ink)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onAdd(s.score, true) }) { Text("▶ Jouer") }
                OutlinedButton(onClick = { onAdd(s.score, false) }) { Text("+ Au répertoire") }
            }
        }
    }
}

@Composable
private fun OnlineCard(row: OnlineRow, onAdd: (Score, Boolean) -> Unit) {
    val bc = LocalNoteRush.current
    Column(Modifier.fillMaxWidth().background(bc.cell, RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(row.tune.title, fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = bc.ink)
        Text("${row.tune.source}${if (row.tune.note.isNotBlank()) " · " + row.tune.note else ""}", fontSize = 13.sp, color = bc.ink)
        when {
            row.error != null -> Text(row.error, fontSize = 13.sp, color = bc.hot)
            row.level == null -> Text("Vérification…", fontSize = 13.sp, color = bc.ink)
            else -> {
                LevelBadge(row.level)
                row.fitted?.let { f ->
                    Text(f.report(), fontSize = 13.sp, color = bc.ink)
                    if (row.level != Playability.NO) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onAdd(f.score.copy(title = row.tune.title), true) }) { Text("▶ Jouer") }
                        OutlinedButton(onClick = { onAdd(f.score.copy(title = row.tune.title), false) }) { Text("+ Au répertoire") }
                    } else OutlinedButton(onClick = { onAdd(f.score.copy(title = row.tune.title), false) }) {
                        Text("Ajouter quand même (notes remplacées)")
                    }
                }
            }
        }
    }
}
