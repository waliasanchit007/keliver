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
@file:OptIn(InternalComposeApi::class, KeliverGeneratedApi::class)

package dev.keliver.compose.wire

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.InternalComposeApi
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.keliver.compose.foundation.BorderStroke
import dev.keliver.compose.foundation.Indication
import dev.keliver.compose.foundation.PlacedIndication
import dev.keliver.compose.material3.ColorScheme
import dev.keliver.compose.material3.LocalScopeTypography
import dev.keliver.compose.material3.SlotTextStyles
import dev.keliver.compose.material3.Typography
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorFilter
import dev.keliver.compose.ui.graphics.Shape
import dev.keliver.compose.ui.graphics.ShapeReference
import dev.keliver.compose.ui.graphics.painter.Painter
import dev.keliver.compose.ui.text.TextStyle
import kotlinx.serialization.json.JsonElement

/**
 * Where in the screen a composition is, for the values that mean something else in another place (docs/COMPOSE_GENERATOR_DESIGN.md §51,
 * "Places"): `LocalContentColor.current`, `LocalTextStyle.current` and what `*Defaults` returns are, in Compose, the values of the place
 * where they were read. A guest does not know them (the host's Button chooses its content colour), so such a value keeps the place it
 * was read in, and the widget that is given it says on the wire how many places further out that is (`"up"`; nothing when it is the
 * widget's own place, which is almost always).
 *
 * A place is one slot of a library widget (what a Button draws its content in: [placeSlot]) or one theme scope of the guest's
 * (`MaterialTheme`, `ProvideTextStyle`, `CompositionLocalProvider(LocalContentColor provides …)`). The host's renderers count the same
 * ones (`HostPlace`). The outermost is the screen itself.
 */
@KeliverGeneratedApi
public abstract class Place internal constructor(internal val parent: Place?, givesTheme: Boolean) {
  /** The place whose theme this one has: a `MaterialTheme` of the guest's, else the screen itself. No library slot changes the theme. */
  internal val themePlace: Place = if (givesTheme) this else parent?.themePlace ?: this

  /**
   * What a [Color], which is a number, keeps of its place: 0 the screen itself, else 1 to 65535, given at the first colour read. They
   * start again after 65535 places in which a colour was read; [upToSerial] finds the nearest.
   */
  internal val serial: Int
    get() {
      if (number < 0) {
        last = if (last == MAX_SERIAL) 1 else last + 1
        number = last
      }
      return number
    }

  private var number = if (parent == null) 0 else -1

  /** The place that gives this one its content colour: itself, or one further out when it is a scope that provides none. */
  internal abstract val contentColorPlace: Place

  /** As [contentColorPlace], for the text style. */
  internal abstract val textStylePlace: Place

  /** What `LocalContentColor.current` answers here. */
  internal abstract val contentColor: Color

  /** What `LocalTextStyle.current` answers here; [typography] is the theme's here. */
  internal abstract fun textStyle(typography: Typography): TextStyle

  /** How many places [place] is further out than this one: 0 this one, [UNKNOWN] none of those around it. */
  internal fun upTo(place: Place): Int = up { it === place }

  internal fun upToSerial(serial: Int): Int = up { it.hasSerial(serial) }

  /** Without giving this place a serial: one no colour was read in has none. */
  internal fun hasSerial(serial: Int): Boolean = number == serial

  private inline fun up(found: (Place) -> Boolean): Int {
    var n = 0
    var p: Place? = this
    while (p != null) {
      if (found(p)) return n
      p = p.parent
      n++
    }
    return UNKNOWN
  }

  internal companion object {
    /** The wire's `"up"` for a value read in a place that is not around the widget: the host uses its current value and says so once. */
    const val UNKNOWN: Int = -1
    private const val MAX_SERIAL = 0xFFFF
    private var last = 0
  }
}

/** The screen itself: outside every slot and scope. */
internal object ScreenPlace : Place(null, givesTheme = true) {
  private val style = TextStyle.localOf(this)
  override val contentColorPlace: Place get() = this
  override val textStylePlace: Place get() = this
  override val contentColor: Color get() = Color.contentColorOf(0)
  override fun textStyle(typography: Typography): TextStyle = style
}

