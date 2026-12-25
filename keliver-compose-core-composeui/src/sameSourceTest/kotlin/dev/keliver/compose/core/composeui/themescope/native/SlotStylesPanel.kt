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
package dev.keliver.compose.core.composeui.themescope.native

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DismissibleDrawerSheet
import androidx.compose.material3.DismissibleNavigationDrawer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedAssistChip
import androidx.compose.material3.ElevatedButton
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ElevatedFilterChip
import androidx.compose.material3.ElevatedSuggestionChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LeadingIconTab
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.MultiChoiceSegmentedButtonRow
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedIconToggleButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.SecureTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.Typography
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A typography whose styles are all different, and an outer style no role has: which one a slot is under shows in the size. The outer one sets
 * what the roles leave out, so what a slot merges over shows too.
 */
@Composable
internal fun SlotStylesTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    typography = Typography(
      headlineSmall = TextStyle(fontSize = 31.sp, fontWeight = FontWeight.Bold),
      titleLarge = TextStyle(fontSize = 29.sp),
      titleMedium = TextStyle(fontSize = 27.sp),
      titleSmall = TextStyle(fontSize = 23.sp, fontWeight = FontWeight.Black),
      bodyLarge = TextStyle(fontSize = 21.sp),
      bodyMedium = TextStyle(fontSize = 19.sp),
      bodySmall = TextStyle(fontSize = 17.sp),
      labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
      labelMedium = TextStyle(fontSize = 13.sp),
      labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 12.sp),
    ),
  ) {
    ProvideTextStyle(TextStyle(fontSize = 37.sp, fontWeight = FontWeight.Light, fontStyle = FontStyle.Italic, letterSpacing = 3.sp, lineHeight = 41.sp)) { content() }
  }
}

/** The text style that is current in [slot] is given to [read]. */
@Composable
internal fun Slot(slot: String, read: (String, TextStyle) -> Unit) {
  read(slot, LocalTextStyle.current)
  Text("a")
}

