/*
 * Copyright (C) 2027 Keliver contributors.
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
@file:OptIn(ExperimentalKeliverHostFeaturesApi::class, InternalCallApi::class, InternalComposeApi::class, KeliverGeneratedApi::class)

package dev.keliver.compose.internal

import androidx.compose.runtime.Composer
import androidx.compose.runtime.InternalComposeApi
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.foundation.text.TextAutoSize
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.WireMismatches

private const val NO_AUTO_SIZE =
  "`autoSize` needs the host feature ${KeliverHostFeatures.TEXT_AUTO_SIZE_1}, which this host has not declared; " +
    "it is not sent, so the text keeps its style's size"

/**
 * [style] with [autoSize] inside it (docs/COMPOSE_GENERATOR_DESIGN.md §61), and [style] itself without one, or when the host has not declared
 * [KeliverHostFeatures.TEXT_AUTO_SIZE_1]: it would not read it. [base] is what the widget draws with when [style] is null (not sent); a
 * null one is `LocalTextStyle`'s, made here only. Not a composable, as `atThisPlace` is not: nearly every text has no [autoSize], and for it
 * nothing is looked up or made. The generated stubs call this.
 */
public fun carryAutoSize(style: TextStyle?, autoSize: TextAutoSize?, base: TextStyle?, here: Composer): TextStyle? {
  if (autoSize == null) return style
  if (KeliverHostFeatures.TEXT_AUTO_SIZE_1 !in here.consume(LocalHostFeatures)) {
    WireMismatches.report(NO_AUTO_SIZE)
    return style
  }
  return (style ?: base ?: TextStyle.reference("LocalTextStyle")).carrying("autoSize", autoSize.call.toJson())
}
