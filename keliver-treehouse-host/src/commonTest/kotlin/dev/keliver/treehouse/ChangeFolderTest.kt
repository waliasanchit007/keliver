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
@file:OptIn(KeliverFrameFoldApi::class, dev.keliver.protocol.KeliverFrameMarksApi::class)

package dev.keliver.treehouse

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import dev.keliver.protocol.Change
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.Create
import dev.keliver.protocol.FrameCacheTags
import dev.keliver.protocol.Id
import dev.keliver.protocol.ModifierChange
import dev.keliver.protocol.ModifierElement
import dev.keliver.protocol.ModifierTag
import dev.keliver.protocol.PropertyChange
import dev.keliver.protocol.PropertyTag
import dev.keliver.protocol.SnapshotChangeList
import dev.keliver.protocol.WidgetTag
import kotlin.test.Test
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

fun cachedFrameElement(content: String, ready: Boolean = true) = ModifierElement(
  ModifierTag(FrameCacheTags.CACHED_FRAME),
  buildJsonObject {
    put("content", content)
    put("maxAgeMillis", 43_200_000L)
    put("ready", ready)
    put("paneTitle", "Orders")
  },
)

fun marker(tag: Int) = ModifierElement(ModifierTag(tag))

fun create(id: Int, tag: Int) = Create(Id(id), WidgetTag(tag))

fun prop(id: Int, widget: Int, tag: Int, value: kotlinx.serialization.json.JsonElement) =
  PropertyChange(Id(id), WidgetTag(widget), PropertyTag(tag), value)

fun str(value: String) = JsonPrimitive(value)

fun add(parent: Int, tag: Int, child: Int, index: Int) =
  ChildrenChange.Add(Id(parent), ChildrenTag(tag), Id(child), index)

fun addRoot(child: Int, index: Int = 0) = ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(child), index)

fun modifier(id: Int, vararg elements: ModifierElement) = ModifierChange(Id(id), elements.toList())

private val json = Json

fun bytesOf(snapshot: SnapshotChangeList): String = json.encodeToString(SnapshotChangeList.serializer(), snapshot)

/** I11: raw batches on one host, the folded snapshot on another, the trees compared. */
fun roundTrip(
  batches: List<List<Change>>,
  rules: FrameFoldRules = TestSchema.rules,
  policy: HiddenEntryPolicy = HiddenEntryPolicy.NothingHidden,
  dumpRules: (FoldResult.Folded) -> DumpRules,
): FoldResult.Folded {
  val raw = TestHost()
  val folder = testFolder(rules, policy)
  for (batch in batches) {
    raw.apply(batch)
    folder.apply(batch)
  }
  val result = folder.fold()
  check(result is FoldResult.Folded) { "blocked: ${(result as FoldResult.Blocked).reason}" }
  val replayed = TestHost()
  replayed.apply(result.snapshot.changes)
  val dr = dumpRules(result)
  assertThat(dump(replayed.top(), dr, raw = false)).isEqualTo(dump(raw.top(), dr, raw = true))
  return result
}

class ChangeFolderTest {
  private val secretText = "SECRET-balance 1,234.56"
  private val secretUrl = "https://secret.example/avatar-42.png"
  private val secretSpan = "SECRETSPAN-owes you"

  /** A screen: Box#1 (marked) with a Text, a Box holding a Text, a never-cached Text prop, a url. */
  private fun screen(content: String): List<List<Change>> = listOf(
    listOf(
      create(1, TestSchema.BOX),
      modifier(1, cachedFrameElement(content)),
      addRoot(1),
    ),
    listOf(
      create(2, TestSchema.TEXT),
      prop(2, 2, 1, str(secretText)),
      prop(
        2,
        2,
        2,
        JsonArray(
          listOf(
            buildJsonObject {
              put("t", secretSpan)
              put("size", 12)
              put("bold", true)
            },
          ),
        ),
      ),
      prop(2, 2, 3, str("icon-check")),
      prop(2, 2, 4, str(secretUrl)),
      prop(2, 2, 5, str("NEVER-pin-0000")),
      prop(2, 2, 6, JsonPrimitive(42)),
      modifier(
        2,
        ModifierElement(
          ModifierTag(7),
          buildJsonObject {
            put("desc", "SECRETDESC-a")
            put("tag", "KEY-a")
            put("secret", "NEVERMOD")
            put("w", 4)
          },
        ),
      ),
      add(1, 1, 2, 0),
      create(3, TestSchema.BOX),
      prop(3, 1, 1, str("KEY-box")),
      add(1, 1, 3, 1),
      create(4, TestSchema.TEXT),
      prop(4, 2, 1, str("SECRET-line one\nSECRET-line two\nSECRET-line three")),
      add(3, 2, 4, 0),
    ),
  )

  @Test fun wholeKeepsEverythingButNeverCachedAndDroppedSubtrees() {
    val result = roundTrip(screen("whole")) { DumpRules(shell = false) }
    assertThat(result.content).isEqualTo(FrameFoldContent.Whole)
    assertThat(result.paneTitle).isEqualTo("Orders")
    assertThat(result.maxAgeMillis).isEqualTo(43_200_000L)
    val bytes = bytesOf(result.snapshot)
    assertThat(bytes).contains(secretText)
    assertThat(bytes).contains(secretUrl)
    assertThat(bytes).contains(secretSpan)
    assertThat(bytes).doesNotContain("NEVER-pin")
    assertThat(bytes).doesNotContain("NEVERMOD")
    assertThat(bytes).doesNotContain("KEY-box")
    assertThat(bytes).doesNotContain("KEY-a")
  }

