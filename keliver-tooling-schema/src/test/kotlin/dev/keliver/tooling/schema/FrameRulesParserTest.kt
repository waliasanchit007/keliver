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
package dev.keliver.tooling.schema

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import assertk.assertions.message
import dev.keliver.schema.AtOrigin
import dev.keliver.schema.BlocksFrameWhenPresent
import dev.keliver.schema.BlocksFrameWhenTrue
import dev.keliver.schema.Children
import dev.keliver.schema.ComposeGroup
import dev.keliver.schema.Modifier
import dev.keliver.schema.NeverCached
import dev.keliver.schema.NotData
import dev.keliver.schema.PositionKey
import dev.keliver.schema.Property
import dev.keliver.schema.Replayable
import dev.keliver.schema.Report
import dev.keliver.schema.Schema
import dev.keliver.schema.StyleToken
import dev.keliver.schema.TextPaths
import dev.keliver.schema.Url
import dev.keliver.schema.Widget
import dev.keliver.tooling.schema.ProtocolWidget.ProtocolEvent
import dev.keliver.tooling.schema.ProtocolWidget.ProtocolProperty
import kotlin.jvm.JvmInline
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonElement
import org.junit.Test

/** NF5 A1: the frame-rule annotations as the parser reads and checks them. */
class FrameRulesParserTest {
  @JvmInline value class Money(val cents: Long)

  @JvmInline value class Name(val value: String)

  @JvmInline value class Tint(val argb: Long) {
    val referenceName: String get() = "primary" // computed from the Long: not counted
  }

  class Avatar(val size: Int) {
    private val initials: String = ""
  }

  class Point(val x: Int, val y: Int) {
    val label: String get() = "$x,$y" // computed: counts (the walk cannot tell it from a field)
  }

  open class Base(val note: String)
  class Derived(val n: Int) : Base("")

  open class Holder<T>(val value: T)
  class StringHolder : Holder<String>("")
  class IntHolder : Holder<Int>(0)

  /** A type the parser cannot see into: its subclasses are unknown (a `Painter`, a `Shape`). */
  abstract class Opaque

  @Schema(members = [Card::class, Gap::class])
  interface Classified

  @Replayable
  @AtOrigin
  @Widget(1)
  data class Card(
    @Property(1) val title: FrameRulesTitle,
    @Property(2) val money: Money,
    @Property(3) val name: Name,
    @Property(4) val avatar: Avatar,
    @Property(5) val point: Point,
    @Property(6) val derived: Derived,
    @Property(7) val json: JsonElement,
    @Property(8) val ids: IntArray,
    @Property(9) val chars: List<Char>,
    @Property(10) @NotData val size: Int,
    @Property(11) @StyleToken val icon: String,
    @Property(12) @BlocksFrameWhenTrue val busy: Boolean,
    @Property(13) @NeverCached val pin: String?,
    @Property(14) val onClick: () -> Unit,
    @Property(15) val tint: Tint,
    @Property(16) val stringHolder: StringHolder,
    @Property(17) val intHolder: IntHolder,
    @Property(18) @StyleToken val opaque: Opaque,
    @Children(1) val content: () -> Unit,
  )

  @Replayable
  @Modifier(1)
  data class Gap(@NotData val all: Int, val label: String)

  @Test fun annotationsAndStringsAreRead() {
    val schema = parseTestSchema(Classified::class).schema
    val card = schema.widgets.single()
    assertThat(card.replayable).isTrue()
    assertThat(card.atOrigin).isTrue()
    val properties = card.traits.filterIsInstance<ProtocolProperty>().associateBy { it.name }
    fun strings(name: String) = properties.getValue(name).containsString
    assertThat(strings("title")).isTrue() // a type alias of String
    assertThat(strings("money")).isFalse() // a value class over a Long
    assertThat(strings("name")).isTrue() // a value class over a String
    assertThat(strings("avatar")).isTrue() // a private String field
    assertThat(strings("point")).isTrue()
    assertThat(strings("derived")).isTrue() // a superclass's String
    assertThat(strings("json")).isTrue()
    assertThat(strings("ids")).isFalse()
    assertThat(strings("chars")).isTrue()
    assertThat(strings("size")).isFalse()
    assertThat(strings("tint")).isFalse() // a value class: only its constructor property counts
    assertThat(strings("stringHolder")).isTrue() // a String through a superclass's type argument
    assertThat(strings("intHolder")).isFalse()
    // L2, pinned: @StyleToken passes on a type the parser cannot see into (unknown counts as a String),
    // so Shell keeps it. The writer of such a mirror owns its codec's being style, not text.
    assertThat(properties.getValue("opaque").frameRule).isEqualTo(FramePropertyRule.StyleToken)
    assertThat(properties.getValue("size").frameRule).isEqualTo(FramePropertyRule.NotData)
    assertThat(properties.getValue("icon").frameRule).isEqualTo(FramePropertyRule.StyleToken)
    assertThat(properties.getValue("busy").frameRule).isEqualTo(FramePropertyRule.BlocksFrameWhenTrue)
    assertThat(properties.getValue("pin").frameRule).isEqualTo(FramePropertyRule.NeverCached)
    assertThat(properties.getValue("title").frameRule).isNull()

    val gap = schema.modifiers.single()
    assertThat(gap.replayable).isTrue()
    assertThat(gap.atOrigin).isFalse()
    assertThat(gap.properties.single { it.name == "all" }.frameRule).isEqualTo(FramePropertyRule.NotData)
    assertThat(gap.properties.single { it.name == "label" }.containsString).isTrue()
  }

