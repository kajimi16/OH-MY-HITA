package com.stupidtree.hitax.agent.attachment

import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.IOException
import java.io.Writer
import java.util.Collections
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import kotlinx.coroutines.CancellationException
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2

class AttachmentExpandedLimitException : IOException("Expanded attachment limit exceeded")
internal class AttachmentParseException(cause: Exception) : IOException("Attachment parsing failed", cause)
internal class AttachmentPasswordRequired : IOException("Attachment is password protected")
internal data class DocumentPreview(val text: String, val hasText: Boolean, val limited: Boolean)

/** Format parsing has no URI, session or LiveData dependency. Every output is bounded while produced. */
class DocumentTextParser {
    internal fun parse(file: File, kind: DocumentKind, checkCancelled: () -> Unit): String =
        preview(file, kind, checkCancelled).text

    internal fun preview(file: File, kind: DocumentKind, checkCancelled: () -> Unit): DocumentPreview = try {
        checkCancelled()
        val output = BoundedDocumentText(checkCancelled)
        when (kind) {
            DocumentKind.TEXT -> {
                output.append("【文本文件】\n")
                file.bufferedReader(Charsets.UTF_8).use { reader ->
                    val buffer = CharArray(1024)
                    while (!output.truncated) {
                        checkCancelled()
                        val count = reader.read(buffer)
                        if (count < 0) break
                        output.appendContent(String(buffer, 0, count))
                    }
                }
            }
            DocumentKind.PDF -> parsePdf(file, output, checkCancelled)
            DocumentKind.DOCX -> {
                output.append("【Word文档】\n")
                readDocx(file, output, checkCancelled)
            }
            DocumentKind.XLSX -> parseExcel(file, output, checkCancelled)
            DocumentKind.PPTX -> parsePowerPoint(file, output, checkCancelled)
        }
        checkCancelled()
        DocumentPreview(output.finish(), output.hasText, output.hasLimit)
    } catch (password: AttachmentPasswordRequired) {
        throw password
    } catch (_: InvalidPasswordException) {
        throw AttachmentPasswordRequired()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (limit: AttachmentExpandedLimitException) {
        throw limit
    } catch (error: Exception) {
        checkCancelled()
        throw AttachmentParseException(error)
    }

    /** Reads actual expanded bytes before XML/POI object allocation, rather than trusting ZIP metadata. */
    internal fun validateOfficeArchive(file: File, checkCancelled: () -> Unit = {}) {
        // 密码保护的 Office OOXML 通常以 OLE 包装而非 ZIP 传输。
        file.inputStream().use { input ->
            val prefix = ByteArray(64 * 1024)
            var length = 0
            while (length < prefix.size) {
                checkCancelled()
                val count = input.read(prefix, length, prefix.size - length)
                if (count <= 0) break
                length += count
            }
            if (length >= OLE_MAGIC.size && prefix.copyOf(OLE_MAGIC.size).contentEquals(OLE_MAGIC)) {
                val names = String(prefix, 0, length, Charsets.UTF_16LE)
                if ("EncryptionInfo" in names || "EncryptedPackage" in names) throw AttachmentPasswordRequired()
                throw IOException("Office 文件不是支持的 OOXML 格式")
            }
        }
        var total = 0L
        var entries = 0
        ZipInputStream(file.inputStream()).use { zip ->
            val buffer = ByteArray(8192)
            while (true) {
                checkCancelled()
                zip.nextEntry ?: break
                if (++entries > MAX_ZIP_ENTRIES) throw AttachmentExpandedLimitException()
                var expanded = 0L
                while (true) {
                    checkCancelled()
                    val count = zip.read(buffer)
                    checkCancelled()
                    if (count < 0) break
                    expanded += count
                    total += count
                    if (expanded > MAX_ZIP_ENTRY_BYTES || total > MAX_ZIP_TOTAL_BYTES) throw AttachmentExpandedLimitException()
                }
                zip.closeEntry()
            }
        }
        if (entries == 0) throw IOException("Office文件格式无效")
    }

    internal fun parseDocx(file: File, checkCancelled: () -> Unit = {}): String =
        BoundedDocumentText(checkCancelled).apply { readDocx(file, this, checkCancelled) }.finish()

    private fun readDocx(file: File, output: BoundedDocumentText, checkCancelled: () -> Unit) {
        validateOfficeArchive(file, checkCancelled)
        ZipFile(file).use { zip ->
            val entry = zip.getEntry("word/document.xml") ?: throw IOException("Word 文件缺少正文")
            val handler = object : SecureXmlHandler(checkCancelled) {
                private var insideText = false
                private var cellDepth = 0
                override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                    checkCancelled()
                    if (uri !in WORD_NAMESPACES) return
                    when (localName) {
                        "t" -> insideText = true
                        "tc" -> cellDepth++
                        "tab" -> output.append(" ")
                        "br" -> output.append(if (cellDepth > 0) " " else "\n")
                    }
                }
                override fun characters(ch: CharArray, start: Int, length: Int) {
                    checkCancelled()
                    if (insideText) output.appendContent(String(ch, start, length))
                    if (output.truncated) throw TextLimitReached()
                }
                override fun endElement(uri: String?, localName: String?, qName: String?) {
                    if (uri !in WORD_NAMESPACES) return
                    when (localName) {
                        "t" -> insideText = false
                        "p" -> output.append(if (cellDepth > 0) " " else "\n")
                        "tc" -> { cellDepth = (cellDepth - 1).coerceAtLeast(0); output.append(" | ") }
                        "tr" -> output.append("\n")
                    }
                    if (output.truncated) throw TextLimitReached()
                }
            }
            try {
                zip.getInputStream(entry).use { parseXml(it, handler) }
            } catch (_: TextLimitReached) {
                // Bounded text cap reached; keep already captured content.
            }
        }
    }

