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
package dev.keliver.compose.core.composeui.windows.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.material3.DockedSearchBar
import dev.keliver.compose.material3.ExperimentalMaterial3Api
import dev.keliver.compose.material3.SearchBar
import dev.keliver.compose.material3.SearchBarDefaults
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

/** A search the way Compose's own samples write one: the field is the bar's `inputField`. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SearchPanel(open: Boolean = false, heard: (String) -> Unit = {}) {
  var query by remember { mutableStateOf("") }
  var expanded by remember { mutableStateOf(open) }
  SearchBar(
    inputField = {
      SearchBarDefaults.InputField(
        query = query,
        onQueryChange = {
          query = it
          heard("query $it")
        },
        onSearch = {
          expanded = false
          heard("search $it")
        },
        expanded = expanded,
        onExpandedChange = {
          expanded = it
          heard("expanded $it")
        },
        placeholder = { Text("Search the inbox") },
        leadingIcon = { Text("<") },
        trailingIcon = { Text("x") },
      )
    },
    expanded = expanded,
    onExpandedChange = { expanded = it },
  ) {
    Text("Results for \"$query\"", Modifier.padding(16.dp))
  }
}

/** The same search with a box of its own that opens below the field, in colours of its own. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ColouredSearch() {
  DockedSearchBar(
    inputField = {
      SearchBarDefaults.InputField(
        query = "",
        onQueryChange = {},
        onSearch = {},
        expanded = true,
        onExpandedChange = {},
        placeholder = { Text("Search the inbox") },
        leadingIcon = { Text("<") },
        colors = SearchBarDefaults.inputFieldColors(
          unfocusedPlaceholderColor = Color(0xFF00695C),
          unfocusedLeadingIconColor = Color(0xFFB71C1C),
        ),
      )
    },
    expanded = true,
    onExpandedChange = {},
    colors = SearchBarDefaults.colors(containerColor = Color(0xFFFFF59D), dividerColor = Color(0xFFB71C1C)),
  ) {
    Text("Results", Modifier.padding(16.dp))
  }
}

/** The same box in Compose's own colours. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PlainSearch(enabled: Boolean = true) {
  DockedSearchBar(
    inputField = {
      SearchBarDefaults.InputField(
        query = "",
        onQueryChange = {},
        onSearch = {},
        expanded = true,
        onExpandedChange = {},
        enabled = enabled,
        placeholder = { Text("Search the inbox") },
        leadingIcon = { Text("<") },
      )
    },
    expanded = true,
    onExpandedChange = {},
  ) {
    Text("Results", Modifier.padding(16.dp))
  }
}

/** A field that is not in a bar, whose owner takes no more than four letters and writes them in capitals. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ShortCode(heard: (String) -> Unit = {}) {
  var code by remember { mutableStateOf("") }
  SearchBarDefaults.InputField(
    query = code,
    onQueryChange = {
      code = it.take(4).uppercase()
      heard(code)
    },
    onSearch = { heard("search $it") },
    expanded = false,
    onExpandedChange = {},
  )
}
