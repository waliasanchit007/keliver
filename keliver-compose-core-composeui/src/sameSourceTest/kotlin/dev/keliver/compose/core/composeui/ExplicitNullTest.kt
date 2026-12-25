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

import dev.keliver.compose.core.composeui.explicitnull.guest.explicitNulls as guestExplicitNulls
import dev.keliver.compose.core.composeui.explicitnull.native.explicitNulls as nativeExplicitNulls
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * MS4-08 (design §5, case 3): a nullable parameter whose default only the host knows. Left out, an explicit `null` and a value are three
 * different pictures in native Compose, and the guest draws each of them: 0 differing pixels and the same semantics.
 */
class ExplicitNullTest {
  @Test fun leftOutAnExplicitNullAndAValueEachDrawWhatNativeComposeDraws() {
    assertEquals(nativeExplicitNulls.map { it.id }, guestExplicitNulls.map { it.id })
    val problems = mutableListOf<String>()
    val pictures = nativeExplicitNulls.mapIndexed { i, native ->
      val o = renderPair(i, native, guestExplicitNulls[i], artifacts = "ms4-08")
      if (!o.drew) problems += "${native.id}: native drew nothing"
      if (o.pixels != 0) problems += "${native.id}: ${o.pixels} differing pixels"
      if (o.nativeSemantics != o.guestSemantics) problems += "${native.id}: the semantics differ"
      native.id to o.nativeHash
    }
    // Within one widget every case is its own picture: a sample whose null looked like the default would prove nothing.
    for ((widget, cases) in pictures.groupBy { it.first.substringBefore('#') }) {
      if (cases.map { it.second }.toSet().size != cases.size) problems += "$widget: two of its cases draw the same native picture"
    }
    assertEquals(emptyList(), problems)
  }
}
