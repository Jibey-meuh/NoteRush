package com.noterush.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import android.content.pm.ActivityInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noterush.core.Breath
import com.noterush.core.Composer
import com.noterush.core.Fingering
import com.noterush.core.NoteNames
import com.noterush.core.PlacedNote
import com.noterush.core.SargamParser
import com.noterush.core.Score
import com.noterush.core.SheetMusic
import com.noterush.core.Swara
import kotlin.math.abs

/** Durées proposées : (nom, temps). */
private val DURATIONS = listOf("Ronde" to 4.0, "Blanche" to 2.0, "Noire" to 1.0, "Croche" to 0.5, "Double croche" to 0.25)
private val SNAPS = listOf("1 temps" to 1.0, "½ temps" to 0.5, "¼ temps" to 0.25)
private val clefPathC by lazy { PathParser().parsePathString(CLEF_PATH).toPath() }

/** Ce qu'on peut placer : une note de la flûte (avec son doigté) ou un silence. */
private data class Choice(val swara: Swara?, val octave: Int, val fingering: Fingering?)

/**
 * Éditeur visuel de partition, qui ressemble à l'écran de jeu : portée en clé de sol, grille des temps,
 * bandes de couleur et pastille du nombre de trous à la hauteur de la note.
 * - toucher un temps vide : ajouter une note (ou un nombre de trous) à cet endroit ;
 * - toucher une note : changer la note, les trous ou la durée ;
 * - appui long sur une note puis glisser : la déplacer par pas d'un temps, ½ ou ¼ de temps ;
 * - glisser ailleurs : faire défiler la partition.
 */
