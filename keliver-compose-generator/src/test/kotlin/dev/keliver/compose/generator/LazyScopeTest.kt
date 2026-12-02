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
package dev.keliver.compose.generator

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** MS4-38: [lazyScopeOf] classifies the windowed contents of lists, grids, staggered grids and pagers. */
class LazyScopeTest {
  private val unit = TypeRef("kotlin.Unit")
  private fun t(fq: String, nullable: Boolean = false) = TypeRef(fq, nullable)
  private fun fn(
    vararg params: TypeRef,
    composable: Boolean = false,
    receiver: TypeRef? = null,
    nullable: Boolean = false,
    suspend: Boolean = false,
    ret: TypeRef = unit,
  ) = TypeRef("kotlin.Function${params.size}", nullable, params.toList() + ret, composable, receiver, suspend)

  private val list = "androidx.compose.foundation.lazy.LazyListScope"
  private val grid = "androidx.compose.foundation.lazy.grid.LazyGridScope"
  private val staggered = "androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope"
  private val pager = "androidx.compose.foundation.pager.PagerScope"
  private val int = t("kotlin.Int")

  @Test fun everyScopeNamesItsWindowAndState() {
    val l = lazyScopeOf(fn(receiver = t(list)))
    assertEquals("androidx.compose.foundation.lazy.LazyListState", l?.state)
    assertEquals("dev.keliver.compose.foundation.lazy.rememberLazyWindow", l?.window)
    val g = lazyScopeOf(fn(receiver = t(grid)))
    assertEquals("dev.keliver.compose.foundation.lazy.grid.rememberLazyGridWindow", g?.window)
    assertEquals("androidx.compose.foundation.lazy.grid.LazyGridState", g?.state)
    val s = lazyScopeOf(fn(receiver = t(staggered)))
    assertEquals("dev.keliver.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridWindow", s?.window)
    assertEquals("androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState", s?.state)
    val p = lazyScopeOf(fn(int, composable = true, receiver = t(pager)))
    assertEquals("dev.keliver.compose.foundation.pager.rememberPagerWindow", p?.window)
    assertEquals("androidx.compose.foundation.pager.PagerState", p?.state)
  }

  @Test fun onlyThePagerIsAPager() {
    assertFalse(lazyScopeOf(fn(receiver = t(list)))!!.pager)
    assertFalse(lazyScopeOf(fn(receiver = t(grid)))!!.pager)
    assertFalse(lazyScopeOf(fn(receiver = t(staggered)))!!.pager)
    assertTrue(lazyScopeOf(fn(int, composable = true, receiver = t(pager)))!!.pager)
  }

  @Test fun gridsTakeADslBlockAndPagersAComposablePage() {
    assertNull(lazyScopeOf(fn(composable = true, receiver = t(grid))))
    assertNull(lazyScopeOf(fn(int, receiver = t(grid))))
    assertNull(lazyScopeOf(fn(composable = true, receiver = t(staggered))))
    assertNull(lazyScopeOf(fn(receiver = t(pager))))
    assertNull(lazyScopeOf(fn(composable = true, receiver = t(pager))))
    assertNull(lazyScopeOf(fn(t("kotlin.String"), composable = true, receiver = t(pager))))
    assertNull(lazyScopeOf(fn(t("kotlin.Int", nullable = true), composable = true, receiver = t(pager))))
    assertNull(lazyScopeOf(fn(int, int, composable = true, receiver = t(pager))))
  }

  @Test fun nullableSuspendAndNonUnitContentsAreNotWindowed() {
    for (scope in listOf(list, grid, staggered)) {
      assertNull(lazyScopeOf(fn(receiver = t(scope), nullable = true)), scope)
      assertNull(lazyScopeOf(fn(receiver = t(scope), suspend = true)), scope)
      assertNull(lazyScopeOf(fn(receiver = t(scope), ret = int)), scope)
    }
    assertNull(lazyScopeOf(fn(receiver = t("androidx.compose.foundation.layout.RowScope"))))
    assertNull(lazyScopeOf(fn()))
    assertNull(lazyScopeOf(t("kotlin.String")))
  }

  @Test fun theCrossAxisRulesAreMappedValueTypes() {
    for (fq in listOf(
      "androidx.compose.foundation.lazy.grid.GridCells",
      "androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells",
      "androidx.compose.foundation.pager.PageSize",
    )) {
      assertTrue(TypeMap.isMapped(t(fq)), fq)
    }
  }
}
