@file:android.annotation.SuppressLint("ExifInterface", "UseKtx")

package io.github.peter5235252.manyfold.data

import android.annotation.SuppressLint
import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

class AttachmentException(message: String) : Exception(message)

/**
 * Imports files through SAF/share intents into app-private storage and turns
 * them into a bounded, provider-friendly representation. All methods do disk
 * and bitmap work and must be called off the main thread.
 */
@SuppressLint("ExifInterface", "UseKtx")
class AttachmentStore(context: Context) {

    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, "attachments").apply { mkdirs() }

    fun import(uri: Uri): Attachment {
        val resolver = appContext.contentResolver
        val name = displayName(resolver, uri)
        val mime = resolver.getType(uri).orEmpty().lowercase()
        val ext = name.substringAfterLast('.', "").lowercase()
        val kind = classify(mime, ext)
        val id = UUID.randomUUID().toString()
        val temp = File(dir, "$id.import")
        try {
            return when (kind) {
                AttachmentKind.IMAGE -> importImage(uri, name, id, temp)
                AttachmentKind.PDF -> importPdf(uri, name, id, temp)
                AttachmentKind.OFFICE -> importOffice(uri, name, mime, ext, id, temp)
                AttachmentKind.TEXT -> importText(uri, name, mime, id, temp)
                AttachmentKind.GITHUB -> throw AttachmentException("Unsupported attachment.")
            }
        } catch (error: AttachmentException) {
            temp.delete()
            throw error
        } catch (_: Throwable) {
            temp.delete()
            throw AttachmentException("Could not read $name.")
        } finally {
            prune()
        }
    }

    fun createContext(name: String, text: String, kind: AttachmentKind = AttachmentKind.GITHUB): Attachment {
        val id = UUID.randomUUID().toString()
        val file = File(dir, "$id.txt")
        val clean = text.trim().take(MAX_TEXT_CHARS)
        file.writeText(clean)
        return Attachment(
            id = id,
            name = name,
            mime = "text/markdown",
            sizeBytes = clean.toByteArray(Charsets.UTF_8).size.toLong(),
            kind = kind,
            localPath = file.absolutePath,
        )
    }

    fun deleteAttachment(attachment: Attachment) {
        val paths = setOfNotNull(attachment.localPath, attachment.previewPath)
        for (path in paths) {
            val file = File(path)
            if (file.absolutePath.startsWith(dir.absolutePath)) file.delete()
        }
    }

    fun deleteAttachments(attachments: List<Attachment>) {
        attachments.forEach(::deleteAttachment)
    }

    private fun importImage(uri: Uri, name: String, id: String, temp: File): Attachment {
        copyLimited(uri, temp, MAX_SOURCE_IMAGE_BYTES)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(temp.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw AttachmentException("Could not decode this image.")
        }
        var sample = 1
        while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > MAX_IMAGE_DIM * 2) {
            sample *= 2
        }
        val decoded = BitmapFactory.decodeFile(
            temp.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: throw AttachmentException("Could not decode this image.")
        val orientation = runCatching {
            ExifInterface(temp.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val oriented = applyOrientation(decoded, orientation)
        if (oriented !== decoded) decoded.recycle()
        var scaled = scaleDown(oriented, MAX_IMAGE_DIM)
        if (scaled !== oriented) oriented.recycle()

        var quality = 84
        var bytes: ByteArray
        while (true) {
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
            bytes = out.toByteArray()
            if (bytes.size <= MAX_PROCESSED_IMAGE_BYTES || (quality <= 58 && maxOf(scaled.width, scaled.height) <= 900)) break
            if (quality > 62) {
                quality -= 10
            } else {
                val smaller = scaleDown(scaled, maxOf(640, minOf(scaled.width, scaled.height) * 3 / 4))
                if (smaller !== scaled) {
                    scaled.recycle()
                    scaled = smaller
                }
                quality = 72
                if (maxOf(scaled.width, scaled.height) <= 640) {
                    val out2 = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 60, out2)
                    bytes = out2.toByteArray()
                    break
                }
            }
        }
        scaled.recycle()
        temp.delete()
        val outFile = File(dir, "$id.jpg")
        outFile.writeBytes(bytes)
        return Attachment(
            id = id,
            name = name,
            mime = "image/jpeg",
            sizeBytes = outFile.length(),
            kind = AttachmentKind.IMAGE,
            localPath = outFile.absolutePath,
            previewPath = outFile.absolutePath,
        )
    }

    private fun importPdf(uri: Uri, name: String, id: String, temp: File): Attachment {
        copyLimited(uri, temp, MAX_PDF_BYTES)
        val pdf = File(dir, "$id.pdf")
        if (!temp.renameTo(pdf)) {
            temp.copyTo(pdf, overwrite = true)
            temp.delete()
        }
        var pageCount: Int? = null
        var preview: File? = null
        runCatching {
            ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { renderer ->
                    pageCount = renderer.pageCount
                    if (renderer.pageCount > 0) {
                        renderer.openPage(0).use { page ->
                            val targetWidth = minOf(720, maxOf(page.width, 1))
                            val targetHeight = maxOf(1, (targetWidth.toLong() * page.height / maxOf(page.width, 1)).toInt())
                            val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                            bitmap.eraseColor(android.graphics.Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val out = File(dir, "${id}_preview.jpg")
                            FileOutputStream(out).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 78, it) }
                            bitmap.recycle()
                            preview = out
                        }
                    }
                }
            }
        }
        return Attachment(
            id = id,
            name = name,
            mime = "application/pdf",
            sizeBytes = pdf.length(),
            kind = AttachmentKind.PDF,
            localPath = pdf.absolutePath,
            previewPath = preview?.absolutePath,
            pageCount = pageCount,
        )
    }

    private fun importOffice(uri: Uri, name: String, mime: String, ext: String, id: String, temp: File): Attachment {
        copyLimited(uri, temp, MAX_OFFICE_BYTES)
        val originalSize = temp.length()
        val text = OfficeExtractor.extract(temp, ext)
        if (text.isBlank()) throw AttachmentException("No readable text found in $name.")
        val outFile = File(dir, "$id.txt")
        outFile.writeText(text.take(MAX_TEXT_CHARS))
        temp.delete()
        return Attachment(
            id = id,
            name = name,
            mime = mime.ifBlank { "application/vnd.openxmlformats-officedocument" },
            sizeBytes = originalSize,
            kind = AttachmentKind.OFFICE,
            localPath = outFile.absolutePath,
        )
    }

    private fun importText(uri: Uri, name: String, mime: String, id: String, temp: File): Attachment {
        copyLimited(uri, temp, MAX_TEXT_SOURCE_BYTES)
        val raw = temp.readBytes()
        val clean = raw.take(MAX_TEXT_READ_BYTES).toByteArray()
        if (clean.any { it == 0.toByte() }) {
            throw AttachmentException("This looks like a binary file, not text.")
        }
        var text = String(clean, Charsets.UTF_8).removePrefix("\uFEFF")
        if (text.length > MAX_TEXT_CHARS) {
            text = text.take(MAX_TEXT_CHARS) + "\n\n[Truncated: file is larger than the context limit.]"
        }
        if (text.isBlank()) throw AttachmentException("$name is empty.")
        val outFile = File(dir, "$id.txt")
        outFile.writeText(text)
        temp.delete()
        return Attachment(
            id = id,
            name = name,
            mime = mime.ifBlank { "text/plain" },
            sizeBytes = raw.size.toLong(),
            kind = AttachmentKind.TEXT,
            localPath = outFile.absolutePath,
        )
    }

    private fun copyLimited(uri: Uri, target: File, maxBytes: Long) {
        val input = appContext.contentResolver.openInputStream(uri)
            ?: throw AttachmentException("Could not open the selected file.")
        input.use { source ->
            FileOutputStream(target).use { out ->
                val buffer = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val read = source.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        throw AttachmentException("File is too large (limit ${maxBytes / (1024 * 1024)} MB).")
                    }
                    out.write(buffer, 0, read)
                }
            }
        }
    }

    private fun displayName(resolver: ContentResolver, uri: Uri): String {
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val value = cursor.getString(0)
                    if (!value.isNullOrBlank()) return value
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Attachment"
    }

    private fun prune() {
        val files = dir.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_TOTAL_STORAGE_BYTES) return
        val oldest = files.sortedBy { it.lastModified() }
        for (file in oldest) {
            if (total <= MAX_TOTAL_STORAGE_BYTES * 3 / 4) break
            total -= file.length()
            file.delete()
        }
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun scaleDown(bitmap: Bitmap, maxDim: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / longest
        val width = maxOf(1, (bitmap.width * ratio).toInt())
        val height = maxOf(1, (bitmap.height * ratio).toInt())
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }

    companion object {
        const val MAX_TEXT_CHARS = 60_000
        const val MAX_TEXT_READ_BYTES = 512 * 1024
        private const val MAX_TEXT_SOURCE_BYTES = 2L * 1024 * 1024
        private const val MAX_SOURCE_IMAGE_BYTES = 32L * 1024 * 1024
        private const val MAX_PROCESSED_IMAGE_BYTES = 4 * 1024 * 1024
        private const val MAX_PDF_BYTES = 10L * 1024 * 1024
        private const val MAX_OFFICE_BYTES = 15L * 1024 * 1024
        private const val MAX_IMAGE_DIM = 1568
        private const val MAX_TOTAL_STORAGE_BYTES = 80L * 1024 * 1024

        fun classify(mime: String, ext: String): AttachmentKind = when {
            mime.startsWith("image/") || ext in IMAGE_EXTENSIONS -> AttachmentKind.IMAGE
            mime == "application/pdf" || ext == "pdf" -> AttachmentKind.PDF
            ext in OFFICE_EXTENSIONS || mime in OFFICE_MIMES -> AttachmentKind.OFFICE
            mime.startsWith("text/") || mime.contains("json") || mime.contains("xml") || ext in TEXT_EXTENSIONS ->
                AttachmentKind.TEXT
            else -> throw AttachmentException(
                "Unsupported file type. Attach images, PDF, text/code, or .docx/.xlsx/.pptx files.",
            )
        }

        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
        private val OFFICE_EXTENSIONS = setOf("docx", "xlsx", "pptx")
        private val OFFICE_MIMES = setOf(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        )
        private val TEXT_EXTENSIONS = setOf(
            "txt", "md", "markdown", "csv", "tsv", "json", "jsonl", "xml", "yaml", "yml", "toml", "ini",
            "conf", "cfg", "properties", "gradle", "kts", "kt", "java", "py", "js", "jsx", "ts", "tsx",
            "c", "h", "cpp", "hpp", "cc", "cs", "go", "rs", "rb", "php", "sh", "bash", "zsh", "sql",
            "html", "htm", "css", "scss", "less", "log", "rst", "tex", "bat", "ps1", "swift", "dart", "lua",
        )
    }
}

