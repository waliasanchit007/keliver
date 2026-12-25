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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * G3's recorded scopes (MS4-22), against the real Compose API: what the emitter writes for the shared
 * recorder (one stack of command lists, H1), the size inside `inset` (H2), a builder's restart (H3) and a
 * replay that skips what it does not know (M1), and that the `scopes` section of the shared lock is
 * checked like the producers (it can fail).
 */
class RecordedScopeEmitTest {
  private companion object {
    val classpath = (System.getProperty("keliver.composeApi") ?: error("the test task passes keliver.composeApi")).split(File.pathSeparator).map(::File)
    val sources = (System.getProperty("keliver.composeSources") ?: error("the test task passes keliver.composeSources")).split(File.pathSeparator).map(::File)
    val index by lazy { GenericIndex(classpath) }
    val config by lazy { loadValuesConfig(File("values.json")) }

    /** What the values run writes: the call records, then the scopes, appended to the same lock. */
    fun generate(old: ValuesLock = ValuesLock()): ScopeOutput {
      val src = SourceReader(sources)
      val calls = CallRecordEmitter(index, src, config, old).generate()
      return RecordedScopeEmitter(index, src, config, old, calls).generate()
    }

    val first by lazy { generate() }

    const val DRAW_SCOPE = "androidx.compose.ui.graphics.drawscope.DrawScope"
    const val PATH = "androidx.compose.ui.graphics.Path"
  }

  private val guestDrawScope: String get() = first.guest.getValue("dev/keliver/calls/compose/ui/graphics/drawscope/GeneratedRecording.kt")

  /** The scope's extension functions: in the widget API's package (`apiPackage`), where a screen's Compose imports look (MS4-51c). */
  private val guestDrawScopeApi: String get() = first.guest.getValue("dev/keliver/compose/ui/graphics/drawscope/GeneratedRecording.kt")
  private val guestPath: String get() = first.guest.getValue("dev/keliver/calls/compose/ui/graphics/GeneratedRecording.kt")
  private val host: String get() = first.host.values.single()

  /** The text of one generated function: from its declaration to the next blank line. */
  private fun function(text: String, startsWith: String): String {
    val start = text.indexOf(startsWith)
    assertTrue(start >= 0, "no `$startsWith`")
    // A member (indented) ends at the first closing brace at its own indent; a top-level function at the first in column 0.
    return text.substring(start, text.indexOf(if (startsWith.startsWith("  ")) "\n  }\n" else "\n}\n", start))
  }

  @Test fun theScopesAreInTheSharedLockWithTagsNoProducerHas() {
    val scopes = first.lock.scopes
    assertTrue(scopes.size > 80, "${scopes.size} scope members")
    assertTrue("androidx.compose.ui.graphics.drawscope.ContentDrawScope#drawContent()" in scopes)
    assertTrue("$PATH#fillType=" in scopes)
    val tags = first.lock.producers.values.map { it.tag } + scopes.values.map { it.tag }
    assertEquals(tags.size, tags.toSet().size, "producers and scope members share one counter: no tag twice")
    assertTrue(first.lock.nextTag > tags.max())
  }

  /** A screen calls the scopes' members: one that takes a type with Keliver's marker would ask the screen for an opt-in. */
  @Test fun aScopeMemberCannotTakeATypeWithTheMarker() {
    val text = File("values.json").readText()
    val without = text.lines().filterNot { it.startsWith("    \"androidx.compose.ui.graphics.Matrix\": ") }.joinToString("\n")
    assertTrue(without.length < text.length, "values.json lists Matrix")
    val file = File.createTempFile("values", ".json").apply { writeText(without) }
    val src = SourceReader(sources)
    val config = loadValuesConfig(file)
    val calls = CallRecordEmitter(index, src, config, ValuesLock()).generate()
    val e = assertFailsWith<IllegalArgumentException> { RecordedScopeEmitter(index, src, config, ValuesLock(), calls).generate() }
    assertTrue("screenTypes" in e.message.orEmpty() && "[androidx.compose.ui.graphics.Matrix]" in e.message.orEmpty(), e.message)
  }

