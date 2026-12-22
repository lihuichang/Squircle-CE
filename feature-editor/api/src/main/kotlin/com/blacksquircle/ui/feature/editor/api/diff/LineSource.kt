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
 * Random access to the lines of a text without splitting it up front.
 * Only the line ends and the line hashes are kept, the lines themselves are
 * materialized on demand, so a big text costs a couple of ints per line instead
 * of a copy of every line.
 */
internal class LineSource(private val text: String) {

    val size: Int
    private val ends: IntArray
    private val hashes: IntArray

    init {
        var count = 1
        for (char in text) {
            if (char == '\n') {
                count++
            }
        }
        size = count
        ends = IntArray(count)
        hashes = IntArray(count)

        var line = 0
        var hash = 0
        for (index in text.indices) {
            val char = text[index]
            if (char == '\n') {
                ends[line] = index
                hashes[line] = hash
                line++
                hash = 0
            } else {
                hash = hash * 31 + char.code
            }
        }
        ends[line] = text.length
        hashes[line] = hash
    }

    fun lineAt(index: Int): String {
        return text.substring(startOf(index), ends[index])
    }

    /** Compares the lines without allocating the strings. */
    fun matches(other: LineSource, index: Int, otherIndex: Int): Boolean {
        if (hashes[index] != other.hashes[otherIndex]) {
            return false
        }
        val start = startOf(index)
        val otherStart = other.startOf(otherIndex)
        val length = ends[index] - start
        if (length != other.ends[otherIndex] - otherStart) {
            return false
        }
        return text.regionMatches(start, other.text, otherStart, length)
    }

    private fun startOf(index: Int): Int {
        return if (index == 0) 0 else ends[index - 1] + 1
    }
}
