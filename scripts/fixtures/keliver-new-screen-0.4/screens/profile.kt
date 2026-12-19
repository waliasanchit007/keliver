package acme.screens

import androidx.compose.runtime.Composable
import dev.keliver.layout.compose.Column
import dev.keliver.material.compose.StyledText

/** Scaffolded by keliver-new-screen — every node below is portal-editable. */
@Composable
fun ProfileScreen(b: ProfileScreenBindings) {
  Column {
    StyledText(
      text = b.title,
      fontSize = 24,
      bold = true,
    )
  }
}

/** The round-trip boundary: implement this by hand; the portal never touches it. */
interface ProfileScreenBindings {
  val title: String
}
