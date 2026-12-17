package io.github.daqinshihuang.sesame.update

/**
 * 下载源与 GitHub 镜像回退。
 *
 * 镜像只负责转发，内容最终由 GitHub Release 的 SHA-256 校验兜底，
 * 因此镜像不可信也不会导致安装被篡改的包。默认优先直连，直连失败后再尝试镜像。
 */
internal object UpdateSources {

    const val USER_AGENT = "SesameF-Updater"
    const val SOURCE_DIRECT = "direct"

    private val MIRRORS = listOf(
        "https://gh-proxy.org/",
        "https://cdn.gh-proxy.org/",
        "https://ghproxy.net/"
    )

    /** 返回 (sourceId, url) 列表；上次成功的源排在最前，其后直连、再镜像。 */
    fun candidates(url: String, preferredSource: String?): List<Pair<String, String>> {
        val list = ArrayList<Pair<String, String>>(MIRRORS.size + 1)
        list.add(SOURCE_DIRECT to url)
        for (mirror in MIRRORS) {
            list.add(mirror to mirror + url)
        }
        if (!preferredSource.isNullOrBlank()) {
            val index = list.indexOfFirst { it.first == preferredSource }
            if (index > 0) {
                val preferred = list.removeAt(index)
                list.add(0, preferred)
            }
        }
        return list
    }
}
