# Sasana Chat SDK for iOS and Android

Add Sasana AI chat to a mobile app in three lines.

**Documentation:** https://sasana-ai-tech-full-api-document.gitbook.io/sasana-ai-full-api-documentation/mobile-sdk

Everything about installing and using the SDK lives in the documentation above. This README only
describes the repository.

## Repository layout

| Path | Contents |
|---|---|
| `Package.swift`, `ios/` | iOS SDK, Swift Package `SasanaChat` (iOS 15+), its tests and example app |
| `android/` | Android SDK `ai.sasana:chat-sdk` (API 24+), its tests and example app |
| `react-native/`, `flutter/` | Phase 2, empty for now |
| `fixtures/` | A local page that speaks the bridge, for manual SDK testing |
| `VERSION`, `RELEASES.md` | The one version number for both SDKs, and the bridge protocol of each release |