  @Test fun theRulesSurviveTheEmbeddedJson() {
    val schema = parseTestSchema(Classified::class).schema
    val json = schema.toEmbeddedSchema().json
    val parsed = ParsedProtocolSchema.parseEmbeddedJson(json)
    assertThat(parsed).isEqualTo(schema)
  }

  @Schema(members = [PlainWidget::class])
  interface Plain

  @Widget(1)
  data class PlainWidget(@Property(1) val text: String)

  @Test fun anUnannotatedSchemasJsonIsUnchanged() {
    val json = parseTestSchema(Plain::class).schema.toEmbeddedSchema().json
    assertThat(json.contains("replayable") || json.contains("containsString") || json.contains("frameRule")).isFalse()
  }

  @Schema(members = [TwoRules::class])
  interface TwoRulesSchema

  @Widget(1)
  data class TwoRules(@Property(1) @NotData @NeverCached val size: Int)

  @Test fun aPropertyCarriesAtMostOneRule() {
    assertFailure { parseTestSchema(TwoRulesSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isEqualTo(
        "dev.keliver.tooling.schema.FrameRulesParserTest.TwoRules#size has @NeverCached and @NotData: a property " +
          "carries at most one of @NeverCached, @BlocksFrameWhenTrue, @BlocksFrameWhenPresent, @StyleToken and @NotData",
      )
  }

  @Schema(members = [RequiredNeverCached::class])
  interface RequiredNeverCachedSchema

  @Widget(1)
  data class RequiredNeverCached(@Property(1) @NeverCached val pin: String)

  @Test fun neverCachedNeedsANullableOrDefaultedValue() {
    assertFailure { parseTestSchema(RequiredNeverCachedSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains(
        "@NeverCached dev.keliver.tooling.schema.FrameRulesParserTest.RequiredNeverCached#pin must be nullable or have a default value",
      )
  }

  @Schema(members = [DefaultedNeverCached::class])
  interface DefaultedNeverCachedSchema

  @Widget(1)
  data class DefaultedNeverCached(@Property(1) @NeverCached val pin: String = "")

  @Test fun aDefaultedNeverCachedValueIsAccepted() {
    val widget = parseTestSchema(DefaultedNeverCachedSchema::class).schema.widgets.single()
    assertThat(widget.traits.filterIsInstance<ProtocolProperty>().single().frameRule)
      .isEqualTo(FramePropertyRule.NeverCached)
  }

  @Schema(members = [BlocksInt::class])
  interface BlocksIntSchema

  @Widget(1)
  data class BlocksInt(@Property(1) @BlocksFrameWhenTrue val count: Int)

  @Test fun blocksFrameWhenTrueNeedsABoolean() {
    assertFailure { parseTestSchema(BlocksIntSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isEqualTo(
        "@BlocksFrameWhenTrue dev.keliver.tooling.schema.FrameRulesParserTest.BlocksInt#count must be a non-null Boolean. Found: kotlin.Int",
      )
  }

  @Schema(members = [PresentNonNull::class])
  interface PresentNonNullSchema

  @Widget(1)
  data class PresentNonNull(@Property(1) @BlocksFrameWhenPresent val handle: String)

  @Test fun blocksFrameWhenPresentNeedsANullableValue() {
    assertFailure { parseTestSchema(PresentNonNullSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains(
        "@BlocksFrameWhenPresent dev.keliver.tooling.schema.FrameRulesParserTest.PresentNonNull#handle must be nullable",
      )
  }

  @Schema(members = [PresentNullable::class])
  interface PresentNullableSchema

  @Widget(1)
  data class PresentNullable(@Property(1) @BlocksFrameWhenPresent val handle: Int?)

  @Test fun aNullableValueMayBlockWhenPresent() {
    val widget = parseTestSchema(PresentNullableSchema::class).schema.widgets.single()
    assertThat(widget.traits.filterIsInstance<ProtocolProperty>().single().frameRule)
      .isEqualTo(FramePropertyRule.BlocksFrameWhenPresent)
  }

  @Schema(members = [TokenInt::class])
  interface TokenIntSchema

  @Widget(1)
  data class TokenInt(@Property(1) @StyleToken val size: Int)

  @Test fun styleTokenNeedsAString() {
    assertFailure { parseTestSchema(TokenIntSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("@StyleToken dev.keliver.tooling.schema.FrameRulesParserTest.TokenInt#size: kotlin.Int contains no String")
  }

  @Schema(members = [NotDataText::class])
  interface NotDataTextSchema

  @Replayable
  @Modifier(1)
  data class NotDataText(@NotData val avatar: Avatar)

  @Test fun notDataRefusesAStringInside() {
    assertFailure { parseTestSchema(NotDataTextSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("@NotData dev.keliver.tooling.schema.FrameRulesParserTest.NotDataText#avatar: ")
  }

  @Schema(members = [RuleOnEvent::class])
  interface RuleOnEventSchema

  @Widget(1)
  data class RuleOnEvent(@Property(1) @NotData val onClick: () -> Unit)

  @Test fun rulesGoOnValuesOnly() {
    assertFailure { parseTestSchema(RuleOnEventSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("frame-rule annotations go on a value @Property only")
  }

  @Schema(members = [Reporting::class])
  interface ReportingSchema

  @Widget(1)
  data class Reporting(
    @Property(1) @Report val viewport: ((Int, Int) -> Unit)?,
    @Property(2) val onClick: () -> Unit,
  )

  @Test fun aReportIsReadOnAnEventAndSurvivesTheEmbeddedJson() {
    val schema = parseTestSchema(ReportingSchema::class).schema
    val events = schema.widgets.single().traits.filterIsInstance<ProtocolEvent>().associateBy { it.name }
    assertThat(events.getValue("viewport").isReport).isTrue()
    assertThat(events.getValue("onClick").isReport).isFalse()
    assertThat(ParsedProtocolSchema.parseEmbeddedJson(schema.toEmbeddedSchema().json)).isEqualTo(schema)
  }

  @Schema(members = [ClickOnly::class])
  interface ClickOnlySchema

  @ComposeGroup("core")
  @Schema(members = [ClickOnly::class])
  interface ComposeGroupSchema

  /** MS4-14c: `@ComposeGroup` is read into the schema and survives the embedded JSON a dependency is read from. */
  @Test fun theComposeGroupMarkerIsReadAndSurvivesTheEmbeddedJson() {
    val schema = parseTestSchema(ComposeGroupSchema::class).schema
    assertThat(schema.composeGroup).isEqualTo("core")
    assertThat(ParsedProtocolSchema.parseEmbeddedJson(schema.toEmbeddedSchema().json).composeGroup).isEqualTo("core")
    assertThat(parseTestSchema(ClickOnlySchema::class).schema.composeGroup).isNull()
    // An unmarked schema's JSON is unchanged.
    assertThat(parseTestSchema(ClickOnlySchema::class).schema.toEmbeddedSchema().json.contains("composeGroup")).isFalse()
  }

  @Widget(1)
  data class ClickOnly(@Property(1) val onClick: () -> Unit)

  @Test fun anUnreportedEventLeavesTheJsonUnchanged() {
    assertThat(parseTestSchema(ClickOnlySchema::class).schema.toEmbeddedSchema().json.contains("isReport")).isFalse()
  }

  @Schema(members = [ReportOnValue::class])
  interface ReportOnValueSchema

  @Widget(1)
  data class ReportOnValue(@Property(1) @Report val count: Int)

  @Test fun aReportGoesOnAnEventOnly() {
    assertFailure { parseTestSchema(ReportOnValueSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isEqualTo(
        "@Report dev.keliver.tooling.schema.FrameRulesParserTest.ReportOnValue#count: goes on an event (a function-typed @Property) only",
      )
  }

  @Schema(members = [ReportOnModifier::class])
  interface ReportOnModifierSchema

  @Modifier(1)
  data class ReportOnModifier(@Report val count: Int)

  @Test fun aModifiersPropertyIsNeverAReport() {
    assertFailure { parseTestSchema(ReportOnModifierSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("@Report dev.keliver.tooling.schema.FrameRulesParserTest.ReportOnModifier#count: goes on a widget's event only")
  }

  class Row(val label: String, val kind: String)

  class Body(val title: String, val rows: List<Row>, val kind: String)

  class Inner(val b: String, val code: String)

  class Nest(val a: Inner)

  @Schema(members = [Marked::class, MarkedModifier::class])
  interface MarkedSchema

  @Replayable
  @Widget(1)
  data class Marked(
    @Property(1) @Url val model: String?,
    @Property(2) @PositionKey val key: String?,
    @Property(3) @PositionKey val number: Long,
    @Property(4) @TextPaths("title", "rows.[].label") val body: Body,
    @Property(5) val plain: String,
  )

  @Replayable
  @Modifier(1)
  data class MarkedModifier(@Url val src: String?, @TextPaths("a.b") val rows: Nest)

  @Test fun urlKeyAndTextPathMarkersAreRead() {
    val schema = parseTestSchema(MarkedSchema::class).schema
    val properties = schema.widgets.single().traits.filterIsInstance<ProtocolProperty>().associateBy { it.name }
    assertThat(properties.getValue("model").isUrl).isTrue()
    assertThat(properties.getValue("model").containsString).isTrue()
    assertThat(properties.getValue("key").isPositionKey).isTrue()
    assertThat(properties.getValue("number").isPositionKey).isTrue()
    assertThat(properties.getValue("body").textPaths).isEqualTo(listOf("title", "rows.[].label"))
    assertThat(properties.getValue("plain").isUrl).isFalse()
    assertThat(properties.getValue("plain").textPaths).isEqualTo(emptyList())
    val modifier = schema.modifiers.single().properties.associateBy { it.name }
    assertThat(modifier.getValue("src").isUrl).isTrue()
    assertThat(modifier.getValue("rows").textPaths).isEqualTo(listOf("a.b"))
    // They survive the embedded JSON the host reads.
    val parsed = ParsedProtocolSchema.parseEmbeddedJson(schema.toEmbeddedSchema().json)
    assertThat(parsed).isEqualTo(schema)
  }

  @Schema(members = [UrlNotNull::class])
  interface UrlNotNullSchema

  @Widget(1)
  data class UrlNotNull(@Property(1) @Url val model: String)

  @Test fun urlNeedsANullableString() {
    assertFailure { parseTestSchema(UrlNotNullSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("@Url dev.keliver.tooling.schema.FrameRulesParserTest.UrlNotNull#model must be a nullable String")
  }

  @Schema(members = [UrlOnInt::class])
  interface UrlOnIntSchema

  @Widget(1)
  data class UrlOnInt(@Property(1) @Url val model: Int?)

  @Test fun urlRefusesAnythingButAString() {
    assertFailure { parseTestSchema(UrlOnIntSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("@Url dev.keliver.tooling.schema.FrameRulesParserTest.UrlOnInt#model must be a nullable String")
  }

  @Schema(members = [KeyOnBoolean::class])
  interface KeyOnBooleanSchema

  @Widget(1)
  data class KeyOnBoolean(@Property(1) @PositionKey val key: Boolean)

  @Test fun positionKeyNeedsAStringIntOrLong() {
    assertFailure { parseTestSchema(KeyOnBooleanSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("@PositionKey dev.keliver.tooling.schema.FrameRulesParserTest.KeyOnBoolean#key must be a String, Int or Long")
  }

  @Schema(members = [PathsOnInt::class])
  interface PathsOnIntSchema

  @Widget(1)
  data class PathsOnInt(@Property(1) @TextPaths("a") val n: Int)

  @Test fun textPathsNeedAStringInTheType() {
    assertFailure { parseTestSchema(PathsOnIntSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("@TextPaths dev.keliver.tooling.schema.FrameRulesParserTest.PathsOnInt#n: kotlin.Int contains no String")
  }

  @Schema(members = [BadPath::class])
  interface BadPathSchema

  @Widget(1)
  data class BadPath(@Property(1) @TextPaths("a..b") val rows: Body)

  @Schema(members = [PathsOnString::class])
  interface PathsOnStringSchema

  @Widget(1)
  data class PathsOnString(@Property(1) @TextPaths("a") val title: String)

  @Schema(members = [PathsOnStrings::class])
  interface PathsOnStringsSchema

  @Widget(1)
  data class PathsOnStrings(@Property(1) @TextPaths("tags") val tags: List<String>)

  @Schema(members = [PathsTypo::class])
  interface PathsTypoSchema

  @Widget(1)
  data class PathsTypo(@Property(1) @TextPaths("titel") val body: Body)

  @Schema(members = [PathsToObject::class])
  interface PathsToObjectSchema

  @Widget(1)
  data class PathsToObject(@Property(1) @TextPaths("rows") val body: Body)

  @Schema(members = [PathsListOnClass::class])
  interface PathsListOnClassSchema

  @Widget(1)
  data class PathsListOnClass(@Property(1) @TextPaths("[].title") val body: Body)

  @Schema(members = [PathsToNonString::class])
  interface PathsToNonStringSchema

  @Widget(1)
  data class PathsToNonString(@Property(1) @TextPaths("rows.[].label", "n") val body: WithNumber)

  class WithNumber(val rows: List<Row>, val n: Int, val s: String)

  @Test fun textPathsRefuseAStringType() {
    assertFailure { parseTestSchema(PathsOnStringSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("kotlin.String is itself a String")
  }

  @Schema(members = [JsonText::class])
  interface JsonTextSchema

  @Widget(1)
  data class JsonText(
    @Property(1) @TextPaths("@scope") val block: String,
    @Property(2) @TextPaths("@json:[].l", "@json:[].t") val actions: String,
  )

  // MS4-36 (8): a String that holds JSON names its text as `@scope` (a recorded scope block) or `@json:<path>`.
  @Test fun textPathsOnAJsonStringAreScopeOrJsonPaths() {
    val schema = parseTestSchema(JsonTextSchema::class).schema
    val properties = schema.widgets.single().traits.filterIsInstance<ProtocolProperty>().associateBy { it.name }
    assertThat(properties.getValue("block").textPaths).isEqualTo(listOf("@scope"))
    assertThat(properties.getValue("actions").textPaths).isEqualTo(listOf("@json:[].l", "@json:[].t"))
  }

  @Schema(members = [JsonTextBadPath::class])
  interface JsonTextBadPathSchema

  @Widget(1)
  data class JsonTextBadPath(@Property(1) @TextPaths("@nothing") val block: String)

  @Test fun textPathsOnAJsonStringRefuseAnUnknownKind() {
    assertFailure { parseTestSchema(JsonTextBadPathSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("unless it holds JSON")
  }

  @Schema(members = [ScopeOnBody::class])
  interface ScopeOnBodySchema

  @Widget(1)
  data class ScopeOnBody(@Property(1) @TextPaths("@scope") val body: Body)

  @Test fun anAtPathIsOnlyForAString() {
    assertFailure { parseTestSchema(ScopeOnBodySchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("for a String that holds JSON")
  }

  @Test fun textPathsRefuseAListOfStringsWithoutBrackets() {
    assertFailure { parseTestSchema(PathsOnStringsSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("\"tags\" does not lead to a String")
  }

  @Test fun textPathsRefuseAnUnknownName() {
    assertFailure { parseTestSchema(PathsTypoSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("\"titel\" does not lead to a String")
  }

  @Test fun textPathsMustEndAtAString() {
    assertFailure { parseTestSchema(PathsToObjectSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("\"rows\" does not lead to a String")
    assertFailure { parseTestSchema(PathsToNonStringSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("\"n\" does not lead to a String")
  }

  @Test fun textPathsRefuseBracketsOnAClass() {
    assertFailure { parseTestSchema(PathsListOnClassSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("\"[].title\" does not lead to a String")
  }

  @Schema(members = [PathsResolved::class])
  interface PathsResolvedSchema

  @Serializable
  class Named(@SerialName("shown") val label: String, val code: String)

  sealed interface Variant {
    class A(val title: String) : Variant

    class B(val subtitle: String) : Variant
  }

  @Widget(1)
  data class PathsResolved(
    @Property(1) @TextPaths("shown") val named: Named,
    @Property(2) @TextPaths("[].title", "[].subtitle") val variants: List<Variant>,
    @Property(3) @TextPaths("[]") val byKey: Map<String, String>,
    @Property(4) @TextPaths("[].[]") val grid: Array<List<String>>,
    @Property(5) @TextPaths("title") val wrapped: Name2?,
  )

  @JvmInline value class Name2(val inner: Body)

  @Test fun textPathsResolveSerializedNamesListsMapsSealedAndValueClasses() {
    val widget = parseTestSchema(PathsResolvedSchema::class).schema.widgets.single()
    val properties = widget.traits.filterIsInstance<ProtocolProperty>().associateBy { it.name }
    assertThat(properties.getValue("named").textPaths).isEqualTo(listOf("shown"))
    assertThat(properties.getValue("variants").textPaths).isEqualTo(listOf("[].title", "[].subtitle"))
  }

  @Schema(members = [PathsEndKinds::class])
  interface PathsEndKindsSchema

  @JvmInline value class Code(val v: String)

  class Ends(val code: Code, val label: FrameRulesTitle)

  @Widget(1)
  data class PathsEndKinds(@Property(1) @TextPaths("code", "label") val ends: Ends)

  @Test fun textPathsMayEndAtAValueClassOrTypealiasOfString() {
    val widget = parseTestSchema(PathsEndKindsSchema::class).schema.widgets.single()
    val property = widget.traits.filterIsInstance<ProtocolProperty>().single()
    assertThat(property.textPaths).isEqualTo(listOf("code", "label"))
  }

  @Schema(members = [PathsKotlinName::class])
  interface PathsKotlinNameSchema

  @Widget(1)
  data class PathsKotlinName(@Property(1) @TextPaths("label") val named: Named)

  @Schema(members = [PathsMapNoBrackets::class])
  interface PathsMapNoBracketsSchema

  @Widget(1)
  data class PathsMapNoBrackets(@Property(1) @TextPaths("a") val byKey: Map<String, String>)

  @Schema(members = [PathsSealedNoMatch::class])
  interface PathsSealedNoMatchSchema

  @Widget(1)
  data class PathsSealedNoMatch(@Property(1) @TextPaths("[].nothing") val variants: List<Variant>)

  @Schema(members = [PathsCustomSerializer::class])
  interface PathsCustomSerializerSchema

  @Serializable(with = CustomLabelSerializer::class)
  class CustomLabel(val text: String)

  object CustomLabelSerializer : KSerializer<CustomLabel> {
    override val descriptor = PrimitiveSerialDescriptor("CustomLabel", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: CustomLabel) = encoder.encodeString(value.text)

    override fun deserialize(decoder: Decoder) = CustomLabel(decoder.decodeString())
  }

  @Widget(1)
  data class PathsCustomSerializer(@Property(1) @TextPaths("text") val label: CustomLabel)

  @Test fun textPathsRefuseAKotlinNameWhereSerialNameDiffers() {
    assertFailure { parseTestSchema(PathsKotlinNameSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("\"label\" does not lead to a String")
  }

  @Test fun textPathsRefuseAMapWithoutBrackets() {
    assertFailure { parseTestSchema(PathsMapNoBracketsSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("\"a\" does not lead to a String")
  }

  @Test fun textPathsRefuseASealedPathNoSubclassHas() {
    assertFailure { parseTestSchema(PathsSealedNoMatchSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("\"[].nothing\" does not lead to a String")
  }

  @Test fun textPathsRefuseAClassWithACustomSerializer() {
    assertFailure { parseTestSchema(PathsCustomSerializerSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("\"text\" does not lead to a String")
  }

  @Test fun textPathsRefuseAMalformedPath() {
    assertFailure { parseTestSchema(BadPathSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("\"a..b\" is not a path")
  }

  @Schema(members = [UrlAndRule::class])
  interface UrlAndRuleSchema

  @Widget(1)
  data class UrlAndRule(@Property(1) @Url @StyleToken val model: String?)

  @Test fun aMarkerStandsAloneWithoutAnotherRule() {
    assertFailure { parseTestSchema(UrlAndRuleSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("stand alone")
  }

  @Schema(members = [UrlAndKey::class])
  interface UrlAndKeySchema

  @Widget(1)
  data class UrlAndKey(@Property(1) @Url @PositionKey val model: String?)

  @Test fun aPropertyCarriesOneMarker() {
    assertFailure { parseTestSchema(UrlAndKeySchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("more than one of @Url, @PositionKey and @TextPaths")
  }

  @Schema(members = [UrlOnEvent::class])
  interface UrlOnEventSchema

  @Widget(1)
  data class UrlOnEvent(@Property(1) @Url val onClick: () -> Unit)

  @Test fun markersGoOnValuesOnly() {
    assertFailure { parseTestSchema(UrlOnEventSchema::class) }
      .isInstanceOf<IllegalArgumentException>()
      .message().isNotNull().contains("go on a value @Property only")
  }
}

typealias FrameRulesTitle = String
