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
package dev.keliver.compose.internal

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.Modifier

/**
 * A lambda modifier (`Modifier.clickable { … }`) before it reaches the protocol: the lambda stays
 * in the guest, and [factory] builds the wire element from the handle the widget assigns
 * (docs/COMPOSE_GENERATOR_DESIGN.md §8). Never sent: [splitModifierEvents] replaces it.
 */
public class ModifierEventElement(
  public val lambda: () -> Unit,
  public val factory: (handle: Int) -> Modifier.Element,
) : Modifier.UnscopedElement {
  // Equal to any other event element: what goes on the wire is the factory's element, and the
  // lambda may change on every recomposition without resending the chain.
  override fun equals(other: Any?): Boolean = other is ModifierEventElement
  override fun hashCode(): Int = 1
}

/**
 * A lambda modifier with two lambdas (the press signal's press and cancel): as
 * [ModifierEventElement], with [factory] given both handles.
 */
public class ModifierEventPairElement(
  public val first: () -> Unit,
  public val second: () -> Unit,
  public val factory: (first: Int, second: Int) -> Modifier.Element,
) : Modifier.UnscopedElement {
  override fun equals(other: Any?): Boolean = other is ModifierEventPairElement
  override fun hashCode(): Int = 2
}

/** One recording of a guest block: the wire's JSON text, and whether the block read `size` while it ran. */
public class BlockRecording(public val json: String, public val readSize: Boolean)

/**
 * A guest block recorded for the host (MS4-22, G3): `Modifier.drawBehind {}` and its kin. [json] is the
 * block recorded at the size the host last reported, as the wire's JSON text, or "" while there is none
 * (for a block that waits for the real size: [recordAtZero] false). Reading [json] is what subscribes
 * to the state the block reads, so the reader is the widget stub that sends the modifier: a state change
 * recomposes that stub alone, not the screen that wrote the modifier. [derivedStateOf] keeps a
 * recording identical to the last from being sent again.
 */
public class RecordedBlock(
  private var record: (widthPx: Float, heightPx: Float) -> BlockRecording,
  private val recordAtZero: Boolean,
) {
  private var version by mutableIntStateOf(0)
  private var width by mutableIntStateOf(0)
  private var height by mutableIntStateOf(0)
  private val recorded = derivedStateOf {
    version // a new block from the caller's recomposition
    if (!recordAtZero && (width <= 0 || height <= 0)) {
      // No size yet (M6): record at zero. A block that never read `size` does not depend on it, so that
      // recording is sent at once; one that did waits for the host's report, so it never draws at a wrong size.
      val first = record(0f, 0f)
      if (first.readSize) "" else first.json
    } else {
      record(width.toFloat(), height.toFloat()).json
    }
  }

  /** The recording, read by the stub that sends it. */
  public val json: String get() = recorded.value

  /** The caller recomposed with [record] (not read in composition: only the stub's read subscribes). */
  public fun update(record: (widthPx: Float, heightPx: Float) -> BlockRecording) {
    if (this.record !== record) {
      this.record = record
      version++
    }
  }

  /** The host's report: the laid-out size in pixels. */
  public fun onSize(widthPx: Int, heightPx: Int) {
    width = widthPx
    height = heightPx
  }
}

/** The block, made once per call site and kept up to date by the caller's recomposition. */
@androidx.compose.runtime.Composable
public fun rememberRecordedBlock(recordAtZero: Boolean, record: (widthPx: Float, heightPx: Float) -> BlockRecording): RecordedBlock {
  val block = remember { RecordedBlock(record, recordAtZero) }
  block.update(record)
  return block
}

/**
 * A recorded draw modifier before it reaches the protocol: [block] supplies the JSON and takes the
 * host's size reports; [factory] builds the wire element from the JSON and the handle the widget
 * assigns for the size event. Never sent: [splitModifierEvents] replaces it. Equal when it is the same
 * block: a changed recording is the stub's own read, not a new chain.
 */
public class ModifierRecordedElement(
  public val block: RecordedBlock,
  public val factory: (json: String, handle: Int) -> Modifier.Element,
) : Modifier.UnscopedElement {
  override fun equals(other: Any?): Boolean = other is ModifierRecordedElement && other.block === block
  override fun hashCode(): Int = block.hashCode()
}

/**
 * MS4-46 (K11): a lambda modifier whose event carries a host value (`Modifier.onSizeChanged { size -> … }`):
 * as [ModifierEventElement], but the host sends the value first, as payload words on the same channel (as
 * the size report of a [ModifierRecordedElement]), and [lambda] takes every word that arrived before the
 * handle. It decodes them (`HostWords`) and calls the guest's lambda.
 */
public class ModifierWordsEventElement(
  public val lambda: (words: IntArray) -> Unit,
  public val factory: (handle: Int) -> Modifier.Element,
) : Modifier.UnscopedElement {
  override fun equals(other: Any?): Boolean = other is ModifierWordsEventElement
  override fun hashCode(): Int = 3
}

/** A widget's chain without lambdas, and the event sink that calls them by handle. */
public class SplitModifier(public val modifier: Modifier, public val events: ((Int) -> Unit)?)

/**
 * The host's size report arrives as three events in a row (the sink takes one Int each): two payload
 * words, `-1 - width` and `-1 - height` (a negative value is never a handle), then the size element's
 * handle, which takes the two words. A [ModifierWordsEventElement]'s value arrives the same way, with as
 * many words as its type needs. The host sends a value's words and its handle in one burst from the UI
 * thread, so no guest frame (and no new split) comes between them.
 */
public fun splitModifierEvents(modifier: Modifier): SplitModifier {
  var hasEvents = false
  modifier.forEach {
    if (it is ModifierEventElement || it is ModifierEventPairElement || it is ModifierRecordedElement || it is ModifierWordsEventElement) hasEvents = true
  }
  if (!hasEvents) return SplitModifier(modifier, null)
  val lambdas = ArrayList<() -> Unit>()
  val payload = ArrayList<Int>(2)
  var out: Modifier = Modifier
  modifier.forEach { e ->
    out = out then when (e) {
      is ModifierEventElement -> {
        lambdas += e.lambda
        e.factory(lambdas.size - 1)
      }
      is ModifierEventPairElement -> {
        lambdas += e.first
        lambdas += e.second
        e.factory(lambdas.size - 2, lambdas.size - 1)
      }
      is ModifierRecordedElement -> {
        lambdas += {
          if (payload.size >= 2) {
            val height = payload.removeAt(payload.size - 1)
            val width = payload.removeAt(payload.size - 1)
            e.block.onSize(width, height)
          }
          payload.clear()
        }
        e.factory(e.block.json, lambdas.size - 1)
      }
      is ModifierWordsEventElement -> {
        lambdas += {
          val words = payload.toIntArray()
          payload.clear()
          e.lambda(words)
        }
        e.factory(lambdas.size - 1)
      }
      else -> e
    }
  }
  return SplitModifier(out) { handle ->
    if (handle < 0) payload += -1 - handle else lambdas.getOrNull(handle)?.invoke()
  }
}

/** Compose's `model: Any?` on the wire: a URL. Other models are Gate B. */
public fun imageModel(model: Any?): String? = when (model) {
  null -> null
  is String -> model
  else -> model.toString()
}
