package com.noterush.ui

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noterush.audio.AudioOut
import com.noterush.core.Breath
import com.noterush.core.BufferVoice
import com.noterush.core.FluteVoice
import com.noterush.core.Grade
import com.noterush.core.HoleState
import com.noterush.core.NoteNames
import com.noterush.core.PerformanceScorer
import com.noterush.core.PlayEngine
import com.noterush.core.SampleVoice
import com.noterush.core.Score
import com.noterush.core.Sounds
import com.noterush.core.Swara
import com.noterush.core.timed
import com.noterush.data.Accompaniment

/** Petit texte qui s'envole au-dessus du repère : « Parfait ! +120 », « Combo ×5 »… */
private class Popup(val text: String, val color: Color, val bornNanos: Long)

private const val PLAYHEAD = 0.28f   // position du repère rouge (28 % de la largeur)

/**
 * Écran de jeu, dans le style de la page « Accompagnement à la flûte » :
 * flûte dessinée, note en cours, barre de temps, carte « Ensuite », puis la partition
 * qui défile de droite à gauche sous un repère rouge.
 * Pendant le défilement, le micro écoute : chaque note reçoit des points (justesse + rythme),
 * brille d'autant plus qu'elle est bien jouée, et les réussites d'affilée font des combos.
 */
@Composable
fun PlayScreen(vm: AppViewModel, data: PlayData, onEdit: (() -> Unit)? = null, onBack: () -> Unit) {
    val score = data.score
    val flute = data.config
    val voice = data.voice
    val lyrics = data.lyrics
    val settings by vm.settings.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val takeSeconds by vm.takeSeconds.collectAsStateWithLifecycle()
    val bc = LocalNoteRush.current
    val ctx = LocalContext.current
    val heard by rememberUpdatedState(live.match?.fingering?.let { it.swara to it.octave })
    val heardCents by rememberUpdatedState(live.match?.cents)
    // Voix : hauteur chantée en continu (en demi-tons MIDI, avec les cents), pour dessiner la courbe de la voix
    val liveMidi by rememberUpdatedState(live.hz?.let { 69.0 + 12.0 * kotlin.math.ln(it / flute.a4Hz) / kotlin.math.ln(2.0) })
    val voiceTrail = remember { ArrayList<Pair<Double, Double>>() }   // (temps, hauteur ; NaN = silence)

    val engine = remember(score) { PlayEngine(score.notes.timed(), score.bpm) }
    val scorer = remember(score, settings.difficulty) { PerformanceScorer(engine.notes, settings.toleranceCents, difficulty = settings.difficulty) }
    var playing by remember { mutableStateOf(false) }
    val waitMode = false   // mode attente retiré de NoteRush
    var speed by remember { mutableStateOf(1.0) }
    var recordTake by remember { mutableStateOf(true) }
    var frame by remember { mutableIntStateOf(0) }
    var nowNanos by remember { mutableStateOf(0L) }
    val popups = remember { mutableStateListOf<Popup>() }
    val noteRects = remember { ArrayList<Pair<Rect, Int>>() }
    var pickLane by remember { mutableStateOf<Int?>(null) }
    val textMeasurer = rememberTextMeasurer()
    val curSettings by rememberUpdatedState(settings)
    val curFlute by rememberUpdatedState(flute)
    val sr = AudioOut.SAMPLE_RATE
    val clickAccent = remember { Sounds.woodClick(sr, true) }
    val clickNormal = remember { Sounds.woodClick(sr, false) }

    fun playEvents(from: Double, to: Double) {
        val st = curSettings
        if (st.metronomeOn) for (b in engine.beatsCrossed(from, to)) {
            val accent = b >= 0 && b % st.beatsPerBar == 0
            vm.audio.mixer.add(BufferVoice(if (accent) clickAccent else clickNormal, st.metronomeVolume))
        }
        if (st.accompaniment != Accompaniment.NONE) for (i in engine.notesStarting(from, to)) {
            val n = engine.notes[i].note
            val sw = n.swara ?: continue
            val seconds = n.beats * 60.0 / (engine.bpm * engine.speedFactor)
            val fl = curFlute
            val fing = fl.fingeringFor(sw, n.octave)
            val hz = fing?.let { fl.expectedHz(it) } ?: (fl.saHz * Math.pow(2.0, (sw.semitone + 12 * n.octave) / 12.0))
            val sample = if (st.accompaniment == Accompaniment.SAMPLES && fing != null) vm.samples.load(vm.samples.key(fing)) else null
            vm.audio.mixer.add(
                if (sample != null) SampleVoice(sample, seconds * 0.95, sr, st.accompanimentVolume)
                else com.noterush.core.PianoVoice(hz, seconds * 0.95, sr, st.accompanimentVolume * 0.8f),
            )
        }
    }

    /** Note de la partition à chanter en ce moment (MIDI), null pendant un silence. */
    fun expectedNowMidi(): Int? {
        val i = engine.currentIndex().takeIf { it >= 0 } ?: engine.notes.indexOfFirst { it.startBeat >= engine.beat }
        val n = engine.notes.getOrNull(i)?.note ?: return null
        val sw = n.swara ?: return null
        return flute.saMidi + sw.semitone + 12 * n.octave
    }

    /** Fait entendre la première note de la partition, au piano, pour prendre le ton. */
    fun playFirstNote() {
        val first = engine.notes.firstOrNull { it.note.swara != null }?.note ?: return
        val sw = first.swara ?: return
        val hz = flute.saHz * Math.pow(2.0, (sw.semitone + 12 * first.octave) / 12.0)
        vm.audio.start()
        vm.audio.mixer.add(com.noterush.core.PianoVoice(hz, 1.6, sr, 0.8f))
    }

    // ---- Progression : chaque partie est notée dans l'historique ----
    var playSeconds by remember { mutableStateOf(0.0) }
    var recorded by remember { mutableStateOf(false) }
    val newAchievements = remember { mutableStateListOf<com.noterush.core.Achievement>() }
    fun saveSession(finished: Boolean) {
        if (recorded || playSeconds < 1.0) return
        recorded = true
        newAchievements.addAll(vm.recordSession(score.title, scorer.summary(), playSeconds.toInt(), finished, if (voice) "voice" else com.noterush.core.Progress.fluteKey(flute.uid)))
    }

    fun resetAll() {
        saveSession(false)
        recorded = false; playSeconds = 0.0
        engine.reset(); scorer.reset(); popups.clear(); voiceTrail.clear(); frame++
    }

    DisposableEffect(Unit) {
        vm.startListening(data.config, data.minHz, data.maxHz)
        vm.audio.start()
        onDispose { saveSession(false); vm.setTakeRecording(false); vm.stopListening(); vm.audio.stop() }
    }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        if (recordTake) vm.setTakeRecording(true)
        var last = withFrameNanos { it }
        while (playing && !engine.finished) {
            withFrameNanos { now ->
                val before = engine.beat
                playSeconds += (now - last) / 1e9
                engine.update((now - last) / 1e9, heard)
                if (voice) {
                    voiceTrail += engine.beat to (liveMidi ?: Double.NaN)
                    if (voiceTrail.size > 6000) voiceTrail.subList(0, 1000).clear()
                }
                val after = engine.beat
                scorer.waitMode = waitMode
                scorer.observe(before, after - before, heard, heardCents)
                playEvents(before, after)
                for (r in scorer.finalizeUpTo(after)) {
                    val c = when (r.grade) {
                        Grade.PERFECT -> Color(0xFF2E7D32); Grade.GREAT -> Color(0xFF1565C0)
                        Grade.GOOD -> Color(0xFF6A1B9A); Grade.MISS -> Color(0xFF9E9E9E)
                    }
                    popups += Popup(if (r.points > 0) "${r.grade.label} +${r.points}" else r.grade.label, c, now)
                    if (r.combo >= 3 && r.combo % 5 == 0 || r.combo == 3) popups += Popup("Combo ×${r.combo} !", bc.hot, now + 150_000_000)
                }
                popups.removeAll { now - it.bornNanos > 1_100_000_000 }
                last = now
                nowNanos = now
                frame++
            }
        }
        if (engine.finished) { scorer.finalizeUpTo(Double.MAX_VALUE); saveSession(true) }
        playing = false
        vm.setTakeRecording(false)
        vm.audio.mixer.clear()
    }
    engine.waitMode = waitMode
    engine.speedFactor = speed

    // ---- état courant ----
    frame // lu ici : l'écran se redessine à chaque image
    val curIdx = engine.currentIndex()
    val shownIdx = if (curIdx >= 0) curIdx else engine.notes.indexOfFirst { it.startBeat >= engine.beat }
    val nowNote = engine.notes.getOrNull(shownIdx)
    val nextNote = engine.notes.drop(shownIdx + 1).firstOrNull { it.note.swara != null }
    val nowFing = nowNote?.note?.swara?.let { flute.nearestFingering(it, nowNote.note.octave) }
    val nowApprox = nowNote?.note?.swara?.let { flute.fingeringFor(it, nowNote.note.octave) == null } ?: false

    // ---- Glisser la partition au doigt pour avancer ou reculer ----
    val density = androidx.compose.ui.platform.LocalDensity.current
    var dragWasPlaying by remember { mutableStateOf(false) }
    val dragModifier = Modifier.pointerInput(Unit) {
        detectHorizontalDragGestures(
            onDragStart = { dragWasPlaying = playing; playing = false; popups.clear() },
            onDragEnd = { scorer.seek(engine.beat); frame++; if (dragWasPlaying && !engine.finished) playing = true },
            onDragCancel = { scorer.seek(engine.beat); frame++; if (dragWasPlaying && !engine.finished) playing = true },
        ) { change, dx ->
            change.consume()
            val ppb = with(density) { curSettings.pixelsPerBeat.dp.toPx() }
            engine.seek(engine.beat - dx / ppb)
            frame++
        }
    }

    fun togglePlay() {
        if (engine.finished) resetAll()
        if (!playing && engine.beat <= -2.0) { newAchievements.clear(); if (recordTake) vm.newTake() }
        playing = !playing
    }

    // ---- Paysage : la partition occupe tout l'écran ----
    val activity = ctx as? android.app.Activity
    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE
    var fullscreen by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        // L'écran reste en portrait : quand on bascule le téléphone, un bouton gris propose de tourner
        activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose { activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
    }
    fun setFullscreen(on: Boolean) {
        fullscreen = on
        activity?.requestedOrientation =
            if (on) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
    // Position réelle du téléphone (capteur), indépendante de l'affichage
    var physLandscape by remember { mutableStateOf<Boolean?>(null) }
    DisposableEffect(Unit) {
        val l = object : android.view.OrientationEventListener(ctx) {
            override fun onOrientationChanged(o: Int) {
                if (o == ORIENTATION_UNKNOWN) return
                val v = when {
                    o in 60..120 || o in 240..300 -> true
                    o <= 30 || o >= 330 || o in 150..210 -> false
                    else -> return
                }
                if (v != physLandscape) physLandscape = v
            }
        }
        if (l.canDetectOrientation()) l.enable()
        onDispose { l.disable() }
    }
    var showRotate by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(physLandscape, landscape) {
        val p = physLandscape
        showRotate = p != null && p != landscape
        if (showRotate) { kotlinx.coroutines.delay(6000); showRotate = false }
    }
    fun toggleOrientation() { showRotate = false; setFullscreen(!landscape) }
    val immersive = fullscreen || landscape
    DisposableEffect(immersive) {
        val w = activity?.window
        val ctl = w?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView) }
        if (immersive) {
            ctl?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        } else ctl?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        onDispose { ctl?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
    }
    if (immersive) {
        androidx.activity.compose.BackHandler {
            if (fullscreen || landscape) { setFullscreen(false); activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
        }
        Box(Modifier.fillMaxSize().background(bc.paper)) {
            Canvas(Modifier.fillMaxSize().padding(bottom = 52.dp).then(dragModifier)) {
                frame
                drawRoll(engine, scorer, settings, flute, bc, textMeasurer, heard, nowNanos, popups, noteRects, voice, lyrics, voiceTrail, if (voice) liveMidi else null)
            }
            // Bandeau en bas : sortir, grosse pause, début, vitesse, métronome, note en cours, points et combo
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(52.dp).background(bc.bg.copy(alpha = 0.94f)).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(onClick = {
                    setFullscreen(false)
                    if (landscape) activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }) { Text("✕", color = bc.ink, fontSize = 22.sp) }
                Button(
                    onClick = { togglePlay() },
                    colors = ButtonDefaults.buttonColors(containerColor = bc.hot, contentColor = Color.White),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 0.dp),
                    modifier = Modifier.height(44.dp),
                ) {
                    Text(if (playing) "❚❚ Pause" else if (engine.finished) "↻ Rejouer" else if (engine.beat > -2.0) "▶ Reprendre" else "▶ Jouer",
                        fontSize = 19.sp, fontWeight = FontWeight.Bold)
                }
                Seg(listOf("⏮ Début"), -1, { playing = false; resetAll() }, Modifier.width(100.dp))
                Seg(listOf("Normal", "Lent", "Très lent"), listOf(1.0, 0.75, 0.5).indexOf(speed).coerceAtLeast(0),
                    { speed = listOf(1.0, 0.75, 0.5)[it] }, Modifier.width(210.dp))
                Seg(listOf("Métronome"), if (settings.metronomeOn) 0 else -1,
                    { vm.updateSettings(settings.copy(metronomeOn = !settings.metronomeOn)) }, Modifier.width(120.dp))
                if (voice) Seg(listOf("🎹"), -1, { playFirstNote() }, Modifier.width(56.dp))
                val sw = nowNote?.note?.swara
                Text(
                    (sw?.let { NoteNames.display(it, nowNote?.note?.octave ?: 0, flute.saMidi, settings.naming) } ?: "") +
                        (if (voice) (lyrics?.getOrNull(shownIdx)?.let { " · « $it »" } ?: "")
                        else nowFing?.let { " · " + holesLabel(it.holes) + if (nowApprox) " ≈" else "" } ?: ""),
                    fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = bc.ink, maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                Column(horizontalAlignment = Alignment.End) {
                    Text("${scorer.total} pts", fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = bc.num)
                    if (scorer.combo >= 2) Text("Combo ×${scorer.combo}", color = bc.hot, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
            if (onEdit != null && engine.finished && !playing) {
                Button(
                    onClick = onEdit,
                    colors = ButtonDefaults.buttonColors(containerColor = bc.hot, contentColor = Color.White),
                    modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
                ) { Text("✏️ Modifier la partition") }
            }
            if (showRotate) RotateButton(Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 64.dp)) { toggleOrientation() }
        }
        return
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(bc.bg).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
        // En-tête : titre, points, combo
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Retour", color = bc.ink) }
            Text(score.title, style = MaterialTheme.typography.titleMedium, color = bc.ink, modifier = Modifier.weight(1f), maxLines = 1)
            Column(horizontalAlignment = Alignment.End) {
                Text("${scorer.total} pts", fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 24.sp, color = bc.num)
                if (scorer.combo >= 2) Text("Combo ×${scorer.combo}", color = bc.hot, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }

        // Flûte dessinée : trous à boucher pour la note en cours (pas pour la voix)
        if (!voice) FluteDrawing(nowFing?.holes ?: List(flute.holeCount) { HoleState.OPEN }, Modifier.fillMaxWidth().padding(vertical = 4.dp))
        else {
            VoiceMeter(live.match?.cents, live.hz != null, Modifier.fillMaxWidth().padding(vertical = 6.dp))
            // Note chantée en ce moment, juste sous l'accordeur
            val sung = liveMidi?.let { m ->
                val r = Math.round(m).toInt()
                val c = ((m - r) * 100).roundToIntSafe()
                NoteNames.western(r, com.noterush.core.NoteNaming.LETTERS) to c
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Tu chantes :", fontSize = 16.sp, color = bc.ink)
                Text(sung?.first ?: "–", fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 34.sp,
                    color = sung?.let { tuneColor(expectedNowMidi()?.let { e -> (liveMidi!! - e) * 100.0 }) } ?: bc.ink)
                sung?.let { Text((if (it.second > 0) "+" else "") + "${it.second} cents", fontSize = 14.sp, color = bc.ink) }
                Box(Modifier.weight(1f))
                Seg(listOf("🎹 1re note"), -1, { playFirstNote() }, Modifier.width(130.dp))
            }
        }

        // Note en cours
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.heightIn(min = 56.dp)) {
            val sw = nowNote?.note?.swara
            if (sw != null) {
                Text(NoteNames.display(sw, nowNote.note.octave, flute.saMidi, settings.naming),
                    fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 44.sp, color = bc.ink)
                Text(
                    (if (curIdx < 0) "Première note : " else "") + (if (voice) "à chanter" else nowFing?.let { holesLabel(it.holes) + (if (it.breath == Breath.STRONG) " · souffle fort" else "") +
                        (if (nowApprox) " · ≈ note la plus proche" else "") } ?: "pas de doigté configuré"),
                    fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = bc.ink, modifier = Modifier.padding(bottom = 8.dp),
                )
            } else if (nowNote != null) Text("Silence", fontFamily = Baloo, fontSize = 36.sp, color = bc.ink)
        }

        // Barre de temps : ce qu'il reste à tenir la note en cours
        if (nowNote != null) {
            val total = nowNote.note.beats
            val left = if (curIdx < 0) total else (nowNote.endBeat - engine.beat).coerceIn(0.0, total)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f).height(16.dp).background(bc.track, RoundedCornerShape(8.dp))) {
                    Box(Modifier.fillMaxWidth((left / total).toFloat()).height(16.dp).background(bc.hot, RoundedCornerShape(8.dp)))
                }
                val secs = left * 60.0 / (engine.bpm * speed)
                Text("%.1f s".format(secs).replace('.', ','), fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 19.sp, color = bc.ink)
            }
        }

        // Carte « Ensuite »
        NextCard(nextNote?.note, flute, settings, Modifier.padding(top = 6.dp), voice,
            nextNote?.let { nn -> lyrics?.getOrNull(engine.notes.indexOf(nn)) })

        // Paroles façon karaoké : la ligne en cours, la syllabe à chanter en couleur
        if (lyrics != null) KaraokeLine(lyrics, shownIdx, Modifier.fillMaxWidth().padding(top = 8.dp))

        // Partition qui défile
        Box(
            Modifier.fillMaxWidth().height(240.dp).padding(vertical = 8.dp)
                .background(bc.paper, RoundedCornerShape(14.dp)),
        ) {
            Canvas(
                Modifier.fillMaxSize().then(dragModifier).pointerInput(Unit) {
                    // Toucher une note (à l'arrêt) ouvre le nuancier de sa couleur
                    detectTapGestures { o -> if (!playing) noteRects.firstOrNull { it.first.contains(o) }?.let { pickLane = it.second } }
                },
            ) {
                frame
                drawRoll(engine, scorer, settings, flute, bc, textMeasurer, heard, nowNanos, popups, noteRects, voice, lyrics, voiceTrail, if (voice) liveMidi else null)
            }
        }

        // Commandes
        Button(
            onClick = { togglePlay() },
            colors = ButtonDefaults.buttonColors(containerColor = bc.hot, contentColor = Color.White),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text(if (playing) "Pause" else if (engine.finished) "Rejouer" else if (engine.beat > -2.0) "Reprendre" else "Jouer", fontSize = 20.sp) }

        Spacer8()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Seg(listOf("Normal", "Lent", "Très lent"), listOf(1.0, 0.75, 0.5).indexOf(speed).coerceAtLeast(0),
                { speed = listOf(1.0, 0.75, 0.5)[it] }, Modifier.weight(1.6f))
            Seg(listOf("Début"), -1, { playing = false; resetAll() }, Modifier.weight(0.6f))
        }
        Spacer8()
        Seg(listOf("⤢ Partition en plein écran (paysage)"), -1, { setFullscreen(true) }, Modifier.fillMaxWidth())
        Spacer8()
        Seg(listOf("Métronome"), if (settings.metronomeOn) 0 else -1,
            { vm.updateSettings(settings.copy(metronomeOn = !settings.metronomeOn)) }, Modifier.fillMaxWidth())
        Spacer8()
        Seg(com.noterush.core.Difficulty.entries.map { it.label }, settings.difficulty.ordinal,
            { vm.updateSettings(settings.copy(difficulty = com.noterush.core.Difficulty.entries[it])) }, Modifier.fillMaxWidth())
        Spacer8()
        Seg(Accompaniment.entries.map { it.label }, settings.accompaniment.ordinal,
            { vm.updateSettings(settings.copy(accompaniment = Accompaniment.entries[it])) }, Modifier.fillMaxWidth())
        Spacer8()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Seg(listOf("● Enregistrer ma prise"), if (recordTake) 0 else -1, { recordTake = !recordTake }, Modifier.weight(1.4f))
            Seg(listOf("${settings.beatsPerBar} temps"), -1, {
                val opts = listOf(2, 3, 4, 6)
                vm.updateSettings(settings.copy(beatsPerBar = opts[(opts.indexOf(settings.beatsPerBar) + 1) % opts.size]))
            }, Modifier.weight(0.8f))
        }
        if (settings.accompaniment != Accompaniment.NONE) {
            Text("Conseil : avec des écouteurs, l'app n'entend que votre flûte (les points restent justes).",
                style = MaterialTheme.typography.bodySmall, color = bc.ink, modifier = Modifier.padding(top = 4.dp))
        }

        // Bilan et réécoute
        if (!playing && (engine.finished || engine.beat > -2.0)) {
            val s = scorer.summary()
            Column(
                Modifier.fillMaxWidth().padding(top = 12.dp).background(bc.cell, RoundedCornerShape(14.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(if (engine.finished) "Bilan" else "En pause", style = MaterialTheme.typography.titleLarge, color = bc.ink)
                Text("${s.total} points · meilleur combo ×${s.maxCombo} · niveau ${settings.difficulty.label}", fontWeight = FontWeight.Bold, color = bc.num, fontSize = 18.sp)
                Text("${s.played} notes réussies sur ${s.count}, dont ${s.perfect} parfaites", color = bc.ink)
                if (s.played > 0) Text("Justesse ${s.pitchAvg} % · Rythme ${s.rhythmAvg} %", color = bc.ink)
                newAchievements.forEach { a ->
                    Text("🏅 Nouveau succès : ${a.icon} ${a.title}", color = bc.hot, fontWeight = FontWeight.Bold)
                }
                if (takeSeconds > 0.5) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                        Seg(listOf("▶ Réécouter ma prise"), -1, { vm.playTake() }, Modifier.weight(1.3f))
                        Seg(listOf("■ Stop"), -1, { vm.stopPlayback() }, Modifier.weight(0.6f))
                        Seg(listOf("Partager"), -1, {
                            vm.takeWav()?.let { f ->
                                val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
                                val send = Intent(Intent.ACTION_SEND).setType("audio/wav").putExtra(Intent.EXTRA_STREAM, uri)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                ctx.startActivity(Intent.createChooser(send, "Partager ma prise"))
                            }
                        }, Modifier.weight(0.9f))
                    }
                    Text("Prise : %.0f s".format(takeSeconds), style = MaterialTheme.typography.bodySmall, color = bc.ink)
                }
                if (engine.finished && onEdit != null) {
                    Seg(listOf("✏️ Modifier la partition"), -1, { onEdit() }, Modifier.fillMaxWidth().padding(top = 8.dp))
                }
            }
        }
        Text(
            "Faites glisser la partition au doigt pour avancer ou reculer. Touchez une note (à l'arrêt) pour changer sa couleur.",
            style = MaterialTheme.typography.bodySmall, color = bc.ink, modifier = Modifier.padding(vertical = 12.dp),
        )
    }
    if (showRotate) RotateButton(Modifier.align(Alignment.BottomEnd).padding(16.dp)) { toggleOrientation() }
    }

    pickLane?.let { letter ->
        ColorPickerDialog(
            title = "Couleur de " + "CDEFGAB"[letter],
            initial = (settings.noteColors.getOrNull(letter) ?: com.noterush.data.AppSettings.RAINBOW[letter]),
            onPick = { c -> vm.updateSettings(settings.withNoteColor(letter, c)) },
            onClose = { pickLane = null },
        )
    }
}

