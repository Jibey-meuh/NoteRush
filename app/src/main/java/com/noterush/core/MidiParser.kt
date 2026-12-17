package com.noterush.core

/**
 * Lecture d'un fichier MIDI standard (.mid) et extraction de la mélodie principale.
 * On garde le canal (hors percussions) le plus aigu en moyenne, puis la note la plus haute
 * à chaque instant ("ligne du dessus").
 */
object MidiParser {
    class MidiException(msg: String) : Exception(msg)

    private data class RawNote(val channel: Int, val pitch: Int, val start: Long, var end: Long)

    fun parse(bytes: ByteArray, title: String = "Partition MIDI"): Melody {
        var pos = 0
        fun u8() = (bytes[pos++].toInt() and 0xFF)
        fun u16() = (u8() shl 8) or u8()
        fun u32() = (u16().toLong() shl 16) or u16().toLong()
        fun tag(): String = String(bytes, pos, 4, Charsets.ISO_8859_1).also { pos += 4 }
        fun varLen(): Long {
            var v = 0L
            while (true) {
                val b = u8()
                v = (v shl 7) or (b and 0x7F).toLong()
                if (b and 0x80 == 0) return v
            }
        }

        if (bytes.size < 14 || tag() != "MThd") throw MidiException("Ce n'est pas un fichier MIDI")
        val hdrLen = u32().toInt()
        u16() // format
        val nTracks = u16()
        val division = u16()
        if (division and 0x8000 != 0) throw MidiException("Format de temps MIDI non pris en charge")
        pos = 8 + hdrLen

        val notes = mutableListOf<RawNote>()
        var tempoUs = 500_000L
        var trackName: String? = null
        repeat(nTracks) {
            if (pos + 8 > bytes.size) return@repeat
            val t = tag()
            val len = u32().toInt()
            val end = pos + len
            if (t != "MTrk") { pos = end; return@repeat }
            var tick = 0L
            var status = 0
            val open = HashMap<Int, RawNote>()
            while (pos < end) {
                tick += varLen()
                var b = u8()
                if (b < 0x80) { pos--; b = status } else if (b < 0xF0) status = b
                when {
                    b == 0xFF -> {
                        val type = u8(); val l = varLen().toInt()
                        if (type == 0x51 && l == 3) tempoUs = ((u8() shl 16) or (u8() shl 8) or u8()).toLong()
                        else {
                            if (type == 0x03 && trackName == null) trackName = String(bytes, pos, l, Charsets.ISO_8859_1).trim()
                            pos += l
                        }
                    }
                    b == 0xF0 || b == 0xF7 -> pos += varLen().toInt()
                    else -> {
                        val cmd = b and 0xF0; val ch = b and 0x0F
                        val d1 = u8()
                        val d2 = if (cmd == 0xC0 || cmd == 0xD0) 0 else u8()
                        val key = ch * 128 + d1
                        if (cmd == 0x90 && d2 > 0) {
                            open.remove(key)?.let { it.end = tick; notes += it }
                            open[key] = RawNote(ch, d1, tick, tick)
                        } else if (cmd == 0x80 || (cmd == 0x90 && d2 == 0)) {
                            open.remove(key)?.let { it.end = tick; notes += it }
                        }
                    }
                }
            }
            open.values.forEach { it.end = tick; notes += it }
            pos = end
        }

        val melodic = notes.filter { it.channel != 9 && it.end > it.start }
        if (melodic.isEmpty()) throw MidiException("Aucune note trouvée dans ce fichier")
        val byChannel = melodic.groupBy { it.channel }
        val minNotes = minOf(8, byChannel.values.maxOf { it.size })
        val channel = byChannel
            .filter { it.value.size >= minNotes }
            .maxBy { e -> e.value.map { it.pitch }.average() }.key
        val line = melodic.filter { it.channel == channel }

        // Ligne du dessus : à chaque début de note, la plus aiguë ; elle dure jusqu'à la note suivante ou sa fin.
        val onsets = line.groupBy { it.start }.toSortedMap()
        val out = mutableListOf<MelodyNote>()
        var cursor = 0L
        val starts = onsets.keys.toList()
        starts.forEachIndexed { i, s ->
            val top = onsets.getValue(s).maxBy { it.pitch }
            if (s > cursor && out.isNotEmpty()) { // silence entre deux notes (on ignore celui du début)
                out += MelodyNote(null, (s - cursor).toDouble() / division)
            }
            val next = starts.getOrNull(i + 1) ?: top.end
            val endTick = minOf(top.end, next).coerceAtLeast(s + 1)
            out += MelodyNote(top.pitch, (endTick - s).toDouble() / division)
            cursor = endTick
        }
        val cleaned = out.filter { Transposer.quantize(it.beats) > 0 }
        val bpm = (60_000_000.0 / tempoUs).toInt()
        return Melody(trackName?.takeIf { it.isNotBlank() } ?: title, bpm, cleaned)
    }
}
