package com.noterush.core

import kotlinx.serialization.Serializable
import java.time.LocalDate
import kotlin.math.sqrt

/** Une séance de jeu sur une partition. [date] au format AAAA-MM-JJ. */
@Serializable
data class PlaySession(
    val date: String,
    val title: String,
    val points: Int,
    val pitch: Int,
    val rhythm: Int,
    val notesOk: Int,
    val notes: Int,
    val perfect: Int,
    val maxCombo: Int,
    val seconds: Int,
    val finished: Boolean,
    /** Instrument utilisé : « flute » ou « voice ». */
    val instrument: String = "flute",
)

/** Tout l'historique de progression, gardé sur le téléphone. */
@Serializable
data class ProgressData(
    val sessions: List<PlaySession> = emptyList(),
    val dailyGoalMinutes: Int = 10,
)

/** Un succès à débloquer. */
data class Achievement(val id: String, val icon: String, val title: String, val description: String, val unlocked: Boolean)

/** Le défi du jour : un morceau et un objectif. */
data class DailyChallenge(val scoreTitle: String, val text: String, val done: Boolean)

/** Une colonne du graphique « chemin parcouru ». */
data class DayBar(val date: LocalDate, val minutes: Int, val accuracy: Int?)

object Progress {
    private val levelTitles = listOf(
        "Premier souffle", "Apprenti du bambou", "Souffle régulier", "Petit flûtiste", "Flûtiste",
        "Flûtiste confirmé", "Mélodiste", "Virtuose en herbe", "Maître du bambou", "Guru de la bansuri",
    )

    /** Expérience : les points des morceaux + 5 par minute de pratique. */
    fun xp(d: ProgressData): Int = d.sessions.sumOf { it.points / 10 + it.seconds / 12 }

    /** Niveau 1, 2, 3… : il faut 50·n² points d'expérience pour atteindre le niveau n+1. */
    fun level(xp: Int): Int = (sqrt(xp / 50.0)).toInt() + 1
    fun xpFor(level: Int): Int = 50 * (level - 1) * (level - 1)
    fun levelTitle(level: Int) = levelTitles[(level - 1).coerceIn(0, levelTitles.size - 1)]

    fun minutesOn(d: ProgressData, day: LocalDate) = d.sessions.filter { it.date == day.toString() }.sumOf { it.seconds } / 60
    fun totalMinutes(d: ProgressData) = d.sessions.sumOf { it.seconds } / 60

    /** Jours d'affilée avec au moins une séance (jusqu'à aujourd'hui, ou hier si on n'a pas encore joué aujourd'hui). */
    fun streak(d: ProgressData, today: LocalDate): Int {
        val days = d.sessions.map { it.date }.toSet()
        var day = if (today.toString() in days) today else today.minusDays(1)
        var n = 0
        while (day.toString() in days) { n++; day = day.minusDays(1) }
        return n
    }

    fun bestStreak(d: ProgressData): Int {
        val days = d.sessions.map { LocalDate.parse(it.date) }.toSortedSet()
        var best = 0; var cur = 0; var prev: LocalDate? = null
        for (x in days) { cur = if (prev != null && prev.plusDays(1) == x) cur + 1 else 1; best = maxOf(best, cur); prev = x }
        return best
    }

    /** Précision d'une séance : moyenne justesse/rythme, pondérée par la part de notes réussies. */
    fun accuracy(s: PlaySession) = if (s.notes == 0) 0 else ((s.pitch + s.rhythm) / 2.0 * s.notesOk / s.notes).toInt()

    /** Un morceau est « maîtrisé » quand on l'a joué jusqu'au bout avec 80 % de justesse et de rythme et 90 % des notes. */
    fun mastered(s: PlaySession) = s.finished && s.pitch >= 80 && s.rhythm >= 80 && s.notesOk * 10 >= s.notes * 9

    /** Clé d'instrument : « voice » pour la voix, « flute:<identifiant> » pour chaque flûte (l'ancienne « flute » = flute:main). */
    fun key(instrument: String): String = when {
        instrument == "flute" -> "flute:main"
        else -> instrument
    }

    /** Clé d'une flûte donnée. */
    fun fluteKey(uid: String) = "flute:$uid"

    /** Meilleure séance par morceau et par instrument. */
    fun bestByTitle(d: ProgressData): List<PlaySession> =
        d.sessions.groupBy { it.title to key(it.instrument) }.map { (_, l) -> l.maxBy { it.points } }.sortedByDescending { it.points }

