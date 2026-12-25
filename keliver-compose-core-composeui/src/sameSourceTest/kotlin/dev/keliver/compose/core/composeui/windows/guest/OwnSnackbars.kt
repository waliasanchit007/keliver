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
package dev.keliver.compose.core.composeui.windows.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.material3.Scaffold
import dev.keliver.compose.material3.Snackbar
import dev.keliver.compose.material3.SnackbarData
import dev.keliver.compose.material3.SnackbarDuration
import dev.keliver.compose.material3.SnackbarHost
import dev.keliver.compose.material3.SnackbarHostState
import dev.keliver.compose.material3.SnackbarVisuals
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextButton
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** A message with more in it than Compose's four values. */
class Removed(val item: String) : SnackbarVisuals {
  override val message = "$item removed"
  override val actionLabel = "Undo"
  override val withDismissAction = true
  override val duration = SnackbarDuration.Indefinite
}

/** An app's own look of a snackbar: its own row for a message of its own, Material's look in the app's colours for any other. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun OwnSnackbars() {
  val scope = rememberCoroutineScope()
  val messages = remember { SnackbarHostState() }
  var answer by remember { mutableStateOf("none") }
  Scaffold(
    snackbarHost = {
      SnackbarHost(messages) { data ->
        val removed = data.visuals as? Removed
        if (removed == null) {
          Snackbar(data, containerColor = Color(0xFF204060), contentColor = Color.White, actionColor = Color.Yellow, shape = RoundedCornerShape(2.dp))
        } else {
          Row(Modifier.padding(12.dp)) {
            Text("${removed.item} is gone")
            TextButton(onClick = { data.performAction() }) { Text("Bring back") }
            TextButton(onClick = { data.dismiss() }) { Text("Fine") }
          }
        }
      }
    },
  ) { padding ->
    Column(Modifier.padding(padding)) {
      Text("on show: ${messages.currentSnackbarData?.visuals?.message}")
      Text("answer: $answer")
      TextButton(onClick = { scope.launch { answer = messages.showSnackbar(Removed("Tea")).name } }) { Text("Remove") }
      TextButton(onClick = { scope.launch { answer = messages.showSnackbar("Saved", "Open", true).name } }) { Text("Save") }
      TextButton(onClick = { scope.launch { answer = messages.showSnackbar("Copied").name } }) { Text("Copy") }
      TextButton(
        onClick = {
          scope.launch { messages.showSnackbar(Removed("Milk")) }
          scope.launch { answer = messages.showSnackbar(Removed("Bread")).name }
        },
      ) { Text("Remove two") }
      TextButton(onClick = { messages.currentSnackbarData?.dismiss() }) { Text("Quiet") }
    }
  }
}

/** Material's look of one message, with every argument an app may give. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ColouredSnackbar(withDismissAction: Boolean, actionOnNewLine: Boolean) {
  val messages = remember { SnackbarHostState() }
  LaunchedEffect(Unit) { messages.showSnackbar("The file is in the cloud", "Open", withDismissAction, SnackbarDuration.Indefinite) }
  SnackbarHost(messages, Modifier.padding(4.dp)) { data ->
    Snackbar(
      data,
      Modifier.padding(6.dp),
      actionOnNewLine = actionOnNewLine,
      shape = RoundedCornerShape(16.dp),
      containerColor = Color(0xFF103018),
      contentColor = Color(0xFFE0FFE0),
      actionColor = Color.Cyan,
      actionContentColor = Color.Yellow,
      dismissActionContentColor = Color.Red,
    )
  }
}

/** Material's look with nothing given. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PlainSnackbar() {
  val messages = remember { SnackbarHostState() }
  LaunchedEffect(Unit) { messages.showSnackbar("Saved", "Undo", true, SnackbarDuration.Indefinite) }
  SnackbarHost(messages) { Snackbar(it) }
}

/** Two messages that say the same are two: the second starts afresh, and a late answer to the first is not one to it. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun EqualMessages() {
  val scope = rememberCoroutineScope()
  val messages = remember { SnackbarHostState() }
  var answers by remember { mutableStateOf("") }
  var held by remember { mutableStateOf<SnackbarData?>(null) }
  Scaffold(
    snackbarHost = {
      SnackbarHost(messages) { data ->
        var taps by remember { mutableStateOf(0) }
        Row(Modifier.padding(12.dp)) {
          Text("${data.visuals.message}, taps: $taps")
          TextButton(onClick = { taps++ }) { Text("Tap") }
          TextButton(onClick = { data.performAction() }) { Text("Undo") }
          TextButton(onClick = { data.dismiss() }) { Text("Close") }
        }
      }
    },
  ) { padding ->
    Column(Modifier.padding(padding)) {
      Text("answers:$answers")
      TextButton(
        onClick = {
          for (n in 1..2) {
            scope.launch {
              val answer = messages.showSnackbar("Item deleted", "Undo").name
              answers += " $n $answer"
            }
          }
        },
      ) { Text("Delete two") }
      TextButton(onClick = { held = messages.currentSnackbarData }) { Text("Hold") }
      TextButton(onClick = { held?.performAction() }) { Text("Late undo") }
    }
  }
}
