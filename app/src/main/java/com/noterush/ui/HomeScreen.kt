package com.noterush.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noterush.core.Progress
import java.time.LocalDate

@Composable
private fun Card(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val bc = LocalNoteRush.current
    Column(
        Modifier.fillMaxWidth().background(bc.paper, RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        title?.let { Text(it, fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 19.sp, color = bc.ink) }
        content()
    }
}

@Composable
private fun Bar(fraction: Float, color: Color, height: Int = 14) {
    val bc = LocalNoteRush.current
    Box(Modifier.fillMaxWidth().height(height.dp).background(bc.track, RoundedCornerShape(8.dp))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(height.dp).background(color, RoundedCornerShape(8.dp)))
    }
}

/**
 * Écran d'accueil « Ma progression » : niveau, série de jours, objectif du jour, défi du jour,
 * chemin parcouru depuis les débuts, records par morceau et succès à débloquer.
 */
@Composable
fun HomeScreen(vm: AppViewModel, onPlay: (Int) -> Unit) {
    val progress by vm.progress.collectAsStateWithLifecycle()
    val scores by vm.scores.collectAsStateWithLifecycle()
    val bc = LocalNoteRush.current
    val today = remember { LocalDate.now() }
    var showAllBadges by remember { mutableStateOf(false) }
    var ideas by remember { mutableStateOf(false) }
    if (ideas) DiscoverDialog(vm, 0, onPlay = { i -> ideas = false; onPlay(i) }, onClose = { ideas = false })
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val activeId by vm.activeProfile.collectAsStateWithLifecycle()
    var showProfiles by remember { mutableStateOf(false) }
    if (showProfiles) ProfilesDialog(vm, onClose = { showProfiles = false })

    val xp = Progress.xp(progress)
    val level = Progress.level(xp)
    val lvFrom = Progress.xpFor(level)
    val lvTo = Progress.xpFor(level + 1)
    val streak = Progress.streak(progress, today)
    val todayMin = Progress.minutesOn(progress, today)
    val goal = progress.dailyGoalMinutes
    val challenge = Progress.dailyChallenge(progress, scores.map { it.title }, today)
    val settings by vm.settings.collectAsStateWithLifecycle()
    val flute by vm.flute.collectAsStateWithLifecycle()
    val instKey = if (settings.voiceSelected) "voice" else Progress.fluteKey(flute.uid)
    // Succès de l'instrument choisi, puis les succès globaux
    val achievements = Progress.achievements(progress, today, instKey) + Progress.globalAchievements(progress, today)
    val unlocked = achievements.count { it.unlocked }
    val startNow = Progress.startVsNow(progress)
    val bests = Progress.bestByTitle(progress)
    val mastered = Progress.masteredTitles(progress)

    Column(
        Modifier.fillMaxSize().background(bc.bg).verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Ma progression", fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 30.sp, color = bc.ink,
                modifier = Modifier.weight(1f))
            androidx.compose.material3.OutlinedButton(onClick = { showProfiles = true }) {
                Text("👤 " + (profiles.firstOrNull { it.id == activeId }?.name ?: "Moi") + " ▾", color = bc.ink)
            }
        }
        Text(Progress.encouragement(progress, today), fontSize = 16.sp, color = bc.ink)

        // Niveau
        Card {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Niveau $level", fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 30.sp, color = bc.num)
                Text(Progress.levelTitle(level), fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = bc.ink,
                    modifier = Modifier.padding(bottom = 4.dp))
            }
            Bar((xp - lvFrom).toFloat() / (lvTo - lvFrom).coerceAtLeast(1), bc.hot)
            Text("$xp points d'expérience · encore ${lvTo - xp} pour le niveau ${level + 1}", fontSize = 13.sp, color = bc.ink)
        }

        // Série + objectif du jour
        Card {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("🔥 $streak jour${if (streak > 1) "s" else ""}", fontFamily = Baloo, fontWeight = FontWeight.Bold, fontSize = 22.sp, color = bc.ink)
                    Text("d'affilée · record ${Progress.bestStreak(progress)}", fontSize = 13.sp, color = bc.ink)
                }
                Column(Modifier.weight(1.3f)) {
                    Text("Aujourd'hui : $todayMin / $goal min", fontWeight = FontWeight.Bold, color = bc.ink)
                    Bar(todayMin.toFloat() / goal, if (todayMin >= goal) Color(0xFF2E7D32) else bc.hot, 12)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Objectif", fontSize = 13.sp, color = bc.ink, modifier = Modifier.weight(1f))
                        Seg(listOf("−", "+"), -1, { vm.setDailyGoal(goal + if (it == 0) -5 else 5) }, Modifier.width(96.dp))
                    }
                }
            }
        }

        // Défi du jour
        challenge?.let { ch ->
            Card("Défi du jour ${if (ch.done) "✅" else "🎯"}") {
                Text(ch.text, color = bc.ink)
                if (ch.done) Text("Réussi ! Reviens demain pour un nouveau défi.", color = Color(0xFF2E7D32), fontWeight = FontWeight.Bold)
                else {
                    val idx = scores.indexOfFirst { it.title == ch.scoreTitle }
                    if (idx >= 0) Button(
                        onClick = { onPlay(idx) },
                        colors = ButtonDefaults.buttonColors(containerColor = bc.hot, contentColor = Color.White),
                    ) { Text("Relever le défi") }
                }
            }
        }

        // Chemin parcouru
        Card("Le chemin parcouru") {
            if (progress.sessions.isEmpty()) {
                Text("Ton histoire commence à ta première partition. Chaque séance s'affichera ici.", color = bc.ink)
            } else {
                val first = progress.sessions.first().date
                Text("Depuis le ${LocalDate.parse(first).let { "%d/%02d/%d".format(it.dayOfMonth, it.monthValue, it.year) }} : " +
                    "${progress.sessions.size} séances, ${Progress.totalMinutes(progress)} min de pratique, " +
                    "${bests.size} morceau${if (bests.size > 1) "x" else ""} joué${if (bests.size > 1) "s" else ""}, ${mastered.size} maîtrisé${if (mastered.size > 1) "s" else ""}.",
                    color = bc.ink)
                startNow?.let { (a, b) ->
                    Text("Précision à tes débuts : $a %  →  maintenant : $b %", fontWeight = FontWeight.Bold,
                        color = if (b >= a) Color(0xFF2E7D32) else bc.ink)
                }
                // 14 derniers jours : minutes (barres) et précision (points)
                val days = Progress.lastDays(progress, today)
                val maxMin = (days.maxOf { it.minutes }).coerceAtLeast(goal)
                Canvas(Modifier.fillMaxWidth().height(90.dp)) {
                    val w = size.width / days.size
                    val goalY = size.height * (1 - goal.toFloat() / maxMin)
                    drawLine(bc.line, Offset(0f, goalY), Offset(size.width, goalY), 2f)
                    days.forEachIndexed { i, d ->
                        val h = size.height * d.minutes / maxMin
                        drawRoundRect(if (d.minutes >= goal) Color(0xFF43A047) else bc.hot.copy(alpha = 0.75f),
                            Offset(i * w + w * 0.18f, size.height - h), Size(w * 0.64f, h), CornerRadius(4f))
                        d.accuracy?.let { acc -> drawCircle(bc.ink, 4f, Offset(i * w + w / 2, size.height * (1 - acc / 100f))) }
                    }
                }
                Text("14 derniers jours : barres = minutes (vert = objectif atteint), points = précision.", fontSize = 12.sp, color = bc.ink)
            }
        }

        // Records
        if (bests.isNotEmpty()) Card("Mes records") {
            bests.take(8).forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Progress.instrumentIcon(s.instrument) + " " + (if (s.title in mastered) "🎓 " else "") + s.title, color = bc.ink, modifier = Modifier.weight(1f), maxLines = 1)
                    Text("${s.points} pts · ${Progress.accuracy(s)} %", fontWeight = FontWeight.Bold, color = bc.num)
                }
            }
            Text("🎓 = maîtrisé : joué jusqu'au bout avec 80 % de justesse et de rythme.", fontSize = 12.sp, color = bc.ink)
        }

        // Succès
        Card("Succès · ${if (settings.voiceSelected) "🎤 ma voix" else "🪈 " + flute.name} : $unlocked / ${achievements.size}") {
            val shown = if (showAllBadges) achievements else achievements.sortedBy { !it.unlocked }.take(6)
            shown.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { a ->
                        Column(
                            Modifier.weight(1f).background(if (a.unlocked) bc.cell else bc.track.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                .padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(if (a.unlocked) a.icon else "🔒", fontSize = 24.sp)
                            Text(a.title, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = bc.ink, textAlign = TextAlign.Center, maxLines = 2)
                            Text(a.description, fontSize = 10.sp, color = bc.ink.copy(alpha = 0.8f), textAlign = TextAlign.Center, maxLines = 3)
                        }
                    }
                    repeat(3 - row.size) { Box(Modifier.weight(1f)) }
                }
            }
            Seg(listOf(if (showAllBadges) "Voir moins" else "Voir tous les succès"), -1, { showAllBadges = !showAllBadges }, Modifier.fillMaxWidth())
        }

        // Prochain pas
        Card("Et maintenant ?") {
            Text("Découvre des airs faciles et des gammes adaptés aux notes de ta flûte.", color = bc.ink)
            Button(onClick = { ideas = true }, colors = ButtonDefaults.buttonColors(containerColor = bc.hot, contentColor = Color.White)) {
                Text("✨ Idées pour ma flûte")
            }
        }
    }
}
