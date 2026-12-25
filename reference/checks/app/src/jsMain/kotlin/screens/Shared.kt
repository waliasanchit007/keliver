package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.keliver.compose.animation.AnimatedContent
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.imePadding
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.pager.HorizontalPager
import dev.keliver.compose.foundation.pager.rememberPagerState
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.text.input.rememberTextFieldState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.DrawerValue
import dev.keliver.compose.material3.ModalDrawerSheet
import dev.keliver.compose.material3.ModalNavigationDrawer
import dev.keliver.compose.material3.OutlinedTextField
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.material3.rememberDrawerState
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp
import kotlinx.coroutines.launch

private const val PAGES = 4

/**
 * One state, two widgets, one of them inside `AnimatedContent`: a `TextFieldState` on two fields, a `PagerState` on the pager
 * before and after a change, a `DrawerState` on the drawer and on each of two sheets.
 */
@Composable
fun SharedScreen() {
  val scope = rememberCoroutineScope()
  val drawer = rememberDrawerState(DrawerValue.Closed)
  val pager = rememberPagerState(pageCount = { PAGES })
  val field = rememberTextFieldState()
  var otherSheet by remember { mutableStateOf(false) }
  var otherPager by remember { mutableStateOf(false) }
  var otherField by remember { mutableStateOf(false) }
  ModalNavigationDrawer(
    drawerState = drawer,
    gesturesEnabled = drawer.isOpen,
    drawerContent = {
      AnimatedContent(targetState = otherSheet, label = "sheet") { other ->
        ModalDrawerSheet(drawer) {
          Column(Modifier.padding(24.dp)) {
            Text(if (other) "The second sheet" else "The first sheet")
            Button(onClick = { otherSheet = !otherSheet }) { Text("Change the sheet") }
          }
        }
      }
    },
  ) {
    Screen("Shared states") {
      Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
        Button(onClick = { scope.launch { drawer.open() } }) { Text("Open the shared drawer") }
        Text("The drawer is ${if (drawer.isOpen) "open" else "closed"}")
        TextField(state = field, modifier = Modifier.fillMaxWidth(), label = { Text("Shared, first") })
        AnimatedContent(targetState = otherField, label = "field") { outlined ->
          if (outlined) {
            OutlinedTextField(state = field, modifier = Modifier.fillMaxWidth(), label = { Text("Shared, outlined") })
          } else {
            TextField(state = field, modifier = Modifier.fillMaxWidth(), label = { Text("Shared, second") })
          }
        }
        Button(onClick = { otherField = !otherField }) { Text("Change the field") }
        AnimatedContent(targetState = otherPager, label = "pager") { tall ->
          HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().height(if (tall) 120.dp else 72.dp)) { page ->
            Box(Modifier.fillMaxSize().background(if (tall) Color(0xFFD7E8FF) else Color(0xFFFFE8C2)), contentAlignment = Alignment.Center) {
              Text("Page ${page + 1} of $PAGES")
            }
          }
        }
        Button(onClick = { scope.launch { pager.animateScrollToPage((pager.currentPage + 1) % PAGES) } }) { Text("Next page") }
        Button(onClick = { otherPager = !otherPager }) { Text("Change the pager") }
        Text("The pager's state is on page ${pager.currentPage + 1}")
        Text("Look: as in Compose, both fields hold one text, a changed pager stays on its page, and back closes the changed drawer.")
      }
    }
  }
}