/** Bouton gris rond (comme celui d'Android) pour passer de portrait à paysage et inversement. */
@Composable private fun RotateButton(modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(52.dp).background(Color(0xCC6B6B6B), androidx.compose.foundation.shape.CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text("⟳", color = Color.White, fontSize = 26.sp) }
}

@Composable private fun Spacer8() = Box(Modifier.height(8.dp))

private fun holesLabel(holes: List<HoleState>): String {
    val closed = holes.count { it == HoleState.CLOSED }
    val half = holes.count { it == HoleState.HALF }
    val base = if (closed == 0) "aucun trou bouché" else "$closed trou${if (closed > 1) "s" else ""} bouché${if (closed > 1) "s" else ""}"
    return if (half > 0) "$base + $half demi-trou${if (half > 1) "s" else ""}" else base
}

/** Nombre de trous bouchés (demi-trou = ½) et couleur du dernier trou bouché. */
internal fun holesBadge(holes: List<HoleState>): Pair<String, Int> {
    val closed = holes.count { it == HoleState.CLOSED }
    val half = holes.any { it == HoleState.HALF }
    val last = holes.indexOfLast { it != HoleState.OPEN }
    return ((if (closed == 0 && half) "" else "$closed") + if (half) "½" else "") to last
}

@Composable
private fun NextCard(note: com.noterush.core.ScoreNote?, flute: com.noterush.core.FluteConfig,
                     settings: com.noterush.data.AppSettings, modifier: Modifier, voice: Boolean = false, lyric: String? = null) {
    val bc = LocalNoteRush.current
    val sw = note?.swara
    val bg = if (sw != null) noteColor(sw, note.octave, settings, flute.saMidi) else bc.track
    val ink = Color(0xFF2D0F2A)
    Row(
        modifier.fillMaxWidth().heightIn(min = 62.dp).background(bg, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Ensuite", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = if (sw != null) ink else bc.ink, modifier = Modifier.width(64.dp))
        if (sw == null) { Text("Fin : laissez sonner", fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = bc.ink); return@Row }
        if (voice) {
            Text("🎤", fontSize = 30.sp)
            Text(NoteNames.display(sw, note.octave, flute.saMidi, settings.naming) + (lyric?.let { "  « $it »" } ?: ""),
                fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = ink, modifier = Modifier.weight(1f), maxLines = 1)
            return@Row
        }
        val f = flute.nearestFingering(sw, note.octave)
        val approx = flute.fingeringFor(sw, note.octave) == null
        Text((f?.let { holesBadge(it.holes).first } ?: "–") + if (approx) "≈" else "", fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 36.sp, color = ink)
        Text(NoteNames.display(sw, note.octave, flute.saMidi, settings.naming) + if (f?.breath == Breath.STRONG) " ↑" else "",
            fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = ink, modifier = Modifier.weight(1f))
        if (f != null) Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            f.holes.forEachIndexed { i, st ->
                val hc = holeColor(i)
                Box(
                    Modifier.size(11.dp).background(if (st == HoleState.CLOSED) hc else Color.Transparent, CircleShape)
                        .then(Modifier.background(Color.Transparent)),
                ) { Canvas(Modifier.fillMaxSize()) { drawCircle(hc, size.minDimension / 2 - 1.2f, style = Stroke(2.5f)) } }
            }
        }
    }
}

