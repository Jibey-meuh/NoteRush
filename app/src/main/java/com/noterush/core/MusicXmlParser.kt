package com.noterush.core

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Lecture d'une partition MusicXML (.musicxml, .xml ou .mxl compressé), le format d'échange
 * des logiciels de partition (MuseScore, Finale, Sibelius…). On lit la 1re partie, voix 1.
 */
object MusicXmlParser {
    class MusicXmlException(msg: String) : Exception(msg)

    fun parse(bytes: ByteArray, fallbackTitle: String = "Partition importée"): Melody {
        val xml = if (bytes.size > 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) unzip(bytes) else bytes
        val factory = DocumentBuilderFactory.newInstance().apply {
            isValidating = false
            isNamespaceAware = false
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val doc = runCatching { factory.newDocumentBuilder().parse(ByteArrayInputStream(stripDoctype(xml))) }
            .getOrElse { throw MusicXmlException("Fichier MusicXML illisible") }
        val root = doc.documentElement
        if (root.tagName != "score-partwise") throw MusicXmlException("Seul le MusicXML « partwise » est pris en charge")

        val title = (root.first("work")?.first("work-title")?.text() ?: root.first("movement-title")?.text())
            ?.takeIf { it.isNotBlank() } ?: fallbackTitle
        val part = root.children("part").firstOrNull() ?: throw MusicXmlException("Aucune partie dans ce fichier")

        var divisions = 1.0
        var bpm: Int? = null
        val out = mutableListOf<MelodyNote>()
        var lastWasTieStart = false
        for (measure in part.children("measure")) {
            for (el in measure.children()) {
                when (el.tagName) {
                    "attributes" -> el.first("divisions")?.text()?.toDoubleOrNull()?.let { divisions = it }
                    "sound" -> if (bpm == null) bpm = el.getAttribute("tempo").toDoubleOrNull()?.toInt()
                    "direction" -> if (bpm == null) bpm = el.first("sound")?.getAttribute("tempo")?.toDoubleOrNull()?.toInt()
                    "note" -> {
                        if (el.first("chord") != null || el.first("grace") != null) continue
                        val voice = el.first("voice")?.text() ?: "1"
                        if (voice != "1") continue
                        val beats = (el.first("duration")?.text()?.toDoubleOrNull() ?: 0.0) / divisions
                        if (beats <= 0) continue
                        val midi = el.first("pitch")?.let { p ->
                            val step = p.first("step")?.text() ?: return@let null
                            val alter = p.first("alter")?.text()?.toDoubleOrNull()?.toInt() ?: 0
                            val oct = p.first("octave")?.text()?.toIntOrNull() ?: return@let null
                            NoteParsing.midiFromName(step + oct)?.plus(alter)
                        }
                        // Parole du 1er couplet : « begin » / « middle » = le mot continue sur la note suivante
                        val lyric = el.children("lyric").firstOrNull { (it.getAttribute("number").ifBlank { "1" }) == "1" }?.let { ly ->
                            val txt = ly.children("text").joinToString("") { it.text() }.trim()
                            val syl = ly.first("syllabic")?.text()
                            if (txt.isEmpty()) null else if (syl == "begin" || syl == "middle") "$txt-" else txt
                        }
                        val ties = el.children("tie").map { it.getAttribute("type") }
                        if ("stop" in ties && lastWasTieStart && out.isNotEmpty() && out.last().midi == midi) {
                            out[out.lastIndex] = out.last().copy(beats = out.last().beats + beats)
                        } else out += MelodyNote(midi, beats, lyric)
                        lastWasTieStart = "start" in ties
                    }
                }
            }
        }
        if (out.none { it.midi != null }) throw MusicXmlException("Aucune note trouvée")
        return Melody(title, bpm ?: 80, out)
    }

    private fun unzip(bytes: ByteArray): ByteArray {
        val files = HashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.isDirectory && files.size < 50) files[e.name] = z.readBytes()
            }
        }
        val container = files["META-INF/container.xml"]?.toString(Charsets.UTF_8)
        val path = container?.let { Regex("full-path=\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
        return path?.let { files[it] }
            ?: files.entries.firstOrNull { !it.key.startsWith("META-INF") && (it.key.endsWith(".xml") || it.key.endsWith(".musicxml")) }?.value
            ?: throw MusicXmlException("Archive .mxl sans partition")
    }

    /** Retire la déclaration DOCTYPE (qui pointe vers internet) avant la lecture. */
    private fun stripDoctype(xml: ByteArray): ByteArray =
        xml.toString(Charsets.UTF_8).replace(Regex("<!DOCTYPE[^>]*>"), "").toByteArray(Charsets.UTF_8)

    private fun Element.children(name: String? = null): List<Element> {
        val res = mutableListOf<Element>()
        val nl = childNodes
        for (i in 0 until nl.length) {
            val n = nl.item(i)
            if (n is Element && (name == null || n.tagName == name)) res += n
        }
        return res
    }
    private fun Element.first(name: String): Element? = children(name).firstOrNull()
    private fun Element.text(): String = textContent.trim()
}
