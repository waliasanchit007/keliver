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
import assertk.assertions.containsAtLeast
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import assertk.assertions.startsWith
import dev.keliver.layout.RedwoodLayout
import dev.keliver.schema.Modifier
import dev.keliver.schema.Property
import dev.keliver.schema.Schema
import dev.keliver.schema.Schema.Dependency
import dev.keliver.schema.Widget
import dev.keliver.tooling.schema.parseTestSchema
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.io.path.readText
import org.junit.Test

class BaselineProfileGenerationTest {
  @Schema(
    members = [
      Card::class,
      Pad::class,
    ],
    dependencies = [
      Dependency(1, RedwoodLayout::class),
    ],
  )
  interface HostProfileSchema

  @Widget(1)
  data class Card(@Property(1) val title: String)

  @Modifier(1)
  data class Pad(val size: Int)

  @Test fun rulesCoverTheGeneratedHostPackagesOfTheSchemaAndItsDependencies() {
    val schemaSet = parseTestSchema(HostProfileSchema::class)

    // The packages are the ones the generators write to: hostProtocolPackage(), widgetPackage()
    // and modifierPackage() (sharedHelpers.kt). The dependency's protocol code sits under the
    // schema's own protocol package, so one `**` rule covers it.
    assertThat(schemaSet.hostBaselineProfileRules()).containsExactly(
      "HSPLdev/keliver/tooling/codegen/protocol/host/**;->**(**)**",
      "HSPLdev/keliver/tooling/codegen/widget/*;->**(**)**",
      "HSPLdev/keliver/tooling/codegen/modifier/*;->**(**)**",
      "HSPLdev/keliver/layout/widget/*;->**(**)**",
      "HSPLdev/keliver/layout/modifier/*;->**(**)**",
      "Ldev/keliver/tooling/codegen/protocol/host/**;",
      "Ldev/keliver/tooling/codegen/widget/*;",
      "Ldev/keliver/tooling/codegen/modifier/*;",
      "Ldev/keliver/layout/widget/*;",
      "Ldev/keliver/layout/modifier/*;",
    )
  }

  @Schema(members = [GenCard1::class])
  interface GeneratedGroupSchema

  @Widget(1)
  data class GenCard1(@Property(1) val title: String)

  /** MS4-14: a generated group's host renderers and the value codecs join the rules; an ordinary schema's rules do not change. */
  @Test fun aGeneratedGroupAddsItsRenderersAndTheValueCodecs() {
    val rules = parseTestSchema(GeneratedGroupSchema::class).hostBaselineProfileRules()

    assertThat(rules).containsAtLeast(
      "HSPLdev/keliver/tooling/codegen/composeui/*;->**(**)**",
      "HSPLdev/keliver/compose/ui/**;->**(**)**",
      "HSPLdev/keliver/compose/wire/*;->**(**)**",
      "Ldev/keliver/tooling/codegen/composeui/*;",
      "Ldev/keliver/compose/ui/**;",
      "Ldev/keliver/compose/wire/*;",
    )
    assertThat(parseTestSchema(HostProfileSchema::class).hostBaselineProfileRules().filter { "composeui" in it || "compose/wire" in it })
      .isEmpty()
  }

  /** The value codecs outside `ui` and `wire` that every Row, Column and animated parameter decodes (review of #447, L1). */
  @Test fun aGeneratedGroupAlsoCoversTheOtherValueCodecPackages() {
    val rules = parseTestSchema(GeneratedGroupSchema::class).hostBaselineProfileRules()
    assertThat(rules).containsAtLeast(
      "HSPLdev/keliver/compose/foundation/**;->**(**)**",
      "HSPLdev/keliver/compose/animation/**;->**(**)**",
      "HSPLdev/keliver/compose/material3/*;->**(**)**",
      "HSPLdev/keliver/compose/remote/*;->**(**)**",
    )
  }

  @Schema(members = [GenCard1::class, ExtraPress::class])
  interface GeneratedWithExtrasSchema

  @Widget(2)
  data class ExtraPress(@Property(1) val label: String)

  @Schema(members = [GenCard1::class, HandWritten::class])
  interface MixedSchema

  @Widget(3)
  data class HandWritten(@Property(1) val label: String)

  @Schema(members = [], dependencies = [Dependency(1, GeneratedGroupSchema::class)])
  interface RootLikeSchema

