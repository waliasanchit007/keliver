package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The 0.5 line's split of a guest frame (C16): composition and encoding, when the guest says where
 * its composition ends. FrameWindowTest holds the rest of the line, unchanged. Times are given here;
 * nothing reads a clock.
 */
class FrameSplitTest {
  private val ms = 1_000_000L

  @Test fun aFramesLeadIsItsCompositionAndItsEncoding() {
    val frame = Composition(start = 10 * ms)
    frame.composed(at = 17 * ms)
    assertEquals(7 * ms, frame.compose)
    assertEquals(2 * ms, frame.encode(received = 19 * ms))

    val window = FrameWindow()
    window.frame(guestNanos = 10 * ms, changeLists = 1, composeNanos = frame.compose)
    window.changeList(leadNanos = 9 * ms, sinkNanos = 50_000L, count = 3, encodeNanos = frame.encode(19 * ms))
    assertEquals(
      "n=1 empty=0 lists=1 changes=3 guest=10000/10000/10000 lead=9000/9000/9000 sink=50/50/50 apply=- queue=- " +
        "compose=7000/7000/7000 encode=2000/2000/2000 open-compose=- open-encode=-",
      window.take(),
    )
  }

  /** A guest on a library from before 0.5.0 never calls composed(): the line it had before, to the letter. */
  @Test fun anOlderGuestsLineHasNoSplit() {
    val frame = Composition(start = 10 * ms)
    assertNull(frame.compose)
    assertNull(frame.encode(received = 19 * ms))

    val window = FrameWindow()
    window.frame(guestNanos = 10 * ms, changeLists = 1, composeNanos = frame.compose)
    window.changeList(leadNanos = 9 * ms, sinkNanos = 50_000L, count = 3, encodeNanos = frame.encode(19 * ms))
    assertEquals(
      "n=1 empty=0 lists=1 changes=3 guest=10000/10000/10000 lead=9000/9000/9000 sink=50/50/50 apply=- queue=-",
      window.take(),
    )
  }

  @Test fun aScreensFirstListIsKeptApartFromTheFrames() {
    val window = FrameWindow()
    window.changeList(leadNanos = null, sinkNanos = 50_000L, count = 120)
    window.opened(composeNanos = 80 * ms, encodeNanos = 12 * ms)
    window.frame(guestNanos = 2 * ms, changeLists = 0, composeNanos = 1 * ms)
    assertEquals(
      "n=1 empty=1 lists=1 changes=120 guest=2000/2000/2000 lead=- sink=50/50/50 apply=- queue=- " +
        "compose=1000/1000/1000 encode=- open-compose=80000/80000/80000 open-encode=12000/12000/12000",
      window.take(),
    )
  }

  @Test fun theNextWindowStartsWithoutTheSplit() {
    val window = FrameWindow()
    window.frame(guestNanos = 2 * ms, changeLists = 0, composeNanos = 1 * ms)
    window.take()
    window.frame(guestNanos = 2 * ms, changeLists = 0)
    assertEquals("n=1 empty=1 lists=0 changes=0 guest=2000/2000/2000 lead=- sink=- apply=- queue=-", window.take())
  }

  @Test fun onlyTheFirstComposedOfAFrameCounts() {
    val frame = Composition(start = 0L)
    frame.composed(at = 3 * ms)
    frame.composed(at = 5 * ms)
    assertEquals(3 * ms, frame.compose)
  }
}