    /** Meilleure séance terminée sur ce morceau avec cet instrument (null = jamais terminé). */
    fun best(d: ProgressData, title: String, instrument: String): PlaySession? =
        d.sessions.filter { it.title == title && key(it.instrument) == key(instrument) && it.finished }.maxByOrNull { it.points }

    /**
     * Médaille d'un morceau (comme dans Chantons) : bronze dès 50 %, argent dès 70 %, or dès 85 %,
     * en justesse ET en rythme, sur une partie terminée.
     */
    fun medal(s: PlaySession?): String? {
        if (s == null || !s.finished) return null
        val m = minOf(s.pitch, s.rhythm)
        return when { m >= 85 -> "🥇"; m >= 70 -> "🥈"; m >= 50 -> "🥉"; else -> null }
    }

    fun instrumentIcon(instrument: String) = if (key(instrument) == "voice") "🎤" else "🪈"

    fun masteredTitles(d: ProgressData) = d.sessions.filter(::mastered).map { it.title }.toSet()

    /** D'où je viens : précision moyenne des 3 premières séances, et des 3 dernières. */
    fun startVsNow(d: ProgressData): Pair<Int, Int>? {
        val real = d.sessions.filter { it.notes > 0 }
        if (real.size < 2) return null
        val n = minOf(3, real.size / 2).coerceAtLeast(1)
        return real.take(n).map(::accuracy).average().toInt() to real.takeLast(n).map(::accuracy).average().toInt()
    }

    /** Les [days] derniers jours : minutes jouées et précision moyenne. */
    fun lastDays(d: ProgressData, today: LocalDate, days: Int = 14): List<DayBar> = (days - 1 downTo 0).map { k ->
        val day = today.minusDays(k.toLong())
        val l = d.sessions.filter { it.date == day.toString() }
        DayBar(day, l.sumOf { it.seconds } / 60, l.filter { it.notes > 0 }.takeIf { it.isNotEmpty() }?.map(::accuracy)?.average()?.toInt())
    }

    /** Succès d'un instrument (ou de tous si [instrument] est null). */
    /** Succès globaux : toutes voix et flûtes confondues. */
    fun globalAchievements(d: ProgressData, today: LocalDate): List<Achievement> {
        val s = d.sessions
        val kinds = s.map { key(it.instrument) }.toSet()
        val mastered = masteredTitles(d).size
        fun a(id: String, icon: String, t: String, desc: String, ok: Boolean) = Achievement(id, icon, t, desc, ok)
        return listOf(
            a("g-duo", "🎤", "Voix et bambou", "Jouer avec la voix ET avec une flûte", "voice" in kinds && kinds.any { it.startsWith("flute") }),
            a("g-poly2", "🎼", "Polyvalent", "Jouer avec 2 instruments différents", kinds.size >= 2),
            a("g-poly3", "🎶", "Orchestre", "Jouer avec 3 instruments différents", kinds.size >= 3),
            a("g-finish10", "🏅", "Dix morceaux finis", "Finir 10 morceaux, tous instruments confondus", s.count { it.finished } >= 10),
            a("g-master3", "🎖️", "Trois morceaux maîtrisés", "Maîtriser 3 morceaux, tous instruments confondus", mastered >= 3),
            a("g-hours3", "🕰️", "Trois heures de musique", "180 minutes de pratique, tous instruments confondus", totalMinutes(d) >= 180),
        )
    }

