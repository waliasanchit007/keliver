package @@PACKAGE@@

import okhttp3.HttpUrl

/**
 * What a guest's HostHttp requests may reach (adoption item 3, K1). Checked
 * before anything goes on the network, in Keliver code, so an app does not
 * write its own allow-list in a bridge:
 *
 * - **one origin**: the scheme, host and port of [origin], which must be the
 *   API base's (`keliver.apiBaseUrl`); otherwise every request is refused.
 *   It must be `https` unless [allowCleartext] (debug builds only: pass
 *   `BuildConfig.DEBUG`, never `true`; a release build's `fromBuild` config
 *   also refuses an http API base at build time);
 * - **the calls you list**: [allowed], a method and a path relative to the API
 *   base each, compared part by part (`"orders/recent"`). One whole part may be
 *   variable: `"orders/{id}"`, `"orders/{id}/cancel"` ([Rule]);
 * - **state-changing calls** (any method but GET, HEAD and OPTIONS) only when
 *   [allowStateChanging] is set for this build, even if a rule allows them.
 *
 * Not restricted: the query string, and headers other than the ones
 * [OkHttpHostHttp] drops (the method-override and path-override headers among
 * them). With your own client ([KeliverConfig.httpClient], B1) a guest's
 * `Authorization`, `Proxy-Authorization` and `Cookie` are dropped too; with the
 * host's plain client a guest can set them. What goes on the wire is checked
 * again against the URL that passed, after any interceptor.
 *
 * Without a policy ([KeliverConfig.requestPolicy] null) every path under the
 * API base is allowed, as before; an app embedding Keliver screens should set
 * one.
 */
class RequestPolicy(
  val origin: HttpUrl,
  val allowed: Set<Rule>,
  val allowStateChanging: Boolean = false,
  val allowCleartext: Boolean = false,
) {
  /**
   * One allowed call: [method] (any case) and [path], relative to the API base.
   *
   * `{name}` in the path is one whole part that may vary: `Rule("GET", "orders/{id}")` allows
   * `orders/123`, not `orders`, `orders/123/items` or `orders/a%2Fb`. A value is made of ASCII
   * letters, digits, `-`, `_`, `.` and `~`; every other one is refused. A brace that is not
   * `{name}` throws here, when the rule is made.
   *
   * It allows every call of that shape: with `orders/{id}` a bundle may also call `orders/export`,
   * if your API has it. List exact paths where that matters.
   */
  class Rule private constructor(val method: String, private val pattern: PathPattern) {
    constructor(method: String, path: String) : this(method.uppercase(), PathPattern.parse(method.uppercase(), path))

    val path: String get() = pattern.path

    internal fun allows(method: String, path: String): Boolean = method == this.method && pattern.allows(path)

    override fun equals(other: Any?) = other is Rule && other.method == method && other.pattern == pattern
    override fun hashCode() = 31 * method.hashCode() + pattern.hashCode()
    override fun toString() = "$method /$path"

    companion object {
      /** A rule whose path is text only: `{id}` in it is those four characters, not a variable. */
      fun exact(method: String, path: String): Rule = Rule(method.uppercase(), PathPattern.exact(path))
    }
  }

  /**
   * Why no request to the API base [base] may go (this policy names another origin, or cleartext
   * this build does not allow), or null. [OkHttpHostHttp] checks it once, when it is built.
   */
  internal fun baseRefusal(base: HttpUrl): String? = when {
    base.scheme != origin.scheme || base.host != origin.host || base.port != origin.port ->
      "the API base ${base.scheme}://${base.host}:${base.port} is not the policy's origin ${origin.scheme}://${origin.host}:${origin.port}"
    base.scheme != "https" && !allowCleartext -> "the API base is ${base.scheme}: only https is allowed in this build"
    else -> null
  }

  /** Why [method] to [path] (relative to the API base, as the guest sent it) is refused, or null. */
  internal fun refusal(method: String, path: String): String? {
    val m = method.uppercase()
    if (m !in READ_ONLY_METHODS && !allowStateChanging) return "$m is a state-changing call, and this build does not allow them"
    if (allowed.none { it.allows(m, path) }) return "$m /${PathPattern.normalize(path)} is not in the allow-list"
    return null
  }

  companion object {
    private val READ_ONLY_METHODS = setOf("GET", "HEAD", "OPTIONS")
  }
}
