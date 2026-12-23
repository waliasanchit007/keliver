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
package dev.keliver.compose.core.composeui.samples.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.text.input.TextFieldState
import dev.keliver.compose.foundation.text.input.delete
import dev.keliver.compose.foundation.text.input.insert
import dev.keliver.compose.foundation.text.input.placeCursorAtEnd
import dev.keliver.compose.foundation.text.input.rememberTextFieldState
import dev.keliver.compose.foundation.text.input.selectAll
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.text.TextRange
import dev.keliver.compose.ui.text.substring
import dev.keliver.compose.ui.unit.dp

/**
 * (Not in `samples/guest`: that directory holds exactly the files the portal's ingest test checks, and this panel's locals are
 * RawCode there by the known limits of the grammar. Its package is the same, so the test imports it as the others.)
 *
 * Design §45.2: a selection written as in Compose, one source for the guest and for native Compose (the two copies differ
 * only in their imports). The state is made with an initial selection and read with `substring(range)`, `min`, `max`, `length`
 * and `collapsed`; `edit { selection = … }`, `placeCursorAtEnd()` and `selectAll()` move it.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SelectionPanel() {
  val initial = rememberTextFieldState("Initial text", TextRange(0, 7))
  val moved = rememberTextFieldState("Hello Compose")
  val ended = rememberTextFieldState("cursor goes last")
  val all = rememberTextFieldState("pick it all")
  // Compose's own `BasicTextFieldStateEditSample`, as written there.
  val edited = remember {
    val state = TextFieldState("hello world!")
    state.edit {
      insert(5, ",")
      delete(12, 13)
      append("Compose")
      replace(0, 5, "goodbye")
      selection = TextRange(9, 16)
    }
    state
  }
  // The rest of the buffer's public selection API, so that native Compose says which names are members.
  val probed = remember {
    val state = TextFieldState("probe")
    var seen = ""
    state.edit {
      selection = TextRange(1, 2)
      placeCursorAfterCharAt(0)
      placeCursorBeforeCharAt(1)
      seen = "" + hasSelection + charAt(0) + originalText + originalSelection + asCharSequence() + length
      append('x')
      append("y")
      revertAllChanges()
    }
    seen + state.selection
  }
  LaunchedEffect(Unit) {
    moved.edit { selection = TextRange(6, 13) }
    ended.edit {
      selection = TextRange(0, 6)
      placeCursorAtEnd()
    }
    all.edit { selectAll() }
  }
  Column(Modifier.padding(8.dp)) {
    TextField(state = initial)
    Text("initial: " + initial.text.substring(initial.selection) + " " + initial.selection.length)
    Text("moved: " + moved.text.substring(moved.selection) + " " + moved.selection.min + ".." + moved.selection.max)
    Text("ended collapsed: " + ended.selection.collapsed + " at " + ended.selection.end)
    Text("all: " + all.text.substring(all.selection) + " " + (all.selection == TextRange(0, all.text.length)))
    Text("edited: " + edited.text + " " + edited.text.substring(edited.selection))
    Text("probed: $probed")
    Text("zero: " + TextRange.Zero.collapsed + " " + (TextRange(2, 5) in TextRange(1, 6)) + " " + TextRange(5, 2).reversed)
  }
}
