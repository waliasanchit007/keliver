package @@PACKAGE@@

/**
 * The path of a [RequestPolicy] rule, and which request paths it allows. The Android and the iOS
 * host have this same file, with the same tests.
 *
 * A path is compared part by part, after empty parts are dropped (`/a//b/` is `a/b`), which is also
 * how it is sent. A part of a rule is either text, equal to the request's part, or `{name}`: exactly
 * one part, whose value is made of ASCII letters, digits, `-`, `_`, `.` and `~`, and not of dots
 * alone. The hosts send these characters as they are and encode every other one a variable could
 * meet, so the value that is checked is the value that is sent. Anything else is refused, a `%`
 * among them: `%2F`, `%2e%2e` and `%252F` cannot stand for another path.
 *
 * `{name}` stands for a whole part, never for some of one, for two parts or for the rest of the
 * path. The name is for the reader: two rules that differ only in it allow the same requests.
 */
internal class PathPattern private constructor(
  /** The rule's path as written, without its empty parts. */
  val path: String,
  /** Each part: its text, or null for a `{name}`. */
  private val parts: List<String?>,
) {
  /** True when a request to [path], as the guest sent it, is one of this rule's. */
  fun allows(path: String): Boolean {
    val sent = partsOf(path)
    return sent.size == parts.size && parts.indices.all { i ->
      val part = parts[i]
      if (part == null) isPlainValue(sent[i]) else part == sent[i]
    }
  }

  override fun equals(other: Any?): Boolean = other is PathPattern && other.path == path && other.parts == parts
  override fun hashCode(): Int = 31 * path.hashCode() + parts.hashCode()

  companion object {
    /** [path] with its `{name}` parts read. Throws, naming the rule, when a brace is anything else. */
    fun parse(method: String, path: String): PathPattern {
      val parts = partsOf(path).map { part ->
        when {
          '{' !in part && '}' !in part -> part
          isVariable(part) -> null
          else -> throw IllegalArgumentException(
            "RequestPolicy.Rule $method /${normalize(path)}: '$part' is not a variable. A variable is one whole part of " +
              "the path, {name}, its name of letters, digits and _. For a path that really holds a brace, use Rule.exact.",
          )
        }
      }
      return PathPattern(normalize(path), parts)
    }

    /** [path] as text only: a brace in it is a brace. */
    fun exact(path: String): PathPattern = PathPattern(normalize(path), partsOf(path))

    /** "/a//b/" → "a/b": how a path is compared, and named in a refusal. */
    fun normalize(path: String): String = partsOf(path).joinToString("/")

    private fun partsOf(path: String): List<String> = path.split('/').filter { it.isNotEmpty() }

    private fun isVariable(part: String): Boolean =
      part.length > 2 && part.first() == '{' && part.last() == '}' &&
        part.substring(1, part.length - 1).all { isLetterOrDigit(it) || it == '_' }

    private fun isPlainValue(part: String): Boolean =
      part.all { isLetterOrDigit(it) || it in "-_.~" } && part.any { it != '.' }

    /** ASCII only: Char.isLetterOrDigit takes every script's. */
    private fun isLetterOrDigit(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'
  }
}
