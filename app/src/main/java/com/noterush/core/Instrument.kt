package com.noterush.core

import kotlinx.serialization.Serializable

/** Grandes familles d'instruments que NoteRush sait écouter (une seule note à la fois). */
@Serializable
enum class InstrumentKind(val label: String) {
    VOICE("Voix"),
    FLUTE("Flûte"),
    OTHER("Autre instrument"),
}

/**
 * Un instrument du joueur : la voix, sa flûte personnalisée, ou plus tard tout autre instrument
 * monophonique (violon, saxophone, trompette…). Les partitions ([Sheet]) sont communes à tous :
 * chaque instrument les adapte à sa plage de notes au moment de jouer.
 *
 * [lowMidi]..[highMidi] : notes jouables (pour la voix : la tessiture du joueur).
 * [minHz]..[maxHz] : plage d'écoute du micro (détection de hauteur YIN).
 * [flute] : configuration de la flûte (doigtés, tonalité) quand [kind] = FLUTE.
 */
@Serializable
data class Instrument(
    val id: String,
    val name: String,
    val kind: InstrumentKind,
    val lowMidi: Int,
    val highMidi: Int,
    val minHz: Double,
    val maxHz: Double,
    val flute: FluteConfig? = null,
) {
    val range: IntRange get() = lowMidi..highMidi

    /**
     * Décalage en demi-tons (multiple de 12 de préférence) qui fait entrer le plus de notes de la partition
     * dans la plage de l'instrument. 0 si la partition tient déjà.
     */
    fun bestShift(sheet: Sheet): Int {
        val pitched = sheet.pitched
        if (pitched.isEmpty()) return 0
        var best = 0
        var bestCost = Double.MAX_VALUE
        for (shift in -36..36) {
            var outside = 0
            for (p in pitched) if (p + shift !in range) outside++
            // On préfère garder la tonalité (octaves entières), puis le plus petit décalage.
            val cost = outside * 10.0 + (if (shift % 12 == 0) 0.0 else 3.0) + Math.abs(shift) * 0.01
            if (cost < bestCost) { bestCost = cost; best = shift }
        }
        return best
    }

    /** Partition prête à jouer sur cet instrument (transposée dans sa plage). */
    fun fit(sheet: Sheet): Sheet = sheet.transposed(bestShift(sheet))

    companion object {
        /** Voix par défaut, avant le test de tessiture : de Fa2 à Do6 (toutes les voix). */
        fun voice(lowMidi: Int = 41, highMidi: Int = 84) = Instrument(
            id = "voice", name = "Ma voix", kind = InstrumentKind.VOICE,
            lowMidi = lowMidi, highMidi = highMidi, minHz = 65.0, maxHz = 1100.0,
        )

        /** Flûte personnalisée (reprise de BansuriFlow) : la plage vient de ses doigtés. */
        fun flute(config: FluteConfig, id: String = "flute") = Instrument(
            id = id, name = config.name, kind = InstrumentKind.FLUTE,
            lowMidi = config.saMidi + (config.fingerings.minOfOrNull { it.semitonesFromSa } ?: 0),
            highMidi = config.saMidi + (config.fingerings.maxOfOrNull { it.semitonesFromSa } ?: 24),
            minHz = 150.0, maxHz = 3000.0, flute = config,
        )
    }
}
