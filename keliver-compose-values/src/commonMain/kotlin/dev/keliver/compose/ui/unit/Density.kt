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
package dev.keliver.compose.ui.unit

/**
 * The guest's `androidx.compose.ui.unit.Density`: the receiver of a per-frame `Modifier.offset { … }` lambda (MS4-51b,
 * docs/COMPOSE_GENERATOR_DESIGN.md §37), so a same-source `offset { IntOffset(x, 0) }` compiles. **It has no members in
 * this version:** the guest does not know the host's font scale, and its density (`UiConfiguration.density`) does not yet
 * reach a modifier factory, so `density`, `toPx()` and `roundToPx()` inside the lambda do not compile rather than give a
 * value the host would not. Write the offset in pixels; the conversions are MS4-51b's remainder.
 */
public interface Density
