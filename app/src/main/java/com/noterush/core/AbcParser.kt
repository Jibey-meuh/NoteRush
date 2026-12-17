package com.noterush.core

/**
 * Lecture simple de la notation ABC (format texte très répandu pour les airs traditionnels).
 * On garde la mélodie : notes, silences, durées, armure, altérations, reprises |: :| avec 1re/2e fin,
 * rythmes pointés (a>b), triolets (3abc. On ignore accords chiffrés, ornements et paroles.
 */
object AbcParser {
    class AbcException(msg: String) : Exception(msg)

    private val letterSemis = mapOf('C' to 0, 'D' to 2, 'E' to 4, 'F' to 5, 'G' to 7, 'A' to 9, 'B' to 11)
    private val sharpOrder = "FCGDAEB"
    private val modeShift = mapOf(
        "maj" to 0, "ion" to 0, "" to 0, "major" to 0, "mix" to -1, "dor" to -2, "m" to -3, "min" to -3, "minor" to -3,
        "aeo" to -3, "phr" to -4, "loc" to -5, "lyd" to 1,
    )
    private val majorSharps = mapOf(
        "C" to 0, "G" to 1, "D" to 2, "A" to 3, "E" to 4, "B" to 5, "F#" to 6, "C#" to 7,
        "F" to -1, "Bb" to -2, "Eb" to -3, "Ab" to -4, "Db" to -5, "Gb" to -6, "Cb" to -7,
    )

    /** Altérations de l'armure (lettre -> +1 / -1) pour une tonalité ABC comme « G », « Dmix », « Ador », « Bbm ». */
    fun keySignature(key: String): Map<Char, Int> {
        val k = key.trim().replace("♯", "#").replace("♭", "b")
        val m = Regex("^([A-Ga-g])([#b]?)\\s*([A-Za-z]*)").find(k) ?: return emptyMap()
        val tonic = m.groupValues[1].uppercase() + m.groupValues[2]
        val modeWord = m.groupValues[3].lowercase()
        val mode = when {
            modeWord.isEmpty() -> ""
            modeWord == "m" -> "m"
            else -> modeWord.take(3)
        }
        val shift = modeShift[mode] ?: 0
        // Nombre de dièses de la tonique en majeur, puis décalage selon le mode
        val base = majorSharps[tonic] ?: run {
            // toniques rares (ex. « D#m ») : on cherche la note enharmonique
            val semi = (letterSemis[tonic[0]]!! + (if (tonic.endsWith("#")) 1 else if (tonic.endsWith("b")) -1 else 0) + 12) % 12
            majorSharps.entries.firstOrNull { (n, _) ->
                (letterSemis[n[0]]!! + (if (n.endsWith("#")) 1 else if (n.endsWith("b")) -1 else 0) + 12) % 12 == semi
            }?.value ?: 0
        }
        val n = base + shift
        val out = HashMap<Char, Int>()
        if (n > 0) for (i in 0 until minOf(n, 7)) out[sharpOrder[i]] = 1
        if (n < 0) for (i in 0 until minOf(-n, 7)) out[sharpOrder[6 - i]] = -1
        return out
    }

    private fun meterValue(m: String): Double {
        val t = m.trim()
        if (t == "C" || t == "C|") return 1.0
        val p = t.split("/")
        return if (p.size == 2) (p[0].trim().toDoubleOrNull() ?: 4.0) / (p[1].trim().toDoubleOrNull() ?: 4.0) else 1.0
    }

    private fun fraction(s: String): Double {
        val p = s.trim().split("/")
        return if (p.size == 2) (p[0].toDoubleOrNull() ?: 1.0) / (p[1].toDoubleOrNull() ?: 8.0) else s.toDoubleOrNull() ?: 0.125
    }

