# Releases

One version number for both SDKs. A version tag `v<VERSION>` releases the Swift package
`SasanaChat` (the tag itself) and `ai.sasana:chat-sdk` on Maven Central.

The widget page must stay compatible with every bridge protocol version ever shipped
(spec section 2), so each release records the protocol it speaks.

| Version | Bridge protocol | Notes |
|---|---|---|
| 0.1.0-alpha | 1 | First alpha |
| 1.0.0 | 1 | First public release (phase 1: iOS and Android, anonymous chat) |
