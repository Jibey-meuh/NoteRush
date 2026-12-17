package com.noterush.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noterush.core.Breath
import com.noterush.core.Fingering
import com.noterush.core.HoleByHole
import com.noterush.core.HoleState
import com.noterush.core.Octave
import com.noterush.core.NoteMatcher
import com.noterush.core.NoteNames
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class GuidePhase { INTRO, WAIT, RECORD, SAVED }

/** Une note doit rester stable (à ± cette valeur, en cents) pour être reconnue. */
private const val STABLE_CENTS = 35.0
/** Temps pendant lequel la note doit rester stable avant que l'enregistrement démarre. */
private const val GUIDE_STEADY_MS = 700L
/** Durée de l'enregistrement de chaque trou, en secondes. */
private const val GUIDE_RECORD_SECONDS = 4

/** Une mesure : les trous, le souffle, la fréquence entendue et l'écart (demi-tons depuis Sa) attendu pour ce doigté. */
private data class Heard(val holes: List<HoleState>, val breath: Breath, val hz: Double, val rel: Int?)

/**
 * Enregistrement « trou par trou » : tous les trous bouchés, puis on ouvre un trou de plus à chaque étape.
 * Au début, on demande s'il faut aussi enregistrer les notes aiguës (même doigté, souffle plus fort).
 * Pour chaque doigté, l'app attend une note stable, reconnaît laquelle c'est, l'enregistre 4 s,
 * puis met à jour (ou ajoute) ce doigté dans « Ma flûte ». À la fin, elle propose tonalité et réglage fin.
 */