// Glyphes de la page « Accompagnement à la flûte » (unités de police, y vers le haut)
internal const val CLEF_PATH = "M434 2Q464 -103 464 -170Q464 -223 427 -257Q390 -291 337 -291Q287 -291 250 -262Q213 -232 213 -190Q213 -160 234 -134Q254 -107 284 -107Q313 -107 332 -128Q350 -150 350 -178Q350 -240 280 -240Q298 -268 338 -268Q353 -268 368 -264Q384 -259 401 -248Q418 -237 428 -214Q439 -190 439 -157Q439 -136 411 -6Q389 -12 356 -12Q259 -12 190 60Q120 132 120 232Q120 267 132 303Q143 339 158 366Q172 394 200 428Q229 463 248 484Q268 504 303 539Q280 621 280 689Q280 779 313 840Q346 900 379 900Q389 900 402 887Q414 874 426 851Q438 828 446 790Q455 753 455 710Q455 551 342 447L368 329Q384 332 397 332Q458 332 500 282Q542 233 542 162Q542 44 434 2ZM426 746Q426 801 394 801Q358 801 333 748Q308 695 308 630Q308 588 321 557Q359 580 392 640Q426 699 426 746ZM498 128Q498 183 466 216Q434 249 383 249L428 23Q498 52 498 128ZM407 17 361 247Q334 241 312 214Q289 187 289 158Q289 143 295 128Q301 114 310 104Q318 94 327 86Q336 78 342 74Q348 71 348 71L340 66Q307 75 278 106Q248 137 248 184Q248 231 278 270Q307 310 343 323L325 430Q168 299 168 177Q168 104 223 55Q278 6 348 6Q365 6 407 17Z"
internal const val SHARP_PATH = "M365 24 319 6V-193L275 -209V-10L138 -63V-262L94 -279V-80L50 -96V0L94 17V262L50 245V341L94 358V589L138 606V376L275 429V659L319 675V446L365 464V366L319 348V104L365 122ZM275 88V332L138 279V34Z"
private val clefPath by lazy { androidx.compose.ui.graphics.vector.PathParser().parsePathString(CLEF_PATH).toPath() }
private val sharpPath by lazy { androidx.compose.ui.graphics.vector.PathParser().parsePathString(SHARP_PATH).toPath() }

