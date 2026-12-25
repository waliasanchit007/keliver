package checks.logic

import dev.keliver.capabilities.withRequestProgress
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay

/** CRC-32 (the zlib one, as the check server computes it) of an ASCII text. */
object Crc32 {
  private val table = IntArray(256) { n ->
    var c = n
    repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }
    c
  }

  private const val CHUNK = 128 * 1024

  /** In chunks, with a [pause] between them: ten MiB at once would hold the guest's frames for seconds. */
  suspend fun of(text: String, pause: suspend () -> Unit = { delay(1) }): String {
    var crc = -1
    var from = 0
    while (from < text.length) {
      val to = minOf(from + CHUNK, text.length)
      for (i in from until to) crc = (crc ushr 8) xor table[(crc xor text[i].code) and 0xFF]
      from = to
      if (from < text.length) pause()
    }
    return ((crc xor -1).toLong() and 0xFFFFFFFFL).toString(16).padStart(8, '0')
  }
}

const val MIB = 1024 * 1024

/** The ASCII body of a post: 16 characters, repeated. */
fun payload(mib: Int): String = "0123456789abcdef".repeat(mib * (MIB / 16))

class TransferResult(val verdict: Verdict, val text: String)

/** GET `get?mib=N`: the server sends N MiB and its CRC-32 in `x-crc32`. */
suspend fun getCheck(web: Web, mib: Int): TransferResult = attempt("get $mib MiB") {
  val response = web.send("GET", "get", mapOf("mib" to mib.toString()))
  val crc = Crc32.of(response.body)
  val same = response.status == 200 && response.body.length == mib * MIB && crc == response.header("x-crc32")
  TransferResult(
    if (same) Verdict.PASS else Verdict.FAIL,
    "get $mib MiB: status ${response.status}, size ${response.body.length}, crc $crc (server ${response.header("x-crc32")})",
  )
}

/** POST `post`: the server answers `size=N crc32=xxxxxxxx` of what it got. */
suspend fun postCheck(web: Web, mib: Int): TransferResult = attempt("post $mib MiB") {
  val sent = payload(mib)
  val crc = Crc32.of(sent)
  val response = web.send("POST", "post", body = sent)
  val same = response.status == 200 && response.body == "size=${sent.length} crc32=$crc"
  TransferResult(
    if (same) Verdict.PASS else Verdict.FAIL,
    "post $mib MiB: status ${response.status}, sent ${sent.length} crc $crc, server says ${response.body.take(60)}",
  )
}

/** What a progress listener was told: the newest count, and how often it was called. */
data class Progress(val done: Long = 0, val total: Long? = null, val calls: Int = 0) {
  fun told(done: Long, total: Long?) = Progress(done, total, calls + 1)

  /** For a determinate bar: 0 while the total is not known. */
  val fraction: Float get() = if (total == null || total <= 0) 0f else (done.toDouble() / total).toFloat()

  val line: String get() = "$done of ${total ?: "?"} bytes, $calls calls"
}

/** [postCheck] with the host telling how much of the body is out. */
suspend fun uploadProgressCheck(web: Web, mib: Int, told: (Long, Long?) -> Unit): TransferResult =
  withRequestProgress(onUpload = told) { postCheck(web, mib) }

/** [getCheck] with the host telling how much of the answer is in. */
suspend fun downloadProgressCheck(web: Web, mib: Int, told: (Long, Long?) -> Unit): TransferResult =
  withRequestProgress(onDownload = told) { getCheck(web, mib) }

/**
 * How long the server is asked to hold the "timeout" request: longer than any limit of the hosts, which are at most 30 s
 * without progress and 60 s for a whole call.
 */
const val SLOW_ANSWER_SECONDS = 90

/** The error kinds [errorKind] names, which a request can be expected to fail with. */
object ErrorKinds {
  const val OFFLINE = "offline"
  const val TIMEOUT = "timeout"
  const val BAD_CERTIFICATE = "bad certificate"
}

/**
 * A small request and what should happen to it: an answer ([expect] null: status 200 and the path as the body), or an
 * error of that kind (stop the server, serve a bad certificate, or wait). Anything else FAILS, an answer too.
 */
suspend fun requestCheck(web: Web, path: String, expect: String?, query: Map<String, String> = emptyMap()): TransferResult {
  val wanted = if (expect == null) "an answer" else "an error of kind \"$expect\""
  return try {
    val response = web.send("GET", path, query)
    val same = expect == null && response.status == 200 && response.body == path
    TransferResult(
      if (same) Verdict.PASS else Verdict.FAIL,
      "$path: expected $wanted, got status ${response.status}, ${response.body.take(40)}",
    )
  } catch (e: CancellationException) {
    throw e
  } catch (e: Throwable) {
    val message = e.message.orEmpty()
    val kind = errorKind(message)
    TransferResult(
      if (kind == expect) Verdict.PASS else Verdict.FAIL,
      "$path: expected $wanted, got error kind \"$kind\": ${message.lineSequence().first().take(160)}",
    )
  }
}

private suspend fun attempt(what: String, block: suspend () -> TransferResult): TransferResult = try {
  block()
} catch (e: CancellationException) {
  throw e
} catch (e: Throwable) {
  val message = e.message.orEmpty()
  TransferResult(Verdict.FAIL, "$what: error kind \"${errorKind(message)}\": ${message.lineSequence().first().take(160)}")
}

/** The kind a host that names one (`HostHttp <kind>: <reason>`) puts first in the message; null for one that does not. */
private val namedKind = Regex("""^(?:[\w.$]+: )?HostHttp (\w+):""")

/** The kind of a host error, by its text (the host's exception arrives as a message, not as a type). */
fun errorKind(message: String): String {
  namedKind.find(message.lineSequence().first())?.let {
    return when (val name = it.groupValues[1]) {
      "tls" -> ErrorKinds.BAD_CERTIFICATE
      else -> name
    }
  }
  // The messages only: a stack frame (`okio.AsyncTimeout`) is not a timeout.
  val m = message.lineSequence().filterIndexed { i, line -> i == 0 || line.trimStart().startsWith("Caused by") }.joinToString("\n").lowercase()
  return when {
    // Not "ssl": a handshake also fails when the server goes away.
    "certificate" in m || "certpath" in m || "trust anchor" in m -> ErrorKinds.BAD_CERTIFICATE
    "timeout" in m || "timed out" in m -> ErrorKinds.TIMEOUT
    "connect" in m || "offline" in m || "unknownhost" in m || "unreachable" in m ||
      "end of stream" in m || "reset" in m || "closed" in m || "eof" in m -> ErrorKinds.OFFLINE
    "refused" in m -> "refused"
    else -> "other"
  }
}