  @Test fun regeneratingFromItsOwnLockIsAFixpoint() {
    val lock = first.lock
    val again = generate(lock)
    assertEquals(lock, again.lock)
    assertEquals(emptyList(), checkValuesAppendOnly(lock, again.lock))
  }

  /** M5: the `scopes` check is not decoration: a removed member, a changed tag, a changed level and a dropped parameter each fail it. */
  @Test fun theScopesLockCheckCanFail() {
    val lock = first.lock
    val key = "androidx.compose.ui.graphics.drawscope.ContentDrawScope#drawContent()"
    val entry = lock.scopes.getValue(key)
    assertTrue(checkValuesAppendOnly(lock, lock.copy(scopes = lock.scopes - key)).single().let { "scope member $key was removed" in it })
    assertTrue(checkValuesAppendOnly(lock, lock.copy(scopes = lock.scopes + (key to entry.copy(tag = entry.tag + 1000)))).single().contains("changed its tag"))
    assertTrue(checkValuesAppendOnly(lock, lock.copy(scopes = lock.scopes + (key to entry.copy(since = entry.since + 1)))).single().contains("changed its level"))
    val setter = lock.scopes.getValue("$PATH#fillType=")
    assertTrue(checkValuesAppendOnly(lock, lock.copy(scopes = lock.scopes + ("$PATH#fillType=" to setter.copy(wire = emptyMap())))).single().contains("stopped sending"))
  }

  /** M5: through the emitter itself: a member of an old lock that Compose no longer has is reported as removed. */
  @Test fun aScopeMemberComposeNoLongerOffersIsReportedAsRemoved() {
    val gone = "$DRAW_SCOPE#drawThatIsGone(x:Float)"
    val old = first.lock.copy(nextTag = first.lock.nextTag + 1, scopes = first.lock.scopes + (gone to ValuesEntry(first.lock.nextTag, 2, mapOf("x" to 2))))
    assertEquals(listOf("scope member $gone was removed (retire it with a reserved tag instead)"), checkValuesAppendOnly(old, generate(old).lock))
  }

  /** H1: a nested block is recorded on the one shared stack: it pushes a list and runs against `this`, never a recorder of its own. */
  @Test fun aNestedBlockSharesTheRecorder() {
    val clip = function(guestDrawScopeApi, "public fun dev.keliver.calls.compose.ui.graphics.drawscope.DrawScope.clipRect(")
    assertTrue("this.stack.beginBlock()" in clip && "block(this)" in clip && "val blk_block = this.stack.endBlock()" in clip, clip)
    assertFalse("Recording" in clip, "a block's receiver is not a new recorder: $clip")
    // A block of another scope type is a view of the same stack.
    val withTransform = function(guestDrawScopeApi, "public fun dev.keliver.calls.compose.ui.graphics.drawscope.DrawScope.withTransform(")
    assertTrue("transformBlock(dev.keliver.calls.compose.ui.graphics.drawscope.RecordingDrawTransform(this.stack))" in withTransform, withTransform)
    assertTrue("drawBlock(this)" in withTransform, withTransform)
    // Every view reads and writes the stack.
    assertTrue("public class RecordingDrawScope(override val stack: dev.keliver.calls.runtime.CommandStack" in guestDrawScope)
    assertTrue("RecordingContentDrawScope(stack: dev.keliver.calls.runtime.CommandStack" in guestDrawScope)
    assertTrue("DrawScope by RecordingDrawScope(stack)" in guestDrawScope)
    assertTrue("get() = stack.readSize()" in guestDrawScope, "`size` is a read of the stack's size (and says it was read)")
  }

