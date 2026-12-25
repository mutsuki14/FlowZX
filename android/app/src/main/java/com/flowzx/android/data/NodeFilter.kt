package com.flowzx.android.data

/** 订阅节点按名称过滤。关键词以逗号或 | 分隔，不区分大小写，包含任意一个即匹配；留空不限制。 */
object NodeFilter {
    private fun keywords(text: String) = text.split(',', '，', '|', '\n').map { it.trim() }.filter { it.isNotEmpty() }

    fun <T> apply(items: List<T>, include: String, exclude: String, nameOf: (T) -> String): List<T> {
        val keep = keywords(include)
        val drop = keywords(exclude)
        return items.filter { item ->
            val name = nameOf(item)
            (keep.isEmpty() || keep.any { name.contains(it, ignoreCase = true) }) &&
                drop.none { name.contains(it, ignoreCase = true) }
        }
    }
}
