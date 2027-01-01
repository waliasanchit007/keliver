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
@file:OptIn(RedwoodCodegenApi::class, KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalMap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import dev.keliver.RedwoodCodegenApi
import dev.keliver.calls.composeui.OuterContentColor
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.wireName
import dev.keliver.widget.compose.LocalRootObjects
import dev.keliver.widget.compose.RootObjects

/**
 * The host's side of the guest's places (docs/COMPOSE_GENERATOR_DESIGN.md §51, "Places"): one slot of a library widget, or one theme scope
 * of the guest's. `LocalContentColor.current` read outside a Button and used inside it crosses with `"up": 1`, and what it means is the
 * content colour ONE PLACE FURTHER OUT, which this place's [parent] has kept. The guest puts a place around the same slots
 * (`placeSlot`), so both count alike; the outermost is the root of the guest's screen.
 *
 * It costs a screen that never does this one object and one provider per slot. Nothing is a state: [locals] is the map Compose has for that
 * place, and a read through it is a read of the local there, so a widget that uses an outer colour is composed again when that one changes.
 */
internal class HostPlace(private val parent: HostPlace?, private val root: RootObjects?) : OuterContentColor {
  /** The locals in this place, set each time it is composed; the root's are kept by the root itself. */
  var locals: CompositionLocalMap? = null
    get() = if (parent == null) root?.locals else field

  /** The theme of a guest's `MaterialTheme(…)`; null for a place that has the theme of the one around it. */
  var theme: HostTheme? = null

  /** The place [up] further out: 0 this one; null when there is none, or for -1 (the guest read the value somewhere else). */
  fun out(up: Int): HostPlace? {
    if (up < 0) return null
    var place: HostPlace? = this
    // [up] is a bundle's number, and a drawing asks for each frame: it never costs more than the places there are.
    var left = up
    while (left > 0 && place != null) {
      place = place.parent
      left--
    }
    return place
  }

  /** The nearest guest theme from here outwards; null when there is none (the host's own theme). */
  fun nearestTheme(): HostTheme? = theme ?: parent?.nearestTheme()

  override fun contentColor(up: Int): Color? = out(up)?.locals?.get(LocalContentColor)
}

/** Null at the root of the guest's screen (and in what the host draws itself). Static: a place never becomes another. */
internal val LocalHostPlace = staticCompositionLocalOf<HostPlace?> { null }

/** The place of a slot that is composed here. */
@Composable
internal fun rememberHostPlace(): HostPlace {
  val outer = LocalHostPlace.current
  val root = LocalRootObjects.current
  return remember(outer, root) { HostPlace(outer ?: HostPlace(null, root), root) }
}

internal const val PLACE_UNKNOWN =
  "was read in a place that is not around the widget it is given to (kept in an object and used on another screen, or moved): the one " +
    "where the widget is, is used (docs/COMPOSE_GENERATOR_DESIGN.md §51, \"Places\")"

/** `LocalContentColor.current` as it is [up] places further out than here. */
@Composable
@ReadOnlyComposable
internal fun contentColorAt(up: Int): Color {
  if (up == 0) return LocalContentColor.current
  return LocalHostPlace.current?.contentColor(up)
    ?: LocalContentColor.current.also { reportMismatchOnce("a LocalContentColor.current $PLACE_UNKNOWN") }
}

/** `LocalTextStyle.current` as it is [up] places further out than here. */
@Composable
@ReadOnlyComposable
internal fun textStyleAt(up: Int): TextStyle {
  if (up == 0) return LocalTextStyle.current
  return LocalHostPlace.current?.out(up)?.locals?.get(LocalTextStyle)
    ?: LocalTextStyle.current.also { reportMismatchOnce("a LocalTextStyle.current $PLACE_UNKNOWN") }
}

/** What [atPlace] keeps of the value it made. */
private class MadeAtPlace {
  var value: Any? = null

  /** The composition that made it included the caller's (which then reads [value] itself). */
  var withCaller = false

  /** Read by the caller: the value was made again by itself (a colour out there changed) and is another one. */
  var changes by mutableIntStateOf(0)
}

/**
 * What [make] answers [up] places further out: a `*Defaults` value (`val c = ButtonDefaults.buttonColors()`) read outside a theme scope or a
 * slot and given to a widget inside it. Compose's own factories read the theme and the content colour from where they are called, so [make]
 * is called under those of that place. Generated code and the converters only.
 */
@RedwoodCodegenApi
@Composable
public fun <T> atPlace(up: Int, what: String, make: @Composable () -> T): T = atPlace(up, what, null, make)

/** [atPlace] of [what] with a [name] the wire gave, which is only looked at ([wireName]) when there is something to report. */
@Composable
internal fun <T> atPlace(up: Int, what: String, name: String?, make: @Composable () -> T): T {
  val place = LocalHostPlace.current?.out(up)
  val locals = place?.locals
  if (locals == null) {
    reportMismatchOnce("$what${if (name == null) "" else " " + wireName(name)} $PLACE_UNKNOWN")
    return make()
  }
  val made = remember { MadeAtPlace() }
  made.changes
  made.withCaller = true
  // Outside every guest scope the theme here is the host's, and so is that place's.
  InTheme(place.nearestTheme() ?: LocalHostTheme.current) {
    CompositionLocalProvider(
      LocalContentColor provides locals[LocalContentColor],
      LocalTextStyle provides locals[LocalTextStyle],
      LocalHostPlace provides place,
    ) {
      val value = make()
      if (value != made.value) {
        made.value = value
        if (!made.withCaller) made.changes++
      }
    }
  }
  made.withCaller = false
  @Suppress("UNCHECKED_CAST")
  return made.value as T
}

@Composable
private fun InTheme(theme: HostTheme?, content: @Composable () -> Unit) {
  if (theme == null || (theme.colorScheme === MaterialTheme.colorScheme && theme.typography === MaterialTheme.typography && theme.shapes === MaterialTheme.shapes)) {
    content()
  } else {
    MaterialTheme(colorScheme = theme.colorScheme, shapes = theme.shapes, typography = theme.typography, content = content)
  }
}