  @Test fun shellStoresNoOriginalString() {
    val result = roundTrip(screen("shell")) { DumpRules(shell = true) }
    assertThat(result.content).isEqualTo(FrameFoldContent.Shell)
    val bytes = bytesOf(result.snapshot)
    for (secret in listOf(
      "SECRET", "balance", "1,234", secretUrl, "secret.example", "avatar", "SECRETSPAN", "owes",
      "SECRETDESC", "KEY-", "NEVER", "line one", "line two", "line three",
    )) {
      assertThat(bytes).doesNotContain(secret)
    }
    // Style tokens and numbers survive.
    assertThat(bytes).contains("icon-check")
    assertThat(bytes).contains("\"size\":12")
    assertThat(bytes).contains("\"bold\":true")
  }

  @Test fun shellKeepsTheLineCountOfEveryText() {
    val folded = roundTrip(screen("shell")) { DumpRules(shell = true) }
    val host = TestHost().also { it.apply(folded.snapshot.changes) }
    val box = host.top().single().children.getValue(1).widgets.map { it as TestWidget }[1]
    val text = box.children.getValue(2).widgets.single() as TestWidget
    val placeholder = (text.props.getValue(1) as JsonPrimitive).content
    assertThat(placeholder.count { it == '\n' }).isEqualTo(2)
    assertThat(placeholder.all { it == ' ' || it == ' ' || it == '\n' }).isEqualTo(true)
  }

  @Test fun shellMakesEveryStringInAStructuredValueAPlaceholderAndKeepsTheRest() {
    val folded = roundTrip(screen("shell")) { DumpRules(shell = true) }
    val host = TestHost().also { it.apply(folded.snapshot.changes) }
    val text = host.top().single().children.getValue(1).widgets[0] as TestWidget
    val span = ((text.props.getValue(2) as JsonArray).single() as JsonObject)
    assertThat((span.getValue("t") as JsonPrimitive).isString).isEqualTo(true)
    assertThat((span.getValue("t") as JsonPrimitive).content.contains("SECRET")).isEqualTo(false)
    assertThat(span.getValue("size")).isEqualTo(JsonPrimitive(12))
    assertThat(span.getValue("bold")).isEqualTo(JsonPrimitive(true))
  }

  @Test fun aCachedNodeKeepsItsTextInShell() {
    val batches = screen("shell").toMutableList()
    batches += listOf(listOf(modifier(4, marker(FrameCacheTags.CACHED))))
    val folded = roundTrip(batches) { DumpRules(shell = true, cached = setOf(4)) }
    val bytes = bytesOf(folded.snapshot)
    assertThat(bytes).contains("SECRET-line one")
    assertThat(bytes).doesNotContain(secretText)
  }

  @Test fun aNotCachedSubtreeIsDroppedInBothLevels() {
    for (level in listOf("shell", "whole")) {
      val batches = screen(level).toMutableList()
      batches += listOf(listOf(modifier(3, marker(FrameCacheTags.NOT_CACHED))))
      val folded = roundTrip(batches) { DumpRules(shell = level == "shell", notCached = setOf(3)) }
      val bytes = bytesOf(folded.snapshot)
      assertThat(bytes).doesNotContain("line one")
      assertThat(bytes).doesNotContain("line two")
      val creates = folded.snapshot.changes.filterIsInstance<Create>().map { it.id.value }
      assertThat(creates).isEqualTo(listOf(1, 2))
    }
  }

