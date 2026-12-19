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
import androidx.compose.runtime.Composable
import dev.keliver.portal.LegacyCatalog
import dev.keliver.portal.WidgetCatalog
import dev.keliver.portal.WidgetNode

/**
 * MS4-53 slice 3: the published editor has no legacy grammar of its own. The tests of the shell's legacy-screen
 * behaviour (dp clamps, token pickers, scoped modifiers) read legacy's catalog through the same seam an editor
 * with legacy plugged in uses, installed for one test and removed after. No canvas: those tests draw nothing.
 */
internal object TestLegacySupport : LegacyEditorSupport {
  override val catalog: WidgetCatalog = LegacyCatalog

  override fun exportKotlin(tree: WidgetNode): String = dev.keliver.portal.exportKotlin(tree)

  override val selection: EditorSelection = DefaultEditorSelection()

  @Composable
  override fun Canvas(host: LegacyCanvasHost) {
    error("tests draw no legacy canvas")
  }

  @Composable
  override fun PalettePreview(host: LegacyCanvasHost, node: WidgetNode?, onFailure: () -> Unit) {
    error("tests draw no legacy canvas")
  }

  /** Plug legacy's grammar in; undo with [remove]. */
  fun install() {
    legacySupport = this
  }

  fun remove() {
    legacySupport = null
  }
}
