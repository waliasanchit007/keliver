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
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.Handle
import dev.keliver.portal.document.OpBatch
import dev.keliver.portal.document.OpEnvelope
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.lit
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * K3 last review round, through the relay: write-back never silently
 * destroys author code. A change that cannot be written without losing code
 * is refused — the file is untouched. K4 §7a: when the relay can tell at the
 * edit (it plans the write then), the edit itself is refused; when only the
 * write can (the file changed in between), or the write fails, the refusal
 * or failure is the screen's write-back status, sent on the change stream the
 * editor listens to. A RawCode replacement that could not stand as that one
 * statement is refused as an op, up front.
 */
class WriteBackStatusRelayTest {
  private val home = """
    package app.screens

    import androidx.compose.runtime.Composable
    import dev.keliver.layout.compose.Column
    import dev.keliver.material.compose.StyledText

    @Composable
    fun HomeScreen(bindings: HomeScreenBindings) {
      Column {
        // keep me
        Legacy(bindings.title)
        StyledText(text = "a"); StyledText(text = "b")
      }
    }

    private fun helper() = Unit

    interface HomeScreenBindings {
      val title: String
    }
  """.trimIndent() + "\n"

  private class Fixture(val file: File, val svc: DocumentService, val events: ByteArrayOutputStream)

  private fun fixture(text: String = home, dir: File = Files.createTempDirectory("k3-writeback").toFile().apply { deleteOnExit() }): Fixture {
    val file = File(dir, "home.kt").apply { writeText(text) }
    val svc = DocumentService.fromFileOrTree(
      screenKey = "k3-writeback-${System.nanoTime()}/home",
      treeJson = null,
      onProjected = {},
      kotlinFile = file,
      functionName = "HomeScreen",
      packageName = "app.screens",
    )
    val events = ByteArrayOutputStream()
    svc.subscribe(events)
    return Fixture(file, svc, events)
  }

  private fun DocumentService.batch(vararg ops: DocOp) = OpBatch(doc.version, OpEnvelope("t", 0L), ops.toList())
  private fun DocumentService.children() = (doc.root as DocNode.Widget).children

  /** Waits for the write-back of [version] to be reported. */
  private fun awaitStatus(svc: DocumentService, version: Long): DocumentService.WriteBackStatus {
    val deadline = System.currentTimeMillis() + 30_000
    while (System.currentTimeMillis() < deadline) {
      svc.writeBack?.takeIf { it.version == version }?.let { return it }
      Thread.sleep(25)
    }
    return assertNotNull(svc.writeBack?.takeIf { it.version == version }, "write-back of v$version reported")
  }

  /**
   * Waits (bounded, like [awaitStatus]) until the change stream carries every one of [needles]. The status is set
   * before its event is written to the stream, so a test that reads the stream right after [awaitStatus] races it.
   */
  private fun awaitEvent(f: Fixture, vararg needles: String): String {
    val deadline = System.currentTimeMillis() + 30_000
    while (System.currentTimeMillis() < deadline) {
      val text = f.events.toString()
      if (needles.all { it in text }) return text
      Thread.sleep(25)
    }
    val text = f.events.toString()
    assertTrue(needles.all { it in text }, "the change stream carries ${needles.toList()}: $text")
    return text
  }

  /**
   * K3 fifth review, S-a: deleting a use of a local declaration is not moving
   * it out of scope — the delete is accepted AND written in place (it was
   * refused at write-back, wedging the screen).
   */
  @Test fun deletingAUseOfALocalDeclarationIsWrittenInPlace() {
    val text = """
      package app.screens

      import androidx.compose.runtime.Composable
      import dev.keliver.layout.compose.Column
      import dev.keliver.material.compose.StyledText

      @Composable
      fun HomeScreen(bindings: HomeScreenBindings) {
        Column {
          val label = "x"
          Legacy(label)
          StyledText(text = "a")
        }
      }

      interface HomeScreenBindings
    """.trimIndent() + "\n"
    val f = fixture(text)
    val ack = f.svc.submit(f.svc.batch(DocOp.DeleteNode(f.svc.children()[1].handle)))
    assertTrue(ack.ok, ack.error)
    val status = awaitStatus(f.svc, ack.version)
    assertEquals("surgical", status.outcome, status.toString())
    assertEquals(text.replace("    Legacy(label)\n", ""), f.file.readText())
  }

