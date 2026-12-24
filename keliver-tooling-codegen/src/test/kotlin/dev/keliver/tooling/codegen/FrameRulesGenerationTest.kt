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

import assertk.all
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.doesNotContain
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dev.keliver.layout.RedwoodLayout
import dev.keliver.schema.AtOrigin
import dev.keliver.schema.BlocksFrameWhenTrue
import dev.keliver.schema.Children
import dev.keliver.schema.Modifier
import dev.keliver.schema.NeverCached
import dev.keliver.schema.NotData
import dev.keliver.schema.PositionKey
import dev.keliver.schema.Property
import dev.keliver.schema.Replayable
import dev.keliver.schema.Report
import dev.keliver.schema.Schema
import dev.keliver.schema.Schema.Dependency
import dev.keliver.schema.StyleToken
import dev.keliver.schema.TextPaths
import dev.keliver.schema.Url
import dev.keliver.schema.Widget
import dev.keliver.tooling.schema.parseTestSchema
import org.junit.Test

/** NF5 A1: `<Schema>FrameRules` and its review list (docs/SHOW_BEFORE_COMPUTE.md 2.4). */
class FrameRulesGenerationTest {
  @Schema(
    members = [Label::class, Feed::class, Popup::class, Pad::class, Tap::class, ScrollY::class],
    dependencies = [Dependency(1, RedwoodLayout::class)],
  )
  interface Frames

  data class Span(val text: String, val weight: Int)
  enum class Tone { Plain, Loud }
  sealed interface Badge {
    data class Count(val n: Int) : Badge
    data class Named(val name: String) : Badge
  }
  sealed interface Shade {
    data class Grey(val level: Int) : Shade
    data object None : Shade
  }
  abstract class Outline

  @Replayable
  @Widget(1)
  data class Label(
    @Property(1) val text: String,
    @Property(2) val spans: List<Span>,
    @Property(3) @StyleToken val icon: String,
    @Property(4) @NotData val size: Int,
    @Property(5) val count: Int,
    @Property(6) val tone: Tone,
    @Property(7) val badge: Badge,
    @Property(8) @NotData val shade: Shade,
    @Property(9) @NeverCached val secret: Long?,
    @Property(10) val onClick: () -> Unit,
    @Property(11) val outline: Outline,
    @Property(12) @Url val url: String?,
    @Property(13) @PositionKey val key: String?,
    @Property(14) @TextPaths("[].text") val rows: List<Span>,
  )

  @Replayable
  @AtOrigin
  @Widget(2)
  data class Feed(
    @Property(1) @BlocksFrameWhenTrue val refreshing: Boolean,
    @Property(2) val tags: Map<String, Int>,
    @Property(3) val position: Map<Int, Int>,
    @Children(1) val children: () -> Unit,
    @Property(4) @Report val viewport: ((Int, Int) -> Unit)?,
  )

  /** Not replayable: on no list, and not reviewed (but its report is listed: it reaches the sink too). */
  @Widget(3)
  data class Popup(
    @Property(1) val title: String,
    @Property(2) val open: Boolean,
    @Property(3) @Report val measured: ((Int) -> Unit)?,
  )

  @Replayable
  @Modifier(1)
  data class Pad(@NotData val all: Int)

  @Replayable
  @Modifier(2)
  data class Tap(
    val label: String,
    val enabled: Boolean,
    @Url val src: String?,
    @PositionKey val id: Long,
    @TextPaths("[].text") val spans: List<Span>,
  )

  @Replayable
  @AtOrigin
  @Modifier(3)
  data class ScrollY(@NotData val offset: Int)

  @Schema(members = [Plain::class])
  interface Unannotated

  @Widget(1)
  data class Plain(@Property(1) val text: String)

