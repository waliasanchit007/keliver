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

package dev.keliver.compose.animation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.FiniteAnimationSpec
import dev.keliver.compose.animation.core.Transition
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.animation.core.wire
import dev.keliver.compose.core.compose.ExtraAnimatedContent
import dev.keliver.compose.core.compose.ExtraCrossfade
import dev.keliver.compose.foundation.lazy.wireKey
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.wire.KeliverGeneratedApi

// MS4-20c (docs/COMPOSE_GENERATOR_DESIGN.md §36): `AnimatedContent` and `Crossfade`. The guest composes only the content of
// the CURRENT target, inside one widget that names the target's key; the host keeps the content it was given for each key
// and gives it to Compose's real `AnimatedContent` / `Crossfade`, which keeps the outgoing content on screen until its
// exit has run. `transitionSpec` runs here, in the guest, once per change of target, and travels as data.

private object AnimatedContentScopeInstance : AnimatedContentScope

/** As `AnimatedContent`'s default `transitionSpec`: fade and scale the new content in after the old one has faded out. */
private fun <S> AnimatedContentTransitionScope<S>.defaultContentTransform(): ContentTransform =
  (fadeIn(animationSpec = tween(220, delayMillis = 90)) + scaleIn(initialScale = 0.92f, animationSpec = tween(220, delayMillis = 90)))
    .togetherWith(fadeOut(animationSpec = tween(90)))

/**
 * Whether the host this composition is shown on renders [AnimatedContent] and [Crossfade]; if it does not, says so
 * once (the host cannot: it never sees them). A guest then shows the target's content with no transition.
 */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
@Composable
private fun hostAnimatesContent(what: String): Boolean {
  val declared = KeliverHostFeatures.ANIMATED_CONTENT_1 in LocalHostFeatures.current
  if (!declared) {
    remember(what) {
      println("keliver: `$what` needs the host feature ${KeliverHostFeatures.ANIMATED_CONTENT_1}, which this host has not declared; the content changes with no transition.")
    }
  }
  return declared
}

/** The host's key for a guest content key: typed, as a lazy item's. */
private fun contentWireKey(key: Any?): String = if (key == null) "n:" else wireKey(key)

/** Two content keys that differ but print the same would be one key on the host: refused here, with a message. */
private class SentKeys {
  private val sent = mutableMapOf<String, Any?>()

  fun check(wire: String, key: Any?, what: String) {
    if (!sent.containsKey(wire)) {
      sent[wire] = key
      return
    }
    require(sent[wire] == key) {
      "Keliver: the $what content keys ${sent[wire]} and $key differ but have the same toString(), which is how a key that " +
        "is not a String, Int or Long reaches the host. Use a String, Int or Long key, or give the key type a distinct toString()."
    }
  }
}

private class TargetTracker<S> {
  var seen = false
  var target: S? = null
}

/**
 * As `androidx.compose.animation.AnimatedContent`: shows [content] for [targetState]; when the target changes (as
 * [contentKey] tells: by default, when it is not equal), the old content stays while [transitionSpec]'s exit runs and the
 * new one enters. [transitionSpec] is called in the guest, once per change, with the previous and the new target.
 * Built on the host's real `AnimatedContent`; the outgoing content is the host's copy of what the guest last composed
 * for it, so it no longer follows the guest's state.
 *
 * What differs from Compose: [label] does not reach the host, and a `SizeTransform` whose spec depends on the measured
 * sizes is an error (see [SizeTransform]).
 */
// The two branches are one host's whole life (its features do not change), so the slot's state is not lost between them.
@Suppress("ktlint:compose:content-slot-reused")
@Composable
public fun <S> AnimatedContent(
  targetState: S,
  modifier: Modifier = Modifier,
  transitionSpec: AnimatedContentTransitionScope<S>.() -> ContentTransform = { defaultContentTransform() },
  contentAlignment: Alignment = Alignment.TopStart,
  label: String = "AnimatedContent",
  contentKey: (targetState: S) -> Any? = { it },
  content: @Composable AnimatedContentScope.(targetState: S) -> Unit,
) {
  val contentKeyValue = contentKey(targetState)
  if (!hostAnimatesContent("AnimatedContent")) {
    key(contentKeyValue) { AnimatedContentScopeInstance.content(targetState) }
    return
  }
  val wire = contentWireKey(contentKeyValue)
  val sent = remember { SentKeys() }
  sent.check(wire, contentKeyValue, "AnimatedContent")
  val tracker = remember { TargetTracker<S>() }
  // The transition for the change TO this key, evaluated once (a recomposition at the same key sends the same text).
  val transition = remember(wire) {
    if (!tracker.seen) {
      ""
    } else {
      @Suppress("UNCHECKED_CAST")
      val initial = tracker.target as S
      animatedContentTransitionScope(initial, targetState).transitionSpec().toWire().toString()
    }
  }
  SideEffect {
    tracker.seen = true
    tracker.target = targetState
  }
  ExtraAnimatedContent(key = wire, transition = transition, contentAlignment = contentAlignment, modifier = modifier) {
    key(contentKeyValue) { AnimatedContentScopeInstance.content(targetState) }
  }
}

/**
 * As `androidx.compose.animation.Crossfade`: fades [content] for the old target out while the new one fades in, with
 * [animationSpec]. Built on the host's real `Crossfade`; see [AnimatedContent] for what the outgoing content is.
 */
@Suppress("ktlint:compose:content-slot-reused")
@Composable
public fun <T> Crossfade(
  targetState: T,
  modifier: Modifier = Modifier,
  animationSpec: FiniteAnimationSpec<Float> = tween(),
  label: String = "Crossfade",
  contentKey: (targetState: T) -> Any? = { it },
  content: @Composable (targetState: T) -> Unit,
) {
  val contentKeyValue = contentKey(targetState)
  if (!hostAnimatesContent("Crossfade")) {
    key(contentKeyValue) { content(targetState) }
    return
  }
  val wire = contentWireKey(contentKeyValue)
  val sent = remember { SentKeys() }
  sent.check(wire, contentKeyValue, "Crossfade")
  ExtraCrossfade(key = wire, animationSpec = animationSpec.wire, modifier = modifier) {
    key(contentKeyValue) { content(targetState) }
  }
}

@Deprecated(
  "Keliver: `Transition.AnimatedContent` is not built: it would share another transition's state with the host. " +
    "Use AnimatedContent(targetState) with the state the transition follows (docs/COMPOSE_GENERATOR_DESIGN.md §36).",
  level = DeprecationLevel.ERROR,
)
@dev.keliver.compose.KeliverErrorStub
@Suppress("ktlint:standard:function-naming")
public fun <S> Transition<S>.AnimatedContent(
  modifier: Any? = null,
  transitionSpec: Any? = null,
  contentAlignment: Any? = null,
  contentKey: Any? = null,
  content: Any?,
): Nothing = throw UnsupportedOperationException()

@Deprecated(
  "Keliver: `Transition.Crossfade` is not built: it would share another transition's state with the host. " +
    "Use Crossfade(targetState) with the state the transition follows (docs/COMPOSE_GENERATOR_DESIGN.md §36).",
  level = DeprecationLevel.ERROR,
)
@dev.keliver.compose.KeliverErrorStub
@Suppress("ktlint:standard:function-naming")
public fun <S> Transition<S>.Crossfade(
  modifier: Any? = null,
  animationSpec: Any? = null,
  contentKey: Any? = null,
  content: Any?,
): Nothing = throw UnsupportedOperationException()