  @Test fun theReviewersInsertIsWrittenInPlace() {
    val f = fixture()
    val node = DocNode.Widget(Handle(0), "StyledText", mapOf("text" to PropValue.Bind("title")))
    val ack = f.svc.submit(f.svc.batch(DocOp.InsertNode(f.svc.doc.root.handle, f.svc.children()[0].handle, node)))
    assertTrue(ack.ok, ack.error)
    val status = awaitStatus(f.svc, ack.version)
    assertEquals("surgical", status.outcome, status.toString())
    assertEquals(
      home.replace("    Legacy(bindings.title)\n", "    Legacy(bindings.title)\n    StyledText(\n      text = bindings.title,\n    )\n"),
      f.file.readText(),
    )
  }

  /**
   * K4 §7a preflight: a change write-back would refuse is refused when it is
   * made — the document never takes it, so nothing blocks the next edit.
   */
  @Test fun aChangeThatWouldLoseCodeIsRefusedAsAnOp() {
    val f = fixture()
    // `b` shares a line with `a`: it cannot be cut on its own, and a full export would drop the comment, RawCode and helper.
    val (_, a, b) = f.svc.children()
    val move = DocOp.MoveNode(b.handle, f.svc.doc.root.handle, f.svc.children()[0].handle)
    val dry = f.svc.dryRun(f.svc.batch(move))
    val ack = f.svc.submit(f.svc.batch(move))
    assertFalse(ack.ok)
    assertEquals(dry.error, ack.error)
    assertTrue("without losing code" in ack.error!! && "home.kt" in ack.error!! && "make this change in code" in ack.error!!, ack.error)
    assertEquals(0L, f.svc.doc.version)
    assertEquals(listOf(a.handle, b.handle), f.svc.children().drop(1).map { it.handle })
    // Nothing is wedged: the next edit is written.
    val next = f.svc.submit(f.svc.batch(DocOp.SetProp(a.handle, "text", lit("A"))))
    assertTrue(next.ok, next.error)
    assertEquals("surgical", awaitStatus(f.svc, next.version).outcome)
    assertEquals(home.replace("\"a\"", "\"A\""), f.file.readText())
  }

  /** [home] with `a` and `b` on lines of their own: moving `b` is written in place. */
  private val separate = home.replace("StyledText(text = \"a\"); StyledText(text = \"b\")", "StyledText(text = \"a\")\n    StyledText(text = \"b\")")

  /**
   * What the op-time plan cannot see: the file changes between the edit and
   * its write. Moving `b` is accepted against [separate]; before the write
   * runs, an IDE save puts `a` and `b` back on one line ([home] — it still
   * reads as the same document, so the writer merges onto it) and the move
   * can no longer be written: refused at write time. The fixture's file is
   * [home] after this.
   */
  private fun refusedAtWrite(f: Fixture): Pair<Long, DocumentService.WriteBackStatus> {
    val (_, _, b) = f.svc.children()
    val ack = f.svc.submit(f.svc.batch(DocOp.MoveNode(b.handle, f.svc.doc.root.handle, f.svc.children()[0].handle)))
    assertTrue(ack.ok, ack.error)
    f.file.writeText(home) // well inside the 400 ms debounce
    return ack.version to awaitStatus(f.svc, ack.version)
  }

  @Test fun aChangeTheFileCannotTakeByTheTimeItIsWrittenIsRefusedAndTheFileIsUntouched() {
    val f = fixture(separate)
    val (_, a, b) = f.svc.children()
    val (_, status) = refusedAtWrite(f)
    assertEquals("refused", status.outcome, status.toString())
    assertTrue("without losing code" in status.message && "home.kt" in status.message, status.message)
    assertEquals(home, f.file.readText(), "the file is untouched")
    // The editor hears it on the change stream ...
    awaitEvent(f, "\"writeBack\":{", "\"outcome\":\"refused\"")
    // ... and an undo writes the file as it was (nothing to write: it is unchanged).
    assertTrue(f.svc.undo("t").ok)
    assertEquals("surgical", awaitStatus(f.svc, f.svc.doc.version).outcome)
    assertEquals(home, f.file.readText())
    assertEquals(listOf(a.handle, b.handle), f.svc.children().drop(1).map { it.handle })
  }

