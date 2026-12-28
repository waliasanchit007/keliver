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
package dev.keliver.treehouse

import dev.keliver.protocol.Id
import dev.keliver.protocol.ModifierElement
import dev.keliver.protocol.SnapshotChangeList
import dev.keliver.protocol.WidgetTag
import kotlinx.serialization.json.JsonElement

/**
 * What [ChangeFolder] may replay, as lists. The fold is generic: it knows no schema. The lists are
 * the generated `<Schema>FrameRules` (docs/SHOW_BEFORE_COMPUTE.md 2.4), passed in by the recorder
 * under the same names. Tags are as on the wire; a modifier's properties are named as in its
 * serialized value (an object's keys). **Nothing is replayable by default**: a widget or modifier
 * not listed blocks the fold (fail closed).
 */
@KeliverFrameFoldApi
public class FrameFoldRules(
  public val replayableWidgets: Set<Int> = emptySet(),
  public val replayableModifiers: Set<Int> = emptySet(),
  /**
   * Per widget, the properties whose strings `Shell` replaces (text; `@StyleToken`, `@NeverCached`
   * and `@Url` ones are not in it, so `Shell` keeps style tokens).
   */
  public val textWidgetProperties: Map<Int, Set<Int>> = emptyMap(),
  public val textModifierProperties: Map<Int, Set<String>> = emptyMap(),
  /** Per widget, the properties never stored, in either level (`@NeverCached`). */
  public val neverCachedWidgetProperties: Map<Int, Set<Int>> = emptyMap(),
  public val neverCachedModifierProperties: Map<Int, Set<String>> = emptyMap(),
  /**
   * Per widget, the `@Url` properties. In `Shell` they are written as null instead of replaced
   * (the property must be a nullable `String`; the widget draws its placeholder). They are not
   * omitted: a generated widget leaves a left-out required parameter Unset and draws nothing. A URL
   * has no line count to keep. A URL listed here but not in [textWidgetProperties] is still replaced.
   */
  public val urlWidgetProperties: Map<Int, Set<Int>> = emptyMap(),
  public val urlModifierProperties: Map<Int, Set<String>> = emptyMap(),
  /**
   * Per widget, the properties that carry a lazy item's key, where the protocol carries one. Both
   * levels replace the value by the node's position among the children kept (the key's kind, text
   * or number, is preserved).
   */
  public val positionKeyWidgetProperties: Map<Int, Set<Int>> = emptyMap(),
  public val positionKeyModifierProperties: Map<Int, Set<String>> = emptyMap(),
  /**
   * Per widget, every property (and event) tag the schema knows. The fold blocks a property the guest
   * sent whose tag is not in its widget's set (`unknownProperty:<widget>:<property>`), and a widget
   * with no entry knows none: a schema newer than the lists (a property the lists were not
   * regenerated for) can then never reach the disk unclassified, so `Shell` is an allowlist.
   */
  public val knownWidgetProperties: Map<Int, Set<Int>> = emptyMap(),
  /** Per modifier, every property name the schema knows (`unknownModifierProperty:<tag>:<name>`). */
  public val knownModifierProperties: Map<Int, Set<String>> = emptyMap(),
  /**
   * Per widget, of a structured text property, the paths of its text strings (`@TextPaths`). `Shell`
   * replaces and counts (`stringIndex`) only the strings at those paths and keeps the others (enum
   * names, codes). A path is the serialized names joined by `.`, with `[]` for every list element (or
   * object value). A text property without an entry here has every string replaced.
   */
  public val textPathWidgetProperties: Map<Int, Map<Int, Set<String>>> = emptyMap(),
  public val textPathModifierProperties: Map<Int, Map<String, Set<String>>> = emptyMap(),
  /**
   * Per widget and per modifier tag, the drawing layers it nests (`@DrawingLayers`; a tag not in it makes none): the fold weighs a
   * path by them as the host adapter does (`TreeWeights.widgetWeight`, `elementWeight`), with the same generated table as the
   * schema's host protocol.
   */
  public val widgetLayers: Map<Int, Int> = emptyMap(),
  public val modifierLayers: Map<Int, Int> = emptyMap(),
)

/** A node of the tree the fold has built from the raw batches, as the entry policy sees it. */
@KeliverFrameFoldApi
public interface FoldNode {
  public val id: Id
  public val widgetTag: WidgetTag

  /** The latest value the guest sent for this property, or null if none was sent. */
  public fun property(tag: Int): JsonElement?

  /** The node's current modifier elements, as the guest sent them (markers included). */
  public val modifierElements: List<ModifierElement>

  /** The tags of the node's children groups that hold at least one child. */
  public val childrenTags: Set<Int>

