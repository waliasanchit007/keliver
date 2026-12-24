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
@file:OptIn(ExperimentalTestApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import hosttemplate.KeliverSwapContent
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The 0.5 host template's update swap under a screen reader (`KeliverSwapContent`): the content that replaced another is a
 * new pane (Android) and is told as a screen change (iOS, counted here by the template's JVM stand-in).
 */
class TemplateSwapAnnouncementTest {
  private fun pane(content: String) =
    SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, hosttemplate.SWAP_PANE_TITLE) and hasAnyDescendant(hasTestTag(content))

  private val anyPane = SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle)

  private class Owner(state: Lifecycle.State) : LifecycleOwner {
    override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = state }
  }

  @Test fun theContentThatReplacedAnotherIsANewPaneAndIsToldOnce() = runComposeUiTest {
    var front by mutableStateOf("one")
    var back by mutableStateOf<String?>(null)
    val owner = Owner(Lifecycle.State.RESUMED)
    val composed = mutableListOf<String>()
    val titles = hosttemplate.swapPaneTitleReads
    setContent {
      CompositionLocalProvider(LocalLifecycleOwner provides owner) {
        Box(Modifier.size(100.dp)) {
          KeliverSwapContent(front, back) { app, hidden ->
            remember { composed.add(app) }
            Box(Modifier.size(10.dp).testTag(if (hidden) "hidden-$app" else app))
          }
        }
      }
    }
    val before = hosttemplate.screenChangedPosts
    waitForIdle()
    onAllNodes(anyPane).assertCountEquals(0) // opening the screen is not a swap
    assertEquals(before, hosttemplate.screenChangedPosts)
    assertEquals(titles, hosttemplate.swapPaneTitleReads, "and the title is not even looked up")

    back = "two" // loaded, composed beneath
    waitForIdle()
    onAllNodes(anyPane).assertCountEquals(0)
    assertEquals(before, hosttemplate.screenChangedPosts)

    front = "two" // its first changes: the swap
    back = null
    waitForIdle()
    onAllNodes(anyPane).assertCountEquals(1)
    onAllNodes(pane("two")).assertCountEquals(1)
    assertEquals(before + 1, hosttemplate.screenChangedPosts)
    // The same composition that was beneath is now on top: nothing was built again.
    assertEquals(listOf("one", "two"), composed)

    back = "three"
    waitForIdle()
    front = "three"
    back = null
    waitForIdle()
    onAllNodes(anyPane).assertCountEquals(1)
    onAllNodes(pane("three")).assertCountEquals(1)
    assertEquals(before + 2, hosttemplate.screenChangedPosts)
  }

  @Test fun aScreenNotShownPostsNothing() = runComposeUiTest {
    var front by mutableStateOf("one")
    val owner = Owner(Lifecycle.State.CREATED)
    setContent {
      CompositionLocalProvider(LocalLifecycleOwner provides owner) {
        KeliverSwapContent(front, null) { app, _ -> Box(Modifier.size(10.dp).testTag(app)) }
      }
    }
    val before = hosttemplate.screenChangedPosts
    waitForIdle()
    front = "two"
    waitForIdle()
    assertEquals(before, hosttemplate.screenChangedPosts)
  }
}