  /**
   * S4: reading the file again (here: a component or token changed, so the
   * relay re-reads it) replaces a refused change with the file — and says so,
   * explicitly, on the stream; an ordinary read says the file was read.
   */
  @Test fun aReReadThatDiscardsARefusedChangeSaysSo() {
    val f = fixture(separate)
    assertEquals("refused", refusedAtWrite(f).second.outcome)
    assertTrue(reingestWhenIdle(f.svc))
    val status = assertNotNull(f.svc.writeBack)
    assertEquals("discarded", status.outcome, status.toString())
    assertFalse(status.written)
    assertTrue("could not be written" in status.message && "discarded" in status.message, status.message)
    awaitEvent(f, "\"outcome\":\"discarded\"")
    assertEquals(home, f.file.readText())
    // An IDE edit with nothing unwritten: the status says the file was read (it clears the editor's warning).
    val edited = home.replace("\"a\"", "\"A\"")
    f.file.writeText(edited)
    assertEquals(DocumentService.FileChange.INGESTED, f.svc.fileChanged(edited))
    val read = assertNotNull(f.svc.writeBack)
    assertEquals("external", read.outcome, read.toString())
    assertTrue(read.written)
  }

  /**
   * S6: after a refusal at write time every later edit is refused too (the
   * document keeps the change that cannot be written; the preflight lets an
   * edit through when the document before it could not be written either —
   * this edit is not why). The status says so, names the version that first
   * failed, and how to get out of it.
   */
  @Test fun aRefusalBlocksLaterEditsAndSaysWhichChangeFirstFailed() {
    val f = fixture(separate)
    val (_, a, b) = f.svc.children()
    val (firstVersion, refused) = refusedAtWrite(f)
    assertEquals("refused", refused.outcome)
    assertTrue("undo it (from the session that made it) or make it in code" in refused.message, refused.message)
    assertTrue("until then no edit to this screen is written" in refused.message, refused.message)
    val later = f.svc.submit(f.svc.batch(DocOp.SetProp(a.handle, "text", lit("A"))))
    assertTrue(later.ok, later.error)
    val blocked = awaitStatus(f.svc, later.version)
    assertEquals("refused", blocked.outcome)
    assertTrue("v$firstVersion" in blocked.message && "earlier change" in blocked.message, blocked.message)
    assertEquals(home, f.file.readText())
    // Undoing both writes the file again; the same move made now is refused as an op (the file is [home]).
    assertTrue(f.svc.undo("t").ok)
    assertTrue(f.svc.undo("t").ok)
    assertEquals("surgical", awaitStatus(f.svc, f.svc.doc.version).outcome)
    val again = f.svc.submit(f.svc.batch(DocOp.MoveNode(b.handle, f.svc.doc.root.handle, f.svc.children()[0].handle)))
    assertFalse(again.ok)
    assertFalse("earlier change" in again.error!!, again.error)
    assertTrue("make this change in code" in again.error!!, again.error)
  }

  /** S5: moving a declaration after its use is refused as an op (it would read back but not compile). */
  @Test fun aDeclarationMovedAfterItsUseIsRefusedAsAnOp() {
    val text = home.replace("    // keep me\n", "    val label = \"hi\"\n    // keep me\n")
      .replace("Legacy(bindings.title)", "Legacy(label)")
    assertTrue("val label" in text && "Legacy(label)" in text)
    val f = fixture(text)
    val (decl, use) = f.svc.children()
    val ack = f.svc.submit(f.svc.batch(DocOp.MoveNode(decl.handle, f.svc.doc.root.handle, use.handle)))
    assertFalse(ack.ok)
    assertTrue("`label`" in ack.error.orEmpty(), ack.error)
    assertFalse(f.svc.dryRun(f.svc.batch(DocOp.MoveNode(decl.handle, f.svc.doc.root.handle, use.handle))).ok)
    assertEquals(text, f.file.readText())
  }

  @Test fun aWriteFailureIsReportedNotSwallowed() {
    val f = fixture()
    assertTrue(f.file.setWritable(false))
    try {
      val a = f.svc.children()[1]
      val ack = f.svc.submit(f.svc.batch(DocOp.SetProp(a.handle, "text", lit("A"))))
      assertTrue(ack.ok, ack.error)
      val status = awaitStatus(f.svc, ack.version)
      assertEquals("failed", status.outcome, status.toString())
      assertEquals(home, f.file.readText())
    } finally {
      f.file.setWritable(true)
    }
  }

