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
package dev.keliver.capabilities

/**
 * Why a request got no answer ([HostHttpFailed.kind]), the same on Android and iOS. A later Keliver may add a kind, which
 * an older guest reads as [Other]: give a `when` over these an `else`.
 */
public enum class HostHttpFailureKind(internal val wireName: String) {
  /**
   * The server was not reached, or the connection was lost before the whole answer came. In the second case the request
   * may have arrived: a POST may have been applied.
   */
  Offline("offline"),

  /** No whole answer came in time. The request may have arrived all the same: a POST may have been applied. */
  Timeout("timeout"),

  /** No secure connection could be made: the server's certificate is not trusted, or has expired. */
  Tls("tls"),

  /** The request's or the answer's body is over the size limit ([HOST_HTTP_MAX_BODY_BYTES], or the host's lower one). */
  TooLarge("tooLarge"),

  /** Not sent, and the same request never will be: this host's rules do not allow it, or the host is too old for it. */
  Refused("refused"),

  /**
   * Not sent: the host has not started the app yet, so it is not known whether it can serve the request. The same
   * request can succeed once it has.
   */
  NotReady("notReady"),

  /** Anything else, a failure from a host that names no kind included. */
  Other("other"),
}

/**
 * A request got no answer, and [kind] says why. An answer with an error status is not this: it is an answer.
 *
 * A host throws it, and the guest's `keliver-http` throws it again: Zipline carries only an exception's text across, which
 * begins with [message], `HostHttp <kind>: <reason>` on one line, and [fromHostMessage] reads that. A host therefore puts
 * no URL, header or body in the reason, and gives the exception no cause: its text would cross too.
 */
public open class HostHttpFailed(
  public val kind: HostHttpFailureKind,
  reason: String,
) : Exception("HostHttp ${kind.wireName}: ${reason.replace(lineBreaks, " ").trim()}") {
  public companion object {
    /**
     * The failure in the [message] of the exception Zipline gives a guest, rebuilt from its first line alone; null when a
     * host threw something else. The class's name in that line is not read, so a minified host may rename it.
     */
    public fun fromHostMessage(message: String?): HostHttpFailed? {
      val (kindName, reason) = thrown.find(message?.lineSequence()?.first() ?: return null)?.destructured ?: return null
      val kind = HostHttpFailureKind.entries.firstOrNull { it.wireName == kindName }
      return if (kind != null) HostHttpFailed(kind, reason) else HostHttpFailed(HostHttpFailureKind.Other, "$kindName: $reason")
    }
  }
}

private val lineBreaks = Regex("""\s*[\r\n]+\s*""")

/** The first line of an exception's stack trace: the class's name, then the message. */
private val thrown = Regex("""^(?:[\w.$]+: )?HostHttp (\w+): (.*)$""")
