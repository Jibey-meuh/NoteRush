package com.noterush.core

/** Est-ce que ça se joue sur VOTRE flûte ? */
enum class Playability(val label: String, val rank: Int) {
    EASY("Facile : sans demi-trou", 0),
    OK("Jouable, avec des demi-trous", 1),
    OCTAVE("Jouable en montant ou descendant quelques notes d'une octave", 2),
    NO("Pas jouable tel quel : il manque des notes", 3),
}

/** Un air ou un exercice proposé, déjà adapté à la flûte. */
data class Suggestion(val score: Score, val level: Playability, val detail: String, val isScale: Boolean)

/**
 * Propose des airs faciles (domaine public) et des gammes à travailler avec les notes réellement
 * disponibles sur la flûte, et dit si un air trouvé ailleurs est jouable.
 */
object Repertoire {
    /** Airs connus du domaine public, écrits en sargam avec Sa = Do. */
    private val tunes = listOf(
        Triple("Au clair de la lune", 100,
            "S S S R | G - R - | S G R R | S - - - | S S S R | G - R - | S G R R | S - - - | " +
                "R R R R | .D - .D - | R S .N .D | .P - - - | S S S R | G - R - | S G R R | S - - -"),
        Triple("Frère Jacques", 100,
            "S R G S | S R G S | G m P - | G m P - | P:0.5 D:0.5 P:0.5 m:0.5 G S | P:0.5 D:0.5 P:0.5 m:0.5 G S | " +
                "S .P S - | S .P S -"),
        Triple("Ah ! vous dirai-je, maman", 100,
            "S S P P | D D P - | m m G G | R R S - | P P m m | G G R - | P P m m | G G R - | " +
                "S S P P | D D P - | m m G G | R R S -"),
        Triple("Ode à la joie (Beethoven)", 100,
            "G G m P | P m G R | S S R G | G:1.5 R:0.5 R - | G G m P | P m G R | S S R G | R:1.5 S:0.5 S -"),
        Triple("Vive le vent (Jingle Bells)", 120,
            "G G G - | G G G - | G P S:1.5 R:0.5 | G - - - | m m m:1.5 m:0.5 | m G G G:0.5 G:0.5 | G R R G | R - P - | " +
                "G G G - | G G G - | G P S:1.5 R:0.5 | G - - - | m m m:1.5 m:0.5 | m G G G:0.5 G:0.5 | P P m R | S - - -"),
        Triple("Joyeux anniversaire", 90,
            ".P:0.75 .P:0.25 .D .P | S .N - | .P:0.75 .P:0.25 .D .P | R S - | .P:0.75 .P:0.25 P G | S .N .D | " +
                "m:0.75 m:0.25 G S | R S -"),
        Triple("Amazing Grace", 80,
            ".P | S - G:0.5 S:0.5 | G - R | S - .D | .P - .P | S - G:0.5 S:0.5 | G - R:0.5 G:0.5 | P - - | " +
                "P:1.5 G:0.5 P:0.5 G:0.5 | P - G:0.5 S:0.5 | G - R | S - .D | .P - .P | S - G:0.5 S:0.5 | G - R | S - -"),
        Triple("Kumbaya", 80,
            "S G P P - | P D D P - | S G P P - | m G R - - | S G P P - | P D D P - | m G R S - | R S - - -"),
    )

    private data class ScaleDef(val name: String, val semis: List<Int>, val hint: String)

    private val scales = listOf(
        ScaleDef("Gamme majeure (Bilawal)", listOf(0, 2, 4, 5, 7, 9, 11), "la gamme de base, toutes les notes naturelles"),
        ScaleDef("Bhupali (pentatonique majeure)", listOf(0, 2, 4, 7, 9), "5 notes, très chantante, idéale pour débuter"),
        ScaleDef("Durga", listOf(0, 2, 5, 7, 9), "5 notes, sans Ga ni Ni"),
        ScaleDef("Yaman", listOf(0, 2, 4, 6, 7, 9, 11), "le raag du soir, avec Ma tivra"),
        ScaleDef("Kafi (mode dorien)", listOf(0, 2, 3, 5, 7, 9, 10), "avec Ga et Ni komal"),
        ScaleDef("Pentatonique mineure", listOf(0, 3, 5, 7, 10), "5 notes, couleur blues et folk"),
        ScaleDef("Malkauns", listOf(0, 3, 5, 8, 10), "raag de nuit, 5 notes komal"),
    )

    private fun melodyFromSargam(title: String, bpm: Int, text: String): Melody =
        Melody(title, bpm, SargamParser.parse(text).map { n ->
            MelodyNote(n.swara?.let { 60 + it.semitone + 12 * n.octave }, n.beats)
        })

    /** Adapte une mélodie à la flûte et dit si elle est jouable. */
    fun evaluate(melody: Melody, flute: FluteConfig): Pair<FittedScore, Playability> {
        val fitted = Transposer.fit(melody, flute)
        val level = when {
            fitted.approximatedNotes > 0 -> Playability.NO
            fitted.foldedNotes > 0 -> Playability.OCTAVE
            else -> {
                val used = SargamParser.parse(fitted.score.text).mapNotNull { n -> n.swara?.let { flute.fingeringFor(it, n.octave) } }
                if (used.all { f -> f.holes.none { it == HoleState.HALF } }) Playability.EASY else Playability.OK
            }
        }
        return fitted to level
    }

