package com.noterush.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noterush.audio.AudioOut
import com.noterush.core.NoteNames
import com.noterush.core.PianoVoice
import com.noterush.core.Warmup
import com.noterush.core.WarmupNote
import com.noterush.core.Warmups
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

/** Onglet « Voix » : exercices d'échauffement guidés, avec modèle au piano et suivi de la justesse. */
@Composable
fun WarmupScreen(vm: AppViewModel) {
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    val open = Warmups.all.firstOrNull { it.id == openId }
    if (open == null) WarmupList(vm) { openId = it.id } else WarmupDetail(vm, open) { openId = null }
}

@Composable
private fun WarmupList(vm: AppViewModel, onOpen: (Warmup) -> Unit) {
    val bc = LocalNoteRush.current
    Column(Modifier.fillMaxSize().background(bc.bg).padding(14.dp)) {
        Text("Échauffement de la voix", fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 26.sp, color = bc.ink)
        Text("Une dizaine de minutes avant de chanter : détends-toi, respire, puis fais chauffer la voix en douceur.",
            fontSize = 14.sp, color = bc.ink, modifier = Modifier.padding(vertical = 6.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Warmups.all) { w ->
                Row(
                    Modifier.fillMaxWidth().background(bc.cell, RoundedCornerShape(14.dp)).clickable { onOpen(w) }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(w.category.icon, fontSize = 28.sp)
                    Column(Modifier.weight(1f)) {
                        Text(w.title, fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = bc.ink)
                        Text("${w.category.label} · ${w.minutes} min" + if (w.pattern != null) " · avec modèle au piano" else "",
                            fontSize = 13.sp, color = bc.ink)
                    }
                    Text("›", fontSize = 24.sp, color = bc.ink)
                }
            }
        }
    }
}

private fun midiOf(hz: Double) = 69 + 12 * log2(hz / 440.0)
private fun hzOf(midi: Int) = 440.0 * 2.0.pow((midi - 69) / 12.0)

