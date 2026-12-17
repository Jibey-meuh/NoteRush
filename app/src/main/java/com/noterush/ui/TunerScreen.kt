package com.noterush.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noterush.core.NoteMatcher
import com.noterush.core.NoteNames
import com.noterush.core.Octave
import com.noterush.core.Swara
import kotlin.math.abs
import kotlin.math.roundToInt

/** Accordeur : montre la note jouée, son doigté et si elle est juste. */
@Composable
fun TunerScreen(vm: AppViewModel) {
    val live by vm.live.collectAsStateWithLifecycle()
    val flute by vm.flute.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Accordeur", style = MaterialTheme.typography.headlineSmall)
        Button(onClick = { if (live.listening) vm.stopListening() else vm.startListening() }) {
            Text(if (live.listening) "Arrêter l'écoute" else "Écouter ma flûte")
        }
        live.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        val m = live.match
        val hz = live.hz
        if (m != null) {
            val f = m.fingering
            val color = noteColor(f.swara, f.octave, settings, flute.saMidi)
            Text(
                NoteNames.display(f.swara, f.octave, flute.saMidi, settings.naming),
                fontSize = 64.sp, fontWeight = FontWeight.Bold, color = color,
            )
            Text("${Octave.label(f.octave)} · ${f.breath.label}")
            CentsBar(m.cents)
            Text(
                when {
                    abs(m.cents) <= 8 -> "Juste ✓"
                    m.cents > 0 -> "Un peu haut (+${m.cents} cents)"
                    else -> "Un peu bas (${m.cents} cents)"
                },
            )
            FingeringDiagram(f.holes, holeSize = 34.dp, color = color)
        } else if (hz != null) {
            // Note hors des doigtés configurés : on affiche la note "théorique"
            val (st, cents) = NoteMatcher.semitonesFromSa(hz, flute)
            val swara = Swara.fromSemitone(st)
            val oct = Math.floorDiv(st, 12)
            Text(NoteNames.display(swara, oct, flute.saMidi, settings.naming), fontSize = 48.sp)
            Text("Pas de doigté configuré pour cette note (${if (cents >= 0) "+" else ""}$cents cents)")
        } else if (live.listening) {
            Text("Jouez une note…", fontSize = 24.sp)
        }
        hz?.let { Text("${it.roundToInt()} Hz", style = MaterialTheme.typography.bodySmall) }
        Spacer(Modifier.height(8.dp))
        Text(
            "Note de base de votre flûte : ${NoteNames.tonic(flute.saMidi, settings.naming)} " +
                "(${flute.saHz.roundToInt()} Hz)",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun CentsBar(cents: Int) {
    Canvas(Modifier.fillMaxWidth().height(36.dp)) {
        val mid = size.width / 2
        drawLine(Color.Gray, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 4f)
        drawLine(Color(0xFF43A047), Offset(mid, 0f), Offset(mid, size.height), 6f)
        val x = mid + (cents.coerceIn(-50, 50) / 50f) * mid
        val c = if (abs(cents) <= 8) Color(0xFF43A047) else Color(0xFFFB8C00)
        drawCircle(c, size.height / 2.5f, Offset(x, size.height / 2))
    }
}
