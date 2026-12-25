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
@file:OptIn(
  ExperimentalTestApi::class,
  dev.keliver.compose.wire.KeliverGeneratedApi::class,
  dev.keliver.compose.material3.ExperimentalMaterial3Api::class,
)

package dev.keliver.compose.core.composeui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.material3.AlertDialog as GuestAlertDialog
import dev.keliver.compose.material3.BasicAlertDialog
import dev.keliver.compose.material3.DatePickerDialog
import dev.keliver.compose.material3.DockedSearchBar
import dev.keliver.compose.material3.DropdownMenu
import dev.keliver.compose.material3.ExposedDropdownMenuAnchorType
import dev.keliver.compose.material3.ExposedDropdownMenuBox
import dev.keliver.compose.material3.ModalBottomSheet
import dev.keliver.compose.material3.SearchBar
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.material3.TimePickerDialog
import dev.keliver.compose.material3.TooltipBox
import dev.keliver.compose.material3.TooltipDefaults
import dev.keliver.compose.material3.rememberTooltipState
import dev.keliver.compose.ui.platform.LocalUriHandler as GuestLocalUriHandler
import dev.keliver.compose.ui.text.LinkAnnotation
import dev.keliver.compose.ui.text.buildAnnotatedString
import dev.keliver.compose.ui.text.withLink
import dev.keliver.compose.ui.window.Dialog as GuestDialog
import dev.keliver.compose.ui.window.Popup as GuestPopup
import hosttemplate.KeliverUriHandler
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame

/**
 * The host's link rules in every window of a guest (design §45.8). Compose sets `LocalUriHandler` back to the platform's in a
 * new window; Keliver puts the root's back. Each window kind draws a `file:` and an `https:` link and the two `openUri` calls,
 * with the 0.5 template's own [KeliverUriHandler]: only the `https:` ones reach the platform.
 */
class WindowLinksTest {
  private val opened = mutableListOf<String>()
  private val links = KeliverUriHandler { url, _ -> opened.add(url) }
  private val guestModifier get() = dev.keliver.compose.ui.Modifier

  @Composable
  private fun Links() {
    val uri = GuestLocalUriHandler.current
    Column {
      Text(buildAnnotatedString { withLink(LinkAnnotation.Url("file:///a")) { append("file link") } })
      Text(buildAnnotatedString { withLink(LinkAnnotation.Url("https://example.invalid/link")) { append("web link") } })
      Text("open file", modifier = guestModifier.clickable { uri.openUri("file:///b") })
      Text("open web", modifier = guestModifier.clickable { uri.openUri("https://example.invalid/open") })
    }
  }

  private fun ComposeUiTest.sync(host: GuestOnHost) {
    repeat(5) {
      Snapshot.sendApplyNotifications()
      host.pump()
      waitForIdle()
    }
  }

  private fun everyLink(window: @Composable () -> Unit) = runComposeUiTest {
    // The guest's root is the window itself, under the container `TreehouseContent` uses.
    val host = guestOnHost(productionRoot = true) { window() }
    setContent {
      CompositionLocalProvider(LocalUriHandler provides links) { MaterialTheme { host.productionRoot!!.Render() } }
    }
    sync(host)
    for (name in listOf("file link", "web link", "open file", "open web")) {
      onNodeWithText(name).performClick()
      sync(host)
    }
    assertEquals(listOf("https://example.invalid/link", "https://example.invalid/open"), opened)
    host.close()
  }

  @Test fun alertDialog() = everyLink { GuestAlertDialog(onDismissRequest = {}, confirmButton = { Links() }) }

  @Test fun basicAlertDialog() = everyLink { BasicAlertDialog(onDismissRequest = {}, content = { Links() }) }

  @Test fun modalBottomSheet() = everyLink { ModalBottomSheet(onDismissRequest = {}, content = { Links() }) }

  @Test fun dropdownMenu() = everyLink { DropdownMenu(expanded = true, onDismissRequest = {}, content = { Links() }) }

