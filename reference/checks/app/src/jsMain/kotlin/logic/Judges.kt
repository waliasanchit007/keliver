package checks.logic

/** What the app can say by itself about one row of the sheet. WAITING: not done yet, or only a person can tell. */
enum class Verdict { WAITING, PASS, FAIL }

/** The longest guest frame gap the sheet allows during a transfer. */
const val GAP_LIMIT_MILLIS = 700L

fun gapVerdict(longestMillis: Long): Verdict = if (longestMillis <= GAP_LIMIT_MILLIS) Verdict.PASS else Verdict.FAIL

/**
 * The slider's values as the app got them: PASS once both ends arrived, FAIL on one outside the range. Where the thumb is
 * drawn only the person sees.
 */
fun sliderVerdict(lowest: Float, highest: Float): Verdict = when {
  lowest < 0f || highest > 100f -> Verdict.FAIL
  lowest <= 0.5f && highest >= 99.5f -> Verdict.PASS
  else -> Verdict.WAITING
}

/** How long after `closeScreen` a screen that is still composing is called a failure. */
const val CLOSE_GRACE_MILLIS = 2_000L

/**
 * The Close check. A screen without a way to close itself, or one still here after it asked, FAILS. That the whole screen
 * went away (and only once) the app cannot see: the person does, so it never says PASS.
 */
fun closeVerdict(canClose: Boolean, stillHere: Boolean): Verdict = if (!canClose || stillHere) Verdict.FAIL else Verdict.WAITING

/*
 * The typing rows. A text field is the host's: the app sees only what reached the guest, not what the field shows. So these
 * can refuse what the guest holds and never say PASS; the person compares the field.
 */

/**
 * Typing steps 1, 3 and 4: `hello`, one send, `you` at once. FAILS on a second message, a first one that is not `hello`, and
 * anything left in the field that is not the start of `you`. Words outside ASCII (Hindi, Japanese) it cannot judge.
 */
fun chatVerdict(sent: List<String>, field: String): Verdict {
  val first = sent.firstOrNull() ?: return Verdict.WAITING
  val wrongMessage = first.isAscii() && !first.trim().equals("hello", ignoreCase = true)
  val wrongField = field.isAscii() && !"you".startsWith(field.trim(), ignoreCase = true)
  return if (sent.size > 1 || wrongMessage || wrongField) Verdict.FAIL else Verdict.WAITING
}

private fun String.isAscii() = all { it.code < 128 }

/**
 * A field that must end up reading [expected]: while the person types, the guest holds a beginning of it. Anything else is a
 * lost, doubled or moved character, or one the app refused and got anyway.
 */
fun fieldVerdict(expected: String, held: String, ignoreCase: Boolean = true): Verdict =
  if (expected.startsWith(held, ignoreCase)) Verdict.WAITING else Verdict.FAIL

fun formatPhone(digits: String): String = if (digits.length <= 5) digits else digits.take(5) + "-" + digits.drop(5)

/** A tag field, typing `a,b,c,`: the tags so far are a, b, c in order, and the field holds nothing but the next one. */
fun tagVerdict(tags: List<String>, field: String): Verdict {
  val wanted = listOf("a", "b", "c")
  // map: also makes a plain list, and a Compose state list is equal only to itself.
  val inOrder = tags.map { it.lowercase() } == wanted.take(tags.size)
  val next = field.isEmpty() || field.equals(wanted.getOrNull(tags.size), ignoreCase = true)
  return if (inOrder && next) Verdict.WAITING else Verdict.FAIL
}

/** Typing step 10: the validator, run on losing focus, must have seen the final text: nothing arrives after it. */
fun blurVerdict(validatorSaw: String?, field: String): Verdict =
  if (validatorSaw == null || validatorSaw == field) Verdict.WAITING else Verdict.FAIL

/** A field with a mask of the app's own: the app holds what was typed, never the mask's spaces or dots. */
fun maskVerdict(held: String): Verdict = if (held.any { it == ' ' || it == '\u2022' }) Verdict.FAIL else Verdict.WAITING
