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

// The agent guide's app of plain composable screens (docs/AGENT_GUIDE.md): data over HTTP, state that outlives a screen,
// navigation, and money without a JVM. keliver-compose-generator's llms.json names this file (`appExample`), and the guide
// embeds the text between the region markers, so what it says compiles. AgentGuideAppTest.kt is its "Test a screen" example.
// region keliver-agent-guide-screen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.safeDrawingPadding
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.items
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.CircularProgressIndicator
import dev.keliver.compose.material3.Scaffold
import dev.keliver.compose.material3.SnackbarHost
import dev.keliver.compose.material3.SnackbarHostState
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.dp
import dev.keliver.http.KeliverHttp
import dev.keliver.nav.KeliverNavHost
import dev.keliver.nav.rememberKeliverNavController
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToLong
import kotlin.time.Instant
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data class Product(val id: String, val name: String, val price: Double)

/** Your API. A status outside 200 to 299 is thrown as a KeliverHttpException. */
class ProductsRepository(private val http: KeliverHttp) {
  suspend fun products(): List<Product> = http.get("/products")
}

/** What an Android app keeps in a ViewModel: a class of your own, made once in `device/Main.kt`, above the screens. */
class ProductsState(private val repository: ProductsRepository) {
  var products by mutableStateOf<List<Product>?>(null)
    private set
  var failed by mutableStateOf(false)
    private set

  suspend fun load() {
    if (products != null) return
    failed = false
    try {
      products = repository.products()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      failed = true
    }
  }
}

/** There is no `String.format` in a guest: a price of 0 or more as `$12.50`. */
fun Double.dollars(): String {
  val cents = (this * 100).roundToLong()
  return "$" + cents / 100 + "." + (cents % 100).toString().padStart(2, '0')
}

/** A date picker's millis (UTC) as `29 Dec 2026`: `Instant`'s text is `2026-12-29T00:00:00Z`. */
fun Long.utcDate(): String {
  val (year, month, day) = Instant.fromEpochMilliseconds(this).toString().substringBefore('T').split('-')
  val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
  return "${day.toInt()} ${months[month.toInt() - 1]} $year"
}

fun List<Product>.matching(query: String): List<Product> = filter { it.name.contains(query.trim(), ignoreCase = true) }

/** `@Serializable`, the type and every route, so that the back stack is saved (as Navigation's). */
@Serializable
sealed interface Route {
  @Serializable
  data object SignIn : Route

  @Serializable
  data object Products : Route

  @Serializable
  data class Details(val product: Product) : Route
}

@Composable
fun ShopApp(state: ProductsState, onSignOut: () -> Unit) {
  val nav = rememberKeliverNavController<Route>(Route.SignIn)
  KeliverNavHost(nav) { route ->
    when (route) {
      // Compose's `navigate(Products) { popUpTo(SignIn) { inclusive = true } }`: back does not return to the sign-in.
      Route.SignIn -> SignInScreen(onSignIn = { nav.replaceAll(Route.Products) })

      Route.Products -> ProductsScreen(
        state,
        onOpen = { nav.navigate(Route.Details(it)) },
        onSignOut = {
          onSignOut() // The app keeps running: drop what was loaded for this person.
          nav.replaceAll(Route.SignIn)
        },
      )

      // Compose's `popBackStack(Products, inclusive = false)`: back to a screen, however many are above it.
      // `onBack` goes back one screen, as Compose's `popBackStack()`.
      is Route.Details -> DetailsScreen(route.product, onBack = { nav.pop() }, onDone = { nav.popUntil { it == Route.Products } })
    }
  }
}

@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SignInScreen(onSignIn: () -> Unit) {
  Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
    Button(onClick = onSignIn) { Text("Sign in") }
  }
}

/** A plain composable screen. The list is in [state], so it is still there on back; the query is saved with the screen. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ProductsScreen(state: ProductsState, onOpen: (Product) -> Unit, onSignOut: () -> Unit) {
  var query by rememberSaveable { mutableStateOf("") }
  var attempt by remember { mutableIntStateOf(0) }
  LaunchedEffect(state, attempt) { state.load() }

  Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
    Button(onClick = onSignOut) { Text("Sign out") }
    TextField(value = query, onValueChange = { query = it }, label = { Text("Search") }, modifier = Modifier.fillMaxWidth())
    val products = state.products
    when {
      products != null -> LazyColumn {
        items(products.matching(query), key = { it.id }) { product ->
          Text("${product.name}  ${product.price.dollars()}", Modifier.fillMaxWidth().clickable { onOpen(product) }.padding(16.dp))
        }
      }
      state.failed -> Button(onClick = { attempt++ }) { Text("Try again") }
      else -> CircularProgressIndicator()
    }
  }
}

@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun DetailsScreen(product: Product, onBack: () -> Unit, onDone: () -> Unit) {
  val snackbar = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { innerPadding ->
    Column(Modifier.fillMaxSize().padding(innerPadding).padding(16.dp)) {
      Button(onClick = onBack) { Text("Back") }
      Text(product.name)
      Text(product.price.dollars())
      // `showSnackbar` suspends until the snackbar is gone, so it runs in a coroutine.
      Button(onClick = { scope.launch { snackbar.showSnackbar("Saved ${product.name}") } }) { Text("Save") }
      Button(onClick = onDone) { Text("Done") }
    }
  }
}
// endregion
