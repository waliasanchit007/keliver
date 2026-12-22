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
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.Create
import dev.keliver.protocol.PropertyChange
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * NF5 B4a: `CoreKeliverNavFrame` emits the retained container by hand (`RetainedStack`, so that an app without reveals sends
 * what it always did), which means a member added to `ExtraRetained` in the schema is never sent unless someone adds it there.
 * This pins what the emitter sends (properties and events 1 to 7, the `entries` children) against widget 502 in
 * `core-extras.lock.json`, over the real protocol, so that the day a member is added the test fails and says where to add it.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class)
class RetainedEmitterLockTest {
  private val lockMembers: Set<String> = run {
    val lock = Json.parseToJsonElement(File("../keliver-compose-generator/core-extras.lock.json").readText()).jsonObject
    lock.getValue("widgets").jsonObject.getValue("502").jsonObject.getValue("members").jsonObject.keys
  }

  /** The members as the lock names them, with property and event tags in one number space as the protocol has them. */
  private fun expected(members: Set<String>): Set<String> = members.map { m ->
    val (kind, tag) = m.split(":")
    if (kind == "children") "children:$tag" else "member:$tag"
  }.toSet()

  private fun sent(features: Set<String>): Set<String> {
    var result: Set<String> = emptySet()
    runComposeUiTest {
      val r = RevealRig(features = features)
      try {
        r.start(this)
        val changes = r.host.batches.flatten()
        val id = changes.filterIsInstance<Create>().first { it.tag.value == 10_000_502 }.id
        val members = changes.filterIsInstance<PropertyChange>().filter { it.widgetTag.value == 10_000_502 }.map { "member:${it.propertyTag.value}" }
        val children = changes.filterIsInstance<ChildrenChange>().filter { it.id == id }.map { "children:${it.tag.value}" }
        result = (members + children).toSet()
      } finally {
        r.host.close()
      }
    }
    return result
  }

  @Test
  fun theEmitterSendsEveryMemberOfExtraRetainedTheLockNamesAndNothingElse() {
    val want = expected(lockMembers)
    val got = sent(setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_2, KeliverHostFeatures.NAV_REVEAL_1))
    assertEquals(
      want,
      got,
      "CoreKeliverNavFrame's RetainedStack (keliver-nav-core-frame) must set every member of ExtraRetained, and the schema's " +
        "lock (core-extras.lock.json, widget 502) says: $lockMembers. A member added to ExtraRetained is never sent until you " +
        "add a `set(...) { recordChanged(); widget.<member>(it) }` for it to RetainedStack (under `if (wire != null)` if it is " +
        "the reveal's, else always) and a parameter to HostStack/RevealStack if the guest has to supply it.",
    )
  }

  @Test
  fun anAppWithoutRevealsSendsOnlyTheMembersUpToLevelFive() {
    val got = sent(setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_2))
    assertEquals(setOf("member:1", "member:2", "children:1"), got, "what an app without reveals always sent")
  }
}