    /**
     * Lit un texte ABC complet (avec en-têtes X:, T:, M:, L:, K:…) ou seulement le corps,
     * en donnant alors [defaultKey] / [defaultMeter].
     */
    fun parse(text: String, defaultTitle: String = "Air traditionnel", defaultKey: String = "C", defaultMeter: String = "4/4"): Melody {
        var title = defaultTitle
        var key = defaultKey
        var meter = defaultMeter
        var unit: Double? = null
        var bpm = 100
        val body = StringBuilder()
        var inBody = false
        for (raw in text.lines()) {
            val line = raw.substringBefore('%')
            val h = Regex("^([A-Za-z]):(.*)$").find(line.trim())
            if (h != null && line.trim().length > 1 && line.trim()[1] == ':' && h.groupValues[1] != "|") {
                val v = h.groupValues[2].trim()
                when (h.groupValues[1]) {
                    "T" -> if (title == defaultTitle && v.isNotEmpty()) title = v
                    "M" -> meter = v
                    "L" -> unit = fraction(v)
                    "Q" -> Regex("(\\d+)\\s*$").find(v)?.let { bpm = it.groupValues[1].toInt() }
                    "K" -> { key = v; inBody = true }
                    else -> {}
                }
                continue
            }
            if (inBody || !text.contains("K:")) body.append(line).append(' ')
        }
        val l = unit ?: if (meterValue(meter) < 0.75) 1.0 / 16 else 1.0 / 8
        val notes = parseBody(body.toString(), keySignature(key), l * 4.0)
        if (notes.none { it.midi != null }) throw AbcException("Aucune note trouvée dans cet air")
        return Melody(title, bpm, notes)
    }

    private class Tok(val midi: Int?, var beats: Double, val tieNext: Boolean)

    /** Corps ABC -> notes, [unitBeats] = durée de L en noires. */
    fun parseBody(body: String, keySig: Map<Char, Int>, unitBeats: Double): List<MelodyNote> {
        val out = ArrayList<Tok>()
        var sectionStart = 0
        var firstEnding = -1
        val barAcc = HashMap<Int, Int>()    // altérations accidentelles dans la mesure (clé : lettre+octave)
        var i = 0
        var tupletLeft = 0
        var tupletFactor = 1.0
        var brokenNext = 1.0
        val s = body
        fun repeatSection() {
            val end = if (firstEnding >= 0) firstEnding else out.size
            val copy = out.subList(sectionStart, end).map { Tok(it.midi, it.beats, it.tieNext) }
            out.addAll(copy)
            firstEnding = -1
            sectionStart = out.size
        }
        while (i < s.length) {
            val c = s[i]
            when {
                c == '"' -> { i = s.indexOf('"', i + 1).let { if (it < 0) s.length else it + 1 }; continue }
                c == '!' || c == '+' -> {
                    val j = s.indexOf(c, i + 1)
                    i = if (j < 0 || j - i > 30) i + 1 else j + 1; continue
                }
                c == '{' -> { i = s.indexOf('}', i + 1).let { if (it < 0) s.length else it + 1 }; continue }
                c == '|' || c == ':' || c == '[' && i + 1 < s.length && (s[i + 1] == '1' || s[i + 1] == '2' || s[i + 1] == '|') -> {
                    // Barres, reprises et fins
                    var j = i
                    while (j < s.length) {
                        val ch = s[j]
                        val ok = ch in "|:]" || (ch == '[' && j + 1 < s.length && s[j + 1] in "12") ||
                            (ch in "12" && j > i && s[j - 1] in "|[")
                        if (!ok) break
                        j++
                    }
                    val bar = s.substring(i, j)
                    barAcc.clear()
                    if (bar.contains(":|") || bar.startsWith("::") || (bar.startsWith(":") && bar.length >= 2)) repeatSection()
                    if (bar.contains("|:") || bar.endsWith("::") || (bar.endsWith(":") && bar.length >= 2)) { sectionStart = out.size; firstEnding = -1 }
                    if (bar.contains("1") && !bar.contains("2")) firstEnding = out.size
                    if (bar.contains("2") && firstEnding >= 0 && !bar.contains(":|")) firstEnding = -1
                    if (bar == "||" || bar == "|]") { sectionStart = out.size; firstEnding = -1 }
                    i = j; continue
                }
                c == '(' && i + 1 < s.length && s[i + 1].isDigit() -> {
                    val p = s[i + 1].digitToInt()
                    tupletLeft = p
                    tupletFactor = when (p) { 2 -> 1.5; 3 -> 2.0 / 3; 4 -> 0.75; 6 -> 2.0 / 3; else -> 2.0 / 3 }
                    i += 2; continue
                }
                c == '>' || c == '<' -> {
                    var n = 1; while (i + n < s.length && s[i + n] == c) n++
                    val last = out.lastOrNull()
                    val f = 1.0 - Math.pow(0.5, n.toDouble())
                    if (last != null) {
                        if (c == '>') { last.beats *= 1 + f; brokenNext = 1 - f } else { last.beats *= 1 - f; brokenNext = 1 + f }
                    }
                    i += n; continue
                }
                c == '[' -> {
                    // Accord [CEG] : on garde la note la plus haute (souvent la mélodie)
                    val j = s.indexOf(']', i + 1)
                    if (j < 0) { i++; continue }
                    val inner = s.substring(i + 1, j)
                    if (inner.contains(':')) { i = j + 1; continue } // champ en ligne [K:..]
                    val chordNotes = ArrayList<Pair<Int, Double>>()
                    var k = 0
                    while (k < inner.length) {
                        val r = readNote(inner, k, keySig, barAcc, unitBeats)
                        if (r == null) { k++; continue }
                        if (r.first.midi != null) chordNotes += r.first.midi!! to r.first.beats
                        k = r.second
                    }
                    var end = j + 1
                    val d = readLength(s, end); end = d.second
                    chordNotes.maxByOrNull { it.first }?.let { (m, b) ->
                        var beats = b * d.first * brokenNext; brokenNext = 1.0
                        if (tupletLeft > 0) { beats *= tupletFactor; tupletLeft-- }
                        out += Tok(m, beats, false)
                    }
                    i = end; continue
                }
                else -> {
                    val r = readNote(s, i, keySig, barAcc, unitBeats)
                    if (r == null) { i++; continue }
                    val t = r.first
                    t.beats *= brokenNext; brokenNext = 1.0
                    if (tupletLeft > 0) { t.beats *= tupletFactor; tupletLeft-- }
                    val prev = out.lastOrNull()
                    if (prev != null && prev.tieNext && prev.midi == t.midi) prev.beats += t.beats
                    else out += t
                    i = r.second; continue
                }
            }
        }
        return out.map { MelodyNote(it.midi, it.beats) }
    }

