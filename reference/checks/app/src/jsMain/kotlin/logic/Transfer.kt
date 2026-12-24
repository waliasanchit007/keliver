package checks.logic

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

/** A small request, to see the kind of error: stop the server, or serve a bad certificate, and tap. */
suspend fun helloCheck(web: Web, path: String): TransferResult = attempt(path) {
  val response = web.send("GET", path)
  TransferResult(Verdict.PASS, "$path: status ${response.status}, ${response.body.take(40)}")
}

private suspend fun attempt(what: String, block: suspend () -> TransferResult): TransferResult = try {
  block()
} catch (e: CancellationException) {
  throw e
} catch (e: Throwable) {
  val message = e.message.orEmpty()
  TransferResult(Verdict.FAIL, "$what: error kind \"${errorKind(message)}\": ${message.lineSequence().first().take(160)}")
}

/** The kind of a host error, by its text (the host's exception arrives as a message, not as a type). */
fun errorKind(message: String): String {
  val m = message.lowercase()
  return when {
    "ssl" in m || "certificate" in m || "certpath" in m || "trust anchor" in m -> "bad certificate"
    "timeout" in m || "timed out" in m -> "timeout"
    "connect" in m || "offline" in m || "unknownhost" in m || "unreachable" in m ||
      "end of stream" in m || "reset" in m || "closed" in m || "eof" in m -> "offline"
    "refused" in m -> "refused"
    else -> "other"
  }
}
