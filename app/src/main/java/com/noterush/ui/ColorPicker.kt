package com.noterush.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp

/** Nuancier : 12 teintes × 4 nuances + gris, et des curseurs pour une couleur sur mesure. */
private val SWATCHES: List<Color> = buildList {
    for (light in listOf(0.30f, 0.45f, 0.60f, 0.75f)) {
        for (h in 0 until 12) add(Color.hsl(h * 30f, 0.85f, light))
    }
    listOf(0xFFFFFFFF, 0xFFBDBDBD, 0xFF757575, 0xFF6D4C41, 0xFF8D6E63, 0xFFFFD54F).forEach { add(Color(it)) }
}

@Composable
fun ColorPickerDialog(title: String, initial: Long, onPick: (Long) -> Unit, onClose: () -> Unit) {
    var selected by remember { mutableStateOf(Color(initial.toInt())) }
    var hue by remember { mutableFloatStateOf(0f) }
    var light by remember { mutableFloatStateOf(0.5f) }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth().height(36.dp).background(selected, RoundedCornerShape(8.dp)))
                SWATCHES.chunked(6).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { c ->
                            Box(
                                Modifier.size(34.dp).background(c, CircleShape)
                                    .border(if (c == selected) 3.dp else 1.dp, if (c == selected) Color.White else Color.Gray, CircleShape)
                                    .clickable { selected = c },
                            )
                        }
                    }
                }
                Text("Sur mesure", style = MaterialTheme.typography.titleSmall)
                Text("Teinte", style = MaterialTheme.typography.bodySmall)
                Slider(value = hue, onValueChange = { hue = it; selected = Color.hsl(hue, 0.85f, light) }, valueRange = 0f..359f)
                Text("Clarté", style = MaterialTheme.typography.bodySmall)
                Slider(value = light, onValueChange = { light = it; selected = Color.hsl(hue, 0.85f, light) }, valueRange = 0.15f..0.9f)
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(selected.toArgb().toLong() and 0xFFFFFFFFL); onClose() }) { Text("Choisir") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Annuler") } },
    )
}
