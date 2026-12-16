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
package dev.keliver.portal.ingest

import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.document.lit
import java.io.File
import java.net.URLClassLoader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-29: generated Compose ingest and write-back run in the shipped class loader, with the values
 * module on the runtime classpath and no test-only dependencies.
 */
class ShippedClasspathTest {
  private companion object {
    const val PROJECT_VERSION = "<project-version>"
    val SHIPPED_JARS = setOf(
      // This module's own output.
      "<dir:java/main>",
      "<dir:kotlin/main>",
      "<dir:resources/main>",
      // Keliver's project jars.
      // (Their version is the project's: the test reads it from the jar names, so a version bump
      // does not fail it, only a changed set of jars does.)
      "portal-document-jvm-$PROJECT_VERSION.jar",
      "portal-flow-jvm-$PROJECT_VERSION.jar",
      "portal-core-jvm-$PROJECT_VERSION.jar",
      "portal-legacy-catalog-jvm-$PROJECT_VERSION.jar", // MS4-53: LegacyCatalog + the legacy exporter
      "keliver-compose-values-jvm-$PROJECT_VERSION.jar",
      "keliver-compose-jvm-$PROJECT_VERSION.jar",
      "keliver-widget-jvm-$PROJECT_VERSION.jar",
      "keliver-runtime-jvm-$PROJECT_VERSION.jar",
      // The Kotlin compiler (PSI) and its runtime.
      "kotlin-compiler-embeddable-2.4.21.jar",
      "kotlin-build-tools-api-2.4.21.jar",
      "kotlin-script-runtime-2.4.21.jar",
      "kotlin-reflect-1.6.10.jar",
      "kotlin-daemon-embeddable-2.4.21.jar",
      "kotlin-stdlib-2.4.21.jar",
      "annotations-23.0.0.jar",
      // Serialization, coroutines, poko.
      "kotlinx-serialization-core-jvm-1.13.0.jar",
      "kotlinx-serialization-json-jvm-1.13.0.jar",
      "kotlinx-coroutines-core-jvm-1.11.0.jar",
      "poko-annotations-jvm-0.23.2.jar",
      // Added by keliver-compose-values / keliver-compose (the PR body's size and licence table).
      "runtime-annotation-jvm-1.12.1.jar",
      "runtime-saveable-desktop-1.12.1.jar",
      "lifecycle-runtime-compose-desktop-2.9.6.jar",
      "lifecycle-runtime-desktop-2.9.4.jar",
      "lifecycle-common-jvm-2.9.4.jar",
      "lifecycle-runtime-compose-desktop-2.9.4.jar",
      "savedstate-compose-desktop-1.3.3.jar",
      "runtime-desktop-1.12.1.jar",
      "runtime-desktop-1.12.2.jar",
      "runtime-saveable-desktop-1.12.2.jar",
      "savedstate-compose-desktop-1.3.6.jar",
      "savedstate-desktop-1.3.3.jar",
      "collection-jvm-1.5.0.jar",
      "core-common-2.2.0.jar",
      "annotation-jvm-1.9.1.jar",
      "jspecify-1.0.0.jar",
      // MS4-49b: keliver-compose-values depends on ui-geometry (`Shadow.offset`, a gradient's points are Compose's `Offset`).
      "ui-geometry-desktop-1.12.2.jar",
      "ui-util-desktop-1.12.2.jar",
    )
  }

  private fun paths(property: String): List<File> =
    System.getProperty(property)!!.split(File.pathSeparator).filter { it.isNotBlank() }.map(::File)