  /** The screen is written but its Compiled_ sibling is not: the status must not say the change is not in the file. */
  @Test fun aCompiledVersionFailureDoesNotDenyTheWrite() {
    val f = fixture()
    File(f.file.parentFile, "Compiled_home.kt").mkdirs() // a directory: writing it fails
    val a = f.svc.children()[1]
    val ack = f.svc.submit(f.svc.batch(DocOp.SetProp(a.handle, "text", lit("A"))))
    val status = awaitStatus(f.svc, ack.version)
    assertEquals("surgical", status.outcome, status.toString())
    assertTrue("Compiled_home.kt" in status.message && "not in the file" !in status.message, status.message)
    assertEquals(home.replace("\"a\"", "\"A\""), f.file.readText())
  }

  private fun setText(f: Fixture, handleIndex: Int, text: String): Long {
    val ack = f.svc.submit(f.svc.batch(DocOp.SetProp(f.svc.children()[handleIndex].handle, "text", lit(text))))
    assertTrue(ack.ok, ack.error)
    awaitStatus(f.svc, ack.version)
    return ack.version
  }

  private fun stampOf(dir: File) = File(dir, "Compiled_home.kt")

  /**
   * MS4-37 gate: the stamp is a digest of the written source — an edit and its undo (the
   * output the same) leave it byte-identical (content and mtime); an edit that changes the
   * source changes it once; the same source on another relay/store stamps the same number.
   */
  @Test fun theStampChangesOnlyWhenTheWrittenSourceDoes() {
    val dir = Files.createTempDirectory("ms4-37").toFile().apply { deleteOnExit() }
    val f = fixture(dir = dir)
    val a = f.svc.children()[1].handle
    setText(f, 1, "A")
    val stamp = stampOf(dir)
    val afterA = stamp.readText()
    assertTrue(afterA.contains("= ${DocumentService.sourceDigest(f.file.readText())}\n"), afterA)
    val mtime = stamp.lastModified()
    Thread.sleep(1100)
    // An edit that rewrites the same text, then one to B and back to A: the stamp reads A again, untouched on A -> A.
    setText(f, 1, "A")
    assertEquals(afterA, stamp.readText())
    assertEquals(mtime, stamp.lastModified(), "an unchanged stamp is not rewritten")
    setText(f, 1, "B")
    val afterB = stamp.readText()
    assertTrue(afterB != afterA)
    setText(f, 1, "A")
    assertEquals(afterA, stamp.readText(), "the same source stamps the same number")
    assertEquals(a, f.svc.children()[1].handle)
    // Line endings do not change the digest.
    assertEquals(DocumentService.sourceDigest("a\nb\n"), DocumentService.sourceDigest("a\r\nb\r\n"))
    // Another store, the same source: the same stamp.
    val dir2 = Files.createTempDirectory("ms4-37b").toFile().apply { deleteOnExit() }
    val g = fixture(dir = dir2)
    setText(g, 1, "A")
    assertEquals(afterA, stampOf(dir2).readText())
  }

