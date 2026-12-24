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
package dev.keliver.tooling.codegen

import assertk.assertThat
import assertk.assertions.contains
import dev.keliver.schema.Property
import dev.keliver.schema.Report
import dev.keliver.schema.Schema
import dev.keliver.schema.Widget
import dev.keliver.tooling.schema.parseTestSchema
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolHostGenerationTest {
  @Schema(
    [
      EventWidget::class,
    ],
  )
  interface EventSchema

  @Schema(
    [
      NoEventWidget::class,
    ],
  )
  interface NoEventSchema

  @Widget(1)
  data class EventWidget(
    @Property(1) val onEvent: () -> Unit,
  )

  @Widget(1)
  data class NoEventWidget(
    @Property(1) val text: String?,
  )

  @Test fun detachedNodesStopSendingEvents() {
    val schema = parseTestSchema(EventSchema::class).schema
    val generated = generateProtocolNode(schema, schema, schema.widgets.single()).toString()

    assertThat(generated).contains("if (eventState.attached) {")
    assertThat(generated).contains("eventSink.sendEvent(GeneratedUiEvent(node.id, EventTag(1), null, null, null))")
    assertThat(generated).contains("OnEvent(this, eventSink, eventState)::invoke")
    assertThat(generated).contains("private val node: ProtocolNode<*>")
    assertThat(generated).contains("eventState.attached = enabled")
    assertThat(generated).contains("setEventGateEnabled(false)")
    assertTrue(generated.indexOf("setEventGateEnabled(false)") < generated.indexOf("_widget = null"))
  }

  @Schema(
    [
      ReportWidget::class,
    ],
  )
  interface ReportSchema

  @Widget(1)
  data class ReportWidget(
    @Property(1) @Report val viewport: (Int, Int) -> Unit,
    @Property(2) val onPick: (Int) -> Unit,
  )

  /** The host's queue keeps only the newest undelivered `@Report` event; what the user did is always delivered. */
  @Test fun aReportEventSaysSoAndAUserEventDoesNot() {
    val schema = parseTestSchema(ReportSchema::class).schema
    val generated = generateProtocolNode(schema, schema, schema.widgets.single()).toString()

    val viewport = generated.substringAfter("class Viewport(").substringBefore("class OnPick(")
    assertThat(viewport).contains("report = true")
    assertFalse(generated.substringAfter("class OnPick(").contains("report = true"))
  }

  @Test fun nodesWithoutEventsDoNotGenerateAnEventGateOverride() {
    val schema = parseTestSchema(NoEventSchema::class).schema
    val generated = generateProtocolNode(schema, schema, schema.widgets.single()).toString()

    assertFalse(generated.contains("setEventGateEnabled"))
  }
}