  @Test fun theListsFollowTheAnnotations() {
    val rules = FrameRules(parseTestSchema(Frames::class))
    assertThat(rules.replayableWidgets).containsExactly(1, 2)
    assertThat(rules.replayableModifiers).containsExactly(1, 2, 3)
    assertThat(rules.atOriginWidgets).containsExactly(2)
    assertThat(rules.atOriginModifiers).containsExactly(3)
    assertThat(rules.blockingWidgetProperties).isEqualTo(mapOf(2 to listOf(1)))
    assertThat(rules.blockingModifierProperties).isEqualTo(emptyMap())
    // A String, a structure with a String inside (a list of spans, a sealed type with a String in a
    // subclass, a map keyed by String), an abstract type (its subclasses are unknown) and a structured
    // text with paths; not the style token, the never-cached value, the enum or the event, nor the URL
    // and the key (listed apart).
    assertThat(rules.textWidgetProperties).isEqualTo(mapOf(1 to listOf(1, 2, 7, 11, 14), 2 to listOf(2)))
    assertThat(rules.textModifierProperties).isEqualTo(mapOf(2 to listOf("label", "spans")))
    assertThat(rules.neverCachedWidgetProperties).isEqualTo(mapOf(1 to listOf(9)))
    assertThat(rules.neverCachedModifierProperties).isEqualTo(emptyMap())
    assertThat(rules.urlWidgetProperties).isEqualTo(mapOf(1 to listOf(12)))
    assertThat(rules.urlModifierProperties).isEqualTo(mapOf(2 to listOf("src")))
    assertThat(rules.positionKeyWidgetProperties).isEqualTo(mapOf(1 to listOf(13)))
    assertThat(rules.positionKeyModifierProperties).isEqualTo(mapOf(2 to listOf("id")))
    assertThat(rules.textPathWidgetProperties).isEqualTo(mapOf(1 to mapOf(14 to listOf("[].text"))))
    assertThat(rules.textPathModifierProperties).isEqualTo(mapOf(2 to mapOf("spans" to listOf("[].text"))))
    // Every widget's @Report events, replayable or not; the click (Label's 10) is input, not a report.
    assertThat(rules.reportEvents).isEqualTo(mapOf(2 to listOf(4), 3 to listOf(3)))
  }

  @Test fun aWidgetTheRecorderRefusesHasANameForTheSkipLine() {
    val rules = FrameRules(parseTestSchema(Frames::class))
    // (A nested test class's flat name carries its outer class; a schema's widgets are top-level, so theirs is the bare name.)
    assertThat(rules.notReplayableWidgetNames[3]).isEqualTo("FrameRulesGenerationTestPopup")
    assertThat(rules.notReplayableWidgetNames.containsKey(1)).isFalse()
    assertThat(rules.notReplayableModifierNames.containsKey(1)).isFalse()
    // An app component's schema widget is `Gen<Name><n>`: the author knows it as <Name> (the app-components generator's own rule).
    assertThat(reviewName("GenStyledText1")).isEqualTo("StyledText")
    val source = generateFrameRules(parseTestSchema(Frames::class)).toString()
    assertThat(source).contains("public val notReplayableWidgetNames: Map<Int, String> =")
    assertThat(source).contains("3 to \"FrameRulesGenerationTestPopup\"")
  }

  @Test fun everyReplayableMemberKnowsEveryTagOfTheSchema() {
    val rules = FrameRules(parseTestSchema(Frames::class))
    // Properties and events (the click, the report), not children; a widget with no property would still have an entry.
    assertThat(rules.knownWidgetProperties)
      .isEqualTo(mapOf(1 to (1..14).toList(), 2 to listOf(1, 2, 3, 4)))
    assertThat(rules.knownModifierProperties).isEqualTo(
      mapOf(
        1 to listOf("all"),
        2 to listOf("enabled", "id", "label", "spans", "src"),
        3 to listOf("offset"),
      ),
    )
  }

  @Test fun aDependencyWithoutAnnotationsReplaysNothing() {
    val schemaSet = parseTestSchema(Frames::class)
    val layoutTags = schemaSet.dependencies.values.single().widgets.map { it.tag }
    val rules = FrameRules(schemaSet)
    assertThat(layoutTags.isNotEmpty()).isTrue()
    assertThat(rules.replayableWidgets.intersect(layoutTags.toSet())).isEmpty()
    assertThat(rules.textWidgetProperties.keys.intersect(layoutTags.toSet())).isEmpty()
  }