@Composable
private fun WarmupDetail(vm: AppViewModel, w: Warmup, onBack: () -> Unit) {
    val bc = LocalNoteRush.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val sr = AudioOut.SAMPLE_RATE

    // Écoute de la voix tant qu'on est sur l'exercice
    DisposableEffect(Unit) {
        vm.stopListening()
        vm.startListening(null, 65.0, 1100.0)
        onDispose { vm.stopListening(); vm.audio.mixer.clear() }
    }

    // Note de départ : un peu au-dessus du bas de la tessiture choisie
    var shift by remember { mutableIntStateOf(0) }
    val start = (settings.voiceLow + 3 + shift).coerceIn(36, 72)
    val notes: List<WarmupNote> = remember(w, start, settings.voiceHigh) {
        w.pattern?.notes(start, settings.voiceHigh) ?: emptyList()
    }

    var running by remember { mutableStateOf(false) }
    var sing by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<WarmupNote?>(null) }
    var pct by remember { mutableStateOf<Int?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var listening by remember { mutableStateOf(false) }
    // Exercice de note tenue : gamme choisie, note en cours, secondes tenues juste
    var holdScale by remember { mutableStateOf(com.noterush.core.ScaleType.MAJOR) }
    var holdIdx by remember { mutableIntStateOf(0) }
    var holdTotal by remember { mutableIntStateOf(0) }
    var held by remember { mutableStateOf(0.0) }
    var holdDone by remember { mutableStateOf(false) }
    var skip by remember { mutableStateOf(false) }
    var replay by remember { mutableStateOf(false) }   // vrai quand c'est à toi de chanter

    fun stop() { job?.cancel(); job = null; running = false; target = null; vm.audio.mixer.clear() }

    /**
     * mode 0 = écouter le modèle ; 1 = chanter en même temps que le modèle ;
     * 2 = écouter l'exemple puis chanter seul (le piano joue chaque motif, puis on le répète sans piano).
     */
    /** Note tenue : chaque note de la gamme (montée puis descente) doit être tenue juste 3 secondes avant de passer à la suivante. */
    fun holdRun() {
        stop()
        val seq0 = holdScale.semis.map { start + it } + (start + 12)
        val seq = seq0 + seq0.reversed().drop(1)
        running = true; sing = true; listening = true; holdDone = false; holdTotal = seq.size
        vm.audio.start()
        job = scope.launch {
            for ((k, m) in seq.withIndex()) {
                holdIdx = k; held = 0.0; skip = false
                target = WarmupNote(m, 0.0, 4.0, "a")
                vm.audio.mixer.add(PianoVoice(hzOf(m), 2.0, sr, 0.8f))
                var last = System.nanoTime(); var off = 0.0; var sincePlay = 0.0
                while (held < 3.0 && !skip && isActive) {
                    delay(30)
                    val now = System.nanoTime(); val dt = (now - last) / 1e9; last = now
                    if (replay) { replay = false; vm.audio.mixer.add(PianoVoice(hzOf(m), 2.0, sr, 0.8f)); sincePlay = 0.0 }
                    val hz = vm.live.value.hz
                    val ok = hz != null && run {
                        var c = (midiOf(hz) - m) * 100
                        c -= 1200 * (c / 1200).roundToInt()
                        abs(c) <= 40
                    }
                    if (ok) { held += dt; off = 0.0 } else { off += dt; if (off > 0.3) held = 0.0 }
                    sincePlay += dt
                    // Rappel de la note au piano si on cherche depuis longtemps
                    if (sincePlay > 10 && held < 0.5) { vm.audio.mixer.add(PianoVoice(hzOf(m), 2.0, sr, 0.8f)); sincePlay = 0.0 }
                }
                delay(400)
            }
            holdDone = true; running = false; target = null; listening = false
        }
    }

    fun run(mode: Int) {
        stop()
        val p = w.pattern ?: return
        running = true; sing = mode != 0; pct = null
        vm.audio.start()
        // Construit la suite des notes : (note, début en temps, jouée au piano ?, notée ?)
        data class Step(val n: WarmupNote, val at: Double, val play: Boolean, val score: Boolean)
        val steps = ArrayList<Step>()
        if (mode == 2) {
            val groups = ArrayList<MutableList<WarmupNote>>()
            notes.forEach { n -> if (n.syllable == null || groups.isEmpty()) groups += mutableListOf(n) else groups.last() += n }
            var t = 0.0
            for (g in groups) {
                val g0 = g.first().startBeat
                val len = g.maxOf { it.startBeat + it.beats } - g0
                g.forEach { steps += Step(it, t + it.startBeat - g0, true, false) }          // l'exemple
                val t2 = t + len + 0.5
                g.forEach { if (it.syllable != null) steps += Step(it, t2 + it.startBeat - g0, false, true) }  // à toi
                t = t2 + len + 1.0
            }
        } else notes.forEach { steps += Step(it, it.startBeat, true, mode == 1) }
        job = scope.launch {
            val spb = 60.0 / p.bpm
            val t0 = System.nanoTime()
            var next = 0
            var hits = 0; var total = 0
            val end = steps.maxOf { it.at + it.n.beats }
            while (isActive) {
                val beat = (System.nanoTime() - t0) / 1e9 / spb
                if (beat > end) break
                while (next < steps.size && steps[next].at <= beat) {
                    val st = steps[next]
                    if (st.play) vm.audio.mixer.add(PianoVoice(hzOf(st.n.midi), st.n.beats * spb + 0.3, sr, if (mode == 1) 0.45f else 0.8f))
                    next++
                }
                val cur = steps.lastOrNull { it.at <= beat && beat < it.at + it.n.beats }
                target = cur?.n
                listening = cur?.score == true
                if (cur != null && cur.score && cur.n.syllable != null && beat - cur.at > 0.25) {
                    total++
                    val hz = vm.live.value.hz
                    if (hz != null) {
                        var c = (midiOf(hz) - cur.n.midi) * 100
                        c -= 1200 * (c / 1200).roundToInt()
                        if (abs(c) <= 40) hits++
                    }
                }
                delay(30)
            }
            if (mode != 0 && total > 0) pct = (100.0 * hits / total).roundToInt()
            running = false; target = null; listening = false
        }
    }

    Column(Modifier.fillMaxSize().background(bc.bg).verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TextButton(onClick = { stop(); onBack() }) { Text("‹ Retour", color = bc.ink) }
        Text(w.title, fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 26.sp, color = bc.ink)
        Text("${w.category.icon} ${w.category.label} · ${w.minutes} min", fontSize = 13.sp, color = bc.ink)
        Column(Modifier.fillMaxWidth().background(bc.cell, RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            w.howTo.forEachIndexed { i, s -> Text("${i + 1}. $s", fontSize = 15.sp, color = bc.ink) }
        }

        if (w.id == "unisson") {
            Text("Gamme", fontWeight = FontWeight.Bold, color = bc.ink)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                com.noterush.core.ScaleType.entries.filter { it != com.noterush.core.ScaleType.CHROMATIC }.forEach { t ->
                    androidx.compose.material3.FilterChip(selected = t == holdScale, enabled = !running,
                        onClick = { holdScale = t }, label = { Text(t.label) })
                }
            }
            Text("Note de départ : ${NoteNames.western(start, settings.naming)}", fontWeight = FontWeight.Bold, color = bc.ink)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(enabled = !running, onClick = { shift -= 1 }) { Text("Plus grave") }
                OutlinedButton(enabled = !running, onClick = { shift += 1 }) { Text("Plus aigu") }
            }
            if (!running) Button(onClick = { holdRun() }) { Text(if (holdDone) "↻ Recommencer la gamme" else "▶ Commencer") }
            else {
                Text("Note ${holdIdx + 1} / $holdTotal · tiens-la 3 secondes", fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = bc.ink)
                androidx.compose.material3.LinearProgressIndicator(progress = { (held / 3.0).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(12.dp), color = Color(0xFF2E7D32))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { replay = true }) { Text("🔊 Réentendre") }
                    OutlinedButton(onClick = { skip = true }) { Text("Passer") }
                    Button(onClick = { stop() }) { Text("■ Arrêter") }
                }
            }
            if (holdDone && !running) Text("🎉 Gamme complète réussie !", fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = bc.num)
        } else if (w.pattern != null) {
            Text("Note de départ : ${NoteNames.western(start, settings.naming)}", fontWeight = FontWeight.Bold, color = bc.ink)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(enabled = !running, onClick = { shift -= 1 }) { Text("Plus grave") }
                OutlinedButton(enabled = !running, onClick = { shift += 1 }) { Text("Plus aigu") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!running) {
                    Button(onClick = { run(2) }) { Text("🎧 Exemple puis à moi") }
                    OutlinedButton(onClick = { run(1) }) { Text("🎤 En même temps") }
                } else Button(onClick = { stop() }) { Text("■ Arrêter") }
            }
            if (!running) TextButton(onClick = { run(0) }) { Text("▶ Écouter seulement le modèle") }
            if (running && sing) Text(if (listening) "🎤 À toi de chanter !" else "🎧 Écoute l'exemple…",
                fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = if (listening) bc.hot else bc.ink)
        }

        // Accordeur toujours visible : par rapport à la note à chanter, sinon à la note la plus proche
        run {
            val hz = live.hz
            val m = hz?.let { midiOf(it) }
            val tm = target?.takeIf { it.syllable != null && (listening || sing) }?.midi
            val cents = when {
                m != null && tm != null -> { val c = (m - tm) * 100; c - 1200 * (c / 1200).roundToInt() }
                m != null -> (m - m.roundToInt()) * 100
                else -> null
            }
            val col = tuneColor(cents)
            Column(Modifier.fillMaxWidth().background(bc.cell, RoundedCornerShape(14.dp)).padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                if (tm != null) Text("À chanter : ${NoteNames.western(tm, settings.naming)}" + (target?.syllable?.let { " · « $it »" } ?: ""),
                    fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = bc.ink)
                else Text("Ta note (accordeur)", fontSize = 16.sp, color = bc.ink)
                Text(
                    m?.let { NoteNames.western(it.roundToInt(), settings.naming) } ?: "…",
                    fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 56.sp, color = col,
                )
                AccordeurGauge(cents ?: 0.0, if (cents == null) Color.Gray else col)
                if (cents != null) {
                    Text((if (cents > 0) "+" else "") + "${cents.roundToInt()} cents · " +
                        when { abs(cents) <= 40 -> "juste ✓"; cents > 0 -> "trop haut : baisse un peu"; else -> "trop bas : monte un peu" },
                        fontSize = 15.sp, color = col, fontWeight = FontWeight.Bold)
                }
                live.error?.let { Text(it, color = bc.hot) }
            }
        }
        pct?.let {
            Text(
                "Justesse : $it %" + when { it >= 85 -> " 🥇 Bravo !"; it >= 70 -> " 🥈 Très bien"; it >= 50 -> " 🥉 Continue"; else -> " : recommence doucement" },
                fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = bc.num,
            )
        }
    }
}