/** Dependency-free OOXML text extraction for .docx, .xlsx and .pptx files. */
object OfficeExtractor {

    fun extract(file: File, extension: String): String {
        val ext = extension.lowercase().ifBlank { file.extension.lowercase() }
        val result = when (ext) {
            "docx" -> extractDocx(file)
            "xlsx" -> extractXlsx(file)
            "pptx" -> extractPptx(file)
            else -> throw AttachmentException("Unsupported Office format. Use .docx, .xlsx or .pptx.")
        }
        return cleanText(result).take(AttachmentStore.MAX_TEXT_CHARS)
    }

    private fun extractDocx(file: File): String = ZipFile(file).use { zip ->
        val entry = zip.getEntry("word/document.xml")
            ?: throw AttachmentException("This .docx file has no document body.")
        val xml = readEntryLimited(zip, entry)
        val doc = parseXml(xml)
        val out = StringBuilder()
        val nodes = doc.getElementsByTagName("w:p")
        for (i in 0 until nodes.length) {
            val p = nodes.item(i) as? Element ?: continue
            val texts = p.getElementsByTagName("w:t")
            val line = buildString {
                val tabs = p.getElementsByTagName("w:tab")
                var textIndex = 0
                for (j in 0 until p.childNodes.length) {
                    val child = p.childNodes.item(j)
                    when {
                        child.nodeName == "w:r" -> {
                            val runTexts = (child as? Element)?.getElementsByTagName("w:t")
                            if (runTexts != null) {
                                for (k in 0 until runTexts.length) append(runTexts.item(k).textContent.orEmpty())
                            }
                            if ((child as? Element)?.getElementsByTagName("w:tab")?.length ?: 0 > 0) append('\t')
                            if ((child as? Element)?.getElementsByTagName("w:br")?.length ?: 0 > 0) append('\n')
                        }
                    }
                }
                if (isEmpty() && texts.length > 0) {
                    for (k in 0 until texts.length) append(texts.item(k).textContent.orEmpty())
                }
                if (tabs.length > 0 && !contains('\t')) append('\t')
            }.trim()
            if (line.isNotEmpty()) out.append(line).append('\n')
            if (out.length > AttachmentStore.MAX_TEXT_CHARS * 2) return out.toString()
        }
        // Header/footer text is useful context and cheap to include.
        for (name in zip.entries().asSequence().map { it.name }.filter {
            it.matches(Regex("word/(header|footer)\\d+\\.xml"))
        }.sorted()) {
            val part = parseXml(readEntryLimited(zip, zip.getEntry(name)!!))
            val texts = part.getElementsByTagName("w:t")
            val line = buildString {
                for (i in 0 until texts.length) append(texts.item(i).textContent.orEmpty())
            }.trim()
            if (line.isNotEmpty()) out.append('\n').append(line).append('\n')
        }
        out.toString()
    }

