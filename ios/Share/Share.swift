import UIKit
import UniformTypeIdentifiers

final class Share: UIViewController {
  private let label = UILabel()
  private let button = UIButton(type: .system)
  private var link: URL?

  override func viewDidLoad() {
    super.viewDidLoad()
    view.backgroundColor = .systemBackground
    label.numberOfLines = 0
    label.textAlignment = .center
    label.text = "Looking for a MakerWorld or Thingiverse link…"
    button.setTitle("Continue in Pocket", for: .normal)
    button.isHidden = true
    button.addTarget(self, action: #selector(save), for: .touchUpInside)
    let close = UIButton(type: .system)
    close.setTitle("Close", for: .normal)
    close.addTarget(self, action: #selector(done), for: .touchUpInside)
    let stack = UIStackView(arrangedSubviews: [label, button, close])
    stack.axis = .vertical
    stack.spacing = 20
    stack.translatesAutoresizingMaskIntoConstraints = false
    view.addSubview(stack)
    NSLayoutConstraint.activate([
      stack.centerYAnchor.constraint(equalTo: view.centerYAnchor),
      stack.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 24),
      stack.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -24)
    ])
    let providers = (extensionContext?.inputItems as? [NSExtensionItem] ?? []).flatMap { $0.attachments ?? [] }
    Task {
      for provider in providers {
        for type in [UTType.url, .plainText] where provider.hasItemConformingToTypeIdentifier(type.identifier) {
          guard let value = try? await provider.loadItem(forTypeIdentifier: type.identifier),
            let detector = try? NSDataDetector(types: NSTextCheckingResult.CheckingType.link.rawValue)
          else { continue }
          let text = String(describing: value)
          for match in detector.matches(in: text, range: NSRange(text.startIndex..., in: text)) {
            guard let url = match.url, let host = url.host?.lowercased(),
              ["https", "http"].contains(url.scheme), url.user == nil, url.password == nil,
              ["makerworld.com", "thingiverse.com"].contains(where: { host == $0 || host.hasSuffix("." + $0) })
            else { continue }
            link = url
            label.text = "Import from " + host + "?\n" + String(url.path.prefix(120))
            button.isHidden = false
            return
          }
        }
      }
      label.text = "Share a model page from MakerWorld or Thingiverse."
    }
  }

  @objc private func save() {
    guard let link, let group = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: "group.com.owlmedia.printbench.pocket"),
      (try? Data(link.absoluteString.utf8).write(to: group.appending(path: "pending"), options: [.atomic, .completeFileProtection])) != nil
    else { label.text = "Couldn’t save the link for Pocket."; return }
    label.text = "Open Pocket within 15 minutes to choose a library and review the import."
    button.isHidden = true
  }

  @objc private func done() { extensionContext?.completeRequest(returningItems: nil) }
}
