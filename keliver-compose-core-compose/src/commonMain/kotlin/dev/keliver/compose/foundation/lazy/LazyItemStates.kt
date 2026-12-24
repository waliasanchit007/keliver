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
package dev.keliver.compose.foundation.lazy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder

/**
 * What a lazy layout's items saved (`rememberSaveable`), by item, as Compose's `LazySaveableStateHolder`: an item that scrolls out of the
 * window keeps its values and finds them when it comes back, and a guest started again from the saved state finds them too.
 *
 * What goes into the saved state is bounded as Compose's is: the items composed now, and those restored that have not been composed yet.
 * An item scrolled away before the save is left out. Unlike Compose, a save does not make the running list forget that item (a host may
 * save while the guest goes on).
 *
 * The value saved is the holder's own map, item key to what that item saved, not a registry's map around it: whatever writes the saved
 * state can then leave out one value it cannot write, and keep the rest.
 */
internal class LazyItemStates(
  private val parent: SaveableStateRegistry?,
  private var restored: Map<Any, Any?>? = null,
) {
  private var saved: (() -> Any?)? = null
  private var composed: Set<Any> = emptySet()
  private val waiting: MutableSet<Any> = HashSet(restored?.keys.orEmpty())

  lateinit var holder: SaveableStateHolder

  /** Where [holder] saves its map, and finds the restored one: a registry of one value. */
  val slot: SaveableStateRegistry = object : SaveableStateRegistry {
    override fun consumeRestored(key: String): Any? = restored?.toMutableMap().also { restored = null }

    override fun registerProvider(key: String, valueProvider: () -> Any?): SaveableStateRegistry.Entry {
      saved = valueProvider
      return object : SaveableStateRegistry.Entry {
        override fun unregister() {
          if (saved === valueProvider) saved = null
        }
      }
    }

    override fun canBeSaved(value: Any): Boolean = parent?.canBeSaved(value) ?: true

    override fun performSave(): Map<String, List<Any?>> = emptyMap()
  }

  /** The keys of the items in the window now. */
  fun onComposed(keys: Set<Any>) {
    composed = keys
    waiting.removeAll(keys)
  }

  fun save(): Any? = (saved?.invoke() as Map<*, *>?)
    ?.filterKeys { it in composed || it in waiting }
    ?.ifEmpty { null }
}

@Composable
internal fun rememberLazyItemStates(): LazyItemStates {
  val parent = LocalSaveableStateRegistry.current
  val saver = remember(parent) {
    Saver<LazyItemStates, Any>(
      save = { it.save() },
      restore = {
        @Suppress("UNCHECKED_CAST")
        LazyItemStates(parent, it as Map<Any, Any?>)
      },
    )
  }
  val states = rememberSaveable(parent, saver = saver) { LazyItemStates(parent) }
  CompositionLocalProvider(LocalSaveableStateRegistry provides states.slot) {
    states.holder = rememberSaveableStateHolder()
  }
  return states
}