  /** The root group has no members of its own: its `composeui` (the widget system) is covered when a dependency is generated. */
  @Test fun aMemberlessRootOverGeneratedGroupsCoversItsRenderers() {
    val rules = parseTestSchema(RootLikeSchema::class).hostBaselineProfileRules()
    assertThat(rules).containsAtLeast(
      "Ldev/keliver/tooling/codegen/composeui/*;",
    )
  }

  @Schema(members = [], dependencies = [Dependency(1, HostProfileSchema::class)])
  interface RootOverOrdinarySchema

  @Test fun aMemberlessRootOverOrdinarySchemasAddsNothing() {
    val rules = parseTestSchema(RootOverOrdinarySchema::class).hostBaselineProfileRules()
    assertThat(rules.filter { "composeui" in it || "compose/wire" in it }).isEmpty()
  }

  /** Interim rule: EVERY member is `Gen<Name><n>` or `Extra<Name>`; one hand-written widget makes it an ordinary schema. */
  @Test fun aGroupIsGeneratedOnlyIfEveryMemberLooksGenerated() {
    assertThat(parseTestSchema(GeneratedWithExtrasSchema::class).hostBaselineProfileRules())
      .containsAtLeast("Ldev/keliver/tooling/codegen/composeui/*;")
    assertThat(parseTestSchema(MixedSchema::class).hostBaselineProfileRules().filter { "composeui" in it || "compose/wire" in it })
      .isEmpty()
  }

  @Test fun rulesNameTheClassesTheHostGeneratorsEmit() {
    val schemaSet = parseTestSchema(HostProfileSchema::class)
    val rules = schemaSet.hostBaselineProfileRules()
    val methodRules = rules.filter { it.startsWith("HSPL") }
      .map { Regex(it.removePrefix("HSPL").substringBefore(";").toWildcardRegex()) }

    // Every class the host-side generators produce is matched by a rule...
    val hostClasses = buildList {
      addAll(schemaSet.generateFileSpecs(ProtocolCodegenType.Host).map { it.packageName + "." + it.name })
      addAll(schemaSet.generateFileSpecs(CodegenType.Widget).map { it.packageName + "." + it.name })
      addAll(schemaSet.generateFileSpecs(CodegenType.Modifiers).map { it.packageName + "." + it.name })
    }
    for (className in hostClasses) {
      val path = className.replace('.', '/')
      assertThat(methodRules.any { it.matches(path) }, "rule for $path").isTrue()
    }

    // ...and none produced by the guest-side ones.
    val guestClasses = buildList {
      addAll(schemaSet.generateFileSpecs(ProtocolCodegenType.Guest).map { it.packageName + "." + it.name })
      addAll(schemaSet.generateFileSpecs(CodegenType.Compose).map { it.packageName + "." + it.name })
    }
    val guestClassesMatched = guestClasses.filter { className ->
      val path = className.replace('.', '/')
      methodRules.any { it.matches(path) }
    }
    assertThat(guestClassesMatched).isEmpty()
  }

  @Test fun writesOneFileTheBaselineProfilesSourceDirectoryPicksUp() {
    val schemaSet = parseTestSchema(HostProfileSchema::class)
    val out = Files.createTempDirectory("host-baseline-profile").resolve("nested")

    schemaSet.generateHostBaselineProfile(out)

    // AGP merges every file of a variant's baselineProfiles directories except startup-prof.txt.
    val file = out.resolve("keliver-baselineprofilegenerationtesthostprofileschema-host-baseline-prof.txt")
    assertThat(file.exists()).isTrue()
    val lines = file.readText().lines().filter { it.isNotEmpty() }
    assertThat(lines.first()).startsWith(
      "# Generated by keliver-tooling-codegen (--host-baseline-profile) for " +
        "dev.keliver.tooling.codegen.BaselineProfileGenerationTest.HostProfileSchema.",
    )
    assertThat(lines.filterNot { it.startsWith("#") }).isEqualTo(schemaSet.hostBaselineProfileRules())
  }
}

/** The profile's wildcards as a regex over a class path: `**` crosses `/`, `*` does not. */
private fun String.toWildcardRegex(): String = buildString {
  var i = 0
  val source = this@toWildcardRegex
  while (i < source.length) {
    when {
      source.startsWith("**", i) -> {
        append(".*")
        i += 2
      }
      source[i] == '*' -> {
        append("[^/]*")
        i += 1
      }
      else -> {
        append(Regex.escape(source[i].toString()))
        i += 1
      }
    }
  }
}
