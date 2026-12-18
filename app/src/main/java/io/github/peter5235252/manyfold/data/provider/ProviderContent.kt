package io.github.peter5235252.manyfold.data.provider

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import io.github.peter5235252.manyfold.data.Attachment
import io.github.peter5235252.manyfold.data.AttachmentKind
import io.github.peter5235252.manyfold.data.ChatMessage
import io.github.peter5235252.manyfold.data.Role
import io.github.peter5235252.manyfold.data.providerContent
import java.io.ByteArrayOutputStream
import java.io.File

/** Text attachments are extracted into app-private text files at import time. */
internal fun Attachment.extractedText(): String? {
    if (kind !in setOf(AttachmentKind.TEXT, AttachmentKind.OFFICE, AttachmentKind.GITHUB)) return null
    val file = File(localPath)
    if (!file.isFile) return null
    return runCatching { file.readText().take(60_000) }.getOrNull()
}

internal fun Attachment.imageBytes(): ByteArray? {
    if (kind != AttachmentKind.IMAGE) return null
    val file = File(localPath)
    if (!file.isFile || file.length() > 8L * 1024 * 1024) return null
    return runCatching { file.readBytes() }.getOrNull()
}

internal fun Attachment.pdfBytes(): ByteArray? {
    if (kind != AttachmentKind.PDF) return null
    val file = File(localPath)
    if (!file.isFile || file.length() > 10L * 1024 * 1024) return null
    return runCatching { file.readBytes() }.getOrNull()
}

/**
 * Extra text for text-like attachments. Image/PDF attachments are sent as
 * native multimodal blocks by capable adapters; this helper carries the text
 * attachments (text, Office, GitHub context) for every provider.
 */
internal fun ChatMessage.providerTextWithAttachments(): String {
    val base = providerContent()
    val extra = attachments.mapNotNull { attachment ->
        val text = attachment.extractedText() ?: return@mapNotNull null
        val label = when (attachment.kind) {
            AttachmentKind.GITHUB -> "GitHub context"
            AttachmentKind.OFFICE -> "Attached document"
            else -> "Attached file"
        }
        "\n\n[$label: ${attachment.name}]\n$text"
    }
    return (base + extra.joinToString("")).trim()
}

internal fun ChatMessage.textLikeContentProvided(): String {
    val base = providerContent()
    val extra = attachments.mapNotNull { attachment ->
        when (attachment.kind) {
            AttachmentKind.IMAGE, AttachmentKind.PDF -> null
            else -> attachment.extractedText()?.let { text ->
                val label = when (attachment.kind) {
                    AttachmentKind.GITHUB -> "GitHub context"
                    AttachmentKind.OFFICE -> "Attached document"
                    else -> "Attached file"
                }
                "\n\n[$label: ${attachment.name}]\n$text"
            }
        }
    }
    return (base + extra.joinToString("")).trim()
}

internal fun Attachment.fileLabel(): String {
    val marker = when (kind) {
        AttachmentKind.IMAGE -> "Attached image"
        AttachmentKind.PDF -> "Attached PDF"
        else -> "Attached file"
    }
    return "$marker: $name"
}

/**
 * Fallback for providers without native PDF blocks (e.g. DeepSeek vision):
 * render up to three pages as JPEG images using Android's PdfRenderer.
 */
@SuppressLint("UseKtx")
internal fun Attachment.renderPdfPages(maxPages: Int = 3, maxWidth: Int = 1400): List<ByteArray> {
    if (kind != AttachmentKind.PDF) return emptyList()
    val pages = ArrayList<ByteArray>()
    runCatching {
        ParcelFileDescriptor.open(File(localPath), ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                val count = minOf(renderer.pageCount, maxPages)
                for (index in 0 until count) {
                    renderer.openPage(index).use { page ->
                        val width = minOf(maxWidth, maxOf(page.width, 1))
                        val height = maxOf(1, (width.toLong() * page.height / maxOf(page.width, 1)).toInt())
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val out = ByteArrayOutputStream()
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 78, out)
                        bitmap.recycle()
                        pages.add(out.toByteArray())
                    }
                }
            }
        }
    }
    return pages
}

internal fun ChatMessage.nativeToolResultContent(): String? {
    if (role != Role.TOOL || toolCallId.isNullOrBlank()) return null
    return content.ifBlank { "(empty result)" }
}
