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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.window.ComposeViewport
import dev.keliver.portal.WidgetNode
import dev.keliver.portal.render.AppPreviewEntry

/*
 * The palette's preview (owner, 25 Oct): hovering a palette row shows what it adds, drawn by the
 * canvas's own renderer — a component with its sample values, a widget as it is inserted — in a
 * small second canvas beside the palette. No guess at what a name looks like before dropping it.
 */

/** The node the palette preview draws; null while no row is hovered. */
internal val palettePreview = mutableStateOf<WidgetNode?>(null)

/** The element the preview canvas renders into (inside the palette's preview card). */
internal const val PALETTE_PREVIEW_HOST_ID = "PalettePreviewHost"

/**
 * [node] as the preview draws it: an empty container gets [samples] children (a Column of nothing
 * draws nothing — three items show how it lays them out), and every node an id below zero — the
 * preview's nodes are no document's, and never share a handle with the canvas's selection boxes.
 */
internal fun previewOf(node: WidgetNode, acceptsChildren: Boolean, samples: Int = 3): WidgetNode {
  val filled = if (acceptsChildren && node.children.isEmpty()) {
    node.copy(children = (1..samples).map { WidgetNode("StyledText", mapOf("text" to "Item $it")) })
  } else {
    node
  }
  var next = -1_000_000
  fun renumber(n: WidgetNode): WidgetNode = n.copy(id = next--, children = n.children.map(::renumber))
  return renumber(filled)
}

/** Mounts the preview canvas into [PALETTE_PREVIEW_HOST_ID] (once, after the editor's own canvas). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun mountPalettePreview(entry: AppPreviewEntry, legacy: LegacyEditorSupport) {
  val host = kotlinx.browser.document.getElementById(PALETTE_PREVIEW_HOST_ID) ?: return
  ComposeViewport(viewportContainer = host) {
    // The legacy renderer draws it (MS4-53 slice 3: portal-editor-legacy); a failure clears the preview.
    legacy.PalettePreview(EditorLegacyHost(entry), palettePreview.value) { palettePreview.value = null }
  }
}
