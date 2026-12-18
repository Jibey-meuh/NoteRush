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
    var free by remember { mutableStateOf(false) }

    fun stop() { job?.cancel(); job = null; running = false; target = null; vm.audio.mixer.clear() }

    fun run(withVoice: Boolean) {
        stop()
        val p = w.pattern ?: return
        running = true; sing = withVoice; pct = null
        vm.audio.start()
        job = scope.launch {
            val spb = 60.0 / p.bpm
            val t0 = System.nanoTime()
            var next = 0
            var hits = 0; var total = 0
            val end = notes.maxOf { it.startBeat + it.beats }
            while (isActive) {
                val beat = (System.nanoTime() - t0) / 1e9 / spb
                if (beat > end) break
                while (next < notes.size && notes[next].startBeat <= beat) {
                    val n = notes[next]
                    vm.audio.mixer.add(PianoVoice(hzOf(n.midi), n.beats * spb + 0.3, sr, if (withVoice) 0.45f else 0.8f))
                    next++
                }
                val cur = notes.lastOrNull { it.startBeat <= beat && beat < it.startBeat + it.beats }
                target = cur
                if (withVoice && cur != null && cur.syllable != null && beat - cur.startBeat > 0.25) {
                    total++
                    val hz = vm.live.value.hz
                    if (hz != null) {
                        var c = (midiOf(hz) - cur.midi) * 100
                        c -= 1200 * (c / 1200).roundToInt()
                        if (abs(c) <= 40) hits++
                    }
                }
                delay(30)
            }
            if (withVoice && total > 0) pct = (100.0 * hits / total).roundToInt()
            running = false; target = null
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

        if (w.pattern != null) {
            Text("Note de départ : ${NoteNames.western(start, settings.naming)}", fontWeight = FontWeight.Bold, color = bc.ink)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(enabled = !running, onClick = { shift -= 1 }) { Text("Plus grave") }
                OutlinedButton(enabled = !running, onClick = { shift += 1 }) { Text("Plus aigu") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!running) {
                    OutlinedButton(onClick = { run(false) }) { Text("▶ Écouter le modèle") }
                    Button(onClick = { run(true) }) { Text("🎤 Chanter avec le modèle") }
                } else Button(onClick = { stop() }) { Text("■ Arrêter") }
            }
        } else if (w.category == com.noterush.core.WarmupCategory.VOICE) {
            OutlinedButton(onClick = { free = !free }) { Text(if (free) "Masquer ma voix" else "🎤 Voir ma voix") }
        }

        if ((w.pattern != null && running && sing) || (w.pattern == null && free)) {
            val hz = live.hz
            val m = hz?.let { midiOf(it) }
            val tm = target?.takeIf { it.syllable != null }?.midi
            val cents = if (m != null && tm != null) {
                var c = (m - tm) * 100
                c - 1200 * (c / 1200).roundToInt()
            } else null
            val col = if (tm != null) tuneColor(cents) else bc.ink
            Column(Modifier.fillMaxWidth().background(bc.cell, RoundedCornerShape(14.dp)).padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                if (tm != null) Text("À chanter : ${NoteNames.western(tm, settings.naming)}" + (target?.syllable?.let { " · « $it »" } ?: ""),
                    fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = bc.ink)
                else if (w.pattern != null) Text("Écoute la note repère…", fontSize = 16.sp, color = bc.ink)
                Text(
                    m?.let { NoteNames.western(it.roundToInt(), settings.naming) } ?: "…",
                    fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 56.sp, color = col,
                )
                if (cents != null) {
                    AccordeurGauge(cents, col)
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