  private fun shippedLoader(): URLClassLoader {
    val shipped = paths("dev.keliver.portal.ed0.shippedClasspath")
    assertTrue(shipped.any { "keliver-compose-values" in it.path }, "the runtime classpath carries keliver-compose-values: $shipped")
    // The EXACT set of jar names (and the directory of this module's own classes): a new transitive
    // jar of any name fails here, and whoever adds it records its size and licence in the PR.
    val version = shipped.map { it.name }.single { it.startsWith("keliver-compose-values-jvm-") }
      .removePrefix("keliver-compose-values-jvm-").removeSuffix(".jar")
    assertEquals(
      SHIPPED_JARS.map { it.replace(PROJECT_VERSION, version) }.toSet(),
      shipped.map { if (it.isFile) it.name else "<dir:${it.parentFile.name}/${it.name}>" }.toSet(),
      "the shipped runtime classpath",
    )
    // The probe's own classes only (this package's test output), never the test runtime classpath.
    val urls = (shipped + paths("dev.keliver.portal.ed0.probeClasses")).map { it.toURI().toURL() }
    return URLClassLoader(urls.toTypedArray(), ClassLoader.getPlatformClassLoader())
  }

  @Test fun theShippedClasspathRunsGeneratedAndLegacyIngest() {
    shippedLoader().use { loader ->
      loader.loadClass("dev.keliver.compose.ui.graphics.Color")
      val probe = loader.loadClass(ShippedProbe::class.java.name)
      assertEquals(ShippedProbe::class.java.name, probe.name)
      val out = probe.getMethod("run", String::class.java).invoke(null, ComposeFixtures.sampleCard) as String
      assertEquals("ok", out)
    }
  }
}

/** Runs in [ShippedClasspathTest]'s class loader: portal-ingest's public API only. */
object ShippedProbe {
  private val legacy = """
    import androidx.compose.runtime.Composable
    import dev.keliver.material.compose.StyledText
    import dev.keliver.layout.compose.Column

    @Composable
    fun PortalScreen(b: PortalScreenBindings) {
      Column {
        StyledText(text = b.title, fontSize = 22)
      }
    }

    interface PortalScreenBindings {
      val title: String
    }
  """.trimIndent()

  /** Ingests both routing paths and writes an edit back: "ok", or what failed. */
  @JvmStatic fun run(composeShaped: String): String {
    check(ComposeIngest.catalog().widgets.any { it.group == "core" }) { "the generated product catalog is available by default" }
    val rec = Recognizer.recognize("PortalScreen.kt", legacy)!!
    val doc = UiDocument("main", rec.root, rec.contract, version = 0, nextHandle = 0)
    fun find(n: DocNode): DocNode.Widget? = (n as? DocNode.Widget)?.let { w -> if (w.type == "StyledText") w else w.children.firstNotNullOfOrNull(::find) }
    val text = find(doc.root)!!.handle
    val merged = WriteBack.merge(legacy, doc.apply(DocOp.SetProp(text, "fontSize", lit(30))).doc)
    check(merged == legacy.replace("fontSize = 22", "fontSize = 30")) { "write-back: $merged" }
    // Product-group imports route Compose calls through generated metadata by default.
    val sample = Recognizer.recognize("InboxScreen.kt", ComposeFixtures.INBOX_SCREEN)!!
    val generated = ComposeFixtures.widgets(sample.root).filter { '#' in it.type }
    check(generated.isNotEmpty()) { "Compose nodes were not produced" }
    val composeText = generated.first { it.type.startsWith("dev.keliver.compose.material3.Text#") }
    val base = UiDocument("inbox", sample.root, sample.contract, version = 0, nextHandle = 0)
    val target = base.apply(DocOp.SetProp(composeText.handle, "text", PropValue.Lit("s", s = "Shipped edit"))).doc
    val composeWrite = WriteBack.attempt(ComposeFixtures.INBOX_SCREEN, target, fileName = "InboxScreen.kt", base = base)
    check(
      composeWrite is WriteBack.Outcome.Merged &&
        composeWrite.text == ComposeFixtures.INBOX_SCREEN.replace("Text(b.title", "Text(\"Shipped edit\""),
    ) { "Compose write-back failed in shipped classloader: $composeWrite" }

    val forLoop = Recognizer.recognize("SampleCard.kt", composeShaped, asComponent = true)!!
    check(ComposeFixtures.raws(forLoop.root).any { it.text.startsWith("for (") }) { "the sample's for loop is not RawCode" }
    return "ok"
  }
}
