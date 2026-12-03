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

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import dev.keliver.compose.ui.graphics.vector.ImageVector as GuestImageVector
import java.util.concurrent.CountDownLatch
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** MS4-19: the host looks a guest's icon up in the installed icon groups; an unknown one is a placeholder and one report. */
class IconRegistryTest {
  private val reports = mutableListOf<String>()
  private val oldSink = GeneratedMismatches.sink

  @BeforeTest fun before() {
    IconRegistry.reset()
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reports += it }
  }

  @AfterTest fun after() {
    IconRegistry.reset()
    GeneratedMismatches.sink = oldSink
    GeneratedMismatches.reset()
  }

  @Test fun theFirstGroupThatHasTheNameAnswers() {
    IconRegistry.install(
      listOf(
        IconResolver { if (it == "Filled.Close") Icons.Filled.Close else null },
        IconResolver { if (it == "Filled.Search") Icons.Filled.Search else null },
      ),
    )
    assertSame(Icons.Filled.Close, IconRegistry.resolve("Filled.Close"))
    assertSame(Icons.Filled.Search, IconRegistry.resolve("Filled.Search"))
    assertNull(IconRegistry.resolve("Filled.History"))
    assertEquals(emptyList(), reports, "resolving does not report; drawing does")
  }

  @Test fun anUnknownIconDrawsThePlaceholderAndIsReportedOnce() {
    IconRegistry.install(listOf(IconResolver { if (it == "Filled.Close") Icons.Filled.Close else null }))
    val known = GuestImageVector("Filled.Close").toCompose()
    assertSame(Icons.Filled.Close, known)
    assertEquals(emptyList(), reports)

    repeat(3) { assertSame(Icons.Filled.Info, GuestImageVector("Filled.History").toCompose(), "the placeholder") }
    assertEquals(listOf("icon Filled.History: not in this host's icon groups; a placeholder instead"), reports, "one report for three draws")

    assertSame(Icons.Filled.Info, GuestImageVector("Filled.Receipt").toCompose())
    assertEquals(2, reports.size, "another name, another report")
  }

  @Test fun aHostWithNoIconGroupDrawsThePlaceholderForEveryIcon() {
    IconRegistry.install(emptyList())
    assertSame(Icons.Filled.Info, GuestImageVector("Filled.Close").toCompose())
    assertEquals(1, reports.size)
  }

  @Test fun aSecondInstallationWithDifferentGroupsIsRefusedOnceAndTheFirstIsKept() {
    val first = IconResolver { if (it == "Filled.Close") Icons.Filled.Close else null }
    IconRegistry.install(listOf(first))
    IconRegistry.install(listOf(first)) // the same groups: silent
    assertEquals(emptyList(), reports)
    repeat(2) { IconRegistry.install(listOf(IconResolver { Icons.Filled.Search })) }
    assertEquals(1, reports.size, "reported once")
    assertTrue("one widget system per process" in reports.single())
    assertSame(Icons.Filled.Close, IconRegistry.resolve("Filled.Close"))
    assertNull(IconRegistry.resolve("Filled.Search"), "the second installation did not take")
  }

  @Test fun concurrentInstallationsKeepOneGroupAndRefuseTheOther() {
    val readyGate = CountDownLatch(2)
    val startGate = CountDownLatch(1)
    val installers = listOf(
      IconResolver { if (it == "Filled.Close") Icons.Filled.Close else null },
      IconResolver { if (it == "Filled.Search") Icons.Filled.Search else null },
    ).map { resolver ->
      Thread {
        readyGate.countDown()
        startGate.await()
        IconRegistry.install(listOf(resolver))
      }.apply { start() }
    }

    readyGate.await()
    startGate.countDown()
    installers.forEach { it.join() }

    val resolvedCount = listOf("Filled.Close", "Filled.Search").count { IconRegistry.resolve(it) != null }
    assertEquals(1, resolvedCount, "only one concurrent installation is kept")
    assertEquals(1, reports.size, "the refused installation is reported once")
  }

  @Test fun resetForgetsTheInstallation() {
    IconRegistry.install(listOf(IconResolver { Icons.Filled.Close }))
    IconRegistry.reset()
    assertNull(IconRegistry.resolve("Filled.Close"))
    IconRegistry.install(listOf(IconResolver { Icons.Filled.Search }))
    assertSame(Icons.Filled.Search, IconRegistry.resolve("anything"))
  }
}
