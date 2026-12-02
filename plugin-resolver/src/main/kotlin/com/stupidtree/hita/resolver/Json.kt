package com.stupidtree.hita.resolver

/**
 * 极简 JSON 值树与解析器。
 *
 * 模块只依赖 Kotlin 标准库，因此不复用 Gson/org.json。只覆盖清单需要的子集：
 * object / array / string / number / bool / null，拒绝尾随内容与非法转义。
 */
sealed interface JsonValue {
    data class Obj(val fields: Map<String, JsonValue>) : JsonValue
    data class Arr(val items: List<JsonValue>) : JsonValue
    data class Str(val value: String) : JsonValue
    data class Num(val raw: String) : JsonValue
    data class Bool(val value: Boolean) : JsonValue
    data object Null : JsonValue
}

class JsonParseException(message: String) : IllegalArgumentException(message)

fun JsonValue.objOrNull(): JsonValue.Obj? = this as? JsonValue.Obj
fun JsonValue.arrOrNull(): JsonValue.Arr? = this as? JsonValue.Arr

fun JsonValue.Obj.str(key: String): String? = (fields[key] as? JsonValue.Str)?.value
fun JsonValue.Obj.int(key: String): Int? = (fields[key] as? JsonValue.Num)?.raw?.toIntOrNull()
fun JsonValue.Obj.long(key: String): Long? = (fields[key] as? JsonValue.Num)?.raw?.toLongOrNull()
fun JsonValue.Obj.bool(key: String): Boolean? = (fields[key] as? JsonValue.Bool)?.value
fun JsonValue.Obj.obj(key: String): JsonValue.Obj? = fields[key] as? JsonValue.Obj
fun JsonValue.Obj.arr(key: String): JsonValue.Arr? = fields[key] as? JsonValue.Arr

fun JsonValue.Obj.stringList(key: String): List<String> =
    arr(key)?.items?.mapNotNull { (it as? JsonValue.Str)?.value } ?: emptyList()

fun JsonValue.Obj.has(key: String): Boolean = fields.containsKey(key)

object Json {

    fun parse(text: String): JsonValue {
        val parser = Parser(text)
        val value = parser.parseValue()
        parser.skipWhitespace()
        if (!parser.atEnd()) {
            throw JsonParseException("JSON 末尾存在多余内容（偏移 ${parser.index}）")
        }
        return value
    }

    /**
     * 确定性序列化：用于 lockfile 与 transaction journal 的持久化与字节级对比。
     */
    fun stringify(value: JsonValue, indent: Int = 2): String = buildString {
        writeValue(value, depth = 0, indent = indent)
    }

    private fun StringBuilder.writeValue(value: JsonValue, depth: Int, indent: Int) {
        when (value) {
            is JsonValue.Null -> append("null")
            is JsonValue.Bool -> append(if (value.value) "true" else "false")
            is JsonValue.Num -> append(value.raw)
            is JsonValue.Str -> writeEscapedString(value.value)
            is JsonValue.Obj -> {
                if (value.fields.isEmpty()) {
                    append("{}")
                    return
                }
                append("{\n")
                val entries = value.fields.entries.toList()
                entries.forEachIndexed { idx, (k, v) ->
                    appendIndent(depth + 1, indent)
                    writeEscapedString(k)
                    append(": ")
                    writeValue(v, depth + 1, indent)
                    if (idx < entries.lastIndex) append(',')
                    append('\n')
                }
                appendIndent(depth, indent)
                append('}')
            }
            is JsonValue.Arr -> {
                if (value.items.isEmpty()) {
                    append("[]")
                    return
                }
                append("[\n")
                value.items.forEachIndexed { idx, item ->
                    appendIndent(depth + 1, indent)
                    writeValue(item, depth + 1, indent)
                    if (idx < value.items.lastIndex) append(',')
                    append('\n')
                }
                appendIndent(depth, indent)
                append(']')
            }
        }
    }

    private fun StringBuilder.appendIndent(depth: Int, indent: Int) {
        repeat(depth * indent) { append(' ') }
    }

