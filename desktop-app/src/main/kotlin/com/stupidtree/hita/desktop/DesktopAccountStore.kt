package com.stupidtree.hita.desktop

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.stupidtree.hita.desktop.eas.hitsz.HitszCookieSanitizer
import com.stupidtree.hita.desktop.eas.hitsz.HitszEasPolicy
import com.stupidtree.hita.desktop.eas.hitsz.HitszStudentProfile
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.AclEntry
import java.nio.file.attribute.AclEntryFlag
import java.nio.file.attribute.AclEntryPermission
import java.nio.file.attribute.AclEntryType
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermission
import java.util.EnumSet
import javax.imageio.ImageIO

/**
 * 宿主内置深圳教务持久化会话快照（绝不包含明文密码）。
 *
 * `toString()` 屏蔽 Cookie 与 Bearer Token 值，仅输出键名与状态。
 */
internal data class StoredHostEasSession(
    val baseUrl: String,
    val cookies: Map<String, String>,
    val accessToken: String? = null,
    val endpointMode: String = "DIRECT",
    val displayName: String? = null,
    val maskedStudentId: String? = null,
    val department: String? = null,
    val studentType: String? = null,
    val verifiedAtMillis: Long = 0L,
) {
    override fun toString(): String =
        "StoredHostEasSession(baseUrl=$baseUrl, endpointMode=$endpointMode, cookieKeys=${cookies.keys.sorted()}, hasAccessToken=${!accessToken.isNullOrBlank()}, verifiedAtMillis=$verifiedAtMillis)"
}

/** 头像手动裁切参数（基于原图比例与放大倍率）。 */
internal data class AvatarCropSpec(
    val centerXRatio: Float = 0.5f,
    val centerYRatio: Float = 0.5f,
    val zoom: Float = 1f,
)

/** 待裁切头像原图信息与轻量预览字节。 */
internal class LoadedAvatarSource(
    val file: File,
    val width: Int,
    val height: Int,
    val previewBytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LoadedAvatarSource) return false
        return file == other.file &&
            width == other.width &&
            height == other.height &&
            previewBytes.contentEquals(other.previewBytes)
    }

    override fun hashCode(): Int {
        var result = file.hashCode()
        result = 31 * result + width
        result = 31 * result + height
        result = 31 * result + previewBytes.contentHashCode()
        return result
    }
}

private val PLACEHOLDER_EAS_NAMES = setOf(
    "",
    "已连接深圳教务",
    "已恢复本地会话",
    "已恢复本地教务会话",
    "已认证学生",
    "深圳教务学生",
)

internal fun isPlaceholderEasProfile(profile: HitszStudentProfile?): Boolean {
    if (profile == null) return true
    val hasDetails = !profile.maskedStudentId.isNullOrBlank() ||
        !profile.school.isNullOrBlank() ||
        !profile.studentType.isNullOrBlank()
    if (hasDetails) return false
    return profile.displayName.trim() in PLACEHOLDER_EAS_NAMES
}

/**
 * 宿主内置账号会话与本地头像存储。
 *
 * - 教务会话持久化在 `<accountDir>/eas-session.json`，仅保存结构化 Cookie / Token 与非敏感摘要，永不落盘明文密码；
 * - 写入采用同目录临时文件 + 原子替换，并收敛为仅当前用户可读写权限（POSIX 0600 / Windows owner-only best-effort）；
 * - 自定义头像支持按用户选定裁切框与缩放双三次插值缩放到 `256x256` ARGB PNG，原子写入 `<accountDir>/avatar.png`。
 */
