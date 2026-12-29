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
package dev.keliver.schema

import kotlin.annotation.AnnotationRetention.RUNTIME
import kotlin.annotation.AnnotationTarget.CLASS

/**
 * How many drawing layers the host's code for this [Widget] or [Modifier] nests on a path: for a widget, around the content of its
 * children (its most layered slot); for a modifier, one element's. A layer is what Compose draws into a layer of its own (a
 * `graphicsLayer`, a `clip`, a `Surface`, a child placed with a layer): Android draws such layers inside each other on its drawing
 * thread, whose stack (about 1 MB, not the app's) ends the process at about 215 nested layers.
 *
 * The host weighs a path by it (`TreeWeights` in keliver-protocol-host): a widget weighs the larger of 14 and 11 per layer, a
 * modifier element 11 per layer, and 3 when it makes none. Count a layer that exists only in some state (while an animation
 * runs, at an elevation above 0) as always there. Without the annotation a member makes none: declare it on every widget and
 * modifier whose host code makes a layer, or a guest can nest more layers than the drawing thread holds. `count` 0 says that a
 * member was reviewed and makes none; at most 16. Declare it before the member's first release: a released host's weights are
 * never raised (docs/COMPATIBILITY_RULES.md), so a count added later would refuse trees that released hosts take.
 *
 * ```
 * @DrawingLayers(1) // Modifier.clip
 * @Modifier(5)
 * data class Clip(val shape: Shape)
 * ```
 */
@Retention(RUNTIME)
@Target(CLASS)
public annotation class DrawingLayers(val count: Int)
