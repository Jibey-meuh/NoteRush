package com.noterush.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.core.content.FileProvider
import com.noterush.core.FluteConfig
import com.noterush.core.HoleState
import com.noterush.core.NoteNames
import com.noterush.core.Score
import com.noterush.core.SheetMusic
import com.noterush.core.SheetNote
import com.noterush.data.AppSettings
import java.io.File
import java.io.FileOutputStream

/**
 * Export d'une partition : texte (notation de l'app), ABC (format texte standard),
 * PDF ou image JPG dessinés comme une partition classique (clé de sol, mesures, durées),
 * avec sous chaque note son nom et le nombre de trous bouchés.
 */
object ScoreExport {
    private fun dir(ctx: Context) = File(ctx.cacheDir, "exports").apply { mkdirs() }
    private fun safeName(t: String) = t.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifBlank { "partition" }.take(60)

    /** Texte en lettres internationales (C4 D4 E4…), lisible par n'importe quel musicien et réimportable. */
    fun appText(score: Score, flute: FluteConfig, settings: AppSettings, sheet: com.noterush.core.Sheet? = null) =
        com.noterush.core.SimpleCode.format(sheet ?: com.noterush.core.Sheet.fromFluteScore(score, flute.saMidi), settings.beatsPerBar)

    fun abc(score: Score, flute: FluteConfig, settings: AppSettings) =
        SheetMusic.toAbc(score, flute.saMidi, settings.beatsPerBar, "Pour bansuri en " + NoteNames.western(flute.saMidi, com.noterush.core.NoteNaming.LETTERS).trimEnd { it.isDigit() || it == '-' })

    fun textFile(ctx: Context, score: Score, content: String, ext: String): File =
        File(dir(ctx), safeName(score.title) + "." + ext).apply { writeText(content) }

