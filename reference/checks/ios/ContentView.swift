import SwiftUI
import KeliverHost

/**
 The check app's own root, laid over the scaffolded host by build.sh: the Keliver checks, and a native list
 to compare the edge swipe with. Each is a full-screen cover, so no native swipe competes with the guest's.
 */
struct ContentView: View {
    private enum Shown: String, Identifiable {
        case checks, nativeList
        var id: String { rawValue }
    }

    @State private var shown: Shown?

    var body: some View {
        VStack(spacing: 32) {
            Button("Checks") { shown = .checks }
            Button("Native list") { shown = .nativeList }
        }
        .font(.title)
        .fullScreenCover(item: $shown) { which in
            switch which {
            case .checks: ComposeView(close: { shown = nil }).ignoresSafeArea()
            case .nativeList: NativeList(close: { shown = nil })
            }
        }
    }
}

struct ComposeView: UIViewControllerRepresentable {
    let close: () -> Void

    func makeUIViewController(context: Context) -> UIViewController {
        // The guest pads its own screens (safeDrawingPadding). A route, so that the guest gets its screen's close
        // (without one the host calls launch(), which has none).
        Keliver.shared.viewController(
            safeArea: false,
            onUnavailable: nil,
            route: KeliverRoute.companion.from(uri: "checks://app", allowedQueryKeys: [], allowedSchemes: ["checks"], allowedHosts: []),
            onClose: close)
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

/** The native twin of the List screen: push a row, swipe back from the edge. */
struct NativeList: View {
    let close: () -> Void

    var body: some View {
        NavigationStack {
            List(0..<100, id: \.self) { n in
                NavigationLink("Item \(n)", value: n)
            }
            .navigationDestination(for: Int.self) { n in
                Text("The details of item \(n)")
            }
            .navigationTitle("Native list")
            .toolbar {
                Button("Done", action: close)
            }
        }
    }
}
