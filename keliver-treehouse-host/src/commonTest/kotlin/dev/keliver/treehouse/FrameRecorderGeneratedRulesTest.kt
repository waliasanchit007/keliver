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
@file:OptIn(KeliverFrameFoldApi::class, KeliverFrameWidgetApi::class)

package dev.keliver.treehouse

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEmpty
import assertk.assertions.isTrue
import dev.keliver.Modifier
import dev.keliver.compose.root.protocol.host.KeliverComposeFrameRules as Generated
import dev.keliver.protocol.Change
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.host.UiEvent
import dev.keliver.protocol.host.UiEventSink
import dev.keliver.widget.FrameOrigin
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.Widget
import kotlin.test.AfterTest
import kotlin.test.Test
import okio.FileSystem

private class OriginWidget(override var atOrigin: Boolean) :
  Widget<Any>,
  FrameOrigin {
  override val value: Any get() = this
  override var modifier: Modifier = Modifier
}

/**
 * NF5 A3c: the recorder builds its rules from the generated `<Schema>FrameRules` of the root (the
 * product groups' union; MS4-40 S4), with no hand-copied list. The frame is the group's own tags, so a tag the schema
 * calls replayable is recorded and a tag it does not is refused, whatever number it has.
 */
class FrameRecorderGeneratedRulesTest {
  private val parent = scratchDirectory()
  private val dir = parent / "frames"

  @AfterTest fun cleanUp() {
    FileSystem.SYSTEM.deleteRecursively(parent, mustExist = false)
  }

  private val rules = productRecordingRules()

  private fun recorder(hosted: Map<Int, Widget<*>>): FrameRecorder {
    val store = FrameStore(FileSystem.SYSTEM, dir, "build-1", FakeFrameClock(), SequentialRandom().bytes)
    store.session("user-1")
    return FrameRecorder(
      rules = rules,
      store = store,
      cacheName = CACHE,
      key = { baseKey },
      widgets = { hosted },
      entryPolicy = HiddenEntryPolicy.NothingHidden,
      navigation = RetainedNavigation.NeverNavigated,
      contentVisible = { true },
      writer = FrameWriteExecutor.Inline,
    ).also { it.listeningProvided() }
  }

  private fun feed(recorder: FrameRecorder, vararg changes: Change) {
    recorder.onBatch(changes.toList()) {}
    recorder.laidOut()
  }

  private fun markedRoot(tag: Int) = arrayOf(
    create(1, tag),
    modifier(1, cachedFrameElement("whole", true)),
    addRoot(1),
  )

  @Test fun theGeneratedListsReachTheFoldRules() {
    assertThat(Generated.replayableWidgets).isNotEmpty()
    assertThat(Generated.atOriginWidgets).isNotEmpty()
    val fold = rules.foldRules()
    assertThat(fold.replayableWidgets).isEqualTo(Generated.replayableWidgets)
    assertThat(fold.replayableModifiers).isEqualTo(Generated.replayableModifiers)
    assertThat(fold.textWidgetProperties).isEqualTo(Generated.textWidgetProperties)
    assertThat(fold.neverCachedWidgetProperties).isEqualTo(Generated.neverCachedWidgetProperties)
    // Every list of the generated object, so one the wiring forgets fails here.
    assertThat(fold.neverCachedModifierProperties).isEqualTo(Generated.neverCachedModifierProperties)
    assertThat(fold.textModifierProperties).isEqualTo(Generated.textModifierProperties)
    assertThat(fold.urlWidgetProperties).isEqualTo(Generated.urlWidgetProperties)
    assertThat(fold.urlModifierProperties).isEqualTo(Generated.urlModifierProperties)
    assertThat(fold.positionKeyWidgetProperties).isEqualTo(Generated.positionKeyWidgetProperties)
    assertThat(fold.positionKeyModifierProperties).isEqualTo(Generated.positionKeyModifierProperties)
    assertThat(fold.knownWidgetProperties).isEqualTo(Generated.knownWidgetProperties)
    assertThat(fold.knownModifierProperties).isEqualTo(Generated.knownModifierProperties)
    assertThat(fold.textPathWidgetProperties).isEqualTo(Generated.textPathWidgetProperties)
    assertThat(fold.textPathModifierProperties).isEqualTo(Generated.textPathModifierProperties)
    // The recorder's own list (not a fold rule).
    assertThat(rules.reportEvents).isEqualTo(Generated.reportEvents)
    assertThat(Generated.reportEvents).isNotEmpty()
  }

