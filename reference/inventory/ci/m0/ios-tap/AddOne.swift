import XCTest

/// Add 1, TAP_COUNT times, on Espresso beans in the inventory reference app's iOS host, each
/// tap observed ("On hand: N+1", …), as drive.py does on Android:
///   - ios.sh's P3: three taps from TAP_FROM=12 (13, 14, 15), the presenter running from the
///     signed bundle;
///   - ios-timing.sh's T3 (M4): two taps, from whatever it has on hand, so the guest
///     recomposes the open screen in a frame.
/// The host is already running, launched by the script with its console captured: this
/// attaches to it (activate) and never launches it, which would start a process without that
/// console. It finds the widgets through Compose's accessibility tree, which XCTest asks for.
/// xcodebuild passes TEST_RUNNER_TAP_BUNDLE_ID (the host), TEST_RUNNER_TAP_COUNT (default 2)
/// and TEST_RUNNER_TAP_FROM (optional) through without their prefix (tap.sh).
final class AddOne: XCTestCase {
  override func setUp() {
    continueAfterFailure = false
  }

  func testAddOne() throws {
    let env = ProcessInfo.processInfo.environment
    let bundleId = try XCTUnwrap(env["TAP_BUNDLE_ID"], "no TAP_BUNDLE_ID")
    let count = try XCTUnwrap(Int(env["TAP_COUNT"] ?? "2"), "TAP_COUNT is not a number")
    XCTAssertGreaterThan(count, 0, "TAP_COUNT must be at least 1")
    var from: Int?
    if let text = env["TAP_FROM"], !text.isEmpty {
      from = try XCTUnwrap(Int(text), "TAP_FROM is not a number")
    }
    let app = XCUIApplication(bundleIdentifier: bundleId)
    app.activate()
    let any = app.descendants(matching: .any)
    func labelled(_ format: String, _ value: String) -> XCUIElement {
      any.matching(NSPredicate(format: format, value)).firstMatch
    }
    // "On hand: N" as an element's whole label (StyledText).
    func onHand() -> Int? {
      any.matching(NSPredicate(format: "label BEGINSWITH 'On hand: '")).allElementsBoundByIndex
        .lazy.compactMap { Int($0.label.dropFirst("On hand: ".count)) }.first
    }

    // On iOS a ListItem's row is labelled with its trailing icon's description
    // ("KeyboardArrowRight", which wins over its texts), so the row is found by its headline,
    // a text Compose keeps in the tree inside the row. Should XCTest not report that text,
    // the first row is Espresso beans (the seed order, no search): tap its arrow. Either way
    // the item screen must then show the name.
    let name = "Espresso beans, dark roast 1kg"
    let headline = labelled("label == %@", name)
    // T3 (the Benchmark build) once missed this first tap ("F1: no item opened") where the Debug
    // build did not: the row was in the tree but the list was still laying out / settling, so
    // the tap landed on nothing. A wait for the row's existence is not a wait for it to be
    // tappable, so wait (bounded, 30 s; no retry of the tap) for it to be hittable. The code
    // cannot show the exact cause; this is the bounded wait for the list's first item, and the
    // PR that added it says so.
    // Missed again on 2026-12-24 although the row was hittable, so it must also stand still: the
    // same frame for a second.
    func waitHittable(_ e: XCUIElement, timeout: TimeInterval) -> Bool {
      let deadline = Date().addingTimeInterval(timeout)
      var frame = CGRect.null
      var since = Date()
      while Date() < deadline {
        if e.exists && e.isHittable {
          let now = e.frame
          if now != frame { frame = now; since = Date() }
          if Date().timeIntervalSince(since) >= 1 { return true }
        } else {
          frame = .null
        }
        Thread.sleep(forTimeInterval: 0.25)
      }
      return e.exists && e.isHittable
    }
    if headline.waitForExistence(timeout: 60) {
      if !waitHittable(headline, timeout: 30) {
        print("AddOne: the headline row never became hittable in 30 s; tapping it anyway")
      }
      headline.tap()
    } else {
      let arrow = labelled("label == %@", "KeyboardArrowRight")
      _ = arrow.waitForExistence(timeout: 30)
      XCTAssertTrue(arrow.exists, "F0: no Espresso beans row on screen:\n\(app.debugDescription)")
      if !waitHittable(arrow, timeout: 30) {
        print("AddOne: the first row's arrow never became hittable in 30 s; tapping it anyway")
      }
      print("AddOne: no headline text in the tree; tapping the first row's arrow")
      arrow.tap()
    }
    let add = labelled("label == %@", "Add 1")
    // The first tap follows the switch from the test runner to the host by about two seconds. On a slow runner it was lost
    // twice on 2026-12-25 (the list on screen and whole, the host idle, no frame of the guest after it): most likely the
    // system still had the switch's animation. So this one tap, which only opens a screen, may be made once more, and tap.sh
    // says so. "Add 1" is never repeated: a tap the app loses there is a failure.
    if !add.waitForExistence(timeout: 10) && headline.exists && waitHittable(headline, timeout: 10) {
      print("AddOne: RETRY the first tap opened nothing within 10 s; tapping the row once more")
      headline.tap()
    }
    XCTAssertTrue(add.waitForExistence(timeout: 30), "F1: no item opened:\n\(app.debugDescription)")
    XCTAssertTrue(labelled("label == %@", name).exists, "F1: the open item is not Espresso beans:\n\(app.debugDescription)")
    let n = try XCTUnwrap(onHand(), "F1: no 'On hand: N' on the item:\n\(app.debugDescription)")
    if let from {
      XCTAssertEqual(n, from, "F1: Espresso beans opens with On hand: \(n), not \(from)")
    }
    print("AddOne: F1 Espresso beans opens with On hand: \(n)")
    for i in 1...count {
      add.tap()
      XCTAssertTrue(labelled("label == %@", "On hand: \(n + i)").waitForExistence(timeout: 30),
                    "F\(i + 1): Add 1 did not show On hand: \(n + i):\n\(app.debugDescription)")
      print("AddOne: F\(i + 1) Add 1 -> On hand: \(n + i)")
    }
    // The host ends a frame window 1 s after its first sample: let it, in case the test's end
    // touches the app.
    Thread.sleep(forTimeInterval: 3)
  }
}

