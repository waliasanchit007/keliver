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
import dev.keliver.portal.document.OpBatch
import dev.keliver.portal.document.OpEnvelope
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * U70: a move into or out of a one-line `item { Text(..) }` block opens the block; the undo gives the file back byte for byte,
 * through the relay (it remembers the text of every document it wrote or read, F4, and an undo that brings the document back
 * to one of them writes that text again).
 */
class OneLineBlockUndoRelayTest {
  private val oneLine = """
    package app.components

    import androidx.compose.runtime.Composable
    import dev.keliver.compose.foundation.lazy.LazyColumn
    import dev.keliver.compose.material3.Text

    @Composable
    fun Rows() {
      LazyColumn {
        item { Text("Header") }
        item { Text("Footer") }
      }
    }
  """.trimIndent() + "\n"

  private fun open(text: String): Pair<DocumentService, File> {
    val dir = Files.createTempDirectory("u70-undo").toFile().apply { deleteOnExit() }
    val f = dir.resolve("Rows.kt").apply { writeText(text) }
    val svc = assertNotNull(
      DocumentService.forComponent(
        "default/component:Rows",
        f,
        "Rows",
        components = { dev.keliver.portal.EmptyComponentRegistry },
        tokens = { dev.keliver.portal.ingest.TokenTable.EMPTY },
        tokenFileId = "app/components/Rows.kt",
        tokensVersion = { 0L },
      ),
    )
    return svc to f
  }

  private fun blocks(svc: DocumentService): List<DocNode.Widget> {
    fun walk(n: DocNode): List<DocNode.Widget> =
      if (n !is DocNode.Widget) emptyList() else (if (n.type.startsWith("lazy:")) listOf(n) else emptyList()) + n.children.flatMap(::walk)
    return walk(svc.doc.root)
  }

  private fun awaitWritten(svc: DocumentService): String {
    val until = System.currentTimeMillis() + 30_000
    while (System.currentTimeMillis() < until) {
      if (svc.writeBack?.version == svc.doc.version) break
      Thread.sleep(25)
    }
    val status = assertNotNull(svc.writeBack?.takeIf { it.version == svc.doc.version }, "write-back of v${svc.doc.version} reported")
    assertEquals("surgical", status.outcome, status.message)
    return svc.file.readText()
  }

  private fun submit(svc: DocumentService, vararg ops: DocOp) =
    assertTrue(svc.submit(OpBatch(svc.doc.version, OpEnvelope("t", 0L), ops.toList())).ok)

  @Test fun theUndoOfAMoveIntoAOneLineBlockGivesTheFileBackByteForByte() {
    val (svc, _) = open(oneLine)
    val b = blocks(svc)
    submit(svc, DocOp.MoveNode(b[1].children[0].handle, b[0].handle, b[0].children[0].handle))
    val mid = awaitWritten(svc)
    assertTrue("item {\n" in mid, mid)
    assertTrue(svc.undo("t").ok)
    assertEquals(oneLine, awaitWritten(svc))
    assertTrue(svc.redo("t").ok)
    assertEquals(mid, awaitWritten(svc))
    assertTrue(svc.undo("t").ok)
    assertEquals(oneLine, awaitWritten(svc))
  }

  @Test fun theUndoOfAMoveOutOfAOneLineBlockGivesTheFileBackByteForByte() {
    val (svc, _) = open(oneLine)
    val b = blocks(svc)
    submit(svc, DocOp.MoveNode(b[0].children[0].handle, b[1].handle, null))
    awaitWritten(svc)
    assertTrue(svc.undo("t").ok)
    assertEquals(oneLine, awaitWritten(svc))
  }

  @Test fun aBlockTheAuthorWroteOnSeveralLinesIsNeverCollapsedByTheUndo() {
    val multi = oneLine.replace("    item { Text(\"Header\") }\n", "    item {\n      Text(\"Header\")\n    }\n")
    val (svc, _) = open(multi)
    val b = blocks(svc)
    submit(svc, DocOp.MoveNode(b[1].children[0].handle, b[0].handle, null))
    awaitWritten(svc)
    assertTrue(svc.undo("t").ok)
    assertEquals(multi, awaitWritten(svc))
  }

  @Test fun aChangeInCodeBetweenTheMoveAndTheUndoLeavesNothingToUndoAndCorruptsNothing() {
    val (svc, f) = open(oneLine)
    val b = blocks(svc)
    submit(svc, DocOp.MoveNode(b[1].children[0].handle, b[0].handle, b[0].children[0].handle))
    val inCode = awaitWritten(svc).replace("    item { }\n", "    item { } // kept\n")
    f.writeText(inCode)
    assertEquals(DocumentService.FileChange.INGESTED, svc.fileChanged(inCode))
    // A re-read clears the undo stacks: the author's file is the baseline, and is never rewritten by an undo.
    assertTrue(!svc.undo("t").ok)
    assertEquals(inCode, f.readText())
  }

  @Test fun theMoveBackByHandAfterTheRelayRestartedIsDocumentEqualOnly() {
    val (first, _) = open(oneLine)
    val b = blocks(first)
    submit(first, DocOp.MoveNode(b[1].children[0].handle, b[0].handle, b[0].children[0].handle))
    val mid = awaitWritten(first)
    // A restart forgets the undo stacks and the remembered texts: the file as written is the baseline.
    val (second, _) = open(mid)
    val c = blocks(second)
    submit(second, DocOp.MoveNode(c[0].children[1].handle, c[1].handle, null))
    val back = awaitWritten(second)
    // Same document, whitespace apart: the block the first move opened stays open (U70, what remains).
    assertEquals(oneLine.replace(Regex("\\s+"), ""), back.replace(Regex("\\s+"), ""))
    assertTrue(back != oneLine, "now byte-exact: say so in KNOWN_BUGS U70")
  }
}