  /** H2: `inset` narrows the size while its blocks run, and a transform's `inset` narrows it for the draw block that follows. */
  @Test fun insetNarrowsTheSizeTheGuestReads() {
    val inset = function(guestDrawScopeApi, "public fun dev.keliver.calls.compose.ui.graphics.drawscope.DrawScope.inset(inset: kotlin.Float, block")
    val narrow = inset.indexOf("this.stack.size = androidx.compose.ui.geometry.Size(cur.width - 2f * inset")
    val run = inset.indexOf("block(this)")
    val restore = inset.indexOf("this.stack.size = cur")
    assertTrue(narrow in 0 until run && run < restore, inset)
    val transformInset = function(guestDrawScopeApi, "public fun dev.keliver.calls.compose.ui.graphics.drawscope.DrawTransform.inset(inset: kotlin.Float)")
    assertTrue("this.stack.size = androidx.compose.ui.geometry.Size(" in transformInset && "this.stack.size = cur" !in transformInset, transformInset)
    // The enclosing command restores what the transform narrowed, after both of its blocks.
    val withTransform = function(guestDrawScopeApi, "public fun dev.keliver.calls.compose.ui.graphics.drawscope.DrawScope.withTransform(")
    assertTrue(withTransform.indexOf("transformBlock(") < withTransform.indexOf("drawBlock(") && withTransform.indexOf("drawBlock(") < withTransform.indexOf("this.stack.size = cur"), withTransform)
  }

  /** H3: a builder's reset and rewind start the list again, keeping the last `fillType` setter (by its lock tag). */
  @Test fun aPathResetStartsANewList() {
    val tag = first.lock.scopes.getValue("$PATH#fillType=").tag
    for (name in listOf("reset", "rewind")) {
      val body = function(guestPath, "  override fun $name()")
      assertTrue("this.stack.restart(intArrayOf($tag))" in body, body)
    }
    assertFalse("this.stack.restart" in function(guestPath, "  override fun close()"))
  }

  /** M1: a replay skips and reports a tag it does not know, and a nested `DrawScope` block replays `drawContent` on the ContentDrawScope. */
  @Test fun theReplaySkipsWhatItDoesNotKnow() {
    assertFalse("error(\"unknown" in host, "no replay throws for an unknown tag")
    assertTrue("ScopeReplayMismatches.unknownCommand(\"DrawScope\", tag)" in host)
    assertTrue("ScopeReplayMismatches.unknownCommand(\"Path\", tag)" in host)
    val tag = first.lock.scopes.getValue("androidx.compose.ui.graphics.drawscope.ContentDrawScope#drawContent()").tag
    assertTrue("$tag -> drawContent(" in host.substringAfter("replayContentDrawScopeOwn"), "the sub-scope has its own case")
    assertTrue("if (this is androidx.compose.ui.graphics.drawscope.ContentDrawScope && replayContentDrawScopeOwn(c" in host, "the scope it extends tries the sub-scope's commands")
    assertTrue("internal fun androidx.compose.ui.graphics.drawscope.ContentDrawScope.replayContentDrawScopeOwn(" in host)
  }

