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
package dev.keliver.compose.generator

/**
 * MS4-09: the 14 kinds of function-typed parameter (the slot classifier, eff-codegen C7). Every
 * function-typed parameter of Compose's API is exactly one kind, decided from its type alone
 * ([slotKind]); what the generator then does with it is the kind's [Handling].
 *
 * The kinds, by what crosses the bridge and who runs the lambda:
 *
 * | Kind | Shape | Example |
 * |---|---|---|
 * | K1 | event: a guest lambda the host calls, with primitive arguments or none | `onClick`, `onValueChange: (String) -> Unit` |
 * | K2 | plain slot: `@Composable () -> Unit` | `content` of `Box` |
 * | K3 | scoped slot: `@Composable Scope.() -> Unit` | `RowScope.() -> Unit` |
 * | K4 | optional slot: a K2/K3 that may be null (the "present" flag, design §9) | `ListItem`'s `leadingContent` |
 * | K5 | slot with a guest-data parameter, composed in the guest (**not built**: MS4-20) | `AnimatedContent`'s `(S) -> Unit` |
 * | K6 | slot with a host-measured parameter or receiver (a handle, or an event) | `Scaffold`'s `(PaddingValues)`, `BoxWithConstraintsScope` |
 * | K7 | slot parameterised by host state: a composable chosen by a host value | `Slider`'s `thumb: (SliderState)` |
 * | K8 | slot that takes a composable to place: a placeholder child the host fills | `decorationBox`'s `innerTextField` |
 * | K9 | lazy content: `LazyListScope.() -> Unit` and its kin | `LazyColumn`'s `content` |
 * | K10 | recorded scope block: runs in the guest against a recorder | `drawBehind { }`, `graphicsLayer { }`, `semantics { }` |
 * | K11 | event with host-value arguments: the host's value is decoded in the guest | `onSizeChanged: (IntSize) -> Unit` |
 * | K12 | per-frame value lambda: a value the host would read every frame | `progress: () -> Float`, `offset { }` |
 * | K13 | synchronous answer: the host waits for a result | `confirmValueChange: (T) -> Boolean` |
 * | K14 | per-pointer-event code | `pointerInput { }`, `onPointerEvent` |
 */
enum class SlotKind(val summary: String, val handling: Handling) {
  K1("event", Handling.GENERATED),
  K2("plain slot", Handling.GENERATED),
  K3("scoped slot", Handling.GENERATED),
  K4("optional slot", Handling.GENERATED),
  K5("slot with a guest-data parameter", Handling.NOT_BUILT),
  K6("slot with a host-measured parameter", Handling.PARTLY),
  K7("slot parameterised by host state", Handling.ERROR_UNTIL_NEVER),
  K8("slot placing a composable", Handling.PARTLY),
  K9("lazy content", Handling.PARTLY),
  K10("recorded scope block", Handling.LATER),
  K11("event with host-value arguments", Handling.PARTLY),
  K12("per-frame value lambda", Handling.ERROR_UNTIL_BOUND),
  K13("synchronous answer", Handling.ERROR_BY_DESIGN),
  K14("per-pointer-event code", Handling.ERROR_BY_DESIGN),
  ;

  enum class Handling(val text: String) {
    /** The generator builds a producer for it (when a configured declaration uses one). */
    GENERATED("generated"),

    /**
     * Built for the shapes the producers know (K6: `PaddingValues` and `BoxWithConstraintsScope`; K8: a single
     * `innerTextField`; K9: `LazyListScope`; K11: an argument with a reverse decoder); every other shape of the
     * kind is the generic error stub.
     */
    PARTLY("generated for the shapes it knows; the rest are error stubs"),

    /**
     * Classified, but no producer exists yet: a K5 slot needs the host to keep the old content alive for a
     * transition and report when it is gone (`AnimatedContent`), a mechanism MS4-09 did not build. The
     * declaration stays the generic error stub; MS4-20 builds it with the animation family.
     */
    NOT_BUILT("not built yet (MS4-20)"),

    /** Another PR's mechanism (recorded scopes, G3: MS4-22). */
    LATER("another mechanism (G3)"),

    /** An error stub that names the declarative alternative until MS4-51b binds it. */
    ERROR_UNTIL_BOUND("error stub until MS4-51b binds it"),

    /** An error stub: a binding cannot express a composable chosen by a host value (MS4-51's scope line). */
    ERROR_UNTIL_NEVER("error stub (a binding cannot choose a composable)"),

    /** An error stub by design. */
    ERROR_BY_DESIGN("error stub by design"),
  }

  /** The kind builds a producer or a consumer today. */
  val isBuilt: Boolean get() = handling == Handling.GENERATED || handling == Handling.PARTLY
}

private val HOST_MEASURED = setOf(
  "androidx.compose.foundation.layout.PaddingValues",
  "androidx.compose.ui.unit.Constraints",
  "androidx.compose.ui.unit.Dp",
  "androidx.compose.ui.unit.IntSize",
  "androidx.compose.ui.geometry.Size",
  "androidx.compose.foundation.layout.WindowInsets",
  "androidx.compose.foundation.layout.BoxWithConstraintsScope",
)

private val LAZY_SCOPES = setOf(
  "androidx.compose.foundation.lazy.LazyListScope",
  "androidx.compose.foundation.lazy.grid.LazyGridScope",
  "androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope",
  "androidx.compose.foundation.pager.PagerScope",
  "androidx.compose.material3.carousel.CarouselItemScope",
)