  /** MS4-37 gate, a real screen: portal-app-lib's `main.kt` ingested, edited, edited back — file and stamp byte-identical to the first write. */
  @Test fun aRealScreenRoundTripsWithOneStampChangePerRealChange() {
    var root: File? = File("").absoluteFile
    while (root != null && !File(root, "keliver.portal.json").isFile) root = root.parentFile
    val real = File(requireNotNull(root) { "repo root not found" }, "portal-app-lib/src/commonMain/kotlin/screens/main.kt").readText()
    val dir = Files.createTempDirectory("ms4-37d").toFile().apply { deleteOnExit() }
    val file = File(dir, "main.kt").apply { writeText(real) }
    val svc = DocumentService.fromFileOrTree(
      "ms4-37-real-${System.nanoTime()}/main",
      null,
      {},
      file,
      "MainScreen",
      "dev.keliver.portalpublished.screens",
    )
    fun find(n: DocNode): DocNode.Widget? = (n as? DocNode.Widget)?.let { w -> if (w.type.contains("Button")) w else w.children.firstNotNullOfOrNull(::find) }
    val button = requireNotNull(find(svc.doc.root)) { "no Button in main.kt" }
    fun edit(text: String) {
      val ack = svc.submit(OpBatch(svc.doc.version, OpEnvelope("t", 0L), listOf(DocOp.SetProp(button.handle, "text", lit(text)))))
      assertTrue(ack.ok, ack.error)
      awaitStatus(svc, ack.version)
    }
    val stamp = File(dir, "Compiled_main.kt")
    edit("Changed")
    assertTrue("Changed" in file.readText())
    val changed = stamp.readText()
    val mtime = stamp.lastModified()
    Thread.sleep(1100)
    edit("Changed") // the same output
    assertEquals(changed, stamp.readText())
    assertEquals(mtime, stamp.lastModified())
    edit("M6 In-Repo Canonical") // back to the original
    assertEquals(real, file.readText(), "the surgical write-back restores the source exactly")
    assertEquals(DocumentService.sourceDigest(real), svc.liveDigest)
    assertTrue(stamp.readText() != changed)
    assertTrue("= ${DocumentService.sourceDigest(real)}\n" in stamp.readText())
  }

  /** The stamp is in the digest range, so a legacy doc-version stamp can be told from it. */
  @Test fun aDigestIsAboveEveryLegacyVersion() {
    for (t in listOf("", "a", home, "x".repeat(10_000))) {
      val d = DocumentService.sourceDigest(t)
      assertTrue(d >= (1 shl 30) && d > 0, "$d")
    }
  }

  /** /devstate's digest (liveDigest) equals the stamp after a write, and never equals one while the document is ahead of its file. */
  @Test fun theLiveDigestEqualsTheStampAfterAWriteAndRestartKeepsIt() {
    val dir = Files.createTempDirectory("ms4-37c").toFile().apply { deleteOnExit() }
    val f = fixture(dir = dir)
    setText(f, 1, "A")
    val stampDigest = Regex("""= (\d+)""").find(stampOf(dir).readText())!!.groupValues[1].toInt()
    assertEquals(stampDigest, f.svc.liveDigest)
    // A relay restart reads the file again: the same digest, the stamp untouched, and the version restarts at 0.
    val mtime = stampOf(dir).lastModified()
    val again = fixture(text = f.file.readText(), dir = dir)
    assertEquals(stampDigest, again.svc.liveDigest)
    assertEquals(0L, again.svc.doc.version)
    assertEquals(mtime, stampOf(dir).lastModified())
  }

  private fun digestOf(stamp: File) = Regex("""= (\d+)""").find(stamp.readText())!!.groupValues[1].toInt()

  /** H1: an edit made in code (IDE) while the relay runs makes an EXISTING digest stamp follow the file; /devstate then agrees with it. */
  @Test fun anEditMadeInCodeMakesTheStampFollow() {
    val dir = Files.createTempDirectory("ms4-37e").toFile().apply { deleteOnExit() }
    val f = fixture(dir = dir)
    setText(f, 1, "A")
    val stamp = stampOf(dir)
    val edited = f.file.readText().replace("\"b\"", "\"IDE\"")
    f.file.writeText(edited)
    assertEquals(DocumentService.FileChange.INGESTED, f.svc.fileChanged(edited))
    assertEquals(DocumentService.sourceDigest(edited), digestOf(stamp))
    assertEquals(digestOf(stamp), f.svc.liveDigest, "no overlay: the live digest is the stamp")
    assertTrue("\"digest\":${digestOf(stamp)}," in devStateJson("p", "home", f.svc, 0), devStateJson("p", "home", f.svc, 0))
  }

  /** H1: never create a missing stamp on a read, and leave a legacy (version) stamp to the write path. */
  @Test fun aReadNeitherCreatesAStampNorTouchesALegacyOne() {
    val none = Files.createTempDirectory("ms4-37f").toFile().apply { deleteOnExit() }
    val f = fixture(dir = none)
    val edited = f.file.readText().replace("\"b\"", "\"IDE\"")
    f.file.writeText(edited)
    f.svc.fileChanged(edited)
    assertFalse(stampOf(none).exists())
    val legacyDir = Files.createTempDirectory("ms4-37g").toFile().apply { deleteOnExit() }
    val legacy = "package app.screens\n\nconst val COMPILED_VERSION_home: Int = 4\n"
    stampOf(legacyDir).writeText(legacy)
    val g = fixture(dir = legacyDir)
    val edited2 = g.file.readText().replace("\"b\"", "\"IDE\"")
    g.file.writeText(edited2)
    g.svc.fileChanged(edited2)
    assertEquals(legacy, stampOf(legacyDir).readText())
  }

