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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import dev.keliver.compose.foundation.LocalContentVisit

/**
 * What a lazy layout's items saved (`rememberSaveable`), by item, as Compose's `LazySaveableStateHolder`: an item that scrolls out of the
 * window keeps its values and finds them when it comes back, and a guest started again from the saved state finds them too.
 *
 * A save keeps what Compose's keeps: the items composed now, and those restored that have not been composed yet. The state of every other
 * item, scrolled away or gone from the data, is dropped by the save, from the running list too.
 *
 * Unlike Compose's, the items' registries are the list's own: Compose makes a value's key from the whole path of calls to it, and a list
 * that keliver-nav saved in one place (a screen's prepared composition) and restores in another (inline) must find its items' values under
 * the keys of the old place ([keysFromPlace]). keliver-nav does it for the values of the screen itself, and does not see into a list's.
 *
 * The value saved is a map, item key to what that item saved, not a registry's map around it: whatever writes the saved state can then
 * leave out one value it cannot write, and keep the rest.
 */
internal class LazyItemStates(restored: Map<Any, Map<String, List<Any?>>> = emptyMap()) {
  /** The registry the list saves in, which says what can be saved. Another one when the list moves (`movableContentOf`). */
  var parent: SaveableStateRegistry? = null

  /** The items composed now. */
  private val composed = LinkedHashMap<Any, SaveableStateRegistry>()

  /** What the items saved that were composed since the last save, and are not now. */
  private val away = HashMap<Any, Map<String, List<Any?>>>()

  /** What the items saved that no one has composed since the list was restored. */
  private val waiting = LinkedHashMap(restored)

  /** Where the list was when its state was saved: the newest first, then the places of values no item has asked for since. */
  private val oldPlaces: List<String> = waiting.remove(PLACES_KEY)?.get(PLACES_KEY).orEmpty().filterIsInstance<String>()

  /** Where the list is. Set where the list is composed, before any item. */
  var place = ListPlace()

  /** The item [key]'s [content], with what it saved. */
  @Composable
  fun Item(key: Any, content: @Composable () -> Unit) {
    val registry = remember(this, key) { registry(away[key] ?: waiting[key]) }
    CompositionLocalProvider(LocalSaveableStateRegistry provides registry, content)
    // After the content, so that it is disposed first, while the content's values are still registered.
    DisposableEffect(this, key) {
      away.remove(key)
      waiting.remove(key)
      composed[key] = registry
      onDispose {
        if (composed[key] === registry) {
          composed.remove(key)
          val saved = registry.performSave()
          if (saved.isNotEmpty()) away[key] = saved
        }
      }
    }
  }

  private fun registry(restored: Map<String, List<Any?>>?): SaveableStateRegistry {
    val own = SaveableStateRegistry(restored) { parent?.canBeSaved(it) ?: true }
    val now = place.key
    return if (restored == null || now == null || oldPlaces.all { it == now }) own else MovedRegistry(own, now, oldPlaces)
  }

  fun save(): Any? {
    away.clear()
    val saved = LinkedHashMap(waiting)
    for ((key, registry) in composed) {
      val values = registry.performSave()
      if (values.isNotEmpty()) saved[key] = values
    }
    if (saved.isEmpty()) return null
    place.key?.let { saved[PLACES_KEY] = mapOf(PLACES_KEY to ArrayList((listOf(it) + oldPlaces).distinct().take(MAX_PLACES))) }
    return saved
  }

  companion object {
    /** No item's: a key is a [wireKey] or an index. */
    private const val PLACES_KEY = "keliver.places"
    private const val MAX_PLACES = 4

    @Suppress("UNCHECKED_CAST")
    val Saver: Saver<LazyItemStates, Any> = Saver(
      save = { it.save() },
      restore = { LazyItemStates(it as Map<Any, Map<String, List<Any?>>>) },
    )
  }
}

/** Where a list is, whichever [LazyItemStates] it has: learned once, when the list is first composed. */
internal class ListPlace {
  /** The key Compose gives a call there. It stays the same when the list moves: Compose keys movable content by itself. */
  var key: String? = null
    private set

  /** Learns [key]; saves nothing. */
  val probe: SaveableStateRegistry = object : SaveableStateRegistry {
    override fun consumeRestored(key: String): Any? {
      this@ListPlace.key = key
      return null
    }

    override fun registerProvider(key: String, valueProvider: () -> Any?) = object : SaveableStateRegistry.Entry {
      override fun unregister() = Unit
    }

    override fun canBeSaved(value: Any): Boolean = true

    override fun performSave(): Map<String, List<Any?>> = emptyMap()
  }
}

/** [own], an item's registry, in a list that is at [now] and whose items may have saved at one of [oldPlaces]. */
private class MovedRegistry(
  private val own: SaveableStateRegistry,
  private val now: String,
  private val oldPlaces: List<String>,
) : SaveableStateRegistry by own {
  override fun consumeRestored(key: String): Any? =
    own.consumeRestored(key) ?: oldPlaces.firstNotNullOfOrNull { old -> keysFromPlace(key, now, old).firstNotNullOfOrNull(own::consumeRestored) }
}

/**
 * The keys that [key], made below [now], can have had below [old]; none for a key of the app's own, which is the same everywhere.
 *
 * Compose makes a key from the path of calls to it, by rotating and xor-ing: for two paths that differ only above a common call, the keys
 * of everything below it differ by one number, rotated (by the depth). keliver-nav's function of this name does the same for a screen.
 */
internal fun keysFromPlace(key: String, now: String, old: String): Sequence<String> {
  if (now == old) return emptySequence()
  val k = key.toLongOrNull(KEY_RADIX) ?: return emptySequence()
  val moved = (now.toLongOrNull(KEY_RADIX) ?: return emptySequence()) xor (old.toLongOrNull(KEY_RADIX) ?: return emptySequence())
  return sequence {
    for (n in 0 until Long.SIZE_BITS) yield((k xor moved.rotateLeft(n)).toString(KEY_RADIX))
    // Where Compose hashes in 32 bits.
    if (k.isInt() && moved.isInt()) {
      for (n in 0 until Int.SIZE_BITS) yield((k.toInt() xor moved.toInt().rotateLeft(n)).toString(KEY_RADIX))
    }
  }
}

private fun Long.isInt(): Boolean = this in Int.MIN_VALUE..Int.MAX_VALUE

/** `rememberSaveable`'s. */
private const val KEY_RADIX = 36

@Composable
internal fun rememberLazyItemStates(): LazyItemStates {
  val parent = LocalSaveableStateRegistry.current
  val place = remember { ListPlace() }
  // One screen of a kind shows item after item, with a list state for each visit (LocalContentVisit): so are the rows' values. The row
  // of the last visit's item, scrolled away, is no row of this one's, whatever its key.
  // Not keyed by the registry: a list moved to another one keeps its items' state, and rememberSaveable registers it there.
  val states = rememberSaveable(LocalContentVisit.current, saver = LazyItemStates.Saver) { LazyItemStates() }
  states.parent = parent
  states.place = place
  CompositionLocalProvider(LocalSaveableStateRegistry provides place.probe) {
    rememberSaveable { mutableIntStateOf(0) }
  }
  return states
}
