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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.wire

import java.io.File
import java.util.jar.JarFile
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * The finder for the next value decoder that would throw in a released host (no lock level sees a name inside a value). It
 * feeds EVERY serializer object of this library an unknown kind and an unknown key and fails when one throws. A serializer
 * added later is picked up by itself; [LOCK_FORMS] fails the build when `values.lock.json` names a form that no serializer here
 * is listed for.
 */
class UnknownFormsAreNeverThrownTest {
  private val unknowns = listOf(
    "\"zzUnknown\"",
    "{\"zzUnknown\":1}",
    "{\"zzUnknown\":[\"zzUnknown\"]}",
    "{\"k\":\"zzUnknown\"}",
    "{\"t\":\"zzUnknown\",\"zzKey\":{}}",
    "[\"zzUnknown\"]",
    "[{\"zzUnknown\":{}}]",
    "7777",
    "{}",
    "[]",
  )

  /**
   * The compiler's serializers ([serializers] skips them: they read a wire object's keys themselves, strictly unless the
   * class says otherwise). Every one must ignore an unknown key under whatever Json reads it. A new class fails here.
   */
  private val generated: Map<String, String> = mapOf(
    "remote.RemoteCommand" to """{"seq":1,"member":1,"args":{},"zzKey":1}""",
    "remote.RemoteObjectWire" to """{"id":"a","type":1,"init":{},"observed":[],"commands":[{"seq":1,"member":1,"args":{},"zzKey":1}],"zzKey":1}""",
    "remote.RemoteReport" to """{"zzKey":1}""",
  )

  @Test fun everyGeneratedSerializerIgnoresAnUnknownKey() {
    val found = classes()
      .filter { it.name.endsWith("\$\$serializer") }
      .map { c -> c.declaredFields.first { it.name == "INSTANCE" }.apply { isAccessible = true }.get(null) as KSerializer<*> }
      .filter { !it.descriptor.isInline }
      .associateBy { it.descriptor.serialName.removePrefix("dev.keliver.compose.") }
    assertTrue(found.keys == generated.keys, "generated serializers: ${found.keys}, listed: ${generated.keys}")
    for ((name, json) in generated) Json.decodeFromString(found.getValue(name), json)
  }

  private fun classes(): List<Class<*>> {
    val source = File(JsonCodec::class.java.protectionDomain.codeSource.location.toURI())
    val names = if (source.isDirectory) {
      source.walkTopDown().filter { it.extension == "class" }.map { it.relativeTo(source).path }.toList()
    } else {
      JarFile(source).use { jar -> jar.entries().asSequence().map { it.name }.filter { it.endsWith(".class") }.toList() }
    }
    return names.asSequence()
      .map { it.removeSuffix(".class").replace(File.separatorChar, '.').replace('/', '.') }
      .filter { it.startsWith("dev.keliver.compose.") }
      .map { Class.forName(it, false, javaClass.classLoader) }
      .toList()
  }

  private fun serializers(): List<KSerializer<*>> {
    return classes()
      .filter { KSerializer::class.java.isAssignableFrom(it) && !it.name.endsWith("\$\$serializer") }
      .mapNotNull { c -> c.fields.plus(c.declaredFields).firstOrNull { it.name == "INSTANCE" }?.apply { isAccessible = true }?.get(null) }
      .map { it as KSerializer<*> }
      .toList()
  }

  /**
   * How each text form `values.lock.json` names is read: the serializer [noSerializerThrowsOnAnUnknownForm] feeds, or, for a
   * form with no serializer here, why nothing in this library can throw on it. A new form fails [everyLockFormIsCovered]
   * until it is added.
   */
  private val lockForms: Map<String, String> = mapOf(
    "animated-ref" to "animation.core.AnimatedRefCodec",
    "animation-spec" to "animation.core.AnimationSpecWireCodec",
    "annotated-string" to "wire.AnnotatedStringWire\$Codec",
    "call-record" to "wire.CallRecordWire\$Codec",
    "defaults-call" to "material3.ButtonColors\$Codec",
    "enter-exit-transition" to "animation.EnterTransitionCodec",
    "image-vector" to "ui.graphics.vector.ImageVectorCodec",
    "keyboard-actions" to "wire.KeyboardActionsWire\$Codec",
    "per-frame" to "wire.PerFrameForm\$Codec",
    "selectable-dates" to "material3.SelectableDatesAnswerCodec",
    "transformed-text" to "wire.TransformedTextWire\$Codec",
    "window-insets" to "foundation.layout.WindowInsetsCodec",
    "lazy-runs" to "none: a string property; LazyRuns.read answers null (LazyRunsTest) and the host reports it (LazyShapeTest)",
    "per-frame-layer" to "none: a host compiles it with PerFrameForm.compile, whose PerFrameFormException it catches",
    "recorded-draw" to "none: a host compiles it with RecordedDrawForm.compile, whose PerFrameFormException it catches",
    "style-wire" to "none: StyleWireCheck only lists problems, it never throws",
    "reveal-ack" to "none: written by the guest (keliver-nav), read by the host's reveal code, not a value decoder",
    "reveal-answers" to "none: written by the guest (keliver-nav), read by the host's reveal code, not a value decoder",
    "semantics-actions" to "none: keliver-compose-core-compose's, not a value decoder",
  )

  @Test fun everyLockFormIsCovered() {
    val lock = File("../keliver-compose-generator/values.lock.json").readText()
    val forms = Json.parseToJsonElement(lock).jsonObject.getValue("forms").jsonObject.keys
    assertTrue(forms.isNotEmpty())
    assertTrue(forms.all { it in lockForms }, "forms with no entry in lockForms: ${forms - lockForms.keys}")
    val found = serializers().map { it.javaClass.name.removePrefix("dev.keliver.compose.") }.toSet()
    val missing = lockForms.values.filter { !it.startsWith("none:") && it !in found }
    assertTrue(missing.isEmpty(), "named serializers not found by the scan: $missing")
  }

  @Test fun noSerializerThrowsOnAnUnknownForm() {
    val found = serializers()
    assertTrue(found.size > 30, "the scan found only ${found.size} serializers")
    val thrown = mutableListOf<String>()
    val sink = WireMismatches.sink
    WireMismatches.sink = {}
    try {
      for (serializer in found) {
        for (json in unknowns) {
          try {
            Json.decodeFromString(serializer, json)
          } catch (e: Throwable) {
            thrown += "${serializer.javaClass.name.removePrefix("dev.keliver.compose.")} $json: ${e::class.simpleName}"
            break
          }
        }
      }
    } finally {
      WireMismatches.sink = sink
      WireMismatches.reset()
    }
    assertTrue(thrown.isEmpty(), "${thrown.size} of ${found.size} throw:\n" + thrown.joinToString("\n"))
  }
}