@Composable
fun GuidedRecordingDialog(vm: AppViewModel, onClose: () -> Unit) {
    val flute by vm.flute.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val bc = LocalNoteRush.current

    var withHigh by remember { mutableStateOf(false) }
    val steps = remember(flute.holeCount, withHigh) {
        HoleByHole.steps(flute.holeCount).flatMap { h -> if (withHigh) listOf(h to Breath.NORMAL, h to Breath.STRONG) else listOf(h to Breath.NORMAL) }
    }
    var step by remember { mutableIntStateOf(0) }
    var phase by remember { mutableStateOf(GuidePhase.INTRO) }
    var message by remember { mutableStateOf<String?>(null) }
    var secondsLeft by remember { mutableIntStateOf(GUIDE_RECORD_SECONDS) }
    var steady by remember { mutableStateOf(0f) }
    var current by remember { mutableStateOf<Fingering?>(null) }
    val results = remember { mutableStateListOf<String>() }
    val heard = remember { mutableStateListOf<Heard>() }
    /** Écart retenu pour la note normale de chaque doigté (sert à placer la note aiguë une octave au-dessus). */
    val normalRel = remember { androidx.compose.runtime.mutableStateMapOf<List<HoleState>, Int>() }

    val total = steps.size
    val finished = phase != GuidePhase.INTRO && step >= total
    val holes = steps.getOrNull(step)?.first
    val breath = steps.getOrNull(step)?.second ?: Breath.NORMAL

    fun noteLabel(f: Fingering) = NoteNames.display(f.swara, f.octave, flute.saMidi, settings.naming) +
        " (${if (f.centsOffset >= 0) "+" else ""}${f.centsOffset} cents)"

    fun fallback(h: List<HoleState>, b: Breath): Int? = if (b == Breath.STRONG) normalRel[h]?.plus(12) else null

    fun stepTitle(i: Int): String {
        val (h, b) = steps[i]
        val open = h.count { it == HoleState.OPEN }
        val base = when (open) {
            0 -> "Tous les trous bouchés"
            flute.holeCount -> "Tous les trous ouverts"
            else -> "Ouvrez le trou ${flute.holeCount - open + 1} (${open} trou${if (open > 1) "s" else ""} ouvert${if (open > 1) "s" else ""} en bas)"
        }
        return if (b == Breath.STRONG) "$base · note aiguë" else base
    }

    DisposableEffect(Unit) {
        vm.startListening()
        onDispose { vm.stopListening() }
    }

    // 1) On attend une note stable, on la reconnaît, puis on l'enregistre 4 s.
    LaunchedEffect(step, phase) {
        if (phase != GuidePhase.WAIT || holes == null) return@LaunchedEffect
        steady = 0f
        var since = 0L
        var ref = 0.0
        val readings = ArrayList<Double>()
        vm.live.first { st ->
            val hz = st.hz
            val now = System.currentTimeMillis()
            if (hz != null && since != 0L && abs(NoteMatcher.centsBetween(hz, ref)) <= STABLE_CENTS) {
                readings.add(hz)
            } else if (hz != null) {
                since = now; ref = hz; readings.clear(); readings.add(hz)
            } else {
                since = 0L; readings.clear()
            }
            steady = if (since == 0L) 0f else ((now - since).toFloat() / GUIDE_STEADY_MS).coerceAtMost(1f)
            since != 0L && now - since >= GUIDE_STEADY_MS
        }
        val hz = readings.sorted()[readings.size / 2]
        val fb = fallback(holes, breath)
        val measured = HoleByHole.measure(vm.flute.value, hz, holes, breath, fb)
        val rel = HoleByHole.expectedRel(vm.flute.value, holes, breath) ?: fb
        heard.removeAll { it.holes == holes && it.breath == breath }
        heard.add(Heard(holes, breath, hz, rel))
        if (breath == Breath.NORMAL) normalRel[holes] = rel ?: measured.semitonesFromSa
        current = measured
        message = null
        phase = GuidePhase.RECORD
        vm.recordSample(measured, GUIDE_RECORD_SECONDS.toDouble()) { err ->
            if (err == null) {
                val (updated, added) = HoleByHole.applyTo(vm.flute.value, measured)
                vm.updateFlute(updated)
                results.add("${stepTitle(step)} → ${noteLabel(measured)} · ${if (added) "ajouté" else "mis à jour"}")
                phase = GuidePhase.SAVED
            } else {
                message = err; phase = GuidePhase.WAIT
            }
        }
    }

    // 2) Compte à rebours pendant l'enregistrement.
    LaunchedEffect(phase) {
        if (phase == GuidePhase.RECORD) {
            secondsLeft = GUIDE_RECORD_SECONDS
            while (secondsLeft > 0 && phase == GuidePhase.RECORD) { delay(1000); secondsLeft-- }
        }
    }

    // 3) Trou enregistré : on passe au suivant.
    LaunchedEffect(phase, step) {
        if (phase == GuidePhase.SAVED) { delay(1800); step++; current = null; phase = GuidePhase.WAIT }
    }

    Dialog(
        onDismissRequest = { if (phase != GuidePhase.RECORD) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Box(Modifier.fillMaxSize().background(bc.bg)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "Enregistrer ma flûte trou par trou",
                    style = TextStyle(fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = bc.ink),
                    textAlign = TextAlign.Center,
                )
                if (phase == GuidePhase.INTRO) {
                    Text(
                        "Voulez-vous aussi enregistrer les notes aiguës ?\nPour chaque doigté, vous jouerez d'abord la note normale, " +
                            "puis la même en soufflant plus fort. Les notes aiguës s'ajoutent aux sons possibles de votre flûte.",
                        color = bc.ink, textAlign = TextAlign.Center, style = TextStyle(fontFamily = Mukta, fontSize = 17.sp),
                    )
                    Button(
                        onClick = { withHigh = true; step = 0; phase = GuidePhase.WAIT },
                        colors = ButtonDefaults.buttonColors(containerColor = bc.hot, contentColor = Color.White),
                    ) { Text("Oui, avec les notes aiguës") }
                    OutlinedButton(onClick = { withHigh = false; step = 0; phase = GuidePhase.WAIT }) {
                        Text("Non, souffle normal seulement")
                    }
                    TextButton(onClick = onClose) { Text("Annuler", color = bc.ink) }
                    return@Column
                }
                LinearProgressIndicator(
                    progress = { if (total == 0) 1f else step.coerceAtMost(total).toFloat() / total },
                    modifier = Modifier.fillMaxWidth(),
                    color = bc.hot, trackColor = bc.track,
                )
                Text(
                    if (finished) "Terminé" else "Étape ${step + 1} sur $total",
                    color = bc.ink, style = TextStyle(fontFamily = Mukta, fontSize = 15.sp),
                )

                if (finished || holes == null) {
                    TuningProposal(vm, heard.toList())
                    Text(
                        "Bravo ! Vos doigtés de « Ma flûte » ont été mis à jour avec les notes mesurées, " +
                            "et chaque son est gardé pour l'accompagnement « Mes enregistrements ».",
                        color = bc.ink, textAlign = TextAlign.Center,
                        style = TextStyle(fontFamily = Mukta, fontSize = 17.sp),
                    )
                } else {
                    Text(
                        stepTitle(step),
                        color = bc.num, textAlign = TextAlign.Center,
                        style = TextStyle(fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 20.sp),
                    )
                    FluteDrawing(holes, Modifier.fillMaxWidth())
                    FingeringDiagram(holes, onHoleClick = null)

                    when (phase) {
                        GuidePhase.WAIT, GuidePhase.INTRO -> {
                            Text(
                                (if (breath == Breath.STRONG) "Même doigté, mais soufflez PLUS FORT pour obtenir la note aiguë. "
                                else "Bouchez les trous comme sur le dessin et jouez, souffle normal. ") +
                                    "Dès que la note est stable, tenez-la : l'enregistrement de 4 secondes démarre tout seul.",
                                color = bc.ink, textAlign = TextAlign.Center,
                                style = TextStyle(fontFamily = Mukta, fontSize = 15.sp),
                            )
                            LinearProgressIndicator(
                                progress = { steady }, modifier = Modifier.fillMaxWidth(),
                                color = holeColor(3), trackColor = bc.track,
                            )
                            Text(
                                live.hz?.let { hz -> "Entendu : " + noteLabel(HoleByHole.measure(flute, hz, holes, breath, fallback(holes, breath))) + " · tenez-la…" }
                                    ?: "J'écoute…",
                                color = bc.num, style = TextStyle(fontFamily = Mukta, fontWeight = FontWeight.Bold, fontSize = 16.sp),
                            )
                        }
                        GuidePhase.RECORD -> {
                            current?.let {
                                Text(
                                    NoteNames.display(it.swara, it.octave, flute.saMidi, settings.naming),
                                    style = TextStyle(fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 40.sp, color = bc.ink),
                                )
                            }
                            Text(
                                "● Enregistrement… tenez la note encore $secondsLeft s",
                                color = bc.hot, textAlign = TextAlign.Center,
                                style = TextStyle(fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 20.sp),
                            )
                        }
                        GuidePhase.SAVED -> Text(
                            "Enregistré ✓ " + (current?.let { noteLabel(it) } ?: ""),
                            color = holeColor(3), textAlign = TextAlign.Center,
                            style = TextStyle(fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 20.sp),
                        )
                    }
                    message?.let { Text(it, color = bc.hot, textAlign = TextAlign.Center) }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = phase == GuidePhase.WAIT && step > 0,
                            onClick = { step--; message = null },
                        ) { Text("‹ Précédent") }
                        OutlinedButton(
                            enabled = phase == GuidePhase.WAIT,
                            onClick = { step++; message = null },
                        ) { Text(if (breath == Breath.NORMAL && withHigh) "Passer ›" else "Passer ›") }
                    }
                }

                if (results.isNotEmpty()) {
                    Text("Ma flûte, au fur et à mesure :", color = bc.ink,
                        style = TextStyle(fontFamily = Mukta, fontWeight = FontWeight.Bold, fontSize = 15.sp))
                    results.forEach { Text("✓ $it", color = bc.ink, style = TextStyle(fontFamily = Mukta, fontSize = 14.sp)) }
                }
                if (finished) {
                    Button(
                        onClick = onClose,
                        colors = ButtonDefaults.buttonColors(containerColor = bc.hot, contentColor = Color.White),
                    ) { Text("Fermer") }
                } else {
                    TextButton(enabled = phase != GuidePhase.RECORD, onClick = onClose) { Text("Arrêter", color = bc.ink) }
                }
            }
        }
    }
}

