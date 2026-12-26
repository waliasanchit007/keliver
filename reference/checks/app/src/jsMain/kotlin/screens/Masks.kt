package checks.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import checks.logic.Verdict
import checks.logic.maskVerdict
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.imePadding
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.text.KeyboardOptions
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.TextField
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.text.AnnotatedString
import dev.keliver.compose.ui.text.input.KeyboardType
import dev.keliver.compose.ui.text.input.OffsetMapping
import dev.keliver.compose.ui.text.input.TransformedText
import dev.keliver.compose.ui.text.input.VisualTransformation

private const val DOT = "\u2022"

/** A card number in groups of four: `4242 4242 4242 4242`. */
object CardGroups : VisualTransformation {
  override fun filter(text: AnnotatedString): TransformedText = TransformedText(
    AnnotatedString(text.text.chunked(4).joinToString(" ")),
    object : OffsetMapping {
      override fun originalToTransformed(offset: Int): Int = offset + if (offset == 0) 0 else (offset - 1) / 4

      override fun transformedToOriginal(offset: Int): Int = offset - offset / 5
    },
  )
}

/** A number hidden except its last four characters. */
object LastFour : VisualTransformation {
  override fun filter(text: AnnotatedString): TransformedText {
    val hidden = maxOf(0, text.text.length - 4)
    return TransformedText(AnnotatedString(DOT.repeat(hidden) + text.text.drop(hidden)), OffsetMapping.Identity)
  }
}

/** Hides a number only once it is whole: at twelve characters. */
object HideAtTwelve : VisualTransformation {
  override fun filter(text: AnnotatedString): TransformedText =
    TransformedText(if (text.text.length == 12) AnnotatedString(DOT.repeat(12)) else text, OffsetMapping.Identity)
}

/** Three fields, each with a `VisualTransformation` of the app's own, and what the app holds of each. */
@Composable
fun MasksScreen() {
  var card by rememberSaveable { mutableStateOf("") }
  var number by rememberSaveable { mutableStateOf("") }
  var secret by rememberSaveable { mutableStateOf("") }
  Screen("Masks") {
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
      MaskedField("Card number", card, { card = it.take(16) }, CardGroups)
      MaskedField("12 digits, last four shown", number, { number = it.take(12) }, LastFour)
      MaskedField("12 digits, hidden when whole", secret, { secret = it.take(12) }, HideAtTwelve)
      Text(
        "Look: as in Compose, groups of four; dots but for the last four; digits until the 12th, then all dots. " +
          "A new character may take a moment to be formatted.",
      )
    }
  }
}

@Composable
private fun MaskedField(label: String, value: String, onValueChange: (String) -> Unit, mask: VisualTransformation) {
  Column {
    TextField(
      value = value,
      onValueChange = onValueChange,
      modifier = Modifier.fillMaxWidth(),
      label = { Text(label) },
      visualTransformation = mask,
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
      singleLine = true,
    )
    Text(if (maskVerdict(value) == Verdict.FAIL) "FAIL: the mask reached the app: \"$value\"" else "$label, the app holds: \"$value\"")
  }
}
