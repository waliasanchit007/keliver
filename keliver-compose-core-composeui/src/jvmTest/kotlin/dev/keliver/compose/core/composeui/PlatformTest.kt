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
@file:OptIn(ExperimentalTestApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class, dev.keliver.compose.KeliverExperimentalApi::class)
@file:Suppress("DEPRECATION")

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.NativeClipboard
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.hapticfeedback.HapticFeedbackType as GuestHapticType
import dev.keliver.compose.ui.platform.ClipEntry as GuestClipEntry
import dev.keliver.compose.ui.platform.HapticCodes
import dev.keliver.compose.ui.platform.LocalClipboard as GuestLocalClipboard
import dev.keliver.compose.ui.platform.LocalClipboardManager as GuestLocalClipboardManager
import dev.keliver.compose.ui.platform.LocalHapticFeedback as GuestLocalHapticFeedback
import dev.keliver.compose.ui.platform.LocalSoftwareKeyboardController as GuestLocalKeyboard
import dev.keliver.compose.ui.platform.LocalUriHandler as GuestLocalUriHandler
import dev.keliver.compose.ui.platform.PlatformRemoteMembers
import dev.keliver.compose.ui.text.buildAnnotatedString
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.launch

/**
 * The platform locals (design §45.8) through the real protocol: the guest's `LocalUriHandler`, `LocalSoftwareKeyboardController`,
 * `LocalClipboardManager`, `LocalClipboard` and `LocalHapticFeedback` run on the HOST's locals of the same names, which the
 * test replaces with recording ones, as an app does to restrict links.
 */
class PlatformTest {
  private val log = mutableListOf<String>()

  private val keyboard = object : SoftwareKeyboardController {
    override fun show() {
      log += "keyboard show"
    }

    override fun hide() {
      log += "keyboard hide"
    }
  }

