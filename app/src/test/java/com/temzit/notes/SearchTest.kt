package com.temzit.notes

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure matching logic behind the main-screen search bar. */
class SearchTest {

    private fun note(title: String, vararg blocks: Block): Note {
        val n = Note(); n.title = title; n.blocks = blocks.toMutableList(); return n
    }

    @Test fun matchesTitle() {
        assertTrue(NoteSearch.matches(note("قائمة التسوق"), "تسوق"))
    }

    @Test fun matchesTextBlock() {
        assertTrue(NoteSearch.matches(note("", Block.Text("اشترِ الخبز والحليب")), "الحليب"))
    }

    @Test fun matchesChecklistItem() {
        assertTrue(NoteSearch.matches(note("", Block.Checklist(
            mutableListOf(CheckItem("اتصل بسعيد", false)))), "سعيد"))
    }

    @Test fun latinMatchIsCaseInsensitive() {
        assertTrue(NoteSearch.matches(note("", Block.Text("Meeting with Karim")), "karim"))
    }

    @Test fun blankQueryMatchesEverythingAndOtherTextDoesNotMatch() {
        val n = note("أفكار", Block.Text("مشروع جديد"))
        assertTrue(NoteSearch.matches(n, "   "))
        assertFalse(NoteSearch.matches(n, "غير موجود"))
    }
}
