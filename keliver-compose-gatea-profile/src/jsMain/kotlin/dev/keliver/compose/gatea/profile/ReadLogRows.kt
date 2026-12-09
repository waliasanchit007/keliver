/*
 * Copyright (C) 2026 Keliver contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.gatea.profile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import dev.keliver.compose.animation.core.AnimatedReadLog
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.alpha
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.KeliverGeneratedApi

/*
 * MS4-20b: the read log's cost on a list-heavy pass (docs/COMPOSE_GENERATOR_DESIGN.md §28). The animated
 * rows each read one `animateFloatAsState` value and pass it to `Modifier.alpha` (a read, then a matched
 * stub); the plain rows are the control, with the same widgets and a plain alpha. The difference of the
 * two in QuickJS is the log's cost. QuickJsProfile.kt `readlog=<rows>` runs them.
 *
 * MS4-20d: a third variant, the bypass: the animated rows with the read log switched off (`unlogged`), so each row
 * still builds its `animate*AsState` call site and reference but nothing is appended or matched. Animated minus
 * bypass is the log's own share (append, match, the pass check); bypass minus plain is the reference's (the
 * call site, its State, the spec's wire and the `AnimatedRef`, rebuilt on every recomposition before MS4-20d).
 */

@Composable
internal fun ReadLogRowsAnimated(n: Int, on: Boolean) {
  Column {
    repeat(n) { i ->
      val alpha by animateFloatAsState(if (on) 1f else 0.4f, label = "row")
      Box(Modifier.size(24.dp).alpha(alpha).background(Color(0xFF6750A4 + i)))
    }
  }
}

@Composable
internal fun ReadLogRowsBypass(n: Int, on: Boolean) {
  Column {
    AnimatedReadLog.unlogged {
      repeat(n) { i ->
        val alpha by animateFloatAsState(if (on) 1f else 0.4f, label = "row")
        Box(Modifier.size(24.dp).alpha(alpha).background(Color(0xFF6750A4 + i)))
      }
    }
  }
}

/** MS4-20d attribution: the `animateFloatAsState` call per row, its value never read (a plain alpha). */
@Composable
internal fun ReadLogRowsCallOnly(n: Int, on: Boolean) {
  Column {
    repeat(n) { i ->
      animateFloatAsState(if (on) 1f else 0.4f, label = "row")
      Box(Modifier.size(24.dp).alpha(if (on) 1f else 0.4f).background(Color(0xFF6750A4 + i)))
    }
  }
}

/** MS4-20d attribution: a plain Compose state per row, written in composition and read (what the call site's State is made of). */
@Composable
internal fun ReadLogRowsState(n: Int, on: Boolean) {
  Column {
    repeat(n) { i ->
      val s = remember { mutableStateOf(0.4f) }
      s.value = if (on) 1f else 0.4f
      Box(Modifier.size(24.dp).alpha(s.value).background(Color(0xFF6750A4 + i)))
    }
  }
}

/**
 * MS4-20d: the "N animated values on the opening screen" case: [n] one-widget rows in the pass that composes the
 * opened detail (`animopen=<n>`, `animkind=animated|bypass|plain`; see ProfileRun). Each reads one
 * `animateFloatAsState` value for `Modifier.alpha`, as an opening screen's fade-in does.
 */
@Composable
internal fun OpenValues(n: Int, kind: String) {
  when (kind) {
    "plain" -> Column { repeat(n) { Box(Modifier.size(24.dp).alpha(1f)) } }
    "bypass" -> AnimatedReadLog.unlogged { Column { repeat(n) { OpenValueRow() } } }
    else -> Column { repeat(n) { OpenValueRow() } }
  }
}

@Composable
private fun OpenValueRow() {
  val alpha by animateFloatAsState(1f, label = "open")
  Box(Modifier.size(24.dp).alpha(alpha))
}

@Composable
internal fun ReadLogRowsPlain(n: Int, on: Boolean) {
  Column {
    repeat(n) { i ->
      Box(Modifier.size(24.dp).alpha(if (on) 1f else 0.4f).background(Color(0xFF6750A4 + i)))
    }
  }
}
