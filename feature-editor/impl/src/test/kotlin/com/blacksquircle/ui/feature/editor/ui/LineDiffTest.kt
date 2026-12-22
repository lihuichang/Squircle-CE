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

import com.blacksquircle.ui.feature.editor.api.diff.DiffType
import com.blacksquircle.ui.feature.editor.api.diff.LineDiff
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertFalse
import junit.framework.TestCase.assertTrue
import org.junit.Test
import kotlin.random.Random

class LineDiffTest {

    @Test
    fun `When texts are equal Then all lines are unchanged`() {
        val result = LineDiff.compute("a\nb\nc", "a\nb\nc")

        assertFalse(result.truncated)
        assertEquals(listOf("a", "b", "c"), result.rows.map { result.textOf(it) })
        assertTrue(result.rows.all { it.type == DiffType.UNCHANGED })
    }

    @Test
    fun `When a line is added Then mark it as inserted`() {
        val result = LineDiff.compute("a\nc", "a\nb\nc")

        assertEquals(
            listOf(DiffType.UNCHANGED, DiffType.INSERT, DiffType.UNCHANGED),
            result.rows.map { it.type },
        )
        assertEquals("b", result.textOf(result.rows[1]))
    }

    @Test
    fun `When a line is removed Then mark it as deleted`() {
        val result = LineDiff.compute("a\nb\nc", "a\nc")

        assertEquals(
            listOf(DiffType.UNCHANGED, DiffType.DELETE, DiffType.UNCHANGED),
            result.rows.map { it.type },
        )
        assertEquals("b", result.textOf(result.rows[1]))
    }

    @Test
    fun `When a line is changed Then keep delete and insert`() {
        val result = LineDiff.compute("a\nb", "a\nc")

        assertEquals(
            listOf(DiffType.UNCHANGED, DiffType.DELETE, DiffType.INSERT),
            result.rows.map { it.type },
        )
        assertEquals(listOf("a", "b", "c"), result.rows.map { result.textOf(it) })
    }

    @Test
    fun `When only empty text Then single line is returned`() {
        val result = LineDiff.compute("", "")

        assertFalse(result.truncated)
        assertEquals(1, result.rows.size)
    }

    @Test
    fun `When texts contain a trailing newline Then keep the empty last line`() {
        val result = LineDiff.compute("a\n", "a\nb\n")

        assertEquals(listOf("a", "b", ""), result.rows.map { result.textOf(it) })
    }

    @Test
    fun `When inputs vary Then rows still reconstruct both texts`() {
        val random = Random(48)
        repeat(200) {
            val oldText = randomText(random)
            val newText = randomText(random)

            val result = LineDiff.compute(oldText, newText)
            if (result.truncated) {
                return@repeat
            }

            val fromOld = result.rows
                .filter { row -> row.type != DiffType.INSERT }
                .map { row -> result.textOf(row) }
            val fromNew = result.rows
                .filter { row -> row.type != DiffType.DELETE }
                .map { row -> result.textOf(row) }

            assertEquals(oldText, fromOld.joinToString(separator = "\n"))
            assertEquals(newText, fromNew.joinToString(separator = "\n"))
        }
    }

    @Test
    fun `When a small file is fully rewritten Then still diff it`() {
        val oldText = (1..300).joinToString(separator = "\n") { index -> "old $index" }
        val newText = (1..300).joinToString(separator = "\n") { index -> "new $index" }

        val result = LineDiff.compute(oldText, newText)

        assertFalse(result.truncated)
        assertEquals(600, result.rows.size)
        assertEquals(300, result.rows.count { it.type == DiffType.DELETE })
        assertEquals(300, result.rows.count { it.type == DiffType.INSERT })
    }

    @Test
    fun `When a line is very long Then cut it for the display only`() {
        val longLine = "x".repeat(2000)

        val result = LineDiff.compute(longLine, longLine)
        val row = result.rows.first()

        assertEquals(2000, result.textOf(row).length)
        assertEquals(501, result.displayTextOf(row).length)
        assertTrue(result.displayTextOf(row).endsWith("…"))
    }

    private fun randomText(random: Random): String {
        val lines = random.nextInt(0, 12)
        return (0..lines).joinToString(separator = "\n") {
            "line ${random.nextInt(0, 6)}"
        }
    }
}