  /**
   * MS4-45: the semantics receiver's properties are extension properties in Compose; each `var` that crosses is a
   * recorded setter, written in the widget API's package (where the same-source rewrite looks), whose own `error`
   * recorder must not capture the getter's `error(...)`.
   */
  @Test fun semanticsPropertiesAreExtensionSetters() {
    val recv = "androidx.compose.ui.semantics.SemanticsPropertyReceiver"
    val api = first.guest.getValue("dev/keliver/compose/ui/semantics/GeneratedRecording.kt")
    for (name in listOf("contentDescription", "stateDescription", "testTag", "traversalIndex", "isTraversalGroup", "role", "maxTextLength", "contentType")) {
      assertTrue("$recv#$name=" in first.lock.scopes, "$name is a recorded setter in the lock")
      assertTrue("public var dev.keliver.calls.compose.ui.semantics.SemanticsPropertyReceiver.$name:" in api, "$name is an extension property in the API package")
    }
    assertTrue("public typealias SemanticsPropertyReceiver = dev.keliver.calls.compose.ui.semantics.SemanticsPropertyReceiver" in api)
    // `error(text)` is a recorded function of the same package, so a getter's own failure names kotlin.error.
    assertTrue("get() = kotlin.error(\"not readable\")" in api && "get() = error(" !in api, "no getter resolves error() to the recorded one")
    // The role is the widget API's hand-mirrored Role (an int on the wire), not a second Role class.
    val role = function(api, "public var dev.keliver.calls.compose.ui.semantics.SemanticsPropertyReceiver.role:")
    assertTrue("dev.keliver.compose.ui.semantics.Role" in role && "RoleCodec.toJson(value)" in role, role)
    assertTrue("decoding { decodeRole(a.getValue(\"role\")) }?.let { role = it }" in host, "the host decodes the int to Compose's Role, and an unknown int sets none")
    // `awtRole` is desktop-only: not in the guest API, not even as a stub.
    assertFalse("awtRole" in api, "awtRole is excluded")
    assertFalse("$recv#awtRole=" in first.lock.scopes)
    // A callback function that needs a value back from the guest is a stub with the reason (K13).
    assertTrue("`SemanticsPropertyReceiver.getTextLayoutResult` is not recorded: a parameter's type does not cross" in api)
    assertTrue("`SemanticsPropertyReceiver.onImeAction` is not recorded: a parameter's type does not cross" in api)
    // MS4-45 slice 2: the actions are written by hand (the config's `excluded`): no stub, no command, no lock entry.
    for (name in listOf("onClick", "onLongClick", "customActions", "fillableData", "onFillData", "pageDown", "setText")) {
      assertFalse(".SemanticsPropertyReceiver.$name(" in api || ".SemanticsPropertyReceiver.$name:" in api, "$name is left to the hand-written declarations")
      assertFalse(first.lock.scopes.keys.any { it.startsWith("$recv#$name") }, "$name has no lock entry")
    }
  }

  /**
   * MS4-45 slice 2 (review L3): a name in the semantics scope's `excluded` list leaves the generated guest API (no stub),
   * so it must be declared by hand; else a guest gets a bare "unresolved reference" and every overload vanishes silently.
   * `awtRole` is the one exclusion that is deliberately not declared (desktop-only).
   */
  @Test fun everyExcludedSemanticsNameHasAHandDeclaration() {
    val excluded = config.scopes.first { it.type == "androidx.compose.ui.semantics.SemanticsPropertyReceiver" }.excluded - "awtRole"
    val hand = File("../keliver-compose-core-compose/src/commonMain/kotlin/dev/keliver/compose/ui/semantics/SemanticsActions.kt").readText()
    for (name in excluded) {
      val declared = Regex("""public (fun|var) SemanticsPropertyReceiver\.$name\b""").containsMatchIn(hand)
      assertTrue(declared, "`$name` is excluded from the generated semantics API but SemanticsActions.kt does not declare it")
    }
  }

  @Test fun theHostValueIsTheOnlyOneTheRecorderCarries() {
    val bad = ScopeConfig(type = config.scopes.first { it.type == DRAW_SCOPE }.type, hostValues = setOf("center"))
    val broken = ValuesConfig(
      guestRoot = config.guestRoot,
      hostPackage = config.hostPackage,
      packages = config.packages,
      excludeTypes = config.excludeTypes,
      excludeKeys = config.excludeKeys,
      allowMutable = config.allowMutable,
      scopes = config.scopes.filter { it.type != DRAW_SCOPE && it.type != "androidx.compose.ui.graphics.drawscope.ContentDrawScope" } + bad,
    )
    val src = SourceReader(sources)
    val calls = CallRecordEmitter(index, src, broken, ValuesLock()).generate()
    val failure = runCatching { RecordedScopeEmitter(index, src, broken, ValuesLock(), calls).generate() }.exceptionOrNull()
    assertTrue(failure?.message?.contains("only size") == true, "$failure")
  }
}