/** Lettre (0 = Do … 6 = Si) et dièse, pour chaque demi-ton. */
private val LETTER = intArrayOf(0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6)
private val SHARP = booleanArrayOf(false, true, false, true, false, false, true, false, true, false, true, false)
/** Degré sur la portée (Mi4, 1re ligne = 30 ; Fa5, 5e ligne = 38). */
private fun staffStep(midi: Int) = LETTER[Math.floorMod(midi, 12)] + 7 * (Math.floorDiv(midi, 12) - 1)

private fun androidx.compose.ui.graphics.drawscope.DrawScope.glyph(path: Path, x: Float, y: Float, k: Float, color: Color) {
    withTransform({ translate(x, y); scale(k, -k, Offset.Zero) }) { drawPath(path, color) }
}

/**
 * Dessine la partition qui défile, comme dans « Accompagnement à la flûte » : une portée en clé de sol,
 * des bandes pastel pour la durée de chaque note, et la pastille du nombre de trous bouchés
 * posée à la hauteur de la note sur la portée. Plus les notes lumineuses et les textes de points.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRoll(
    engine: PlayEngine,
    scorer: PerformanceScorer,
    settings: com.noterush.data.AppSettings,
    flute: com.noterush.core.FluteConfig,
    bc: NoteRushColors,
    tm: androidx.compose.ui.text.TextMeasurer,
    heard: Pair<Swara, Int>?,
    nowNanos: Long,
    popups: List<Popup>,
    noteRects: ArrayList<Pair<Rect, Int>>,
    voice: Boolean = false,
    lyrics: List<String?>? = null,
    voiceTrail: List<Pair<Double, Double>> = emptyList(),
    liveMidi: Double? = null,
) {
    noteRects.clear()
    val ink = bc.ink
    val ppb = settings.pixelsPerBeat.dp.toPx()
    val beat = engine.beat
    fun midiOf(sw: Swara, oct: Int) = flute.saMidi + sw.semitone + 12 * oct

    // Portée : on choisit l'interligne pour que toutes les notes du morceau tiennent
    val steps = engine.notes.mapNotNull { n -> n.note.swara?.let { staffStep(midiOf(it, n.note.octave)) } }
    val stepHi = maxOf(steps.maxOrNull() ?: 38, 39)
    val stepLo = minOf(steps.minOrNull() ?: 30, 29)
    val topM = 26.dp.toPx(); val botM = 22.dp.toPx()
    val s = ((size.height - topM - botM) / ((stepHi - stepLo) / 2f + 1.8f)).coerceAtMost(16.dp.toPx())
    val y0 = topM + 0.9f * s + (stepHi - 38) * s / 2f      // ligne du haut (Fa5)
    val yb = y0 + 4 * s                                      // ligne du bas (Mi4)
    fun yOf(step: Int) = y0 + (38 - step) * s / 2f
    val pr = 0.82f * s                                       // rayon de la pastille
    val top = 22.dp.toPx(); val bottom = size.height - 4.dp.toPx()

    // Clé de sol + chiffrage : au début de la partition seulement, ils défilent avec elle
    val kc = 7.4f * s / 1191f
    val xk = 6.dp.toPx() + 3.42f * s
    val panelW = xk + 2.2f * s
    val px = maxOf(size.width * PLAYHEAD, panelW + 26.dp.toPx())
    fun xOf(b: Double) = px + ((b - beat) * ppb).toFloat()

    // Lignes de temps (fines) et numéros de mesure
    val firstB = kotlin.math.ceil(beat - px / ppb).toInt()
    val lastB = kotlin.math.floor(beat + (size.width - px) / ppb).toInt()
    for (b in firstB..lastB) {
        val x = xOf(b.toDouble())
        drawLine(bc.line.copy(alpha = 0.7f), Offset(x, top), Offset(x, bottom), 1.dp.toPx())
    }

    val cur = engine.currentIndex()
    val next = engine.notes.indices.firstOrNull { it > cur && engine.notes[it].note.swara != null && engine.notes[it].startBeat >= beat }
    val pulse = (0.5 + 0.5 * kotlin.math.sin(nowNanos / 1e9 * 9.0)).toFloat()

    // Bandes pastel (durée de chaque note), avec halo quand la note est bien jouée
    engine.notes.forEachIndexed { i, tn ->
        val sw = tn.note.swara ?: return@forEachIndexed
        val x0 = xOf(tn.startBeat) + 1.dp.toPx()
        val x1 = xOf(tn.endBeat) - 2.dp.toPx()
        if (x1 < 0 || x0 > size.width) return@forEachIndexed
        val r = Rect(x0, top, x1, bottom)
        noteRects += r to letterIndex(midiOf(sw, tn.note.octave))
        val color = noteColor(sw, tn.note.octave, settings, flute.saMidi)
        val res = scorer.result(i)
        val isCur = i == cur
        val liveOk = isCur && heard == (sw to tn.note.octave)
        val q = (res?.quality ?: if (liveOk) 0.6 + 0.4 * pulse else 0.0).toFloat()
        if (q > 0f) for (k in 3 downTo 1) {
            val g = k * 4.dp.toPx() * (0.5f + q)
            drawRoundRect(color.copy(alpha = (0.10f + 0.16f * q) / k), Offset(r.left - g, r.top - g), Size(r.width + 2 * g, r.height + 2 * g), CornerRadius(8.dp.toPx() + g))
        }
        val fillA = when {
            res?.grade == Grade.MISS -> 0.18f
            res != null -> 0.40f + 0.55f * q
            isCur -> 0.62f
            else -> 0.38f
        }
        drawRoundRect(color.copy(alpha = fillA), r.topLeft, r.size, CornerRadius(8.dp.toPx()))
        if (res != null && q >= 0.85f) drawRoundRect(Color.White.copy(alpha = 0.6f), r.topLeft, r.size, CornerRadius(8.dp.toPx()), style = Stroke(2.dp.toPx()))
        if (isCur) drawRoundRect(ink, r.topLeft, r.size, CornerRadius(8.dp.toPx()), style = Stroke(3.dp.toPx()))
        else if (i == next) drawRoundRect(ink, r.topLeft, r.size, CornerRadius(8.dp.toPx()),
            style = Stroke(2.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
        if (res != null && res.grade == Grade.PERFECT) {
            val st = tm.measure("★", TextStyle(color = bc.num, fontSize = 15.sp))
            drawText(st, topLeft = Offset(r.right - st.size.width - 3.dp.toPx(), r.top + 2.dp.toPx()))
        }
    }

    // Portée et barres de mesure
    for (l in 0..4) drawLine(ink.copy(alpha = 0.85f), Offset(0f, y0 + l * s), Offset(size.width, y0 + l * s), 1.3f.dp.toPx() * 0.8f)
    for (b in firstB..lastB) {
        if (b < 0 || b % settings.beatsPerBar != 0) continue
        val x = xOf(b.toDouble())
        drawLine(ink, Offset(x, y0), Offset(x, yb), 1.6f.dp.toPx() * 0.8f)
        val l = tm.measure("${b / settings.beatsPerBar + 1}", TextStyle(color = ink.copy(alpha = 0.55f), fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = Mukta))
        drawText(l, topLeft = Offset(x - l.size.width / 2f, y0 - 0.9f * s - l.size.height))
    }
    val endX = xOf(engine.notes.lastOrNull()?.endBeat ?: 0.0)
    if (endX in 0f..size.width) {
        drawLine(ink, Offset(endX - 5.dp.toPx(), y0), Offset(endX - 5.dp.toPx(), yb), 1.3f.dp.toPx())
        drawLine(ink, Offset(endX, y0), Offset(endX, yb), 0.45f * s)
    }

    // Notes : pastille (nombre de trous) posée à la hauteur de la note, avec sa hampe
    engine.notes.forEachIndexed { i, tn ->
        val x0 = xOf(tn.startBeat)
        if (xOf(tn.endBeat) < 0 || x0 > size.width + pr) return@forEachIndexed
        val d = tn.note.beats
        val sw = tn.note.swara
        if (sw == null) {
            // Silence : petit pavé sur la ligne du milieu
            val cx = x0 + pr + 4.dp.toPx()
            drawRect(ink, Offset(cx - 0.6f * s, y0 + 2 * s - (if (d >= 2) 0.5f * s else 0f)), Size(1.2f * s, 0.5f * s))
            return@forEachIndexed
        }
        val midi = midiOf(sw, tn.note.octave)
        val step = staffStep(midi)
        val cy = yOf(step)
        val cx = x0 + pr + 5.dp.toPx()
        // Lignes supplémentaires
        val ledgerW = pr * 1.5f
        var ls = 28; while (ls >= step) { drawLine(ink, Offset(cx - ledgerW, yOf(ls)), Offset(cx + ledgerW, yOf(ls)), 1.3f.dp.toPx()); ls -= 2 }
        ls = 40; while (ls <= step) { drawLine(ink, Offset(cx - ledgerW, yOf(ls)), Offset(cx + ledgerW, yOf(ls)), 1.3f.dp.toPx()); ls += 2 }
        // Hampe (pas pour les rondes) et crochets (croches, doubles croches)
        val up = step <= 34
        if (d < 4) {
            val sx = if (up) cx + pr * 0.92f else cx - pr * 0.92f
            val ey = cy + (if (up) -3.6f else 3.6f) * s
            drawLine(ink, Offset(sx, cy), Offset(sx, ey), maxOf(1.2f, 0.11f * s))
            val flags = when { d <= 0.25 -> 2; d <= 0.5 -> 1; else -> 0 }
            for (fI in 0 until flags) {
                val fy = ey + (if (up) 1 else -1) * fI * 0.8f * s
                val path = Path().apply {
                    moveTo(sx, fy)
                    quadraticTo(sx + 1.2f * s, fy + (if (up) 1 else -1) * 0.9f * s, sx + 0.9f * s, fy + (if (up) 1 else -1) * 2.0f * s)
                }
                drawPath(path, ink, style = Stroke(maxOf(1.5f, 0.16f * s)))
            }
        }
        // Dièse
        if (SHARP[Math.floorMod(midi, 12)]) {
            val ks = 2.4f * s / 954f
            glyph(sharpPath, cx - pr - 0.3f * s - 365 * ks, cy + 198 * ks, ks, ink)
        }
        // Pastille : nombre de trous bouchés, couleur du dernier trou bouché.
        // Pour la voix : le nom de la note, dans la couleur de la note.
        val f = if (voice) null else flute.nearestFingering(sw, tn.note.octave)
        val approx = !voice && flute.fingeringFor(sw, tn.note.octave) == null
        val (txt, last) = if (voice) ("" to -1) else f?.let { holesBadge(it.holes) } ?: ("–" to -1)
        val bcol = if (voice) noteColor(sw, tn.note.octave, settings, flute.saMidi) else if (last >= 0) holeColor(last) else Color(0xFF9AA0A6)
        val res = scorer.result(i)
        if (res != null && res.grade != Grade.MISS) {
            drawCircle(bcol.copy(alpha = 0.25f + 0.35f * res.quality.toFloat()), pr * (1.3f + 0.4f * res.quality.toFloat()), Offset(cx, cy))
        }
        drawCircle(bcol, pr, Offset(cx, cy))
        // Note absente de la flûte : doigté de la note la plus proche, entouré de pointillés
        if (approx) drawCircle(ink, pr * 1.28f, Offset(cx, cy), style = Stroke(1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.5.dp.toPx()))))
        // Blanche / ronde : contour épais, comme une tête de note creuse
        drawCircle(ink.copy(alpha = if (d >= 2) 1f else 0.55f), pr, Offset(cx, cy), style = Stroke(if (d >= 2) maxOf(2f, 0.2f * s) else 1.2f))
        val tc = if (last >= 0) HoleRainbowText[last % HoleRainbowText.size] else Color(0xFF2D0F2A)
        val bl = tm.measure(txt + if (f?.breath == Breath.STRONG) "↑" else "",
            TextStyle(color = tc, fontSize = (pr * 1.15f / density / fontScale).sp, fontFamily = Baloo, fontWeight = FontWeight.Bold))
        drawText(bl, topLeft = Offset(cx - bl.size.width / 2f, cy - bl.size.height / 2f))
        // Point de durée (noire pointée, blanche pointée)
        if (d == 1.5 || d == 3.0 || d == 0.75) drawCircle(ink, 0.18f * s, Offset(cx + pr + 0.45f * s, cy - (if (step % 2 == 0) 0.5f * s else 0f)))
        // Nom de la note, en bas de sa bande
        val name = NoteNames.pitchName(sw, flute.saMidi, settings.naming)
        val nl = tm.measure(name, TextStyle(color = Color(0xFF2D0F2A), fontSize = 12.sp, fontFamily = Baloo, fontWeight = FontWeight.Bold))
        if (xOf(tn.endBeat) - x0 > nl.size.width + 4) drawText(nl, topLeft = Offset(x0 + 4.dp.toPx(), bottom - nl.size.height - 1.dp.toPx()))
        // Parole : la syllabe juste au-dessus du nom de la note
        lyrics?.getOrNull(i)?.let { syl ->
            val ll = tm.measure(syl, TextStyle(color = ink, fontSize = 15.sp, fontFamily = Mukta, fontWeight = if (i == cur) FontWeight.Bold else FontWeight.SemiBold))
            drawText(ll, topLeft = Offset(x0 + 4.dp.toPx(), bottom - nl.size.height - ll.size.height - 2.dp.toPx()))
        }
    }

    // Voix : courbe de ce qui est chanté, posée sur la portée, du rouge (faux) au vert (juste)
    if (voice) {
        fun yOfMidi(m: Double): Float {
            val lo = kotlin.math.floor(m).toInt()
            val f = (m - lo).toFloat()
            val a = yOf(staffStep(lo)); val b = yOf(staffStep(lo + 1))
            return (a + (b - a) * f).coerceIn(4.dp.toPx(), size.height - 4.dp.toPx())
        }
        fun expectedAt(b: Double): Int? = engine.notes.firstOrNull { b >= it.startBeat && b < it.endBeat }
            ?.note?.swara?.let { sw -> engine.notes.first { b >= it.startBeat && b < it.endBeat }.note.let { n -> midiOf(sw, n.octave) } }
        val w = 4.dp.toPx()
        var prev: Pair<Offset, Double>? = null
        for ((b, m) in voiceTrail) {
            val x = xOf(b)
            if (m.isNaN() || x < -w || x > px + w) { prev = null; continue }
            val pt = Offset(x, yOfMidi(m))
            val col = tuneColor(expectedAt(b)?.let { (m - it) * 100.0 })
            prev?.let { (p0, _) -> if (kotlin.math.abs(pt.x - p0.x) < 40.dp.toPx()) drawLine(col, p0, pt, w, cap = androidx.compose.ui.graphics.StrokeCap.Round) }
            prev = pt to m
        }
        // Point de la voix en direct, sur le repère
        liveMidi?.let { m ->
            val col = tuneColor(expectedAt(beat)?.let { (m - it) * 100.0 })
            val c = Offset(px, yOfMidi(m))
            drawCircle(Color.White, 9.dp.toPx(), c)
            drawCircle(col, 7.dp.toPx(), c)
        }
    }

    // Clé de sol et chiffrage, placés juste avant la première note : ils défilent avec la partition
    val ox = xOf(0.0) - panelW - 4.dp.toPx()
    if (ox + panelW > 0f && ox < size.width) {
    glyph(clefPath, ox + 6.dp.toPx() - 120 * kc, yb + 1.4f * s - 291 * kc, kc, ink)
    val tsStyle = TextStyle(color = ink, fontSize = (2.7f * s / density / fontScale).sp, fontFamily = Baloo, fontWeight = FontWeight.Bold)
    val n1 = tm.measure("${settings.beatsPerBar}", tsStyle)
    val n2 = tm.measure("4", tsStyle)
    val tx = ox + xk + 0.4f * s
    drawText(n1, topLeft = Offset(tx, y0 + s - n1.size.height / 2f))
    drawText(n2, topLeft = Offset(tx, y0 + 3 * s - n2.size.height / 2f))
    }

    // Repère rouge
    drawLine(bc.hot, Offset(px, 0f), Offset(px, size.height), 3.dp.toPx())
    val tri = Path().apply {
        moveTo(px - 7.dp.toPx(), 0f); lineTo(px + 7.dp.toPx(), 0f); lineTo(px, 8.dp.toPx()); close()
    }
    drawPath(tri, bc.hot)

    // Textes de points qui s'envolent
    popups.forEachIndexed { k, p ->
        val age = ((nowNanos - p.bornNanos) / 1e9).toFloat()
        if (age < 0f) return@forEachIndexed
        val a = (1f - age / 1.1f).coerceIn(0f, 1f)
        val l = tm.measure(p.text, TextStyle(color = p.color.copy(alpha = a), fontSize = 18.sp, fontFamily = Baloo, fontWeight = FontWeight.Bold))
        val y = size.height * 0.42f - age * 50.dp.toPx() - (k % 2) * 22.dp.toPx()
        drawRoundRect(bc.paper.copy(alpha = 0.85f * a), Offset(px + 8.dp.toPx(), y - 2), Size(l.size.width + 10.dp.toPx(), l.size.height + 4f), CornerRadius(10.dp.toPx()))
        drawText(l, topLeft = Offset(px + 13.dp.toPx(), y))
    }
}


/** Justesse de la voix en direct : une aiguille de -50 à +50 cents, verte quand c'est juste. */
@Composable
private fun VoiceMeter(cents: Int?, hearing: Boolean, modifier: Modifier) {
    val bc = LocalNoteRush.current
    val ok = cents != null && kotlin.math.abs(cents) <= 15
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.fillMaxWidth().height(34.dp)) {
            val mid = size.width / 2
            // Barre en dégradé : rouge (trop bas) → vert (juste, au centre) → rouge (trop haut)
            drawRoundRect(
                androidx.compose.ui.graphics.Brush.horizontalGradient(
                    listOf(Color(0xFFD32F2F), Color(0xFFF9A825), Color(0xFF2E7D32), Color(0xFFF9A825), Color(0xFFD32F2F)),
                ),
                Offset(0f, size.height * 0.3f), Size(size.width, size.height * 0.4f), CornerRadius(14f),
            )
            drawLine(bc.ink.copy(alpha = 0.6f), Offset(mid, 0f), Offset(mid, size.height), 2.dp.toPx())
            if (cents != null) {
                val x = mid + (cents.coerceIn(-50, 50) / 50f) * mid * 0.95f
                drawCircle(Color.White, size.height * 0.48f, Offset(x, size.height / 2))
                drawCircle(tuneColor(cents.toDouble()), size.height * 0.38f, Offset(x, size.height / 2))
            }
        }
        Text(
            when {
                cents != null && ok -> "🎤 Juste !"
                cents != null && cents < 0 -> "🎤 Un peu trop bas"
                cents != null -> "🎤 Un peu trop haut"
                hearing -> "🎤 Je vous entends, cherchez la note"
                else -> "🎤 Chantez !"
            },
            fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = bc.ink,
        )
    }
}

