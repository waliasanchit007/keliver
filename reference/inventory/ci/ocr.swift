// ocr.swift <png> [<boxes.tsv>]: prints the text macOS Vision recognizes in a screenshot,
// one line per observation, top to bottom. Evidence of what a screen SHOWS,
// for a platform with no view-hierarchy dump (the iOS simulator).
// With a second argument it also writes each observation's box there, one per line:
//   minX <TAB> minY <TAB> maxX <TAB> maxY <TAB> text
// in Vision's normalised coordinates (0..1, the origin at the BOTTOM left), for the
// legacy-to-Compose comparison (compare/compare_legs.py), which reads by rows and drops the status bar.
import Foundation
import Vision
import AppKit

guard CommandLine.arguments.count == 2 || CommandLine.arguments.count == 3,
      let image = NSImage(contentsOfFile: CommandLine.arguments[1]),
      let cg = image.cgImage(forProposedRect: nil, context: nil, hints: nil) else {
  FileHandle.standardError.write("usage: ocr.swift <png> [<boxes.tsv>]\n".data(using: .utf8)!); exit(2)
}
func read(fast: Bool, onCPU: Bool) throws -> [VNRecognizedTextObservation] {
  let request = VNRecognizeTextRequest()
  request.recognitionLevel = fast ? .fast : .accurate
  request.usesLanguageCorrection = false
  if onCPU {
    for (stage, devices) in try request.supportedComputeStageDevices {
      if let cpu = devices.first(where: { if case .cpu = $0 { return true } else { return false } }) {
        request.setComputeDevice(cpu, for: stage)
      }
    }
  }
  try VNImageRequestHandler(cgImage: cg, options: [:]).perform([request])
  return request.results ?? []
}
func note(_ text: String) { FileHandle.standardError.write("ocr: \(text)\n".data(using: .utf8)!) }
// Vision can refuse the work whatever the screenshot shows (CRImageReaderError.e5rtError 13, run 52259842940), and then on
// the CPU too (run 52450278720). Measured: its compiled model is a purgeable file, and with the disk nearly full (12-15 GB
// free of 460) macOS deletes it before it is opened. `.fast` is an older reader that finds fewer lines: the last resort.
var found: [VNRecognizedTextObservation]
do {
  found = try read(fast: false, onCPU: false)
} catch {
  note("\(error); reading on the CPU")
  do {
    found = try read(fast: false, onCPU: true)
  } catch {
    note("\(error); reading with the fast recognizer")
    found = try read(fast: true, onCPU: false)
  }
}
let sorted = found.sorted { $0.boundingBox.minY > $1.boundingBox.minY }
let lines = sorted.compactMap { $0.topCandidates(1).first?.string }
print(lines.joined(separator: "\n"))
if CommandLine.arguments.count == 3 {
  let rows = sorted.compactMap { o -> String? in
    guard let s = o.topCandidates(1).first?.string else { return nil }
    let b = o.boundingBox
    let text = s.replacingOccurrences(of: "\t", with: " ").replacingOccurrences(of: "\n", with: " ")
    return "\(b.minX)\t\(b.minY)\t\(b.maxX)\t\(b.maxY)\t\(text)"
  }
  try rows.joined(separator: "\n").write(toFile: CommandLine.arguments[2], atomically: true, encoding: .utf8)
}
