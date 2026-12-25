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
package dev.keliver.compose

import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher

/**
 * An [OnBackPressedDispatcher] that wants to know when something in its content takes back by itself, on the host: an open drawer's sheet,
 * an expanded search bar, and the [BackHandler]s inside them. Those are not callbacks of this dispatcher (the host asks them first). Navigation
 * whose host goes back on its own (keliver-nav's retained stack) provides one for each screen, and says "the host may go back from here"
 * only while nothing in the screen takes back.
 *
 * An app that provides a dispatcher of its own between the two (`LocalOnBackPressedDispatcher`) must implement this interface too and pass
 * [addOwnBack] on to the one around it. Otherwise the navigation never hears of the content, keeps saying that the host may go back, and
 * the host leaves the screen while, say, its drawer is open.
 */
@ExperimentalKeliverBackApi
public interface KeliverOwnBackDispatcher : OnBackPressedDispatcher {
  /**
   * [callback] is enabled while such content would take a back press. It is never added to the platform's dispatcher; it is called only for a
   * press the host took as its own before it heard of the content.
   */
  public fun addOwnBack(callback: OnBackPressedCallback): Cancellable
}
