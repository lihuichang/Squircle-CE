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

package com.blacksquircle.ui.feature.editor.data.extensions

import com.blacksquircle.ui.core.settings.SettingsManager
import com.blacksquircle.ui.filesystem.base.model.FileParams
import com.blacksquircle.ui.filesystem.base.model.LineBreak
import java.nio.charset.Charset

internal fun charsetFor(charsetName: String): Charset = try {
    Charset.forName(charsetName)
} catch (e: Throwable) {
    e.printStackTrace()
    Charsets.UTF_8
}

internal fun SettingsManager.fileParamsForOpening(): FileParams {
    return FileParams(
        chardet = encodingAutoDetect,
        charset = charsetFor(encodingForOpening),
    )
}

internal fun SettingsManager.fileParamsForSaving(): FileParams {
    return FileParams(
        charset = charsetFor(encodingForSaving),
        linebreak = LineBreak.of(lineBreakForSaving),
    )
}