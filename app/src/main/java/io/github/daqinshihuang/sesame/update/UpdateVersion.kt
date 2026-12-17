package io.github.daqinshihuang.sesame.update

/**
 * 版本号比较，规则与旧版 [io.github.daqinshihuang.sesame.util.GitHubUpdateChecker] 保持一致：
 * 形如 `3.5.0` / `2.1.0-beta.12` / `2.0.0-pre.1`，预发布低于同号正式版。
 */
object UpdateVersion {

    fun stripV(version: String?): String {
        var result = (version ?: "").trim()
        while (result.startsWith("v") || result.startsWith("V")) {
            result = result.substring(1)
        }
        return result
    }

    /** 返回 left 与 right 的大小关系；任一版本无法解析时返回 0，避免误报更新。 */
    fun compare(left: String?, right: String?): Int {
        val leftParts = parse(stripV(left))
        val rightParts = parse(stripV(right))
        if (leftParts == null || rightParts == null) return 0
        val length = maxOf(leftParts.size, rightParts.size)
        for (i in 0 until length) {
            val a = if (i < leftParts.size) leftParts[i] else 0
            val b = if (i < rightParts.size) rightParts[i] else 0
            if (a != b) return a.compareTo(b)
        }
        return 0
    }

    fun isNewer(latest: String?, current: String?): Boolean = compare(latest, current) > 0

    /** 形如 `3.6.0-beta.2` / `3.6.0-pre.1` 的预览版；正式版返回 false。 */
    fun isPrerelease(version: String?): Boolean = stripV(version).contains('-')

    /**
     * 把版本号拆成可比较的整数序列：`2.1.0-beta.12` → `[2, 1, 0, -1, 0, 12]`。
     * 无法解析返回 null，调用方按「无更新」处理。
     */
    internal fun parse(version: String): List<Int>? {
        if (version.isEmpty()) return null
        val parts = ArrayList<Int>()
        val tokens = version.split('.')
        for (rawToken in tokens) {
            val token = rawToken.trim()
            if (token.isEmpty()) return null
            val dash = token.indexOf('-')
            if (dash >= 0) {
                val base = token.substring(0, dash)
                val suffix = token.substring(dash + 1)
                if (!base.matches(Regex("\\d+"))) return null
                val suffixMatch = Regex("(beta|pre)(\\d*)").matchEntire(suffix) ?: return null
                parts.add(base.toIntOrNull() ?: return null)
                parts.add(-1)
                val digits = suffixMatch.groupValues[2]
                parts.add(if (digits.isEmpty()) 0 else digits.toIntOrNull() ?: return null)
                continue
            }
            if (!token.matches(Regex("\\d+"))) return null
            parts.add(token.toIntOrNull() ?: return null)
        }
        return parts
    }
}
