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
package dev.keliver.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.reflect.KType
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializerOrNull

/*
 * What a back stack saves (`rememberSaveable`'s life: a rotation and a process death on Android), and where its screens' own state goes:
 * the controller saves its entries' ids and routes, and KeliverNavHost's SaveableStateHolder saves each entry's state under its id.
 */

/** Array polymorphism: a sealed route may have a property called `type`, which the default form's discriminator would clash with. */
private val RouteJson = Json {
  useArrayPolymorphism = true
  allowStructuredMapKeys = true
  allowSpecialFloatingPointValues = true
}

@PublishedApi
@Suppress("UNCHECKED_CAST")
internal fun <R : Any> routeSerializerOrNull(type: KType): KSerializer<R>? = serializerOrNull(type) as KSerializer<R>?

/**
 * [KeliverNavController] in the platform's saved state. [routes] is asked at a save and at a restore only (finding a sealed type's
 * serializer costs a start time it does not need to). [report] is told, for a developer, when a stack could not be saved.
 */
@PublishedApi
@Composable
internal fun <R : Any> rememberSavedKeliverNavController(
  start: R,
  routes: () -> KSerializer<R>?,
  report: ((String) -> Unit)? = { println("keliver-nav: $it") },
): KeliverNavController<R> = rememberSaveable(saver = remember { navControllerSaver(start, routes, report) }) { KeliverNavController(start) }

/**
 * The next id, then an id and a route for each entry, bottom first. A stack that cannot be saved saves its next id alone: the restored
 * stack is the start route, and no new entry gets the id, and so the saved state, of an entry of the old one.
 */
internal fun <R : Any> navControllerSaver(
  start: R,
  routes: () -> KSerializer<R>?,
  report: ((String) -> Unit)?,
): Saver<KeliverNavController<R>, Any> = Saver(
  save = { controller ->
    val saved = arrayListOf<Any?>(controller.nextIdToSave)
    try {
      val serializer = checkNotNull(routes())
      saved.addAll(controller.entries.flatMap { listOf<Any?>(it.id, RouteJson.encodeToString(serializer, it.route)) })
    } catch (_: Exception) { // Also what a serializer of the app's own throws: a save must not end the app.
      // A stack at its start has nothing to lose. The message names a class, never a route's value.
      if (controller.entries.size > 1 || controller.entries.last().id != 0L) {
        report?.invoke(
          "the back stack is not saved, so after a rotation it is at its start: the route type of ${controller.current::class.simpleName} needs " +
            "@Serializable, on the sealed type and on every route",
        )
      }
    }
    saved
  },
  restore = { value ->
    val saved = value as List<*>
    val nextId = saved[0] as Long
    val entries = try {
      val serializer = if (saved.size > 1) routes() else null
      if (serializer == null) {
        emptyList()
      } else {
        saved.drop(1).chunked(2) { (id, route) -> NavEntry(id as Long, RouteJson.decodeFromString(serializer, route as String)) }
      }
    } catch (_: Exception) {
      emptyList()
    }
    KeliverNavController(nextId, entries.ifEmpty { listOf(NavEntry(0L, start)) })
  },
)

/**
 * A kind's screen ([content] for [route]), as BOTH ways of showing it compose it: the kind's own composition (prepared, then bound) and
 * inline (`Destination`). The state a screen saves has the key of its place in the composition, which differs between the two, and a screen
 * saved in the one comes back in the other: nothing is prepared after a process death. So the keys go through [PlacedStateRegistry].
 */
