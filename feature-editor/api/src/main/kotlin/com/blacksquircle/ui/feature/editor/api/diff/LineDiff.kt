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

/**
 * Points to a line instead of holding its text, so the diff itself does not
 * duplicate the compared texts in memory.
 *
 * [index] is the line index in the snapshot for the unchanged and inserted lines,
 * and the line index in the current file for the deleted ones.
 */
data class DiffRow(
    val type: DiffType,
    val index: Int,
)

enum class DiffType {
    UNCHANGED,
    INSERT,
    DELETE,
}

class HistoryDiff internal constructor(
    private val old: LineSource?,
    private val new: LineSource,
    val rows: List<DiffRow>,
    val truncated: Boolean,
) {

    /** Returns the line text, materializing it only when it is displayed. */
    fun textOf(row: DiffRow): String {
        return when (row.type) {
            DiffType.DELETE -> old?.lineAt(row.index) ?: new.lineAt(row.index)
            DiffType.UNCHANGED, DiffType.INSERT -> new.lineAt(row.index)
        }
    }

    /**
     * A single very long line (a minified file, for example) makes the text layout
     * extremely slow, so the preview only renders its beginning.
     */
    fun displayTextOf(row: DiffRow): String {
        val text = textOf(row)
        if (text.length <= MAX_RENDER_LINE_LENGTH) {
            return text
        }
        /** Don't cut a surrogate pair in half */
        val end = if (text[MAX_RENDER_LINE_LENGTH - 1].isHighSurrogate()) {
            MAX_RENDER_LINE_LENGTH - 1
        } else {
            MAX_RENDER_LINE_LENGTH
        }
        return text.take(end) + "…"
    }
}

private const val MAX_RENDER_LINE_LENGTH = 500

/**
 * Line based diff of two texts using Myers algorithm.
 * Returns the plain new text when the input is too large to diff.
 */
object LineDiff {

    // Limits keep the trace memory and the computation time bounded on low-end devices.
    private const val MAX_LINES = 20_000
    private const val MIN_EDIT_DISTANCE = 400
    private const val MAX_EDIT_DISTANCE = 1_200
    private const val MAX_COMPARISONS = 25_000_000

    fun compute(oldText: String, newText: String): HistoryDiff {
        val old = LineSource(oldText)
        val new = LineSource(newText)

        if (old.size > MAX_LINES || new.size > MAX_LINES) {
            return plainResult(new)
        }

        val limit = minOf(old.size + new.size, editDistanceLimit(old.size, new.size))
        val offset = limit + 1
        val v = IntArray(2 * offset + 1)
        val trace = ArrayList<IntArray>(limit + 1)
        var found = false
        var foundDistance = -1

        for (distance in 0..limit) {
            // The window [-distance, distance] is all the previous step can answer
            trace.add(v.copyOfRange(offset - distance, offset + distance + 1))
            var diagonal = -distance
            while (diagonal <= distance) {
                val down = diagonal == -distance ||
                    (diagonal != distance &&
                        v[offset + diagonal - 1] < v[offset + diagonal + 1])
                var x = if (down) v[offset + diagonal + 1] else v[offset + diagonal - 1] + 1
                var y = x - diagonal
                while (x < old.size && y < new.size && old.matches(new, x, y)) {
                    x++
                    y++
                }
                v[offset + diagonal] = x
                if (x >= old.size && y >= new.size) {
                    found = true
                    foundDistance = distance
                    break
                }
                diagonal += 2
            }
            if (found) {
                break
            }
        }

        if (!found) {
            return plainResult(new)
        }

        return HistoryDiff(
            old = old,
            new = new,
            rows = buildRows(old, new, trace, foundDistance),
            truncated = false,
        )
    }

    /**
     * The budget follows the text size, so that small files can afford a complete
     * rewrite while huge ones stay fast. The trace memory grows with the square of
     * the distance, hence the upper bound.
     */
    private fun editDistanceLimit(oldSize: Int, newSize: Int): Int {
        val steps = oldSize + newSize + 1
        return (MAX_COMPARISONS / steps).coerceIn(MIN_EDIT_DISTANCE, MAX_EDIT_DISTANCE)
    }

    private fun buildRows(
        old: LineSource,
        new: LineSource,
        trace: List<IntArray>,
        lastDistance: Int,
    ): List<DiffRow> {
        val rows = ArrayList<DiffRow>()
        var x = old.size
        var y = new.size

        for (distance in lastDistance downTo 0) {
            val snapshot = trace[distance]
            val diagonal = x - y
            val down = diagonal == -distance ||
                (diagonal != distance &&
                    valueAt(snapshot, distance, diagonal - 1) < valueAt(snapshot, distance, diagonal + 1))
            val prevDiagonal = if (down) diagonal + 1 else diagonal - 1
            val prevX = valueAt(snapshot, distance, prevDiagonal)
            val prevY = prevX - prevDiagonal

            while (x > prevX && y > prevY) {
                rows.add(DiffRow(DiffType.UNCHANGED, y - 1))
                x--
                y--
            }
            if (distance > 0) {
                if (x == prevX) {
                    rows.add(DiffRow(DiffType.INSERT, y - 1))
                    y--
                } else {
                    rows.add(DiffRow(DiffType.DELETE, x - 1))
                    x--
                }
            }
        }

        rows.reverse()
        return rows
    }

    /**
     * The trace keeps only the diagonals of the current step, the ones outside
     * of it were never reached and behave like zeroes.
     */
    private fun valueAt(snapshot: IntArray, distance: Int, diagonal: Int): Int {
        return if (diagonal < -distance || diagonal > distance) {
            0
        } else {
            snapshot[diagonal + distance]
        }
    }

    private fun plainResult(new: LineSource): HistoryDiff {
        val rows = ArrayList<DiffRow>(new.size)
        for (index in 0 until new.size) {
            rows.add(DiffRow(DiffType.UNCHANGED, index))
        }
        return HistoryDiff(
            old = null,
            new = new,
            rows = rows,
            truncated = true,
        )
    }
}
