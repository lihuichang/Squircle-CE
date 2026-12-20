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

package com.blacksquircle.ui.feature.editor.api.versions

data class DiffRow(
    val type: DiffType,
    val text: String,
)

enum class DiffType {
    UNCHANGED,
    INSERT,
    DELETE,
}

data class VersionDiff(
    val rows: List<DiffRow>,
    val truncated: Boolean,
)

/**
 * Line based diff of two texts using Myers algorithm.
 * Returns the plain new text when the input is too large to diff.
 */
object LineDiff {

    // Limits keep the trace memory bounded on low-end devices.
    private const val MAX_LINES = 3000
    private const val MAX_EDIT_DISTANCE = 400

    fun compute(oldText: String, newText: String): VersionDiff {
        val oldLines = oldText.split('\n')
        val newLines = newText.split('\n')

        if (oldLines.size > MAX_LINES || newLines.size > MAX_LINES) {
            return plainResult(newLines)
        }

        val trace = ArrayList<HashMap<Int, Int>>()
        val v = HashMap<Int, Int>()
        var found = false
        val maxDistance = minOf(oldLines.size + newLines.size, MAX_EDIT_DISTANCE)

        for (distance in 0..maxDistance) {
            trace.add(HashMap(v))
            var diagonal = -distance
            while (diagonal <= distance) {
                val down = diagonal == -distance ||
                    (diagonal != distance && (v[diagonal - 1] ?: 0) < (v[diagonal + 1] ?: 0))
                var x = if (down) (v[diagonal + 1] ?: 0) else (v[diagonal - 1] ?: 0) + 1
                var y = x - diagonal
                while (x < oldLines.size && y < newLines.size && oldLines[x] == newLines[y]) {
                    x++
                    y++
                }
                v[diagonal] = x
                if (x >= oldLines.size && y >= newLines.size) {
                    found = true
                    break
                }
                diagonal += 2
            }
            if (found) {
                break
            }
        }

        if (!found) {
            return plainResult(newLines)
        }

        val rows = ArrayList<DiffRow>()
        var x = oldLines.size
        var y = newLines.size

        for (distance in trace.indices.reversed()) {
            val snapshot = trace[distance]
            val diagonal = x - y
            val down = diagonal == -distance ||
                (diagonal != distance &&
                    (snapshot[diagonal - 1] ?: 0) < (snapshot[diagonal + 1] ?: 0))
            val prevDiagonal = if (down) diagonal + 1 else diagonal - 1
            val prevX = snapshot[prevDiagonal] ?: 0
            val prevY = prevX - prevDiagonal

            while (x > prevX && y > prevY) {
                rows.add(DiffRow(DiffType.UNCHANGED, oldLines[x - 1]))
                x--
                y--
            }
            if (distance > 0) {
                if (x == prevX) {
                    rows.add(DiffRow(DiffType.INSERT, newLines[y - 1]))
                    y--
                } else {
                    rows.add(DiffRow(DiffType.DELETE, oldLines[x - 1]))
                    x--
                }
            }
        }

        rows.reverse()
        return VersionDiff(rows = rows, truncated = false)
    }

    private fun plainResult(lines: List<String>): VersionDiff {
        return VersionDiff(
            rows = lines.map { line -> DiffRow(DiffType.UNCHANGED, line) },
            truncated = true,
        )
    }
}