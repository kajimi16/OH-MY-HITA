package com.stupidtree.hita.desktop.homework.security

import com.stupidtree.hita.desktop.homework.model.HomeworkErrorCode
import com.stupidtree.hita.desktop.homework.model.HomeworkException
import java.io.File
import java.util.Locale

/**
 * 附件下载路径穿越拦截与实验报告上传文件前置校验。
 */
object SafeFileSupport {
    const val MAX_UPLOAD_BYTES: Long = 50L * 1024 * 1024
    const val MAX_DOWNLOAD_BYTES: Long = 64L * 1024 * 1024
    private const val MAX_FILE_NAME_LENGTH = 180

    private val UNSAFE_WINDOWS_CHARS = Regex("[*?<>|\"]")

    /**
     * 严格校验并清洗远端附件文件名。
     * 含路径分隔符、`..`、控制字符、空字节或盘符冒号时直接拒绝（防止路径穿越）。
     */
    fun validateAndSanitizeAttachmentName(rawName: String): String {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty()) {
            throw HomeworkException(
                HomeworkErrorCode.PATH_SECURITY_ERROR,
                "附件文件名为空，已拒绝下载",
            )
        }
        if (trimmed == "." || trimmed == ".." || trimmed.contains("..")) {
            throw HomeworkException(
                HomeworkErrorCode.PATH_SECURITY_ERROR,
                "检测到不安全的附件文件名（路径穿越特征），已拦截下载",
            )
        }
        if (trimmed.any { it == '/' || it == '\\' || it == ':' || it.code < 0x20 || it.code == 0x7f }) {
            throw HomeworkException(
                HomeworkErrorCode.PATH_SECURITY_ERROR,
                "附件文件名包含非法路径分隔符或控制字符，已拦截下载",
            )
        }
        val cleaned = trimmed.replace(UNSAFE_WINDOWS_CHARS, "_").trim()
        if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") {
            throw HomeworkException(
                HomeworkErrorCode.PATH_SECURITY_ERROR,
                "附件文件名无效，已拦截下载",
            )
        }
        if (cleaned.length <= MAX_FILE_NAME_LENGTH) return cleaned
        val dot = cleaned.lastIndexOf('.')
        return if (dot in 1 until cleaned.length - 1 && cleaned.length - dot <= 16) {
            val ext = cleaned.substring(dot)
            cleaned.substring(0, MAX_FILE_NAME_LENGTH - ext.length) + ext
        } else {
            cleaned.substring(0, MAX_FILE_NAME_LENGTH)
        }
    }

    /**
     * 将附件文件名安全解析到目标目录下，并通过规范路径（canonicalPath）二次校验防止穿越。
     */
    fun resolveSafeDownloadTarget(targetDir: File, rawFileName: String): File {
        val safeName = validateAndSanitizeAttachmentName(rawFileName)
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw HomeworkException(
                HomeworkErrorCode.PATH_SECURITY_ERROR,
                "无法创建目标保存目录：${targetDir.absolutePath}",
            )
        }
        if (!targetDir.isDirectory) {
            throw HomeworkException(
                HomeworkErrorCode.PATH_SECURITY_ERROR,
                "保存目标不是有效目录：${targetDir.absolutePath}",
            )
        }
        val canonicalDir = targetDir.canonicalFile
        val candidate = File(canonicalDir, safeName).canonicalFile
        if (!candidate.toPath().startsWith(canonicalDir.toPath()) || candidate.parentFile != canonicalDir) {
            throw HomeworkException(
                HomeworkErrorCode.PATH_SECURITY_ERROR,
                "目标路径超出所选保存目录范围，已拦截下载",
            )
        }
        return candidate
    }

    /**
     * 校验待提交的本地实验报告文件存在性、可读性、非空与体积上限。
     */
    fun validateUploadFile(file: File, maxBytes: Long = MAX_UPLOAD_BYTES) {
        if (!file.exists() || !file.isFile) {
            throw HomeworkException(
                HomeworkErrorCode.VALIDATION_ERROR,
                "所选文件不存在或不是普通文件",
            )
        }
        if (!file.canRead()) {
            throw HomeworkException(
                HomeworkErrorCode.VALIDATION_ERROR,
                "无法读取所选文件，请检查文件权限",
            )
        }
        val name = file.name
        if (name.isBlank() || name.any { it.code < 0x20 || it.code == 0x7f }) {
            throw HomeworkException(
                HomeworkErrorCode.VALIDATION_ERROR,
                "待提交文件名包含非法控制字符",
            )
        }
        val size = file.length()
        if (size <= 0L) {
            throw HomeworkException(
                HomeworkErrorCode.VALIDATION_ERROR,
                "所选文件为空（0 B），请选择有效的实验报告文件",
            )
        }
        if (size > maxBytes) {
            throw HomeworkException(
                HomeworkErrorCode.FILE_TOO_LARGE,
                "文件大小（${formatByteSize(size)}）超过上传上限（${formatByteSize(maxBytes)}）",
            )
        }
    }

    /** 清洗用于 multipart Content-Disposition 的文件名，去除引号与换行符。 */
    fun sanitizeMultipartFileName(rawName: String): String =
        rawName.replace(Regex("[\r\n\"\\\\]"), "_").trim().ifEmpty { "report.bin" }

    fun formatByteSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.2f MB", mb)
    }

    fun guessContentType(fileName: String): String {
        val lower = fileName.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(".pdf") -> "application/pdf"
            lower.endsWith(".md") -> "text/markdown; charset=utf-8"
            lower.endsWith(".txt") -> "text/plain; charset=utf-8"
            lower.endsWith(".zip") -> "application/zip"
            lower.endsWith(".gz") || lower.endsWith(".tgz") -> "application/gzip"
            lower.endsWith(".tar") -> "application/x-tar"
            lower.endsWith(".7z") -> "application/x-7z-compressed"
            lower.endsWith(".rar") -> "application/vnd.rar"
            lower.endsWith(".docx") -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            lower.endsWith(".doc") -> "application/msword"
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".json") -> "application/json"
            else -> "application/octet-stream"
        }
    }
}
