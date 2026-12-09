package com.stupidtree.hita.desktop.resources

import com.stupidtree.hita.desktop.kit.JsonCompat

/**
 * 哈工大教师个人主页 HTML / JSON 片段解析器。
 *
 * 兼容新版（`teacher_Tab` + `part_box` + `EmailText` 反转邮箱）与旧版（`data-class`）结构。
 */
internal object ResourcesTeacherParser {

    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val WHITESPACE_REGEX = Regex("""[ \t\r\n]+""")
    private val NUMERIC_ENTITY_REGEX = Regex("""&#(\d+);""")
    private val HEX_ENTITY_REGEX = Regex("""&#x([0-9a-fA-F]+);""")

    fun parseTeacherDetail(
        summary: TeacherSummary,
        pageHtml: String,
        bodyHtml: String,
    ): TeacherDetail {
        val (contacts, structuredContacts) = parseTeacherContacts(pageHtml)
        val sections = parseTeacherBodySections(bodyHtml)
        val fallbackDate = extractElementInnerHtmlById(pageHtml, "tModifyDate", "span")
            ?.let(::stripHtml)?.takeIf { it.isNotBlank() }
        val fallbackBrowse = extractElementInnerHtmlById(pageHtml, "visitNo", "span")
            ?.let(::stripHtml)?.toIntOrNull()

        return TeacherDetail(
            summary = summary,
            post = extractByClass(pageHtml, "user-post"),
            label = extractByClass(pageHtml, "user-label"),
            position = extractByClass(pageHtml, "user-position"),
            describe = extractByClass(pageHtml, "user-describe"),
            contacts = contacts,
            sections = sections,
            honor = extractElementInnerHtmlById(pageHtml, "teacher-honor", "div")
                ?.let(::stripHtml)?.takeIf { it.isNotBlank() },
            discipline = extractByClass(pageHtml, "user-discipline"),
            country = extractByClass(pageHtml, "user-country"),
            homepageUrl = extractByClass(pageHtml, "user-url"),
            modifyDate = fallbackDate,
            visitCount = fallbackBrowse,
            structuredContacts = structuredContacts,
        )
    }

    fun extractTeacherAvatarPath(pageHtml: String): String? {
        if (pageHtml.isBlank()) return null
        val container = extractBalancedElementsByClass(pageHtml, "div", "user-img").firstOrNull() ?: pageHtml
        val imgTag = Regex("""(?is)<img\b[^>]*>""").findAll(container).firstOrNull { m ->
            val tag = m.value
            tag.contains("showHP.do", ignoreCase = true) || container != pageHtml
        }?.value ?: return null
        val raw = extractAttr(imgTag, "data-src")
            ?.takeIf { it.isNotBlank() && !it.contains("defult-login-img", ignoreCase = true) }
            ?: extractAttr(imgTag, "src")?.takeIf { it.isNotBlank() && !it.contains("defult-login-img", ignoreCase = true) }
            ?: return null
        return decodeHtmlEntities(raw).replace("&&", "&").trim().takeIf { it.isNotEmpty() }
    }

    private fun parseTeacherContacts(pageHtml: String): Pair<List<String>, List<TeacherContact>> {
        val ulInner = extractBalancedElementsByClass(pageHtml, "ul", "cont").firstOrNull()
            ?: return emptyList<String>() to emptyList()
        val formatted = mutableListOf<String>()
        val structured = mutableListOf<TeacherContact>()
        for (liInner in extractBalancedTagInners(ulInner, "li")) {
            val emMatch = Regex("""(?is)<em\b[^>]*>(.*?)</em>""").find(liInner)
            if (emMatch == null) {
                val plain = stripHtml(liInner)
                if (plain.isNotBlank()) {
                    formatted += plain
                    val colonIdx = plain.indexOfFirst { it == '：' || it == ':' }
                    if (colonIdx in 1 until plain.length - 1) {
                        val k = plain.substring(0, colonIdx).trim()
                        val v = plain.substring(colonIdx + 1).trim()
                        if (v.isNotBlank()) structured += TeacherContact(k, v)
                    }
                }
                continue
            }
            val labelText = stripHtml(emMatch.groupValues[1])
            val valueHtml = liInner.substring(emMatch.range.last + 1)
            var valueText = stripHtml(valueHtml)
            if (valueText.isBlank() || labelText.isBlank()) continue
            // 哈工大主页对邮箱使用 CSS Unicode-bidi + 文本反转防爬（<p class="EmailText">）
            if (Regex("""(?i)\bEmailText\b""").containsMatchIn(valueHtml)) {
                valueText = valueText.reversed()
            }
            structured += TeacherContact(label = labelText, value = valueText)
            formatted += "$labelText：$valueText"
        }
        return formatted to structured
    }

