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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalMap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.window.Dialog
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.widget.Widget
import dev.keliver.widget.compose.LocalRootObjects
import dev.keliver.widget.compose.RootObjects
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame

/**
 * What [ScopedChildren.Render] provides, and where: the root's two locals once at the root and again in a window, nothing in the
 * slots between (every widget of a new screen has some, and providing in each was a third of an open's added work on the A12).
 */
class RootLocalsTest {
  private class Links : UriHandler {
    override fun openUri(uri: String) = Unit
  }

  private class Drawn(private val content: @Composable () -> Unit) : Widget<@Composable (Modifier) -> Unit> {
    override var modifier: KeliverModifier = KeliverModifier
    override val value: @Composable (Modifier) -> Unit = { content() }
  }

  private fun slot(content: @Composable () -> Unit) = ScopedChildren().apply { insert(0, Drawn(content)) }

  @Test fun aSlotInsideTheRootProvidesNothing() = runComposeUiTest {
    var outer: CompositionLocalMap? = null
    var inner: CompositionLocalMap? = null
    val nested = slot { inner = currentComposer.currentCompositionLocalMap }
    val root = slot {
      outer = currentComposer.currentCompositionLocalMap
      nested.Render(null)
    }
    setContent { root.Render(null) }
    waitForIdle()
    assertNotNull(outer)
    assertSame(outer, inner)
  }

  /** A host widget's own window around a slot that nothing marks as a window's. */
  @Test fun aSlotInAnUnmarkedWindowHasTheRootsLinksAndObjects() = runComposeUiTest {
    val links = Links()
    var rootObjects: RootObjects? = null
    var seenObjects: RootObjects? = null
    var seenLinks: UriHandler? = null
    val inTheWindow = slot {
      seenLinks = LocalUriHandler.current
      seenObjects = LocalRootObjects.current
    }
    val root = slot {
      rootObjects = LocalRootObjects.current
      Dialog(onDismissRequest = {}) { inTheWindow.Render(null) }
    }
    setContent { CompositionLocalProvider(LocalUriHandler provides links) { root.Render(null) } }
    waitForIdle()
    assertSame<UriHandler?>(links, seenLinks)
    assertNotNull(rootObjects)
    assertSame(rootObjects, seenObjects)
  }

  /** The host swaps its link rules while the screen is shown: every slot follows, and none starts again. */
  @Test fun aChangedHandlerReachesASlotThatKeepsItsState() = runComposeUiTest {
    val first = Links()
    val second = Links()
    var links by mutableStateOf(first)
    val seen = mutableListOf<UriHandler>()
    var started = 0
    val nested = slot {
      remember { started++ }
      val now = LocalUriHandler.current
      if (seen.lastOrNull() !== now) seen += now
    }
    val root = slot { nested.Render(null) }
    setContent { CompositionLocalProvider(LocalUriHandler provides links) { root.Render(null) } }
    waitForIdle()
    links = second
    waitForIdle()
    assertEquals(listOf<UriHandler>(first, second), seen)
    assertEquals(1, started)
  }
}
