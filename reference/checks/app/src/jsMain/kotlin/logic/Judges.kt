package checks.logic

/** What the app can say by itself about one row of the sheet. WAITING: not done yet, or only a person can tell. */
enum class Verdict { WAITING, PASS, FAIL }

/** The longest guest frame gap the sheet allows during a transfer. */
const val GAP_LIMIT_MILLIS = 700L

fun gapVerdict(longestMillis: Long): Verdict = if (longestMillis <= GAP_LIMIT_MILLIS) Verdict.PASS else Verdict.FAIL

/** How long after `closeScreen` a screen that is still composing is called a failure. */
const val CLOSE_GRACE_MILLIS = 2_000L

/**
 * The Close check. A screen without a way to close itself, or one still here after it asked, FAILS. That the whole screen
 * went away (and only once) the app cannot see: the person does, so it never says PASS.
 */
fun closeVerdict(canClose: Boolean, stillHere: Boolean): Verdict = if (!canClose || stillHere) Verdict.FAIL else Verdict.WAITING

/** Typing step 1: type `hello`, send, type `you` at once. One `hello` sent, and the field reads `you`. */
fun chatVerdict(sent: List<String>, field: String): Verdict = when {
  sent.isEmpty() -> Verdict.WAITING
  sent.last().startsWith("hello") && sent.last() != "hello" -> Verdict.FAIL // the next word leaked into the message
  sent.last() == "hello" && field == "you" -> Verdict.PASS
  sent.last() == "hello" && field.startsWith("hello") -> Verdict.FAIL // the field was not cleared
  else -> Verdict.WAITING
}

/** Typing step 6: ten digits typed fast. */
fun phoneVerdict(digits: String): Verdict = when {
  digits.length < 10 -> Verdict.WAITING
  digits == "9876543210" -> Verdict.PASS
  else -> Verdict.FAIL // a lost, doubled or moved digit
}

fun formatPhone(digits: String): String = if (digits.length <= 5) digits else digits.take(5) + "-" + digits.drop(5)

/** Typing step 7: `12a3` in the filtering field reads `123`. */
fun filterVerdict(text: String): Verdict = when {
  text == "123" -> Verdict.PASS
  text.any { !it.isDigit() } -> Verdict.FAIL
  else -> Verdict.WAITING
}

/** Typing step 11: `12a34` (or `12a3b4`) in the refusing field reads `1234`. */
fun refuseVerdict(text: String): Verdict = when {
  text == "1234" -> Verdict.PASS
  text.any { !it.isDigit() } -> Verdict.FAIL
  else -> Verdict.WAITING
}

/** Upper case: whatever is typed reads in capitals. Type `hello`. */
fun upperVerdict(text: String): Verdict = when {
  text == "HELLO" -> Verdict.PASS
  text != text.uppercase() -> Verdict.FAIL
  else -> Verdict.WAITING
}

/** A cap of ten: type `abcdefghijkl`, the field reads `abcdefghij`. */
fun capVerdict(text: String): Verdict = when {
  text.length > 10 -> Verdict.FAIL
  text == "abcdefghij" -> Verdict.PASS
  else -> Verdict.WAITING
}

/** Typing step 9: the chip, then ` please`. */
fun chipVerdict(text: String): Verdict = when {
  text == "Yes please" -> Verdict.PASS
  else -> Verdict.WAITING
}

/** A tag field: type `a,b,c,`. */
fun tagVerdict(tags: List<String>, field: String): Verdict = when {
  // toList(): a Compose state list is equal only to itself.
  tags.toList() == listOf("a", "b", "c") && field.isEmpty() -> Verdict.PASS
  tags.any { "," in it } -> Verdict.FAIL
  else -> Verdict.WAITING
}

/** Typing step 10: type, then tap outside. The validator, run on losing focus, sees the final text. */
fun blurVerdict(validatorSaw: String?, field: String): Verdict = when {
  validatorSaw == null -> Verdict.WAITING
  validatorSaw == field -> Verdict.PASS
  else -> Verdict.FAIL
}
