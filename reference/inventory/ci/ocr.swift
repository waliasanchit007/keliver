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
let request = VNRecognizeTextRequest()
request.recognitionLevel = .accurate
request.usesLanguageCorrection = false
do {
  try VNImageRequestHandler(cgImage: cg, options: [:]).perform([request])
} catch {
  // On a busy Mac, Vision's accelerated path sometimes refuses the work whatever the screenshot shows
  // (CRImageReaderError.e5rtError 13, run 52259842940): read it once more on the CPU.
  FileHandle.standardError.write("ocr: \(error); reading on the CPU\n".data(using: .utf8)!)
  for (stage, devices) in try request.supportedComputeStageDevices {
    if let cpu = devices.first(where: { if case .cpu = $0 { return true } else { return false } }) {
      request.setComputeDevice(cpu, for: stage)
    }
  }
  try VNImageRequestHandler(cgImage: cg, options: [:]).perform([request])
}
let sorted = (request.results ?? []).sorted { $0.boundingBox.minY > $1.boundingBox.minY }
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