/**
 * Visuel d'accordeur : une aiguille sur une échelle de -50 à +50 cents.
 * Au centre, la zone verte est juste ; à gauche, « trop bas » ; à droite, « trop haut ».
 */
@Composable
private fun AccordeurGauge(cents: Double, color: Color) {
    val bc = LocalNoteRush.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("◀ trop bas", fontSize = 12.sp, color = bc.ink)
            Text("trop haut ▶", fontSize = 12.sp, color = bc.ink)
        }
        Canvas(Modifier.fillMaxWidth().height(40.dp)) {
            val w = size.width; val h = size.height
            // Zones : rouge / orange / vert au centre / orange / rouge
            val zone = { from: Float, to: Float, c: Color -> drawRect(c, topLeft = Offset(w * from, h * 0.35f), size = androidx.compose.ui.geometry.Size(w * (to - from), h * 0.3f)) }
            zone(0f, 0.2f, Color(0xFFD32F2F)); zone(0.2f, 0.35f, Color(0xFFF9A825))
            zone(0.35f, 0.65f, Color(0xFF2E7D32))
            zone(0.65f, 0.8f, Color(0xFFF9A825)); zone(0.8f, 1f, Color(0xFFD32F2F))
            drawLine(Color.Black, Offset(w / 2, h * 0.1f), Offset(w / 2, h * 0.9f), 3f)
            val x = w * (0.5f + cents.coerceIn(-50.0, 50.0).toFloat() / 100f)
            drawCircle(Color.White, 13f, Offset(x, h / 2))
            drawCircle(color, 10f, Offset(x, h / 2))
        }
    }
}