    private fun readLength(s: String, start: Int): Pair<Double, Int> {
        var i = start
        val num = StringBuilder()
        while (i < s.length && s[i].isDigit()) num.append(s[i++])
        var value = if (num.isEmpty()) 1.0 else num.toString().toDouble()
        if (i < s.length && s[i] == '/') {
            var slashes = 0
            while (i < s.length && s[i] == '/') { slashes++; i++ }
            val den = StringBuilder()
            while (i < s.length && s[i].isDigit()) den.append(s[i++])
            value /= if (den.isNotEmpty()) den.toString().toDouble() * (1 shl (slashes - 1)) else (1 shl slashes).toDouble()
        }
        return value to i
    }

    /** Lit une note ou un silence à la position [start]. Renvoie (jeton, position suivante) ou null. */
    private fun readNote(s: String, start: Int, keySig: Map<Char, Int>, barAcc: HashMap<Int, Int>, unitBeats: Double): Pair<Tok, Int>? {
        var i = start
        var acc: Int? = null
        while (i < s.length && s[i] in "^=_") {
            acc = (acc ?: 0) + when (s[i]) { '^' -> 1; '_' -> -1; else -> 0 }
            if (s[i] == '=') acc = 0
            i++
        }
        if (i >= s.length) return null
        val c = s[i]
        if (c == 'z' || c == 'x' || c == 'Z') {
            val (len, e) = readLength(s, i + 1)
            return Tok(null, len * unitBeats * (if (c == 'Z') 8.0 else 1.0), false) to e
        }
        if (c.uppercaseChar() !in letterSemis || !(c in 'A'..'G' || c in 'a'..'g')) return null
        var octave = if (c.isLowerCase()) 5 else 4
        i++
        while (i < s.length && (s[i] == '\'' || s[i] == ',')) { if (s[i] == '\'') octave++ else octave--; i++ }
        val letter = c.uppercaseChar()
        val keyId = letter.code * 16 + octave
        val alter = when {
            acc != null -> { barAcc[keyId] = acc; acc }
            barAcc.containsKey(keyId) -> barAcc[keyId]!!
            else -> keySig[letter] ?: 0
        }
        val midi = (octave + 1) * 12 + letterSemis[letter]!! + alter
        val (len, e) = readLength(s, i)
        var j = e
        var tie = false
        if (j < s.length && s[j] == '-') { tie = true; j++ }
        return Tok(midi, len * unitBeats, tie) to j
    }
}