  @Test fun exposedDropdownMenu() = everyLink {
    ExposedDropdownMenuBox(expanded = true, onExpandedChange = {}) {
      TextField(value = "Anchor", onValueChange = {}, readOnly = true, modifier = guestModifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable))
      ExposedDropdownMenu(expanded = true, onDismissRequest = {}, content = { Links() })
    }
  }

  @Test fun datePickerDialog() = everyLink { DatePickerDialog(onDismissRequest = {}, confirmButton = {}, content = { Links() }) }

  @Test fun timePickerDialog() = everyLink { TimePickerDialog(onDismissRequest = {}, confirmButton = {}, title = {}, content = { Links() }) }

  @Test fun dialog() = everyLink { GuestDialog(onDismissRequest = {}, content = { Links() }) }

  @Test fun popup() = everyLink { GuestPopup(content = { Links() }) }

  @Test fun popupWithAPositionProvider() = everyLink {
    GuestPopup(popupPositionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(), content = { Links() })
  }

  /** A popup that is no "window" for the touch observer (`notWindows`), and a window of its own all the same. */
  @Test fun tooltip() = everyLink {
    val state = rememberTooltipState(isPersistent = true)
    LaunchedEffect(Unit) { state.show() }
    TooltipBox(
      positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
      tooltip = { Links() },
      state = state,
    ) { Text("Anchor") }
  }

  @Test fun searchBar() = everyLink { SearchBar(inputField = {}, expanded = true, onExpandedChange = {}, content = { Links() }) }

  @Test fun dockedSearchBar() = everyLink { DockedSearchBar(inputField = {}, expanded = true, onExpandedChange = {}, content = { Links() }) }

  /** Why the handler is put back at all: Compose itself gives a new window the platform's handler. */
  @Test fun composeResetsTheHandlerInANewWindow() = runComposeUiTest {
    var inside: UriHandler? = null
    setContent {
      CompositionLocalProvider(LocalUriHandler provides links) {
        AlertDialog(onDismissRequest = {}, confirmButton = { inside = LocalUriHandler.current })
      }
    }
    waitForIdle()
    assertNotSame<UriHandler?>(links, inside)
  }

  /**
   * A new window widget fails here until it has its test above. Every generated renderer named like a window is listed; and no
   * renderer draws a slot's widgets by any way but the slot's own `Render`, which puts the handler back.
   */
  @Test fun everyGeneratedWindowWidgetHasATest() {
    val generated = File("..").listFiles()!!.filter { it.name.startsWith("keliver-compose-") && it.name.endsWith("-composeui") }
      .flatMap { it.resolve("src/commonMain/kotlin").walk().filter { f -> f.name == "Generated.kt" }.toList() }
    val source = generated.joinToString("\n") { it.readText() }
    val named = Regex("""class ComposeUiGen(\w*(?:Dialog|Sheet|Menu|Tooltip|Popup|SearchBar|ModalWide)\w*?)\d+\b""")
      .findAll(source).map { it.groupValues[1] }.toSortedSet()
    assertEquals(
      sortedSetOf(
        "AlertDialog", "BasicAlertDialog", "DatePickerDialog", "Dialog", "DockedSearchBar", "DropdownMenu",
        "ExposedDropdownMenuBox", "ExposedDropdownMenuBoxScopeExposedDropdownMenu", "ModalBottomSheet", "Popup", "SearchBar",
        "TimePickerDialog", "TooltipBox",
        // No window of their own: a sheet inside the scaffold, a sheet's handle, a search bar's field, a menu's row, and what stands
        // inside a TooltipBox's popup.
        "BottomSheetScaffold", "BottomSheetDefaultsDragHandle", "SearchBarDefaultsInputField", "DropdownMenuItem",
        "TooltipScopePlainTooltip", "TooltipScopeRichTooltip",
        "DismissibleDrawerSheet", "ModalDrawerSheet", "PermanentDrawerSheet", "ExposedDropdownMenuDefaultsTrailingIcon",
      ),
      named,
    )
    assertEquals(emptyList(), Regex("""\.widgets\b(?!\.size)""").findAll(source).map { it.value }.toList(), "a slot is drawn by its Render")
  }
}
