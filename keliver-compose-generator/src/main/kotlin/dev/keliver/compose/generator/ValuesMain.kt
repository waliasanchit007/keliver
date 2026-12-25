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
package dev.keliver.compose.generator

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The file name of the guest's generated mirrors, in each package. */
const val GENERATED_CALLS = "GeneratedCalls.kt"

/** The file name of the guest's recorded scopes (MS4-22, G3), in each package that has one. */
const val GENERATED_RECORDING = "GeneratedRecording.kt"

/** The file name of the host's replay of recorded scopes (MS4-22, G3). */
const val GENERATED_SCOPE_REPLAY = "GeneratedScopeReplay.kt"

/** The file name of the host's generated replay. */
const val GENERATED_REPLAY = "GeneratedReplay.kt"

fun loadValuesConfig(file: File): ValuesConfig {
  val o = Json.parseToJsonElement(file.readText()).jsonObject
  fun strings(key: String) = o[key]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
  return ValuesConfig(
    guestRoot = o.getValue("guestRoot").jsonPrimitive.content,
    hostPackage = o.getValue("hostPackage").jsonPrimitive.content,
    packages = strings("packages"),
    excludeTypes = strings("excludeTypes").toSet(),
    excludeKeys = o["excludeKeys"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
    allowMutable = strings("allowMutable").toSet(),
    scopes = o["scopes"]?.jsonArray?.map { s ->
      val so = s.jsonObject
      fun ss(key: String) = so[key]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
      ScopeConfig(
        type = so.getValue("type").jsonPrimitive.content,
        kind = so["kind"]?.jsonPrimitive?.content?.let { ScopeKind.valueOf(it.uppercase()) } ?: ScopeKind.SCOPE,
        hostValues = ss("hostValues").toSet(),
        errors = so["errors"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
        factory = so["factory"]?.jsonPrimitive?.content,
        extensionPackages = ss("extensionPackages"),
        stubs = ss("stubs").toSet(),
        hostSupplied = so["hostSupplied"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
        sizeChange = so["sizeChange"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
        restarts = ss("restarts").toSet(),
        keepOnRestart = ss("keepOnRestart").toSet(),
        apiPackage = so["apiPackage"]?.jsonPrimitive?.content == "true",
        excluded = ss("excluded").toSet(),
        companionConstants = so["companionConstants"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
      )
    }.orEmpty(),
    widgetAliases = strings("widgetAliases"),
    widgetAliasSkip = strings("widgetAliasSkip").toSet(),
    defaultOverrides = o["defaultOverrides"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
    sameDefaults = o["sameDefaults"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
    changedDefaults = changedDefaultsOf(o),
    screenTypes = o["screenTypes"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
    notImplementable = o["notImplementable"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
    constantFields = o["constantFields"]?.jsonObject?.mapValues { c -> c.value.jsonObject.mapValues { it.value.jsonPrimitive.content } }.orEmpty(),
  )
}

/** What one values generation wrote (or, with `--check`, would have), for a test or the task's log. */
class ValuesRun(val problems: List<String>, val output: ValuesOutput)

/**
 * The shared `values` generation (MS4-42): `--values --config values.json --lock values.lock.json
 * --classpath … --sources … --out-guest <dir> --out-host <dir> --out-editor <file> [--check]`.
 * Like a widget group's run it touches only its own files (`GeneratedCalls.kt` under the guest root,
 * `GeneratedReplay.kt` under the host root), and never exits.
 */
fun runValues(args: List<String>): ValuesRun {
  fun arg(name: String) = args[args.indexOf(name) + 1]
  val check = "--check" in args
  val config = loadValuesConfig(File(arg("--config")))
  val lockFile = File(arg("--lock"))
  val oldLock = if (lockFile.exists()) lockJson.decodeFromString(ValuesLock.serializer(), lockFile.readText()) else ValuesLock()
  val classpath = arg("--classpath").split(File.pathSeparator).map(::File)
  val sources = arg("--sources").split(File.pathSeparator).map(::File)
  val index = GenericIndex(classpath)
  val src = SourceReader(sources)
  val calls = CallRecordEmitter(index, src, config, oldLock).generate()
  // G3's recorded scopes are their own emitter on the same run: they read which types have mirrors,
  // append their members to the same lock, and write their own files (GeneratedRecording.kt, GeneratedScopeReplay.kt).
  val scopes = if (config.scopes.isEmpty()) null else RecordedScopeEmitter(index, src, config, oldLock, calls).generate()
  val joined = if (scopes == null) {
    calls
  } else {
    val r = calls.report
    val report = ValuesReport(r.types, r.producers, r.members, r.readableProperties, r.propertyStubs, r.rejected + scopes.rejected.mapKeys { "recorded scope, ${it.key}" }, r.aliases, r.screenTypes)
    ValuesOutput(calls.guest + scopes.guest, calls.host + scopes.host, calls.editor, calls.editorValues, scopes.lock, report, calls.mirrored, calls.lateFieldProblems + scopes.lateFieldProblems)
  }
  // Design §45: the form grammar the sources name (`--forms-source`, with `--forms-root` the repository), else the old lock's forms as they were.
  val formProblems = mutableListOf<String>()
  val formGoldenFiles = linkedMapOf<File, String>()
  val lockWithForms = if ("--forms-source" in args) {
    val (found, problems) = readForms(arg("--forms-source").split(File.pathSeparator).map(::File), File(arg("--forms-root")))
    formProblems += problems
    val goldens = readFormGoldens(File(arg("--forms-goldens")))
    withForms(oldLock, joined.lock, found, goldens).also {
      formProblems += formGoldenProblems(it, goldens)
      // The goldens as constants in the modules' tests (`--out-form-goldens`, a path list): one file each, compared byte for byte.
      if ("--out-form-goldens" in args) {
        for (dir in arg("--out-form-goldens").split(File.pathSeparator)) formGoldenFiles[File(dir, "dev/keliver/compose/formgoldens/GeneratedFormGoldens.kt")] = formGoldensKotlin(it, goldens)
      }
    }
  } else {
    joined.lock.copy(forms = oldLock.forms)
  }
  val out = ValuesOutput(joined.guest, joined.host, joined.editor, joined.editorValues, lockWithForms, joined.report, joined.mirrored, joined.lateFieldProblems)

  val guestRoot = File(arg("--out-guest"))
  val hostRoot = File(arg("--out-host"))
  val editorFile = File(arg("--out-editor"))
  val editorValuesFile = File(arg("--out-editor-values"))
  // MS4-23 (design §33): the values lock's ComposeApi constants (key `values`), under file names this run owns.
  val valuesHeader = "// Code generated by keliver-compose-generator (MS4-42, call records, shared values lock). DO NOT EDIT.\n"
  val valuesWhat = "the values lock (values.lock.json)"
  val composeApiGuest = ComposeApiEmit.guest(valuesHeader, "dev/keliver/calls/api/$GENERATED_CALLS", "dev.keliver.calls.api", valuesWhat, ComposeApiEmit.VALUES_KEY, out.lock.level)
  val composeApiHost = ComposeApiEmit.host(valuesHeader, "dev/keliver/calls/composeui/api/$GENERATED_REPLAY", "dev.keliver.calls.composeui.api", valuesWhat, ComposeApiEmit.VALUES_KEY, out.lock.level)
  val expected = buildMap {
    for ((path, text) in out.guest + composeApiGuest) put(File(guestRoot, path), text)
    for ((path, text) in out.host + composeApiHost) put(File(hostRoot, path), text)
    put(editorFile, out.editor)
    put(editorValuesFile, out.editorValues)
    put(File(arg("--out-report")), out.report.text())
    putAll(formGoldenFiles)
    put(lockFile, lockJson.encodeToString(ValuesLock.serializer(), out.lock) + "\n")
  }
  // One of the values' own files the generator no longer writes is stale; nothing else is looked at.
  val stale = guestRoot.walk().filter { it.name == GENERATED_CALLS || it.name == GENERATED_RECORDING || it.name == GENERATED_CALL_ALIASES }.toList() +
    hostRoot.walk().filter { it.name == GENERATED_REPLAY || it.name == GENERATED_SCOPE_REPLAY }.toList() +
    editorValuesFile.parentFile.walk().filter { it.name == editorValuesFile.name }.toList()
  val staleFiles = stale.filter { it !in expected }

  val problems = (checkValuesAppendOnly(oldLock, out.lock) + formProblems + out.lateFieldProblems + config.defaultsProblems()).toMutableList()
  if (check) {
    for ((file, text) in expected) if (!file.exists() || file.readText() != text) problems += "$file is out of date"
    staleFiles.forEach { problems += "$it is stale" }
    if (problems.isEmpty()) println("checkComposeApi: up to date (values, level ${out.lock.level})")
  } else if (problems.isEmpty()) {
    staleFiles.forEach { it.delete() }
    for ((file, text) in expected) {
      file.parentFile.mkdirs()
      file.writeText(text)
    }
    val r = out.report
    println("generated values: level ${out.lock.level}, ${r.types} types, ${r.producers} producers, ${r.members} receiver members, ${r.readableProperties} readable properties, ${r.propertyStubs} property stubs")
    for ((reason, what) in r.rejected) println("  not crossing ($reason): ${what.size}")
  }
  return ValuesRun(problems, out)
}
