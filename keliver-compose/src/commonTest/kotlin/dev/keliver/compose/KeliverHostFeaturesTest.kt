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
package dev.keliver.compose

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isTrue
import kotlin.test.Test

@OptIn(ExperimentalKeliverHostFeaturesApi::class)
class KeliverHostFeaturesTest {
  @Test
  fun everyNameIsAFeatureAtALevel() {
    for (name in KeliverHostFeatures.all) {
      assertThat(Regex("""keliver(\.[a-z][A-Za-z0-9]*)+@[1-9][0-9]*""").matches(name), name).isTrue()
    }
  }

  @Test
  fun everyRequirementIsAFeatureKeliverDefines() {
    for ((feature, required) in KeliverHostFeatures.requirements) {
      for (name in required) {
        assertThat(name in KeliverHostFeatures.all, "$feature requires $name").isTrue()
      }
    }
  }

  @Test
  fun noFeatureRequiresItself() {
    for ((feature, required) in KeliverHostFeatures.requirements) {
      assertThat(feature in required, feature).isEqualTo(false)
    }
  }

  @Test
  fun todaysFeaturesRequireNothing() {
    assertThat(KeliverHostFeatures.missingRequirements(KeliverHostFeatures.all)).isEmpty()
    assertThat(KeliverHostFeatures.missingRequirements(setOf(KeliverHostFeatures.PRESS_1))).isEmpty()
  }

  /** MS4-23: a group's renderers at level 3 declare levels 1 to 3, as H0 asks of every feature. */
  @Test
  fun aGeneratedGroupDeclaresEveryLevelUpToItsOwn() {
    assertThat(KeliverHostFeatures.compose("10", 3)).isEqualTo(setOf("keliver.compose.10@1", "keliver.compose.10@2", "keliver.compose.10@3"))
    assertThat(KeliverHostFeatures.compose("values", 1)).isEqualTo(setOf("keliver.compose.values@1"))
    // MS4-23 (design §33.2): core's hand-written extras have a level of their own.
    assertThat(KeliverHostFeatures.compose("extras", 2)).isEqualTo(setOf("keliver.compose.extras@1", "keliver.compose.extras@2"))
    for (name in KeliverHostFeatures.compose("100", 2) + KeliverHostFeatures.compose("values", 4) + KeliverHostFeatures.compose("extras", 1)) {
      assertThat(KeliverHostFeatures.isComposeLevel(name), name).isTrue()
    }
    for (bad in listOf("keliver.compose.core@1", "keliver.compose.10@0", "keliver.compose.010@1", "keliver.compose.2001@1", "keliver.compose.10", "keliver.compose.10@", "keliver.focus@1", "keliver.compose.extra@1", "keliver.compose.extras@0")) {
      assertThat(KeliverHostFeatures.isComposeLevel(bad), bad).isEqualTo(false)
    }
    // Not a feature Keliver lists: the levels come from each group's generated constants.
    assertThat(KeliverHostFeatures.all.none { KeliverHostFeatures.isComposeLevel(it) }).isTrue()
    assertFailure { KeliverHostFeatures.compose("core", 1) }.isInstanceOf<IllegalArgumentException>()
    assertFailure { KeliverHostFeatures.compose("10", 0) }.isInstanceOf<IllegalArgumentException>()
  }

  /** NF5 B4a (design 3.2, I8): the reveal feature is defined, and requires the container's entry states. */
  @Test
  fun theRevealFeatureRequiresTheRetainedContainer2() {
    assertThat(KeliverHostFeatures.NAV_REVEAL_1).isEqualTo("keliver.nav.reveal@1")
    assertThat(KeliverHostFeatures.requirements.getValue(KeliverHostFeatures.NAV_REVEAL_1))
      .isEqualTo(setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_2))
    assertThat(KeliverHostFeatures.missingRequirements(setOf(KeliverHostFeatures.NAV_REVEAL_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_1)))
      .isEqualTo(mapOf(KeliverHostFeatures.NAV_REVEAL_1 to setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_2)))
    assertThat(KeliverHostFeatures.missingRequirements(setOf(KeliverHostFeatures.NAV_REVEAL_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_2))).isEmpty()
  }

  /** As `keliver.nav.reveal@1` requires `keliver.nav.retainedContainer@2` (design 3.2, I8). */
  @Test
  fun aFeatureWithoutWhatItRequiresIsReported() {
    val requirements = mapOf(
      "keliver.a@2" to emptySet(),
      "keliver.b@1" to setOf("keliver.a@2"),
    )
    assertThat(KeliverHostFeatures.missingRequirements(setOf("keliver.b@1"), requirements))
      .isEqualTo(mapOf("keliver.b@1" to setOf("keliver.a@2")))
    assertThat(KeliverHostFeatures.missingRequirements(setOf("keliver.b@1", "keliver.a@2"), requirements)).isEmpty()
    assertThat(KeliverHostFeatures.missingRequirements(setOf("keliver.a@2", "app.own@1"), requirements)).isEmpty()
  }
}