  @Test fun theGeneratedObject() {
    val schemaSet = parseTestSchema(Frames::class)
    assertThat(generateFrameRules(schemaSet).toString()).all {
      contains("public object FrameRulesGenerationTestFramesFrameRules {")
      contains("public val replayableWidgets: Set<Int> = setOf(1, 2)")
      contains("public val atOriginModifiers: Set<Int> = setOf(3)")
      contains("public val blockingModifierProperties: Map<Int, Set<String>> = emptyMap()")
      contains("public val textWidgetProperties: Map<Int, Set<Int>> =")
      contains("mapOf(1 to setOf(1, 2, 7, 11, 14), 2 to setOf(2))")
      contains("public val textModifierProperties: Map<Int, Set<String>> = mapOf(2 to setOf(\"label\", \"spans\"))")
      contains("public val urlWidgetProperties: Map<Int, Set<Int>> = mapOf(1 to setOf(12))")
      contains("public val positionKeyModifierProperties: Map<Int, Set<String>> = mapOf(2 to setOf(\"id\"))")
      contains("public val knownWidgetProperties: Map<Int, Set<Int>> =")
      contains("public val textPathWidgetProperties: Map<Int, Map<Int, Set<String>>> =")
      contains("mapOf(1 to mapOf(14 to setOf(\"[].text\")))")
      contains("mapOf(2 to mapOf(\"spans\" to setOf(\"[].text\")))")
      contains("public val reportEvents: Map<Int, Set<Int>> = mapOf(2 to setOf(4), 3 to setOf(3))")
    }
  }

  @Schema(members = [Window::class])
  interface ReportsOnly

  @Widget(1)
  data class Window(@Property(1) @Report val viewport: ((Int) -> Unit)?)

  @Test fun aReportAloneGivesTheObject() {
    val schemaSet = parseTestSchema(ReportsOnly::class)
    assertThat(schemaSet.declaresFrameRules()).isTrue()
    assertThat(FrameRules(schemaSet).reportEvents).isEqualTo(mapOf(1 to listOf(1)))
  }

  @Test fun onlyASchemaWithFrameRulesGetsTheObject() {
    val annotated = parseTestSchema(Frames::class).generateFileSpecs(ProtocolCodegenType.Host).map { it.name }
    assertThat(annotated).contains("FrameRulesGenerationTestFramesFrameRules")
    val plain = parseTestSchema(Unannotated::class)
    assertThat(plain.declaresFrameRules()).isFalse()
    assertThat(plain.generateFileSpecs(ProtocolCodegenType.Host).map { it.name }.filter { it.endsWith("FrameRules") }).isEmpty()
  }

  @Test fun theReviewListHasALinePerReplayableMemberAndPerUnclassifiedNonStringValue() {
    val schemaSet = parseTestSchema(Frames::class)
    val section = "FrameRulesGenerationTestFrames"
    // Every replayable member (even Pad and ScrollY, which have nothing to review) is a line: adding
    // one is a reviewed choice. Popup is not replayable. No wire tag appears.
    assertThat(frameRulesReview(schemaSet).filter { it.startsWith("$section:") }).containsExactly(
      "$section: widget FrameRulesGenerationTestFeed",
      "$section: widget FrameRulesGenerationTestFeed.position: kotlin.collections.Map<kotlin.Int, kotlin.Int>",
      "$section: widget FrameRulesGenerationTestLabel",
      "$section: widget FrameRulesGenerationTestLabel.count: kotlin.Int",
      "$section: widget FrameRulesGenerationTestLabel.tone: dev.keliver.tooling.codegen.FrameRulesGenerationTest.Tone",
      "$section: modifier FrameRulesGenerationTestPad",
      "$section: modifier FrameRulesGenerationTestScrollY",
      "$section: modifier FrameRulesGenerationTestTap",
      "$section: modifier FrameRulesGenerationTestTap.enabled: kotlin.Boolean",
    )
  }

  @Test fun theListHasASectionPerSchemaOfTheSet() {
    val lines = frameRulesReview(parseTestSchema(Frames::class))
    // The layout dependency declares no replayable member, so it has no line; a dependency that does
    // has its own lines, each starting with its own schema's name.
    assertThat(lines.map { it.substringBefore(':') }.toSet()).isEqualTo(setOf("FrameRulesGenerationTestFrames"))
  }

  @Test fun aLockAssignedNumberAndNameDoNotReachTheList() {
    assertThat(reviewName("GenSurface2")).isEqualTo("Surface")
    assertThat(reviewName("GenColumnScopeAnimatedVisibility1")).isEqualTo("ColumnScopeAnimatedVisibility")
    assertThat(reviewName("Heading1")).isEqualTo("Heading1")
    assertThat(reviewName("Generic2")).isEqualTo("Generic2")
  }