  @Test fun theGatesImageUrlsAndListKeysAreClassified() {
    // GenAsyncImage's model is a URL; the hand-written lazy item and retained entry keys are position keys.
    assertThat(Generated.urlWidgetProperties.values.flatten()).isNotEmpty()
    assertThat(Generated.urlWidgetProperties.keys.all { it in Generated.replayableWidgets }).isTrue()
    assertThat(Generated.positionKeyWidgetProperties.size).isEqualTo(2) // ExtraLazyItem, ExtraRetainedEntry
    // Every replayable widget knows its tags, and none is empty-handed about a text property.
    assertThat(Generated.knownWidgetProperties.keys).isEqualTo(Generated.replayableWidgets)
    for ((tag, text) in Generated.textWidgetProperties) {
      assertThat(Generated.knownWidgetProperties.getValue(tag).containsAll(text)).isTrue()
    }
  }

  @Test fun aReplayableTagOfTheSchemaIsRecorded() {
    val tag = Generated.replayableWidgets.first { it !in Generated.atOriginWidgets }
    val recorder = recorder(emptyMap())
    feed(recorder, *markedRoot(tag))
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
  }

  @Test fun aTagTheSchemaDoesNotListIsRefused() {
    val tag = (Generated.replayableWidgets.max() + 1000)
    val recorder = recorder(emptyMap())
    feed(recorder, *markedRoot(tag))
    assertThat((recorder.recording as FrameRecording.Skipped).reason).isEqualTo("notReplayable:widget:$tag")
  }

  @Test fun aScrollingTagOfTheSchemaNeedsFrameOrigin() {
    val tag = Generated.atOriginWidgets.first { it in Generated.replayableWidgets }

    val without = recorder(emptyMap())
    feed(without, *markedRoot(tag))
    assertThat((without.recording as FrameRecording.Skipped).reason).isEqualTo("noFrameOrigin:$tag")

    val scrolled = recorder(mapOf(1 to OriginWidget(atOrigin = false)))
    feed(scrolled, *markedRoot(tag))
    assertThat((scrolled.recording as FrameRecording.Skipped).reason).isEqualTo("notAtOrigin")

    val atOrigin = recorder(mapOf(1 to OriginWidget(atOrigin = true)))
    feed(atOrigin, *markedRoot(tag))
    assertThat(atOrigin.recording is FrameRecording.Written).isTrue()
  }

  /**
   * NF5 A5, precondition 4: the generated rules list a lazy list's reports (`@Report`: its viewport and
   * its scroll fields), so the recorder, given the rules alone (no hand list), does not count them as
   * input; any other event of the same widget (its modifiers' events, tag 1000) still is.
   */
  @Test fun aListsGeneratedReportsAreNotInput() {
    val list = Generated.reportEvents.keys.first { it in Generated.atOriginWidgets && it in Generated.replayableWidgets }
    val reports = Generated.reportEvents.getValue(list)
    assertThat(reports.isNotEmpty()).isTrue()
    for ((event, written) in reports.map { it to true } + (MODIFIER_EVENT to false)) {
      val recorder = recorder(mapOf(1 to OriginWidget(atOrigin = true)))
      val sink = recorder.eventSink(UiEventSink { })
      recorder.onBatch(listOf(create(1, list), modifier(1, cachedFrameElement("whole", false)), addRoot(1))) {}
      sink.sendEvent(TagEvent(1, event))
      feed(recorder, modifier(1, cachedFrameElement("whole", true)))
      val outcome = recorder.recording
      if (written) {
        assertThat(outcome is FrameRecording.Written).isTrue()
      } else {
        assertThat((outcome as FrameRecording.Skipped).reason).isEqualTo("input")
      }
    }
  }

  private class TagEvent(val id: Int, val tag: Int) : UiEvent {
    override fun toProtocol() = Event(Id(id), EventTag(tag), emptyList())
  }

  private companion object {
    /** Every generated widget's event for its modifiers' events (`modifierEvent`): input. */
    const val MODIFIER_EVENT = 1000
  }
}
