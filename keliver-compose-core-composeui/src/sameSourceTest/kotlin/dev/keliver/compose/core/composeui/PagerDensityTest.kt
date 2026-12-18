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

import androidx.compose.ui.test.ExperimentalTestApi
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpus as guestCorpus
import dev.keliver.compose.core.composeui.samples.native.generatedCorpus as nativeCorpus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * U66 (MS4-05c): the corpus's pager samples at a window density of 2 (a device's), where the Android golden run saw the guest
 * leave a placeholder where page 2 belongs. The same pair is rendered at density 1 (which has always been equal) and 2.
 */
@OptIn(ExperimentalTestApi::class)
class PagerDensityTest {
  private val pagers = listOf("HorizontalPager(", "VerticalPager(")

  @Test fun pagersDrawAndDescribeThemselvesAtDensityTwoAsNativeDoes() {
    if (!corpusEnabled()) return
    val problems = mutableListOf<String>()
    var rendered = 0
    for (density in listOf(1f, 2f)) {
      for (i in nativeCorpus.indices) {
        val id = nativeCorpus[i].id
        if (pagers.none { id.startsWith(it) }) continue
        rendered++
        val o = renderPair(i, nativeCorpus[i], guestCorpus[i], artifacts = "pager-density-${density.toInt()}", density = density, guestDensity = 1f)
        if (o.pixels != 0) problems += "$id at density $density: ${o.pixels} differing pixels"
        val semantics = SemanticsOracle.difference(o.nativeSemantics, o.guestSemantics)
        if (semantics.isNotEmpty()) problems += "$id at density $density: semantics differ: $semantics"
      }
    }
    assertTrue(rendered >= 4, "the horizontal and the vertical pager's defaults and explicit samples, at both densities")
    assertEquals(emptyList(), problems)
  }
}
