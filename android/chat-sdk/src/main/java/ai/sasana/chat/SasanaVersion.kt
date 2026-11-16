package ai.sasana.chat

/** Version constants. `SDK_VERSION` comes from the repo's `VERSION` file at build time. */
public object SasanaVersion {
    /** The SDK version, sent to the widget page as `sdkVersion`. */
    public const val SDK_VERSION: String = BuildConfig.SDK_VERSION

    /** The bridge protocol this SDK speaks (`v` in every bridge message, `protocol` in `__SASANA_SDK__`). */
    public const val BRIDGE_PROTOCOL: Int = 1
}