@Composable
internal fun ButtonSlotsPanel(read: (String, TextStyle) -> Unit) {
  SlotStylesTheme {
    Column {
      Slot("around", read)
      Button(onClick = {}) { Slot("Button.content", read) }
      ElevatedButton(onClick = {}) { Slot("ElevatedButton.content", read) }
      FilledTonalButton(onClick = {}) { Slot("FilledTonalButton.content", read) }
      OutlinedButton(onClick = {}) { Slot("OutlinedButton.content", read) }
      TextButton(onClick = {}) { Slot("TextButton.content", read) }
      IconButton(onClick = {}) { Slot("IconButton.content", read) }
      FilledIconButton(onClick = {}) { Slot("FilledIconButton.content", read) }
      FilledTonalIconButton(onClick = {}) { Slot("FilledTonalIconButton.content", read) }
      OutlinedIconButton(onClick = {}) { Slot("OutlinedIconButton.content", read) }
      IconToggleButton(checked = true, onCheckedChange = {}) { Slot("IconToggleButton.content", read) }
      FilledIconToggleButton(checked = true, onCheckedChange = {}) { Slot("FilledIconToggleButton.content", read) }
      FilledTonalIconToggleButton(checked = true, onCheckedChange = {}) { Slot("FilledTonalIconToggleButton.content", read) }
      OutlinedIconToggleButton(checked = true, onCheckedChange = {}) { Slot("OutlinedIconToggleButton.content", read) }
      FloatingActionButton(onClick = {}) { Slot("FloatingActionButton.content", read) }
      SmallFloatingActionButton(onClick = {}) { Slot("SmallFloatingActionButton.content", read) }
      LargeFloatingActionButton(onClick = {}) { Slot("LargeFloatingActionButton.content", read) }
      ExtendedFloatingActionButton(onClick = {}) { Slot("ExtendedFloatingActionButton.content", read) }
      ExtendedFloatingActionButton(
        text = { Slot("ExtendedFloatingActionButton.text", read) },
        icon = { Slot("ExtendedFloatingActionButton.icon", read) },
        onClick = {},
      )
      SingleChoiceSegmentedButtonRow {
        Slot("SingleChoiceSegmentedButtonRow.content", read)
        SegmentedButton(selected = true, onClick = {}, shape = SegmentedButtonDefaults.itemShape(0, 1)) {
          Slot("SegmentedButton.label", read)
        }
      }
      MultiChoiceSegmentedButtonRow { Slot("MultiChoiceSegmentedButtonRow.content", read) }
      Switch(checked = true, onCheckedChange = {}, thumbContent = { Slot("Switch.thumbContent", read) })
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ContainerSlotsPanel(read: (String, TextStyle) -> Unit) {
  SlotStylesTheme {
    Column {
      Surface { Slot("Surface.content", read) }
      Card { Slot("Card.content", read) }
      ElevatedCard { Slot("ElevatedCard.content", read) }
      OutlinedCard { Slot("OutlinedCard.content", read) }
      Badge { Slot("Badge.content", read) }
      BadgedBox(badge = { Slot("BadgedBox.badge", read) }) { Slot("BadgedBox.content", read) }
      ListItem(
        headlineContent = { Slot("ListItem.headlineContent", read) },
        overlineContent = { Slot("ListItem.overlineContent", read) },
        supportingContent = { Slot("ListItem.supportingContent", read) },
        leadingContent = { Slot("ListItem.leadingContent", read) },
        trailingContent = { Slot("ListItem.trailingContent", read) },
      )
      Snackbar(action = { Slot("Snackbar.action", read) }, dismissAction = { Slot("Snackbar.dismissAction", read) }) { Slot("Snackbar.content", read) }
      Box(Modifier.size(200.dp, 40.dp)) {
        SwipeToDismissBox(state = rememberSwipeToDismissBoxState(), backgroundContent = { Slot("SwipeToDismissBox.backgroundContent", read) }) {
          Slot("SwipeToDismissBox.content", read)
        }
      }
      Box(Modifier.size(200.dp, 40.dp)) {
        PullToRefreshBox(isRefreshing = false, onRefresh = {}) { Slot("PullToRefreshBox.content", read) }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChipSlotsPanel(read: (String, TextStyle) -> Unit) {
  SlotStylesTheme {
    Column {
      AssistChip(
        onClick = {},
        label = { Slot("AssistChip.label", read) },
        leadingIcon = { Slot("AssistChip.leadingIcon", read) },
        trailingIcon = { Slot("AssistChip.trailingIcon", read) },
      )
      ElevatedAssistChip(
        onClick = {},
        label = { Slot("ElevatedAssistChip.label", read) },
        leadingIcon = { Slot("ElevatedAssistChip.leadingIcon", read) },
        trailingIcon = { Slot("ElevatedAssistChip.trailingIcon", read) },
      )
      FilterChip(
        selected = true,
        onClick = {},
        label = { Slot("FilterChip.label", read) },
        leadingIcon = { Slot("FilterChip.leadingIcon", read) },
        trailingIcon = { Slot("FilterChip.trailingIcon", read) },
      )
      ElevatedFilterChip(
        selected = true,
        onClick = {},
        label = { Slot("ElevatedFilterChip.label", read) },
        leadingIcon = { Slot("ElevatedFilterChip.leadingIcon", read) },
        trailingIcon = { Slot("ElevatedFilterChip.trailingIcon", read) },
      )
      InputChip(
        selected = false,
        onClick = {},
        label = { Slot("InputChip.label", read) },
        leadingIcon = { Slot("InputChip.leadingIcon", read) },
        trailingIcon = { Slot("InputChip.trailingIcon", read) },
      )
      InputChip(selected = false, onClick = {}, label = { Text("a") }, avatar = { Slot("InputChip.avatar", read) })
      SuggestionChip(onClick = {}, label = { Slot("SuggestionChip.label", read) }, icon = { Slot("SuggestionChip.icon", read) })
      ElevatedSuggestionChip(onClick = {}, label = { Slot("ElevatedSuggestionChip.label", read) }, icon = { Slot("ElevatedSuggestionChip.icon", read) })
    }
  }
}

/** The fields have no label: a label's style moves with the field, so the guest does not say it knows it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FieldSlotsPanel(read: (String, TextStyle) -> Unit) {
  SlotStylesTheme {
    Column {
      TextField(
        value = "",
        onValueChange = {},
        placeholder = { Slot("TextField.placeholder", read) },
        leadingIcon = { Slot("TextField.leadingIcon", read) },
        trailingIcon = { Slot("TextField.trailingIcon", read) },
        prefix = { Slot("TextField.prefix", read) },
        suffix = { Slot("TextField.suffix", read) },
        supportingText = { Slot("TextField.supportingText", read) },
      )
      TextField(value = "", onValueChange = {}, label = { Slot("TextField.label", read) })
      OutlinedTextField(
        value = "",
        onValueChange = {},
        placeholder = { Slot("OutlinedTextField.placeholder", read) },
        leadingIcon = { Slot("OutlinedTextField.leadingIcon", read) },
        trailingIcon = { Slot("OutlinedTextField.trailingIcon", read) },
        prefix = { Slot("OutlinedTextField.prefix", read) },
        suffix = { Slot("OutlinedTextField.suffix", read) },
        supportingText = { Slot("OutlinedTextField.supportingText", read) },
      )
      SecureTextField(
        state = rememberTextFieldState(),
        placeholder = { Slot("SecureTextField.placeholder", read) },
        leadingIcon = { Slot("SecureTextField.leadingIcon", read) },
        trailingIcon = { Slot("SecureTextField.trailingIcon", read) },
        prefix = { Slot("SecureTextField.prefix", read) },
        suffix = { Slot("SecureTextField.suffix", read) },
        supportingText = { Slot("SecureTextField.supportingText", read) },
      )
      OutlinedSecureTextField(
        state = rememberTextFieldState(),
        placeholder = { Slot("OutlinedSecureTextField.placeholder", read) },
        leadingIcon = { Slot("OutlinedSecureTextField.leadingIcon", read) },
        trailingIcon = { Slot("OutlinedSecureTextField.trailingIcon", read) },
        prefix = { Slot("OutlinedSecureTextField.prefix", read) },
        suffix = { Slot("OutlinedSecureTextField.suffix", read) },
        supportingText = { Slot("OutlinedSecureTextField.supportingText", read) },
      )
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BarSlotsPanel(read: (String, TextStyle) -> Unit) {
  SlotStylesTheme {
    Column {
      TopAppBar(
        title = { Slot("TopAppBar.title", read) },
        navigationIcon = { Slot("TopAppBar.navigationIcon", read) },
        actions = { Slot("TopAppBar.actions", read) },
      )
      CenterAlignedTopAppBar(
        title = { Slot("CenterAlignedTopAppBar.title", read) },
        navigationIcon = { Slot("CenterAlignedTopAppBar.navigationIcon", read) },
        actions = { Slot("CenterAlignedTopAppBar.actions", read) },
      )
      MediumTopAppBar(
        title = { Text("a") },
        navigationIcon = { Slot("MediumTopAppBar.navigationIcon", read) },
        actions = { Slot("MediumTopAppBar.actions", read) },
      )
      LargeTopAppBar(
        title = { Text("a") },
        navigationIcon = { Slot("LargeTopAppBar.navigationIcon", read) },
        actions = { Slot("LargeTopAppBar.actions", read) },
      )
      BottomAppBar(actions = { Slot("BottomAppBar.actions", read) }, floatingActionButton = { Slot("BottomAppBar.floatingActionButton", read) })
      BottomAppBar { Slot("BottomAppBar.content", read) }
      NavigationBar {
        Slot("NavigationBar.content", read)
        NavigationBarItem(
          selected = true,
          onClick = {},
          icon = { Slot("NavigationBarItem.icon", read) },
          label = { Slot("NavigationBarItem.label", read) },
        )
      }
      NavigationRail(header = { Slot("NavigationRail.header", read) }) {
        Slot("NavigationRail.content", read)
        NavigationRailItem(
          selected = true,
          onClick = {},
          icon = { Slot("NavigationRailItem.icon", read) },
          label = { Slot("NavigationRailItem.label", read) },
        )
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("DEPRECATION")
@Composable
internal fun TabSlotsPanel(read: (String, TextStyle) -> Unit) {
  SlotStylesTheme {
    Column {
      TabRow(selectedTabIndex = 0) { Slot("TabRow.tabs", read) }
      ScrollableTabRow(selectedTabIndex = 0) { Slot("ScrollableTabRow.tabs", read) }
      PrimaryTabRow(selectedTabIndex = 0) {
        Slot("PrimaryTabRow.tabs", read)
        Tab(selected = true, onClick = {}, text = { Slot("Tab.text", read) }, icon = { Slot("Tab.icon", read) })
        Tab(selected = false, onClick = {}) { Slot("Tab.content", read) }
        LeadingIconTab(
          selected = false,
          onClick = {},
          text = { Slot("LeadingIconTab.text", read) },
          icon = { Slot("LeadingIconTab.icon", read) },
        )
      }
      SecondaryTabRow(selectedTabIndex = 0) { Slot("SecondaryTabRow.tabs", read) }
      PrimaryScrollableTabRow(selectedTabIndex = 0) { Slot("PrimaryScrollableTabRow.tabs", read) }
      SecondaryScrollableTabRow(selectedTabIndex = 0) { Slot("SecondaryScrollableTabRow.tabs", read) }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PageSlotsPanel(read: (String, TextStyle) -> Unit) {
  SlotStylesTheme {
    Column {
      Box(Modifier.size(300.dp, 200.dp)) {
        Scaffold(
          topBar = { Slot("Scaffold.topBar", read) },
          bottomBar = { Slot("Scaffold.bottomBar", read) },
          snackbarHost = { Slot("Scaffold.snackbarHost", read) },
          floatingActionButton = { Slot("Scaffold.floatingActionButton", read) },
        ) { Slot("Scaffold.content", read) }
      }
      Box(Modifier.size(300.dp, 60.dp)) {
        ModalNavigationDrawer(
          drawerContent = {
            Slot("ModalNavigationDrawer.drawerContent", read)
            ModalDrawerSheet {
              Slot("ModalDrawerSheet.content", read)
              NavigationDrawerItem(
                label = { Slot("NavigationDrawerItem.label", read) },
                selected = true,
                onClick = {},
                icon = { Slot("NavigationDrawerItem.icon", read) },
                badge = { Slot("NavigationDrawerItem.badge", read) },
              )
            }
          },
        ) { Slot("ModalNavigationDrawer.content", read) }
      }
      Box(Modifier.size(300.dp, 60.dp)) {
        DismissibleNavigationDrawer(
          drawerContent = {
            Slot("DismissibleNavigationDrawer.drawerContent", read)
            DismissibleDrawerSheet { Slot("DismissibleDrawerSheet.content", read) }
          },
        ) { Slot("DismissibleNavigationDrawer.content", read) }
      }
      Box(Modifier.size(300.dp, 60.dp)) {
        PermanentNavigationDrawer(
          drawerContent = {
            Slot("PermanentNavigationDrawer.drawerContent", read)
            PermanentDrawerSheet { Slot("PermanentDrawerSheet.content", read) }
          },
        ) { Slot("PermanentNavigationDrawer.content", read) }
      }
      Box(Modifier.size(300.dp, 200.dp)) {
        BottomSheetScaffold(sheetContent = { Slot("BottomSheetScaffold.sheetContent", read) }) { Slot("BottomSheetScaffold.content", read) }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DialogSlotsPanel(read: (String, TextStyle) -> Unit) {
  SlotStylesTheme {
    AlertDialog(
      onDismissRequest = {},
      confirmButton = { Slot("AlertDialog.confirmButton", read) },
      dismissButton = { Slot("AlertDialog.dismissButton", read) },
      icon = { Slot("AlertDialog.icon", read) },
      title = { Slot("AlertDialog.title", read) },
      text = { Slot("AlertDialog.text", read) },
    )
    BasicAlertDialog(onDismissRequest = {}) { Slot("BasicAlertDialog.content", read) }
    ModalBottomSheet(onDismissRequest = {}) { Slot("ModalBottomSheet.content", read) }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PopupSlotsPanel(read: (String, TextStyle) -> Unit) {
  SlotStylesTheme {
    Column {
      Box(Modifier.size(200.dp, 40.dp)) {
        DropdownMenu(expanded = true, onDismissRequest = {}) {
          Slot("DropdownMenu.content", read)
          DropdownMenuItem(
            text = { Slot("DropdownMenuItem.text", read) },
            onClick = {},
            leadingIcon = { Slot("DropdownMenuItem.leadingIcon", read) },
            trailingIcon = { Slot("DropdownMenuItem.trailingIcon", read) },
          )
        }
      }
      ExposedDropdownMenuBox(expanded = true, onExpandedChange = {}) {
        Slot("ExposedDropdownMenuBox.content", read)
        ExposedDropdownMenu(expanded = true, onDismissRequest = {}) { Slot("ExposedDropdownMenu.content", read) }
      }
      TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = {
          Slot("TooltipBox.tooltip", read)
          PlainTooltip { Slot("PlainTooltip.content", read) }
        },
        state = rememberTooltipState(initialIsVisible = true, isPersistent = true),
      ) { Slot("TooltipBox.content", read) }
      TooltipBox(
        positionProvider = TooltipDefaults.rememberRichTooltipPositionProvider(),
        tooltip = {
          RichTooltip(title = { Slot("RichTooltip.title", read) }, action = { Slot("RichTooltip.action", read) }) { Slot("RichTooltip.text", read) }
        },
        state = rememberTooltipState(initialIsVisible = true, isPersistent = true),
      ) { Text("a") }
    }
  }
}