private val RECORDED = setOf(
  "androidx.compose.ui.graphics.drawscope.DrawScope",
  "androidx.compose.ui.graphics.drawscope.ContentDrawScope",
  "androidx.compose.ui.graphics.GraphicsLayerScope",
  "androidx.compose.ui.semantics.SemanticsPropertyReceiver",
  "androidx.compose.ui.graphics.Canvas",
  "androidx.compose.ui.draw.CacheDrawScope",
)

private val POINTER = setOf(
  "androidx.compose.ui.input.pointer.PointerInputScope",
  "androidx.compose.ui.input.pointer.AwaitPointerEventScope",
  "androidx.compose.ui.input.pointer.PointerEvent",
  "androidx.compose.ui.input.pointer.PointerInputChange",
  "androidx.compose.foundation.gestures.PressGestureScope",
)

private val DENSITY = setOf("androidx.compose.ui.unit.Density")

/** Receivers an event may run with: the host's density (`onTextLayout`), a coroutine scope (`draggable`'s `suspend` events). */
private val EVENT_RECEIVERS = DENSITY + "kotlinx.coroutines.CoroutineScope"

/**
 * Non-composable DSL blocks the host runs to collect items, like a lazy list's content (K9): Material's
 * `AppBarRow` and `AppBarColumn` build their action items in one.
 */
private val ITEM_DSL_SCOPES = setOf(
  "androidx.compose.material3.AppBarRowScope",
  "androidx.compose.material3.AppBarColumnScope",
)

/** Composable scopes whose slot the host calls for the item it decides to show (a pager's page, a flow's overflow). */
private val HOST_CHOOSES = setOf(
  "androidx.compose.foundation.pager.PagerScope",
  "androidx.compose.material3.carousel.CarouselItemScope",
  "androidx.compose.foundation.layout.ContextualFlowRowScope",
  "androidx.compose.foundation.layout.ContextualFlowColumnScope",
)

/** What a value lambda may return and still be a per-frame value (K12): a number, a size, an offset, a colour. */
private val PER_FRAME_VALUES = setOf(
  "kotlin.Float", "kotlin.Double", "kotlin.Int", "kotlin.Long",
  "androidx.compose.ui.unit.Dp", "androidx.compose.ui.unit.TextUnit", "androidx.compose.ui.unit.IntOffset",
  "androidx.compose.ui.unit.IntSize", "androidx.compose.ui.geometry.Offset", "androidx.compose.ui.geometry.Size",
  "androidx.compose.ui.graphics.Color",
)

private fun TypeRef.mentionsAny(set: Set<String>): Boolean =
  fq in set || receiver?.mentionsAny(set) == true || args.any { it.mentionsAny(set) }

private fun TypeRef.isTypeParameter(): Boolean = fq.length > 1 && fq[0] == 'T' && fq.drop(1).all { it.isDigit() }

private val GUEST_DATA_PRIMITIVES = setOf("kotlin.Int", "kotlin.String", "kotlin.Long", "kotlin.Boolean")
private val EVENT_PRIMITIVES = GUEST_DATA_PRIMITIVES + setOf("kotlin.Float", "kotlin.Double")

/**
 * The kind of the function type [t] (a parameter's type). [t] must be a function type; a nullable
 * plain or scoped slot is K4. Decided from the type alone, so the same answer holds for the report
 * (every function-typed parameter of the API) and for a configured declaration.
 */
fun slotKind(t: TypeRef): SlotKind {
  require(t.isFunction) { "${t.canonical()} is not a function type" }
  val params = t.functionParams
  val ret = t.functionReturn!!
  val returnsUnit = ret.fq == "kotlin.Unit"
  val receiver = t.receiver
  if (t.mentionsAny(POINTER)) return SlotKind.K14
  // A suspend lambda that answers is K13; one that returns Unit is an event the host launches (`draggable.onDragStopped`).
  if (t.suspend && !returnsUnit) return SlotKind.K13
  if (t.composable) {
    if (!returnsUnit) return SlotKind.K13
    return when {
      params.any { it.isFunction } -> SlotKind.K8
      params.isEmpty() && receiver == null -> if (t.nullable) SlotKind.K4 else SlotKind.K2
      params.isEmpty() && receiver != null ->
        if (receiver.fq in HOST_MEASURED) {
          SlotKind.K6
        } else if (t.nullable) {
          SlotKind.K4
        } else {
          SlotKind.K3
        }
      params.all { it.fq in HOST_MEASURED } -> SlotKind.K6
      // The host decides which item the slot is called for (`HorizontalPager.pageContent`): K7, not guest data.
      receiver != null && receiver.fq in HOST_CHOOSES -> SlotKind.K7
      params.all { it.isTypeParameter() || it.fq in GUEST_DATA_PRIMITIVES } -> SlotKind.K5
      else -> SlotKind.K7
    }
  }
  if (t.mentionsAny(RECORDED)) return SlotKind.K10
  if (receiver != null && (receiver.fq in LAZY_SCOPES || receiver.fq in ITEM_DSL_SCOPES)) return SlotKind.K9
  if (returnsUnit) {
    return when {
      // A callback that takes a function is a synchronous host read: `onTextLayout`'s `() -> TextLayoutResult?`.
      params.any { it.isFunction } -> SlotKind.K13
      receiver != null && receiver.fq !in EVENT_RECEIVERS -> SlotKind.K10
      params.all { it.fq in EVENT_PRIMITIVES } -> SlotKind.K1
      else -> SlotKind.K11
    }
  }
  // A value result: K12 only for a value the host would re-read every frame; any other answer (a `Boolean`,
  // a list, a focus target) is asked once, and the host waits for it.
  val perFrame = ret.fq in PER_FRAME_VALUES && !ret.nullable
  return if (params.isEmpty() && (receiver == null || receiver.fq in DENSITY) && perFrame) SlotKind.K12 else SlotKind.K13
}
