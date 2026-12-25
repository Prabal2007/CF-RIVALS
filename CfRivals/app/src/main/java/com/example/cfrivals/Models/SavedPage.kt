package com.example.cfrivals.Models

/** A refresh can move a problem between status groups, even when the list size stays the same. */
internal class SavedPage(items: List<SavedRetry>, page: Int, target: Pair<Int, String>?) {
    private val position = target?.let { (id, index) ->
        items.indexOfFirst { it.matches(id, index) }.takeIf { it >= 0 }
    }
    val number = position?.div(SIZE) ?: page.coerceIn(0, items.lastIndex.coerceAtLeast(0) / SIZE)
    val start = number * SIZE
    val end = minOf(start + SIZE, items.size)
    val rows = items.subList(start, end)
    val targetRow = position?.minus(start)

    private companion object {
        const val SIZE = 15
    }
}
