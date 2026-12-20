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
package dev.keliver.portal.migrate

/**
 * The icons the guest's `icons-core` group has (`keliver-compose-generator/icons-core.json`; `MappingTest` fails when
 * this list and that file differ), by the legacy icon NAME: the tool writes `Icons.Filled.<Name>` (or
 * `Icons.AutoMirrored.Filled.<Name>`) for these, and reports any other name.
 */
internal object IconNames {
  val AUTO_MIRRORED: Set<String> = setOf("ArrowBack", "ArrowForward", "List", "Send")

  val FILLED: Set<String> = setOf(
    "AccountBox", "AccountCircle", "Add", "AddCircle", "ArrowDropDown", "Build", "Call", "Check", "CheckCircle", "Clear",
    "Close", "Create", "DateRange", "Delete", "Done", "Edit", "Email", "Face", "Favorite", "FavoriteBorder", "Home",
    "Info", "KeyboardArrowDown", "KeyboardArrowLeft", "KeyboardArrowRight", "KeyboardArrowUp", "LocationOn", "Lock",
    "MailOutline", "Menu", "MoreVert", "Notifications", "Person", "Phone", "Place", "PlayArrow", "Refresh", "Search",
    "Settings", "Share", "ShoppingCart", "Star", "ThumbUp", "Warning",
  )
}
