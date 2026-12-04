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
        val matches = header.split(';')
            .map { it.trim() }
            .filter { it.substringBefore('=') == "sessionid" }
        val value = matches.singleOrNull()?.substringAfter('=', "") ?: return null
        if (value.isEmpty() || value.any { it == '"' || it == ',' || it == ';' || it == '\\' || it == ' ' }) {
            return null
        }
        return "sessionid=$value"
    }

    fun isPositiveNumericId(text: String): Boolean =
        text.isNotEmpty() && text[0] in '1'..'9' && text.all { it in '0'..'9' }
}
