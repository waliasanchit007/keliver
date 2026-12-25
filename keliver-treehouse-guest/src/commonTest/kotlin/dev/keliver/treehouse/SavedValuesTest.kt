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

import androidx.compose.runtime.MutableDoubleState
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.SnapshotMutationPolicy
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.snapshots.SnapshotMutableState
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.snapshots.SnapshotStateSet
import androidx.compose.runtime.structuralEqualityPolicy
import dev.keliver.ui.LayoutDirection
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** What a guest saves comes back as it was, on the engine a guest runs on too (Kotlin/JS): the types Compose's own autoSaver takes. */
class SavedValuesTest {
  private enum class Tab { Home, Cart }

  /** One of another screen, with the same simple name. */
  private object Settings {
    enum class Tab { Home, Cart }
  }

  private enum class Sort(val ascending: Boolean) {
    Newest(false) {
      override fun label() = "Newest first"
    },
    Name(true),
    ;

    open fun label() = name
  }

  /** What only the app knows how to save. */
  private class Basket(val size: Int)

  private fun encode(value: Any?) = SavedValues.encode(mapOf("key" to listOf(value)))

  private fun back(value: Any?): Any? {
    val encoded = encode(value)
    assertEquals(emptyList(), encoded.notSaved, "saved: $value")
    return SavedValues.decode(encoded.text).getValue("key").single()
  }

  @Test
  fun plainValues() {
    val values = listOf(null, "", "a \"quoted\" line\nहिन्दी 😀", true, false, 0, -7, Int.MAX_VALUE, Int.MIN_VALUE, 'x', 1.5, -0.25f)
    for (value in values) assertEquals(value, back(value))
    assertEquals(3.toShort(), back(3.toShort()))
    assertEquals((-3).toByte(), back((-3).toByte()))
    assertEquals(2.0, back(2.0))
  }

  @Test
  fun everyLongIsExact() {
    // 2^53 + 1 is the first Long a JavaScript number cannot hold; a date in milliseconds is a Long.
    for (value in listOf(0L, 1_766_534_400_000L, 9_007_199_254_740_993L, Long.MAX_VALUE, Long.MIN_VALUE)) assertEquals(value, back(value))
  }

  @Test
  fun theNumbersJsonDoesNotHave() {
    assertTrue((back(Double.NaN) as Double).isNaN())
    assertEquals(Double.POSITIVE_INFINITY, back(Double.POSITIVE_INFINITY))
    assertEquals(Float.NEGATIVE_INFINITY, back(Float.NEGATIVE_INFINITY))
  }

  @Test
  fun collections() {
    assertEquals(listOf(1, "two", null, listOf(3L)), back(listOf(1, "two", null, listOf(3L))))
    assertEquals(emptyList<Any>(), back(emptyList<Any>()))
    assertEquals(setOf("a", "b"), back(setOf("a", "b")))
    assertEquals(mapOf(1L to "one", null to null), back(mapOf(1L to "one", null to null)))
    assertEquals("a" to 2L, back("a" to 2L))
    assertEquals(Triple(1, "b", true), back(Triple(1, "b", true)))
  }

  @Test
  fun arrays() {
    assertContentEquals(byteArrayOf(1, -2), back(byteArrayOf(1, -2)) as ByteArray)
    assertContentEquals(shortArrayOf(1, -2), back(shortArrayOf(1, -2)) as ShortArray)
    assertContentEquals(intArrayOf(1, -2), back(intArrayOf(1, -2)) as IntArray)
    assertContentEquals(longArrayOf(Long.MAX_VALUE), back(longArrayOf(Long.MAX_VALUE)) as LongArray)
    assertContentEquals(floatArrayOf(1.5f), back(floatArrayOf(1.5f)) as FloatArray)
    assertContentEquals(doubleArrayOf(1.5), back(doubleArrayOf(1.5)) as DoubleArray)
    assertContentEquals(booleanArrayOf(true, false), back(booleanArrayOf(true, false)) as BooleanArray)
    assertContentEquals(charArrayOf('a', '"'), back(charArrayOf('a', '"')) as CharArray)
    assertEquals(listOf<Any?>("a", 1), (back(arrayOf<Any?>("a", 1)) as Array<*>).toList())
  }

