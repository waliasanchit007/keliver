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

import androidx.compose.ui.graphics.vector.ImageVector

/**
 * An icon group's host half (MS4-19): the icons it knows, by the name a guest sends
 * (`"Filled.Close"`). `IconsCore` (keliver-compose-icons-core-composeui) and `IconsExtended`
 * (keliver-compose-icons-extended-composeui) are generated implementations.
 */
public fun interface IconResolver {
  /** The icon named [name], or null when this group does not have it. */
  public fun resolve(name: String): ImageVector?
}

/**
 * The icon groups a host ships. A guest's icon is looked up in them in order; one none of them has
 * renders a neutral placeholder and is reported once (see `K_ImageVector.toCompose`). A host with no
 * group installed draws the placeholder for every icon.
 *
 * Installed once, at start-up, by `keliverComposeWidgetSystem(...)` (keliver-compose-root-composeui).
 * It is process-wide, like the host's mismatch sink: the icon groups are part of the host build, not
 * of one app's session.
 */
public object IconRegistry {
  private var resolvers: List<IconResolver> = emptyList()

  /** Replaces the installed groups with [groups]. */
  public fun install(groups: List<IconResolver>) {
    resolvers = groups.toList()
  }

  /** The first installed group's icon named [name], or null. */
  public fun resolve(name: String): ImageVector? {
    for (r in resolvers) r.resolve(name)?.let { return it }
    return null
  }
}
