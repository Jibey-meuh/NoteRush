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
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.toPath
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
    if (openId == "tuner") { VoiceTuner(vm) { openId = null }; return }
    val open = Warmups.all.firstOrNull { it.id == openId }
    if (open == null) WarmupList(vm, onTuner = { openId = "tuner" }) { openId = it.id } else WarmupDetail(vm, open) { openId = null }
}

@Composable
private fun WarmupList(vm: AppViewModel, onTuner: () -> Unit, onOpen: (Warmup) -> Unit) {
    val bc = LocalNoteRush.current
    Column(Modifier.fillMaxSize().background(bc.bg).padding(14.dp)) {
        Text("Échauffement de la voix", fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 26.sp, color = bc.ink)
        Text("Une dizaine de minutes avant de chanter : détends-toi, respire, puis fais chauffer la voix en douceur.",
            fontSize = 14.sp, color = bc.ink, modifier = Modifier.padding(vertical = 6.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(
                    Modifier.fillMaxWidth().background(bc.cell, RoundedCornerShape(14.dp)).clickable { onTuner() }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("🎯", fontSize = 28.sp)
                    Column(Modifier.weight(1f)) {
                        Text("Accordeur", fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = bc.ink)
                        Text("Choisis une note, écoute-la, et vois ta voix sur la portée", fontSize = 13.sp, color = bc.ink)
                    }
                    Text("›", fontSize = 24.sp, color = bc.ink)
                }
            }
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

/**
 * Accordeur de la voix : on choisit une note, on peut l'écouter au piano,
 * et la portée montre la note visée et la note chantée en direct.
 */
@Composable
private fun VoiceTuner(vm: AppViewModel, onBack: () -> Unit) {
    val bc = LocalNoteRush.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val sr = AudioOut.SAMPLE_RATE
    DisposableEffect(Unit) {
        vm.stopListening()
        vm.startListening(null, 65.0, 1100.0)
        onDispose { vm.stopListening(); vm.audio.mixer.clear() }
    }
    val lo = settings.voiceLow; val hi = maxOf(settings.voiceHigh, lo + 12)
    var target by rememberSaveable { mutableIntStateOf((lo + hi) / 2) }
    var clefMode by rememberSaveable { mutableIntStateOf(0) }   // 0 auto, 1 sol, 2 fa
    val m = live.hz?.let { midiOf(it) }
    val cents = m?.let { val c = (it - target) * 100; c - 1200 * (c / 1200).roundToInt() }
    val col = tuneColor(cents)
    // Temps passé juste sur la note
    val okSince = remember { longArrayOf(0L) }   // simple mémoire, pas un état (pas de recomposition en boucle)
    val okNow = cents != null && abs(cents) <= 40
    if (!okNow) okSince[0] = 0L else if (okSince[0] == 0L) okSince[0] = System.currentTimeMillis()
    val heldSec = if (okSince[0] == 0L) 0.0 else (System.currentTimeMillis() - okSince[0]) / 1000.0

    fun playTarget() { vm.audio.start(); vm.audio.mixer.add(PianoVoice(hzOf(target), 1.8, sr, 0.8f)) }

    Column(Modifier.fillMaxSize().background(bc.bg).verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TextButton(onClick = onBack) { Text("‹ Retour", color = bc.ink) }
        Text("Accordeur", fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 26.sp, color = bc.ink)
        Text("Note à chanter", fontWeight = FontWeight.Bold, color = bc.ink)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { target = (target - 1).coerceAtLeast(36) }) { Text("−") }
            Text(NoteNames.western(target, settings.naming), fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 28.sp,
                color = pitchColorFor(target, settings))
            OutlinedButton(onClick = { target = (target + 1).coerceAtMost(84) }) { Text("+") }
            Button(onClick = { playTarget() }) { Text("🔊 Écouter") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (lo..hi).forEach { n ->
                androidx.compose.material3.FilterChip(selected = n == target, onClick = { target = n; playTarget() },
                    label = { Text(NoteNames.western(n, settings.naming)) })
            }
        }
        Seg(listOf("Clé auto", "Clé de sol", "Clé de fa"), clefMode, { clefMode = it }, Modifier.fillMaxWidth())
        TunerStaff(target, m, col, bass = when (clefMode) { 1 -> false; 2 -> true; else -> target < 57 })
        Column(Modifier.fillMaxWidth().background(bc.cell, RoundedCornerShape(14.dp)).padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Tu chantes", fontSize = 14.sp, color = bc.ink)
            Text(m?.let { NoteNames.western(it.roundToInt(), settings.naming) } ?: "…",
                fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 48.sp, color = col)
            AccordeurGauge(cents ?: 0.0, if (cents == null) Color.Gray else col)
            if (cents != null) Text((if (cents > 0) "+" else "") + "${cents.roundToInt()} cents · " +
                when { abs(cents) <= 40 -> "juste ✓"; cents > 0 -> "trop haut : baisse un peu"; else -> "trop bas : monte un peu" },
                fontSize = 15.sp, color = col, fontWeight = FontWeight.Bold)
            if (heldSec >= 0.5) Text("Juste depuis ${"%.1f".format(heldSec)} s" + if (heldSec >= 3) " 🎉" else "", color = bc.num, fontWeight = FontWeight.Bold)
            live.error?.let { Text(it, color = bc.hot) }
        }
    }
}

private fun pitchColorFor(midi: Int, settings: com.noterush.data.AppSettings): Color =
    runCatching { pitchColor(midi, settings) }.getOrDefault(Color.Unspecified)

/** Portée : la note visée (ronde) et la note chantée (point coloré), en clé de sol ou de fa selon la hauteur. */
@Composable
private fun TunerStaff(target: Int, sung: Double?, sungColor: Color, bass: Boolean) {
    val bc = LocalNoteRush.current
    Canvas(Modifier.fillMaxWidth().height(190.dp).background(bc.paper, RoundedCornerShape(14.dp))) {
        val w = size.width; val h = size.height
        val half = h / 22f                       // un demi-interligne
        val mid = if (bass) 22 else 34          // ligne du milieu : ré3 (fa) ou si4 (sol)
        fun y(step: Int) = h / 2 - (step - mid) * half
        for (k in -4..4 step 2) drawLine(Color(0xFF444444), Offset(w * 0.04f, y(mid + k)), Offset(w * 0.96f, y(mid + k)), 2f)
        // La clé, dessinée au début de la portée
        val sp = 2 * half
        val ink = Color(0xFF2D0F2A)
        val cx = w * 0.06f
        if (!bass) {
            val kc = 7.4f * sp / 1191f
            val yb = y(mid - 4)
            withTransform({ translate(cx + 6f - 120 * kc, yb + 1.4f * sp - 291 * kc); scale(kc, -kc, Offset.Zero) }) { drawPath(tunerClef, ink) }
        } else {
            // Clé de fa : la boule sur la ligne du fa, la courbe, et les deux points autour de la ligne
            val yF = y(mid + 2)
            val x = cx + sp * 0.4f
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(x, yF)
                cubicTo(x, yF - 1.2f * sp, x + 2.2f * sp, yF - 1.3f * sp, x + 2.2f * sp, yF)
                cubicTo(x + 2.2f * sp, yF + 1.6f * sp, x + 1.0f * sp, yF + 2.6f * sp, x - 0.2f * sp, yF + 3.2f * sp)
            }
            drawPath(path, ink, style = androidx.compose.ui.graphics.drawscope.Stroke(0.28f * sp))
            drawCircle(ink, 0.38f * sp, Offset(x + 0.25f * sp, yF))
            drawCircle(ink, 0.17f * sp, Offset(x + 2.8f * sp, yF - 0.5f * sp))
            drawCircle(ink, 0.17f * sp, Offset(x + 2.8f * sp, yF + 0.5f * sp))
        }
        fun ledger(step: Int, x: Float) {
            var s = mid + 6
            while (s <= step) { drawLine(Color(0xFF444444), Offset(x - 26f, y(s)), Offset(x + 26f, y(s)), 2f); s += 2 }
            s = mid - 6
            while (s >= step) { drawLine(Color(0xFF444444), Offset(x - 26f, y(s)), Offset(x + 26f, y(s)), 2f); s -= 2 }
        }
        fun note(midi: Int, x: Float, color: Color, filled: Boolean) {
            val st = com.noterush.core.SheetMusic.staffStep(midi)
            ledger(st, x)
            val c = Offset(x, y(st))
            if (filled) drawCircle(color, half * 0.95f, c)
            else drawOval(color, topLeft = Offset(x - half * 1.3f, c.y - half * 0.9f),
                size = androidx.compose.ui.geometry.Size(half * 2.6f, half * 1.8f), style = androidx.compose.ui.graphics.drawscope.Stroke(4f))
            if (com.noterush.core.SheetMusic.isSharp(midi)) {
                // dièse : deux traits verticaux et deux obliques
                val sx = x - half * 2.6f
                drawLine(color, Offset(sx - 4f, c.y - half * 1.2f), Offset(sx - 4f, c.y + half * 1.2f), 2.5f)
                drawLine(color, Offset(sx + 4f, c.y - half * 1.2f), Offset(sx + 4f, c.y + half * 1.2f), 2.5f)
                drawLine(color, Offset(sx - 9f, c.y - half * 0.3f), Offset(sx + 9f, c.y - half * 0.6f), 3f)
                drawLine(color, Offset(sx - 9f, c.y + half * 0.5f), Offset(sx + 9f, c.y + half * 0.2f), 3f)
            }
        }
        note(target, w * 0.42f, Color(0xFF2D0F2A), false)
        sung?.let { s -> note(s.roundToInt(), w * 0.64f, sungColor, true) }
    }
}

private val tunerClef by lazy { androidx.compose.ui.graphics.vector.PathParser().parsePathString(CLEF_PATH).toPath() }
