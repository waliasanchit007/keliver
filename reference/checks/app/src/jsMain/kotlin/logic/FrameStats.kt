package checks.logic

/**
 * The guest's frame gaps, from `withFrameNanos`'s times: the longest gap, and the frames that never came. This is what the
 * GUEST saw (its own work holds its frames back), not what the screen showed: on-screen dropped frames need the phone's tools
 * (`dumpsys gfxinfo`, Instruments).
 */
class FrameStats {
  private var last = -1L
  private val first = mutableListOf<Long>()
  private var nominal = 0L

  var frames = 0
    private set
  var longestMillis = 0L
    private set
  var dropped = 0
    private set

  fun frame(nanos: Long) {
    val previous = last
    last = nanos
    if (previous < 0 || nanos <= previous) return
    val interval = nanos - previous
    frames++
    longestMillis = maxOf(longestMillis, interval / 1_000_000)
    if (nominal == 0L) {
      // The display's frame length, unknown until some intervals are in: their median, within 7 to 34 ms (144 to 30 Hz).
      first += interval
      if (first.size < CALIBRATION) return
      nominal = first.sorted()[CALIBRATION / 2].coerceIn(7_000_000L, 34_000_000L)
      first.forEach(::count)
      first.clear()
    } else {
      count(interval)
    }
  }

  private fun count(interval: Long) {
    dropped += (((interval + nominal / 2) / nominal) - 1).coerceAtLeast(0L).toInt()
  }

  /** Starts counting again; the frame length stays. */
  fun reset() {
    last = -1L
    frames = 0
    longestMillis = 0L
    dropped = 0
  }

  fun line(): String = "Guest frames: longest gap $longestMillis ms, dropped $dropped"

  private companion object {
    const val CALIBRATION = 20
  }
}
