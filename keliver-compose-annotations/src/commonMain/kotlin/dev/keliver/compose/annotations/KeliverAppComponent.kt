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
package dev.keliver.compose.annotations

/**
 * Exports this composable to guests as an **app component** (docs/COMPOSE_GENERATOR_DESIGN.md §27).
 *
 * The `dev.keliver.app-components` Gradle plugin generates, in the app's build, a guest stub with this
 * function's signature (in `dev.keliver.` + its package), a host renderer that calls this function,
 * editor metadata and an append-only lock in the app's repository. A guest screen then calls it as a
 * native screen does, and the host draws the real thing.
 *
 * ```
 * @OptIn(ExperimentalKeliverAppComponentsApi::class)
 * @KeliverAppComponent
 * @Composable
 * fun SectionCard(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) { … }
 * ```
 *
 * The function must be a public top-level `@Composable` function returning `Unit`, declared in
 * `commonMain` (the renderers are common code the Android host, the iOS host and the editor's canvas
 * call), whose parameters the generated API can carry (strings, numbers, booleans, Compose values such
 * as `Color` and `Dp`, event lambdas and `@Composable` slots). The plugin refuses anything else and
 * says why.
 *
 * @property drawingLayers the most drawing layers the function nests along one path down to its content,
 * counting 1 for each clip, `graphicsLayer`, `alpha`, rotation, scale or shadow, 2 for a `Surface`,
 * `Card` or `AnimatedVisibility`, and 3 for a `verticalScroll` or `horizontalScroll`, a lazy list or
 * grid, a pager or an `AnimatedContent` (so a Card around a clip around a scroll is 6), also for a layer
 * that exists only while it animates; docs/DEVICE_HOST.md, "Android's drawing thread", has a table with
 * the other widgets. When in doubt, take the higher number. Android draws a frame on a thread that ends
 * the app at about 215 nested layers, so the host weighs each component by this count (11 units a
 * layer, at least 14). Left out, it is 2: up to four real layers per level fit before that thread ends.
 * Write the number itself, 0 to 16. Once the lock records it, it may go down, never up
 * (docs/USAGE.md, "App components", says what to do for a component that was never released).
 */
@ExperimentalKeliverAppComponentsApi
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.SOURCE)
@MustBeDocumented
public annotation class KeliverAppComponent(val drawingLayers: Int = 2)

/**
 * App components are Keliver's own API, not Compose's, and are experimental until they are stable
 * (docs/MS4_PLAN.md, Q10): `@OptIn(ExperimentalKeliverAppComponentsApi::class)` where you annotate.
 */
@RequiresOptIn(
  message = "App components are Keliver's own API and experimental: they may change before they are stable.",
  level = RequiresOptIn.Level.ERROR,
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION, AnnotationTarget.ANNOTATION_CLASS)
public annotation class ExperimentalKeliverAppComponentsApi
