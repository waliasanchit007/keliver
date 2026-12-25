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
@file:OptIn(ExperimentalJsExport::class)

package example.guest

import dev.keliver.treehouse.savedAndBack

private enum class Sort {
  Newest {
    override fun label() = "Newest first"
  },
  Name,
  ;

  open fun label() = name
}

/** How many constants were made of the enums that nothing here uses. */
private var unusedMade = 0

private enum class Counted {
  Only,
  ;

  init {
    unusedMade++
  }
}

private object Elsewhere {
  /** The simple name of the one above. */
  enum class Sort {
    Name,
    ;

    init {
      unusedMade++
      error("an enum that the app has not used was made")
    }
  }
}

/** FixtureTest calls it in the compiled guest: a constant, one with a body, and one of an enum that this module does not name. */
@JsExport
fun savedEnums(): String =
  listOf(savedAndBack(Sort.Name), savedAndBack(Sort.Newest), savedAndBack('a'.category), "$unusedMade made").joinToString("\n")
