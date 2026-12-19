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
package dev.keliver.portal.render

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import dev.keliver.portal.WidgetNode

/*
 * MS4-53 slice 3: the legacy half of the compiled component preview. The contract an app's adapters
 * are written against ([CompiledComponent], [CompiledCall], in portal-preview) is published with the
 * editor; drawing an instance with RenderNode (legacy's canvas) lives here, in the module that
 * publishes only with -PkeliverLegacy.
 */

/**
 * Runs a compiled call once OUTSIDE the canvas composition and returns what it
 * threw, or null. Compose cannot catch an exception thrown while composing,
 * and one thrown in the canvas composition stops the whole preview; the probe
 * finds it first, so the instance falls back to its placeholder instead.
 * The call it gets is a probe copy (events do nothing, the slot composes
 * nothing) wrapped in the canvas's composition locals at the instance.
 * Effects launched later and recompositions driven by the component's own
 * state are not probed.
 *
 * Cost: one throwaway guest composition per (component, decoded arguments,
 * modifiers, composition locals) the canvas meets — remembered, so a stable
 * instance is probed once; each Repeat row with different values is its own.
 */
public fun interface CompiledComponentProbe {
  public fun failureOf(content: @Composable () -> Unit): Throwable?
}

/**
 * EDITOR-INTERNAL hook, not for apps: the legacy canvas sets it (portal-editor-legacy's
 * DiscardingCompiledProbe, installed with the entry's adapters). It is public
 * only because the legacy canvas lives in another module. Null = no probe.
 */
public var compiledComponentProbe: CompiledComponentProbe? = null

/**
 * Renders the component instance [node] through [adapter]: its arguments
 * decoded, its modifiers (and selection tag) built in [scope] and handed to
 * the component's `modifier` parameter, exactly as the compiled call on a
 * device. When an argument cannot be decoded, or the probe sees the call
 * throw, [fallback] renders instead with the reason.
 */
@Suppress("ktlint:compose:content-slot-reused") // fallback replaces the component, one failure at a time: no state to keep.
@Composable
public fun RenderCompiledComponent(
  node: WidgetNode,
  scope: Any?,
  adapter: CompiledComponent,
  fallback: @Composable (reason: String) -> Unit,
) {
  val call = CompiledCall(node, nodeModifier(node, scope)) { child -> RenderNode(child, null) }
  val bound: Result<@Composable () -> Unit> = try {
    Result.success(adapter.bind(call))
  } catch (e: Throwable) {
    Result.failure(e)
  }
  val content = bound.getOrNull()
  if (content == null) {
    fallback("compiled preview: ${reasonOf(bound.exceptionOrNull())}")
    return
  }
  val probe = compiledComponentProbe
  // The canvas's composition locals here (the app's screen wrapper Theme,
  // UI configuration, …): the probe composes the call inside them too, so a
  // component that needs one is not reported as failing.
  val locals = currentCompositionLocalContext
  val failure = if (probe == null) {
    null
  } else {
    remember(node.type, call.decodedValues(), call.modifier, locals) {
      runCatching {
        val probeContent = adapter.bind(CompiledCall(node, call.modifier, probing = true) { child -> RenderNode(child, null) })
        // …but never the canvas's saveable-state registry: the probe must
        // neither register state into it nor consume what it restored.
        probe.failureOf {
          CompositionLocalProvider(locals) {
            CompositionLocalProvider(LocalSaveableStateRegistry provides null) { probeContent() }
          }
        }
      }.getOrElse { it }
    }
  }
  if (failure != null) fallback("compiled preview failed: ${reasonOf(failure)}") else content()
}

private fun reasonOf(e: Throwable?): String = when (e) {
  null -> "unknown error"
  is CompiledArgException -> e.message ?: "an argument could not be decoded"
  else -> listOfNotNull(e::class.simpleName, e.message).joinToString(": ").ifEmpty { "error" }
}
