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

package com.blacksquircle.ui.feature.editor.api.diff

sealed interface DiffItem {

    /**
     * @param changeIndex zero-based index of the changed block this line belongs to,
     * -1 for the unchanged lines. The preview uses it to highlight the current block.
     * @param lineNumber one-based line number of the saved snapshot, null for the
     * deleted lines because they are not a part of the snapshot.
     */
    data class Line(
        val row: DiffRow,
        val changeIndex: Int = -1,
        val lineNumber: Int? = null,
    ) : DiffItem

    /** Unchanged lines that are hidden behind the "expand" row. */
    data class Gap(val id: Int, val hiddenCount: Int) : DiffItem

    /** Placed after the revealed lines, so the block can be folded again. */
    data class Collapse(val id: Int, val hiddenCount: Int) : DiffItem
}

data class HistoryDiffLayout(
    val items: List<DiffItem>,
    /** Item positions where the changed blocks start, in the display order. */
    val changePositions: List<Int>,
) {
    val changeCount: Int
        get() = changePositions.size

    /** Digits needed by the widest line number, the gutter width is based on it. */
    val lineNumberDigits: Int
        get() {
            val lastLineNumber = items.asSequence()
                .filterIsInstance<DiffItem.Line>()
                .mapNotNull { line -> line.lineNumber }
                .maxOrNull() ?: 1
            var digits = 1
            var rest = lastLineNumber
            while (rest >= 10) {
                rest /= 10
                digits++
            }
            return digits
        }
}

/**
 * Flattens the diff rows into the list that is displayed in the preview.
 * Unchanged lines that are far from the changes are folded into the gaps.
 */
object HistoryDiffLayoutBuilder {

    const val DEFAULT_CONTEXT_LINES = 3
    val CONTEXT_LINES_OPTIONS = listOf(1, DEFAULT_CONTEXT_LINES, 5, 10)

    fun build(
        diff: HistoryDiff,
        contextLines: Int,
        expandedGaps: Set<Int> = emptySet(),
    ): HistoryDiffLayout {
        val rows = diff.rows
        if (diff.truncated) {
            return HistoryDiffLayout(
                items = rows.mapIndexed { index, row -> DiffItem.Line(row, lineNumber = index + 1) },
                changePositions = emptyList(),
            )
        }

        /** Numbered before folding, otherwise the folded lines would shift the numbers */
        val lineNumbers = ArrayList<Int?>(rows.size)
        var snapshotLine = 1
        rows.forEach { row ->
            if (row.type == DiffType.DELETE) {
                lineNumbers.add(null)
            } else {
                lineNumbers.add(snapshotLine++)
            }
        }

        val runs = splitRuns(rows)
        val items = ArrayList<DiffItem>(rows.size)
        val changePositions = ArrayList<Int>()
        val context = contextLines.coerceAtLeast(0)

        fun addRange(start: Int, end: Int, changeIndex: Int) {
            for (index in start until end) {
                items.add(
                    DiffItem.Line(
                        row = rows[index],
                        changeIndex = changeIndex,
                        lineNumber = lineNumbers[index],
                    )
                )
            }
        }

        runs.forEachIndexed { index, run ->
            if (run.changed) {
                val changeIndex = changePositions.size
                changePositions.add(items.size)
                addRange(run.start, run.end, changeIndex)
                return@forEachIndexed
            }

            val hasChangeBefore = runs.subList(0, index).any { it.changed }
            val hasChangeAfter = runs.subList(index + 1, runs.size).any { it.changed }
            if (!hasChangeBefore && !hasChangeAfter) {
                addRange(run.start, run.end, -1)
                return@forEachIndexed
            }

            val keepHead = if (hasChangeBefore) context else 0
            val keepTail = if (hasChangeAfter) context else 0
            if (run.end - run.start <= keepHead + keepTail) {
                addRange(run.start, run.end, -1)
                return@forEachIndexed
            }

            addRange(run.start, run.start + keepHead, -1)
            val hiddenStart = run.start + keepHead
            val hiddenEnd = run.end - keepTail
            val hiddenCount = hiddenEnd - hiddenStart
            if (expandedGaps.contains(index)) {
                addRange(hiddenStart, hiddenEnd, -1)
                items.add(DiffItem.Collapse(id = index, hiddenCount = hiddenCount))
            } else {
                items.add(DiffItem.Gap(id = index, hiddenCount = hiddenCount))
            }
            addRange(hiddenEnd, run.end, -1)
        }
        return HistoryDiffLayout(items = items, changePositions = changePositions)
    }

    private class Run(val changed: Boolean, val start: Int, val end: Int)

    private fun splitRuns(rows: List<DiffRow>): List<Run> {
        if (rows.isEmpty()) {
            return emptyList()
        }
        val runs = ArrayList<Run>()
        var start = 0
        while (start < rows.size) {
            val changed = rows[start].type != DiffType.UNCHANGED
            var end = start + 1
            while (end < rows.size && (rows[end].type != DiffType.UNCHANGED) == changed) {
                end++
            }
            runs.add(Run(changed = changed, start = start, end = end))
            start = end
        }
        return runs
    }
}
