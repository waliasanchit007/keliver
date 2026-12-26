/*
 * Copyright (C) 2021 Square, Inc.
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
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import com.squareup.kotlinpoet.PropertySpec
import dev.keliver.schema.Modifier
import dev.keliver.schema.Property
import dev.keliver.schema.Schema
import dev.keliver.schema.Widget
import dev.keliver.tooling.schema.parseTestSchema
import kotlin.time.Duration
import org.junit.Test

class ProtocolGuestGenerationTest {
  @Schema(
    [
      IdPropertyNameCollisionNode::class,
    ],
  )
  interface IdPropertyNameCollisionSchema

  @Widget(1)
  data class IdPropertyNameCollisionNode(
    @Property(1) val label: String,
    @Property(2) val id: String,
  )

  @Test fun `id property does not collide`() {
    val schema = parseTestSchema(IdPropertyNameCollisionSchema::class).schema

    val fileSpec = generateProtocolWidget(schema, schema, schema.widgets.single())
    assertThat(fileSpec.toString()).contains(
      """
      |  override fun id(id: String) {
      |    this.guestAdapter.appendPropertyChange(this.id,
      """.trimMargin(),
    )
  }

  // --- U13: stdlib custom-type modifiers use the builtins serializer ---

  object StdlibScope

  @Schema(
    [
      StdlibModifierNode::class,
      DurationModifier::class,
    ],
  )
  interface StdlibModifierSchema

  @Widget(1)
  data class StdlibModifierNode(
    @Property(1) val label: String,
  )

  @Modifier(1, StdlibScope::class)
  data class DurationModifier(
    val duration: Duration,
  )

  /**
   * Regression for KNOWN_BUGS U13. A `kotlin.time.Duration` custom-type
   * modifier property has no compiler-generated companion `.serializer()`
   * — its serializer lives in `kotlinx.serialization.builtins`. The
   * generated modifier serializer must reference the builtins extension
   * (with its import), or the output fails to compile with
   * `Unresolved reference 'serializer'`.
   */
  @Test fun `stdlib custom-type modifier uses builtins serializer`() {
    val schema = parseTestSchema(StdlibModifierSchema::class).schema

    val fileSpec = generateProtocolModifierSerializers(schema, schema)!!
    assertThat(fileSpec.toString()).contains("import kotlinx.serialization.builtins.serializer")
    assertThat(fileSpec.toString()).contains("Duration.serializer()")
  }

  object OrderScope

  @Schema(
    [
      OrderNode::class,
      RareModifier::class,
      CommonModifier::class,
      BareModifier::class,
    ],
  )
  interface OrderSchema

  @Widget(1)
  data class OrderNode(
    @Property(1) val label: String,
  )

  @Modifier(40, OrderScope::class)
  data class RareModifier(
    val value: Int,
  )

  @Modifier(1, OrderScope::class)
  data class CommonModifier(
    val value: Int,
  )

  @Modifier(2, OrderScope::class)
  object BareModifier

  /** Every element a guest sends walks these checks: the first modifiers a schema got (the common ones) come first, wherever they are declared. */
  @Test fun `modifier checks are in tag order`() {
    val factory = generateProtocolWidgetSystemFactory(parseTestSchema(OrderSchema::class)).toString()
    val common = factory.indexOf("CommonModifier ->")
    val rare = factory.indexOf("RareModifier ->")
    assertThat(common).isGreaterThan(-1)
    assertThat(rare).isGreaterThan(common)
  }

  /**
   * Kotlin/JS runs every initializer of a file when the first of its properties is read: a property with an initializer for each
   * modifier made an app's first screen build the serializers of the whole schema. Each is built when its modifier is first sent.
   */
  @Test fun `a modifier's serializer is built only when that modifier is sent`() {
    val schema = parseTestSchema(OrderSchema::class).schema

    val fileSpec = generateProtocolModifierSerializers(schema, schema)!!
    val initializers = fileSpec.members.filterIsInstance<PropertySpec>()
      .associate { it.name.replace("ProtocolGuestGenerationTest", "") to it.initializer?.toString() }
    assertThat(initializers).isEqualTo(
      mapOf(
        "builtRareModifierTagAndSerializer" to "null",
        "RareModifierTagAndSerializer" to null,
        "builtCommonModifierTagAndSerializer" to "null",
        "CommonModifierTagAndSerializer" to null,
        "builtBareModifierTagAndSerializer" to "null",
        "BareModifierTagAndSerializer" to null,
      ),
    )
    // A modifier without properties sends its tag alone.
    assertThat(fileSpec.toString()).contains("ModifierTag(2) to null")
  }

  @Schema([ManyNode::class, OtherNode::class])
  interface SharedTypesSchema

  @Widget(1)
  data class ManyNode(
    @Property(1) val label: String,
    @Property(2) val hint: String,
    @Property(3) val count: UInt,
    @Property(4) val onChange: (String, Boolean) -> Unit,
  )

  @Widget(2)
  data class OtherNode(
    @Property(1) val label: String,
    @Property(2) val size: Int?,
    @Property(3) val serializers: String,
    @Property(4) val onCount: (UInt) -> Unit,
  )

  /**
   * Kotlin/JS caches no serializer it looks up by type: a lookup in each widget's constructor was 5-7% of the guest's work on a screen.
   * All widgets of an adapter share one lookup for each type, made when the type is first sent, in the adapter's own `Json`.
   */
  @Test fun `widgets share one lookup of each type's serializer`() {
    val schema = parseTestSchema(SharedTypesSchema::class).schema

    val serializers = generateProtocolSerializers(schema, schema).toString()
    // String, Boolean (an event's), Int? and UInt (an event's; a UInt property is sent without a serializer).
    assertThat(Regex("get\\(\\) = built_\\d \\?: .*").findAll(serializers).map { it.value }.toList()).isEqualTo(
      listOf("String", "Boolean", "Int?", "UInt").mapIndexed { id, type ->
        "get() = built_$id ?: guestAdapter.json.serializersModule.serializer<$type>().also { built_$id = it }"
      },
    )

    val (many, other) = schema.widgets.map { generateProtocolWidget(schema, schema, it).toString() }
    assertThat(many + other).doesNotContain("serializersModule")
    assertThat(many).contains("PropertyTag(1), this.protocolSerializers.serializer_0, label)")
    assertThat(many).contains("PropertyTag(2), this.protocolSerializers.serializer_0, hint)")
    assertThat(many).contains("decodeFromJsonElement(this.protocolSerializers.serializer_1, event.args[1])")
    assertThat(other).contains("PropertyTag(1), this.protocolSerializers.serializer_0, label)")
    assertThat(other).contains("PropertyTag(2), this.protocolSerializers.serializer_2, size)")
    // A widget's own `serializers` does not hide the shared set.
    assertThat(other).contains("PropertyTag(3), this.protocolSerializers.serializer_0, serializers)")
    // One set for each adapter.
    assertThat(generateProtocolWidgetFactory(schema, schema).toString()).contains("Serializers(guestAdapter)")
  }

  // --- U10: user @Serializable type modifiers keep the companion serializer ---

  object EnumScope

  // Intentionally NOT @Serializable here — the U10 fallback emits
  // `.serializer()` for any ClassName regardless, because the schema
  // parser can't detect cross-module @Serializable annotations. That's
  // exactly the scenario the fallback exists to cover; the generated
  // TEXT (companion `.serializer()`, no builtins import) is what we
  // assert.
  enum class CustomEnum { A, B }

  @Schema(
    [
      EnumModifierNode::class,
      EnumModifier::class,
    ],
  )
  interface EnumModifierSchema

  @Widget(1)
  data class EnumModifierNode(
    @Property(1) val label: String,
  )

  @Modifier(1, EnumScope::class)
  data class EnumModifier(
    val value: CustomEnum,
  )

  /**
   * Regression for KNOWN_BUGS U10 (preserved by the U13 fix). A user
   * `@Serializable` type uses its compiler-generated companion
   * `.serializer()` accessor — NOT the builtins extension. The U13 fix
   * (builtins routing) must apply only to stdlib `kotlin.*` types; user
   * types in non-kotlin packages keep the companion fallback that
   * prevents the U10 silent white-screen.
   */
  @Test fun `user serializable-type modifier keeps companion serializer`() {
    val schema = parseTestSchema(EnumModifierSchema::class).schema

    val fileSpec = generateProtocolModifierSerializers(schema, schema)!!
    assertThat(fileSpec.toString()).contains("CustomEnum.serializer()")
    // The user enum must NOT be routed through the builtins extension.
    assertThat(fileSpec.toString()).doesNotContain("import kotlinx.serialization.builtins.serializer")
  }
}
