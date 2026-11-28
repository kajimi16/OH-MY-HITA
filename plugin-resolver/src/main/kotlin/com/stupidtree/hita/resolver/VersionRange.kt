package com.stupidtree.hita.resolver

/**
 * 版本范围：若干「与集」的「或」。
 *
 * 支持语法（首版）：
 * - `*`：任意版本，legacy 与预发布也满足；
 * - `1.2.3` / `=1.2.3`；
 * - `>=1.2.3`、`>1.2.3`、`<=1.2.3`、`<1.2.3`；
 * - `^1.2.3`（`^0.2.3` → `>=0.2.3 <0.3.0`；`^0.0.3` → `>=0.0.3 <0.0.4`）；
 * - `~1.2.3`（`>=1.2.3 <1.3.0`）；
 * - 空格分隔求交集；`||` 求并集。
 *
 * 预发布选择：默认不选预发布，除非某个匹配的与集里显式包含同核心版本的预发布边界。
 * 解析失败返回 [Result.failure]，错误信息用于 `INVALID_MANIFEST` 诊断。
 */
class VersionRange private constructor(
    private val alternatives: List<List<Bound>>,
) {

    fun contains(version: SemVer): Boolean {
        if (alternatives.isEmpty()) return true
        for (alternative in alternatives) {
            if (!alternative.all { it.matches(version) }) continue
            if (!version.isPrerelease) return true
            if (alternative.isEmpty()) return true
            if (alternative.any { it.version.isPrerelease && it.version.sameCore(version) }) return true
        }
        return false
    }

    /** `*` 或解析为空的并集；legacy 版本只能满足这种范围。 */
    fun isAny(): Boolean = alternatives.isEmpty() || alternatives.any { it.isEmpty() }

    override fun toString(): String {
        if (alternatives.isEmpty()) return "*"
        return alternatives.joinToString(" || ") { alternative ->
            if (alternative.isEmpty()) "*"
            else alternative.joinToString(" ") { it.text() }
        }
    }

    private data class Bound(val op: Op, val version: SemVer) : Comparable<Bound> {
        enum class Op { LT, LTE, GT, GTE, EQ }

        fun matches(candidate: SemVer): Boolean {
            val cmp = candidate.compareTo(version)
            return when (op) {
                Op.LT -> cmp < 0
                Op.LTE -> cmp <= 0
                Op.GT -> cmp > 0
                Op.GTE -> cmp >= 0
                Op.EQ -> cmp == 0
            }
        }

        fun text(): String = when (op) {
            Op.LT -> "<$version"
            Op.LTE -> "<=$version"
            Op.GT -> ">$version"
            Op.GTE -> ">=$version"
            Op.EQ -> "=$version"
        }

        override fun compareTo(other: Bound): Int = version.compareTo(other.version)
    }

    companion object {
        private val ANY = VersionRange(emptyList())

        private val OPERATOR = Regex("^(>=|<=|>|<|=|\\^|~)?(.*)$")

        fun any(): VersionRange = ANY

        fun parse(text: String): Result<VersionRange> {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("版本范围为空"))
            val alternatives = mutableListOf<List<Bound>>()
            for (rawAlternative in trimmed.split("||")) {
                val alternative = rawAlternative.trim()
                if (alternative.isEmpty()) {
                    return Result.failure(IllegalArgumentException("版本范围包含空的并集分支：$text"))
                }
                if (alternative == "*") {
                    alternatives.add(emptyList())
                    continue
                }
                val bounds = mutableListOf<Bound>()
                for (token in alternative.split(Regex("\\s+"))) {
                    val match = OPERATOR.matchEntire(token)
                        ?: return Result.failure(IllegalArgumentException("无法解析的版本约束：$token"))
                    val operator = match.groupValues[1]
                    val versionText = match.groupValues[2]
                    if (versionText.isEmpty()) {
                        return Result.failure(IllegalArgumentException("版本约束缺少版本号：$token"))
                    }
                    val version = SemVer.parse(versionText)
                        ?: return Result.failure(
                            IllegalArgumentException("无法解析的版本号：$versionText"),
                        )
                    when (operator) {
                        "", "=" -> bounds += Bound(Bound.Op.EQ, version)
                        ">" -> bounds += Bound(Bound.Op.GT, version)
                        ">=" -> bounds += Bound(Bound.Op.GTE, version)
                        "<" -> bounds += Bound(Bound.Op.LT, version)
                        "<=" -> bounds += Bound(Bound.Op.LTE, version)
                        "^" -> {
                            val upper = if (version.major > 0) {
                                SemVer(version.major + 1, 0, 0)
                            } else if (version.minor > 0) {
                                SemVer(0, version.minor + 1, 0)
                            } else {
                                SemVer(0, 0, version.patch + 1)
                            }
                            bounds += Bound(Bound.Op.GTE, version)
                            bounds += Bound(Bound.Op.LT, upper)
                        }
                        "~" -> {
                            bounds += Bound(Bound.Op.GTE, version)
                            bounds += Bound(Bound.Op.LT, SemVer(version.major, version.minor + 1, 0))
                        }
                        else -> return Result.failure(
                            IllegalArgumentException("不支持的版本运算符：$operator"),
                        )
                    }
                }
                alternatives += bounds
            }
            return Result.success(VersionRange(alternatives))
        }
    }
}