    private fun extractPptx(file: File): String = ZipFile(file).use { zip ->
        val slides = zip.entries().asSequence()
            .filter { it.name.matches(Regex("ppt/slides/slide\\d+\\.xml")) }
            .sortedBy { Regex("(\\d+)").find(it.name)?.groupValues?.get(1)?.toIntOrNull() ?: 0 }
            .toList()
        if (slides.isEmpty()) throw AttachmentException("This .pptx file has no slides.")
        val out = StringBuilder()
        slides.forEachIndexed { index, entry ->
            val doc = parseXml(readEntryLimited(zip, entry))
            val texts = doc.getElementsByTagName("a:t")
            val slideText = buildString {
                for (i in 0 until texts.length) {
                    val value = texts.item(i).textContent.orEmpty().trim()
                    if (value.isNotEmpty()) append(value).append('\n')
                }
            }.trim()
            if (slideText.isNotEmpty()) {
                out.append("--- Slide ${index + 1} ---\n").append(slideText).append("\n\n")
            }
        }
        out.toString()
    }

    private fun extractXlsx(file: File): String = ZipFile(file).use { zip ->
        val shared = ArrayList<String>()
        zip.getEntry("xl/sharedStrings.xml")?.let { entry ->
            val doc = parseXml(readEntryLimited(zip, entry))
            val items = doc.getElementsByTagName("si")
            for (i in 0 until items.length) {
                val texts = (items.item(i) as? Element)?.getElementsByTagName("t") ?: continue
                val value = buildString {
                    for (j in 0 until texts.length) append(texts.item(j).textContent.orEmpty())
                }
                shared.add(value)
            }
        }
        val sheets = zip.entries().asSequence()
            .filter { it.name.matches(Regex("xl/worksheets/sheet\\d+\\.xml")) }
            .sortedBy { Regex("(\\d+)").find(it.name)?.groupValues?.get(1)?.toIntOrNull() ?: 0 }
            .toList()
        if (sheets.isEmpty()) throw AttachmentException("This .xlsx file has no worksheets.")
        val out = StringBuilder()
        sheets.forEachIndexed { index, entry ->
            val doc = parseXml(readEntryLimited(zip, entry))
            val rows = doc.getElementsByTagName("row")
            val sheetText = StringBuilder()
            for (r in 0 until rows.length) {
                val row = rows.item(r) as? Element ?: continue
                val cells = row.getElementsByTagName("c")
                val values = ArrayList<String>()
                for (c in 0 until cells.length) {
                    val cell = cells.item(c) as? Element ?: continue
                    val type = cell.getAttribute("t")
                    val value = when (type) {
                        "s" -> {
                            val v = cell.getElementsByTagName("v").item(0)?.textContent?.trim()?.toIntOrNull()
                            if (v != null && v in shared.indices) shared[v] else ""
                        }
                        "inlineStr" -> {
                            val ts = cell.getElementsByTagName("t")
                            buildString { for (j in 0 until ts.length) append(ts.item(j).textContent.orEmpty()) }
                        }
                        else -> cell.getElementsByTagName("v").item(0)?.textContent.orEmpty()
                    }
                    values.add(value.trim())
                }
                if (values.any { it.isNotEmpty() }) {
                    sheetText.append(values.joinToString("\t")).append('\n')
                }
            }
            if (sheetText.isNotBlank()) {
                out.append("--- Sheet ${index + 1} ---\n").append(sheetText).append('\n')
            }
        }
        out.toString()
    }