  private val haptics = object : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
      log += "haptic ${if (hapticFeedbackType == HapticFeedbackType.Confirm) "confirm" else "other"}"
    }
  }

  private val clipboard = object : ClipboardManager {
    override fun getText(): AnnotatedString? = null

    override fun setText(annotatedString: AnnotatedString) {
      log += "clip ${annotatedString.text}"
    }

    override fun getClip(): ClipEntry? = null

    override fun setClip(clipEntry: ClipEntry?) {
      log += "clip cleared"
    }

    override val nativeClipboard: NativeClipboard get() = java.awt.datatransfer.Clipboard("test")
  }

  /** A host handler that refuses every link not on https://example.com, as an app that restricts links would. */
  private val restricted = object : UriHandler {
    override fun openUri(uri: String) {
      require(uri.startsWith("https://example.com")) { "refused $uri" }
      log += "open $uri"
    }
  }

  private fun androidx.compose.ui.test.ComposeUiTest.sync(host: GuestOnHost) {
    repeat(5) {
      Snapshot.sendApplyNotifications()
      host.pump()
      waitForIdle()
    }
  }

  private fun androidx.compose.ui.test.ComposeUiTest.start(guest: @Composable () -> Unit): GuestOnHost {
    val host = guestOnHost { guest() }
    setContent {
      CompositionLocalProvider(
        LocalSoftwareKeyboardController provides keyboard,
        LocalUriHandler provides restricted,
        LocalClipboardManager provides clipboard,
        LocalHapticFeedback provides haptics,
      ) { Box(Modifier.size(300.dp)) { host.root.Render(null) } }
    }
    sync(host)
    return host
  }

  private val guestModifier get() = dev.keliver.compose.ui.Modifier

  @Composable
  private fun Panel() {
    val uri = GuestLocalUriHandler.current
    val keyboard = GuestLocalKeyboard.current
    val clipboardManager = GuestLocalClipboardManager.current
    val clipboard = GuestLocalClipboard.current
    val haptic = GuestLocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    Column {
      Text("open", modifier = guestModifier.clickable { uri.openUri("https://example.com/a") })
      Text("refused", modifier = guestModifier.clickable { uri.openUri("https://evil.test/b") })
      Text("show", modifier = guestModifier.clickable { keyboard?.show() })
      Text("hide", modifier = guestModifier.clickable { keyboard?.hide() })
      Text("copy", modifier = guestModifier.clickable { clipboardManager.setText(buildAnnotatedString { append("hello") }) })
      Text("clip", modifier = guestModifier.clickable { scope.launch { clipboard.setClipEntry(GuestClipEntry.withPlainText("world")) } })
      Text("clear", modifier = guestModifier.clickable { scope.launch { clipboard.setClipEntry(null) } })
      Text("buzz", modifier = guestModifier.clickable { haptic.performHapticFeedback(GuestHapticType.Confirm) })
      Text("tick", modifier = guestModifier.clickable { haptic.performHapticFeedback(GuestHapticType.SegmentTick) })
    }
  }

  private fun capture(block: () -> Unit): String {
    val old = System.out
    val buffer = ByteArrayOutputStream()
    System.setOut(PrintStream(buffer, true))
    try {
      block()
    } finally {
      System.setOut(old)
    }
    return buffer.toString()
  }

  @Test fun everyCommandRunsOnTheHostsOwnLocal() = runComposeUiTest {
    val host = start { Panel() }
    for (name in listOf("open", "show", "hide", "copy", "clip", "clear", "buzz", "tick")) {
      onNodeWithText(name).performClick()
      sync(host)
    }
    assertEquals(
      listOf("open https://example.com/a", "keyboard show", "keyboard hide", "clip hello", "clip world", "clip cleared", "haptic confirm", "haptic other"),
      log,
    )
    host.close()
  }

  /**
   * The lock's text for tag 522 is written by hand: each number it names is the constant both sides compile against. `SetSystemBarIcons`
   * is not in it: that command has a host feature of its own, and a changed lock would keep a bundle from every 0.5.0 host.
   */
  @Test fun theLockedWireNumbersAreTheConstants() {
    val line = java.io.File("../keliver-compose-generator/core-extras.lock.json").readText().lines()
      .single { "modifier:522:property:commands" in it }
    val commands = listOf(
      PlatformRemoteMembers.OpenUri to "openUri",
      PlatformRemoteMembers.SetClipboardText to "setClipboardText",
      PlatformRemoteMembers.ShowKeyboard to "showKeyboard",
      PlatformRemoteMembers.HideKeyboard to "hideKeyboard",
      PlatformRemoteMembers.PerformHapticFeedback to "performHapticFeedback",
    )
    assertEquals(commands.map { "${it.first}:${it.second}" }, Regex("""\\"(\d+:\w+)\\"""").findAll(line).map { it.groupValues[1] }.toList())
    val haptics = listOf(
      HapticCodes.LongPress to "LongPress",
      HapticCodes.TextHandleMove to "TextHandleMove",
      HapticCodes.Confirm to "Confirm",
      HapticCodes.ContextClick to "ContextClick",
      HapticCodes.GestureEnd to "GestureEnd",
      HapticCodes.GestureThresholdActivate to "GestureThresholdActivate",
      HapticCodes.Reject to "Reject",
      HapticCodes.SegmentFrequentTick to "SegmentFrequentTick",
      HapticCodes.SegmentTick to "SegmentTick",
      HapticCodes.ToggleOff to "ToggleOff",
      HapticCodes.ToggleOn to "ToggleOn",
      HapticCodes.VirtualKey to "VirtualKey",
      HapticCodes.KeyboardTap to "KeyboardTap",
    )
    assertEquals(haptics.joinToString(",") { "${it.first}:${it.second}" }, line.substringAfter("haptic ").substringBefore('"'))
  }

  /** The guest has the entries Compose has (a Compose bump that adds one fails here). */
  @Test fun theGuestsHapticEntriesAreComposes() {
    assertEquals(HapticFeedbackType.values().size, GuestHapticType.values().size)
  }

  @Test fun aLinkTheHostRefusesIsReportedOnceAndNeverReachesTheHost() = runComposeUiTest {
    val host = start { Panel() }
    val said = capture {
      onNodeWithText("refused").performClick()
      sync(host)
      onNodeWithText("refused").performClick()
      sync(host)
    }
    assertEquals(emptyList(), log, "a refused link opened nothing")
    assertEquals(1, Regex("platform commands").findAll(said).count(), said)
    // The host and the channel are intact: the next command still runs.
    onNodeWithText("open").performClick()
    sync(host)
    assertEquals(listOf("open https://example.com/a"), log)
    host.close()
  }

  @Test fun aHostWithNoKeyboardControllerFailsTheCommandAndKeepsGoing() = runComposeUiTest {
    val host = guestOnHost { Panel() }
    setContent {
      CompositionLocalProvider(LocalSoftwareKeyboardController provides null, LocalHapticFeedback provides haptics) {
        Box(Modifier.size(300.dp)) { host.root.Render(null) }
      }
    }
    sync(host)
    onNodeWithText("show").performClick()
    sync(host)
    onNodeWithText("buzz").performClick()
    sync(host)
    assertTrue("haptic confirm" in log, "$log")
    host.close()
  }
}