/// The strings the app shows, read from the accessibility tree (MS4-32 slice 2: the legacy-to-Compose
/// comparison's iOS reading, compare/compare_legs.py; OCR read a chevron as text where the two layouts
/// differ). Attaches to the running host like AddOne, snapshots its tree until two snapshots 1 s apart agree
/// (5 tries) and prints every element that has a label (or a string value; label then value when both
/// differ), a non-empty frame, and overlaps the screen, in tree
/// order (the app's own tree: the simulator's status bar belongs to SpringBoard and is not in it), one
/// line each:  IOSDUMP <TAB> minX <TAB> minY <TAB> maxX <TAB> maxY <TAB> type <TAB> label
/// (tabs and newlines inside a label are written as the two characters \t and \n). tap.sh's tap_dump
/// keeps those lines; compare_legs.py orders them by rows and splits merged labels.
/// xcodebuild passes TEST_RUNNER_TAP_BUNDLE_ID through without its prefix.
final class DumpStrings: XCTestCase {
  override func setUp() {
    continueAfterFailure = false
  }

  func testDumpStrings() throws {
    let bundleId = try XCTUnwrap(ProcessInfo.processInfo.environment["TAP_BUNDLE_ID"], "no TAP_BUNDLE_ID")
    let app = XCUIApplication(bundleIdentifier: bundleId)
    app.activate()
    XCTAssertTrue(app.wait(for: .runningForeground, timeout: 30), "the host is not in the foreground")
    // Wait for something labelled inside the app, so an empty first frame is not the answer.
    let anyLabel = app.descendants(matching: .any).matching(NSPredicate(format: "label != ''")).firstMatch
    XCTAssertTrue(anyLabel.waitForExistence(timeout: 60), "D0: nothing labelled in the tree:\n\(app.debugDescription)")
    func clean(_ s: String) -> String {
      s.replacingOccurrences(of: "\t", with: "\\t").replacingOccurrences(of: "\n", with: "\\n")
    }
    func typeName(_ t: XCUIElement.ElementType) -> String {
      switch t {
      case .staticText: return "staticText"
      case .image: return "image"
      case .icon: return "icon"
      case .button: return "button"
      case .textField: return "textField"
      case .textView: return "textView"
      case .cell: return "cell"
      case .other: return "other"
      default: return "type\(t.rawValue)"
      }
    }
    // One reading of the tree: the IOSDUMP lines and the screen's size. An element with a label AND a
    // different, non-empty string value (a text field's text) gives both, the value after the label,
    // as Android's `text` holds what a field shows. Frames must overlap the screen by an area (a frame
    // that only touches its edge is not on it, as on Android).
    func read() throws -> (lines: [String], screen: CGRect) {
      let root = try app.snapshot()
      let screen = root.frame
      var lines: [String] = []
      func walk(_ e: XCUIElementSnapshot) {
        let value = (e.value as? String) ?? ""
        let text = e.label.isEmpty ? value : (value.isEmpty || value == e.label ? e.label : e.label + "\n" + value)
        let f = e.frame
        let shown = f.intersection(screen)
        if !text.isEmpty, f.width > 0, f.height > 0, !shown.isNull, shown.width > 0, shown.height > 0,
           e.elementType != .application, e.elementType != .window {
          lines.append("IOSDUMP\t\(f.minX)\t\(f.minY)\t\(f.maxX)\t\(f.maxY)\t\(typeName(e.elementType))\t\(clean(text))")
        }
        for c in e.children { walk(c) }
      }
      walk(root)
      return (lines, screen)
    }
    // Settle: two readings about 1 s apart must give the same lines; up to 5 tries, then the last is
    // dumped and said not to have settled.
    var current = try read()
    var settled = false
    for _ in 1...5 {
      Thread.sleep(forTimeInterval: 1)
      let next = try read()
      let same = next.lines == current.lines
      current = next
      if same { settled = true; break }
    }
    if !settled { print("DumpStrings: the tree never settled in 5 tries; dumping the last reading") }
    for line in current.lines { print(line) }
    print("DumpStrings: \(current.lines.count) strings, screen \(current.screen.width)x\(current.screen.height), settled \(settled)")
    XCTAssertGreaterThan(current.lines.count, 0, "D1: no strings in the tree:\n\(app.debugDescription)")
  }
}

