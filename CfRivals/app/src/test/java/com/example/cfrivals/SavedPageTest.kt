package com.example.cfrivals

import com.example.cfrivals.Models.SavedPage
import com.example.cfrivals.Models.SavedRetry
import org.junit.Assert.*
import org.junit.Test

class SavedPageTest {
    private val items = (1..500).map { SavedRetry(it, "A", "Example", "Round", null, 1, 1) }

    @Test fun everyLinkOpensTheRightCardWithinOnePage() {
        for ((index, item) in items.withIndex()) {
            val page = SavedPage(items, 0, item.contestId to item.index)
            assertTrue(page.rows.size <= 15)
            assertEquals(index / 15, page.number)
            assertEquals(item, page.rows[page.targetRow!!])
        }
    }

    @Test fun refreshFollowsTheProblemAcrossGroups() {
        val other = items.last().copy(index = "B")
        val before = SavedPage(items + other, 0, 500 to "B")
        val after = SavedPage(listOf(other) + items, before.number, 500 to "B")
        assertEquals(5, before.targetRow)
        assertEquals(0, after.number)
        assertEquals(other, after.rows[after.targetRow!!])
    }

    @Test fun removedTargetCannotLeaveAnEmptyPage() {
        val shorter = SavedPage(items.take(30), 2, 31 to "A")
        assertNull(shorter.targetRow)
        assertEquals(items.subList(15, 30), shorter.rows)
        val empty = SavedPage(emptyList(), shorter.number, null)
        assertTrue(empty.rows.isEmpty())
        assertEquals(0, empty.number)
    }
}