  /** H1: a boot (another machine, or a relay that was not running) on a file edited in code with a stale committed stamp shows no overlay. */
  @Test fun aBootOnAFileEditedInCodeFollowsTheStaleStamp() {
    val dir = Files.createTempDirectory("ms4-37h").toFile().apply { deleteOnExit() }
    stampOf(dir).writeText(DocumentService.stampText("app.screens", "home", DocumentService.sourceDigest(home)))
    val edited = home.replace("\"b\"", "\"IDE\"")
    val f = fixture(text = edited, dir = dir)
    assertEquals(DocumentService.sourceDigest(edited), digestOf(stampOf(dir)))
    assertEquals(digestOf(stampOf(dir)), f.svc.liveDigest)
    // An untouched file with its matching stamp is left byte-identical.
    val mtime = stampOf(dir).lastModified()
    Thread.sleep(1100)
    fixture(text = edited, dir = dir)
    assertEquals(mtime, stampOf(dir).lastModified())
  }

  /** M1: /devstate's digest is -1 only while the document is ahead of its file (refused, failed); a discard brings the digest back. */
  @Test fun theLiveDigestIsMinusOneOnlyWhileTheDocumentIsAheadOfTheFile() {
    val r = fixture(separate)
    assertEquals(DocumentService.sourceDigest(separate), r.svc.liveDigest)
    assertEquals("refused", refusedAtWrite(r).second.outcome)
    assertEquals(-1, r.svc.liveDigest, "refused")
    assertTrue("\"digest\":-1," in devStateJson("p", "home", r.svc, 0))
    assertTrue(reingestWhenIdle(r.svc))
    assertEquals("discarded", r.svc.writeBack?.outcome)
    assertEquals(DocumentService.sourceDigest(home), r.svc.liveDigest, "discarded: the document is the file again")

    val w = fixture()
    assertTrue(w.file.setWritable(false))
    try {
      val ack = w.svc.submit(w.svc.batch(DocOp.SetProp(w.svc.children()[1].handle, "text", lit("A"))))
      assertEquals("failed", awaitStatus(w.svc, ack.version).outcome)
      assertEquals(-1, w.svc.liveDigest, "failed")
    } finally {
      w.file.setWritable(true)
    }
  }

  /** A legacy `Int` stamp keeps the version continuing, and the first write-back migrates it to a digest. */
  @Test fun aLegacyStampContinuesTheVersionAndIsMigratedByTheNextWrite() {
    val dir = Files.createTempDirectory("e43").toFile().apply { deleteOnExit() }
    val stamp = File(dir, "Compiled_home.kt").apply { writeText("package app.screens\n\nconst val COMPILED_VERSION_home: Int = 4\n") }
    val f = fixture(dir = dir)
    assertEquals(4L, f.svc.doc.version)
    val ack = f.svc.submit(f.svc.batch(DocOp.SetProp(f.svc.children()[1].handle, "text", lit("A"))))
    assertEquals(5L, ack.version)
    awaitStatus(f.svc, ack.version)
    assertTrue("COMPILED_VERSION_home: Int = ${DocumentService.sourceDigest(f.file.readText())}" in stamp.readText(), stamp.readText())
    // Every change event carries the component-registry version (editors redraw instances when it moves).
    awaitEvent(f, "\"components\":0")
  }

  @Test fun aReplaceRawWithATrailingCommentIsRefusedAsAnOp() {
    val f = fixture()
    val raw = f.svc.children()[0]
    assertTrue(raw is DocNode.RawCode)
    val ack = f.svc.submit(f.svc.batch(DocOp.ReplaceRaw(raw.handle, "Legacy(2) // c")))
    assertFalse(ack.ok)
    assertTrue("comment" in ack.error.orEmpty(), ack.error)
    assertFalse(f.svc.dryRun(f.svc.batch(DocOp.ReplaceRaw(raw.handle, "Legacy(2) // c"))).ok)
    // Several statements are not one RawCode either.
    assertFalse(f.svc.submit(f.svc.batch(DocOp.ReplaceRaw(raw.handle, "Legacy(2)\nLegacy(3)"))).ok)
    // A plain replacement is accepted and written in place.
    val ok = f.svc.submit(f.svc.batch(DocOp.ReplaceRaw(raw.handle, "Legacy(bindings.title, 2)")))
    assertTrue(ok.ok, ok.error)
    assertEquals("surgical", awaitStatus(f.svc, ok.version).outcome)
    assertEquals(home.replace("Legacy(bindings.title)", "Legacy(bindings.title, 2)"), f.file.readText())
  }

