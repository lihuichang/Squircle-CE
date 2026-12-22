/*
 * Copyright Squircle CE contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.blacksquircle.ui.feature.editor.ui

import com.blacksquircle.ui.feature.editor.api.diff.DiffItem
import com.blacksquircle.ui.feature.editor.api.diff.HistoryDiffLayoutBuilder
import com.blacksquircle.ui.feature.editor.api.diff.LineDiff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryDiffLayoutTest {

    @Test
    fun `When diff has changes Then collapse the untouched tail`() {
        val diff = LineDiff.compute(lines(10), "added\n" + lines(10))

        val layout = HistoryDiffLayoutBuilder.build(diff, contextLines = 3)

        assertEquals(1, layout.changeCount)
        assertEquals(0, layout.changePositions.first())
        assertEquals(5, layout.items.size)
        assertEquals(0, (layout.items.first() as DiffItem.Line).changeIndex)
        assertEquals(DiffItem.Gap(id = 1, hiddenCount = 7), layout.items.last())
    }

    @Test
    fun `When gap is expanded Then reveal the hidden lines`() {
        val diff = LineDiff.compute(lines(10), "added\n" + lines(10))
        val collapsed = HistoryDiffLayoutBuilder.build(diff, contextLines = 3)
        val gap = collapsed.items.filterIsInstance<DiffItem.Gap>().single()

        val expanded = HistoryDiffLayoutBuilder.build(
            diff = diff,
            contextLines = 3,
            expandedGaps = setOf(gap.id),
        )

        assertEquals(12, expanded.items.size)
        assertTrue(expanded.items.last() is DiffItem.Collapse)
        assertEquals(
            gap.hiddenCount,
            (expanded.items.last() as DiffItem.Collapse).hiddenCount,
        )
    }

    @Test
    fun `When diff has no changes Then keep all lines`() {
        val diff = LineDiff.compute(lines(20), lines(20))

        val layout = HistoryDiffLayoutBuilder.build(diff, contextLines = 3)

        assertEquals(0, layout.changeCount)
        assertEquals(20, layout.items.size)
        assertTrue(layout.items.all { it is DiffItem.Line })
    }

    @Test
    fun `When diff is truncated Then keep the plain rows`() {
        val diff = LineDiff.compute(lines("a", 5000), lines("b", 5000))
        assertTrue(diff.truncated)

        val layout = HistoryDiffLayoutBuilder.build(diff, contextLines = 3)

        assertEquals(0, layout.changeCount)
        assertEquals(5000, layout.items.size)
        assertTrue(layout.items.all { it is DiffItem.Line })
    }

    @Test
    fun `When change sits in the middle Then fold both sides`() {
        val diff = LineDiff.compute(
            oldText = lines("o", 10) + "\nremoved\n" + lines("p", 10),
            newText = lines("o", 10) + "\n" + lines("p", 10),
        )

        val layout = HistoryDiffLayoutBuilder.build(diff, contextLines = 3)

        assertEquals(1, layout.changeCount)
        assertEquals(4, layout.changePositions.first())
        assertEquals(9, layout.items.size)
        assertTrue(layout.items[0] is DiffItem.Gap)
        assertTrue(layout.items.last() is DiffItem.Gap)
    }

    @Test
    fun `When diff has deleted lines Then number only the snapshot lines`() {
        val diff = LineDiff.compute("a\nb\nc", "a\nc\nd")

        val layout = HistoryDiffLayoutBuilder.build(diff, contextLines = 3)

        val lineNumbers = layout.items.filterIsInstance<DiffItem.Line>().map { it.lineNumber }
        assertEquals(listOf(1, null, 2, 3), lineNumbers)
    }

    @Test
    fun `When lines are folded Then keep the snapshot numbering`() {
        val diff = LineDiff.compute(
            oldText = lines(10) + "\nremoved\nt1\nt2\nt3",
            newText = "added\n" + lines(10) + "\nt1\nt2\nt3",
        )

        val layout = HistoryDiffLayoutBuilder.build(diff, contextLines = 3)

        val lineNumbers = layout.items.filterIsInstance<DiffItem.Line>().map { it.lineNumber }
        assertEquals(
            listOf(1, 2, 3, 4, 9, 10, 11, null, 12, 13, 14),
            lineNumbers,
        )
    }

    private fun lines(count: Int): String = lines("line", count)

    private fun lines(prefix: String, count: Int): String {
        return (1..count).joinToString(separator = "\n") { index -> "$prefix $index" }
    }
}
