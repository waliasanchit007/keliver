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
package dev.keliver.portaldevice

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OverlayDecisionTest {
  private val a = DIGEST_BASE + 11
  private val b = DIGEST_BASE + 22

  @Test fun sameDigestMeansCaughtUp() = assertFalse(shouldOverlay(liveVersion = 9, liveDigest = a, compiled = a))

  @Test fun anEditOverlaysUntilABundleFromTheSameTextArrives() {
    assertTrue(shouldOverlay(9, liveDigest = b, compiled = a))
    assertFalse(shouldOverlay(9, liveDigest = b, compiled = b))
  }

  /** An OLD bundle (older text) must never hide a newer live edit, whatever the version numbers say. */
  @Test fun anOldBundleNeverHidesANewerEdit() = assertTrue(shouldOverlay(liveVersion = 1, liveDigest = b, compiled = a))

  @Test fun anEditAndItsUndoDoNotOverlay() = assertFalse(shouldOverlay(liveVersion = 7, liveDigest = a, compiled = a))

  @Test fun aDocumentAheadOfItsFileOverlaysWhateverTheBundle() = assertTrue(shouldOverlay(3, liveDigest = -1, compiled = a))

  @Test fun aLegacyStampIsComparedByVersion() {
    assertFalse(shouldOverlay(liveVersion = 4, liveDigest = a, compiled = 4))
    assertTrue(shouldOverlay(liveVersion = 5, liveDigest = a, compiled = 4))
  }

  @Test fun aRelayWithoutADigestIsComparedByVersion() {
    assertTrue(shouldOverlay(5, null, 4))
    assertFalse(shouldOverlay(4, null, 4))
  }
}
