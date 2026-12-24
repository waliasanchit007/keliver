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
@file:OptIn(dev.keliver.RedwoodCodegenApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.layout.ContentScale
import dev.keliver.compose.foundation.layout.HorizontalArrangementCodec
import dev.keliver.compose.ui.layout.ContentScaleCodec
import dev.keliver.compose.ui.semantics.RoleCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.JsonPrimitive

/** A default drawn in place of a name this host does not know is reported once; an unknown role is no role. */
class UnknownNamesAreReportedTest {
  private val reported = mutableListOf<String>()

  @Test fun unknownNamesAreReportedOnceEach() {
    val before = GeneratedMismatches.sink
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reported += it }
    try {
      repeat(2) {
        assertEquals(Arrangement.Start, HorizontalArrangementCodec.fromJson(JsonPrimitive("zzArrangement")).toCompose())
        assertEquals(ContentScale.Fit, ContentScaleCodec.fromJson(JsonPrimitive("zzScale")).toCompose())
      }
      assertNull(RoleCodec.fromJson(JsonPrimitive(-1)).toCompose())
    } finally {
      GeneratedMismatches.sink = before
      GeneratedMismatches.reset()
    }
    assertEquals(2, reported.size, reported.joinToString())
  }
}