    /** Mélodie -> partition sargam avec Sa = Do4 (pour garder des airs trouvés indépendamment de la flûte). */
    fun toCSargam(m: Melody): Score = Score(m.title, m.bpm, SargamParser.format(m.notes.mapNotNull { n ->
        val beats = Transposer.quantize(n.beats)
        if (beats <= 0) null
        else if (n.midi == null) ScoreNote(null, beats = beats)
        else ScoreNote(Swara.fromSemitone(n.midi - 60), Math.floorDiv(n.midi - 60, 12), beats)
    }))

    /** Titres des airs fournis avec l'app. */
    val builtinTitles: List<String> get() = tunes.map { it.first }

    /** Airs faciles (ceux de l'app + [extra] trouvés en ligne, écrits avec Sa = Do), du plus facile au moins facile. */
    fun tunes(flute: FluteConfig, extra: List<Score> = emptyList()): List<Suggestion> =
        (tunes.map { (title, bpm, text) ->
            val (fitted, level) = evaluate(melodyFromSargam(title, bpm, text), flute)
            Suggestion(fitted.score.copy(title = title), level, fitted.report(), false)
        } + extra.map { s ->
            // Partition trouvée en ligne : gardée telle quelle, sans remplacer les notes
            val level = runCatching { evaluate(melodyFromSargam(s.title, s.bpm, s.text), flute).second }.getOrDefault(Playability.NO)
            Suggestion(s, level, "Partition gardée telle qu'elle est écrite.", false)
        }).sortedBy { it.level.rank }

    /** Gammes et exercices réalisables avec les notes de la flûte (Sa à Sa' au minimum). */
    fun scales(flute: FluteConfig): List<Suggestion> {
        val easy = flute.fingerings.filter { f -> f.holes.none { it == HoleState.HALF } }
            .map { it.semitonesFromSa }.toSet()
        val all = flute.fingerings.map { it.semitonesFromSa }.toSet()
        val out = ArrayList<Suggestion>()
        for (sc in scales) {
            fun inScale(r: Int) = Math.floorMod(r, 12) in sc.semis
            val degrees = (-12..24).filter { inScale(it) }
            // Plage continue autour de Sa : on descend et on monte tant que les notes existent
            if (0 !in all) continue
            var lo = degrees.indexOf(0)
            while (lo > 0 && degrees[lo - 1] in all) lo--
            var hi = degrees.indexOf(0)
            while (hi < degrees.size - 1 && degrees[hi + 1] in all) hi++
            val notes = degrees.subList(lo, hi + 1)
            if (notes.last() < 12) {
                val missing = degrees.filter { it in 0..12 && it !in all }
                    .joinToString(", ") { NoteNames.western(flute.saMidi + it, NoteNaming.LETTERS).trimEnd { c -> c.isDigit() || c == '-' } }
                out += Suggestion(Score(sc.name, 60, "S"), Playability.NO, "Il manque : $missing", true)
                continue
            }
            val level = if (notes.all { it in easy }) Playability.EASY else Playability.OK
            fun note(r: Int, b: Double) = ScoreNote(Swara.fromSemitone(r), Math.floorDiv(r, 12), b)
            val up = notes.map { note(it, 1.0) }
            val down = notes.reversed().drop(1).map { note(it, 1.0) }
            val range = "de ${label(notes.first())} à ${label(notes.last())}"
            out += Suggestion(
                Score("${sc.name} : aller-retour", 60, SargamParser.format(up + down.dropLast(1) + note(notes.first(), 2.0))),
                level, "${sc.hint}, $range", true,
            )
            val pairs = ArrayList<ScoreNote>()
            for (k in 0 until notes.size - 1) { pairs += note(notes[k], 0.5); pairs += note(notes[k + 1], 0.5) }
            for (k in notes.size - 1 downTo 1) { pairs += note(notes[k], 0.5); pairs += note(notes[k - 1], 0.5) }
            pairs += note(notes.first(), 2.0)
            out += Suggestion(Score("${sc.name} : par deux (alankar)", 70, SargamParser.format(pairs)), level,
                "exercice de doigts : deux notes voisines, en montant puis en descendant", true)
            if (notes.size >= 4) {
                val threes = ArrayList<ScoreNote>()
                for (k in 0 until notes.size - 2) for (d in 0..2) threes += note(notes[k + d], if (d == 2) 1.0 else 0.5)
                threes += note(notes.last(), 2.0)
                out += Suggestion(Score("${sc.name} : par trois", 70, SargamParser.format(threes)), level,
                    "trois notes à la suite en montant", true)
            }
        }
        return out.sortedBy { it.level.rank }
    }

    private fun label(r: Int) = Swara.fromSemitone(r).sargam + when (Math.floorDiv(r, 12)) {
        -1 -> " grave"; 0 -> ""; 1 -> " aigu"; else -> ""
    }
}