@Composable
fun ScoreComposer(
    vm: AppViewModel,
    initial: Score,
    initialLevel: Int? = null,
    autoLevel: Int = 0,
    onSave: (Score, Int?) -> Unit,
    onDelete: (() -> Unit)?,
    onOpenText: (Score) -> Unit,
    onClose: () -> Unit,
) {
    val flute by vm.flute.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val bc = LocalNoteRush.current
    val tm = rememberTextMeasurer()
    val haptic = LocalHapticFeedback.current

    var title by remember { mutableStateOf(initial.title) }
    var bpm by remember { mutableIntStateOf(initial.bpm) }
    val notes = remember { mutableStateListOf<PlacedNote>().apply { addAll(Composer.place(runCatching { initial.notes }.getOrDefault(emptyList()))) } }
    var nextId by remember { mutableLongStateOf((notes.maxOfOrNull { it.id } ?: 0L) + 1) }
    var durIdx by remember { mutableIntStateOf(2) }
    var dotted by remember { mutableStateOf(false) }
    var snapIdx by remember { mutableIntStateOf(1) }
    var byHoles by remember { mutableStateOf(false) }
    var scrollX by remember { mutableFloatStateOf(0f) }
    var selected by remember { mutableStateOf<Long?>(null) }
    var editing by remember { mutableStateOf<Long?>(null) }
    var addAt by remember { mutableStateOf<Double?>(null) }
    var dragBeat by remember { mutableDoubleStateOf(-1.0) }
    var confirmDelete by remember { mutableStateOf(false) }
    var level by remember { mutableStateOf(initialLevel) }   // null = automatique
    val voiceMode = settings.voiceSelected

    val dur = DURATIONS[durIdx].second * if (dotted) 1.5 else 1.0
    val snap = SNAPS[snapIdx].second
    // Notes jouables avec les trous de l'instrument choisi (mode « par trous »)
    val holeChoices = remember(flute) {
        flute.fingerings.sortedWith(compareBy({ it.semitonesFromSa }, { it.breath }))
            .distinctBy { it.swara to it.octave }
            .map { Choice(it.swara, it.octave, it) }
    }
    // N'importe quelle note (mode « par note ») : tous les demi-tons sur une large étendue
    val noteChoices = remember(flute, voiceMode, settings.voiceLow, settings.voiceHigh) {
        val rels = if (voiceMode) (settings.voiceLow - flute.saMidi)..(settings.voiceHigh - flute.saMidi)
        else {
            val fr = flute.fingerings.map { it.semitonesFromSa }
            ((fr.minOrNull() ?: 0) - 5)..((fr.maxOrNull() ?: 24) + 5)
        }
        rels.map { r ->
            val sw = Swara.fromSemitone(r); val oct = Math.floorDiv(r, 12)
            Choice(sw, oct, if (voiceMode) null else flute.fingeringFor(sw, oct))
        }
    }
    val choices = if (byHoles && !voiceMode) holeChoices else noteChoices

    fun current() = Score(title.ifBlank { "Ma partition" }, bpm, SargamParser.format(Composer.toScoreNotes(notes)).ifBlank { "_" })
    fun midiOf(sw: Swara, oct: Int) = flute.saMidi + sw.semitone + 12 * oct
    fun noteName(c: Choice) = c.swara?.let { NoteNames.display(it, c.octave, flute.saMidi, settings.naming) } ?: "Silence"
    fun holesLabel(f: Fingering?) = f?.let { holesBadge(it.holes).first + if (it.breath == Breath.STRONG) "↑" else "" } ?: "–"

    fun addNote(c: Choice, start: Double, beats: Double) {
        val n = PlacedNote(nextId++, start, beats, c.swara, c.octave)
        notes += n
        selected = n.id
    }

    // Géométrie partagée entre le dessin et le toucher
    val ppbDp = 72.dp
    val steps = (if (voiceMode) noteChoices else holeChoices).mapNotNull { c -> c.swara?.let { SheetMusic.staffStep(midiOf(it, c.octave)) } } +
        notes.mapNotNull { n -> n.swara?.let { SheetMusic.staffStep(midiOf(it, n.octave)) } }
    val stepHi = maxOf(steps.maxOrNull() ?: 38, 39)
    val stepLo = minOf(steps.minOrNull() ?: 30, 29)

    // L'éditeur suit la rotation du téléphone (portrait ou paysage) ; un bouton force l'un ou l'autre.
    // À la fermeture, l'app revient en portrait.
    val activity = LocalContext.current.findActivity()
    var orientation by remember { mutableStateOf(ActivityInfo.SCREEN_ORIENTATION_USER) }
    DisposableEffect(orientation) {
        activity?.requestedOrientation = orientation
        onDispose { }
    }
    DisposableEffect(Unit) { onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT } }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        val cfg = LocalConfiguration.current
        val wide = cfg.screenWidthDp > cfg.screenHeightDp
        val header: @Composable () -> Unit = {
            // En-tête : titre, tempo, enregistrer
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onClose) { Text("✕", color = bc.ink, fontSize = 20.sp) }
                OutlinedTextField(title, { title = it }, singleLine = true, label = { Text("Titre") }, modifier = Modifier.weight(1f))
                Button(
                    enabled = notes.any { it.swara != null },
                    onClick = { onSave(current(), level) },
                    colors = ButtonDefaults.buttonColors(containerColor = bc.hot, contentColor = Color.White),
                ) { Text("Enregistrer") }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = { bpm = (bpm - 5).coerceAtLeast(30) }) { Text("−") }
                Text("♩ = $bpm", color = bc.ink, fontWeight = FontWeight.Bold, fontFamily = Baloo, fontSize = 18.sp)
                OutlinedButton(onClick = { bpm = (bpm + 5).coerceAtMost(240) }) { Text("+") }
                Box(Modifier.weight(1f))
                TextButton(onClick = {
                    orientation = if (wide) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }) { Text(if (wide) "▯ Portrait" else "▭ Paysage", color = bc.ink) }
                if (orientation != ActivityInfo.SCREEN_ORIENTATION_USER)
                    TextButton(onClick = { orientation = ActivityInfo.SCREEN_ORIENTATION_USER }) { Text("⟳ Auto", color = bc.ink) }
                TextButton(onClick = { onOpenText(current()) }) { Text("Texte", color = bc.ink) }
            }
            // Difficulté et suppression de la partition
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Niveau :", color = bc.ink, fontSize = 13.sp)
                Seg(listOf("Auto " + com.noterush.core.SheetLevel.emojis[autoLevel.coerceIn(0, 2)]) + com.noterush.core.SheetLevel.labels.indices.map { com.noterush.core.SheetLevel.label(it) },
                    (level ?: -1) + 1, { level = if (it == 0) null else it - 1 }, Modifier.weight(1f))
            }
            if (onDelete != null) TextButton(onClick = { confirmDelete = true }) { Text("🗑 Supprimer la partition", color = bc.hot) }

        }
        val staffBox: @Composable (Modifier) -> Unit = { m ->
            // La partition
            Box(
                m.background(bc.paper, RoundedCornerShape(14.dp))
                    .border(1.dp, bc.line, RoundedCornerShape(14.dp)),
            ) {
                Canvas(
                    Modifier.fillMaxSize().pointerInput(snap) {
                        val ppb = ppbDp.toPx()
                        val panelW = 64.dp.toPx()
                        fun beatAt(x: Float) = (x - panelW + scrollX) / ppb
                        fun hit(x: Float): PlacedNote? {
                            val b = beatAt(x)
                            val under = notes.filter { b >= it.start && b < it.end }
                            return under.lastOrNull { it.swara != null } ?: under.lastOrNull()
                        }
                        fun maxScroll() = maxOf(0f, ((Composer.length(notes) + 8) * ppb - (size.width - panelW)).toFloat())
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val target = hit(down.position.x)
                            var mode = 0          // 0 = pas encore décidé, 1 = défilement, 2 = déplacement d'une note
                            var total = Offset.Zero
                            var orig = 0.0
                            var lastT = down.uptimeMillis
                            val longMs = viewConfiguration.longPressTimeoutMillis
                            val slop = viewConfiguration.touchSlop
                            while (true) {
                                val ev = if (mode == 0) {
                                    val left = longMs - (lastT - down.uptimeMillis)
                                    if (left <= 0) null else withTimeoutOrNull(left) { awaitPointerEvent() }
                                } else awaitPointerEvent()
                                if (ev == null) {
                                    // Appui long : on attrape la note
                                    if (target != null) {
                                        mode = 2; orig = target.start; selected = target.id; dragBeat = target.start
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    } else mode = 1
                                    continue
                                }
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                lastT = ch.uptimeMillis
                                if (!ch.pressed) {
                                    if (mode == 0) {
                                        if (target != null) { selected = target.id; editing = target.id }
                                        else addAt = Composer.snap(kotlin.math.floor(beatAt(down.position.x) / snap) * snap, snap)
                                    }
                                    dragBeat = -1.0
                                    break
                                }
                                val d = ch.position - ch.previousPosition
                                total += d
                                when (mode) {
                                    0 -> if (total.getDistance() > slop) {
                                        mode = 1; scrollX = (scrollX - total.x).coerceIn(0f, maxScroll())
                                    }
                                    1 -> { scrollX = (scrollX - d.x).coerceIn(0f, maxScroll()); ch.consume() }
                                    2 -> {
                                        val nb = Composer.snap(orig + total.x / ppb, snap)
                                        val i = notes.indexOfFirst { it.id == target!!.id }
                                        if (i >= 0 && notes[i].start != nb) {
                                            notes[i] = notes[i].copy(start = nb)
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        dragBeat = nb
                                        ch.consume()
                                    }
                                }
                            }
                        }
                    },
                ) {
                    val ink = bc.ink
                    val ppb = ppbDp.toPx()
                    val panelW = 64.dp.toPx()
                    fun xOf(b: Double) = panelW + (b * ppb).toFloat() - scrollX
                    val topM = 30.dp.toPx(); val botM = 26.dp.toPx()
                    val s = ((size.height - topM - botM) / ((stepHi - stepLo) / 2f + 1.8f)).coerceAtMost(16.dp.toPx())
                    val y0 = topM + 0.9f * s + (stepHi - 38) * s / 2f
                    val yb = y0 + 4 * s
                    fun yOf(step: Int) = y0 + (38 - step) * s / 2f
                    val pr = 0.82f * s
                    val top = 22.dp.toPx(); val bottom = size.height - 4.dp.toPx()
                    val endBeat = Composer.length(notes) + 8

                    // Grille des temps : subdivisions fines, temps, barres de mesure numérotées
                    var b = 0.0
                    while (b <= endBeat + 1e-9) {
                        val x = xOf(b)
                        if (x >= panelW - 1 && x <= size.width) {
                            val whole = abs(b - Math.round(b)) < 1e-9
                            val bar = whole && Math.round(b) % settings.beatsPerBar == 0L
                            val c = when { bar -> ink.copy(alpha = 0.75f); whole -> bc.line; else -> bc.line.copy(alpha = 0.45f) }
                            drawLine(c, Offset(x, if (bar) y0 else top), Offset(x, if (bar) yb else bottom), if (bar) 1.6.dp.toPx() else 1.dp.toPx())
                            if (whole && !bar) drawLine(bc.line, Offset(x, top), Offset(x, bottom), 1.dp.toPx())
                            if (bar) {
                                val l = tm.measure("${Math.round(b) / settings.beatsPerBar + 1}", TextStyle(color = ink.copy(alpha = 0.55f), fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = Mukta))
                                drawText(l, topLeft = Offset(x + 3.dp.toPx(), 4.dp.toPx()))
                            }
                        }
                        b += snap
                    }
                    for (l in 0..4) drawLine(ink.copy(alpha = 0.85f), Offset(panelW, y0 + l * s), Offset(size.width, y0 + l * s), 1.dp.toPx())

                    // Notes : bande de durée + pastille du nombre de trous à la hauteur de la note
                    notes.forEach { n ->
                        val x0 = xOf(n.start) + 1.dp.toPx()
                        val x1 = xOf(n.end) - 2.dp.toPx()
                        if (x1 < panelW || x0 > size.width) return@forEach
                        val isSel = n.id == selected
                        val sw = n.swara
                        if (sw == null) {
                            drawRoundRect(ink.copy(alpha = 0.10f), Offset(x0, top), Size(x1 - x0, bottom - top), CornerRadius(8.dp.toPx()))
                            drawRect(ink, Offset(x0 + 4.dp.toPx(), y0 + 2 * s - (if (n.beats >= 2) 0.5f * s else 0f)), Size(1.2f * s, 0.5f * s))
                            if (isSel) drawRoundRect(ink, Offset(x0, top), Size(x1 - x0, bottom - top), CornerRadius(8.dp.toPx()), style = Stroke(2.5.dp.toPx()))
                            return@forEach
                        }
                        val color = noteColor(sw, n.octave, settings, flute.saMidi)
                        drawRoundRect(color.copy(alpha = if (isSel) 0.7f else 0.4f), Offset(x0, top), Size(x1 - x0, bottom - top), CornerRadius(8.dp.toPx()))
                        if (isSel) drawRoundRect(ink, Offset(x0, top), Size(x1 - x0, bottom - top), CornerRadius(8.dp.toPx()), style = Stroke(3.dp.toPx()))
                        val midi = midiOf(sw, n.octave)
                        val step = SheetMusic.staffStep(midi)
                        val cy = yOf(step)
                        val cx = x0 + pr + 4.dp.toPx()
                        val lw = pr * 1.5f
                        var ls = 28; while (ls >= step) { drawLine(ink, Offset(cx - lw, yOf(ls)), Offset(cx + lw, yOf(ls)), 1.3f.dp.toPx()); ls -= 2 }
                        ls = 40; while (ls <= step) { drawLine(ink, Offset(cx - lw, yOf(ls)), Offset(cx + lw, yOf(ls)), 1.3f.dp.toPx()); ls += 2 }
                        val d = n.beats
                        if (d < 4) {
                            val up = step <= 34
                            val sx = if (up) cx + pr * 0.92f else cx - pr * 0.92f
                            val ey = cy + (if (up) -3.6f else 3.6f) * s
                            drawLine(ink, Offset(sx, cy), Offset(sx, ey), maxOf(1.2f, 0.11f * s))
                            val flags = when { d <= 0.25 -> 2; d <= 0.5 -> 1; else -> 0 }
                            for (k in 0 until flags) {
                                val fy = ey + (if (up) 1 else -1) * k * 0.8f * s
                                drawLine(ink, Offset(sx, fy), Offset(sx + 1.0f * s, fy + (if (up) 1 else -1) * 1.6f * s), maxOf(1.5f, 0.16f * s))
                            }
                        }
                        val f = flute.nearestFingering(sw, n.octave)
                        val (txt, last) = f?.let { holesBadge(it.holes) } ?: ("–" to -1)
                        val bcol = if (last >= 0) holeColor(last) else Color(0xFF9AA0A6)
                        drawCircle(bcol, pr, Offset(cx, cy))
                        drawCircle(ink.copy(alpha = if (d >= 2) 1f else 0.55f), pr, Offset(cx, cy), style = Stroke(if (d >= 2) maxOf(2f, 0.2f * s) else 1.2f))
                        val tc = if (last >= 0) HoleRainbowText[last % HoleRainbowText.size] else Color(0xFF2D0F2A)
                        val bl = tm.measure(txt + if (f?.breath == Breath.STRONG) "↑" else "",
                            TextStyle(color = tc, fontSize = (pr * 1.15f / density / fontScale).sp, fontFamily = Baloo, fontWeight = FontWeight.Bold))
                        drawText(bl, topLeft = Offset(cx - bl.size.width / 2f, cy - bl.size.height / 2f))
                        if (d == 1.5 || d == 3.0 || d == 0.75 || d == 0.375) drawCircle(ink, 0.18f * s, Offset(cx + pr + 0.45f * s, cy))
                        val nl = tm.measure(NoteNames.pitchName(sw, flute.saMidi, settings.naming),
                            TextStyle(color = Color(0xFF2D0F2A), fontSize = 12.sp, fontFamily = Baloo, fontWeight = FontWeight.Bold))
                        if (x1 - x0 > nl.size.width + 4) drawText(nl, topLeft = Offset(x0 + 4.dp.toPx(), bottom - nl.size.height - 1.dp.toPx()))
                    }

                    // Repère du déplacement en cours
                    if (dragBeat >= 0) {
                        val x = xOf(dragBeat)
                        drawLine(bc.hot, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                    }

                    // Cartouche fixe : clé de sol et chiffrage
                    drawRect(bc.paper, Offset.Zero, Size(panelW, size.height))
                    drawRect(Color.Black.copy(alpha = 0.10f), Offset(panelW, 0f), Size(3.dp.toPx(), size.height))
                    for (l in 0..4) drawLine(ink.copy(alpha = 0.85f), Offset(0f, y0 + l * s), Offset(panelW, y0 + l * s), 1.dp.toPx())
                    val kc = 7.4f * s / 1191f
                    val clefX = 6.dp.toPx() - 120 * kc
                    withTransform({ translate(clefX, yb + 1.4f * s - 291 * kc); scale(kc, -kc, Offset.Zero) }) { drawPath(clefPathC, ink) }
                    val ts = TextStyle(color = ink, fontSize = (2.4f * s / density / fontScale).sp, fontFamily = Baloo, fontWeight = FontWeight.Bold)
                    val n1 = tm.measure("${settings.beatsPerBar}", ts); val n2 = tm.measure("4", ts)
                    val tx = panelW - n1.size.width - 6.dp.toPx()
                    drawText(n1, topLeft = Offset(tx, y0 + s - n1.size.height / 2f))
                    drawText(n2, topLeft = Offset(tx, y0 + 3 * s - n2.size.height / 2f))
                }
            }
        }
        val tools: @Composable () -> Unit = {
            Text(
                "Touchez un temps vide pour y ajouter une note · touchez une note pour la changer · " +
                    "appui long sur une note puis glissez pour la déplacer · glissez ailleurs pour faire défiler.",
                color = bc.ink, fontSize = 12.sp, fontFamily = Mukta,
            )

            // Outils : durée, pas de la grille, ajout rapide à la fin
            Seg(DURATIONS.map { it.first }, durIdx, { durIdx = it }, Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Seg(listOf("Pointée"), if (dotted) 0 else -1, { dotted = !dotted }, Modifier.width(120.dp))
                Text("Grille :", color = bc.ink, fontSize = 13.sp)
                Seg(SNAPS.map { it.first }, snapIdx, { snapIdx = it }, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Ajouter à la fin :", color = bc.ink, fontSize = 13.sp)
                if (voiceMode) Text("toutes les notes de ta tessiture", color = bc.ink, fontSize = 13.sp)
                else Seg(listOf("Par note", "Par trous"), if (byHoles) 1 else 0, { byHoles = it == 1 }, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (choices + Choice(null, 0, null)).forEach { c ->
                    ChoiceChip(c, byHoles, ::noteName, ::holesLabel, settings, saMidi = flute.saMidi) { addNote(c, Composer.length(notes), dur) ; scrollX = maxOf(0f, scrollX) }
                }
            }
        }
        if (wide) {
            // Paysage : la partition à gauche sur toute la hauteur, les outils à droite
            Row(Modifier.fillMaxSize().background(bc.bg).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                staffBox(Modifier.weight(1f).fillMaxHeight())
                Column(
                    Modifier.width(340.dp).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) { header(); tools() }
            }
        } else {
            Column(Modifier.fillMaxSize().background(bc.bg).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                header()
                staffBox(Modifier.fillMaxWidth().weight(1f))
                tools()
            }
        }
    }

    // Toucher un temps vide : choisir la note ou le nombre de trous à placer ici
    addAt?.let { at ->
        ChoicePicker(
            title = "Ajouter au temps ${formatBeat(at)}",
            choices = choices, byHoles = byHoles, onByHoles = { byHoles = it },
            durIdx = durIdx, onDur = { durIdx = it }, dotted = dotted, onDotted = { dotted = it },
            noteName = ::noteName, holesLabel = ::holesLabel, settings = settings, saMidi = flute.saMidi,
            onPick = { c -> addNote(c, at, DURATIONS[durIdx].second * if (dotted) 1.5 else 1.0); addAt = null },
            onDelete = null,
            onClose = { addAt = null },
        )
    }
    // Toucher une note : la changer (note, trous, durée) ou la supprimer
    editing?.let { id ->
        val n = notes.firstOrNull { it.id == id }
        if (n == null) { editing = null; return@let }
        val baseIdx = DURATIONS.indexOfFirst { it.second == n.beats || it.second * 1.5 == n.beats }.let { if (it < 0) 2 else it }
        var eDur by remember(id) { mutableIntStateOf(baseIdx) }
        var eDot by remember(id) { mutableStateOf(DURATIONS.none { it.second == n.beats } && DURATIONS.any { it.second * 1.5 == n.beats }) }
        fun applyDur(): Double {
            val nb = DURATIONS[eDur].second * if (eDot) 1.5 else 1.0
            if (nb != n.beats) {
                // Les notes suivantes se décalent pour garder la suite
                val shifted = Composer.shiftFrom(notes.toList(), n.end, nb - n.beats, except = id)
                notes.clear(); notes.addAll(shifted)
            }
            return nb
        }
        ChoicePicker(
            title = "Modifier : " + noteName(Choice(n.swara, n.octave, null)),
            choices = choices, byHoles = byHoles, onByHoles = { byHoles = it },
            durIdx = eDur, onDur = { eDur = it }, dotted = eDot, onDotted = { eDot = it },
            noteName = ::noteName, holesLabel = ::holesLabel, settings = settings, saMidi = flute.saMidi,
            onPick = { c ->
                val nb = applyDur()
                val i = notes.indexOfFirst { it.id == id }
                if (i >= 0) notes[i] = notes[i].copy(swara = c.swara, octave = c.octave, beats = nb)
                editing = null
            },
            onKeep = {
                val nb = applyDur()
                val i = notes.indexOfFirst { it.id == id }
                if (i >= 0) notes[i] = notes[i].copy(beats = nb)
                editing = null
            },
            onDelete = { notes.removeAll { it.id == id }; selected = null; editing = null },
            onClose = { editing = null },
        )
    }
    if (confirmDelete && onDelete != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Supprimer « $title » ?") },
        text = { Text("La partition sera effacée.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Supprimer") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
    )
}

private fun formatBeat(b: Double): String {
    val n = b + 1
    return if (n == Math.floor(n)) n.toInt().toString() else n.toString().replace('.', ',')
}

@Composable
private fun ChoiceChip(
    c: Choice, byHoles: Boolean, noteName: (Choice) -> String, holesLabel: (Fingering?) -> String,
    settings: com.noterush.data.AppSettings, saMidi: Int = 60, onClick: () -> Unit,
) {
    val bg = c.swara?.let { noteColor(it, c.octave, settings, saMidi) } ?: Color(0xFFBDBDBD)
    val ink = Color(0xFF2D0F2A)
    Column(
        Modifier.heightIn(min = 52.dp).widthIn(min = 56.dp).background(bg.copy(alpha = 0.75f), RoundedCornerShape(12.dp))
            .border(1.dp, ink.copy(alpha = 0.3f), RoundedCornerShape(12.dp)).clickable { onClick() }.padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        if (c.swara == null) Text("Silence", color = ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        else if (byHoles) {
            Text(holesLabel(c.fingering), color = ink, fontWeight = FontWeight.Bold, fontFamily = Baloo, fontSize = 20.sp)
            Text(noteName(c), color = ink, fontSize = 11.sp)
        } else {
            Text(noteName(c), color = ink, fontWeight = FontWeight.Bold, fontFamily = Baloo, fontSize = 15.sp, textAlign = TextAlign.Center)
            Text(if (c.fingering != null) holesLabel(c.fingering) + " trous" else "pas de doigté", color = ink, fontSize = 11.sp)
        }
    }
}

@Composable
private fun ChoicePicker(
    title: String,
    choices: List<Choice>,
    byHoles: Boolean, onByHoles: (Boolean) -> Unit,
    durIdx: Int, onDur: (Int) -> Unit,
    dotted: Boolean, onDotted: (Boolean) -> Unit,
    noteName: (Choice) -> String, holesLabel: (Fingering?) -> String,
    settings: com.noterush.data.AppSettings,
    saMidi: Int = 60,
    onPick: (Choice) -> Unit,
    onKeep: (() -> Unit)? = null,
    onDelete: (() -> Unit)?,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Durée")
                Seg(DURATIONS.map { it.first }, durIdx, onDur, Modifier.fillMaxWidth())
                Seg(listOf("Pointée"), if (dotted) 0 else -1, { onDotted(!dotted) }, Modifier.fillMaxWidth())
                Seg(listOf("Par note", "Par trous"), if (byHoles) 1 else 0, { onByHoles(it == 1) }, Modifier.fillMaxWidth())
                Text(if (byHoles) "Touchez le nombre de trous bouchés (↑ = souffle fort)" else "Touchez la note")
                (choices + Choice(null, 0, null)).chunked(4).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { c -> ChoiceChip(c, byHoles, noteName, holesLabel, settings, saMidi = saMidi) { onPick(c) } }
                    }
                }
            }
        },
        confirmButton = {
            if (onKeep != null) TextButton(onClick = onKeep) { Text("Garder la note, changer la durée") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Supprimer") }
                TextButton(onClick = onClose) { Text("Annuler") }
            }
        },
    )
}

/** Retrouve l'activité derrière un contexte (utile depuis une boîte de dialogue). */
private fun android.content.Context.findActivity(): android.app.Activity? {
    var c: android.content.Context? = this
    while (c is android.content.ContextWrapper) {
        if (c is android.app.Activity) return c
        c = c.baseContext
    }
    return null
}