/**
 * Fin du « trou par trou » : propose la tonalité et le réglage fin calculés d'après les notes entendues,
 * modifiables avant d'appliquer. Appliquer renomme et réajuste les doigtés mesurés en conséquence.
 */
@Composable
private fun TuningProposal(vm: AppViewModel, heard: List<Heard>) {
    val flute by vm.flute.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val bc = LocalNoteRush.current
    if (heard.isEmpty()) return
    val initial = remember(heard.size) {
        HoleByHole.suggestTuning(flute, heard.map { it.hz to (it.rel ?: HoleByHole.measure(flute, it.hz, it.holes, it.breath).semitonesFromSa) })
    }
    var midi by remember(initial) { mutableIntStateOf(initial.first) }
    var cents by remember(initial) { mutableIntStateOf(initial.second) }
    var applied by remember { mutableStateOf(false) }
    val changed = initial.first != flute.saMidi || abs(initial.second - flute.saCents) >= 5

    Column(
        Modifier.fillMaxWidth().background(bc.cell, androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Tonalité et réglage fin", style = TextStyle(fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 19.sp, color = bc.ink))
        Text(
            "D'après les notes entendues : " + NoteNames.western(initial.first, settings.naming) +
                ", réglage fin ${if (initial.second >= 0) "+" else ""}${initial.second} cents." +
                "\nActuellement : " + NoteNames.western(flute.saMidi, settings.naming) +
                ", ${if (flute.saCents >= 0) "+" else ""}${flute.saCents} cents." +
                if (!changed) "\nVotre réglage correspond déjà à ce qui a été entendu." else "",
            color = if (changed) bc.hot else bc.ink, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { midi--; applied = false }) { Text("−") }
            Text("Tonalité : " + NoteNames.western(midi, settings.naming), color = bc.ink, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { midi++; applied = false }) { Text("+") }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { cents = (cents - 1).coerceAtLeast(-50); applied = false }) { Text("−") }
            Text("Réglage fin : ${if (cents >= 0) "+" else ""}$cents cents", color = bc.ink, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { cents = (cents + 1).coerceAtMost(50); applied = false }) { Text("+") }
        }
        if (applied) Text("Appliqué ✓", color = holeColor(3), fontWeight = FontWeight.Bold)
        else Button(
            onClick = {
                var fl = vm.flute.value.copy(saMidi = midi, saCents = cents)
                for (h in heard) fl = HoleByHole.applyTo(fl, HoleByHole.measure(fl, h.hz, h.holes, h.breath, h.rel)).first
                vm.updateFlute(fl)
                applied = true
            },
            colors = ButtonDefaults.buttonColors(containerColor = bc.hot, contentColor = Color.White),
        ) { Text("Appliquer à ma flûte") }
    }
}
