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

import assertk.all
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import dev.keliver.schema.Children
import dev.keliver.schema.Property
import dev.keliver.schema.Schema
import dev.keliver.schema.Widget
import dev.keliver.tooling.schema.FqType
import dev.keliver.tooling.schema.parseTestSchema
import org.junit.Test

object RowScope

// Top level: a nested class's flat name carries its outer class's name.
@Widget(11) data class GenText1(@Children(1) val content: () -> Unit)

@Widget(12) data class GenBox2(@Children(1) val content: () -> Unit)

@Widget(14) data class GenFoo(@Children(1) val content: () -> Unit)

@Widget(15) data class GenFoo1Bar(@Children(1) val content: () -> Unit)

@Widget(16) data class Gen1(@Children(1) val content: () -> Unit)

class ComposeGenerationTest {
  @Schema(
    [
      Row::class,
    ],
  )
  interface ScopedAndUnscopedSchema

  @Widget(1)
  data class Row(
    @Children(1) val scoped: RowScope.() -> Unit,
    @Children(2) val unscoped: () -> Unit,
  )

  @Test fun `scoped and unscoped children`() {
    val schema = parseTestSchema(ScopedAndUnscopedSchema::class).schema

    val fileSpec = generateComposable(schema, schema.widgets.single())
    assertThat(fileSpec.toString()).all {
      contains("scoped: @Composable RowScope.() -> Unit")
      contains("unscoped: @Composable () -> Unit")
    }
  }

  @Test fun `scope is annotated with layout scope marker`() {
    val schema = parseTestSchema(ScopedAndUnscopedSchema::class).schema

    val fileSpec = generateModifierScope(schema, FqType(listOf("example", "RowScope")))
    assertThat(fileSpec.toString()).contains(
      """
      |@LayoutScopeMarker
      |public interface RowScope
      """.trimMargin(),
    )
  }

  @Schema([GenText1::class, GenBox2::class, Row::class, GenFoo::class, GenFoo1Bar::class, Gen1::class])
  interface NodeGroupSchema

  /**
   * Pins the exact set of node functions that lose their restart group (docs/nf5-b1/SPEED.md): `Gen<Widget><n>`, the
   * names the compose generator's lock gives a generated group's widgets (Lock.kt), and nothing else. A schema widget
   * is matched by that NAME: a hand-written widget called `GenFoo1` would match too, so the prefix `Gen` plus a
   * trailing number is reserved for the generated API.
   */
  @Test fun `only the generated api's node functions are non-restartable`() {
    val schema = parseTestSchema(NodeGroupSchema::class).schema
    val nonRestartable = schema.widgets
      .filter { "NonRestartableComposable" in generateComposable(schema, it).toString() }
      .map { it.type.flatName }
    assertThat(nonRestartable).isEqualTo(listOf("GenText1", "GenBox2"))
  }

  @Schema(
    [
      DefaultTestWidget::class,
    ],
  )
  interface DefaultSchema

  @Widget(1)
  data class DefaultTestWidget(
    @Property(1)
    val trait: String = "test",
    @Property(2)
    val onEvent: () -> Unit = { error("test") },
    @Children(1)
    val block: () -> Unit = {},
  )

  @Test fun `default is supported for all property types`() {
    val schema = parseTestSchema(DefaultSchema::class).schema

    val fileSpec = generateComposable(schema, schema.widgets.single())
    assertThat(fileSpec.toString()).all {
      contains("trait: String = \"test\"")
      contains("onEvent: () -> Unit = { error(\"test\") }")
      contains("block: @Composable () -> Unit = {}")
    }
  }

  @Schema(
    [
      MultipleChildWidget::class,
    ],
  )
  interface MultipleChildSchema

  @Widget(1)
  data class MultipleChildWidget(
    @Children(1) val top: () -> Unit,
    @Children(2) val bottom: () -> Unit,
  )

  @Test fun `layout modifier is the last non child parameter`() {
    val schema = parseTestSchema(MultipleChildSchema::class).schema

    val fileSpec = generateComposable(schema, schema.widgets.single())
    assertThat(fileSpec.toString()).contains(
      """
      |  modifier: Modifier = Modifier,
      |  top: @Composable () -> Unit,
      |  bottom: @Composable () -> Unit,
      """.trimMargin(),
    )
  }

  @Suppress("DEPRECATION")
  @Schema(
    [
      DeprecatedWidget::class,
    ],
  )
  interface DeprecatedSchema

  @Widget(1)
  @Deprecated("Hey")
  object DeprecatedWidget

  @Test fun deprecation() {
    // NOTE: There's no way to deprecate a parameter to a function.

    val schema = parseTestSchema(DeprecatedSchema::class).schema

    val fileSpec = generateComposable(schema, schema.widgets.single())
    assertThat(fileSpec.toString()).contains(
      """
      |@Deprecated(
      |  "Hey",
      |  level = WARNING,
      |)
      |public fun ComposeGenerationTestDeprecatedWidget
      """.trimMargin(),
    )
  }

  @Schema(
    [
      EventParameterNameWidget::class,
    ],
  )
  interface EventParameterNameSchema

  @Widget(1)
  data class EventParameterNameWidget(
    @Property(1) val none: () -> Unit,
    @Property(2) val one: (s: String) -> Unit,
    @Property(3) val mixed: (i: Int, Long) -> Unit,
  )

  @Test fun eventParameterNames() {
    val schema = parseTestSchema(EventParameterNameSchema::class).schema

    val fileSpec = generateComposable(schema, schema.widgets.single())
    assertThat(fileSpec.toString()).all {
      contains("none: () -> Unit")
      contains("one: (s: String) -> Unit")
      contains("mixed: (i: Int, Long) -> Unit")
    }
  }

  @Schema(
    [
      InternalComposableWidget::class,
    ],
  )
  interface InternalComposableSchema

  @Widget(1, internalComposable = true)
  data class InternalComposableWidget(
    @Property(1)
    val text: String,
  )

  @Test fun internalComposable() {
    val schema = parseTestSchema(InternalComposableSchema::class).schema

    val fileSpec = generateComposable(schema, schema.widgets.single())
    assertThat(fileSpec.toString())
      .contains("internal fun ComposeGenerationTestInternalComposableWidget(")
  }
}