    fun share(ctx: Context, file: File, mime: String, title: String, text: String? = null) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, title)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        text?.let { send.putExtra(Intent.EXTRA_TEXT, it) }
        ctx.startActivity(Intent.createChooser(send, "Exporter « $title »").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ------------------------------------------------------------------ dessin

    private const val PAGE_W = 595f   // A4 en points
    private const val PAGE_H = 842f
    private const val MARGIN = 40f
    private const val SP = 7f         // interligne de la portée

    private class Sheet(score: Score, val flute: FluteConfig, val settings: AppSettings) {
        val title = score.title
        val bpm = score.bpm
        val bars: List<List<SheetNote>> = SheetMusic.measures(score.notes, flute.saMidi, settings.beatsPerBar)
        val clefW = 4.2f * SP
        val tsW = 2.4f * SP
        val unitPx = 2.9f * SP
        val avail = PAGE_W - 2 * MARGIN - clefW - tsW - SP
        val systems: List<List<Int>> = SheetMusic.systems(bars, avail / unitPx)
        val systemH = 20f * SP
        val headerH = 70f
    }

    private val clef by lazy { PathParser().parsePathString(CLEF_PATH).toPath().asAndroidPath() }
    private val sharp by lazy { PathParser().parsePathString(SHARP_PATH).toPath().asAndroidPath() }

    private fun glyph(c: Canvas, p: Path, x: Float, y: Float, k: Float, paint: Paint) {
        c.save(); c.translate(x, y); c.scale(k, -k); c.drawPath(p, paint); c.restore()
    }

    private fun paints(): Map<String, Paint> {
        val ink = 0xFF1A1A1A.toInt()
        return mapOf(
            "line" to Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; strokeWidth = 0.8f; style = Paint.Style.STROKE },
            "bar" to Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; strokeWidth = 1.1f; style = Paint.Style.STROKE },
            "fill" to Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; style = Paint.Style.FILL },
            "head" to Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; strokeWidth = 1.3f; style = Paint.Style.STROKE },
            "stem" to Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; strokeWidth = 0.9f; style = Paint.Style.STROKE },
            "flag" to Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; strokeWidth = 1.6f; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND },
            "title" to Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 20f; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD); textAlign = Paint.Align.CENTER },
            "sub" to Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF555555.toInt(); textSize = 9f; textAlign = Paint.Align.CENTER },
            "ts" to Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 2.6f * SP; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD); textAlign = Paint.Align.CENTER },
            "name" to Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF333333.toInt(); textSize = 6.5f; textAlign = Paint.Align.CENTER },
            "num" to Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF777777.toInt(); textSize = 6.5f; textAlign = Paint.Align.LEFT },
            "badge" to Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 6f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER },
            "nat" to Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 3.2f * SP; textAlign = Paint.Align.CENTER },
        )
    }

    private fun drawHeader(c: Canvas, s: Sheet, p: Map<String, Paint>, page: Int) {
        if (page == 0) {
            c.drawText(s.title, PAGE_W / 2, MARGIN + 18f, p["title"]!!)
            val naming = "lettres (C D E)"
            c.drawText(
                "Bansuri en ${NoteNames.western(s.flute.saMidi, com.noterush.core.NoteNaming.LETTERS).trimEnd { it.isDigit() || it == '-' }} · ♩ = ${s.bpm} · noms des notes : $naming · " +
                    "chiffre = trous bouchés (≈ = note la plus proche)",
                PAGE_W / 2, MARGIN + 34f, p["sub"]!!,
            )
        }
        c.drawText("NoteRush — page ${page + 1}", PAGE_W / 2, PAGE_H - 18f, p["sub"]!!)
    }

    /** Dessine un système (une ligne de portée) dont la ligne du haut est à [y0]. */
    private fun drawSystem(c: Canvas, s: Sheet, p: Map<String, Paint>, sysIndex: Int, y0: Float) {
        val barIdx = s.systems[sysIndex]
        val yb = y0 + 4 * SP
        val left = MARGIN
        val right = PAGE_W - MARGIN
        fun yOf(step: Int) = y0 + (38 - step) * SP / 2f
        for (l in 0..4) c.drawLine(left, y0 + l * SP, right, y0 + l * SP, p["line"]!!)
        c.drawLine(left, y0, left, yb, p["bar"]!!)
        // Clé de sol
        val kc = 7.4f * SP / 1191f
        glyph(c, clef, left + 4f - 120 * kc, yb + 1.4f * SP - 291 * kc, kc, p["fill"]!!)
        var x = left + s.clefW
        if (sysIndex == 0) {
            c.drawText("${s.settings.beatsPerBar}", x + s.tsW / 2, y0 + SP + 0.9f * SP, p["ts"]!!)
            c.drawText("4", x + s.tsW / 2, y0 + 3 * SP + 0.9f * SP, p["ts"]!!)
        }
        x += s.tsW
        c.drawText("${barIdx.first() + 1}", left + 2f, y0 - 2.2f * SP, p["num"]!!)

        val units = barIdx.sumOf { b -> s.bars[b].sumOf { SheetMusic.widthOf(it.beats).toDouble() } + 1.2 }.toFloat()
        val isLast = sysIndex == s.systems.size - 1
        val fullScale = s.avail / (units * s.unitPx)
        val scale = if (isLast && fullScale > 1.5f) 1.15f else fullScale
        val u = s.unitPx * scale

        // positions des têtes, pour les liaisons
        data class Head(val x: Float, val y: Float, val tie: Boolean)
        val heads = ArrayList<Head>()
        var prevSource: Any? = null
        barIdx.forEachIndexed { k, b ->
            val bar = s.bars[b]
            val sharpened = HashSet<Pair<Int, Int>>()
            for (n in bar) {
                val w = SheetMusic.widthOf(n.beats) * u
                val cx = x + 1.2f * SP
                if (n.midi == null) drawRest(c, p, n.beats, cx, y0)
                else {
                    val step = SheetMusic.staffStep(n.midi)
                    val cy = yOf(step)
                    // lignes supplémentaires
                    var ls = 28; while (ls >= step) { c.drawLine(cx - 1.1f * SP, yOf(ls), cx + 1.1f * SP, yOf(ls), p["line"]!!); ls -= 2 }
                    ls = 40; while (ls <= step) { c.drawLine(cx - 1.1f * SP, yOf(ls), cx + 1.1f * SP, yOf(ls), p["line"]!!); ls += 2 }
                    // altérations (un dièse vaut pour toute la mesure)
                    val key = (step) to 0
                    if (SheetMusic.isSharp(n.midi)) {
                        if (key !in sharpened) {
                            val ks = 2.6f * SP / 954f
                            glyph(c, sharp, cx - 1.1f * SP - 365 * ks, cy + 198 * ks, ks, p["fill"]!!)
                            sharpened += key
                        }
                    } else if (key in sharpened) {
                        c.drawText("♮", cx - 1.5f * SP, cy + 1.1f * SP, p["nat"]!!)
                        sharpened -= key
                    }
                    drawNote(c, p, n.beats, cx, cy, step)
                    heads += Head(cx, cy, n.tieNext)
                    // nom de la note et nombre de trous (une seule fois pour une note liée)
                    val src = n.source
                    if (src != null && src !== prevSource) {
                        val sw = src.swara!!
                        c.drawText(NoteNames.western(s.flute.saMidi + sw.semitone + 12 * src.octave, com.noterush.core.NoteNaming.LETTERS), cx, yb + 5.2f * SP, p["name"]!!)
                        val approx = s.flute.fingeringFor(sw, src.octave) == null
                        s.flute.nearestFingering(sw, src.octave)?.let { f ->
                            val closed = f.holes.count { it == HoleState.CLOSED }
                            val half = f.holes.any { it == HoleState.HALF }
                            val last = f.holes.indexOfLast { it != HoleState.OPEN }
                            val col = if (last >= 0) holeColor(last).toArgb() else 0xFF9AA0A6.toInt()
                            val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col }
                            c.drawCircle(cx, yb + 7.4f * SP, 0.95f * SP, bp)
                            val tp = Paint(p["badge"]!!).apply {
                                color = if (last >= 0) HoleRainbowText[last % HoleRainbowText.size].toArgb() else 0xFF2D0F2A.toInt()
                            }
                            c.drawText((if (closed == 0 && half) "" else "$closed") + if (half) "½" else "", cx, yb + 7.4f * SP + 2.1f, tp)
                            if (approx) c.drawText("≈", cx + 1.5f * SP, yb + 7.4f * SP + 2.1f, p["name"]!!)
                        }
                    }
                }
                prevSource = n.source
                x += w
            }
            // barre de mesure
            x += 1.2f * u
            val bx = x - 0.4f * u
            val lastBar = b == s.bars.size - 1
            if (lastBar) {
                c.drawLine(bx - 3f, y0, bx - 3f, yb, p["bar"]!!)
                c.drawRect(bx - 1f, y0, bx + 1.5f, yb, p["fill"]!!)
            } else c.drawLine(bx, y0, bx, yb, p["bar"]!!)
            if (k == barIdx.size - 1 && !lastBar) c.drawLine(right, y0, right, yb, p["bar"]!!)
        }
        // liaisons
        for (i in 0 until heads.size - 1) if (heads[i].tie) {
            val a = heads[i]; val b = heads[i + 1]
            val path = Path().apply {
                moveTo(a.x + 0.5f * SP, a.y + 0.7f * SP)
                quadTo((a.x + b.x) / 2, a.y + 1.8f * SP, b.x - 0.5f * SP, b.y + 0.7f * SP)
            }
            c.drawPath(path, p["stem"]!!)
        }
    }

    private fun drawNote(c: Canvas, p: Map<String, Paint>, beats: Double, cx: Float, cy: Float, step: Int) {
        val rx = 0.62f * SP; val ry = 0.46f * SP
        c.save(); c.rotate(-20f, cx, cy)
        val r = RectF(cx - rx, cy - ry, cx + rx, cy + ry)
        if (beats >= 2.0) c.drawOval(r, p["head"]!!) else c.drawOval(r, p["fill"]!!)
        c.restore()
        if (beats < 4.0) {
            val up = step <= 34
            val sx = if (up) cx + rx * 0.92f else cx - rx * 0.92f
            val ey = if (up) cy - 3.5f * SP else cy + 3.5f * SP
            c.drawLine(sx, cy, sx, ey, p["stem"]!!)
            val flags = when { beats <= 0.25 -> 2; beats <= 0.75 && beats != 1.0 && beats < 1.0 -> 1; else -> 0 }
            for (f in 0 until flags) {
                val dir = if (up) 1 else -1
                val fy = ey + dir * f * 0.8f * SP
                val path = Path().apply {
                    moveTo(sx, fy)
                    quadTo(sx + 1.3f * SP, fy + dir * 1.0f * SP, sx + 0.9f * SP, fy + dir * 2.2f * SP)
                }
                c.drawPath(path, p["flag"]!!)
            }
        }
        if (beats == 3.0 || beats == 1.5 || beats == 0.75) {
            val dy = if (step % 2 == 0) -0.5f * SP else 0f
            c.drawCircle(cx + rx + 0.55f * SP, cy + dy, 0.17f * SP, p["fill"]!!)
        }
    }

    private fun drawRest(c: Canvas, p: Map<String, Paint>, beats: Double, cx: Float, y0: Float) {
        val fill = p["fill"]!!
        when {
            beats >= 4.0 -> c.drawRect(cx - 0.6f * SP, y0 + SP, cx + 0.6f * SP, y0 + 1.5f * SP, fill)
            beats >= 2.0 -> c.drawRect(cx - 0.6f * SP, y0 + 1.5f * SP, cx + 0.6f * SP, y0 + 2f * SP, fill)
            beats >= 1.0 -> {
                val path = Path().apply {
                    moveTo(cx - 0.3f * SP, y0 + 0.6f * SP); lineTo(cx + 0.4f * SP, y0 + 1.5f * SP)
                    lineTo(cx - 0.2f * SP, y0 + 2.3f * SP); lineTo(cx + 0.4f * SP, y0 + 3.1f * SP)
                    quadTo(cx - 0.6f * SP, y0 + 2.8f * SP, cx, y0 + 3.6f * SP)
                }
                c.drawPath(path, Paint(p["flag"]!!).apply { strokeWidth = 2.2f })
            }
            else -> {
                val n = if (beats <= 0.25) 2 else 1
                for (k in 0 until n) {
                    val yy = y0 + 1.5f * SP + k * SP
                    c.drawCircle(cx - 0.35f * SP, yy, 0.3f * SP, fill)
                    c.drawLine(cx - 0.3f * SP + 0.6f * SP, yy - 0.2f * SP, cx - 0.1f * SP, yy + 2.0f * SP - k * SP, p["stem"]!!)
                }
            }
        }
        if (beats == 3.0 || beats == 1.5 || beats == 0.75) c.drawCircle(cx + 0.9f * SP, y0 + 1.5f * SP, 0.17f * SP, fill)
    }

    /** Partage la partition en pages A4 : liste des indices de systèmes par page. */
    private fun pages(s: Sheet): List<List<Int>> {
        val out = ArrayList<List<Int>>()
        var cur = ArrayList<Int>()
        var y = MARGIN + s.headerH
        s.systems.indices.forEach { i ->
            if (y + s.systemH > PAGE_H - MARGIN && cur.isNotEmpty()) { out += cur; cur = ArrayList(); y = MARGIN + 20f }
            cur += i; y += s.systemH
        }
        if (cur.isNotEmpty()) out += cur
        return out
    }

    private fun drawPage(c: Canvas, s: Sheet, page: Int, systems: List<Int>) {
        val p = paints()
        drawHeader(c, s, p, page)
        var y = (if (page == 0) MARGIN + s.headerH else MARGIN + 20f) + 6f * SP
        for (i in systems) { drawSystem(c, s, p, i, y); y += s.systemH }
    }

    fun pdf(ctx: Context, score: Score, flute: FluteConfig, settings: AppSettings): File {
        val s = Sheet(score, flute, settings)
        val doc = PdfDocument()
        pages(s).forEachIndexed { i, sys ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W.toInt(), PAGE_H.toInt(), i + 1).create())
            drawPage(page.canvas, s, i, sys)
            doc.finishPage(page)
        }
        val f = File(dir(ctx), safeName(score.title) + ".pdf")
        FileOutputStream(f).use { doc.writeTo(it) }
        doc.close()
        return f
    }

    /** Une seule grande image avec toute la partition (fond blanc). */
    fun jpg(ctx: Context, score: Score, flute: FluteConfig, settings: AppSettings): File {
        val s = Sheet(score, flute, settings)
        val contentH = MARGIN + s.headerH + 6f * SP + s.systems.size * s.systemH + 10f
        val k = minOf(2.5f, 14000f / contentH)
        val bmp = Bitmap.createBitmap((PAGE_W * k).toInt(), (contentH * k).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFFFFFFFF.toInt())
        c.scale(k, k)
        val p = paints()
        c.drawText(s.title, PAGE_W / 2, MARGIN + 18f, p["title"]!!)
        val naming = "lettres (C D E)"
        c.drawText("Bansuri en ${NoteNames.western(flute.saMidi, com.noterush.core.NoteNaming.LETTERS).trimEnd { it.isDigit() || it == '-' }} · ♩ = ${score.bpm} · noms des notes : $naming · chiffre = trous bouchés (≈ = note la plus proche)",
            PAGE_W / 2, MARGIN + 34f, p["sub"]!!)
        var y = MARGIN + s.headerH + 6f * SP
        for (i in s.systems.indices) { drawSystem(c, s, p, i, y); y += s.systemH }
        val f = File(dir(ctx), safeName(score.title) + ".jpg")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bmp.recycle()
        return f
    }
}
