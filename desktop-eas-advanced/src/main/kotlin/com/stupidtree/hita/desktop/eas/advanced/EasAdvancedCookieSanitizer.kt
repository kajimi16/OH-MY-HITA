package com.stupidtree.hita.desktop.eas.advanced

/**
 * Cookie 清洗、校验与日志脱敏工具（阻断 CRLF 注入，严禁输出原始凭据）。
 */
object EasAdvancedCookieSanitizer {

    private val COOKIE_NAME_REGEX = Regex("^[A-Za-z0-9!#$%&'*+\\-.^_`|~]+$")
    private val EAS_SESSION_KEYS = setOf("JSESSIONID", "SESSION", "CASTGC")
    private const val MAX_HEADER_LENGTH = 8192

    fun parseAndValidateEas(rawInput: String): Map<String, String> =
        parseAndValidate(rawInput, requireEasKeys = true)

    fun parseAndValidateLims(rawInput: String): Map<String, String> =
        parseAndValidate(rawInput, requireEasKeys = false)

    fun validateEasMap(cookies: Map<String, String>): Map<String, String> =
        validateMap(cookies, requireEasKeys = true)

    fun validateLimsMap(cookies: Map<String, String>): Map<String, String> =
        validateMap(cookies, requireEasKeys = false)

    private fun parseAndValidate(rawInput: String, requireEasKeys: Boolean): Map<String, String> {
        if (rawInput.isEmpty()) {
            throw EasAdvancedException.InvalidCookie("请输入从浏览器复制的 Cookie")
        }
        if (rawInput.length > MAX_HEADER_LENGTH) {
            throw EasAdvancedException.InvalidCookie("Cookie 内容过长，请仅复制对应站点的 Cookie 请求头")
        }
        if (rawInput.any { ch -> ch == '\r' || ch == '\n' || ch.code < 0x20 || ch.code == 0x7F }) {
            throw EasAdvancedException.InvalidCookie("Cookie 包含非法换行或控制字符，已拒绝")
        }
        val trimmed = rawInput.trim()
            .removePrefix("Cookie:")
            .removePrefix("cookie:")
            .trim()
        if (trimmed.isEmpty()) {
            throw EasAdvancedException.InvalidCookie("Cookie 内容为空，请粘贴完整的 Cookie 键值")
        }

        val parsed = LinkedHashMap<String, String>()
        for (segment in trimmed.split(';')) {
            val part = segment.trim()
            if (part.isEmpty()) continue
            val eqIndex = part.indexOf('=')
            if (eqIndex <= 0) {
                throw EasAdvancedException.InvalidCookie("Cookie 格式无效，应为 name=value; 形式")
            }
            val name = part.substring(0, eqIndex).trim()
            val value = part.substring(eqIndex + 1).trim()
            if (!COOKIE_NAME_REGEX.matches(name)) {
                throw EasAdvancedException.InvalidCookie("检测到非法 Cookie 名称，请重新复制")
            }
            if (value.isEmpty() || !isValidCookieValue(value)) {
                throw EasAdvancedException.InvalidCookie("Cookie「$name」包含非法空白或字符，请检查后重试")
            }
            parsed[name] = value
        }
        if (parsed.isEmpty()) {
            throw EasAdvancedException.InvalidCookie("未解析到任何有效 Cookie 键值")
        }
        if (requireEasKeys && EAS_SESSION_KEYS.none { !parsed[it].isNullOrBlank() }) {
            throw EasAdvancedException.InvalidCookie("未检测到深圳教务会话 Cookie（需包含 JSESSIONID、SESSION 或 CASTGC）")
        }
        return parsed
    }

    private fun validateMap(cookies: Map<String, String>, requireEasKeys: Boolean): Map<String, String> {
        val clean = LinkedHashMap<String, String>()
        for ((rawName, rawValue) in cookies) {
            val name = rawName.trim()
            val value = rawValue.trim()
            if (!COOKIE_NAME_REGEX.matches(name)) {
                throw EasAdvancedException.InvalidCookie("存在非法 Cookie 键名")
            }
            if (value.isEmpty() || !isValidCookieValue(value)) {
                throw EasAdvancedException.InvalidCookie("Cookie「$name」值非法")
            }
            clean[name] = value
        }
        if (clean.isEmpty()) {
            throw EasAdvancedException.InvalidCookie("会话缺少有效的凭据 Cookie")
        }
        if (requireEasKeys && EAS_SESSION_KEYS.none { !clean[it].isNullOrBlank() }) {
            throw EasAdvancedException.InvalidCookie("会话缺少有效的教务凭据 Cookie")
        }
        return clean
    }

    fun parseSetCookieHeaders(headers: List<String>): Map<String, String> {
        val rotated = LinkedHashMap<String, String>()
        for (header in headers) {
            if (header.any { it == '\r' || it == '\n' || it.code < 0x20 || it.code == 0x7F }) continue
            val firstPair = header.substringBefore(';').trim()
            val eqIndex = firstPair.indexOf('=')
            if (eqIndex <= 0) continue
            val name = firstPair.substring(0, eqIndex).trim()
            val value = firstPair.substring(eqIndex + 1).trim()
            if (COOKIE_NAME_REGEX.matches(name) && value.isNotEmpty() && isValidCookieValue(value)) {
                rotated[name] = value
            }
        }
        return rotated
    }

    fun toHeaderValue(cookies: Map<String, String>, requireEasKeys: Boolean = false): String {
        val safe = validateMap(cookies, requireEasKeys = requireEasKeys)
        return safe.entries.joinToString("; ") { (k, v) -> "$k=$v" }
    }

    fun redactForLog(cookies: Map<String, String>): String {
        val keys = cookies.keys.sorted().joinToString(",")
        return "count=${cookies.size}, keys=[$keys]"
    }

    fun maskStudentId(rawStudentId: String?): String? {
        val clean = rawStudentId?.trim().orEmpty()
        if (clean.isEmpty()) return null
        if (clean.length <= 4) return "***"
        return "${clean.take(2)}${"*".repeat((clean.length - 4).coerceAtLeast(2))}${clean.takeLast(2)}"
    }

    private fun isValidCookieValue(value: String): Boolean {
        for (ch in value) {
            val code = ch.code
            if (code < 0x21 || code > 0x7E) return false
            if (ch == ';' || ch == '\\' || ch == '"') return false
        }
        return true
    }
}