  @Test fun aReplaceRawThatReadsAsAWidgetIsRefusedAsAnOp() {
    val f = fixture()
    val raw = f.svc.children()[0]
    val ack = f.svc.submit(f.svc.batch(DocOp.ReplaceRaw(raw.handle, "StyledText(text = bindings.title)")))
    assertFalse(ack.ok)
    assertTrue("StyledText" in ack.error.orEmpty() && "widget" in ack.error.orEmpty(), ack.error)
    assertEquals(home, f.file.readText())
  }

  /** An inserted code node is held to what a replaced one is, wherever it is in the inserted subtree. */
  @Test fun anInsertedCodeNodeMustBeOneStatementToo() {
    val f = fixture()
    val root = f.svc.doc.root.handle
    val first = f.svc.children()[0].handle
    fun code(text: String) = DocNode.RawCode(Handle(0), text)
    fun insert(node: DocNode) = f.svc.batch(DocOp.InsertNode(root, first, node))
    val refused = listOf(
      "Legacy(2)\nLegacy(3)" to "2 statements",
      "Legacy(2) // c" to "comment",
      "Legacy(2) }\n}\nfun other() { Column {" to "parse",
      "StyledText(text = bindings.title)" to "widget",
    )
    for ((text, why) in refused) {
      for (node in listOf(code(text), DocNode.Widget(Handle(0), "Column", children = listOf(code(text))))) {
        val ack = f.svc.dryRun(insert(node))
        assertFalse(ack.ok, text)
        assertTrue("code edit refused" in ack.error.orEmpty() && why in ack.error.orEmpty(), "$text: ${ack.error}")
        assertFalse(f.svc.submit(insert(node)).ok, text)
      }
    }
    assertEquals(home, f.file.readText())
    // One statement, as a copied code node is, is inserted and written.
    val ok = f.svc.submit(insert(code("Legacy(bindings.title)")))
    assertTrue(ok.ok, ok.error)
    assertTrue(awaitStatus(f.svc, ok.version).written)
    assertEquals(2, Regex("""Legacy\(bindings\.title\)""").findAll(f.file.readText()).count())
  }

  /** Copied code pasted under another parent: taken where it stays code, refused with the reason where it would read as a widget. */
  @Test fun codePastedUnderAnotherParentIsHeldToWhatItReadsAsThere() {
    val flexed = """StyledText(text = "in box", modifier = Modifier.flex(1.0))"""
    val f = fixture(
      home.replace(
        "    StyledText(text = \"a\"); StyledText(text = \"b\")\n",
        "    Box {\n      $flexed\n    }\n    Row {\n      StyledText(text = \"r\")\n    }\n",
      ),
    )
    val before = f.file.readText()
    val (legacy, box, row) = f.svc.children()
    // `flex` is no Box modifier, so there the editor keeps the call as code.
    val copied = (box as DocNode.Widget).children.single()
    assertEquals(flexed, (copied as DocNode.RawCode).text)
    fun paste(node: DocNode, parent: DocNode) = f.svc.batch(DocOp.InsertNode(parent.handle, null, node))

    val refused = f.svc.submit(paste(copied, row))
    assertFalse(refused.ok)
    assertTrue("reads as a StyledText widget" in refused.error.orEmpty() && "insert it as a widget" in refused.error.orEmpty(), refused.error)
    assertEquals(before, f.file.readText())

    val ok = f.svc.submit(paste(legacy, row))
    assertTrue(ok.ok, ok.error)
    assertTrue(awaitStatus(f.svc, ok.version).written)
    assertTrue("Legacy(bindings.title)" in f.file.readText().substringAfter("Row {"), f.file.readText())
  }
}