    private fun parsePdf(file: File, output: BoundedDocumentText, checkCancelled: () -> Unit) {
        val memory = MemoryUsageSetting.setupTempFileOnly(64L * 1024 * 1024).setTempDir(file.parentFile)
        PDDocument.load(file, memory).use { document ->
            checkCancelled()
            if (document.isEncrypted) throw AttachmentPasswordRequired()
            val pages = document.numberOfPages
            output.append("【PDF文档】\n总页数：$pages\n")
            if (pages > MAX_PDF_PAGES) output.limit("PDF 仅解析前 $MAX_PDF_PAGES 页")
            val stripper = object : PDFTextStripper() {
                override fun writePageStart() {
                    checkCancelled()
                    output.append("\n第 ${currentPageNo} 页\n")
                }
            }.apply { startPage = 1; endPage = minOf(pages, MAX_PDF_PAGES); setSortByPosition(true) }
            val writer = object : Writer() {
                override fun write(buffer: CharArray, offset: Int, count: Int) {
                    output.appendContent(String(buffer, offset, count))
                    if (output.truncated) throw TextLimitReached()
                }
                override fun flush() = Unit
                override fun close() = Unit
            }
            try {
                stripper.writeText(document, writer)
            } catch (_: TextLimitReached) {
                // Bounded text cap reached; keep already captured content.
            }
        }
    }

    private fun parseExcel(file: File, output: BoundedDocumentText, checkCancelled: () -> Unit) {
        validateOfficeArchive(file, checkCancelled)
        ZipFile(file).use { zip ->
            val workbook = zip.getEntry("xl/workbook.xml") ?: throw IOException("Excel 文件缺少工作簿")
            val sheets = readWorkbookSheets(zip, workbook, checkCancelled)
            if (sheets.isEmpty()) throw IOException("Excel 文件没有工作表")
            val sharedStrings = readSharedStrings(zip, checkCancelled, output)
            output.append("【Excel表格】\n工作表数量：${sheets.size}\n")
            if (sheets.size > MAX_SHEETS) output.limit("Excel 仅解析前 $MAX_SHEETS 张工作表")
            val relationships = readWorkbookRelationships(zip, checkCancelled)
            sheets.take(MAX_SHEETS).forEachIndexed { index, info ->
                if (output.truncated) return@forEachIndexed
                val sheetPath = resolveOfficeTarget(relationships[info.relationshipId])
                    ?: "xl/worksheets/sheet${index + 1}.xml"
                val sheet = zip.getEntry(sheetPath) ?: throw IOException("Excel 文件缺少工作表")
                output.append("\n工作表${index + 1}：${info.name.take(100)}\n")
                readWorksheet(zip, sheet, sharedStrings, output, checkCancelled)
            }
        }
    }

