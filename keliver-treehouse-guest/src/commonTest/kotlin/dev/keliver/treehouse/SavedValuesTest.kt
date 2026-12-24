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
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a guest saves comes back as it was, on the engine a guest runs on too (Kotlin/JS): the types Compose's own autoSaver takes. */
class SavedValuesTest {
  private enum class Tab { Home, Cart }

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

  @Test
  fun aValueThatCannotBeSavedIsNamedAndTheOthersAreSaved() {
    val saved = mapOf("tab" to listOf(mutableStateOf(Tab.Cart)), "name" to listOf("Ada"), "two" to listOf(Tab.Home, "kept"))
    val encoded = SavedValues.encode(saved)
    assertEquals(listOf("Tab"), encoded.notSaved)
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

  /** A back stack's screens (a SaveableStateHolder's value): one enum on one screen must not take the other screens' state with it. */
  @Test
  fun oneUnsavedValueInAScreenLeavesTheOtherScreens() {
    val second = mapOf("keliver.nav" to listOf("stack"))
    val holder = mapOf(
      0L to mapOf("1k2j3h4" to listOf(mutableStateOf(Tab.Cart)), "-9zx81a" to listOf("typed")),
      1L to second,
    )
    val encoded = encode(holder)
    assertEquals(listOf("Tab"), encoded.notSaved)
    val expected = mapOf(0L to mapOf("1k2j3h4" to listOf(null), "-9zx81a" to listOf("typed")), 1L to second)
    assertEquals<Any?>(expected, SavedValues.decode(encoded.text).getValue("key").single())
  }

  /** What a developer reads as the screen first composes: the type, and Compose's own way to save it. */
  @Test
  fun aTypeThatCannotBeSavedIsNamedWithWhatToWrite() {
    class Filter(val from: Int)
    val enum = assertNotNull(SavedValues.unsavable(mutableStateOf(Tab.Home)))
    assertEquals("Tab", enum.type)
    assertContains(enum.advice, "rememberSaveable(stateSaver = Saver({ it.name }, { Tab.valueOf(it) })) { mutableStateOf(…) }")
    assertContains(SavedValues.unsavable(Tab.Home)!!.advice, "rememberSaveable(saver = Saver(")
    assertContains(SavedValues.unsavable(mutableStateOf<Filter?>(Filter(1)))!!.advice, "stateSaver = listSaver({ listOf(…) }, { Filter(…) })")
    for (holding in listOf(listOf(Tab.Home), setOf(Tab.Home), mapOf("a" to Tab.Home), 1 to Tab.Home, arrayOf(Tab.Home), mutableStateListOf(Tab.Home))) {
      assertEquals("Tab", SavedValues.unsavable(holding)?.type)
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
    for (value in listOf(mutableStateOf(1, own), Tab.Cart)) assertEquals(encode(value).notSaved.single(), SavedValues.unsavable(value)?.type)
  }

  /** The app's own collection is not a holder: a null among its values would crash the screen that reads it. */
  @Test
  fun theAppsOwnCollectionsAreSavedWholeOrNotAtAll() {
    assertNull(SavedValues.decode(encode(listOf("a", Tab.Cart)).text).getValue("key").single())
    assertNull(SavedValues.decode(encode(mapOf("filters" to listOf(Tab.Cart))).text).getValue("key").single())
  }
}
