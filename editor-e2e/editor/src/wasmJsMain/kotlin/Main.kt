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
import dev.keliver.portal.render.AppPreviewEntry
import dev.keliver.portal.render.ScreenPreview

/**
 * MS4-53 slice 4: the generated-only editor the E2E suite drives (editor-e2e/README.md): the published shell with the
 * published preview contract and no presenter of its own, as keliver-new-editor.sh's 0.5 line writes it, and no
 * legacy argument to runPortalEditor.
 */
private object E2EPreviewEntry : AppPreviewEntry {
  override val label: String = "e2e-generated"
  override val screens: Map<String, ScreenPreview> = emptyMap()
}

fun main() = runPortalEditor(E2EPreviewEntry)