  @Test fun aNotCachedRootBlocks() {
    val folder = testFolder()
    folder.apply(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement("whole"), marker(FrameCacheTags.NOT_CACHED)),
        addRoot(1),
      ),
    )
    assertThat((folder.fold() as FoldResult.Blocked).reason).isEqualTo("notCachedRoot")
  }

  @Test fun hiddenEntriesArePrunedByTheEntryPolicyWithTheirSubtrees() {
    val batches = screen("whole").toMutableList()
    batches += listOf(listOf(prop(3, 1, 2, JsonPrimitive(true))))
    val folded = roundTrip(batches, policy = TestSchema.hiddenWhenFlagged) {
      DumpRules(shell = false, hidden = { it.tag == TestSchema.BOX && it.props[2] == JsonPrimitive(true) })
    }
    val creates = folded.snapshot.changes.filterIsInstance<Create>().map { it.id.value }
    assertThat(creates).isEqualTo(listOf(1, 2))
    assertThat(bytesOf(folded.snapshot)).doesNotContain("line one")
  }

  @Test fun theFoldFollowsMoveRemoveDetachAndReAdd() {
    val batches = screen("whole").toMutableList()
    batches += listOf(
      listOf(
        create(5, TestSchema.TEXT),
        prop(5, 2, 1, str("five")),
        add(1, 1, 5, 2),
        create(6, TestSchema.TEXT),
        prop(6, 2, 1, str("six")),
        add(1, 1, 6, 3),
      ),
      listOf(ChildrenChange.Move(Id(1), ChildrenTag(1), 3, 0, 1)),
      listOf(ChildrenChange.Remove(Id(1), ChildrenTag(1), 1, true)), // detach #2's neighbour
      listOf(ChildrenChange.Remove(Id(1), ChildrenTag(1), 0, false)), // remove for good
    )
    val folded = roundTrip(batches) { DumpRules(shell = false) }
    assertThat(bytesOf(folded.snapshot)).contains("five")
  }

  @Test fun aDetachedNodeReAddedLandsWhereTheHostHasIt() {
    val batches = screen("whole").toMutableList()
    batches += listOf(
      listOf(ChildrenChange.Remove(Id(1), ChildrenTag(1), 1, true)),
      listOf(add(1, 2, 3, 0)),
    )
    roundTrip(batches) { DumpRules(shell = false) }
  }

  @Test fun reservedMarkersAndTheReuseModifierAreNotWritten() {
    val folded = roundTrip(
      listOf(
        listOf(
          create(1, TestSchema.BOX),
          modifier(1, cachedFrameElement("whole"), marker(FrameCacheTags.CACHED), ModifierElement(ModifierTag(8))),
          addRoot(1),
          create(2, TestSchema.TEXT),
          modifier(2, ModifierElement(ModifierTag(-4_543_827)), ModifierElement(ModifierTag(-4_600_050), JsonPrimitive(1))),
          add(1, 1, 2, 0),
        ),
      ),
    ) { DumpRules(shell = false) }
    val tags = folded.snapshot.changes.filterIsInstance<ModifierChange>().flatMap { it.elements }.map { it.tag.value }
    assertThat(tags).isEqualTo(listOf(8))
  }

  @Test fun positionKeysReplaceLazyKeysInBothLevels() {
    for (level in listOf("shell", "whole")) {
      val folded = roundTrip(screen(level)) { DumpRules(shell = level == "shell") }
      val bytes = bytesOf(folded.snapshot)
      assertThat(bytes).doesNotContain("KEY-box")
      assertThat(bytes).doesNotContain("KEY-a")
      assertThat(bytes).contains("\"tag\":\"0\"")
      val keyed = folded.snapshot.changes.filterIsInstance<PropertyChange>().single { it.propertyTag.value == 1 && it.id.value == 3 }
      assertThat(keyed.value).isEqualTo(JsonPrimitive("1"))
    }
  }

  @Test fun aNumericKeyStaysNumeric() {
    val folded = roundTrip(
      listOf(
        listOf(
          create(1, TestSchema.BOX),
          modifier(1, cachedFrameElement("whole")),
          addRoot(1),
          create(2, TestSchema.BOX),
          prop(2, 1, 1, JsonPrimitive(900_001)),
          add(1, 1, 2, 0),
        ),
      ),
    ) { DumpRules(shell = false) }
    val keyed = folded.snapshot.changes.filterIsInstance<PropertyChange>().single()
    assertThat(keyed.value).isEqualTo(JsonPrimitive(0))
  }

  @Test fun measuredLineLengthsSetThePlaceholder() {
    val folder = testFolder(shapes = { _, _, _, _ -> listOf(9, 3) })
    for (batch in screen("shell")) folder.apply(batch)
    val folded = folder.fold() as FoldResult.Folded
    val text = folded.snapshot.changes.filterIsInstance<PropertyChange>().first { it.id.value == 2 && it.propertyTag.value == 1 }
    val value = (text.value as JsonPrimitive).content
    assertThat(value.split('\n').map { it.length }).isEqualTo(listOf(9, 3))
  }

  @Test fun anEmptyTextStaysEmptyAndLinesAreNeverLonger() {
    val folder = testFolder()
    folder.apply(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement("shell")),
        addRoot(1),
        create(2, TestSchema.TEXT),
        prop(2, 2, 1, str("")),
        add(1, 1, 2, 0),
        create(3, TestSchema.TEXT),
        prop(3, 2, 1, str("ab\n\ncdefghijkl")),
        add(1, 1, 3, 1),
      ),
    )
    val folded = folder.fold() as FoldResult.Folded
    val values = folded.snapshot.changes.filterIsInstance<PropertyChange>().associate { it.id.value to (it.value as JsonPrimitive).content }
    assertThat(values.getValue(2)).isEqualTo("")
    assertThat(values.getValue(3).split('\n').map { it.length }).isEqualTo(listOf(2, 0, 10)) // Exactly the line's own length (a line never ends in the joining space, so it is not trimmed).
  }

  @Test fun anUnlistedWidgetOrModifierBlocksTheFold() {
    val widget = testFolder()
    widget.apply(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement("whole")),
        addRoot(1),
        create(2, TestSchema.OPAQUE),
        add(1, 1, 2, 0),
      ),
    )
    assertThat((widget.fold() as FoldResult.Blocked).reason).isEqualTo("notReplayable:widget:3")

    val mod = testFolder()
    mod.apply(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement("whole"), ModifierElement(ModifierTag(9))),
        addRoot(1),
      ),
    )
    assertThat((mod.fold() as FoldResult.Blocked).reason).isEqualTo("notReplayable:modifier:9")
  }

  @Test fun nothingIsReplayableByDefault() {
    val folder = testFolder(FrameFoldRules())
    folder.apply(listOf(create(1, TestSchema.BOX), modifier(1, cachedFrameElement("whole")), addRoot(1)))
    assertThat((folder.fold() as FoldResult.Blocked).reason).isEqualTo("notReplayable:widget:1")
  }

  @Test fun markCountsAndPlacement() {
    val none = testFolder()
    none.apply(listOf(create(1, TestSchema.BOX), addRoot(1)))
    assertThat((none.fold() as FoldResult.Blocked).reason).isEqualTo("noMark")

    val two = testFolder()
    two.apply(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement("whole")),
        addRoot(1),
        create(2, TestSchema.BOX),
        modifier(2, cachedFrameElement("whole")),
        addRoot(2, 1),
      ),
    )
    assertThat((two.fold() as FoldResult.Blocked).reason).isEqualTo("multipleMarks")

    val nested = testFolder()
    nested.apply(
      listOf(
        create(1, TestSchema.BOX),
        addRoot(1),
        create(2, TestSchema.BOX),
        modifier(2, cachedFrameElement("whole")),
        add(1, 1, 2, 0),
      ),
    )
    assertThat((nested.fold() as FoldResult.Blocked).reason).isEqualTo("notRootChild")

    // A malformed marker is no marker (FrameMarks.read), the safe side.
    val malformed = testFolder()
    malformed.apply(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, ModifierElement(ModifierTag(FrameCacheTags.CACHED_FRAME), JsonPrimitive("nope"))),
        addRoot(1),
      ),
    )
    assertThat((malformed.fold() as FoldResult.Blocked).reason).isEqualTo("noMark")
  }

  @Test fun aBatchTheFoldCannotFollowBlocksForGood() {
    val folder = testFolder()
    folder.apply(listOf(create(1, TestSchema.BOX), modifier(1, cachedFrameElement("whole")), addRoot(1)))
    folder.apply(listOf(prop(99, 1, 1, str("x"))))
    assertThat((folder.fold() as FoldResult.Blocked).reason).isEqualTo("inconsistent")
    folder.apply(listOf(create(2, TestSchema.BOX)))
    assertThat((folder.fold() as FoldResult.Blocked).reason).isEqualTo("inconsistent")
  }

  @Test fun shellWritesAUrlAsNullNotOmitted() {
    val folded = roundTrip(screen("shell")) { DumpRules(shell = true) }
    val url = folded.snapshot.changes.filterIsInstance<PropertyChange>()
      .single { it.id.value == 2 && it.propertyTag.value == 4 }
    assertThat(url.value).isEqualTo(JsonNull)
  }

  @Test fun aUrlListedOnlyInTheUrlListIsStillReplaced() {
    val rules = FrameFoldRules(
      replayableWidgets = setOf(TestSchema.BOX, TestSchema.TEXT),
      replayableModifiers = setOf(7, 8),
      knownWidgetProperties = TestSchema.knownWidgetProperties,
      knownModifierProperties = TestSchema.knownModifierProperties,
      textWidgetProperties = mapOf(TestSchema.TEXT to setOf(1, 2)), // 4 is not here
      urlWidgetProperties = mapOf(TestSchema.TEXT to setOf(4)),
      urlModifierProperties = mapOf(7 to setOf("img")),
    )
    val folder = testFolder(rules)
    folder.apply(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement("shell")),
        addRoot(1),
        create(2, TestSchema.TEXT),
        prop(2, 2, 4, str(secretUrl)),
        modifier(2, ModifierElement(ModifierTag(7), buildJsonObject { put("img", secretUrl) })),
        add(1, 1, 2, 0),
      ),
    )
    val folded = folder.fold() as FoldResult.Folded
    assertThat(bytesOf(folded.snapshot)).doesNotContain("secret.example")
    val url = folded.snapshot.changes.filterIsInstance<PropertyChange>().single { it.propertyTag.value == 4 }
    assertThat(url.value).isEqualTo(JsonNull)
    val element = folded.snapshot.changes.filterIsInstance<ModifierChange>().single { it.id.value == 2 }.elements.single()
    assertThat((element.value as JsonObject).getValue("img")).isEqualTo(JsonNull)
  }

  private fun blockedReason(rules: FrameFoldRules, content: String = "shell", vararg changes: Change): String {
    val folder = testFolder(rules)
    folder.apply(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement(content)),
        addRoot(1),
        create(2, TestSchema.TEXT),
      ) + changes + add(1, 1, 2, 0),
    )
    return (folder.fold() as FoldResult.Blocked).reason
  }

  @Test fun aPropertyTheSchemaDoesNotKnowBlocksInBothLevels() {
    for (content in listOf("shell", "whole")) {
      assertThat(blockedReason(TestSchema.rules, content, prop(2, 2, 99, str("new")))).isEqualTo("unknownProperty:2:99")
    }
  }

  @Test fun aWidgetWithNoKnownEntryKnowsNoProperty() {
    val rules = FrameFoldRules(
      replayableWidgets = setOf(TestSchema.BOX, TestSchema.TEXT),
      knownWidgetProperties = mapOf(TestSchema.BOX to setOf(1, 2)), // TEXT has no entry
    )
    assertThat(blockedReason(rules, "whole", prop(2, 2, 1, str("x")))).isEqualTo("unknownProperty:2:1")
  }

  @Test fun anUnknownPropertyIsNotSavedByBeingNeverCachedOrText() {
    // An unknown tag is blocked before any list classifies it, whatever the other lists say.
    val rules = FrameFoldRules(
      replayableWidgets = setOf(TestSchema.BOX, TestSchema.TEXT),
      knownWidgetProperties = mapOf(TestSchema.BOX to setOf(1, 2), TestSchema.TEXT to setOf(1)),
      neverCachedWidgetProperties = mapOf(TestSchema.TEXT to setOf(5)),
      textWidgetProperties = mapOf(TestSchema.TEXT to setOf(5)),
    )
    assertThat(blockedReason(rules, "shell", prop(2, 2, 5, str("x")))).isEqualTo("unknownProperty:2:5")
  }

  @Test fun aModifierPropertyTheSchemaDoesNotKnowBlocks() {
    val reason = blockedReason(
      TestSchema.rules,
      "shell",
      modifier(
        2,
        ModifierElement(
          ModifierTag(7),
          buildJsonObject {
            put("desc", "a")
            put("newField", "leak")
          },
        ),
      ),
    )
    assertThat(reason).isEqualTo("unknownModifierProperty:7:newField")
  }

  @Test fun everyKnownPropertyOfTheTestScreenStillFolds() {
    // The allowlist lets the whole screen through: nothing in `screen()` is unknown.
    val folded = roundTrip(screen("whole")) { DumpRules(shell = false) }
    assertThat(folded.content).isEqualTo(FrameFoldContent.Whole)
  }

  private val structuredRules = FrameFoldRules(
    replayableWidgets = setOf(TestSchema.BOX, TestSchema.TEXT),
    replayableModifiers = setOf(7),
    knownWidgetProperties = TestSchema.knownWidgetProperties,
    knownModifierProperties = TestSchema.knownModifierProperties,
    textWidgetProperties = mapOf(TestSchema.TEXT to setOf(2)),
    textModifierProperties = mapOf(7 to setOf("desc")),
    textPathWidgetProperties = mapOf(TestSchema.TEXT to mapOf(2 to setOf("title", "rows.[].label"))),
    textPathModifierProperties = mapOf(7 to mapOf("desc" to setOf("a.b"))),
  )

  @Test fun shellReplacesAndCountsOnlyTheTextPathsOfAStructuredValue() {
    val structured = buildJsonObject {
      put("title", "SECRETTITLE")
      put("tone", "Loud") // an enum name: kept
      put(
        "rows",
        JsonArray(
          listOf(
            buildJsonObject {
              put("label", "SECRETROW-1")
              put("code", "ICON_A")
            },
            buildJsonObject {
              put("label", "SECRETROW-2")
              put("code", "ICON_B")
            },
          ),
        ),
      )
    }
    val seen = mutableListOf<Pair<Int, String>>()
    val shapes = TextLineShapes { _, _, index, text ->
      seen += index to text
      null
    }
    val folder = ChangeFolder(structuredRules, HiddenEntryPolicy.NothingHidden, shapes)
    folder.apply(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement("shell")),
        addRoot(1),
        create(2, TestSchema.TEXT),
        prop(2, 2, 2, structured),
        modifier(
          2,
          ModifierElement(
            ModifierTag(7),
            buildJsonObject {
              put(
                "desc",
                buildJsonObject {
                  put(
                    "a",
                    buildJsonObject {
                      put("b", "SECRETMOD")
                      put("c", "kept-code")
                    },
                  )
                },
              )
            },
          ),
        ),
        add(1, 1, 2, 0),
      ),
    )
    val folded = folder.fold() as FoldResult.Folded
    val bytes = bytesOf(folded.snapshot)
    assertThat(bytes).doesNotContain("SECRETTITLE")
    assertThat(bytes).doesNotContain("SECRETROW")
    assertThat(bytes).doesNotContain("SECRETMOD")
    assertThat(bytes).contains("Loud")
    assertThat(bytes).contains("ICON_A")
    assertThat(bytes).contains("ICON_B")
    assertThat(bytes).contains("kept-code")
    // Counted in document order, only the three text strings.
    assertThat(seen.map { it.first }).isEqualTo(listOf(0, 1, 2))
    assertThat(seen.map { it.second }).isEqualTo(listOf("SECRETTITLE", "SECRETROW-1", "SECRETROW-2"))
  }

  @Test fun wholeKeepsEveryStringOfAStructuredValue() {
    val folder = testFolder(structuredRules)
    folder.apply(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement("whole")),
        addRoot(1),
        create(2, TestSchema.TEXT),
        prop(
          2,
          2,
          2,
          buildJsonObject {
            put("title", "VISIBLETITLE")
            put("tone", "Loud")
          },
        ),
        add(1, 1, 2, 0),
      ),
    )
    val bytes = bytesOf((folder.fold() as FoldResult.Folded).snapshot)
    assertThat(bytes).contains("VISIBLETITLE")
    assertThat(bytes).contains("Loud")
  }

  private val jsonTextRules = FrameFoldRules(
    replayableWidgets = setOf(TestSchema.BOX, TestSchema.TEXT),
    replayableModifiers = setOf(7),
    knownWidgetProperties = TestSchema.knownWidgetProperties,
    knownModifierProperties = mapOf(7 to setOf("block", "actions", "mode")),
    textModifierProperties = mapOf(7 to setOf("block", "actions")),
    textPathModifierProperties = mapOf(7 to mapOf("block" to setOf("@scope"), "actions" to setOf("@json:[].l", "@json:[].t"))),
  )

  // MS4-36 (8): a recorded scope's block, one level deep (an `inset` holding a `drawText`), a semantics label, and an action list.
  private val scopeBlock = """
    [{"c":819,"a":{"start":[0,0],"strokeWidth":2.0}},
     {"c":837,"a":{"horizontal":4.0},"b":{"block":[{"c":846,"a":{"text":["SECRETDRAW",[["s","SECRETKIND",0,3]]],"maxLines":2}},
                                                   {"c":847,"a":{"text":"SECRETPLAIN","topLeft":[1,2]}}]}},
     {"c":920,"a":{"contentDescription":"SECRETDESC"}},
     {"c":800,"a":{"pathData":"M0 0 L10 10"}}]
  """.trimIndent()
  private val actionList = """[{"k":1,"l":"SECRETLABEL","n":true},{"k":9,"l":"x","t":"SECRETTEXT"}]"""

  private fun jsonTextFold(content: String): String {
    val folder = testFolder(jsonTextRules)
    folder.apply(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement(content)),
        addRoot(1),
        create(2, TestSchema.TEXT),
        modifier(
          2,
          ModifierElement(
            ModifierTag(7),
            buildJsonObject {
              put("block", scopeBlock)
              put("actions", actionList)
              put("mode", "kept-code")
            },
          ),
        ),
        add(1, 1, 2, 0),
      ),
    )
    return bytesOf((folder.fold() as FoldResult.Folded).snapshot)
  }

  @Test fun shellReplacesTheTextOfARecordedScopeBlockAndOfAJsonActionListAndKeepsTheCodes() {
    val bytes = jsonTextFold("shell")
    for (secret in listOf("SECRETDRAW", "SECRETKIND", "SECRETPLAIN", "SECRETDESC", "SECRETLABEL", "SECRETTEXT")) {
      assertThat(bytes).doesNotContain(secret)
    }
    // Kept: command tags, numbers, the annotated string's structure, a path's data, the mode.
    assertThat(bytes).contains("M0 0 L10 10")
    assertThat(bytes).contains("kept-code")
    assertThat(bytes).contains("maxLines")
    assertThat(bytes).contains("strokeWidth")
  }

  @Test fun theReplacedBlockIsStillABlockWithItsNestedCommandsInPlace() {
    val folder = testFolder(jsonTextRules)
    folder.apply(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement("shell")),
        addRoot(1),
        create(2, TestSchema.TEXT),
        modifier(2, ModifierElement(ModifierTag(7), buildJsonObject { put("block", scopeBlock) })),
        add(1, 1, 2, 0),
      ),
    )
    val element = (folder.fold() as FoldResult.Folded).snapshot.changes
      .filterIsInstance<ModifierChange>().single { it.id == Id(2) }.elements.single()
    val block = Json.parseToJsonElement((element.value as JsonObject).getValue("block").let { (it as JsonPrimitive).content }) as JsonArray
    assertThat(block.size).isEqualTo(4)
    val nested = (((block[1] as JsonObject)["b"] as JsonObject).getValue("block") as JsonArray)
    assertThat(nested.size).isEqualTo(2)
    assertThat(((nested[0] as JsonObject)["a"] as JsonObject).getValue("maxLines")).isEqualTo(JsonPrimitive(2))
    // The plain `String` text keeps its line count (it has one line) and is as long as before, in placeholder characters.
    val plain = ((nested[1] as JsonObject)["a"] as JsonObject).getValue("text") as JsonPrimitive
    assertThat(plain.content.contains('\n')).isEqualTo(false)
  }

  @Test fun wholeKeepsARecordedScopeBlockAsItIs() {
    val bytes = jsonTextFold("whole")
    for (kept in listOf("SECRETDRAW", "SECRETPLAIN", "SECRETDESC", "SECRETLABEL", "SECRETTEXT")) {
      assertThat(bytes).contains(kept)
    }
  }

  @Test fun aBlockThatIsNotJsonHasEveryStringReplaced() {
    val folder = testFolder(jsonTextRules)
    folder.apply(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement("shell")),
        addRoot(1),
        create(2, TestSchema.TEXT),
        modifier(2, ModifierElement(ModifierTag(7), buildJsonObject { put("block", "not json SECRETBROKEN") })),
        add(1, 1, 2, 0),
      ),
    )
    val bytes = bytesOf((folder.fold() as FoldResult.Folded).snapshot)
    assertThat(bytes).doesNotContain("SECRETBROKEN")
  }

  /** A block nested deeper than the renderers replay (`WireDepth.MAX`) is not parsed: every string of it is replaced, as for one that is not JSON. */
  @Test fun aBlockNestedTooDeepIsNotParsedAndHasEveryStringReplaced() {
    // The code argument is what a parsed block keeps, so it tells the two ways apart.
    fun block(levels: Int) =
      """[{"c":800,"a":{"pathData":"M0 0 L10 10","text":"SECRETDEEP [[["}},${"[".repeat(levels - 1)}${"]".repeat(levels - 1)}]"""
    assertThat(scopeFold(block(100))).contains("M0 0 L10 10")
    for (levels in listOf(101, 100_000)) {
      val bytes = scopeFold(block(levels))
      assertThat(bytes).doesNotContain("M0 0 L10 10")
      assertThat(bytes).doesNotContain("SECRETDEEP")
    }
  }

  /**
   * A text value nested deeper than `WireDepth.MAX` as JSON itself (not as a string of JSON): the decoder let it through (400
   * levels), the replacing walks take a call per level, so it blocks the fold before them.
   */
  @Test fun aTextValueNestedTooDeepBlocksTheFold() {
    for ((levels, blocked) in listOf(99 to false, 101 to true, 399 to true)) {
      var value: JsonElement = JsonPrimitive("SECRETDEEP")
      repeat(levels) { value = JsonArray(listOf(value)) }
      val folder = testFolder(jsonTextRules)
      folder.apply(
        listOf(
          create(1, TestSchema.BOX),
          modifier(1, cachedFrameElement("shell")),
          addRoot(1),
          create(2, TestSchema.TEXT),
          modifier(2, ModifierElement(ModifierTag(7), buildJsonObject { put("block", value) })),
          add(1, 1, 2, 0),
        ),
      )
      val result = folder.fold()
      if (blocked) {
        assertThat((result as FoldResult.Blocked).reason).isEqualTo("tooDeep:modifier:7:block")
      } else {
        assertThat(bytesOf((result as FoldResult.Folded).snapshot)).doesNotContain("SECRETDEEP")
      }
    }
  }

  @Test fun theCodeArgumentsTheFoldKeepsAreThese() {
    // The fold keeps these names' strings and replaces every other string of a block.
    assertThat(recordedScopeCodeArgs).isEqualTo(setOf("pathData", "fontFeatureSettings", "mask"))
  }

  private fun scopeFold(block: String): String {
    val folder = testFolder(jsonTextRules)
    folder.apply(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement("shell")),
        addRoot(1),
        create(2, TestSchema.TEXT),
        modifier(2, ModifierElement(ModifierTag(7), buildJsonObject { put("block", block) })),
        add(1, 1, 2, 0),
      ),
    )
    return bytesOf((folder.fold() as FoldResult.Folded).snapshot)
  }

  // A newer guest's text argument (the host's list has never heard of it) must not reach a Shell frame.
  @Test fun shellReplacesAStringUnderAnArgumentNameTheHostDoesNotKnow() {
    val bytes = scopeFold("""[{"c":846,"a":{"label":"SECRETNEWARG","nested":{"deeper":["SECRETDEEP"]},"maxLines":2}}]""")
    assertThat(bytes).doesNotContain("SECRETNEWARG")
    assertThat(bytes).doesNotContain("SECRETDEEP")
    assertThat(bytes).contains("maxLines")
  }

  // The recorder's real wire for a value: `{"call": tag, "args": {...}}`, here an annotated string whose annotations hold
  // a span style with a font feature (a code) and a link-like string argument, inside `drawText`'s `text` and `placeholders`.
  @Test fun shellReplacesTheTextOfAnAnnotatedStringInTheRecordersWireAndKeepsItsCodes() {
    val bytes = scopeFold(
      """[{"c":846,"a":{
        "text":{"call":495,"args":{"text":"SECRETANN","annotations":[
          {"call":601,"args":{"item":{"call":602,"args":{"fontFeatureSettings":"smcp","verbatim":"SECRETVERB","url":"SECRETURL"}},"start":0,"end":3}}]}},
        "placeholders":[{"call":601,"args":{"item":{"call":603,"args":{"tag":"SECRETRANGETAG","width":{"call":1,"args":{"value":"inf"}}}},"start":0,"end":1}}],
        "size":["inf","NaN"]}}]""",
    )
    for (secret in listOf("SECRETANN", "SECRETVERB", "SECRETURL", "SECRETRANGETAG")) assertThat(bytes).doesNotContain(secret)
    assertThat(bytes).contains("smcp")
    assertThat(bytes).contains("inf")
    assertThat(bytes).contains("NaN")
    assertThat(bytes).contains("495")
  }

  // The progress fraction is held back for the owner's decision (#448): Shell drops the command, keeps the others in order.
  @Test fun shellDropsTheProgressBarRangeInfoCommand() {
    val bytes = scopeFold(
      """[{"c":920,"a":{"contentDescription":"d"}},{"c":935,"a":{"progressBarRangeInfo":{"call":1,"args":{"current":0.37}}}},{"c":940,"a":{"testTag":"t"}}]""",
    )
    assertThat(bytes).doesNotContain("0.37")
    assertThat(bytes).doesNotContain("progressBarRangeInfo")
    assertThat(bytes).contains("920")
    assertThat(bytes).contains("940")
  }

  @Test fun wholeKeepsTheProgressBarRangeInfoCommand() {
    val folder = testFolder(jsonTextRules)
    folder.apply(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement("whole")),
        addRoot(1),
        create(2, TestSchema.TEXT),
        modifier(2, ModifierElement(ModifierTag(7), buildJsonObject { put("block", """[{"c":935,"a":{"progressBarRangeInfo":0.37}}]""") })),
        add(1, 1, 2, 0),
      ),
    )
    assertThat(bytesOf((folder.fold() as FoldResult.Folded).snapshot)).contains("0.37")
  }

  @Test fun aNonObjectModifierValueBlocksWhereTheRulesNameItsProperties() {
    val folder = testFolder()
    folder.apply(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement("shell")),
        addRoot(1),
        create(2, TestSchema.TEXT),
        modifier(2, ModifierElement(ModifierTag(7), JsonPrimitive(secretText))),
        add(1, 1, 2, 0),
      ),
    )
    assertThat((folder.fold() as FoldResult.Blocked).reason).isEqualTo("nonObjectModifier:7")
  }

  @Test fun aReplayableModifierWithNoKnownEntryAndANonObjectValueBlocks() {
    val rules = FrameFoldRules(
      replayableWidgets = setOf(TestSchema.BOX, TestSchema.TEXT),
      replayableModifiers = setOf(7, 8),
      knownWidgetProperties = TestSchema.knownWidgetProperties,
      knownModifierProperties = emptyMap(), // no entry for 8
    )
    val folder = testFolder(rules)
    folder.apply(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement("shell")),
        addRoot(1),
        create(2, TestSchema.TEXT),
        modifier(2, ModifierElement(ModifierTag(8), JsonPrimitive(secretText))),
        add(1, 1, 2, 0),
      ),
    )
    assertThat((folder.fold() as FoldResult.Blocked).reason).isEqualTo("nonObjectModifier:8")
  }

  @Test fun anIdCanBeCreatedAgainAfterARemoveWithoutDetach() {
    val batches = screen("whole").toMutableList()
    batches += listOf(
      listOf(ChildrenChange.Remove(Id(1), ChildrenTag(1), 0, false)), // #2 is gone for good
      listOf(create(2, TestSchema.TEXT), prop(2, 2, 1, str("second life")), add(1, 1, 2, 0)),
    )
    val folded = roundTrip(batches) { DumpRules(shell = false) }
    assertThat(bytesOf(folded.snapshot)).contains("second life")
    assertThat(bytesOf(folded.snapshot)).doesNotContain(secretText)
  }

  @Test fun aRemoveWithACountAboveOneDropsEveryNodeItNames() {
    // Only old guests send a count above one; the class has no constructor for it, so decode it.
    val removeBoth = Json.decodeFromString(
      Change.serializer(),
      """{"type":"remove","id":1,"tag":1,"index":0,"count":2,"detach":false}""",
    )
    val batches = screen("whole").toMutableList()
    batches += listOf(
      listOf(removeBoth),
      listOf(create(5, TestSchema.TEXT), prop(5, 2, 1, str("after")), add(1, 1, 5, 0)),
    )
    val folded = roundTrip(batches) { DumpRules(shell = false) }
    assertThat(folded.snapshot.changes.filterIsInstance<Create>().map { it.id.value }).isEqualTo(listOf(1, 5))
  }

  @Test fun aKeyThatIsNeitherAStringNorAnIntegerBlocks() {
    for (key in listOf<kotlinx.serialization.json.JsonElement>(JsonPrimitive(1.5), JsonPrimitive(true), buildJsonObject { put("k", 1) })) {
      val folder = testFolder()
      folder.apply(
        listOf(
          create(1, TestSchema.BOX),
          modifier(1, cachedFrameElement("whole")),
          addRoot(1),
          create(2, TestSchema.BOX),
          prop(2, 1, 1, key),
          add(1, 1, 2, 0),
        ),
      )
      assertThat((folder.fold() as FoldResult.Blocked).reason).isEqualTo("unsupportedKey:widget:1:1")
    }
  }

  @Test fun foldingTwiceAndAfterMoreBatchesTracksTheHost() {
    val raw = TestHost()
    val folder = testFolder()
    for (batch in screen("whole")) {
      raw.apply(batch)
      folder.apply(batch)
    }
    val first = (folder.fold() as FoldResult.Folded).snapshot
    assertThat(bytesOf((folder.fold() as FoldResult.Folded).snapshot)).isEqualTo(bytesOf(first))
    val more = listOf(create(7, TestSchema.TEXT), prop(7, 2, 1, str("later")), add(1, 1, 7, 0))
    raw.apply(more)
    folder.apply(more)
    val replayed = TestHost().also { it.apply((folder.fold() as FoldResult.Folded).snapshot.changes) }
    val d = DumpRules(shell = false)
    assertThat(dump(replayed.top(), d, raw = false)).isEqualTo(dump(raw.top(), d, raw = true))
    assertThat(bytesOf(first)).doesNotContain("later")
    assertThat(first).isInstanceOf(SnapshotChangeList::class)
  }
}
