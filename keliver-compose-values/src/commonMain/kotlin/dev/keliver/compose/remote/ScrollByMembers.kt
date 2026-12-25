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
package dev.keliver.compose.remote

import dev.keliver.compose.wire.KeliverGeneratedApi

/**
 * The command tags of `scrollBy` and `animateScrollBy`, which the host runs itself on any `ScrollableState` (a list, a grid, a
 * pager, a `ScrollState`). Above every lock tag, so no class's own member collides with them.
 */
@KeliverGeneratedApi
public object ScrollByMembers {
  public const val SCROLL_BY: Int = 100_001
  public const val ANIMATE_SCROLL_BY: Int = 100_002
}
