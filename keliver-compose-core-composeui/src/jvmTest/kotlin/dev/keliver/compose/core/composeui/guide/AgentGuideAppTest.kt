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
package dev.keliver.compose.core.composeui.guide

// The agent guide's "Test a screen" example (docs/AGENT_GUIDE.md): llms.json names this file (`appTestExample`), and the
// guide embeds the text between the region markers. It tests AgentGuideApp.kt.
// region keliver-agent-guide-screen
import dev.keliver.http.HostHttpProvider
import dev.keliver.http.HttpRequest
import dev.keliver.http.HttpResponse
import dev.keliver.http.KeliverHttp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** The host's HTTP, answered by the test. */
class FakeHttp(var status: Int, var body: String) : HostHttpProvider {
  val paths = mutableListOf<String>()

  override suspend fun execute(request: HttpRequest): HttpResponse {
    paths += request.path
    return HttpResponse(status, body)
  }
}

class ProductsTest {
  private val fake = FakeHttp(200, """[{"id": "1", "name": "Green tea", "price": 4.5}, {"id": "2", "name": "Cup", "price": 12}]""")
  private val state = ProductsState(ProductsRepository(KeliverHttp(fake)))

  @Test fun loadsTheProductsOnce() = runTest {
    state.load()
    state.load()
    assertEquals(listOf("Green tea", "Cup"), state.products?.map { it.name })
    assertEquals(listOf("/products"), fake.paths)
  }

  @Test fun aFailureCanBeTriedAgain() = runTest {
    fake.status = 500
    state.load()
    assertTrue(state.failed)
    fake.status = 200
    state.load()
    assertEquals(2, state.products?.size)
  }

  @Test fun showsPricesAndSearches() = runTest {
    state.load()
    assertEquals(listOf("$4.50", "$12.00"), state.products?.map { it.price.dollars() })
    assertEquals(listOf("Green tea"), state.products?.matching(" TEA ")?.map { it.name })
  }

  @Test fun formatsAPickedDateInUtc() {
    assertEquals("29 Dec 2026", 1_798_502_400_000L.utcDate())
  }
}
// endregion
