import Capacitor
import Combine
import SwiftUI
import WebKit

public struct CapacitorView: UIViewControllerRepresentable {
    public func makeUIViewController(context: Context) -> CAPBridgeViewController {
        BridgeViewController()
    }

    public func updateUIViewController(_ vc: CAPBridgeViewController, context: Context) {}
}

/// Paints the WebView around and behind the page in the colour of the chosen theme, which `ThemeService` puts in
/// `<meta name="theme-color">`. `backgroundColor` of capacitor.config.ts only holds until the page says so.
final class BridgeViewController: CAPBridgeViewController {
    private var themeColor: AnyCancellable?

    override func webViewConfiguration(for instanceConfiguration: InstanceConfiguration) -> WKWebViewConfiguration {
        let configuration = super.webViewConfiguration(for: instanceConfiguration)
        configuration.preferences.allowFullFrameRate()
        return configuration
    }

    override func capacitorDidLoad() {
        guard let webView else { return }
        themeColor = webView.publisher(for: \.themeColor)
            .sink { [weak webView] color in
                guard let webView, let color else { return }
                webView.backgroundColor = color
                webView.scrollView.backgroundColor = color
            }
        // iOS 26 blurs and tints what lies under the status bar. The screens keep that strip free themselves.
        if #available(iOS 26.0, *) {
            webView.scrollView.topEdgeEffect.isHidden = true
            webView.scrollView.bottomEdgeEffect.isHidden = true
        }
    }
}

private extension WKPreferences {
    /// WebKit draws a page at about 60 frames a second, also on a 120 Hz screen, and has no public setting for it
    /// (WebKit bug 294338). This turns off the internal one, the "Prefer Page Rendering Updates near 60fps" of Safari's
    /// feature flags. Private API: fine for an app installed by hand, a risk in a review for the App Store. A WebKit
    /// without it keeps its 60 frames.
    func allowFullFrameRate() {
        let list = NSSelectorFromString("_features")
        let key = NSSelectorFromString("key")
        let set = NSSelectorFromString("_setEnabled:forFeature:")
        let type = WKPreferences.self as AnyObject
        guard type.responds(to: list), responds(to: set),
              let features = type.perform(list)?.takeUnretainedValue() as? [NSObject],
              let feature = features.first(where: {
                  $0.responds(to: key)
                      && $0.perform(key)?.takeUnretainedValue() as? String == "PreferPageRenderingUpdatesNear60FPSEnabled"
              })
        else {
            NSLog("CapyPad: this WebKit has no frame rate preference")
            return
        }
        typealias SetEnabled = @convention(c) (AnyObject, Selector, Bool, AnyObject) -> Void
        unsafeBitCast(method(for: set), to: SetEnabled.self)(self, set, false, feature)
    }
}