    private fun parsePowerPoint(file: File, output: BoundedDocumentText, checkCancelled: () -> Unit) {
        validateOfficeArchive(file, checkCancelled)
        ZipFile(file).use { zip ->
            val slides = Collections.list(zip.entries())
                .mapNotNull { entry ->
                    val match = PPT_SLIDE_ENTRY.matchEntire(entry.name) ?: return@mapNotNull null
                    match.groupValues[1].toIntOrNull()?.let { it to entry }
                }.sortedBy { it.first }
            if (slides.isEmpty()) throw IOException("PowerPoint 文件缺少幻灯片")
            output.append("【PowerPoint演示文稿】\n幻灯片数量：${slides.size}\n")
            if (slides.size > MAX_SLIDES) output.limit("PowerPoint 仅解析前 $MAX_SLIDES 张幻灯片")
            for ((index, slide) in slides.take(MAX_SLIDES).withIndex()) {
                checkCancelled()
                output.append("\n幻灯片${index + 1}：\n")
                val handler = object : SecureXmlHandler(checkCancelled) {
                    private var insideText = false
                    private var cellDepth = 0
                    override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                        checkCancelled()
                        when (xmlName(localName, qName)) {
                            "t" -> insideText = true
                            "tc" -> cellDepth++
                        }
                    }
                    override fun characters(ch: CharArray, start: Int, length: Int) {
                        checkCancelled()
                        if (insideText) output.appendContent(String(ch, start, length))
                        if (output.truncated) throw TextLimitReached()
                    }
                    override fun endElement(uri: String?, localName: String?, qName: String?) {
                        when (xmlName(localName, qName)) {
                            "t" -> insideText = false
                            "p" -> output.append(if (cellDepth > 0) " " else "\n")
                            "tc" -> { cellDepth = (cellDepth - 1).coerceAtLeast(0); output.append(" | ") }
                            "tr" -> output.append("\n")
                        }
                        if (output.truncated) throw TextLimitReached()
                    }
                }
                try { zip.getInputStream(slide.second).use { parseXml(it, handler) } }
                catch (_: TextLimitReached) { break }
            }
        }
    }

    private fun readWorkbookSheets(zip: ZipFile, entry: java.util.zip.ZipEntry, checkCancelled: () -> Unit): List<WorkbookSheet> {
        val result = ArrayList<WorkbookSheet>()
        val handler = object : SecureXmlHandler(checkCancelled) {
            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                checkCancelled()
                if (xmlName(localName, qName) == "sheet") {
                    result += WorkbookSheet(attribute(attributes, "name").orEmpty(), attribute(attributes, "id").orEmpty())
                }
            }
        }
        zip.getInputStream(entry).use { parseXml(it, handler) }
        return result
    }

    private fun readWorkbookRelationships(zip: ZipFile, checkCancelled: () -> Unit): Map<String, String> {
        val entry = zip.getEntry("xl/_rels/workbook.xml.rels") ?: return emptyMap()
        val result = LinkedHashMap<String, String>()
        val handler = object : SecureXmlHandler(checkCancelled) {
            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                checkCancelled()
                if (xmlName(localName, qName) == "Relationship") {
                    val id = attribute(attributes, "Id") ?: attribute(attributes, "id")
                    val target = attribute(attributes, "Target") ?: attribute(attributes, "target")
                    if (!id.isNullOrEmpty() && !target.isNullOrEmpty()) result[id] = target
                }
            }
        }
        zip.getInputStream(entry).use { parseXml(it, handler) }
        return result
    }

    private fun readSharedStrings(
        zip: ZipFile, checkCancelled: () -> Unit, output: BoundedDocumentText,
    ): List<String> {
        val entry = zip.getEntry("xl/sharedStrings.xml") ?: return emptyList()
        val result = ArrayList<String>()
        var current: StringBuilder? = null
        var insideText = false
        var retainedChars = 0
        val handler = object : SecureXmlHandler(checkCancelled) {
            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                checkCancelled()
                when (xmlName(localName, qName)) {
                    "si" -> {
                        if (result.size >= MAX_SHARED_STRINGS || retainedChars >= MAX_SHARED_CHARS) {
                            output.limit("超出预览上限的 Excel 共享文本未读取")
                            throw WorksheetLimitReached()
                        }
                        current = StringBuilder()
                    }
                    "t" -> if (current != null) insideText = true
                }
            }
            override fun characters(ch: CharArray, start: Int, length: Int) {
                checkCancelled()
                if (!insideText) return
                val value = current ?: return
                val remaining = MAX_CELL_CHARS - value.length
                if (remaining > 0) value.append(ch, start, minOf(length, remaining))
                if (length > remaining) output.limit("超长 Excel 单元格已截断")
            }
            override fun endElement(uri: String?, localName: String?, qName: String?) {
                when (xmlName(localName, qName)) {
                    "t" -> insideText = false
                    "si" -> current?.let { retainedChars += it.length; result += it.toString(); current = null }
                }
            }
        }
        try {
            zip.getInputStream(entry).use { parseXml(it, handler) }
        } catch (_: WorksheetLimitReached) {
            // Stop once shared strings cap is reached.
        }
        return result
    }

    private fun readWorksheet(
        zip: ZipFile,
        entry: java.util.zip.ZipEntry,
        sharedStrings: List<String>,
        output: BoundedDocumentText,
        checkCancelled: () -> Unit,
    ) {
        var rowNumber = 0
        var rowLabel = 0
        var cellCount = 0
        var currentCell: ExcelCellCapture? = null
        var currentRow: ArrayList<ExcelCell>? = null
        var inValue = false
        var inFormula = false
        var inInlineText = false
        val handler = object : SecureXmlHandler(checkCancelled) {
            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                checkCancelled()
                when (xmlName(localName, qName)) {
                    "row" -> {
                        if (rowNumber >= MAX_ROWS) {
                            output.limit("Excel 每张工作表仅解析前 $MAX_ROWS 行")
                            throw WorksheetLimitReached()
                        }
                        rowNumber++
                        rowLabel = attribute(attributes, "r")?.toIntOrNull()?.takeIf { it > 0 } ?: rowNumber
                        cellCount = 0
                        currentRow = ArrayList()
                    }
                    "c" -> {
                        currentCell = if (++cellCount <= MAX_COLUMNS) {
                            ExcelCellCapture(
                                attribute(attributes, "r")?.takeIf { CELL_REF.matches(it) },
                                attribute(attributes, "t"), StringBuilder(), StringBuilder(),
                            )
                        } else {
                            output.limit("Excel 每行仅解析前 $MAX_COLUMNS 个单元格")
                            null
                        }
                        inValue = false
                        inFormula = false
                        inInlineText = false
                    }
                    "v" -> if (currentCell != null) inValue = true
                    "f" -> if (currentCell != null) inFormula = true
                    "is" -> if (currentCell != null) inInlineText = true
                    "t" -> if (inInlineText) inValue = true
                }
            }
            override fun characters(ch: CharArray, start: Int, length: Int) {
                checkCancelled()
                val cell = currentCell ?: return
                val target = when {
                    inFormula -> cell.formula
                    inValue -> cell.value
                    else -> null
                } ?: return
                val remaining = MAX_CELL_CHARS - target.length
                if (remaining > 0) target.append(ch, start, minOf(length, remaining))
                if (length > remaining) output.limit("超长 Excel 单元格已截断")
            }
            override fun endElement(uri: String?, localName: String?, qName: String?) {
                when (xmlName(localName, qName)) {
                    "v" -> inValue = false
                    "f" -> inFormula = false
                    "t" -> if (inInlineText) inValue = false
                    "is" -> inInlineText = false
                    "c" -> {
                        val cell = currentCell ?: return
                        currentRow?.add(cell.toCell(sharedStrings))
                        currentCell = null
                    }
                    "row" -> {
                        val row = currentRow.orEmpty().filter { it.value.isNotBlank() }
                        if (row.isNotEmpty()) {
                            output.append("第${rowLabel}行：")
                            row.forEachIndexed { index, cell ->
                                if (index != 0) output.append(" | ")
                                cell.reference?.let { output.append("$it: ") }
                                output.appendContent(cell.value)
                            }
                            output.append("\n")
                        }
                        if (output.truncated) throw WorksheetLimitReached()
                        currentRow = null
                    }
                }
            }
        }
        try {
            zip.getInputStream(entry).use { parseXml(it, handler) }
        } catch (_: WorksheetLimitReached) {
            // The bounded row marker has already been emitted.
        }
    }

    private fun parseXml(input: java.io.InputStream, handler: SecureXmlHandler) {
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = true
            setFeatureIfSupported("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeatureIfSupported("http://xml.org/sax/features/external-general-entities", false)
            setFeatureIfSupported("http://xml.org/sax/features/external-parameter-entities", false)
            setFeatureIfSupported("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        }
        val reader = factory.newSAXParser().xmlReader
        reader.contentHandler = handler
        reader.entityResolver = handler
        reader.errorHandler = handler
        try {
            reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
        } catch (_: SAXException) {
            // Optional lexical-handler property is not supported by all XML parsers.
        }
        reader.parse(InputSource(input))
    }

    companion object {
        internal const val MAX_ZIP_ENTRY_BYTES = 8 * 1024 * 1024L
        internal const val MAX_ZIP_TOTAL_BYTES = 32 * 1024 * 1024L
        internal const val MAX_ZIP_ENTRIES = 1000
        internal const val MAX_PDF_PAGES = 10
        internal const val MAX_SHEETS = 3
        internal const val MAX_SLIDES = 20
        private const val MAX_ROWS = 100
        private const val MAX_COLUMNS = 20
        private const val MAX_CELL_CHARS = 800
        private const val MAX_SHARED_STRINGS = 16_000
        private const val MAX_SHARED_CHARS = 512 * 1024
        private val CELL_REF = Regex("[A-Z]{1,3}[0-9]{1,7}")
        private val OLE_MAGIC = byteArrayOf(0xd0.toByte(), 0xcf.toByte(), 0x11, 0xe0.toByte(), 0xa1.toByte(), 0xb1.toByte(), 0x1a, 0xe1.toByte())
        private val WORD_NAMESPACES = setOf(
            "http://schemas.openxmlformats.org/wordprocessingml/2006/main",
            "http://purl.oclc.org/ooxml/wordprocessingml/main",
        )
        internal const val MAX_TEXT = 5000
        internal const val TRUNCATION = "\n\n...(内容过长，仅显示前5000字)"
        private val PPT_SLIDE_ENTRY = Regex("ppt/slides/slide(\\d+)\\.xml")
    }
}

private class TextLimitReached : SAXException()
private class WorksheetLimitReached : SAXException()

private data class WorkbookSheet(val name: String, val relationshipId: String)

private data class ExcelCell(val reference: String?, val value: String)

private class ExcelCellCapture(
    private val reference: String?,
    private val type: String?,
    val value: StringBuilder,
    val formula: StringBuilder,
) {
    fun toCell(sharedStrings: List<String>): ExcelCell {
        val raw = value.toString()
        val resolved = when (type) {
            "s" -> raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) ?: "[共享文本未读取]" }.orEmpty()
            "b" -> if (raw == "1") "true" else "false"
            "inlineStr", "str" -> raw
            else -> raw.ifEmpty { if (formula.isNotEmpty()) "公式：$formula" else "" }
        }
        return ExcelCell(reference, resolved)
    }
}

