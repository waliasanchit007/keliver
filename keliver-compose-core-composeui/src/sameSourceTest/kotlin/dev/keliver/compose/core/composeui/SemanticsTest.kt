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
package dev.keliver.compose.core.composeui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.autofill.FillableData as HostFillableData
import androidx.compose.ui.autofill.createFromText as hostCreateFromText
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.progressSemantics
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.autofill.ContentType
import dev.keliver.compose.ui.autofill.FillableData
import dev.keliver.compose.ui.autofill.contentType
import dev.keliver.compose.ui.autofill.createFromText
import dev.keliver.compose.ui.platform.testTag as guestTestTag
import dev.keliver.compose.ui.semantics.CustomAccessibilityAction
import dev.keliver.compose.ui.semantics.Role as GuestRole
import dev.keliver.compose.ui.semantics.clearAndSetSemantics
import dev.keliver.compose.ui.semantics.clearTextSubstitution
import dev.keliver.compose.ui.semantics.collapse
import dev.keliver.compose.ui.semantics.contentDescription
import dev.keliver.compose.ui.semantics.copyText
import dev.keliver.compose.ui.semantics.customActions
import dev.keliver.compose.ui.semantics.cutText
import dev.keliver.compose.ui.semantics.dismiss
import dev.keliver.compose.ui.semantics.error
import dev.keliver.compose.ui.semantics.expand
import dev.keliver.compose.ui.semantics.fillableData
import dev.keliver.compose.ui.semantics.heading
import dev.keliver.compose.ui.semantics.insertTextAtCursor
import dev.keliver.compose.ui.semantics.isTraversalGroup
import dev.keliver.compose.ui.semantics.onAutofillText
import dev.keliver.compose.ui.semantics.onClick
import dev.keliver.compose.ui.semantics.onFillData
import dev.keliver.compose.ui.semantics.onLongClick
import dev.keliver.compose.ui.semantics.pageDown
import dev.keliver.compose.ui.semantics.pageLeft
import dev.keliver.compose.ui.semantics.pageRight
import dev.keliver.compose.ui.semantics.pageUp
import dev.keliver.compose.ui.semantics.pasteText
import dev.keliver.compose.ui.semantics.requestFocus
import dev.keliver.compose.ui.semantics.role
import dev.keliver.compose.ui.semantics.scrollBy
import dev.keliver.compose.ui.semantics.scrollToIndex
import dev.keliver.compose.ui.semantics.semantics
import dev.keliver.compose.ui.semantics.setProgress
import dev.keliver.compose.ui.semantics.setSelection
import dev.keliver.compose.ui.semantics.setText
import dev.keliver.compose.ui.semantics.setTextSubstitution
import dev.keliver.compose.ui.semantics.showTextSubstitution
import dev.keliver.compose.ui.semantics.stateDescription
import dev.keliver.compose.ui.semantics.testTag
import dev.keliver.compose.ui.semantics.toggleableState
import dev.keliver.compose.ui.semantics.traversalIndex
import dev.keliver.compose.ui.state.ToggleableState
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-45 (docs/COMPOSE_GENERATOR_DESIGN.md §34): what a guest's `Modifier.semantics {}`, `clearAndSetSemantics {}`,
 * `testTag`, `progressSemantics` and `contentType` put in the HOST's semantics tree: each property the guest sets is
 * the property Compose's own `semantics {}` holds, and a state the block reads reaches the tree when it changes.
 * (Google's own semantics samples, compared with native Compose by the oracle, are GoogleSamplesTest.)
 */
@OptIn(ExperimentalTestApi::class)
class SemanticsTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.settle(host: GuestOnHost) {
    repeat(8) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  @Test fun everyPropertyTheGuestSetsReachesTheHostsTree() = runComposeUiTest {
    val host = guestOnHost {
      Column {
        Text(
          "a",
          modifier = Modifier.semantics {
            contentDescription = "described"
            stateDescription = "on"
            testTag = "t1"
            role = GuestRole.Switch
            heading()
            traversalIndex = 2f
            isTraversalGroup = true
            error("bad")
          },
        )
        Text("b", modifier = Modifier.guestTestTag("t2"))
        Text("c", modifier = Modifier.contentType(ContentType.Username).guestTestTag("t3"))
      }
    }.also { hosts += it }
    setContent { MaterialTheme { host.root.Render(null) } }
    settle(host)
    onNodeWithTag("t1").assertContentDescriptionEquals("described")
    onNodeWithTag("t1").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "on"))
    // Not Button: Button is the old decoder's fallback, so only another role proves the int crossed.
    onNodeWithTag("t1").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
    onNodeWithTag("t1").assert(SemanticsMatcher.expectValue(SemanticsProperties.TraversalIndex, 2f))
    onNodeWithTag("t1").assert(SemanticsMatcher.expectValue(SemanticsProperties.IsTraversalGroup, true))
    onNodeWithTag("t1").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    onNodeWithTag("t1").assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, "bad"))
    onNodeWithTag("t2").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
    onNodeWithTag("t3").assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentType, androidx.compose.ui.autofill.ContentType.Username))
  }

  @Test fun aStateTheBlockReadsReachesTheTreeWhenItChanges() = runComposeUiTest {
    val host = guestOnHost {
      var on by remember { mutableStateOf(false) }
      Column {
        Text(
          "toggle",
          modifier = Modifier.semantics {
            stateDescription = if (on) "Expanded" else "Collapsed"
            testTag = "state"
          },
        )
        dev.keliver.compose.material3.TextButton(onClick = { on = !on }) { Text("flip") }
      }
    }.also { hosts += it }
    setContent { MaterialTheme { host.root.Render(null) } }
    settle(host)
    onNodeWithTag("state").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
    onAllNodesWithText("flip").assertCountEquals(1)
    onNodeWithText("flip").performClick()
    settle(host)
    onNodeWithTag("state").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
  }

  @Test fun clearAndSetSemanticsDropsTheDescendantsAndMergeDescendantsMergesThem() = runComposeUiTest {
    val host = guestOnHost {
      Column {
        Column(modifier = Modifier.guestTestTag("cleared").clearAndSetSemantics { contentDescription = "only this" }) {
          Text("hidden text")
        }
        Column(modifier = Modifier.guestTestTag("merged").semantics(mergeDescendants = true) {}) {
          Text("one")
          Text("two")
        }
      }
    }.also { hosts += it }
    setContent { MaterialTheme { host.root.Render(null) } }
    settle(host)
    onNodeWithTag("cleared").assertContentDescriptionEquals("only this")
    // The cleared subtree's text is gone from the merged tree (the unmerged one keeps every node, as in Compose).
    onAllNodesWithText("hidden text").assertCountEquals(0)
    onAllNodesWithText("hidden text", useUnmergedTree = true).assertCountEquals(1)
    // Merged: the group's text is the two children's, in one node.
    onNodeWithTag("merged").assert(SemanticsMatcher.expectValue(SemanticsProperties.Text, listOf(AnnotatedString("one"), AnnotatedString("two"))))
  }

  // ---- MS4-45 slice 2 (K13): actions. The host offers each on its node, answers `true` at once and sends the call to the guest.

  @Test fun eachActionInvokedOnTheHostsNodeReachesTheGuestsLambdaWithItsArgumentsAndAnswersTrue() = runComposeUiTest {
    val log = mutableListOf<String>()
    val host = guestOnHost {
      Column {
        Text(
          "a",
          modifier = Modifier.guestTestTag("act").semantics {
            onClick("go") {
              log += "click"
              false // dropped: the host has already answered true
            }
            onLongClick {
              log += "long"
              true
            }
            expand {
              log += "expand"
              true
            }
            collapse {
              log += "collapse"
              true
            }
            dismiss {
              log += "dismiss"
              true
            }
            requestFocus {
              log += "requestFocus"
              true
            }
            pageUp {
              log += "pageUp"
              true
            }
            pageDown {
              log += "pageDown"
              true
            }
            pageLeft {
              log += "pageLeft"
              true
            }
            pageRight {
              log += "pageRight"
              true
            }
            copyText {
              log += "copy"
              true
            }
            cutText {
              log += "cut"
              true
            }
            pasteText {
              log += "paste"
              true
            }
            clearTextSubstitution {
              log += "clearSub"
              true
            }
            scrollBy { x, y ->
              log += "scrollBy $x $y"
              true
            }
            scrollToIndex {
              log += "index $it"
              true
            }
            setProgress {
              log += "progress $it"
              true
            }
            setSelection { s, e, r ->
              log += "selection $s $e $r"
              true
            }
            setText {
              log += "setText ${it.text}"
              true
            }
            insertTextAtCursor {
              log += "insert ${it.text}"
              true
            }
            onAutofillText {
              log += "autofill ${it.text}"
              true
            }
            setTextSubstitution {
              log += "sub ${it.text}"
              true
            }
            showTextSubstitution {
              log += "show $it"
              true
            }
            onFillData {
              log += "fill ${it.textValue}"
              true
            }
            customActions = listOf(
              CustomAccessibilityAction("First") {
                log += "custom First"
                true
              },
              CustomAccessibilityAction("Second") {
                log += "custom Second"
                true
              },
            )
          },
        )
      }
    }.also { hosts += it }
    setContent { MaterialTheme { host.root.Render(null) } }
    settle(host)
    val config = onNodeWithTag("act").fetchSemanticsNode().config
    val answers = mutableListOf<Boolean>()
    val hostFill = HostFillableData.hostCreateFromText("filled")
    // Says on each platform whether the host's onFillData path ran here (the guest-side path is SemanticsActionsTest's).
    println("SemanticsTest: createFromText is ${if (hostFill != null) "non-null" else "null"} on this platform; the host's onFillData ${if (hostFill != null) "ran" else "was not invoked"}")
    runOnUiThread {
      answers += config[SemanticsActions.OnClick].action!!()
      answers += config[SemanticsActions.OnLongClick].action!!()
      answers += config[SemanticsActions.Expand].action!!()
      answers += config[SemanticsActions.Collapse].action!!()
      answers += config[SemanticsActions.Dismiss].action!!()
      answers += config[SemanticsActions.RequestFocus].action!!()
      answers += config[SemanticsActions.PageUp].action!!()
      answers += config[SemanticsActions.PageDown].action!!()
      answers += config[SemanticsActions.PageLeft].action!!()
      answers += config[SemanticsActions.PageRight].action!!()
      answers += config[SemanticsActions.CopyText].action!!()
      answers += config[SemanticsActions.CutText].action!!()
      answers += config[SemanticsActions.PasteText].action!!()
      answers += config[SemanticsActions.ClearTextSubstitution].action!!()
      answers += config[SemanticsActions.ScrollBy].action!!(3f, -4.5f)
      answers += config[SemanticsActions.ScrollToIndex].action!!(70000)
      answers += config[SemanticsActions.SetProgress].action!!(0.25f)
      answers += config[SemanticsActions.SetSelection].action!!(2, 5, true)
      answers += config[SemanticsActions.SetText].action!!(AnnotatedString("héllo \"q\" 😀"))
      answers += config[SemanticsActions.InsertTextAtCursor].action!!(AnnotatedString("ins"))
      answers += config[SemanticsActions.ShowTextSubstitution].action!!(true)
      answers += config[SemanticsActions.SetTextSubstitution].action!!(AnnotatedString("sub"))
      answers += config[SemanticsActions.OnAutofillText].action!!(AnnotatedString("auto"))
      // Compose answers null for createFromText where the platform has no autofill (the desktop JVM): then the host's
      // handler cannot be invoked here (its offer is still asserted below), and the guest's "fill" is not expected.
      if (hostFill != null) answers += config[SemanticsActions.OnFillData].action!!(hostFill)
      val custom = config[SemanticsActions.CustomActions]
      answers += custom.map { it.action() }
    }
    settle(host)
    assertTrue(answers.all { it }, "every action answers true at once: $answers")
    assertEquals(listOf("First", "Second"), config[SemanticsActions.CustomActions].map { it.label })
    assertEquals("go", config[SemanticsActions.OnClick].label)
    config[SemanticsActions.OnFillData] // offered on the node either way
    assertEquals(
      listOf(
        "click", "long", "expand", "collapse", "dismiss", "requestFocus", "pageUp", "pageDown", "pageLeft", "pageRight",
        "copy", "cut", "paste", "clearSub", "scrollBy 3.0 -4.5", "index 70000", "progress 0.25", "selection 2 5 true",
        "setText héllo \"q\" 😀", "insert ins", "show true", "sub sub", "autofill auto",
      ) + listOfNotNull(if (hostFill != null) "fill filled" else null) + listOf(
        "custom First",
        "custom Second",
      ),
      log,
    )
  }

  @Test fun anActionTheGuestLeftOutIsAbsentFromTheHostsNode() = runComposeUiTest {
    val host = guestOnHost {
      val canPageDown = false
      Column {
        Text(
          "a",
          modifier = Modifier.guestTestTag("some").semantics {
            onClick { true }
            if (canPageDown) pageDown { true }
          },
        )
        Text("b", modifier = Modifier.guestTestTag("none").semantics { contentDescription = "plain" })
      }
    }.also { hosts += it }
    setContent { MaterialTheme { host.root.Render(null) } }
    settle(host)
    onNodeWithTag("some").assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick))
    onNodeWithTag("some").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.PageDown))
    onNodeWithTag("none").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
    onNodeWithTag("none").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions))
  }

  @Test fun anActionAppearsWhenAStateTheBlockReadsAllowsIt() = runComposeUiTest {
    var clicks = 0
    val host = guestOnHost {
      var canPageDown by remember { mutableStateOf(false) }
      Column {
        Text(
          "a",
          modifier = Modifier.guestTestTag("n").semantics {
            if (canPageDown) {
              pageDown {
                clicks++
                true
              }
            }
          },
        )
        dev.keliver.compose.material3.TextButton(onClick = { canPageDown = true }) { Text("allow") }
      }
    }.also { hosts += it }
    setContent { MaterialTheme { host.root.Render(null) } }
    settle(host)
    onNodeWithTag("n").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.PageDown))
    onNodeWithText("allow").performClick()
    settle(host)
    onNodeWithTag("n").assert(SemanticsMatcher.keyIsDefined(SemanticsActions.PageDown))
    onNodeWithTag("n").performSemanticsAction(SemanticsActions.PageDown)
    settle(host)
    assertEquals(1, clicks)
  }

  @Test fun aListThatShiftsBeforeTheEventArrivesRunsTheRightActionOrNone() = runComposeUiTest {
    val log = mutableListOf<String>()
    val host = guestOnHost {
      var shifted by remember { mutableStateOf(false) }
      Column {
        Text(
          "a",
          modifier = Modifier.guestTestTag("n").semantics {
            if (shifted) {
              pageUp {
                log += "pageUp"
                true
              }
            }
            pageDown {
              log += "pageDown"
              true
            }
            customActions = if (shifted) {
              listOf(
                CustomAccessibilityAction("Delete") {
                  log += "Delete"
                  true
                },
              )
            } else {
              listOf(
                CustomAccessibilityAction("Archive") {
                  log += "Archive"
                  true
                },
                CustomAccessibilityAction("Delete") {
                  log += "Delete"
                  true
                },
              )
            }
          },
        )
        dev.keliver.compose.material3.TextButton(onClick = { shifted = true }) { Text("shift") }
      }
    }.also { hosts += it }
    setContent { MaterialTheme { host.root.Render(null) } }
    settle(host)
    // The host's node as it was registered: [pageDown(0), Archive(1), Delete(2)].
    val before = onNodeWithTag("n").fetchSemanticsNode().config
    val oldPageDown = before[SemanticsActions.PageDown].action!!
    val oldCustom = before[SemanticsActions.CustomActions]
    onNodeWithText("shift").performClick()
    waitForIdle()
    // The guest's frame runs (it recomposes to [pageUp, pageDown, Delete]) but the host has not applied its batch yet.
    val batch = checkNotNull(host.takeBatch()) { "the guest recomposed after the click" }
    // These are the OLD host lambdas, still in the accessibility service's hands.
    runOnUiThread {
      assertTrue(oldPageDown())
      assertTrue(oldCustom.first { it.label == "Archive" }.action())
      assertTrue(oldCustom.first { it.label == "Delete" }.action())
    }
    host.applyBatch(batch)
    settle(host)
    // pageDown found at its new position, Archive is gone (dropped, not another action), Delete found; pageUp never ran.
    assertEquals(listOf("pageDown", "Delete"), log)
    val after = onNodeWithTag("n").fetchSemanticsNode().config
    assertEquals(listOf("Delete"), after[SemanticsActions.CustomActions].map { it.label })
    assertTrue(SemanticsActions.PageUp in after)
  }

  @Test fun aStateDrivenActionDisappearsWhenTheStateChangesBack() = runComposeUiTest {
    val host = guestOnHost {
      var allowed by remember { mutableStateOf(true) }
      Column {
        Text("a", modifier = Modifier.guestTestTag("n").semantics { if (allowed) pageDown { true } })
        dev.keliver.compose.material3.TextButton(onClick = { allowed = !allowed }) { Text("flip") }
      }
    }.also { hosts += it }
    setContent { MaterialTheme { host.root.Render(null) } }
    settle(host)
    onNodeWithTag("n").assert(SemanticsMatcher.keyIsDefined(SemanticsActions.PageDown))
    onNodeWithText("flip").performClick()
    settle(host)
    onNodeWithTag("n").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.PageDown))
    onNodeWithText("flip").performClick()
    settle(host)
    onNodeWithTag("n").assert(SemanticsMatcher.keyIsDefined(SemanticsActions.PageDown))
  }

  @Test fun aHardLabelReachesTheHostsNodeAndItsCustomActionRuns() = runComposeUiTest {
    val label = "a\"b\\c\nd 😀 é"
    val log = mutableListOf<String>()
    val host = guestOnHost {
      Column {
        Text(
          "a",
          modifier = Modifier.guestTestTag("n").semantics {
            onClick(label) { true }
            customActions = listOf(
              CustomAccessibilityAction(label) {
                log += "ran"
                true
              },
            )
          },
        )
      }
    }.also { hosts += it }
    setContent { MaterialTheme { host.root.Render(null) } }
    settle(host)
    val config = onNodeWithTag("n").fetchSemanticsNode().config
    assertEquals(label, config[SemanticsActions.OnClick].label)
    assertEquals(label, config[SemanticsActions.CustomActions].single().label)
    runOnUiThread { assertTrue(config[SemanticsActions.CustomActions].single().action()) }
    settle(host)
    assertEquals(listOf("ran"), log)
  }

  @Test fun toggleableStateAndTheCheckboxRoleReachTheHostsNode() = runComposeUiTest {
    val host = guestOnHost {
      Column {
        Text(
          "on",
          modifier = Modifier.guestTestTag("on").semantics {
            toggleableState = ToggleableState.On
            role = GuestRole.Checkbox
          },
        )
        Text("off", modifier = Modifier.guestTestTag("off").semantics { toggleableState = ToggleableState.Off })
        Text("mid", modifier = Modifier.guestTestTag("mid").semantics { toggleableState = ToggleableState.Indeterminate })
      }
    }.also { hosts += it }
    setContent { MaterialTheme { host.root.Render(null) } }
    settle(host)
    onNodeWithTag("on").assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, androidx.compose.ui.state.ToggleableState.On))
    onNodeWithTag("on").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
    onNodeWithTag("off").assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, androidx.compose.ui.state.ToggleableState.Off))
    onNodeWithTag("mid").assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, androidx.compose.ui.state.ToggleableState.Indeterminate))
  }

  @Test fun fillableDataIsOnTheHostsNodeAndOnClickUsesTheClickLabel() = runComposeUiTest {
    val host = guestOnHost {
      Column {
        Text(
          "a",
          modifier = Modifier.guestTestTag("fd").semantics {
            fillableData = FillableData.createFromText("typed")!!
            onClick("open") { true }
          },
        )
      }
    }.also { hosts += it }
    setContent { MaterialTheme { host.root.Render(null) } }
    settle(host)
    // Compose's createFromText is null where the platform has no autofill (the desktop JVM): the property is then not set, natively too.
    if (HostFillableData.hostCreateFromText("typed") != null) onNodeWithTag("fd").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.FillableData))
    onNodeWithTag("fd").assert(SemanticsMatcher("onClick labelled open") { it.config[SemanticsActions.OnClick].label == "open" })
  }

  @Test fun progressSemanticsIsComposesOwn() = runComposeUiTest {
    val host = guestOnHost {
      Column {
        Text("det", modifier = Modifier.guestTestTag("det").progressSemantics(0.25f, 0f..1f, 3))
        Text("indet", modifier = Modifier.guestTestTag("indet").progressSemantics())
      }
    }.also { hosts += it }
    setContent { MaterialTheme { host.root.Render(null) } }
    settle(host)
    onNodeWithTag("det").assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.25f, 0f..1f, 3)))
    onNodeWithTag("indet").assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate))
  }
}
