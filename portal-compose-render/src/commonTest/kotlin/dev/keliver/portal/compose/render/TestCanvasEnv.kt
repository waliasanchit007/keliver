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
@file:OptIn(ExperimentalRecipeExpansions::class)

package dev.keliver.portal.compose.render

import dev.keliver.portal.document.DocNode

/** A [CanvasEnv] whose host is made of lambdas, as the tests state what they need (the published API is [CanvasHost]). */
internal fun testEnv(
  bind: (String) -> Any? = { null },
  action: (String, Any?) -> Unit = { _, _ -> },
  problem: (String) -> Unit = {},
  tagNodes: Boolean = false,
  component: (String) -> CanvasComponent? = { null },
): CanvasEnv = CanvasEnv(LambdaHost(bind, action, problem, tagNodes, component))

private class LambdaHost(
  private val onBind: (String) -> Any?,
  private val onAction: (String, Any?) -> Unit,
  private val onProblem: (String) -> Unit,
  override val tagNodes: Boolean,
  private val onComponent: (String) -> CanvasComponent?,
) : CanvasHost {
  override fun bind(field: String): Any? = onBind(field)

  override fun action(name: String, argument: Any?) = onAction(name, argument)

  override fun problem(message: String) = onProblem(message)

  override fun component(name: String): CanvasComponent? = onComponent(name)
}

/** A [CanvasComponent] with the members the test gives. */
internal class TestComponent(
  override val name: String,
  override val body: DocNode.Widget?,
  override val params: Set<String> = emptySet(),
  override val events: Set<String> = emptySet(),
  override val defaults: Map<String, Any?> = emptyMap(),
  override val slots: Set<String> = emptySet(),
  override val reason: String? = null,
  override val expand: ((Map<String, Any?>) -> DocNode.Widget?)? = null,
) : CanvasComponent
