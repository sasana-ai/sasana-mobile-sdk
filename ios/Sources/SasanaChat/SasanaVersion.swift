/// Version constants. `sdkVersion` must equal the repo's `VERSION` file (CI checks it).
public enum SasanaVersion {
    /// The SDK version, sent to the widget page as `sdkVersion`.
    public static let sdkVersion = "0.1.0-alpha"
    /// The bridge protocol this SDK speaks (`v` in every bridge message, `protocol` in `__SASANA_SDK__`).
    public static let bridgeProtocol = 1
}