    private fun StringBuilder.writeEscapedString(raw: String) {
        append('"')
        for (ch in raw) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        append(ch)
                    }
                }
            }
        }
        append('"')
    }

    private class Parser(private val text: String) {
        var index: Int = 0
            private set

        fun atEnd(): Boolean = index >= text.length

        fun skipWhitespace() {
            while (index < text.length && text[index].isWhitespace()) index++
        }

        fun parseValue(): JsonValue {
            skipWhitespace()
            if (atEnd()) throw JsonParseException("JSON 提前结束")
            return when (val ch = text[index]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> JsonValue.Str(parseString())
                't' -> {
                    expect("true")
                    JsonValue.Bool(true)
                }
                'f' -> {
                    expect("false")
                    JsonValue.Bool(false)
                }
                'n' -> {
                    expect("null")
                    JsonValue.Null
                }
                else -> {
                    if (ch == '-' || ch.isDigit()) parseNumber()
                    else throw JsonParseException("非法 JSON 字符 '$ch'（偏移 $index）")
                }
            }
        }

        private fun parseObject(): JsonValue.Obj {
            index++ // {
            val fields = LinkedHashMap<String, JsonValue>()
            skipWhitespace()
            if (peek() == '}') {
                index++
                return JsonValue.Obj(fields)
            }
            while (true) {
                skipWhitespace()
                if (peek() != '"') throw JsonParseException("对象键必须是字符串（偏移 $index）")
                val key = parseString()
                skipWhitespace()
                if (peek() != ':') throw JsonParseException("对象缺少 ':'（偏移 $index）")
                index++
                val value = parseValue()
                fields[key] = value
                skipWhitespace()
                when (peek()) {
                    ',' -> index++
                    '}' -> {
                        index++
                        return JsonValue.Obj(fields)
                    }
                    else -> throw JsonParseException("对象缺少 ',' 或 '}'（偏移 $index）")
                }
            }
        }

        private fun parseArray(): JsonValue.Arr {
            index++ // [
            val items = mutableListOf<JsonValue>()
            skipWhitespace()
            if (peek() == ']') {
                index++
                return JsonValue.Arr(items)
            }
            while (true) {
                items += parseValue()
                skipWhitespace()
                when (peek()) {
                    ',' -> index++
                    ']' -> {
                        index++
                        return JsonValue.Arr(items)
                    }
                    else -> throw JsonParseException("数组缺少 ',' 或 ']'（偏移 $index）")
                }
            }
        }

        private fun parseString(): String {
            index++ // opening quote
            val builder = StringBuilder()
            while (true) {
                if (atEnd()) throw JsonParseException("字符串未闭合")
                val ch = text[index++]
                when {
                    ch == '"' -> return builder.toString()
                    ch == '\\' -> {
                        if (atEnd()) throw JsonParseException("转义序列未结束")
                        when (val esc = text[index++]) {
                            '"' -> builder.append('"')
                            '\\' -> builder.append('\\')
                            '/' -> builder.append('/')
                            'b' -> builder.append('\b')
                            'f' -> builder.append('\u000C')
                            'n' -> builder.append('\n')
                            'r' -> builder.append('\r')
                            't' -> builder.append('\t')
                            'u' -> {
                                if (index + 4 > text.length) {
                                    throw JsonParseException("\\u 转义不完整（偏移 $index）")
                                }
                                val hex = text.substring(index, index + 4)
                                val code = hex.toIntOrNull(16)
                                    ?: throw JsonParseException("非法的 \\u 转义：$hex")
                                builder.append(code.toChar())
                                index += 4
                            }
                            else -> throw JsonParseException("不支持的转义：\\$esc")
                        }
                    }
                    ch.code < 0x20 -> throw JsonParseException("字符串包含未转义控制字符")
                    else -> builder.append(ch)
                }
            }
        }

        private fun parseNumber(): JsonValue.Num {
            val start = index
            if (peek() == '-') index++
            while (!atEnd() && text[index].isDigit()) index++
            if (!atEnd() && text[index] == '.') {
                index++
                while (!atEnd() && text[index].isDigit()) index++
            }
            if (!atEnd() && (text[index] == 'e' || text[index] == 'E')) {
                index++
                if (!atEnd() && (text[index] == '+' || text[index] == '-')) index++
                while (!atEnd() && text[index].isDigit()) index++
            }
            val raw = text.substring(start, index)
            if (!NUMBER.matches(raw)) throw JsonParseException("非法数字：$raw")
            return JsonValue.Num(raw)
        }

        private fun expect(literal: String) {
            if (!text.startsWith(literal, index)) {
                throw JsonParseException("期望 '$literal'（偏移 $index）")
            }
            index += literal.length
        }

        private fun peek(): Char {
            if (atEnd()) throw JsonParseException("JSON 提前结束")
            return text[index]
        }

        companion object {
            private val NUMBER = Regex("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d+)?")
        }
    }
}
