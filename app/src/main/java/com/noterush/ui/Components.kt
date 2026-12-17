package com.noterush.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.noterush.core.HoleState
import com.noterush.core.Octave
import com.noterush.core.Swara
import com.noterush.data.AppSettings

/**
 * Couleur d'une note. Par défaut, arc-en-ciel selon la hauteur : plus la note est grave, plus elle est
 * chaude (rouge, orange), plus elle est aiguë, plus elle va vers le bleu et le violet.
 * Si vous avez choisi la couleur de cette note dans le nuancier, c'est la vôtre (plus claire à l'aigu, plus foncée au grave).
 */
fun noteColor(swara: Swara, octave: Int, settings: AppSettings, saMidi: Int): Color =
    pitchColor(saMidi + swara.semitone + 12 * octave, settings)

/** Lettre de la note (0 = C … 6 = B) et dièse, pour chaque demi-ton. */
private val LETTER_OF = intArrayOf(0, 0, 1, 1, 2, 3, 3, 4, 4, 5, 5, 6)
private val IS_SHARP = booleanArrayOf(false, true, false, true, false, false, true, false, true, false, true, false)

/** Lettre (0 = C … 6 = B) d'une note MIDI : sert à choisir sa couleur. */
fun letterIndex(midi: Int) = LETTER_OF[Math.floorMod(midi, 12)]

/**
 * Couleur d'une note : arc-en-ciel fixe de C (rouge) à B (violet), quelle que soit la tonalité de l'instrument.
 * Un dièse prend la couleur entre sa note et la suivante. Plus clair vers l'aigu, plus foncé vers le grave.
 */
fun pitchColor(midi: Int, settings: AppSettings): Color {
    val pc = Math.floorMod(midi, 12)
    val l = LETTER_OF[pc]
    val colors = settings.noteColors.takeIf { it.size == 7 } ?: AppSettings.RAINBOW
    var base = Color(colors[l].toInt())
    if (IS_SHARP[pc]) base = lerp(base, Color(colors[(l + 1) % 7].toInt()), 0.5f)
    val oct = Math.floorDiv(midi, 12) - 1
    return when {
        oct >= 5 -> lerp(base, Color.White, (0.22f * (oct - 4)).coerceAtMost(0.45f))
        oct <= 3 -> lerp(base, Color.Black, (0.22f * (4 - oct)).coerceAtMost(0.45f))
        else -> base
    }
}

private fun lerp(a: Color, b: Color, t: Float) = Color(
    a.red + (b.red - a.red) * t,
    a.green + (b.green - a.green) * t,
    a.blue + (b.blue - a.blue) * t,
    1f,
)

/**
 * Schéma de doigté : l'embouchure à gauche, puis les trous de gauche à droite.
 * Rond plein = bouché, demi-rond = à moitié, rond vide = ouvert.
 * Si [onHoleClick] est fourni, toucher un trou change son état.
 */
@Composable
fun FingeringDiagram(
    holes: List<HoleState>,
    modifier: Modifier = Modifier,
    holeSize: Dp = 22.dp,
    color: Color = MaterialTheme.colorScheme.onSurface,
    onHoleClick: ((Int) -> Unit)? = null,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        // Embouchure
        Box(
            Modifier.size(holeSize * 0.6f).background(color.copy(alpha = 0.25f), CircleShape),
        )
        Spacer(Modifier.width(holeSize * 0.4f))
        holes.forEachIndexed { i, state ->
            val hc = holeColor(i)
            val m = Modifier.size(holeSize).let { if (onHoleClick != null) it.clickable { onHoleClick(i) } else it }
            Canvas(m) {
                val r = size.minDimension / 2 - 2f
                val c = Offset(size.width / 2, size.height / 2)
                when (state) {
                    HoleState.CLOSED -> {
                        drawCircle(hc, r, c)
                        drawCircle(color.copy(alpha = 0.55f), r, c, style = Stroke(1.5f))
                    }
                    HoleState.HALF -> {
                        drawCircle(hc, r - 1.5f, c, style = Stroke(3.5f))
                        drawArc(hc, 90f, 180f, true, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r))
                    }
                    HoleState.OPEN -> drawCircle(hc, r - 1.5f, c, style = Stroke(3.5f))
                }
            }
        }
    }
}

/**
 * Flûte dessinée (bambou, ligatures rouges, embouchure), comme sur la page d'accompagnement :
 * trou bouché = disque de couleur, trou ouvert = anneau de couleur, demi-trou = moitié colorée.
 */
