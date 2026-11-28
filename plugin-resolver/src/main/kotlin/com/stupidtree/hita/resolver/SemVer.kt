package com.stupidtree.hita.resolver

/**
 * SemVer 2.0 版本。
 *
 * 契约：
 * - [parse] 接受 `MAJOR.MINOR.PATCH[-PRERELEASE][+BUILD]`，允许缺省 minor/patch（补 0）与
 *   可选的 `v` 前缀；build metadata 不参与比较。
 * - 数字段按数值比较；同核心版本的预发布小于正式版；预发布按点分段，数字段小于字母段。
 * - 不可解析的字符串不进入 [SemVer]；调用方把它当作 legacy，只能满足 `*`。
 *
 * 纯值对象：相同字段的比较结果恒定，不读时间/环境/随机数。
 */
data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val pre: List<String> = emptyList(),
) : Comparable<SemVer> {

    val isPrerelease: Boolean get() = pre.isNotEmpty()

    fun sameCore(other: SemVer): Boolean =
        major == other.major && minor == other.minor && patch == other.patch

    override fun compareTo(other: SemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        return comparePre(pre, other.pre)
    }

    override fun toString(): String {
        val core = "$major.$minor.$patch"
        return if (pre.isEmpty()) core else core + "-" + pre.joinToString(".")
    }

    companion object {
        /** 版本缺失时的占位值；只能满足 `*`。 */
        val LEGACY: SemVer = SemVer(0, 0, 0, listOf("legacy"))

        private val PATTERN = Regex(
            "^[vV]?(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?" +
                "(?:-([0-9A-Za-z.-]+))?(?:\\+[0-9A-Za-z.-]+)?$",
        )

        /** @return 解析结果；`null` 表示不是可比较的 SemVer。 */
        fun parse(text: String): SemVer? {
            val match = PATTERN.matchEntire(text.trim()) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].ifEmpty { "0" }.toIntOrNull() ?: return null
            val patch = match.groupValues[3].ifEmpty { "0" }.toIntOrNull() ?: return null
            val pre = match.groupValues[4].takeIf { it.isNotEmpty() }?.split('.') ?: emptyList()
            if (pre.any { it.isEmpty() }) return null
            return SemVer(major, minor, patch, pre)
        }

        private fun comparePre(a: List<String>, b: List<String>): Int {
            if (a.isEmpty() && b.isEmpty()) return 0
            if (a.isEmpty()) return 1
            if (b.isEmpty()) return -1
            val size = maxOf(a.size, b.size)
            for (i in 0 until size) {
                val x = a.getOrNull(i) ?: return -1
                val y = b.getOrNull(i) ?: return 1
                val nx = x.toIntOrNull()
                val ny = y.toIntOrNull()
                val cmp = when {
                    nx != null && ny != null -> nx.compareTo(ny)
                    nx != null -> -1
                    ny != null -> 1
                    else -> x.compareTo(y)
                }
                if (cmp != 0) return cmp
            }
            return 0
        }
    }
}
