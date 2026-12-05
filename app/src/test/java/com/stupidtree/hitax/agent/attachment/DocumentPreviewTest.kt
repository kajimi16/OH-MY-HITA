package com.stupidtree.hitax.agent.attachment

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking

class DocumentPreviewTest {
    @get:Rule val temporary = TemporaryFolder()
    private val parser = DocumentTextParser()

    @Test fun wordKeepsTableCellsAndParagraphs() {
        val file = office("demo.docx", mapOf("word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>
          <w:p><w:r><w:t>Week One</w:t></w:r></w:p>
          <w:tbl><w:tr><w:tc><w:p><w:r><w:t>Topic</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Patterns</w:t></w:r></w:p></w:tc></w:tr></w:tbl>
          <w:p><w:r><w:t>Read the handout</w:t></w:r></w:p>
          </w:body></w:document>"""))
        val r = parser.preview(file, DocumentKind.DOCX) {}
        assertTrue(r.hasText)
        assertFalse(r.limited)
        assertTrue(r.text.lines().any { it.contains("Topic") && it.contains("|") && it.contains("Patterns") })
        assertTrue(r.text.lines().any { it == "Read the handout" })
    }

    @Test fun excelKeepsCoordinatesAndReportsSheetAndColumnLimits() {
        val sheets = (1..4).joinToString("") { """<sheet name="Sample $it"/>""" }
        val cells = ('A'..'Y').joinToString("") { """<c r="${it}9"><v>123</v></c>""" }
        val archive = mapOf("xl/workbook.xml" to "<workbook><sheets>$sheets</sheets></workbook>") +
            (1..4).associate { "xl/worksheets/sheet$it.xml" to "<worksheet><row r=\"9\">$cells</row></worksheet>" }
        val r = parser.preview(office("demo.xlsx", archive), DocumentKind.XLSX) {}
        assertTrue(r.hasText)
        assertTrue(r.limited)
        assertTrue(r.text.contains("第9行：A9: 123 | B9: 123"))
        assertTrue(r.text.contains("工作表3：Sample 3"))
        assertFalse(r.text.contains("Sample 4"))
        assertFalse(r.text.contains("U9:"))
    }

    @Test fun slideAndOverallTextLimitsAreExplicit() {
        val entries = (1..21).associate { n ->
            "ppt/slides/slide$n.xml" to """<sld><p><t>Slide $n</t></p></sld>"""
        }
        val r = parser.preview(office("demo.pptx", entries), DocumentKind.PPTX) {}
        assertTrue(r.text.contains("Slide 20"))
        assertFalse(r.text.contains("Slide 21"))
        assertTrue(r.limited)
        val longText = temporary.newFile("demo.txt").apply { writeText("a".repeat(6000)) }
        val plain = parser.preview(longText, DocumentKind.TEXT) {}
        assertTrue(plain.limited)
        assertTrue(plain.text.endsWith(DocumentTextParser.TRUNCATION))
        assertTrue(plain.text.length <= DocumentTextParser.MAX_TEXT + DocumentTextParser.TRUNCATION.length)
    }

    @Test fun classifiesOfficeProtectionDamageAndTextlessFilesWithoutLeakingErrors() = runBlocking {
        val magic = byteArrayOf(0xd0.toByte(), 0xcf.toByte(), 0x11, 0xe0.toByte(), 0xa1.toByte(), 0xb1.toByte(), 0x1a, 0xe1.toByte())
        val encrypted = magic + "EncryptionInfo".toByteArray(Charsets.UTF_16LE)
        val processor = ChatAttachmentProcessor(temporary.newFolder("cache"), parser) { error("not media") }
        suspend fun result(name: String, bytes: ByteArray) =
            processor.process(object : ChatAttachmentInput {
                override val displayName = name
                override fun open() = bytes.inputStream()
            }) as ChatAttachmentResult.Failure
        assertEquals(ChatAttachmentResult.Kind.ENCRYPTED, result("protected.xlsx", encrypted).kind)
        val malformed = result("wrong.docx", "not a ZIP".toByteArray())
        assertEquals(ChatAttachmentResult.Kind.PARSE, malformed.kind)
        assertNull(malformed.detail)
        assertEquals(ChatAttachmentResult.Kind.NO_TEXT, result("blank.txt", " \n\t".toByteArray()).kind)
    }

    private fun office(name: String, entries: Map<String, String>): File =
        temporary.newFile(name).also { file ->
            ZipOutputStream(file.outputStream()).use { zip ->
                entries.forEach { (path, text) ->
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(text.toByteArray())
                    zip.closeEntry()
                }
            }
        }
}