/// The guest's back swipe (ios.sh's P3b, local-maven only: the libraries on Maven Central have none yet). With the item screen open,
/// as AddOne leaves it (15 on hand): a swipe that starts AND ends on the "Receive 10" button, which begins at the leading edge, goes
/// back to the list and does not press the button (Compose presses one when the finger lifts inside it, however far it slid: the
/// stock would read 25); a second swipe, with nothing to go back to, changes nothing. That one runs along the title, where nothing
/// can be pressed: without a guest back the content keeps its touches, so a list row under it would open. Attaches to the running
/// host like AddOne.
final class BackSwipe: XCTestCase {
  override func setUp() {
    continueAfterFailure = false
  }

  func testBackSwipe() throws {
    let bundleId = try XCTUnwrap(ProcessInfo.processInfo.environment["TAP_BUNDLE_ID"], "no TAP_BUNDLE_ID")
    let app = XCUIApplication(bundleIdentifier: bundleId)
    app.activate()
    func labelled(_ label: String) -> XCUIElement {
      app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", label)).firstMatch
    }
    let origin = app.coordinate(withNormalizedOffset: .zero)
    func swipe(from startX: CGFloat, to endX: CGFloat, y: CGFloat) {
      let start = origin.withOffset(CGVector(dx: startX, dy: y))
      start.press(forDuration: 0.05, thenDragTo: origin.withOffset(CGVector(dx: endX, dy: y)))
    }
    let add = labelled("Add 1")
    let row = labelled("Espresso beans, dark roast 1kg")
    XCTAssertTrue(add.waitForExistence(timeout: 30), "B0: no item screen is open:\n\(app.debugDescription)")
    let receive = labelled("Receive 10")
    XCTAssertTrue(receive.exists, "B0: no Receive 10 button on the item:\n\(app.debugDescription)")
    // Both ends inside the button, or the check that it was not pressed says nothing; 60 pt is a back however slow the drag.
    let button = receive.frame
    let fromX = max(button.minX, 0) + 3
    let toX = button.maxX - 6
    XCTAssertLessThan(fromX, 12, "B0: Receive 10 does not begin at the screen's edge: \(button)")
    XCTAssertGreaterThan(toX - fromX, 70, "B0: Receive 10 is too narrow to swipe along: \(button)")

    swipe(from: fromX, to: toX, y: button.midY)
    let giveUp = Date().addingTimeInterval(15)
    while Date() < giveUp && add.exists { Thread.sleep(forTimeInterval: 0.25) }
    XCTAssertFalse(add.exists, "B1: the item screen is still open after the swipe:\n\(app.debugDescription)")
    XCTAssertTrue(row.waitForExistence(timeout: 15), "B1: no list after the swipe:\n\(app.debugDescription)")
    let stock = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "BEAN-001 · 15 on hand")).firstMatch
    XCTAssertTrue(stock.waitForExistence(timeout: 5),
                  "B1: the list does not read 'BEAN-001 · 15 on hand' (25: the swipe pressed Receive 10):\n\(app.debugDescription)")
    print("BackSwipe: B1 a swipe from the edge along Receive 10 (\(Int(fromX)) to \(Int(toX))): the list, still 15 on hand")

    let title = labelled("Inventory")
    XCTAssertTrue(title.exists, "B2: no title on the list:\n\(app.debugDescription)")
    swipe(from: 1, to: app.frame.width * 0.7, y: title.frame.midY)
    Thread.sleep(forTimeInterval: 3)
    XCTAssertEqual(app.state, .runningForeground, "B2: the host is gone after a swipe on the list")
    XCTAssertTrue(row.exists, "B2: the list is gone after a swipe with nothing to go back to:\n\(app.debugDescription)")
    print("BackSwipe: B2 a second swipe: still the list")
  }
}