  @Test fun theListNamesNoTag() {
    assertThat(frameRulesReview(parseTestSchema(Frames::class)).none { it.contains(Regex("\\(\\d+\\)")) }).isTrue()
  }

  @Test fun theReviewFileRoundTrips() {
    val schemaSet = parseTestSchema(Frames::class)
    val text = frameRulesReviewText(schemaSet)
    assertThat(text).contains("# FrameRulesGenerationTestFramesFrameRules review list")
    assertThat(text).contains("@BlocksFrameWhenTrue")
    assertThat(parseFrameRulesReview(text)).isEqualTo(frameRulesReview(schemaSet))
  }

  @Test fun strictModeFailsOnAnUnclassifiedValue() {
    val schemaSet = parseTestSchema(Frames::class)
    val reviewed = frameRulesReview(schemaSet)
    // The checked-in list lacks `Tap.enabled`: a value added since the last review.
    val enabled = "FrameRulesGenerationTestFrames: modifier FrameRulesGenerationTestTap.enabled: kotlin.Boolean"
    assertThat(reviewed).contains(enabled)
    val report = checkFrameRulesReview(schemaSet, reviewed - enabled, strict = true, "Frames.review.txt", ":app:fix")
    assertThat(report.failed).isTrue()
    assertThat(report.message).all {
      contains("e: FrameRulesGenerationTestFramesFrameRules (strict): the review list Frames.review.txt is out of date.")
      contains("    $enabled")
      contains("@NotData")
      contains("@NeverCached")
      contains("with :app:fix.")
      doesNotContain("Label.count")
    }
  }

  @Test fun strictModeFailsOnANewReplayableMember() {
    val schemaSet = parseTestSchema(Frames::class)
    val member = "FrameRulesGenerationTestFrames: modifier FrameRulesGenerationTestPad"
    val reviewed = frameRulesReview(schemaSet)
    assertThat(reviewed).contains(member)
    val report = checkFrameRulesReview(schemaSet, reviewed - member, strict = true, "f", "fix")
    assertThat(report.failed).isTrue()
    assertThat(report.message).contains("    $member")
  }

  @Test fun strictModeFailsWithoutAReviewFileAndOnAStaleEntry() {
    val schemaSet = parseTestSchema(Frames::class)
    val reviewed = frameRulesReview(schemaSet)
    val missing = checkFrameRulesReview(schemaSet, null, strict = true, "Frames.review.txt", "fix")
    assertThat(missing.failed).isTrue()
    assertThat(missing.message).contains("does not exist")
    val gone = "FrameRulesGenerationTestFrames: widget Gone.value: kotlin.Int"
    val stale = checkFrameRulesReview(schemaSet, reviewed + gone, strict = true, "f", "fix")
    assertThat(stale.failed).isTrue()
    assertThat(stale.message).all {
      contains("No longer on the list (run fix):")
      contains("    $gone")
    }
  }

  @Test fun strictModePassesOnceEveryValueIsReviewed() {
    val schemaSet = parseTestSchema(Frames::class)
    val report = checkFrameRulesReview(schemaSet, frameRulesReview(schemaSet), strict = true, "f", "fix")
    assertThat(report.failed).isFalse()
    assertThat(report.message).isEqualTo("")
  }

  @Test fun withoutStrictModeTheListIsAWarning() {
    val report = checkFrameRulesReview(parseTestSchema(Frames::class), null, strict = false, "Frames.review.txt", "fix")
    assertThat(report.failed).isFalse()
    assertThat(report.message).all {
      contains("w: FrameRulesGenerationTestFramesFrameRules: 4 value(s) of replayable widgets and modifiers")
      contains("    FrameRulesGenerationTestFrames: widget FrameRulesGenerationTestLabel.count: kotlin.Int")
      contains("the review list Frames.review.txt is missing (run fix)")
    }
  }

  @Test fun aSchemaWithoutFrameRulesHasNoReviewAndNoWarning() {
    val schemaSet = parseTestSchema(Unannotated::class)
    assertThat(schemaSet.declaresFrameRules()).isFalse()
    assertThat(checkFrameRulesReview(schemaSet, null, strict = false, "f", "fix").message).isEqualTo("")
    assertThat(checkFrameRulesReview(schemaSet, null, strict = true, "f", "fix").failed).isFalse()
  }
}