/**
 * Ligne de paroles façon karaoké : les syllabes autour de la note en cours,
 * celle à chanter en couleur et en gras. Une syllabe qui finit par « - » se colle à la suivante.
 */
@Composable
private fun KaraokeLine(lyrics: List<String?>, current: Int, modifier: Modifier) {
    val bc = LocalNoteRush.current
    if (lyrics.all { it == null }) return
    // Début de la ligne : on recule jusqu'à 6 syllabes avant, fin : jusqu'à 10 après
    val from = (current - 6).coerceAtLeast(0)
    val to = (current + 10).coerceAtMost(lyrics.size - 1)
    val text = androidx.compose.ui.text.buildAnnotatedString {
        for (i in from..to) {
            val syl = lyrics[i] ?: continue
            val glued = syl.endsWith("-")
            val shown = if (glued) syl.dropLast(1) else syl
            val style = when {
                i == current -> androidx.compose.ui.text.SpanStyle(color = bc.hot, fontWeight = FontWeight.Bold)
                i < current -> androidx.compose.ui.text.SpanStyle(color = bc.ink.copy(alpha = 0.55f))
                else -> androidx.compose.ui.text.SpanStyle(color = bc.ink)
            }
            pushStyle(style); append(shown); pop()
            if (!glued) append(' ')
        }
    }
    Text(
        text, fontFamily = Mukta, fontSize = 24.sp, maxLines = 2,
        modifier = modifier.background(bc.cell, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
    )
}


/** Couleur de justesse : vert quand c'est juste (moins de 15 cents d'écart), puis orange, puis rouge (un demi-ton ou plus). */
internal fun tuneColor(cents: Double?): Color {
    if (cents == null) return Color(0xFF6D4C41)
    val e = kotlin.math.abs(cents)
    val green = Color(0xFF2E7D32); val orange = Color(0xFFF9A825); val red = Color(0xFFD32F2F)
    return when {
        e <= 15 -> green
        e <= 50 -> androidx.compose.ui.graphics.lerp(green, orange, ((e - 15) / 35).toFloat())
        e <= 100 -> androidx.compose.ui.graphics.lerp(orange, red, ((e - 50) / 50).toFloat())
        else -> red
    }
}


private fun Double.roundToIntSafe(): Int = if (isNaN()) 0 else Math.round(this).toInt()