/** A slot of a library's widget, which may give its content a colour and a text style of its own; [slot] is `"Button.content"`. */
@PublishedApi
internal open class SlotPlace(parent: Place, private val slot: String) : Place(parent, givesTheme = false) {
  override val contentColorPlace: Place get() = this
  override val textStylePlace: Place get() = this
  override val contentColor: Color get() = Color.contentColorOf(serial)

  private var read: TextStyle? = null
  private var readOver: TextStyle? = null
  private var readIn: Typography? = null

  // Kept: what a screen reads and what [isLocalTextStyle] compares it with is then the same object, which compares at once.
  override fun textStyle(typography: Typography): TextStyle {
    // No library slot changes the theme, so the typography here is the one around it too.
    val outer = parent!!.textStyle(typography)
    read?.let { if (readOver === outer && readIn === typography) return it }
    return SlotTextStyles.reading(slot, typography, outer, this).also {
      read = it
      readOver = outer
      readIn = typography
    }
  }
}

/** What one `MaterialTheme`, `ProvideTextStyle` or `CompositionLocalProvider` call of the guest's gives its content. */
internal class ScopePlace(parent: Place, givesTheme: Boolean) : Place(parent, givesTheme) {
  // States, as the locals they stand for are dynamic in Compose: a new colour composes again what read it, not the whole scope.
  var providedColor: Color? by mutableStateOf(null)
  var providedStyle: TextStyle? by mutableStateOf(null)
  var styleMerges: Boolean by mutableStateOf(false)

  /** The theme's around this scope (which may provide another), for the style [providedStyle] is merged over. */
  var outerTypography: Typography = Typography.Host

  override val contentColorPlace: Place get() = if (providedColor != null) this else parent!!.contentColorPlace
  override val textStylePlace: Place get() = if (providedStyle != null) this else parent!!.textStylePlace

  // What was provided, which may itself be a reference from further out (`LocalContentColor provides LocalContentColor.current.copy(…)`).
  override val contentColor: Color get() = providedColor ?: parent!!.contentColor

  override fun textStyle(typography: Typography): TextStyle {
    val provided = providedStyle
    return when {
      provided == null -> parent!!.textStyle(outerTypography)
      styleMerges -> TextStyle.localMerged(parent!!.textStyle(outerTypography), provided, this)
      else -> provided
    }
  }
}

// Static: a place never changes into another, so nothing is ever composed again because of it.
@PublishedApi
internal val LocalPlace: ProvidableCompositionLocal<Place> = staticCompositionLocalOf { ScreenPlace }

/**
 * The place of the widget whose draw or layer block is being recorded. A block is not a composition, so it cannot ask [currentPlace], and
 * what it draws with (`val tint = LocalContentColor.current` further out) is turned into JSON while it runs. A guest runs on one thread.
 */
@KeliverGeneratedApi
public object RecordingPlace {
  /** Null outside a recording, and in one made outside a composition: the colour is then sent as if the widget's own place had read it. */
  public var current: Place? = null
    private set

  public fun <T> recordIn(place: Place, record: () -> T): T {
    val before = current
    current = place
    try {
      return record()
    } finally {
      current = before
    }
  }
}

/** The place of this call. */
@Composable
@ReadOnlyComposable
@KeliverGeneratedApi
public fun currentPlace(): Place = LocalPlace.current

/**
 * [currentPlace], for one that is asked only when a value needs it ([here] is the caller's `currentComposer`). Not a composable call: one
 * in a branch would give every widget a slot-table group, whichever branch it takes.
 */
@KeliverGeneratedApi
public fun placeIn(here: Composer): Place = here.consume(LocalPlace)

/**
 * What a generated stub has where Material's signature says `style: TextStyle = LocalTextStyle.current`: the style of the widget's own
 * place, whichever that is. A `Text` that names no style (nearly all of them) then looks up no place and makes no style. It never leaves
 * the stub: a screen's own `LocalTextStyle.current` is the style of the place it is read in.
 */
@Stable
@KeliverGeneratedApi
public val LocalTextStyleHere: TextStyle = TextStyle.localOf(ScreenPlace)

/** Whether this is what `LocalTextStyle.current` answers in the place of [here], the stub's own composer: the stub then sends nothing. */
@KeliverGeneratedApi
public fun TextStyle.isLocalTextStyle(here: Composer): Boolean =
  this === LocalTextStyleHere || this == placeIn(here).textStyle(here.consume(LocalScopeTypography))

