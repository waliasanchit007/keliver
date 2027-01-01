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
package dev.keliver.compose.wire

import dev.keliver.compose.ui.graphics.MAX_GRADIENT_COORDINATE
import dev.keliver.compose.ui.graphics.vector.ImageVectorCodec
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/**
 * The limits of this module's decoders that refuse or cut a guest's value, as HostLimitsAreNeverLoweredTest (in
 * keliver-compose-core-composeui) holds the host's: never lowered after 0.5.0 (docs/COMPATIBILITY_RULES.md, "The protocol"). They
 * are internal, so they are checked here. Raising one leaves this test green.
 */
class ValueLimitsAreNeverLoweredTest {
  @Test fun anIconAReleasedHostDraws() {
    neverLower("ImageVectorCodec.MAX_NODES", ImageVectorCodec.MAX_NODES, 1_000)
    neverLower("ImageVectorCodec.MAX_DEPTH", ImageVectorCodec.MAX_DEPTH, 32)
    neverLower("ImageVectorCodec.MAX_PATH_TEXT", ImageVectorCodec.MAX_PATH_TEXT, 100_000)
    neverLower("ImageVectorCodec.MAX_GRADIENT_COLORS", ImageVectorCodec.MAX_GRADIENT_COLORS, 1_000)
  }

  @Test fun aGradientAReleasedHostDraws() {
    assertTrue(MAX_GRADIENT_COORDINATE >= 1e9f, "MAX_GRADIENT_COORDINATE is $MAX_GRADIENT_COORDINATE; hosts since 0.5.0 take 1e9")
  }

  /** Since 0.5.1, the first release that follows a moving drawing. */
  @Test fun aMovingDrawingAReleasedHostDraws() {
    neverLower("RecordedDrawForm.MAX_INPUTS", RecordedDrawForm.MAX_INPUTS, 16, since = "0.5.1")
    neverLower("RecordedDrawForm.MAX_PARTS", RecordedDrawForm.MAX_PARTS, 16, since = "0.5.1")
    neverLower("RecordedDrawForm.MAX_PIECES", RecordedDrawForm.MAX_PIECES, 512, since = "0.5.1")
    neverLower("RecordedDrawForm.MAX_MOVES", RecordedDrawForm.MAX_MOVES, 10_000, since = "0.5.1")
  }

  /** The wire's reader (kotlinx.serialization's Json, docs/KNOWN_BUGS.md U92) takes 400 levels of nesting; an update must not take fewer. */
  @Test fun aTextAsDeepAsAReleasedHostReads() {
    Json.parseToJsonElement("[".repeat(400) + "]".repeat(400))
  }

  private fun neverLower(name: String, now: Int, released: Int, since: String = "0.5.0") =
    assertTrue(now >= released, "$name is $now; hosts since $since take $released, and bundles on phones may need it")
}
