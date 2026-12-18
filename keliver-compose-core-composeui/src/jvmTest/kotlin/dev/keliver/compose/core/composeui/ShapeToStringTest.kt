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
package dev.keliver.compose.core.composeui

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import androidx.compose.foundation.shape.CornerSize as NativeCornerSize
import androidx.compose.foundation.shape.RoundedCornerShape as NativeRoundedCornerShape
import dev.keliver.compose.foundation.shape.CornerSize as GuestCornerSize
import dev.keliver.compose.foundation.shape.RoundedCornerShape as GuestRoundedCornerShape
import dev.keliver.compose.ui.unit.dp as guestDp

/**
 * MS4-05c: the text of the shape values a sample can print (`"$shape"`) is Compose's, in the guest mirror. A theme shape's
 * reference prints the shape it resolves to once the host's snapshot has it (the Google sample `ThemeShapeSample`); the JVM
 * and Kotlin/JS agree for integral sizes only (`Wire.kt`, `toComposeString`).
 */
class ShapeToStringTest {
  @Test fun aRoundedShapeOfDpSizesPrintsAsCompose() {
    assertEquals(NativeRoundedCornerShape(8.dp).toString(), GuestRoundedCornerShape(8.guestDp).toString())
    assertEquals(NativeRoundedCornerShape(4.dp, 8.dp, 12.dp, 16.dp).toString(), GuestRoundedCornerShape(4.guestDp, 8.guestDp, 12.guestDp, 16.guestDp).toString())
    assertEquals(NativeRoundedCornerShape(0.dp).toString(), GuestRoundedCornerShape(0.guestDp).toString())
  }

  @Test fun aPercentShapePrintsAsCompose() {
    assertEquals(NativeRoundedCornerShape(50).toString(), GuestRoundedCornerShape(50).toString())
    assertEquals(NativeCornerSize(25).toString(), GuestCornerSize(25).toString())
  }

  @Test fun aDpCornerPrintsAsCompose() {
    assertEquals(NativeCornerSize(8.dp).toString(), GuestCornerSize(8.guestDp).toString())
  }
}