@Composable
internal fun <A> KindScreen(route: A?, content: @Composable (A?) -> Unit) {
  // A kind's screen in a back stack within another kind's: its own place says how it moved, the outer screen's move included.
  val registry = LocalSaveableStateRegistry.current.let { if (it is MovedStateRegistry) it.registry else it }
  val holderLosses = LocalHolderLosses.current
  val placed = remember(registry) { registry?.let { PlacedStateRegistry(it, holderLosses) } }
  val moved = placed?.moved ?: NotMoved
  if (placed != null) {
    // The place, in the form of a key: what Compose itself would save this call's state under.
    CompositionLocalProvider(LocalSaveableStateRegistry provides placed.placeProbe) {
      rememberSaveable { mutableIntStateOf(0) }
    }
    DisposableEffect(placed) {
      val places = placed.register()
      onDispose { places.unregister() }
    }
  }
  CompositionLocalProvider(LocalSaveableStateRegistry provides placed, LocalMovedSavedState provides moved) {
    content(route)
  }
}

private val NotMoved: (SaveableStateRegistry) -> SaveableStateRegistry = { it }

/** How a registry within a prepared kind's screen finds what it saved at the screen's other place ([KindScreen] provides it). */
private val LocalMovedSavedState: ProvidableCompositionLocal<(SaveableStateRegistry) -> SaveableStateRegistry> =
  staticCompositionLocalOf { NotMoved }

/** The [content] of an entry of [rememberEntryStateHolder]'s, which finds what it saved wherever its screen is composed. */
@Composable
internal fun NestedSavedState(content: @Composable () -> Unit) {
  val registry = LocalSaveableStateRegistry.current
  val moved = LocalMovedSavedState.current
  // Always composed, moved or not: the keys of what is below depend on it.
  CompositionLocalProvider(
    LocalSaveableStateRegistry provides remember(registry, moved) { registry?.let(moved) },
    content = content,
  )
}

/** The holder of a back stack's entries, each in a [NestedSavedState]: what it saved is found, so [HolderLosses] has nothing to say. */
@Composable
internal fun rememberEntryStateHolder(): SaveableStateHolder {
  val registry = LocalSaveableStateRegistry.current
  var holder: SaveableStateHolder? = null
  CompositionLocalProvider(LocalSaveableStateRegistry provides remember(registry) { registry?.let { EntryHolderRegistry(it) } }) {
    holder = rememberSaveableStateHolder()
  }
  return holder!!
}

private class EntryHolderRegistry(private val registry: SaveableStateRegistry) : SaveableStateRegistry by registry {
  override fun consumeRestored(key: String): Any? =
    if (registry is MovableStateRegistry) registry.find(key, entryHolder = true) else registry.consumeRestored(key)
}

/** A registry whose screen is not always at one place in the composition. */
internal interface MovableStateRegistry {
  /** `consumeRestored`. [entryHolder]: for the holder of a back stack's entries ([rememberEntryStateHolder]). */
  fun find(key: String, entryHolder: Boolean): Any?
}

/** A registry within a screen (a nested back stack's entry) that moved with the screen, as [placed] knows. */
private class MovedStateRegistry(
  val registry: SaveableStateRegistry,
  private val placed: PlacedStateRegistry,
) : SaveableStateRegistry by registry,
  MovableStateRegistry {
  override fun find(key: String, entryHolder: Boolean): Any? = placed.findIn(registry, key, entryHolder)

  override fun consumeRestored(key: String): Any? = find(key, entryHolder = false)
}

/**
 * Says once per guest that an app's own `rememberSaveableStateHolder` in a prepared kind's screen lost what is in it. The holder itself is
 * found, but the values in it lie in registries Compose makes, under the keys of the screen's other place, and nothing lets them be found.
 */
internal class HolderLosses(private val report: (String) -> Unit) {
  private var told = false

  fun lost() {
    if (told) return
    told = true
    report(
      "what the rememberSaveableStateHolder of a prepared screen (KeliverNavPrepare) held is lost after a rotation or a process death; the " +
        "screen's other rememberSaveable values came back. Keep it in the screen's own rememberSaveable, or do not prepare this screen",
    )
  }
}

private val guestHolderLosses = HolderLosses { println("keliver-nav: $it") }

/** The guest's [HolderLosses]; a test provides its own. */
internal val LocalHolderLosses: ProvidableCompositionLocal<HolderLosses> = staticCompositionLocalOf { guestHolderLosses }

