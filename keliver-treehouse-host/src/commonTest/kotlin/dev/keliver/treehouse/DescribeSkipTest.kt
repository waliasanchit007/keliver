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
@file:OptIn(KeliverFrameFoldApi::class)

package dev.keliver.treehouse

import kotlin.test.Test
import kotlin.test.assertEquals

/** A skip reason read in a debug log names the widget in words and keeps its first word (the recorder's fixed reason). */
class DescribeSkipTest {
  private val rules = testRecordingRules(
    notReplayableWidgetNames = mapOf(100_000_001 to "StyledText"),
    notReplayableModifierNames = mapOf(7 to "Blur"),
  )

  @Test fun aWidgetIsNamed() {
    assertEquals("notReplayable:widget:100000001 (StyledText, not @Replayable)", rules.describeSkip("notReplayable:widget:100000001"))
  }

  @Test fun aModifierIsNamed() {
    assertEquals("notReplayable:modifier:7 (Blur, not @Replayable)", rules.describeSkip("notReplayable:modifier:7"))
  }

  @Test fun anUnknownTagAndOtherReasonsComeBackAsTheyAre() {
    assertEquals("notReplayable:widget:5", rules.describeSkip("notReplayable:widget:5"))
    assertEquals("input", rules.describeSkip("input"))
    assertEquals("noFrameOrigin:3", rules.describeSkip("noFrameOrigin:3"))
    assertEquals("notReplayable:widget:x", rules.describeSkip("notReplayable:widget:x"))
  }
}