  /** The children of group [tag], in order, hidden entries included. */
  public fun children(tag: Int): List<FoldNode>
}

/**
 * Which children of a container are not shown: NF1's retained entries below the top and (B)'s
 * prepared entries. The fold prunes them with their subtrees (docs/SHOW_BEFORE_COMPUTE.md 2.3). The
 * rule uses the container's explicit entry state, not the children's order, so the retained
 * container's renderer (B0) supplies it; until then nothing is hidden.
 */
@KeliverFrameFoldApi
public fun interface HiddenEntryPolicy {
  /** True when [child], at [index] of [parent]'s children [childrenTag], is not shown. */
  public fun isHidden(parent: FoldNode, childrenTag: Int, child: FoldNode, index: Int): Boolean

  public companion object {
    public val NothingHidden: HiddenEntryPolicy = HiddenEntryPolicy { _, _, _, _ -> false }
  }
}

/**
 * How a text laid out, for `Shell`'s placeholders (docs/SHOW_BEFORE_COMPUTE.md 5.2). The recorder
 * (A3c) measures each text-bearing widget at the `ready` edge and passes the per-line character
 * counts here. Without it, the placeholder has the lines the string itself has (split at `\n`) and
 * never more characters on a line than the original line had.
 */
@KeliverFrameFoldApi
public fun interface TextLineShapes {
  /**
   * For the string number [stringIndex] (document order) inside [propertyTag]'s value: the laid-out
   * line count is the list's size; each entry is the placeholder characters that line needs
   * (`TextLine.placeholderChars`). Null when the widget did not report (the fold then uses the
   * string's own lines).
   */
  public fun lineLengths(nodeId: Id, propertyTag: Int, stringIndex: Int, text: String): List<Int>?

  public companion object {
    /**
     * No measurement: each string keeps the lines it has. A caller that takes this says so; the
     * recorder measures instead (the review of #341, L: no silent open default).
     */
    public val OwnLines: TextLineShapes = TextLineShapes { _, _, _, _ -> null }
  }
}

/**
 * Which rows of a lazy container the host laid out (docs/SHOW_BEFORE_COMPUTE.md 2.3, "only what is
 * shown"). The fold drops the children the host did not lay out, with their subtrees, in both levels:
 * they were never on screen, and a text in one has no measurement. The lazy widget keeps its counts of
 * rows before and after its window, so what the replayed list shows at its origin is what the live one
 * showed. Positions are indexes among the children the guest holds in the group.
 */
@KeliverFrameFoldApi
public fun interface LaidOutRows {
  /** The positions laid out in [childrenTag] of [nodeId]; null keeps every child (not a lazy group). */
  public fun laidOut(nodeId: Id, childrenTag: Int): IntRange?

  public companion object {
    /** Every row is kept: the fold of a content with no lazy list, or of a test that does not care. */
    public val All: LaidOutRows = LaidOutRows { _, _ -> null }
  }
}

/** A node that carries the `cachedFrame` marker, as [ChangeFolder.marks] reports it. */
@KeliverFrameFoldApi
public class MarkedNode(
  public val id: Id,
  public val widgetTag: WidgetTag,
  /** The marker's current `ready`. */
  public val ready: Boolean,
  /** False when the node is inside a hidden entry (a retained entry below the top, a prepared one). */
  public val shown: Boolean,
  /** The node is a direct child of the content's root. */
  public val rootChild: Boolean,
)

/** How much of the strings the fold keeps. */
@KeliverFrameFoldApi
public enum class FrameFoldContent {
  /** An allowlist for strings: only `cached()` nodes' strings survive, the rest become placeholders. */
  Shell,

  /** Every value is kept, except `notCached()` subtrees and `@NeverCached` values. */
  Whole,
}

@KeliverFrameFoldApi
public sealed interface FoldResult {
  /** The marked subtree, as a snapshot a fresh host can apply. */
  public class Folded(
    public val snapshot: SnapshotChangeList,
    public val content: FrameFoldContent,
    public val maxAgeMillis: Long,
    public val ready: Boolean,
    public val paneTitle: String,
  ) : FoldResult

  /**
   * Nothing may be recorded, for [reason]: `inconsistent` (a batch the fold could not follow),
   * `noMark`, `multipleMarks`, `notRootChild`, `notCachedRoot`, `notReplayable:widget:<tag>` or
   * `notReplayable:modifier:<tag>`, `nonObjectModifier:<tag>`, `unsupportedKey:<widget|modifier>:...`
   * (a position key that is neither a string nor an integer), `unknownProperty:<widget>:<property>` or
   * `unknownModifierProperty:<modifier>:<name>` (a property the lists do not know).
   */
  public class Blocked(public val reason: String) : FoldResult
}
