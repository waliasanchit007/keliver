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

package dev.keliver.compose.internal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import dev.keliver.compose.ui.text.AnnotatedString
import dev.keliver.compose.ui.text.LinkAnnotation
import dev.keliver.compose.wire.AnnotatedStringWire
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.Place
import dev.keliver.compose.wire.currentPlace

/**
 * MS4-49 (docs/COMPOSE_GENERATOR_DESIGN.md §38): an `AnnotatedString` bound to its widget. The generated stub sends
 * [wire] (the text, its annotations and a link's id where the guest gave a listener) and takes the host's event
 * ([onEvent], the id of the link the user tapped), which runs that link's listener in the guest. The table of ids is the
 * one of the LAST composition (the wire the host holds), so an id never names a link of a string the guest has since
 * replaced: the host's next frame carries the new wire.
 */
@Stable
public class AnnotatedStringBinding internal constructor() {
  private var links: List<LinkAnnotation> = emptyList()

  public var wire: AnnotatedStringWire = AnnotatedStringWire.of("", emptyList())
    private set

  internal fun update(text: AnnotatedString, place: Place) {
    val table = mutableListOf<LinkAnnotation>()
    wire = text.toWire(table, place)
    links = table
  }

  /** The host's text was tapped on link [id]: its listener runs (a link without one has no id, so none is sent). */
  public fun onEvent(id: Int) {
    val link = links.getOrNull(id) ?: return
    link.linkInteractionListener?.onClick(link)
  }
}

/** The binding of a `Text(AnnotatedString)` (the generated stubs call this). */
@Composable
public fun rememberAnnotatedStringBinding(text: AnnotatedString): AnnotatedStringBinding {
  val place = currentPlace()
  return remember { AnnotatedStringBinding() }.also { it.update(text, place) }
}