internal class DesktopAccountStore(
    private val accountDir: Path,
    private val extraAllowedHosts: Set<String> = emptySet(),
    private val legacyPluginSessionPath: Path? = null,
) {
    private val gson: Gson = GsonBuilder().create()
    private val sessionPath: Path = accountDir.resolve(SESSION_FILE_NAME)
    private val avatarPath: Path = accountDir.resolve(AVATAR_FILE_NAME)

    private data class RawStoredHostEasSession(
        val baseUrl: String? = null,
        val cookies: Map<String, String?>? = null,
        val accessToken: String? = null,
        val endpointMode: String? = null,
        val displayName: String? = null,
        val maskedStudentId: String? = null,
        val department: String? = null,
        val studentType: String? = null,
        val verifiedAtMillis: Long? = null,
    )

    private data class RawLegacyProfile(
        val displayName: String? = null,
        val maskedStudentId: String? = null,
        val school: String? = null,
        val studentType: String? = null,
    )

    private data class RawLegacyPluginSession(
        val cookies: Map<String, String?>? = null,
        val accessToken: String? = null,
        val profile: RawLegacyProfile? = null,
    )

    @Synchronized
    fun loadSession(): StoredHostEasSession? {
        if (!Files.isRegularFile(sessionPath)) return null
        val text = runCatching { Files.readString(sessionPath, Charsets.UTF_8) }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val raw = runCatching {
            gson.fromJson(text, RawStoredHostEasSession::class.java)
        }.getOrNull() ?: return null

        val baseUrl = raw.baseUrl?.trim()?.takeIf {
            it.isNotEmpty() && HitszEasPolicy.isAllowedEasUrl(it, extraAllowedHosts)
        } ?: return null

        val accessToken = raw.accessToken?.trim()?.takeIf { it.isNotEmpty() }
        val rawCookies = raw.cookies.orEmpty()
            .mapNotNull { (k, v) ->
                val ck = k.trim()
                val cv = v?.trim().orEmpty()
                if (ck.isNotEmpty() && cv.isNotEmpty()) ck to cv else null
            }
            .toMap(LinkedHashMap())

        val cleanCookies = if (accessToken != null) {
            rawCookies
        } else {
            runCatching { HitszCookieSanitizer.validateMap(rawCookies) }.getOrNull() ?: return null
        }

        val normalizedMode = when {
            raw.endpointMode?.trim().equals("PROXY", ignoreCase = true) -> "PROXY"
            baseUrl.contains(HitszEasPolicy.PROXY_HOST) -> "PROXY"
            else -> "DIRECT"
        }

        return StoredHostEasSession(
            baseUrl = baseUrl,
            cookies = cleanCookies,
            accessToken = accessToken,
            endpointMode = normalizedMode,
            displayName = raw.displayName?.trim()?.takeIf { it.isNotEmpty() },
            maskedStudentId = raw.maskedStudentId?.trim()?.takeIf { it.isNotEmpty() },
            department = raw.department?.trim()?.takeIf { it.isNotEmpty() },
            studentType = raw.studentType?.trim()?.takeIf { it.isNotEmpty() },
            verifiedAtMillis = (raw.verifiedAtMillis ?: 0L).coerceAtLeast(0L),
        )
    }

    @Synchronized
    fun saveSession(session: StoredHostEasSession) {
        val baseUrl = session.baseUrl.trim()
        require(HitszEasPolicy.isAllowedEasUrl(baseUrl, extraAllowedHosts)) {
            "拒绝保存非深圳教务白名单域名会话"
        }
        val accessToken = session.accessToken?.trim()?.takeIf { it.isNotEmpty() }
        val cleanCookies = if (accessToken != null) {
            session.cookies.entries
                .filter { (k, v) -> k.isNotBlank() && v.isNotBlank() }
                .associateTo(LinkedHashMap()) { (k, v) -> k.trim() to v.trim() }
        } else {
            HitszCookieSanitizer.validateMap(session.cookies)
        }
        val normalizedMode = when {
            session.endpointMode.trim().equals("PROXY", ignoreCase = true) -> "PROXY"
            baseUrl.contains(HitszEasPolicy.PROXY_HOST) -> "PROXY"
            else -> "DIRECT"
        }

        Files.createDirectories(accountDir)
        restrictDirPermissions(accountDir)

        val payload = gson.toJson(
            RawStoredHostEasSession(
                baseUrl = baseUrl,
                cookies = cleanCookies,
                accessToken = accessToken,
                endpointMode = normalizedMode,
                displayName = session.displayName?.trim()?.takeIf { it.isNotEmpty() },
                maskedStudentId = session.maskedStudentId?.trim()?.takeIf { it.isNotEmpty() },
                department = session.department?.trim()?.takeIf { it.isNotEmpty() },
                studentType = session.studentType?.trim()?.takeIf { it.isNotEmpty() },
                verifiedAtMillis = session.verifiedAtMillis.coerceAtLeast(0L),
            ),
        )
        atomicWriteBytes(
            target = sessionPath,
            prefix = "$SESSION_FILE_NAME.",
            bytes = payload.toByteArray(Charsets.UTF_8),
            restrictOwnerOnly = true,
        )
    }

    @Synchronized
    fun clearSession() {
        if (!Files.exists(sessionPath)) return
        runCatching {
            val size = Files.size(sessionPath).coerceIn(0L, 64L * 1024L).toInt()
            if (size > 0) {
                Files.write(sessionPath, ByteArray(size))
            }
        }
        runCatching { Files.deleteIfExists(sessionPath) }
    }

    fun avatarFile(): File = avatarPath.toFile()

    @Synchronized
    fun loadAvatarBytes(): ByteArray? {
        if (!Files.isRegularFile(avatarPath)) return null
        val bytes = runCatching { Files.readAllBytes(avatarPath) }.getOrNull() ?: return null
        return bytes.takeIf { it.isNotEmpty() }
    }

    /** 读取并校验待裁切原图，大图按比例生成轻量预览用于实时交互裁切。 */
    fun loadSourceImageForCrop(sourceFile: File): LoadedAvatarSource {
        val sourceImage = readAndValidateSourceImage(sourceFile)
        val w = sourceImage.width
        val h = sourceImage.height
        val maxDim = maxOf(w, h)
        val previewImage = if (maxDim > MAX_CROP_PREVIEW_PX) {
            val scale = MAX_CROP_PREVIEW_PX.toDouble() / maxDim.toDouble()
            val pw = (w * scale).roundToInt().coerceAtLeast(1)
            val ph = (h * scale).roundToInt().coerceAtLeast(1)
            BufferedImage(pw, ph, BufferedImage.TYPE_INT_ARGB).also { target ->
                val g = target.createGraphics()
                try {
                    g.setRenderingHint(
                        RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BICUBIC,
                    )
                    g.drawImage(sourceImage, 0, 0, pw, ph, null)
                } finally {
                    g.dispose()
                }
            }
        } else {
            sourceImage
        }
        val previewBytes = ByteArrayOutputStream().use { baos ->
            val ok = ImageIO.write(previewImage, "png", baos)
            if (!ok) throw IllegalArgumentException("当前环境不支持预览该图片。")
            baos.toByteArray()
        }
        if (previewBytes.isEmpty()) {
            throw IllegalArgumentException("图片预览生成失败，请重试。")
        }
        return LoadedAvatarSource(
            file = sourceFile,
            width = w,
            height = h,
            previewBytes = previewBytes,
        )
    }

    /** 若宿主同步到的会话缺少学生摘要，尝试从旧版深圳教务插件持久化凭据中匹配同会话的真实学生摘要。 */
    @Synchronized
    fun findMatchingLegacyProfile(
        accessToken: String?,
        cookies: Map<String, String>,
    ): HitszStudentProfile? {
        val legacyPath = legacyPluginSessionPath ?: return null
        if (!Files.isRegularFile(legacyPath)) return null
        val text = runCatching { Files.readString(legacyPath, Charsets.UTF_8) }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val raw = runCatching { gson.fromJson(text, RawLegacyPluginSession::class.java) }.getOrNull()
            ?: return null
        val rawProfile = raw.profile ?: return null
        val candidateProfile = HitszStudentProfile(
            displayName = rawProfile.displayName?.trim().orEmpty(),
            maskedStudentId = rawProfile.maskedStudentId?.trim()?.takeIf { it.isNotEmpty() },
            school = rawProfile.school?.trim()?.takeIf { it.isNotEmpty() },
            studentType = rawProfile.studentType?.trim()?.takeIf { it.isNotEmpty() },
        )
        if (isPlaceholderEasProfile(candidateProfile)) return null

        val reqToken = accessToken?.trim()?.takeIf { it.isNotEmpty() }
        val legacyToken = raw.accessToken?.trim()?.takeIf { it.isNotEmpty() }
        val tokenMatched = reqToken != null && reqToken == legacyToken

        val legacyCookies = raw.cookies.orEmpty()
        val jsidMatched = !cookies["JSESSIONID"].isNullOrBlank() &&
            cookies["JSESSIONID"] == legacyCookies["JSESSIONID"]?.trim()
        val sessionCookieMatched = !cookies["SESSION"].isNullOrBlank() &&
            cookies["SESSION"] == legacyCookies["SESSION"]?.trim()

        return if (tokenMatched || jsidMatched || sessionCookieMatched) candidateProfile else null
    }

    @Synchronized
    fun saveAvatarFromFile(sourceFile: File, crop: AvatarCropSpec = AvatarCropSpec()): ByteArray {
        val sourceImage = readAndValidateSourceImage(sourceFile)
        val safeZoom = crop.zoom.coerceIn(1f, MAX_AVATAR_ZOOM)
        val minSide = minOf(sourceImage.width, sourceImage.height)
        val side = (minSide / safeZoom).toInt().coerceIn(1, minSide)
        val centerX = crop.centerXRatio.coerceIn(0f, 1f) * sourceImage.width
        val centerY = crop.centerYRatio.coerceIn(0f, 1f) * sourceImage.height
        val cropX = (centerX - side / 2f).toInt().coerceIn(0, sourceImage.width - side)
        val cropY = (centerY - side / 2f).toInt().coerceIn(0, sourceImage.height - side)

        val scaled = BufferedImage(AVATAR_TARGET_SIZE_PX, AVATAR_TARGET_SIZE_PX, BufferedImage.TYPE_INT_ARGB)
        val graphics = scaled.createGraphics()
        try {
            graphics.setRenderingHint(
                RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BICUBIC,
            )
            graphics.setRenderingHint(
                RenderingHints.KEY_RENDERING,
                RenderingHints.VALUE_RENDER_QUALITY,
            )
            graphics.setRenderingHint(
                RenderingHints.KEY_ANTIALIASING,
                RenderingHints.VALUE_ANTIALIAS_ON,
            )
            graphics.drawImage(
                sourceImage,
                0,
                0,
                AVATAR_TARGET_SIZE_PX,
                AVATAR_TARGET_SIZE_PX,
                cropX,
                cropY,
                cropX + side,
                cropY + side,
                null,
            )
        } finally {
            graphics.dispose()
        }

        val pngBytes = ByteArrayOutputStream().use { baos ->
            val written = ImageIO.write(scaled, "png", baos)
            if (!written) {
                throw IllegalArgumentException("当前环境不支持导出 PNG 头像。")
            }
            baos.toByteArray()
        }
        if (pngBytes.isEmpty()) {
            throw IllegalArgumentException("头像编码结果为空，请重试。")
        }

        Files.createDirectories(accountDir)
        atomicWriteBytes(
            target = avatarPath,
            prefix = "$AVATAR_FILE_NAME.",
            bytes = pngBytes,
            restrictOwnerOnly = false,
        )
        return pngBytes
    }

    private fun readAndValidateSourceImage(sourceFile: File): BufferedImage {
        if (!sourceFile.exists() || !sourceFile.isFile) {
            throw IllegalArgumentException("所选头像文件不存在，请重新选择图片。")
        }
        if (!sourceFile.canRead()) {
            throw IllegalArgumentException("无法读取所选头像文件，请检查文件权限。")
        }
        val fileSize = sourceFile.length()
        if (fileSize <= 0L) {
            throw IllegalArgumentException("所选头像文件为空，请选择有效的图片文件。")
        }
        if (fileSize > MAX_AVATAR_SOURCE_BYTES) {
            throw IllegalArgumentException("头像图片超过 10 MB 限制，请选择更小的图片。")
        }

        val sourceImage = try {
            ImageIO.read(sourceFile)
        } catch (e: Exception) {
            throw IllegalArgumentException("无法解析图片文件，请选择 PNG、JPG、BMP 或 GIF 图片。", e)
        } ?: throw IllegalArgumentException("不支持的图片格式或文件已损坏，请选择 PNG、JPG、BMP 或 GIF 图片。")

        if (sourceImage.width <= 0 || sourceImage.height <= 0) {
            throw IllegalArgumentException("图片尺寸无效，请选择有效的图片文件。")
        }
        return sourceImage
    }

    @Synchronized
    fun clearAvatar() {
        runCatching { Files.deleteIfExists(avatarPath) }
    }

    private fun atomicWriteBytes(
        target: Path,
        prefix: String,
        bytes: ByteArray,
        restrictOwnerOnly: Boolean,
    ) {
        val parent = target.toAbsolutePath().parent ?: accountDir.toAbsolutePath()
        Files.createDirectories(parent)
        val temp = Files.createTempFile(parent, prefix, ".tmp")
        try {
            Files.write(temp, bytes)
            if (restrictOwnerOnly) {
                restrictFilePermissions(temp)
            }
            try {
                Files.move(
                    temp,
                    target,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING)
            }
            if (restrictOwnerOnly) {
                restrictFilePermissions(target)
            }
        } catch (t: Throwable) {
            runCatching { Files.deleteIfExists(temp) }
            throw t
        }
    }

    private fun restrictFilePermissions(path: Path) {
        val posixView = Files.getFileAttributeView(path, PosixFileAttributeView::class.java)
        if (posixView != null) {
            runCatching {
                Files.setPosixFilePermissions(
                    path,
                    setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                )
            }
            return
        }
        val aclView = Files.getFileAttributeView(path, AclFileAttributeView::class.java)
        if (aclView != null) {
            runCatching {
                val owner = Files.getOwner(path)
                val entry = AclEntry.newBuilder()
                    .setType(AclEntryType.ALLOW)
                    .setPrincipal(owner)
                    .setPermissions(EnumSet.allOf(AclEntryPermission::class.java))
                    .build()
                aclView.acl = listOf(entry)
            }
            return
        }
        val file = path.toFile()
        runCatching {
            file.setReadable(false, false)
            file.setWritable(false, false)
            file.setExecutable(false, false)
            file.setReadable(true, true)
            file.setWritable(true, true)
        }
    }

    private fun restrictDirPermissions(dir: Path) {
        val posixView = Files.getFileAttributeView(dir, PosixFileAttributeView::class.java)
        if (posixView != null) {
            runCatching {
                Files.setPosixFilePermissions(
                    dir,
                    setOf(
                        PosixFilePermission.OWNER_READ,
                        PosixFilePermission.OWNER_WRITE,
                        PosixFilePermission.OWNER_EXECUTE,
                    ),
                )
            }
            return
        }
        val aclView = Files.getFileAttributeView(dir, AclFileAttributeView::class.java)
        if (aclView != null) {
            runCatching {
                val owner = Files.getOwner(dir)
                val entry = AclEntry.newBuilder()
                    .setType(AclEntryType.ALLOW)
                    .setPrincipal(owner)
                    .setPermissions(EnumSet.allOf(AclEntryPermission::class.java))
                    .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT)
                    .build()
                aclView.acl = listOf(entry)
            }
        }
    }

    companion object {
        const val SESSION_FILE_NAME = "eas-session.json"
        const val AVATAR_FILE_NAME = "avatar.png"
        const val MAX_AVATAR_SOURCE_BYTES = 10L * 1024L * 1024L
        const val AVATAR_TARGET_SIZE_PX = 256
        const val MAX_CROP_PREVIEW_PX = 1024
        const val MAX_AVATAR_ZOOM = 4f
    }
}