  /** Each primitive state comes back as itself: a screen that holds a MutableIntState reads its `intValue`. */
  @Test
  fun primitiveStates() {
    assertEquals(4, assertIs<MutableIntState>(back(mutableIntStateOf(4))).intValue)
    assertEquals(Long.MAX_VALUE, assertIs<MutableLongState>(back(mutableLongStateOf(Long.MAX_VALUE))).longValue)
    assertEquals(1.5f, assertIs<MutableFloatState>(back(mutableFloatStateOf(1.5f))).floatValue)
    assertEquals(2.5, assertIs<MutableDoubleState>(back(mutableDoubleStateOf(2.5))).doubleValue)
  }

  @Test
  fun aStateKeepsItsPolicyAsOnAndroid() {
    val typed = assertIs<SnapshotMutableState<*>>(back(mutableStateOf("typed")))
    assertEquals("typed", typed.value)
    assertTrue(typed.policy === structuralEqualityPolicy<Any?>())
    val referential = assertIs<SnapshotMutableState<*>>(back(mutableStateOf(1, referentialEqualityPolicy())))
    assertTrue(referential.policy === referentialEqualityPolicy<Any?>())
    val never = assertIs<SnapshotMutableState<*>>(back(mutableStateOf(1, neverEqualPolicy())))
    assertTrue(never.policy === neverEqualPolicy<Any?>())
    assertNull(assertIs<SnapshotMutableState<*>>(back(mutableStateOf<String?>(null))).value)
  }

  @Test
  fun snapshotCollections() {
    assertEquals(listOf<Any?>("a", 2L), assertIs<SnapshotStateList<*>>(back(mutableStateListOf("a", 2L))).toList())
    assertEquals(setOf<Any?>("a", 2L), assertIs<SnapshotStateSet<*>>(back(mutableStateSetOf("a", 2L))).toSet())
    assertEquals(mapOf<Any?, Any?>("a" to 1), assertIs<SnapshotStateMap<*, *>>(back(mutableStateMapOf("a" to 1))).toMap())
  }

  /** As on Android, with no `Saver`: the constant itself comes back, so `tab == Tab.Cart` and a `when` hold. */
  @Test
  fun enums() {
    assertSame(Tab.Cart, assertIs<SnapshotMutableState<*>>(back(mutableStateOf(Tab.Cart))).value)
    assertSame(Tab.Home, assertIs<SnapshotMutableState<*>>(back(mutableStateOf<Tab?>(Tab.Home))).value)
    assertNull(assertIs<SnapshotMutableState<*>>(back(mutableStateOf<Tab?>(null))).value)
    val values = listOf(
      Tab.Cart,
      listOf(Tab.Cart, Tab.Home),
      setOf(Tab.Home, Tab.Cart),
      mapOf(Tab.Home to 1, Tab.Cart to 2),
      mapOf("a" to listOf(Tab.Cart)),
      1 to Tab.Cart,
      Triple(Tab.Home, null, Sort.Name),
    )
    for (value in values) {
      assertNull(SavedValues.unsavable(value))
      assertEquals(value, back(value))
    }
    assertEquals(listOf<Any?>(Tab.Cart), assertIs<SnapshotStateList<*>>(back(mutableStateListOf(Tab.Cart))).toList())
    // A constant with a body is of a class of its own.
    assertSame(Sort.Newest, back(Sort.Newest))
    assertSame(Settings.Tab.Cart, back(Settings.Tab.Cart))
    // A library's.
    assertSame(LayoutDirection.Rtl, back(LayoutDirection.Rtl))
  }

  /** Only the same bundle reads the text, so this does not happen; if it did, that value starts fresh and is never another constant. */
  @Test
  fun aConstantThatIsNoLongerThereStartsFresh() {
    val text = SavedValues.encode(mapOf("tab" to listOf(mutableStateOf(Tab.Cart), "kept"), "tabs" to listOf(listOf(Tab.Home, Tab.Cart)))).text
    val expected = mapOf("tab" to listOf(null, "kept"), "tabs" to listOf(null))
    assertEquals<Map<String, List<Any?>>>(expected, SavedValues.decode(text.replace("Cart", "Basket")))
    assertEquals<Map<String, List<Any?>>>(expected, SavedValues.decode(text.replace("Tab\"", "Page\"")))
  }

