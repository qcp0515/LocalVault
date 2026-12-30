package com.localvault.ui

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class DocumentsModelTest {
    @Test fun twoSidesAndMasksUseOnlyTheExpectedDigits() {
        val side = DocPage("photo","thumb")
        val doc = DocumentInfo(number = "1234567890")
        assertTrue(doc.twoSides)
        assertEquals("正面",side.caption(0,doc.twoSides))
        assertEquals("背面",side.caption(1,doc.twoSides))
        assertEquals("第 3 页",side.caption(2,doc.twoSides))
        assertEquals("第 1 页",side.caption(0,doc.copy(type = "劳动合同").twoSides))
        assertEquals("••••  ••••  7890",doc.masked)
        assertEquals("••••",doc.copy(number = "1234").masked)
        assertFalse(doc.toString().contains(doc.number))
        assertFalse(side.toString().contains(side.source))
    }

    @Test fun reorderingPreservesOriginalAndReleasesSharedSourceLast() {
        val a = DocPage("pdf","thumb-A",0)
        val b = DocPage("pdf","thumb-B",1)
        val c = DocPage("photo","thumb-C")
        val initial = DocumentInfo(pages = listOf(a,b,c))
        val moved = initial.moved(2,0)
        assertEquals(listOf(a,b,c),initial.pages)
        assertEquals(listOf(c,a,b),moved.pages)
        assertEquals(5,moved.files.size)
        val minusA = moved.without(1)
        assertEquals(setOf(a.thumb),moved.files.toSet() - minusA.files.toSet())
        assertEquals(setOf(b.thumb,b.source),minusA.files.toSet() - minusA.without(1).files.toSet())
    }

    @Test fun incompleteRecordsAreOnlyEligibleForDrafts() {
        assertNotNull(DocumentInfo().validationError())
        val doc = DocumentInfo(title = "样例",type = "自定义",owner = "用户",alert = true,days = "")
        assertNull(doc.validationError())
        val due = doc.copy(due = LocalDate.of(2032,2,29))
        assertNotNull(due.validationError())
        assertNull(due.copy(days = "0").validationError())
        assertNotNull(due.copy(days = "10000").validationError())
        assertNull(doc.copy(custom = listOf("项目" to "A")).validationError())
        assertNotNull(doc.copy(custom = listOf("项目" to "A"," 项目 " to "B")).validationError())
        assertNotNull(doc.copy(owner = " ").validationError())
    }
}

