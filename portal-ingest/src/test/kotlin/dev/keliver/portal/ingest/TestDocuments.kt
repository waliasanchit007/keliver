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
package dev.keliver.portal.ingest

import dev.keliver.portal.LegacyCatalog
import dev.keliver.portal.document.Contract
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.UiDocument

/**
 * MS4-53: these tests exercise the legacy grammar, so they build documents under
 * [LegacyCatalog] (production code names its catalog; there is no default).
 */
internal fun UiDocument(screen: String, root: DocNode, contract: Contract, version: Long, nextHandle: Long): UiDocument =
  UiDocument(screen, root, contract, version, nextHandle, LegacyCatalog)