private abstract class SecureXmlHandler(protected val checkCancelled: () -> Unit) : DefaultHandler2() {
    override fun startDTD(name: String?, publicId: String?, systemId: String?) {
        throw SAXException("不支持包含DTD的文档")
    }

    override fun resolveEntity(publicId: String?, systemId: String?): InputSource {
        throw SAXException("不支持外部实体")
    }

    override fun characters(ch: CharArray, start: Int, length: Int) {
        checkCancelled()
    }
}

private fun xmlName(localName: String?, qName: String?): String =
    localName?.takeIf { it.isNotEmpty() } ?: qName.orEmpty().substringAfter(':')

private fun attribute(attributes: Attributes?, name: String): String? {
    if (attributes == null) return null
    for (index in 0 until attributes.length) {
        val local = attributes.getLocalName(index)
        val qualified = attributes.getQName(index)
        if (local == name || qualified == name || qualified.substringAfter(':') == name) {
            return attributes.getValue(index)
        }
    }
    return null
}

private fun resolveOfficeTarget(target: String?): String? {
    if (target.isNullOrBlank()) return null
    val initial = if (target.startsWith('/')) target.drop(1) else "xl/$target"
    val path = java.util.ArrayDeque<String>()
    initial.split('/').forEach { part ->
        when (part) {
            "", "." -> Unit
            ".." -> if (path.isNotEmpty()) path.removeLast()
            else -> path.addLast(part)
        }
    }
    return path.joinToString("/")
}

private fun SAXParserFactory.setFeatureIfSupported(name: String, value: Boolean) {
    try {
        setFeature(name, value)
    } catch (_: Exception) {
        // Android XML parser implementations differ in the optional feature set.
    }
}

private class BoundedDocumentText(private val checkCancelled: () -> Unit) {
    private val value = StringBuilder()
    private val limits = linkedSetOf<String>()
    var truncated = false
        private set
    var hasText = false
        private set
    val hasLimit: Boolean get() = truncated || limits.isNotEmpty()
    fun limit(message: String) { limits += message }
    fun appendContent(text: String) {
        if (text.isNotBlank()) hasText = true
        append(text)
    }
    fun append(text: String) {
        checkCancelled()
        val remaining = DocumentTextParser.MAX_TEXT - value.length
        value.append(text.take(remaining))
        if (text.length > remaining) truncated = true
    }
    fun finish(): String = buildString {
        append(value.toString().trimEnd())
        if (truncated) append(DocumentTextParser.TRUNCATION)
        if (limits.isNotEmpty()) append("\n\n【部分预览】").append(limits.joinToString("；"))
    }
}
