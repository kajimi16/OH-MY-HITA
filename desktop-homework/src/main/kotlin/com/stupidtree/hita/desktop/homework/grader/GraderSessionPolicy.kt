package com.stupidtree.hita.desktop.homework.grader

/**
 * Grader 会话 Cookie 严格白名单策略（与 Android `:plugin-todo` 保持一致）。
 *
 * 只提取唯一的 `sessionid=<value>`，丢弃所有其它浏览器 Cookie，并拒绝控制字符与非法分隔符。
 */
object GraderSessionPolicy {
    const val DEFAULT_ORIGIN = "https://grader.hitsz.edu.cn"

    fun sessionCookie(header: String): String? {
        if (header.isEmpty()) return null
        if (header.any { it.code < 0x20 || it.code > 0x7e }) return null
        var normalized = header.trim()
        val lower = normalized.lowercase()
        normalized = when {
            lower.startsWith("set-cookie:") -> normalized.substring("set-cookie:".length).trim()
            lower.startsWith("cookie:") -> normalized.substring("cookie:".length).trim()
            else -> normalized
        }
        if (normalized.isEmpty()) return null

        val segments = normalized.split(';')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (segments.isEmpty()) return null

        val matches = segments.filter { seg ->
            val eq = seg.indexOf('=')
            eq > 0 && seg.substring(0, eq).trim() == "sessionid"
        }

        val rawValue = when {
            matches.size > 1 -> return null
            matches.size == 1 -> matches.single().substringAfter('=', "").trim()
            segments.size == 1 -> {
                val candidate = segments.single()
                val withoutPadding = candidate.trimEnd('=')
                val paddingLen = candidate.length - withoutPadding.length
                if (withoutPadding.isNotEmpty() && !withoutPadding.contains('=') && paddingLen <= 2) {
                    candidate
                } else {
                    return null
                }
            }
            else -> return null
        }

        val value = if (rawValue.length >= 2 && rawValue.startsWith('"') && rawValue.endsWith('"')) {
            rawValue.substring(1, rawValue.length - 1)
        } else {
            rawValue
        }
        if (value.isEmpty() || value.any { it == '"' || it == ',' || it == ';' || it == '\\' || it == ' ' }) {
            return null
        }
        return "sessionid=$value"
    }

    fun isPositiveNumericId(text: String): Boolean =
        text.isNotEmpty() && text[0] in '1'..'9' && text.all { it in '0'..'9' }
}