  @Test
  fun aValueThatCannotBeSavedIsNamedAndTheOthersAreSaved() {
    val saved = mapOf("tab" to listOf(mutableStateOf(Basket(1))), "name" to listOf("Ada"), "two" to listOf(Basket(2), "kept"))
    val encoded = SavedValues.encode(saved)
    assertEquals(listOf("Basket"), encoded.notSaved)
    // Null is what a rememberSaveable that saved nothing reads: the screen starts it from its `init`.
    val expected = mapOf("tab" to listOf(null), "name" to listOf("Ada"), "two" to listOf(null, "kept"))
    assertEquals<Map<String, List<Any?>>>(expected, SavedValues.decode(encoded.text))
  }

  @Test
  fun aStateWithAPolicyOfTheAppsOwnIsNotSavedAsOnAndroid() {
    val own = object : SnapshotMutationPolicy<Int> {
      override fun equivalent(a: Int, b: Int) = a == b
    }
    assertEquals(1, encode(mutableStateOf(1, own)).notSaved.size)
  }

  /** A back stack's screens (a SaveableStateHolder's value): one unsaved value on one screen must not take the other screens' state with it. */
  @Test
  fun oneUnsavedValueInAScreenLeavesTheOtherScreens() {
    val second = mapOf("keliver.nav" to listOf("stack"))
    val holder = mapOf(
      0L to mapOf("1k2j3h4" to listOf(mutableStateOf(Basket(1))), "-9zx81a" to listOf("typed")),
      1L to second,
    )
    val encoded = encode(holder)
    assertEquals(listOf("Basket"), encoded.notSaved)
    val expected = mapOf(0L to mapOf("1k2j3h4" to listOf(null), "-9zx81a" to listOf("typed")), 1L to second)
    assertEquals<Any?>(expected, SavedValues.decode(encoded.text).getValue("key").single())
  }

  /** What a developer reads as the screen first composes: the type, and Compose's own way to save it. */
  @Test
  fun aTypeThatCannotBeSavedIsNamedWithWhatToWrite() {
    val basket = Basket(1)
    val unsavable = assertNotNull(SavedValues.unsavable(mutableStateOf<Basket?>(basket)))
    assertEquals("Basket", unsavable.type)
    assertContains(unsavable.advice, "rememberSaveable(stateSaver = listSaver({ listOf(…) }, { Basket(…) })) { mutableStateOf(…) }")
    assertContains(SavedValues.unsavable(basket)!!.advice, "rememberSaveable(saver = listSaver(")
    for (holding in listOf(listOf(basket), setOf(basket), mapOf("a" to basket), 1 to basket, arrayOf(basket), mutableStateListOf(basket))) {
      assertEquals("Basket", SavedValues.unsavable(holding)?.type)
    }
  }

  /** It says nothing of what [SavedValues.encode] takes, and names what that leaves out as that does. */
  @Test
  fun theAdviceAgreesWithTheSave() {
    val own = object : SnapshotMutationPolicy<Int> {
      override fun equivalent(a: Int, b: Int) = a == b
    }
    val saved = listOf(
      null, "a", true, 1, 1L, 1.5, 1f, 'c', 1.toShort(), 1.toByte(), listOf(1), emptyList<Any>(), setOf("a"), mapOf("a" to 1), 1 to "a",
      Triple(1, null, "a"), intArrayOf(1), longArrayOf(1), byteArrayOf(1), charArrayOf('a'), booleanArrayOf(true), doubleArrayOf(1.0), arrayOf("a"),
      mutableStateOf("a"), mutableStateOf(null), mutableIntStateOf(1), mutableLongStateOf(1), mutableStateListOf(1), mutableStateMapOf("a" to 1),
    )
    for (value in saved) assertNull(SavedValues.unsavable(value))
    for (value in listOf(mutableStateOf(1, own), Basket(1))) assertEquals(encode(value).notSaved.single(), SavedValues.unsavable(value)?.type)
  }

  /** The app's own collection is not a holder: a null among its values would crash the screen that reads it. */
  @Test
  fun theAppsOwnCollectionsAreSavedWholeOrNotAtAll() {
    assertNull(SavedValues.decode(encode(listOf("a", Basket(1))).text).getValue("key").single())
    assertNull(SavedValues.decode(encode(mapOf("filters" to listOf(Basket(1)))).text).getValue("key").single())
  }
}
