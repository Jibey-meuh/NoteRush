package com.noterush.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Choisir, créer, renommer ou supprimer un profil (flûte, partitions, progression et sons propres à chacun). */
@Composable
fun ProfilesDialog(vm: AppViewModel, onClose: () -> Unit) {
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val active by vm.activeProfile.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var copyFlute by remember { mutableStateOf(true) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<String?>(null) }

    val del = deleting
    if (del != null) {
        val name = profiles.firstOrNull { it.id == del }?.name ?: ""
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Supprimer « $name » ?") },
            text = { Text("Sa flûte, ses partitions, sa progression et ses sons enregistrés seront effacés. C'est définitif.") },
            confirmButton = { TextButton(onClick = { vm.deleteProfile(del); deleting = null }) { Text("Supprimer") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Annuler") } },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Profils") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Chaque profil a sa propre flûte, ses partitions, sa progression et ses sons. Les réglages sont communs.",
                    fontSize = 13.sp)
                profiles.forEach { p ->
                    if (renaming == p.id) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(renameText, { renameText = it }, singleLine = true, modifier = Modifier.weight(1f))
                            TextButton(onClick = { vm.renameProfile(p.id, renameText); renaming = null }) { Text("OK") }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text((if (p.id == active) "✓ " else "    ") + p.name,
                                fontWeight = if (p.id == active) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 17.sp, modifier = Modifier.weight(1f))
                            if (p.id != active) TextButton(onClick = { vm.switchProfile(p.id); onClose() }) { Text("Choisir") }
                            TextButton(onClick = { renaming = p.id; renameText = p.name }) { Text("✏️") }
                            if (p.id != active && profiles.size > 1) TextButton(onClick = { deleting = p.id }) { Text("🗑") }
                        }
                    }
                }
                if (adding) {
                    OutlinedTextField(newName, { newName = it }, label = { Text("Nom du profil") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(copyFlute, { copyFlute = it })
                        Text("Copier ma flûte actuelle", fontSize = 14.sp)
                    }
                    TextButton(onClick = { vm.addProfile(newName, copyFlute); adding = false; newName = ""; onClose() }) {
                        Text("Créer et utiliser ce profil")
                    }
                } else {
                    TextButton(onClick = { adding = true }) { Text("➕ Nouveau profil") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Fermer") } },
    )
}
