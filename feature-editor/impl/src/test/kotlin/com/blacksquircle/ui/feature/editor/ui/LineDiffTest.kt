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

import com.blacksquircle.ui.feature.editor.api.versions.DiffType
import com.blacksquircle.ui.feature.editor.api.versions.LineDiff
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertFalse
import junit.framework.TestCase.assertTrue
import org.junit.Test

class LineDiffTest {

    @Test
    fun `When texts are equal Then all lines are unchanged`() {
        val result = LineDiff.compute("a\nb\nc", "a\nb\nc")

        assertFalse(result.truncated)
        assertEquals(listOf("a", "b", "c"), result.rows.map { it.text })
        assertTrue(result.rows.all { it.type == DiffType.UNCHANGED })
    }

    @Test
    fun `When a line is added Then mark it as inserted`() {
        val result = LineDiff.compute("a\nc", "a\nb\nc")

        assertEquals(
            listOf(DiffType.UNCHANGED, DiffType.INSERT, DiffType.UNCHANGED),
            result.rows.map { it.type },
        )
        assertEquals("b", result.rows[1].text)
    }

    @Test
    fun `When a line is removed Then mark it as deleted`() {
        val result = LineDiff.compute("a\nb\nc", "a\nc")

        assertEquals(
            listOf(DiffType.UNCHANGED, DiffType.DELETE, DiffType.UNCHANGED),
            result.rows.map { it.type },
        )
        assertEquals("b", result.rows[1].text)
    }

    @Test
    fun `When a line is changed Then keep delete and insert`() {
        val result = LineDiff.compute("a\nb", "a\nc")

        assertEquals(
            listOf(DiffType.UNCHANGED, DiffType.DELETE, DiffType.INSERT),
            result.rows.map { it.type },
        )
        assertEquals(listOf("a", "b", "c"), result.rows.map { it.text })
    }

    @Test
    fun `When only empty text Then single line is returned`() {
        val result = LineDiff.compute("", "")

        assertFalse(result.truncated)
        assertEquals(1, result.rows.size)
    }
}