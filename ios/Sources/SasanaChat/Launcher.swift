import SwiftUI
import UIKit

/// State the launchers draw from. Updated by the SDK.
final class SasanaLauncherModel: ObservableObject {
    static let shared = SasanaLauncherModel()
    @Published var isVisible = false
    @Published var color: UIColor?
    @Published var imageURL: URL?
    @Published var unread = 0
}

/// A round chat button with the unread badge, in the agent's colour. It shows only for an enabled
/// agent whose plan includes the mobile SDK, and opens the chat on tap. Place it yourself, e.g.
/// `.overlay(alignment: .bottomTrailing) { SasanaLauncherButton().padding() }`.
public struct SasanaLauncherButton: View {
    @ObservedObject private var model = SasanaLauncherModel.shared
    private let size: CGFloat

    public init(size: CGFloat = 56) {
        self.size = size
    }

    public var body: some View {
        if model.isVisible {
            Button {
                Sasana.present()
            } label: {
                ZStack(alignment: .topTrailing) {
                    Circle()
                        .fill(Color(model.color ?? .systemBlue))
                        .frame(width: size, height: size)
                        .overlay(icon)
                        .shadow(color: .black.opacity(0.2), radius: 6, y: 3)
                    if model.unread > 0 {
                        Text(model.unread > 99 ? "99+" : "\(model.unread)")
                            .font(.caption2.bold())
                            .foregroundColor(.white)
                            .padding(.horizontal, 5)
                            .frame(minWidth: 20, minHeight: 20)
                            .background(Capsule().fill(Color.red))
                            .offset(x: 4, y: -4)
                    }
                }
            }
            .buttonStyle(.plain)
            .accessibilityLabel(model.unread > 0 ? "Chat, \(model.unread) unread" : "Chat")
        }
    }

    @ViewBuilder private var icon: some View {
        if let url = model.imageURL {
            AsyncImage(url: url) { image in
                image.resizable().scaledToFill()
            } placeholder: {
                defaultIcon
            }
            .frame(width: size, height: size)
            .clipShape(Circle())
        } else {
            defaultIcon
        }
    }

    private var defaultIcon: some View {
        Image(systemName: "bubble.left.and.bubble.right.fill")
            .font(.system(size: size * 0.4))
            .foregroundColor(.white)
    }
}

extension Sasana {
    /// The launcher for UIKit screens: a view hosting `SasanaLauncherButton`, 56×56 pt.
    /// Hidden while the agent cannot be shown.
    public static func makeLauncherView(size: CGFloat = 56) -> UIView {
        LauncherContainerView(size: size)
    }
}

/// Owns its hosting controller. The controller owns only the hosted view (a subview here, which
/// does not retain its superview), so there is no cycle and both go away with this view.
final class LauncherContainerView: UIView {
    private(set) var hosting: UIHostingController<SasanaLauncherButton>?

    init(size: CGFloat) {
        let hosting = UIHostingController(rootView: SasanaLauncherButton(size: size))
        self.hosting = hosting
        super.init(frame: CGRect(x: 0, y: 0, width: size + 8, height: size + 8))
        backgroundColor = .clear
        translatesAutoresizingMaskIntoConstraints = false
        let hosted = hosting.view!
        hosted.backgroundColor = .clear
        hosted.translatesAutoresizingMaskIntoConstraints = false
        addSubview(hosted)
        NSLayoutConstraint.activate([
            widthAnchor.constraint(equalToConstant: size + 8),
            heightAnchor.constraint(equalToConstant: size + 8),
            hosted.leadingAnchor.constraint(equalTo: leadingAnchor),
            hosted.trailingAnchor.constraint(equalTo: trailingAnchor),
            hosted.topAnchor.constraint(equalTo: topAnchor),
            hosted.bottomAnchor.constraint(equalTo: bottomAnchor),
        ])
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) is not supported") }
}

extension UIColor {
    /// `#RGB`, `#RRGGBB` or `#RRGGBBAA`.
    convenience init?(sasanaHex hex: String) {
        var s = hex.trimmingCharacters(in: .whitespacesAndNewlines)
        if s.hasPrefix("#") { s.removeFirst() }
        if s.count == 3 { s = s.map { "\($0)\($0)" }.joined() }
        guard s.count == 6 || s.count == 8, let value = UInt64(s, radix: 16) else { return nil }
        let r, g, b, a: CGFloat
        if s.count == 8 {
            r = CGFloat((value >> 24) & 0xFF) / 255; g = CGFloat((value >> 16) & 0xFF) / 255
            b = CGFloat((value >> 8) & 0xFF) / 255; a = CGFloat(value & 0xFF) / 255
        } else {
            r = CGFloat((value >> 16) & 0xFF) / 255; g = CGFloat((value >> 8) & 0xFF) / 255
            b = CGFloat(value & 0xFF) / 255; a = 1
        }
        self.init(red: r, green: g, blue: b, alpha: a)
    }
}
