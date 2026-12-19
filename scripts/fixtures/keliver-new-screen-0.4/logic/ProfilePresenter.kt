package acme.logic

import androidx.compose.runtime.Composable
import acme.screens.ProfileScreenBindings

/** HAND-OWNED: produce ProfileScreen's bindings (Style B presenter). */
@Composable
fun ProfilePresenter(): ProfileScreenBindings {
  return object : ProfileScreenBindings {
    override val title: String = "Profile"
  }
}