    fun achievements(d: ProgressData, today: LocalDate, instrument: String? = null): List<Achievement> {
        val s = if (instrument == null) d.sessions else d.sessions.filter { key(it.instrument) == key(instrument) }
        val minutes = s.sumOf { it.seconds } / 60
        val bestStreak = bestStreak(d)
        val perfect = s.sumOf { it.perfect }
        val combo = s.maxOfOrNull { it.maxCombo } ?: 0
        val mastered = masteredTitles(d).size
        val titles = s.map { it.title }.toSet().size
        val points = s.sumOf { it.points }
        fun a(id: String, icon: String, t: String, desc: String, ok: Boolean) = Achievement(id, icon, t, desc, ok)
        return listOf(
            a("first", "🌱", "Premier souffle", "Jouer une première partition", s.isNotEmpty()),
            a("finish", "🏁", "Jusqu'au bout", "Finir un morceau", s.any { it.finished }),
            a("s10", "🎋", "Habitué", "10 séances", s.size >= 10),
            a("s50", "🎍", "Assidu", "50 séances", s.size >= 50),
            a("streak3", "🔥", "Trois jours d'affilée", "Jouer 3 jours de suite", bestStreak >= 3),
            a("streak7", "🔥", "Une semaine de feu", "Jouer 7 jours de suite", bestStreak >= 7),
            a("streak30", "🌋", "Un mois sans pause", "Jouer 30 jours de suite", bestStreak >= 30),
            a("min60", "⏱️", "Une heure de bambou", "60 minutes de pratique", minutes >= 60),
            a("min600", "⏳", "Dix heures de bambou", "600 minutes de pratique", minutes >= 600),
            a("perfect10", "⭐", "Dix parfaits", "10 notes « Parfait ! »", perfect >= 10),
            a("perfect100", "🌟", "Cent parfaits", "100 notes « Parfait ! »", perfect >= 100),
            a("combo10", "⚡", "Combo ×10", "10 notes réussies d'affilée", combo >= 10),
            a("combo25", "🌀", "Combo ×25", "25 notes réussies d'affilée", combo >= 25),
            a("pitch90", "👂", "Oreille d'or", "90 % de justesse sur un morceau", s.any { it.pitch >= 90 && it.notes >= 8 }),
            a("rhythm90", "🥁", "Métronome humain", "90 % de rythme sur un morceau", s.any { it.rhythm >= 90 && it.notes >= 8 }),
            a("master1", "🎓", "Premier morceau maîtrisé", "80 % de justesse et de rythme, jusqu'au bout", mastered >= 1),
            a("master5", "🏆", "Répertoire", "5 morceaux maîtrisés", mastered >= 5),
            a("variety5", "🗺️", "Curieux", "Jouer 5 morceaux différents", titles >= 5),
            a("pts10k", "💎", "10 000 points", "Cumuler 10 000 points", points >= 10_000),
            a("goal", "🎯", "Objectif du jour", "Atteindre son objectif de pratique", s.groupBy { it.date }.values
                .any { l -> l.sumOf { it.seconds } / 60 >= d.dailyGoalMinutes }),
        )
    }

    /** Le défi du jour, choisi parmi vos partitions (le même toute la journée). */
    fun dailyChallenge(d: ProgressData, titles: List<String>, today: LocalDate): DailyChallenge? {
        if (titles.isEmpty()) return null
        val seed = today.toEpochDay()
        val title = titles[Math.floorMod(seed * 31 + 7, titles.size.toLong()).toInt()]
        val todays = d.sessions.filter { it.date == today.toString() && it.title == title }
        val best = d.sessions.filter { it.title == title && it.date != today.toString() }.maxOfOrNull { it.points } ?: 0
        return when (Math.floorMod(seed, 4L).toInt()) {
            0 -> DailyChallenge(title, "Joue « $title » avec un combo d'au moins 8", todays.any { it.maxCombo >= 8 })
            1 -> DailyChallenge(title, "Atteins 80 % de justesse sur « $title »", todays.any { it.pitch >= 80 })
            2 -> DailyChallenge(title, "Atteins 80 % de rythme sur « $title »", todays.any { it.rhythm >= 80 })
            else -> if (best > 0) DailyChallenge(title, "Bats ton record sur « $title » ($best points)", todays.any { it.points > best })
            else DailyChallenge(title, "Joue « $title » jusqu'au bout", todays.any { it.finished })
        }
    }

    /** Un petit mot d'encouragement adapté à la situation. */
    fun encouragement(d: ProgressData, today: LocalDate): String {
        val st = streak(d, today)
        val todayMin = minutesOn(d, today)
        val sv = startVsNow(d)
        return when {
            d.sessions.isEmpty() -> "Bienvenue ! Choisis un air facile et joue ta première note : chaque grand flûtiste a commencé par un seul souffle."
            todayMin >= d.dailyGoalMinutes -> "Objectif du jour atteint, bravo ! Ton souffle te remercie. 🎉"
            sv != null && sv.second > sv.first + 5 -> "Tu es passé de ${sv.first} % à ${sv.second} % de précision depuis tes débuts. Continue comme ça !"
            st >= 2 && minutesOn(d, today) == 0 -> "Série de $st jours en cours : quelques minutes aujourd'hui et elle continue ! 🔥"
            st >= 2 -> "$st jours d'affilée, c'est la régularité qui fait les musiciens."
            else -> listOf(
                "Dix minutes par jour valent mieux qu'une heure le dimanche.",
                "Joue lentement d'abord : la vitesse vient toute seule.",
                "Un son long et tenu est le plus bel exercice de bansuri.",
                "Écoute ta prise : ton oreille progresse aussi vite que tes doigts.",
            )[Math.floorMod(today.toEpochDay(), 4L).toInt()]
        }
    }
}
