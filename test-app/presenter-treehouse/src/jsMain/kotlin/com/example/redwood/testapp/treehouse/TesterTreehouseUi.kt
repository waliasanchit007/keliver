/*
 * Copyright (C) 2024 Square, Inc.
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
package com.example.redwood.testapp.treehouse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.BackHandler
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.treehouse.TreehouseUi
import com.example.redwood.testapp.compose.Button
import com.example.redwood.testapp.compose.TextInput

class TesterTreehouseUi(
  private val hostApi: HostApi,
) : TreehouseUi {
  @Composable
  override fun Show() {
    var content by remember { mutableStateOf(Content.InitialValue) }
    content.Show(
      changeContent = { newContent -> content = newContent },
      log = { message -> hostApi.log(message) },
    )
  }

  enum class Content {
    InitialValue {
      @Composable
      override fun Show(
        changeContent: (Content) -> Unit,
        log: (String) -> Unit,
      ) {
        TextInput(
          text = "what would you like to see?",
          customType = null,
          onChange = { nextStateName ->
            changeContent(Content.valueOf(nextStateName))
          },
        )
      }
    },

    GuestLifecycleTestShowDisposable {
      @Composable
      override fun Show(
        changeContent: (Content) -> Unit,
        log: (String) -> Unit,
      ) {
        DisposableEffect(log) {
          log("DisposableEffect.effect()")
          onDispose {
            log("DisposableEffect.dispose()")
          }
        }
        Button(
          text = "Next",
          onClick = {
            changeContent(Empty)
          },
        )
      }
    },

    TreehouseTesterTestHappyPathStep2 {
      @Composable
      override fun Show(
        changeContent: (Content) -> Unit,
        log: (String) -> Unit,
      ) {
        Button(
          text = "This is TreehouseTesterTestHappyPathStep2",
          onClick = {
          },
        )
      }
    },

    /** Reports the host's optional features as the guest sees them ([LocalHostFeatures]). */
    HostFeaturesTestReport {
      @OptIn(ExperimentalKeliverHostFeaturesApi::class)
      @Composable
      override fun Show(
        changeContent: (Content) -> Unit,
        log: (String) -> Unit,
      ) {
        Button(
          text = "features: " + LocalHostFeatures.current.sorted().joinToString(","),
          onClick = {
          },
        )
      }
    },

    /** Logs what it is told and the system's back, in the order the guest gets them. */
    SystemBackTestLog {
      @Composable
      override fun Show(
        changeContent: (Content) -> Unit,
        log: (String) -> Unit,
      ) {
        BackHandler { log("back") }
        TextInput(
          text = "log",
          customType = null,
          onChange = { log(it) },
        )
      }
    },

    Empty {
      @Composable
      override fun Show(
        changeContent: (Content) -> Unit,
        log: (String) -> Unit,
      ) {
      }
    },

    ;

    @Composable
    abstract fun Show(
      changeContent: (Content) -> Unit,
      log: (String) -> Unit,
    )
  }
}