/**
 * [entry]'s registry (one back stack entry's), for a screen whose place in the composition is not always the same.
 *
 * Compose makes a key from the path of calls to it, by rotating and xor-ing: for two paths that differ only above a common call, the keys
 * of everything below it differ by one number, rotated (`k1 xor k2 = rotate(p1 xor p2, n)`, with n by the depth). So with the place where
 * the screen was saved and the place where it is now, the old key of every value is one of 64 candidates.
 */
internal class PlacedStateRegistry(
  private val entry: SaveableStateRegistry,
  private val holderLosses: HolderLosses,
) : SaveableStateRegistry by entry,
  MovableStateRegistry {
  private var place: String? = null

  /** Where this entry's screen was when its state was saved: the newest first, then the places of values no screen has asked for since. */
  private val oldPlaces: List<String> = (entry.consumeRestored(PLACES_KEY) as? List<*>).orEmpty().filterIsInstance<String>()

  fun register(): SaveableStateRegistry.Entry =
    entry.registerProvider(PLACES_KEY) { place?.let { ArrayList((listOf(it) + oldPlaces).distinct().take(MAX_PLACES)) } }

  /** Learns the key Compose gives a call at the screen's place; saves nothing. */
  val placeProbe: SaveableStateRegistry = object : SaveableStateRegistry {
    override fun consumeRestored(key: String): Any? {
      place = key
      return null
    }

    override fun registerProvider(key: String, valueProvider: () -> Any?) = object : SaveableStateRegistry.Entry {
      override fun unregister() = Unit
    }

    override fun canBeSaved(value: Any): Boolean = true

    override fun performSave(): Map<String, List<Any?>> = emptyMap()
  }

  /** For the registries within the screen: their keys moved with it. */
  val moved: (SaveableStateRegistry) -> SaveableStateRegistry =
    if (oldPlaces.isEmpty()) NotMoved else { registry -> MovedStateRegistry(registry, this) }

  override fun consumeRestored(key: String): Any? = find(key, entryHolder = false)

  override fun find(key: String, entryHolder: Boolean): Any? = findIn(entry, key, entryHolder)

  /** What was saved in [registry]: this one's, or one within the screen. */
  fun findIn(registry: SaveableStateRegistry, key: String, entryHolder: Boolean): Any? {
    registry.consumeRestored(key)?.let { return it }
    val now = place ?: return null
    for (old in oldPlaces) {
      for (candidate in keysFromPlace(key, now, old)) {
        val found = registry.consumeRestored(candidate) ?: continue
        if (!entryHolder && isStateHolder(found)) holderLosses.lost()
        return found
      }
    }
    return null
  }

  private companion object {
    const val PLACES_KEY = "keliver.places"
    const val MAX_PLACES = 4

    /**
     * Whether [saved] is what Compose's `SaveableStateHolder` saves: for each thing it holds, the values below it under keys made from their
     * place. A lazy list saves the same form with its place beside it, and finds its rows' values by that.
     */
    fun isStateHolder(saved: Any): Boolean = saved is Map<*, *> &&
      saved.keys.none { it == PLACES_KEY } &&
      saved.values.any { held -> held is Map<*, *> && held.any { (key, values) -> (key as? String)?.toLongOrNull(KEY_RADIX) != null && values is List<*> } }
  }
}

/** The keys that [key], made below [now], can have had below [old]. None for a key of the app's own, which is the same everywhere. */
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

/** The state of a prepared kind's entry: saved only while a route is bound to it. A shell that nobody has opened has nothing to save. */
internal class BoundStateRegistry(private val entry: SaveableStateRegistry, private val bound: () -> Boolean) : SaveableStateRegistry by entry {
  override fun registerProvider(key: String, valueProvider: () -> Any?): SaveableStateRegistry.Entry =
    entry.registerProvider(key) { if (bound()) valueProvider() else null }
}
