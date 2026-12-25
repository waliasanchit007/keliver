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
package dev.keliver.treehouse

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** How a constant is made, for the test that asks whether the constants were there before. */
private var made = 0

private enum class NotTouched {
  First,
  Second,
  ;

  init {
    made++
  }
}

/** How many constants were made of the enums that no test uses: [Counted], [Throwing] and [Elsewhere]'s. */
private var unusedMade = 0

private enum class Counted {
  Only,
  ;

  init {
    unusedMade++
  }
}

private enum class Throwing {
  Only,
  ;

  init {
    unusedMade++
    error("an enum that the app has not used was made")
  }
}

private object Elsewhere {
  /** The simple name of the test's own. */
  enum class Step {
    Address,
    ;

    init {
      unusedMade++
      error("an enum that the app has not used was made")
    }
  }
}

/** What keliver-saved-enums-compiler adds to a guest: this module's tests are compiled with it, and these enums have no `Saver`. */
class SavedEnumsJsTest {
  /** After a process death nothing has used the enum yet: the text alone leads to it, and nothing was made of it as the code loaded. */
  @Test
  fun anEnumThatNothingHasTouchedIsFoundByItsName() {
    assertEquals(0, made)
    val restored = SavedValues.decode("""{"key":[["E","dev.keliver.treehouse.NotTouched","Second"]]}""").getValue("key").single()
    assertEquals(2, made)
    assertEquals<Any?>(NotTouched.Second, restored)
  }

  private enum class Step { Address, Payment }

  private enum class Sort {
    Newest {
      override fun label() = "Newest first"
    },
    Name,
    ;

    open fun label() = name
  }

  /** A library's enum that this module names neither by a constant nor as a type, so it is not registered: it needs a `Saver`. */
  private val unnamed: Any = 'a'.category

  @Test
  fun anEnumThatIsNotRegisteredIsNotSavedAndTheAdviceIsASaver() {
    val encoded = SavedValues.encode(mapOf("key" to listOf(unnamed)))
    assertEquals(listOf("CharCategory"), encoded.notSaved)
    assertContains(assertNotNull(SavedValues.unsavable(unnamed)).advice, "Saver({ it.name }, { CharCategory.valueOf(it) })")
  }

  /** Two enums of one full name (two modules can hold them): the one the name does not lead to is left out, never taken for the other. */
  @Test
  fun ofTwoEnumsWithOneNameTheSecondIsNotSaved() {
    registerSavedEnum("dev.keliver.treehouse.SavedEnumsJsTest.Step", 'a'.category::class) { arrayOf<Enum<*>>('a'.category) }
    assertNull(SavedValues.unsavable(Step.Payment))
    assertEquals(listOf("CharCategory"), SavedValues.encode(mapOf("key" to listOf(unnamed))).notSaved)
  }

  /** As on Android: a save, or the question as a screen composes, makes no constant of an enum that the app has not used. */
  @Test
  fun aSaveMakesNoConstantOfAnotherEnum() {
    // A constant; one with a body; one whose enum has the simple name of an unused one; one of an enum that is not registered.
    val values = listOf(Sort.Name, Sort.Newest, Step.Payment, unnamed)
    assertEquals(listOf(null, null, null, "CharCategory"), values.map { SavedValues.unsavable(it)?.type })
    val saved = SavedValues.encode(mapOf("key" to values)).text
    assertEquals<Any?>(listOf(Sort.Name, Sort.Newest, Step.Payment, null), SavedValues.decode(saved).getValue("key"))
    assertEquals(0, unusedMade)
  }
}