@Composable
fun FluteDrawing(holes: List<HoleState>, modifier: Modifier = Modifier) {
    val tm = androidx.compose.ui.text.rememberTextMeasurer()
    Canvas(modifier.aspectRatio(720f / 112f)) {
        val k = size.width / 720f
        fun X(v: Float) = v * k
        val bamboo = androidx.compose.ui.graphics.Brush.verticalGradient(
            listOf(Color(0xFFF7DD92), Color(0xFFD99A35), Color(0xFF8A4F17)), startY = X(26f), endY = X(86f),
        )
        drawRoundRect(Color.Black.copy(alpha = 0.16f), Offset(X(6f), X(88f)), Size(X(704f), X(9f)), androidx.compose.ui.geometry.CornerRadius(X(4f)))
        drawRoundRect(bamboo, Offset(X(4f), X(26f)), Size(X(712f), X(60f)), androidx.compose.ui.geometry.CornerRadius(X(9f)))
        drawLine(Color(0xFF8A4F17).copy(alpha = 0.5f), Offset(X(236f), X(26f)), Offset(X(236f), X(86f)), X(3f))
        for (bx in listOf(18f, 160f, 266f, 690f)) {
            drawRect(Color(0xFFD8341C), Offset(X(bx), X(25f)), Size(X(16f), X(62f)))
            drawLine(Color(0xFF8F1C0C), Offset(X(bx + 5.5f), X(25f)), Offset(X(bx + 5.5f), X(87f)), X(1.5f))
            drawLine(Color(0xFF8F1C0C), Offset(X(bx + 10.5f), X(25f)), Offset(X(bx + 10.5f), X(87f)), X(1.5f))
        }
        drawOval(Color(0xFF2D0F2A), Offset(X(83f), X(42f)), Size(X(30f), X(24f)))
        val n = holes.size
        val xs = if (n == 7) listOf(322f, 372f, 422f, 486f, 536f, 586f, 650f)
        else List(n) { i -> 322f + i * 328f / maxOf(1, n - 1) }
        holes.forEachIndexed { i, st ->
            val c = Offset(X(xs[i]), X(54f))
            val hc = holeColor(i)
            drawCircle(Color(0xFF2D0F2A), X(15f), c)
            when (st) {
                HoleState.CLOSED -> {
                    drawCircle(hc, X(20f), c)
                    drawCircle(Color(0xFFFFF3D6), X(20f), c, style = Stroke(X(3f)))
                }
                HoleState.HALF -> {
                    drawCircle(hc, X(15f), c, style = Stroke(X(4f)))
                    drawArc(hc, 90f, 180f, true, Offset(c.x - X(20f), c.y - X(20f)), Size(X(40f), X(40f)))
                }
                HoleState.OPEN -> drawCircle(hc, X(15f), c, style = Stroke(X(4f)))
            }
            val tc = if (st == HoleState.CLOSED) HoleRainbowText[i % HoleRainbowText.size] else Color(0xFFFFF3D6)
            val layout = tm.measure("${i + 1}", androidx.compose.ui.text.TextStyle(color = tc, fontSize = (X(19f) / density).sp, fontFamily = Baloo, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
            drawText(layout, topLeft = Offset(c.x - layout.size.width / 2f, c.y - layout.size.height / 2f))
        }
    }
}

/** Boutons segmentés (comme « Normal / Lent » sur la page d'accompagnement). */
@Composable
fun Seg(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val bc = LocalNoteRush.current
    Row(
        modifier.background(bc.track, androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { i, label ->
            Box(
                Modifier.weight(1f).heightIn(min = 40.dp)
                    .background(if (i == selected) bc.selected else Color.Transparent, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                    .clickable { onSelect(i) }.padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (i == selected) Color(0xFF2D0F2A) else bc.ink,
                    style = MaterialTheme.typography.labelLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

@Composable
fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        OutlinedButton(onClick = onMinus, Modifier.padding(horizontal = 4.dp)) { Text("−") }
        Text(value, Modifier.width(72.dp), style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        OutlinedButton(onClick = onPlus, Modifier.padding(horizontal = 4.dp)) { Text("+") }
    }
}

fun HoleState.next() = when (this) {
    HoleState.OPEN -> HoleState.CLOSED
    HoleState.CLOSED -> HoleState.HALF
    HoleState.HALF -> HoleState.OPEN
}
