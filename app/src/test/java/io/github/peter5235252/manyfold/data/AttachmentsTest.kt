package io.github.peter5235252.manyfold.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class AttachmentsTest {

    @Test
    fun `classify covers images pdf office and text`() {
        assertEquals(AttachmentKind.IMAGE, AttachmentStore.classify("image/png", "png"))
        assertEquals(AttachmentKind.IMAGE, AttachmentStore.classify("application/octet-stream", "jpg"))
        assertEquals(AttachmentKind.PDF, AttachmentStore.classify("application/pdf", "pdf"))
        assertEquals(
            AttachmentKind.OFFICE,
            AttachmentStore.classify(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "docx",
            ),
        )
        assertEquals(AttachmentKind.TEXT, AttachmentStore.classify("text/plain", "txt"))
        assertEquals(AttachmentKind.TEXT, AttachmentStore.classify("application/octet-stream", "kt"))
        assertThrows(AttachmentException::class.java) {
            AttachmentStore.classify("application/x-msdownload", "exe")
        }
    }

    @Test
    fun `extracts docx paragraphs and tables`() {
        val file = tempZip(
            "test.docx",
            mapOf(
                "word/document.xml" to """
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:body>
                        <w:p><w:r><w:t>Quarterly report</w:t></w:r></w:p>
                        <w:p><w:r><w:t>Revenue grew 12%.</w:t></w:r></w:p>
                      </w:body>
                    </w:document>
                """.trimIndent(),
            ),
        )
        val text = OfficeExtractor.extract(file, "docx")
        assertTrue(text.contains("Quarterly report"))
        assertTrue(text.contains("Revenue grew 12%."))
    }

    @Test
    fun `extracts xlsx shared strings and sheet values`() {
        val file = tempZip(
            "test.xlsx",
            mapOf(
                "xl/sharedStrings.xml" to """
                    <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <si><t>Item</t></si><si><t>Count</t></si><si><t>Apples</t></si>
                    </sst>
                """.trimIndent(),
                "xl/worksheets/sheet1.xml" to """
                    <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <sheetData>
                        <row><c t="s"><v>0</v></c><c t="s"><v>1</v></c></row>
                        <row><c t="s"><v>2</v></c><c><v>42</v></c></row>
                      </sheetData>
                    </worksheet>
                """.trimIndent(),
            ),
        )
        val text = OfficeExtractor.extract(file, "xlsx")
        assertTrue(text.contains("Sheet 1"))
        assertTrue(text.contains("Item\tCount"))
        assertTrue(text.contains("Apples\t42"))
    }

    @Test
    fun `extracts pptx slide text in slide order`() {
        val file = tempZip(
            "test.pptx",
            mapOf(
                "ppt/slides/slide2.xml" to """<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><a:t>Second slide</a:t></p:sld>""",
                "ppt/slides/slide1.xml" to """<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><a:t>First slide</a:t></p:sld>""",
            ),
        )
        val text = OfficeExtractor.extract(file, "pptx")
        assertTrue(text.indexOf("First slide") < text.indexOf("Second slide"))
        assertTrue(text.contains("Slide 1"))
        assertTrue(text.contains("Slide 2"))
    }

    private fun tempZip(name: String, entries: Map<String, String>): File {
        val file = File.createTempFile("manyfold_$name", ".tmp")
        file.deleteOnExit()
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            entries.forEach { (entryName, content) ->
                zip.putNextEntry(ZipEntry(entryName))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return file
    }
}
