package com.zerotrace.security

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

data class FileValidationResult(
    val isAllowed: Boolean,
    val sanitizedName: String,
    val reason: String? = null
)

/**
 * Enforces safe file-type handling, file-size caps, path-traversal confinement,
 * and SHA-256 integrity verification for direct P2P file transfers.
 */
object SafeFileValidator {

    const val MAX_FILE_SIZE_BYTES: Long = 25L * 1024L * 1024L // 25 MB direct P2P safety limit
    const val CHUNK_SIZE_BYTES: Int = 64 * 1024 // 64 KB chunks

    private val blockedExtensions = setOf(
        "apk", "dex", "jar", "so", "sh", "exe", "bat", "cmd", "msi", "elf", "js", "vbs", "scr"
    )

    private val allowedExtensions = setOf(
        // Images
        "jpg", "jpeg", "png", "webp", "gif",
        // Videos
        "mp4", "webm", "mkv", "mov",
        // Documents
        "pdf", "txt", "md", "csv", "json", "doc", "docx", "xls", "xlsx", "ppt", "pptx"
    )

    private val allowedMimePrefixes = setOf(
        "image/jpeg", "image/png", "image/webp", "image/gif",
        "video/mp4", "video/webm", "video/x-matroska", "video/quicktime",
        "application/pdf", "text/plain", "text/markdown", "text/csv", "application/json",
        "application/msword",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.ms-excel",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.ms-powerpoint",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    )

    fun validateOutgoingOrIncomingFile(
        rawFileName: String,
        mimeType: String,
        sizeBytes: Long
    ): FileValidationResult {
        val sanitized = sanitizeFileName(rawFileName)
        if (sizeBytes <= 0L) {
            return FileValidationResult(false, sanitized, "File is empty or unreadable.")
        }
        if (sizeBytes > MAX_FILE_SIZE_BYTES) {
            return FileValidationResult(
                false,
                sanitized,
                "File exceeds the 25 MB direct P2P transfer limit."
            )
        }

        val extension = sanitized.substringAfterLast('.', "").lowercase()
        if (extension.isBlank() || extension in blockedExtensions) {
            return FileValidationResult(
                false,
                sanitized,
                "Blocked executable or unsupported file type (.$extension)."
            )
        }
        if (extension !in allowedExtensions) {
            return FileValidationResult(
                false,
                sanitized,
                "File extension .$extension is not in the safe transfer allowlist."
            )
        }

        val normalizedMime = mimeType.substringBefore(';').trim().lowercase()
        if (normalizedMime.isNotBlank() &&
            normalizedMime != "application/octet-stream" &&
            normalizedMime !in allowedMimePrefixes
        ) {
            return FileValidationResult(
                false,
                sanitized,
                "MIME type $normalizedMime is not permitted for safe transfer."
            )
        }

        return FileValidationResult(true, sanitized)
    }

    fun sanitizeFileName(rawName: String): String {
        val base = rawName
            .replace('\\', '/')
            .substringAfterLast('/')
            .replace("\u0000", "")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trimStart('.')
            .take(120)
        return if (base.isBlank()) "unnamed_file.bin" else base
    }

    /**
     * Resolves a destination file strictly confined inside [baseDir] using canonical path checks.
     */
    fun resolveConfinedFile(baseDir: File, transferId: String, rawFileName: String): File {
        if (!baseDir.exists()) baseDir.mkdirs()
        val safeId = transferId.replace(Regex("[^A-Za-z0-9_-]"), "").take(32).ifBlank { "file" }
        val safeName = sanitizeFileName(rawFileName)
        val candidate = File(baseDir, "${safeId}_$safeName")
        val canonicalBase = baseDir.canonicalPath
        val canonicalTarget = candidate.canonicalPath
        require(canonicalTarget.startsWith(canonicalBase + File.separator)) {
            "Path traversal attempt blocked"
        }
        return candidate
    }

    fun computeSha256Hex(inputStream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        while (true) {
            val read = inputStream.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
