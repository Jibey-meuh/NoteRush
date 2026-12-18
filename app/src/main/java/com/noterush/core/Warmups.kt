package com.noterush.core

enum class WarmupCategory(val label: String, val icon: String) {
    BODY("Corps", "🧘"), BREATH("Souffle", "🌬"), VOICE("Voix", "🎤"), EAR("Oreille", "👂"),
}

/** Une note du modèle : hauteur MIDI, début et durée en temps, syllabe à chanter (null = note repère). */
data class WarmupNote(val midi: Int, val startBeat: Double, val beats: Double, val syllable: String?)

/**
 * Motif chanté, répété en montant d'un demi-ton à chaque fois puis en redescendant.
 * [steps] = intervalles en demi-tons depuis la note de départ, avec leur durée en temps.
 */
data class WarmupPattern(
    val steps: List<Pair<Int, Double>>,
    val syllable: String,
    val bpm: Double = 90.0,
    val climb: Int = 5,
) {
    /** Hauteur maximale d'une répétition au-dessus de la note de départ (sans la montée). */
    val span: Int get() = steps.maxOf { it.first }

    /** Modèle complet. Chaque répétition commence par une note repère (la tonique) avant le motif. */
    fun notes(startMidi: Int, maxMidi: Int = Int.MAX_VALUE): List<WarmupNote> {
        val up = (maxMidi - startMidi - span).coerceIn(0, climb)
        val offsets = (0..up) + (up - 1 downTo 0)
        val out = ArrayList<WarmupNote>()
        var beat = 0.0
        for (shift in offsets) {
            out += WarmupNote(startMidi + shift, beat, 1.0, null)
            beat += 1.5
            for ((interval, dur) in steps) {
                out += WarmupNote(startMidi + shift + interval, beat, dur, syllable)
                beat += dur
            }
            beat += 1.0
        }
        return out
    }
}

data class Warmup(
    val id: String,
    val title: String,
    val category: WarmupCategory,
    val minutes: Int,
    val howTo: List<String>,
    val pattern: WarmupPattern? = null,
)

/** Échauffements de la voix (adaptés de Chantons). */
object Warmups {
    val all: List<Warmup> = listOf(
        Warmup("posture", "Posture et détente", WarmupCategory.BODY, 2, listOf(
            "Debout, pieds largeur de hanches, genoux souples.",
            "Roule les épaules en arrière 5 fois, puis laisse-les tomber.",
            "Masse les joues et la mâchoire, bouche entrouverte.",
            "Fais « oui » et « non » de la tête, très lentement.",
        )),
        Warmup("souffle", "Respiration basse", WarmupCategory.BREATH, 2, listOf(
            "Une main sur le ventre. Inspire par le nez 4 temps : le ventre gonfle, pas les épaules.",
            "Expire sur « sss » pendant 8 temps, régulier comme un pneu qui fuit.",
            "Recommence en allongeant l'expiration : 10, 12, puis 15 temps.",
        )),
        Warmup("lip-trill", "Lèvres qui vibrent (brrr)", WarmupCategory.VOICE, 2, listOf(
            "Lèvres détendues, fais « brrr » comme un petit moteur, avec un son.",
            "Si ça bloque, pousse légèrement les joues avec les index.",
            "Suis le modèle : le motif monte d'un demi-ton à chaque fois, puis redescend.",
        ), WarmupPattern(listOf(0 to 0.5, 2 to 0.5, 4 to 0.5, 5 to 0.5, 7 to 0.5, 5 to 0.5, 4 to 0.5, 2 to 0.5, 0 to 1.0), "brrr")),
        Warmup("humming", "Bouche fermée (mmm)", WarmupCategory.VOICE, 2, listOf(
            "Bouche fermée, dents décollées, fais « mmm ».",
            "Cherche la vibration dans le nez et les lèvres : ça doit chatouiller.",
            "Suis le modèle doucement, sans forcer.",
        ), WarmupPattern(listOf(0 to 1.0, 2 to 1.0, 4 to 1.0, 2 to 1.0, 0 to 2.0), "mmm", bpm = 80.0)),
        Warmup("sirene", "Sirène", WarmupCategory.VOICE, 1, listOf(
            "Sur « ou », glisse du grave à l'aigu puis redescends, comme une sirène.",
            "Pas de cassure : passe doucement là où la voix « change ».",
            "Fais-en 5, de plus en plus large, sans jamais forcer.",
            "Appuie sur « Voir ma voix » pour suivre ta note en direct.",
        )),
        Warmup("gamme5", "Gamme de 5 notes (mi-é-a-o-ou)", WarmupCategory.VOICE, 3, listOf(
            "Chante une voyelle par répétition : mi, é, a, o, ou.",
            "Bouche bien ouverte sur le « a », mâchoire relâchée.",
            "Écoute la note repère avant chaque motif.",
        ), WarmupPattern(listOf(0 to 0.5, 2 to 0.5, 4 to 0.5, 5 to 0.5, 7 to 0.5, 5 to 0.5, 4 to 0.5, 2 to 0.5, 0 to 1.0), "mi-é-a")),
        Warmup("arpege", "Arpège (ya-ya-ya)", WarmupCategory.VOICE, 2, listOf(
            "Chante « ya » sur chaque note, légèrement détaché.",
            "Sur la note du haut, pense « vers l'avant », pas « vers le haut ».",
        ), WarmupPattern(listOf(0 to 0.5, 4 to 0.5, 7 to 0.5, 12 to 0.5, 7 to 0.5, 4 to 0.5, 0 to 1.0), "ya", climb = 4)),
        Warmup("unisson", "Note tenue et justesse", WarmupCategory.EAR, 5, listOf(
            "Choisis une gamme. Le piano joue une note : chante-la sur « a ».",
            "Tiens-la juste (dans le vert) pendant 3 secondes : alors seulement, on passe à la note suivante.",
            "Tu montes toute la gamme, puis tu redescends. Prends ton temps, respire entre les notes.",
        ), WarmupPattern(listOf(0 to 4.0), "aaa", bpm = 70.0, climb = 3)),
        Warmup("rythme", "Rythme frappé-chanté", WarmupCategory.EAR, 2, listOf(
            "Active le métronome dans une partition, à 70.",
            "Frappe dans les mains sur chaque temps pendant 8 temps.",
            "Puis chante « ta » sur les temps, puis « ta-ta » deux fois par temps.",
        )),
    )
}