/**
 * [content] in a place of its own: what a generated stub sends for a library widget's slot, as the host's renderer puts a place around the
 * same slot (`ScopedChildren.RenderPlace`). [call] calls it, with what the slot gives it. It is in every Button of every screen (measured
 * in §51), so there is no `CompositionLocalProvider`, whose own group costs as much again.
 *
 * What it answers is the same lambda as long as [content] is the same. A new one would be called again whenever the widget's stub is, and a
 * provider in a scope that is composed again composes everything below it (`StubRecompositionPinTest`).
 */
@Composable
@KeliverGeneratedApi
public inline fun <F> placeSlot(slot: String, content: F, crossinline call: @Composable (F & Any) -> Unit): @Composable () -> Unit {
  val parent = LocalPlace.current
  return remember(parent) { PlacedSlot<F, @Composable () -> Unit>(parent, slot, EmptySlot) }.showing(content, call)
}

/** [placeSlot], for a slot whose content is called in a scope (a Card's `ColumnScope`): the node's children lambda takes the schema's marker. */
@Composable
@KeliverGeneratedApi
public inline fun <F> placeSlotIn(slot: String, content: F, crossinline call: @Composable (F & Any) -> Unit): @Composable (Any?) -> Unit {
  val parent = LocalPlace.current
  return remember(parent) { PlacedSlot<F, @Composable (Any?) -> Unit>(parent, slot, EmptyScopedSlot) }.showingIn(content, call)
}

/**
 * What [placeSlot] remembers: the slot's place, which outlives a change of its content, with [shown], the lambda made for the [content] it
 * has ([empty] for none). One object, not two: there is one for each slot of the screen.
 */
@PublishedApi
internal class PlacedSlot<F, L>(parent: Place, slot: String, val empty: L) : SlotPlace(parent, slot) {
  var content: F? = null
  var shown: L = empty
  private var provided: ProvidedValue<Place>? = null

  fun place(): ProvidedValue<Place> = provided ?: (LocalPlace provides this).also { provided = it }
}

// Not composable functions: a lambda made in one is remembered by the composer and told of every call of the stub.

@PublishedApi
internal inline fun <F> PlacedSlot<F, @Composable () -> Unit>.showing(content: F, crossinline call: @Composable (F & Any) -> Unit): @Composable () -> Unit {
  if (content !== this.content) {
    this.content = content
    shown = if (content == null) {
      empty
    } else {
      {
        currentComposer.startProvider(place())
        call(content)
        currentComposer.endProvider()
      }
    }
  }
  return shown
}

@PublishedApi
internal inline fun <F> PlacedSlot<F, @Composable (Any?) -> Unit>.showingIn(content: F, crossinline call: @Composable (F & Any) -> Unit): @Composable (Any?) -> Unit {
  if (content !== this.content) {
    this.content = content
    shown = if (content == null) {
      empty
    } else {
      { _ ->
        currentComposer.startProvider(place())
        call(content)
        currentComposer.endProvider()
      }
    }
  }
  return shown
}

@PublishedApi
internal val EmptySlot: @Composable () -> Unit = {}

@PublishedApi
internal val EmptyScopedSlot: @Composable (Any?) -> Unit = {}

/*
 * What a generated stub sends for a value that may be from another place. Each is the value itself when it is not such a value, or is
 * from here. The two-part form (`isPlaced`, `at`) is for a modifier, which is made outside a composition and resolved by the widget that
 * carries it (null: no widget has been asked, so the value as it was read). `atThisPlace` is given the stub's own composer ([placeIn]).
 */

/** Whether this colour means something else in another place. */
@KeliverGeneratedApi
public val Color.isPlaced: Boolean get() = placed

/** This colour as [use] says it. */
@KeliverGeneratedApi
public fun Color.at(use: Place?): Color = if (use != null && placed) inPlace(use) else this

@KeliverGeneratedApi
public fun Color.atThisPlace(here: Composer): Color = if (placed) inPlace(placeIn(here)) else this

@KeliverGeneratedApi
public val TextStyle.isPlaced: Boolean get() = placed

@KeliverGeneratedApi
public fun TextStyle.at(use: Place?): TextStyle = if (use != null && placed) inPlace(use) else this

@KeliverGeneratedApi
public fun TextStyle.atThisPlace(here: Composer): TextStyle = if (placed) inPlace(placeIn(here)) else this