    private fun readEntryLimited(zip: ZipFile, entry: java.util.zip.ZipEntry): ByteArray {
        if (entry.size > MAX_XML_ENTRY_BYTES) throw AttachmentException("Office document part is too large.")
        zip.getInputStream(entry).use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > MAX_XML_ENTRY_BYTES) throw AttachmentException("Office document part is too large.")
                out.write(buffer, 0, read)
            }
            return out.toByteArray()
        }
    }

    private fun parseXml(bytes: ByteArray): org.w3c.dom.Document {
        val factory = DocumentBuilderFactory.newInstance()
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { factory.isExpandEntityReferences = false }
        val builder = factory.newDocumentBuilder()
        builder.setEntityResolver { _, _ -> org.xml.sax.InputSource(ByteArrayInputStream(ByteArray(0))) }
        return builder.parse(ByteArrayInputStream(bytes))
    }

    private fun cleanText(raw: String): String {
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n')
            .split('\n')
            .map { it.replace(Regex(" +"), " ").trim() }
        val out = StringBuilder()
        var blank = 0
        for (line in lines) {
            if (line.isEmpty()) {
                blank++
                if (blank <= 1 && out.isNotEmpty()) out.append('\n')
            } else {
                blank = 0
                out.append(line).append('\n')
            }
        }
        return out.toString().trim()
    }

    private const val MAX_XML_ENTRY_BYTES = 12 * 1024 * 1024
}
