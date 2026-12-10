package app.tcgcollectiontracker.domain.export

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes an Excel workbook (.xlsx, Office Open XML) by hand: a zip of a few XML parts. Small on
 * purpose, instead of a library such as Apache POI that would add megabytes to the app. Each
 * sheet gets a bold, coloured header row that stays in view when scrolling, a filter on the
 * header, column widths that fit the text, and numbers stored as numbers (money with two
 * decimals), so the sheet can add them up.
 */
object XlsxWriter {
    data class Sheet(val name: String, val table: Table)

    fun write(sheets: List<Sheet>, out: OutputStream) {
        require(sheets.isNotEmpty()) { "A workbook needs a sheet" }
        val names = sheetNames(sheets.map { it.name })
        val zip = ZipOutputStream(out)
        fun part(path: String, xml: String) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(xml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        part("[Content_Types].xml", contentTypes(sheets.size))
        part("_rels/.rels", ROOT_RELS)
        part("xl/workbook.xml", workbook(names))
        part("xl/_rels/workbook.xml.rels", workbookRels(sheets.size))
        part("xl/styles.xml", STYLES)
        sheets.forEachIndexed { i, sheet -> part("xl/worksheets/sheet${i + 1}.xml", worksheet(sheet.table)) }
        zip.finish()
        out.flush()
    }

    /**
     * Excel's rules for sheet names: 1 to 31 characters, none of : \ / ? * [ ], not starting or
     * ending with an apostrophe, and no two alike (ignoring case).
     */
    fun sheetNames(wanted: List<String>): List<String> {
        val used = mutableSetOf<String>()
        return wanted.map { raw ->
            val base = raw.replace(Regex("""[:\\/?*\[\]]"""), "_").trim().trim('\'').take(31).ifBlank { "Sheet" }
            var name = base
            var n = 2
            while (name.lowercase() in used) {
                val suffix = " ($n)"
                name = base.take(31 - suffix.length) + suffix
                n++
            }
            used += name.lowercase()
            name
        }
    }

    /** Column letters: 0 is A, 25 is Z, 26 is AA. */
    fun column(index: Int): String {
        var i = index + 1
        val s = StringBuilder()
        while (i > 0) {
            val r = (i - 1) % 26
            s.insert(0, 'A' + r)
            i = (i - 1) / 26
        }
        return s.toString()
    }

    private fun worksheet(table: Table): String {
        val width = table.header.size
        val all = listOf(table.header.map { Cell.Text(it) }) + table.rows
        val widths = (0 until width).map { c ->
            (all.maxOfOrNull { row -> row.getOrNull(c)?.text?.length ?: 0 } ?: 0).coerceIn(6, 50) + 2
        }
        val s = StringBuilder(XML_HEADER)
        s.append("""<worksheet xmlns="$MAIN_NS">""")
        s.append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        s.append("<cols>")
        widths.forEachIndexed { i, w -> s.append("""<col min="${i + 1}" max="${i + 1}" width="$w" customWidth="1"/>""") }
        s.append("</cols><sheetData>")
        all.forEachIndexed { r, row ->
            s.append("""<row r="${r + 1}">""")
            row.forEachIndexed { c, cell ->
                val ref = column(c) + (r + 1)
                val style = when {
                    r == 0 -> 1
                    cell is Cell.Number && cell.money -> 2
                    else -> 0
                }
                val styleAttr = if (style == 0) "" else """ s="$style""""
                when (cell) {
                    is Cell.Number -> s.append("""<c r="$ref"$styleAttr><v>${cell.text}</v></c>""")
                    is Cell.Text -> if (cell.text.isEmpty() && style == 0) Unit else
                        s.append("""<c r="$ref" t="inlineStr"$styleAttr><is><t xml:space="preserve">${escape(cell.text)}</t></is></c>""")
                }
            }
            s.append("</row>")
        }
        s.append("</sheetData>")
        if (width > 0) s.append("""<autoFilter ref="A1:${column(width - 1)}${all.size}"/>""")
        s.append("</worksheet>")
        return s.toString()
    }

    /** XML text: markup characters escaped, characters XML can't hold dropped. */
    fun escape(text: String): String {
        val s = StringBuilder(text.length)
        for (ch in text) {
            when {
                ch == '&' -> s.append("&amp;")
                ch == '<' -> s.append("&lt;")
                ch == '>' -> s.append("&gt;")
                ch == '"' -> s.append("&quot;")
                ch < ' ' && ch != '\t' && ch != '\n' && ch != '\r' -> Unit
                ch == '￾' || ch == '￿' -> Unit
                else -> s.append(ch)
            }
        }
        return s.toString()
    }

    private fun contentTypes(sheets: Int) = buildString {
        append(XML_HEADER)
        append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        append("""<Default Extension="xml" ContentType="application/xml"/>""")
        append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
        append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
        for (i in 1..sheets) {
            append("""<Override PartName="/xl/worksheets/sheet$i.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
        }
        append("</Types>")
    }

    private fun workbook(names: List<String>) = buildString {
        append(XML_HEADER)
        append("""<workbook xmlns="$MAIN_NS" xmlns:r="$REL_NS"><sheets>""")
        names.forEachIndexed { i, name -> append("""<sheet name="${escape(name)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""") }
        append("</sheets></workbook>")
    }

    private fun workbookRels(sheets: Int) = buildString {
        append(XML_HEADER)
        append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        for (i in 1..sheets) {
            append("""<Relationship Id="rId$i" Type="$REL_NS/worksheet" Target="worksheets/sheet$i.xml"/>""")
        }
        append("""<Relationship Id="rId${sheets + 1}" Type="$REL_NS/styles" Target="styles.xml"/>""")
        append("</Relationships>")
    }

    private const val XML_HEADER = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>"""
    private const val MAIN_NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val REL_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    private const val ROOT_RELS = XML_HEADER +
        """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
        """<Relationship Id="rId1" Type="$REL_NS/officeDocument" Target="xl/workbook.xml"/></Relationships>"""

    /** Style 0: plain. 1: header (bold white on blue). 2: money (0.00). */
    private const val STYLES = XML_HEADER +
        """<styleSheet xmlns="$MAIN_NS">""" +
        """<numFmts count="1"><numFmt numFmtId="164" formatCode="0.00"/></numFmts>""" +
        """<fonts count="2"><font><sz val="11"/><name val="Calibri"/></font>""" +
        """<font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font></fonts>""" +
        """<fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill>""" +
        """<fill><patternFill patternType="solid"><fgColor rgb="FF2F5597"/><bgColor indexed="64"/></patternFill></fill></fills>""" +
        """<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>""" +
        """<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""" +
        """<cellXfs count="3"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>""" +
        """<xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/>""" +
        """<xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/></cellXfs>""" +
        """<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>"""
}

/** Exports each collection as a sheet of an Excel workbook, with the columns of [ExportTable]. */
class XlsxExporter(
    private val repository: app.tcgcollectiontracker.domain.collection.CollectionRepository,
    games: app.tcgcollectiontracker.domain.game.CardGameRegistry,
    private val currency: suspend () -> String,
) : Exporter {
    override val format = ExportFormat.XLSX
    private val table = ExportTable(repository, games)

    override suspend fun export(collectionIds: List<String>, out: OutputStream) {
        val currency = currency()
        val sheets = collectionIds.mapNotNull { repository.collection(it) }.map { c ->
            XlsxWriter.Sheet(c.name, table.table(table.rows(c, currency), withCollection = false, currency))
        }
        XlsxWriter.write(sheets.ifEmpty { listOf(XlsxWriter.Sheet("Collection", table.table(emptyList(), false, currency))) }, out)
    }
}