@KeliverGeneratedApi
public val Shape.isPlaced: Boolean get() = this is ShapeReference && placed

@KeliverGeneratedApi
public fun Shape.at(use: Place?): Shape = if (use != null && this is ShapeReference && placed) inPlace(use) else this

@KeliverGeneratedApi
public fun Shape.atThisPlace(here: Composer): Shape = if (this is ShapeReference && placed) inPlace(placeIn(here)) else this

@KeliverGeneratedApi
public val Brush.isPlaced: Boolean get() = placed

@KeliverGeneratedApi
public fun Brush.at(use: Place?): Brush = if (use != null && placed) inPlace(use) else this

@KeliverGeneratedApi
public fun Brush.atThisPlace(here: Composer): Brush = if (placed) inPlace(placeIn(here)) else this

@KeliverGeneratedApi
public val BorderStroke.isPlaced: Boolean get() = placed

@KeliverGeneratedApi
public fun BorderStroke.at(use: Place?): BorderStroke = if (use != null && placed) inPlace(use) else this

@KeliverGeneratedApi
public fun BorderStroke.atThisPlace(here: Composer): BorderStroke = if (placed) inPlace(placeIn(here)) else this

@KeliverGeneratedApi
public val ColorFilter.isPlaced: Boolean get() = color.placed

@KeliverGeneratedApi
public fun ColorFilter.at(use: Place?): ColorFilter = if (use != null && color.placed) inPlace(use) else this

@KeliverGeneratedApi
public fun ColorFilter.atThisPlace(here: Composer): ColorFilter = if (color.placed) inPlace(placeIn(here)) else this

@KeliverGeneratedApi
public val Painter.isPlaced: Boolean get() = placed

@KeliverGeneratedApi
public fun Painter.at(use: Place?): Painter = if (use != null && placed) inPlace(use) else this

@KeliverGeneratedApi
public fun Painter.atThisPlace(here: Composer): Painter = if (placed) inPlace(placeIn(here)) else this

/** `ripple(color = LocalContentColor.current)`. Only a modifier takes one. */
@KeliverGeneratedApi
public val Indication.isPlaced: Boolean get() = this is PlacedIndication

@KeliverGeneratedApi
public fun Indication.at(use: Place?): Indication = if (use != null && this is PlacedIndication) inPlace(use) else this

/** A theme whose colours were read in different places: `MaterialTheme(colorScheme = scheme.copy(primary = LocalContentColor.current))`. */
@KeliverGeneratedApi
public fun ColorScheme.atThisPlace(here: Composer): ColorScheme =
  if (roles.any { it.placed }) placeIn(here).let { place -> ColorScheme(roles.map { it.at(place) }) } else this

@KeliverGeneratedApi
public fun Typography.atThisPlace(here: Composer): Typography =
  if (styles.any { it.placed }) placeIn(here).let { place -> Typography(styles.map { it.at(place) }) } else this

/** For the types that are a `*Defaults` call ([DefaultsValue]): [create] makes the type from the call. */
@KeliverGeneratedApi
public inline fun <T : DefaultsValue> T.atThisPlace(here: Composer, create: (DefaultsCall) -> T): T {
  val sent = callAtThisPlace(call, here)
  return if (sent === call) this else create(sent)
}

@PublishedApi
internal fun callAtThisPlace(call: DefaultsCall, here: Composer): DefaultsCall = if (call.placed) call.inPlace(placeIn(here)) else call

/** A call of a `*Defaults` factory that reads the theme, the content colour or the text style where it is called. */
@Composable
@ReadOnlyComposable
@KeliverGeneratedApi
public fun defaultsCallHere(factory: Int, args: Map<Int, JsonElement> = emptyMap()): DefaultsCall =
  DefaultsCall(factory, args, LocalPlace.current)

/** A `*Defaults` colour (`DividerDefaults.color`), which is the theme's where it is read. */
@Composable
@ReadOnlyComposable
@KeliverGeneratedApi
public fun defaultsColorHere(name: String): Color = Color.reference(name).readIn(LocalPlace.current.themePlace)

/** A `*Defaults` shape (`CardDefaults.shape`), which is the theme's where it is read. */
@Composable
@ReadOnlyComposable
@KeliverGeneratedApi
public fun defaultsShapeHere(name: String): Shape = ShapeReference.readIn(name, LocalPlace.current.themePlace)