    fun unwrapJsonHtmlString(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            val parsed = JsonCompat.parseElement(trimmed)
            if (parsed != null && parsed.isJsonPrimitive && parsed.asJsonPrimitive.isString) {
                return parsed.asString
            }
        }
        return raw
    }

    private fun parseTeacherBodySections(rawBodyHtml: String): List<TeacherSection> {
        val bodyHtml = unwrapJsonHtmlString(rawBodyHtml)
        if (bodyHtml.isBlank()) return emptyList()

        val v2Sections = parseModernV2TeacherSections(bodyHtml)
        if (v2Sections.isNotEmpty()) return v2Sections
        return parseLegacyTeacherSections(bodyHtml)
    }

    private fun parseModernV2TeacherSections(bodyHtml: String): List<TeacherSection> {
        val tabTagPattern = Regex("""(?is)<div\b([^>]*\bclass="[^"]*\bteacher_Tab\b[^"]*"[^>]*)>""")
        val results = mutableListOf<TeacherSection>()
        val seenIds = HashSet<String>()

        for (match in tabTagPattern.findAll(bodyHtml)) {
            val attrs = match.groupValues[1]
            val tabId = extractAttr(attrs, "id")?.trim().orEmpty()
            if (tabId.isEmpty() || !seenIds.add(tabId)) continue

            val dataShow = extractAttr(attrs, "data-show")?.trim()
            if (dataShow == "0") continue

            val lang = extractAttr(attrs, "data-languageflag")?.trim()?.lowercase()
                ?.takeIf { it.isNotEmpty() } ?: "zh"

            val tabInner = extractBalancedInnerFromTagStart(bodyHtml, match.range.first, "div").orEmpty()
            val title = extractBalancedElementsByClass(tabInner, "div", "tab_txt")
                .firstOrNull()?.let(::stripHtml)?.takeIf { it.isNotBlank() }
                ?: stripHtml(tabInner).ifBlank { continue }

            val partInner = extractElementInnerHtmlById(bodyHtml, "${tabId}part", "div") ?: continue
            val subSections = parsePartBoxSubSections(partInner)
            if (subSections.isEmpty()) continue

            val combined = subSections.joinToString("\n\n") { sub ->
                if (sub.title.isNotBlank()) "【${sub.title}】\n${sub.content}" else sub.content
            }
            results += TeacherSection(
                title = title,
                content = combined,
                language = lang,
                subSections = subSections,
            )
        }
        return results
    }

    private fun parsePartBoxSubSections(partInnerHtml: String): List<TeacherSubSection> {
        val items = extractBalancedElementsByClass(partInnerHtml, "li", "con_parts")
        val subSections = mutableListOf<TeacherSubSection>()
        for (liHtml in items) {
            val partTitle = extractBalancedElementsByClass(liHtml, "div", "part_t_l")
                .firstOrNull()
                ?.let { headerHtml ->
                    Regex("""(?is)<em\b[^>]*>(.*?)</em>""").find(headerHtml)?.groupValues?.get(1)
                        ?: headerHtml
                }
                ?.let(::stripHtml)
                ?.trim()
                .orEmpty()

            val cleanedLi = stripBalancedElementsByClass(
                stripBalancedElementsByClass(liHtml, "div", "part_r"),
                "div",
                "part_t",
            )

            val bodyParts = mutableListOf<String>()
            // 结构化字段（非空 ol_value 的 card_view）
            for (card in extractBalancedElementsByClass(cleanedLi, "div", "card_view")) {
                val fieldName = extractBalancedElementsByClass(card, "div", "model_title")
                    .firstOrNull()?.let(::stripHtml).orEmpty()
                val fieldVal = extractBalancedElementsByClass(card, "div", "ol_value")
                    .firstOrNull()?.let(::stripHtml).orEmpty()
                if (fieldVal.isNotBlank()) {
                    bodyParts += if (fieldName.isNotBlank() && fieldName != "名称") "$fieldName：$fieldVal" else fieldVal
                }
            }
            // 富文本正文块（editor_content）
            val editorBlocks = extractBalancedElementsByClass(cleanedLi, "div", "editor_content")
            for (ed in editorBlocks) {
                val text = stripHtml(ed)
                if (text.isNotBlank()) bodyParts += text
            }
            // 若未命中 editor_content / 非空字段，回退剥离空占位符后解析剩余 HTML
            if (bodyParts.isEmpty()) {
                val strippedFallback = stripBalancedElementsByClass(
                    stripBalancedElementsByClass(cleanedLi, "div", "model_title"),
                    "div",
                    "ol_value",
                )
                val fallbackText = stripHtml(strippedFallback)
                if (fallbackText.isNotBlank()) bodyParts += fallbackText
            }

            val merged = bodyParts.joinToString("\n").trim()
            if (merged.isNotBlank()) {
                subSections += TeacherSubSection(
                    title = partTitle.ifBlank { "详细介绍" },
                    content = merged,
                )
            }
        }
        return subSections
    }

    private fun parseLegacyTeacherSections(bodyHtml: String): List<TeacherSection> {
        val tabPattern = Regex("""(?is)<li[^>]*data-class="([^"]*tab[^"]*)"[^>]*>(.*?)</li>""")
        val results = mutableListOf<TeacherSection>()
        for (match in tabPattern.findAll(bodyHtml)) {
            val dataClass = match.groupValues[1].trim()
            if (dataClass.equals("ptaben", ignoreCase = true) ||
                (dataClass.contains("En") && dataClass.contains("pTab", ignoreCase = true))
            ) {
                continue
            }
            val tabTitle = stripHtml(match.groupValues[2]).ifBlank { dataClass }
            val rawBlock = extractElementInnerHtmlById(bodyHtml, dataClass, "div").orEmpty()
            val cleaned = stripHtml(rawBlock)
            if (cleaned.isNotBlank()) {
                results += TeacherSection(
                    title = tabTitle,
                    content = cleaned,
                    language = "zh",
                    subSections = listOf(TeacherSubSection(title = tabTitle, content = cleaned)),
                )
            }
        }
        return results
    }

    private fun extractByClass(html: String, cssClass: String): String? {
        if (html.isBlank()) return null
        val openPattern = Regex("""(?is)<([a-z0-9]+)\b[^>]*class="[^"]*\b${Regex.escape(cssClass)}\b[^"]*"[^>]*>""")
        val match = openPattern.find(html) ?: return null
        val tagName = match.groupValues[1]
        val inner = extractBalancedInnerFromTagStart(html, match.range.first, tagName) ?: return null
        return stripHtml(inner).takeIf { it.isNotBlank() }
    }

    private fun extractElementInnerHtmlById(html: String, elementId: String, tagName: String): String? {
        if (html.isBlank()) return null
        val openPattern = Regex("""(?is)<${Regex.escape(tagName)}\b[^>]*\bid="${Regex.escape(elementId)}"[^>]*>""")
        val match = openPattern.find(html) ?: return null
        return extractBalancedInnerFromTagStart(html, match.range.first, tagName)
    }

    private fun extractBalancedElementsByClass(html: String, tagName: String, classToken: String): List<String> {
        if (html.isBlank()) return emptyList()
        val openPattern = Regex("""(?is)<${Regex.escape(tagName)}\b[^>]*\bclass="[^"]*\b${Regex.escape(classToken)}\b[^"]*"[^>]*>""")
        val results = mutableListOf<String>()
        var searchFrom = 0
        while (searchFrom < html.length) {
            val match = openPattern.find(html, searchFrom) ?: break
            val bounds = findBalancedTagBounds(html, match.range.first, tagName)
            if (bounds == null) {
                searchFrom = match.range.last + 1
            } else {
                val (contentStart, contentEnd, outerEnd) = bounds
                results += html.substring(contentStart, contentEnd)
                searchFrom = outerEnd
            }
        }
        return results
    }

    private fun stripBalancedElementsByClass(html: String, tagName: String, classToken: String): String {
        if (html.isBlank()) return html
        val openPattern = Regex("""(?is)<${Regex.escape(tagName)}\b[^>]*\bclass="[^"]*\b${Regex.escape(classToken)}\b[^"]*"[^>]*>""")
        val sb = StringBuilder(html.length)
        var cursor = 0
        while (cursor < html.length) {
            val match = openPattern.find(html, cursor)
            if (match == null) {
                sb.append(html, cursor, html.length)
                break
            }
            sb.append(html, cursor, match.range.first)
            val bounds = findBalancedTagBounds(html, match.range.first, tagName)
            cursor = bounds?.third ?: (match.range.last + 1)
        }
        return sb.toString()
    }

    private fun extractBalancedTagInners(html: String, tagName: String): List<String> {
        val openPattern = Regex("""(?is)<${Regex.escape(tagName)}\b[^>]*>""")
        val out = mutableListOf<String>()
        var cursor = 0
        while (cursor < html.length) {
            val match = openPattern.find(html, cursor) ?: break
            val bounds = findBalancedTagBounds(html, match.range.first, tagName)
            if (bounds == null) {
                cursor = match.range.last + 1
            } else {
                out += html.substring(bounds.first, bounds.second)
                cursor = bounds.third
            }
        }
        return out
    }

    private fun extractBalancedInnerFromTagStart(html: String, startIndex: Int, tagName: String): String? {
        val bounds = findBalancedTagBounds(html, startIndex, tagName) ?: return null
        return html.substring(bounds.first, bounds.second)
    }

    /**
     * 扫描同标签的嵌套开闭位置，返回 Triple(innerStart, innerEnd, outerEnd)。
     */
    private fun findBalancedTagBounds(html: String, startIndex: Int, tagName: String): Triple<Int, Int, Int>? {
        val firstGt = html.indexOf('>', startIndex)
        if (firstGt < 0) return null
        val openToken = Regex("""(?is)<${Regex.escape(tagName)}\b[^>]*>|<\s*/\s*${Regex.escape(tagName)}\s*>""")
        var depth = 1
        val contentStart = firstGt + 1
        var match = openToken.find(html, contentStart)
        while (match != null) {
            val token = match.value
            if (token.startsWith("</") || token.startsWith("< /")) {
                depth--
                if (depth == 0) {
                    return Triple(contentStart, match.range.first, match.range.last + 1)
                }
            } else if (!token.endsWith("/>")) {
                depth++
            }
            match = match.next()
        }
        return null
    }

    private fun extractAttr(attrsText: String, attrName: String): String? {
        val pDouble = Regex("""(?is)\b${Regex.escape(attrName)}\s*=\s*"([^"]*)"""")
        pDouble.find(attrsText)?.let { return it.groupValues[1] }
        val pSingle = Regex("""(?is)\b${Regex.escape(attrName)}\s*=\s*'([^']*)'""")
        pSingle.find(attrsText)?.let { return it.groupValues[1] }
        return null
    }

    fun stripHtml(raw: String): String {
        val prepared = raw
            .replace(Regex("""(?is)<(script|style)[^>]*>.*?</\1>"""), " ")
            .replace(Regex("""(?i)<br\s*/?>|</p>|</tr>|</li>|</h[1-6]>|</div>"""), "\n")
            .replace(Regex("""(?i)</t[dh]>"""), " ")
            .replace(HTML_TAG_REGEX, " ")
        return decodeHtmlEntities(prepared)
            .lines()
            .map { it.replace(WHITESPACE_REGEX, " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun decodeHtmlEntities(text: String): String {
        var out = text
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
        out = NUMERIC_ENTITY_REGEX.replace(out) { m ->
            m.groupValues[1].toIntOrNull()?.takeIf { it in 1..0x10FFFF }?.let { code ->
                String(Character.toChars(code))
            } ?: m.value
        }
        out = HEX_ENTITY_REGEX.replace(out) { m ->
            m.groupValues[1].toIntOrNull(16)?.takeIf { it in 1..0x10FFFF }?.let { code ->
                String(Character.toChars(code))
            } ?: m.value
        }
        return out
    }
}
