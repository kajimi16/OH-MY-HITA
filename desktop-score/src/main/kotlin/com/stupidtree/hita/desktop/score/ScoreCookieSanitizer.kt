package com.stupidtree.hita.desktop.score

/**
 * 教务 Cookie 清洗、校验与日志脱敏工具。
 *
 * 安全约束：
 * - 严格拒绝任何控制字符（`\r`、`\n`、`\u0000` 等），阻断 HTTP Header / CRLF 注入；
 * - 校验 Cookie 键名与值的合法字符集；
 * - 校验至少包含一个有效的教务会话 Cookie（`JSESSIONID` / `SESSION` / `CASTGC`）；
 * - 提供日志脱敏与学号脱敏方法，确保日志与界面不暴露原始凭据。
 */
object ScoreCookieSanitizer {

    private val COOKIE_NAME_REGEX = Regex("^[A-Za-z0-9!#$%&'*+\\-.^_`|~]+$")
    private val SESSION_COOKIE_KEYS = setOf("JSESSIONID", "SESSION", "CASTGC")
    private const val MAX_HEADER_LENGTH = 8192

    fun parseAndValidate(rawInput: String): Map<String, String> {
        if (rawInput.isEmpty()) {
            throw ScoreException.InvalidCookie("请输入从浏览器复制的教务 Cookie")
        }
        if (rawInput.length > MAX_HEADER_LENGTH) {
            throw ScoreException.InvalidCookie("Cookie 内容过长，请仅复制教务站点的 Cookie 请求头")
        }
        if (rawInput.any { ch -> ch == '\r' || ch == '\n' || ch.code < 0x20 || ch.code == 0x7F }) {
            throw ScoreException.InvalidCookie("Cookie 包含非法换行或控制字符，已拒绝")
        }

        val trimmed = rawInput.trim()
            .removePrefix("Cookie:")
            .removePrefix("cookie:")
            .trim()
        if (trimmed.isEmpty()) {
            throw ScoreException.InvalidCookie("Cookie 内容为空，请粘贴完整的 Cookie 键值")
        }

        val parsed = LinkedHashMap<String, String>()
        for (segment in trimmed.split(';')) {
            val part = segment.trim()
            if (part.isEmpty()) continue
            val eqIndex = part.indexOf('=')
            if (eqIndex <= 0) {
                throw ScoreException.InvalidCookie("Cookie 格式无效，应为 name=value; 形式")
            }
            val name = part.substring(0, eqIndex).trim()
            val value = part.substring(eqIndex + 1).trim()
            if (!COOKIE_NAME_REGEX.matches(name)) {
                throw ScoreException.InvalidCookie("检测到非法 Cookie 名称，请重新复制")
            }
            if (value.isEmpty() || !isValidCookieValue(value)) {
                throw ScoreException.InvalidCookie("Cookie「$name」包含非法空白或字符，请检查后重试")
            }
            parsed[name] = value
        }

        if (parsed.isEmpty()) {
            throw ScoreException.InvalidCookie("未解析到任何有效 Cookie 键值")
        }
        val hasRequiredSession = SESSION_COOKIE_KEYS.any { key ->
            parsed.entries.any { (k, v) -> k == key && v.isNotBlank() }
        }
        if (!hasRequiredSession) {
            throw ScoreException.InvalidCookie(
                "未检测到深圳教务会话 Cookie（需包含 JSESSIONID、SESSION 或 CASTGC）",
            )
        }
        return parsed
    }

    fun validateMap(cookies: Map<String, String>): Map<String, String> {
        val clean = LinkedHashMap<String, String>()
        for ((rawName, rawValue) in cookies) {
            val name = rawName.trim()
            val value = rawValue.trim()
            if (!COOKIE_NAME_REGEX.matches(name)) {
                throw ScoreException.InvalidCookie("存在非法 Cookie 键名")
            }
            if (value.isEmpty() || !isValidCookieValue(value)) {
                throw ScoreException.InvalidCookie("Cookie「$name」值非法")
            }
            clean[name] = value
        }
        val hasRequiredSession = SESSION_COOKIE_KEYS.any { key -> !clean[key].isNullOrBlank() }
        if (!hasRequiredSession) {
            throw ScoreException.InvalidCookie("会话缺少有效的教务凭据 Cookie")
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

    fun toHeaderValue(cookies: Map<String, String>): String {
        val safe = validateMap(cookies)
        return safe.entries.joinToString("; ") { (k, v) -> "$k=$v" }
    }

    /** 仅输出键名与数量，绝不输出任何 Cookie 值。 */
    fun redactForLog(cookies: Map<String, String>): String {
        val keys = cookies.keys.sorted().joinToString(",")
        return "count=${cookies.size}, keys=[$keys]"
    }

    /** 学号脱敏：仅保留首尾两位。 */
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
