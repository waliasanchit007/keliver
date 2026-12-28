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
package dev.keliver.compose.core.composeui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntSize
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.animation.EnterTransitionCodec
import dev.keliver.compose.animation.ExitTransitionCodec
import dev.keliver.compose.animation.core.AnimationSpecWire
import dev.keliver.compose.core.widget.ExtraAnimatedContent
import dev.keliver.compose.core.widget.ExtraCrossfade
import dev.keliver.compose.ui.Alignment as K_Alignment
import dev.keliver.compose.ui.Alignment.Companion.TopStart as K_TopStart
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.WireDepth
import dev.keliver.compose.wire.WireNumbers
import dev.keliver.widget.Widget
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * MS4-20c, `AnimatedContent` and `Crossfade` (docs/COMPOSE_GENERATOR_DESIGN.md §36). The guest composes only the content
 * of its CURRENT target, as the children of one widget that names the target's key. This renderer keeps, for each key it
 * has shown, the widgets the guest gave it, and calls Compose's real `AnimatedContent` (or `Crossfade`) with the key as
 * its target state: Compose keeps the outgoing key's content on screen until its exit has run and reports when it is
 * gone, and the content lambda draws each key's widgets (the live children for the current key, the copy for the
 * others). Nothing crosses the bridge while the host animates.
 */

/** What a key's content was, for the keys the host still shows (the current one and the outgoing ones). */
internal class KeptContent {
  val widgets = mutableMapOf<String, List<Widget<@Composable (Modifier) -> Unit>>>()

  /** The key the guest's children belong to now (set in composition, read when a kept copy is dropped). */
  var current: String = ""
}

/**
 * Draws [key]'s content: the live children while [key] is the current target, else the copy kept from when it was.
 * A copy is dropped when its content leaves the composition (the transition has finished with it).
 */
@Composable
internal fun RenderKept(
  kept: KeptContent,
  children: ScopedChildren,
  current: String,
  key: String,
  scope: Any? = null,
) {
  // ONE call site for the live children and the kept copy: the widgets are the same objects (the copy was taken from the
  // live list), and `key(widget)` inside it keeps each one's host state (a scroll position, a running animation) when the
  // content turns from the current one into an outgoing one. Two call sites would be two groups, and Compose would dispose
  // and rebuild the content as its exit starts (review of #415, H1).
  val widgets = if (key == current) children.widgets else kept.widgets[key].orEmpty()
  // MS4-48 (design §42.2): the target's real `AnimatedContentScope` (an `AnimatedVisibilityScope`), on the scope chain of its
  // content, which is what a shared element's `animatedVisibilityScope` names (the live and the leaving target each have their own).
  // A state used in both contents is reported by the new one: the guest no longer has the widgets of the old (§32.1).
  CompositionLocalProvider(LocalContentLeaving provides (LocalContentLeaving.current || key != current)) { children.RenderSnapshot(widgets, scope) }
  DisposableEffect(key) {
    onDispose { if (key != kept.current) kept.widgets.remove(key) }
  }
}

/** A `ContentTransform` as the guest sent it (design §36), rebuilt on the host's scope; an empty text is no transition. */
@OptIn(KeliverGeneratedApi::class)
internal fun decodeContentTransform(text: String, scope: androidx.compose.animation.AnimatedContentTransitionScope<*>): ContentTransform {
  val none = EnterTransition.None togetherWith ExitTransition.None
  if (text.isEmpty()) return none
  // The format is frozen with 0.5.0 (design §36): a field this host cannot read is reported once and the change has no
  // transition, as for an unknown part of an `AnimatedVisibility`'s `enter`; it never throws in the host's composition.
  return try {
    val o: JsonObject = WireDepth.parse(text).jsonObject
    val enter = EnterTransitionCodec.fromJson(o.getValue("enter")).toCompose(scope)
    val exit = ExitTransitionCodec.fromJson(o.getValue("exit")).toCompose(scope)
    val size = o["size"]?.let { json ->
      if (json is JsonNull) {
        null
      } else {
        val s = json.jsonObject
        val spec = AnimationSpecWire(s.getValue("spec")).toCompose<IntSize>()
        SizeTransform(clip = s.getValue("clip").jsonPrimitive.boolean) { _, _ -> spec }
      }
    }
    ContentTransform(enter, exit, o["z"]?.let { WireNumbers.finiteFloat(it, "a content transform's z-index") } ?: 0f, size)
  } catch (e: Exception) {
    GeneratedMismatches.report("a content transform this host cannot read (${e::class.simpleName}); the content changes at once")
    none
  }
}

/** `AnimatedContent`: see the file comment. */
internal class ComposeUiExtraAnimatedContent :
  ExtraAnimatedContent<@Composable (Modifier) -> Unit>,
  GeneratedWidget {
  override var modifier: KeliverModifier by mutableStateOf<KeliverModifier>(KeliverModifier)
  override var modifierEventSink: ((Int) -> Unit)? = null

  private var key: String by mutableStateOf("")
  private var transition: String by mutableStateOf("")
  private var contentAlignment: K_Alignment by mutableStateOf(K_TopStart)

  override val content: ScopedChildren = ScopedChildren()

  override fun key(key: String) {
    this.key = key
  }

  override fun transition(transition: String) {
    this.transition = transition
  }

  override fun contentAlignment(contentAlignment: K_Alignment) {
    this.contentAlignment = contentAlignment
  }

  override val value: @Composable (Modifier) -> Unit = { incoming ->
    val kept = remember { KeptContent() }
    val current = key
    // The children are the current key's: the guest sent them in the same batch as the key. Recorded on every pass, so a
    // later change of the same key's children is kept too.
    kept.widgets[current] = content.snapshot()
    kept.current = current
    AnimatedContent(
      targetState = current,
      modifier = incoming.applyGenerated(modifier, this),
      transitionSpec = { decodeContentTransform(transition, this) },
      contentAlignment = contentAlignment.toCompose(),
      label = "AnimatedContent",
    ) { target ->
      RenderKept(kept, content, current, target, this)
    }
  }
}

/** `Crossfade`: see the file comment. */
internal class ComposeUiExtraCrossfade :
  ExtraCrossfade<@Composable (Modifier) -> Unit>,
  GeneratedWidget {
  override var modifier: KeliverModifier by mutableStateOf<KeliverModifier>(KeliverModifier)
  override var modifierEventSink: ((Int) -> Unit)? = null

  private var key: String by mutableStateOf("")
  private var animationSpec: AnimationSpecWire? by mutableStateOf(null)

  override val content: ScopedChildren = ScopedChildren()

  override fun key(key: String) {
    this.key = key
  }

  override fun animationSpec(animationSpec: AnimationSpecWire) {
    this.animationSpec = animationSpec
  }

  override val value: @Composable (Modifier) -> Unit = { incoming ->
    val kept = remember { KeptContent() }
    val current = key
    kept.widgets[current] = content.snapshot()
    kept.current = current
    val wire = animationSpec
    val spec = remember(wire) { wire?.toCompose<Float>() ?: androidx.compose.animation.core.tween() }
    Crossfade(
      targetState = current,
      modifier = incoming.applyGenerated(modifier, this),
      animationSpec = spec,
      label = "Crossfade",
    ) { target ->
      RenderKept(kept, content, current, target)
    }
  }
}
