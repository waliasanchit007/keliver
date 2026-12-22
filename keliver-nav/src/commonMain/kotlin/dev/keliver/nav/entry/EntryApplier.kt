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
package dev.keliver.nav.entry

import androidx.compose.runtime.Applier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.RedwoodApplier
import dev.keliver.widget.Widget

/**
 * The main composition's Redwood applier, offset to one entry of the container: the entry composition's
 * root is that entry's node. "One Redwood applier fed by several recomposers" (SHOW_BEFORE_COMPUTE 3.7),
 * literally: every operation goes to the main composition's applier (and so to one guest protocol
 * adapter, in the order the compositions apply), after [onBeginChanges] moves it down to the entry and
 * until [onEndChanges] moves it back up. [clear] (the entry composition disposed) does NOT reach the
 * main applier, which it would close: an entry's composition is disposed with the entry, whose removal
 * from the container removes its subtree on both sides.
 *
 * [main] need not be a [RedwoodApplier] (a test's applier is not); the Redwood members are used only by
 * Redwood nodes, which need one.
 */
@OptIn(RedwoodCodegenApi::class)
internal class EntryApplier(
  private val main: Applier<Any?>,
  private val entry: Any,
) : Applier<Any?> by main,
  RedwoodApplier<Any> {
  @Suppress("UNCHECKED_CAST")
  private val redwood: RedwoodApplier<Any> get() = main as RedwoodApplier<Any>

  override val widgetSystem get() = redwood.widgetSystem

  override fun recordChanged(widget: Widget<Any>) = redwood.recordChanged(widget)

  override fun onBeginChanges() {
    main.onBeginChanges()
    main.down(entry)
  }

  override fun onEndChanges() {
    main.up()
    main.onEndChanges()
  }

  override fun clear() {
  }
}
