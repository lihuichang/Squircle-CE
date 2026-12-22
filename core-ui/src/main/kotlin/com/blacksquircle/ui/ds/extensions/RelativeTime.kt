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

package com.blacksquircle.ui.ds.extensions

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.blacksquircle.ui.ds.R

private const val MINUTE_MS = 60_000L
private const val HOUR_MS = 60 * MINUTE_MS
private const val DAY_MS = 24 * HOUR_MS
private const val MONTH_MS = 30 * DAY_MS
private const val YEAR_MS = 365 * DAY_MS

/**
 * Describes the moment in time relative to [now], e.g. "2 minutes ago".
 */
@Composable
fun relativeTime(timestamp: Long, now: Long): String {
    val elapsed = now - timestamp
    return when {
        elapsed < MINUTE_MS -> stringResource(R.string.relative_time_now)
        elapsed < HOUR_MS -> plural(R.plurals.relative_time_minutes, elapsed / MINUTE_MS)
        elapsed < DAY_MS -> plural(R.plurals.relative_time_hours, elapsed / HOUR_MS)
        elapsed < MONTH_MS -> plural(R.plurals.relative_time_days, elapsed / DAY_MS)
        elapsed < YEAR_MS -> plural(R.plurals.relative_time_months, elapsed / MONTH_MS)
        else -> plural(R.plurals.relative_time_years, elapsed / YEAR_MS)
    }
}

@Composable
private fun plural(id: Int, count: Long): String {
    return pluralStringResource(id, count.toInt(), count)
}
