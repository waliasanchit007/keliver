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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.foundation.gestures

import dev.keliver.compose.foundation.lazy.LazyListState
import dev.keliver.compose.foundation.text.input.LazyListStateMembers
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * As Compose's `ScrollableState.scrollBy` for a list: the host scrolls by [value] px and returns what it consumed, when it has.
 * It works while the list is composed (as every command of a state); the list's position is current when it returns.
 */
public suspend fun LazyListState.scrollBy(value: Float): Float = command(LazyListStateMembers.ScrollBy, value)

/** As [scrollBy], animated by the host with Compose's default spring (there is no `animationSpec` parameter). */
public suspend fun LazyListState.animateScrollBy(value: Float): Float = command(LazyListStateMembers.AnimateScrollBy, value)

private suspend fun LazyListState.command(member: Int, value: Float): Float =
  remote.call(member, buildJsonObject { put("value", JsonPrimitive(value)) }).jsonPrimitive.float