/// NF5 B2 S10 (ci/nf5/ios-kind.sh): browse two items in a host whose bundle prepares the item screen as a kind, and print what
/// each step showed, one line each, which ci/nf5/browse_log.py reads. Text only, no wall time: the list (with the guest's
/// "Prepared item screen: parked N, disposed N, leaked N" line) -> Espresso beans (its own data) -> Add 1 -> back (parked 1) ->
/// Oat milk (its own data, none of Espresso's) -> back (parked 2). Attaches to the running host like AddOne.
final class BrowseItems: XCTestCase {
  override func setUp() {
    continueAfterFailure = false
  }

  func testBrowseItems() throws {
    let bundleId = try XCTUnwrap(ProcessInfo.processInfo.environment["TAP_BUNDLE_ID"], "no TAP_BUNDLE_ID")
    let app = XCUIApplication(bundleIdentifier: bundleId)
    app.activate()
    let any = app.descendants(matching: .any)
    func labelled(_ format: String, _ value: String) -> XCUIElement {
      any.matching(NSPredicate(format: format, value)).firstMatch
    }
    func shows(_ label: String, timeout: TimeInterval = 30) -> Bool {
      labelled("label == %@", label).waitForExistence(timeout: timeout)
    }
    func countsLine() -> String {
      labelled("label BEGINSWITH %@", "Prepared item screen: ").label
    }
    func tapRow(_ headline: String) {
      let row = labelled("label == %@", headline)
      XCTAssertTrue(row.waitForExistence(timeout: 60), "K: no row '\(headline)':\n\(app.debugDescription)")
      let deadline = Date().addingTimeInterval(30)
      while Date() < deadline && !(row.exists && row.isHittable) { Thread.sleep(forTimeInterval: 0.25) }
      row.tap()
    }
    func backToList() {
      labelled("label == %@", "Back to inventory").tap()
    }
    let espresso = "Espresso beans, dark roast 1kg"
    let milk = "Oat milk 1L"

    XCTAssertTrue(labelled("label BEGINSWITH %@", "Prepared item screen: ").waitForExistence(timeout: 90),
                  "K0: no prepared-kind line on the list:\n\(app.debugDescription)")
    XCTAssertTrue(shows(espresso, timeout: 60), "K0: no Espresso beans row")
    print("BrowseItems: K0 \(countsLine())")
    // The kind's preparation (one call per frame) is done well before a person could tap; this is a pause, not a measure.
    Thread.sleep(forTimeInterval: 3)

    tapRow(espresso)
    XCTAssertTrue(shows("On hand: 12"), "K1: Espresso beans did not open with On hand: 12:\n\(app.debugDescription)")
    XCTAssertTrue(shows("BEAN-001 · Aisle 1", timeout: 5), "K1: not Espresso beans' details")
    XCTAssertTrue(shows("No adjustments yet", timeout: 5), "K1: not a fresh history")
    print("BrowseItems: K1 opened \(espresso): On hand: 12, BEAN-001 · Aisle 1, No adjustments yet")

    labelled("label == %@", "Add 1").tap()
    XCTAssertTrue(shows("On hand: 13"), "K2: Add 1 did not show On hand: 13")
    print("BrowseItems: K2 Add 1: On hand: 13")

    backToList()
    XCTAssertTrue(shows("Prepared item screen: parked 1, disposed 0, leaked 0"),
                  "K3: after back the list does not read parked 1:\n\(app.debugDescription)")
    print("BrowseItems: K3 back: \(countsLine())")

    tapRow(milk)
    XCTAssertTrue(shows("On hand: 24"), "K4: Oat milk did not open with On hand: 24:\n\(app.debugDescription)")
    XCTAssertTrue(shows("MILK-010 · Cold room", timeout: 5), "K4: not Oat milk's details")
    XCTAssertTrue(shows("No adjustments yet", timeout: 5), "K4: the first visit's history is still shown")
    XCTAssertFalse(labelled("label == %@", "BEAN-001 · Aisle 1").exists, "K4: Espresso beans' details are still on screen")
    XCTAssertFalse(labelled("label == %@", "On hand: 13").exists, "K4: Espresso beans' quantity is still on screen")
    print("BrowseItems: K4 opened \(milk): On hand: 24, MILK-010 · Cold room, No adjustments yet; nothing of Espresso beans")

    backToList()
    XCTAssertTrue(shows("Prepared item screen: parked 2, disposed 0, leaked 0"),
                  "K5: after back the list does not read parked 2:\n\(app.debugDescription)")
    print("BrowseItems: K5 back: \(countsLine())")

    // NF5 B4f: the rows are MARKED `revealsPrepared(ItemKind)` in the nf5_kind bundle, so the taps above were reveals. K6: a back as
    // soon as the app's own button can be hit after a tap, then the row again. What this cannot see: whether the back came while
    // the shell was up (XCUITest taps the app's button only once the bound screen is live; the shell has no button of its own,
    // and VoiceOver's escape gesture cannot be sent from here), so the step asserts the END state: the list, none of the item's
    // data, then the item again with its own data.
    tapRow(espresso)
    let giveUp = Date().addingTimeInterval(15)
    while Date() < giveUp {
      let back = labelled("label == %@", "Back to inventory")
      if back.exists && back.isHittable { back.tap(); break }
      Thread.sleep(forTimeInterval: 0.02)
    }
    XCTAssertTrue(shows(espresso, timeout: 30), "K6: no list after a back right after the tap:\n\(app.debugDescription)")
    XCTAssertFalse(labelled("label == %@", "BEAN-001 · Aisle 1").exists, "K6: the item's details are still on screen after the back")
    tapRow(espresso)
    XCTAssertTrue(shows("On hand: 13"), "K6: the item did not open again with On hand: 13:\n\(app.debugDescription)")
    XCTAssertTrue(shows("BEAN-001 · Aisle 1", timeout: 5), "K6: not Espresso beans' details")
    print("BrowseItems: K6 back right after the tap: the list, none of the item's data; the row again: On hand: 13, BEAN-001 · Aisle 1")
    backToList()
    XCTAssertTrue(shows(espresso, timeout: 30), "K6: no list after the second back")
    Thread.sleep(forTimeInterval: 1)
  }
}
