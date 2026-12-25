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
package dev.keliver.widget.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalMap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.remember
import dev.keliver.RedwoodCodegenApi

/**
 * Objects that belong to one ROOT of rendered widgets (what [ComposeWidgetChildren.Render] draws at the top of a tree) and are
 * shared by every widget below it, its slots and lazy items included (MS4-47 slice 2: the host's registry of nested-scroll
 * connections, which a parent's modifier and a bar in a later slot must both reach). Two roots never share one.
 */
public class RootObjects {
  private val objects = HashMap<Any, Any>()

  /**
   * The composition locals around the root, for a widget further in that must read one as it is out here (the content colour a guest read
   * outside its Buttons, docs/COMPOSE_GENERATOR_DESIGN.md §51). A read through it is a read of that local. Null until the root is composed.
   */
  @RedwoodCodegenApi
  public var locals: CompositionLocalMap? = null
    internal set

  /** The object for [key], made by [create] on the first ask. Called in composition, on the main thread. */
  @Suppress("UNCHECKED_CAST")
  public fun <T : Any> getOrPut(key: Any, create: () -> T): T = objects.getOrPut(key, create) as T
}

/** The [RootObjects] of the root being rendered; null outside a root. */
public val LocalRootObjects: androidx.compose.runtime.ProvidableCompositionLocal<RootObjects?> = compositionLocalOf { null }

/** Gives [content] the root's [RootObjects]: the nearest root's if one is provided, else a new one (this is the root). */
@Composable
public fun ProvideRootObjects(content: @Composable () -> Unit) {
  ProvideRootObjects(guest = 0, content)
}

/** [ProvideRootObjects] of a container that shows its [guest]th guest (0: none is known): new ones for each, inside another root too. */
@OptIn(RedwoodCodegenApi::class)
@Composable
internal fun ProvideRootObjects(guest: Int, content: @Composable () -> Unit) {
  if (guest > 0 || LocalRootObjects.current == null) {
    val root = remember(guest) { RootObjects() }
    root.locals = currentComposer.currentCompositionLocalMap
    CompositionLocalProvider(LocalRootObjects provides root, content)
  } else {
    content()
  }
}
