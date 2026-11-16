# End-to-end check, 2026-11-13

Both example apps against a local stack on latest `dev` of sasana-be-core-ts
(incl. #412, `mobileSdkEnabled`) and fe-master-clone (incl. #424, widget SDK mode, production
build), with chat-ts `dev` and a `channel:mobile` grant on a local copy of the database.
Agent: a langchain agent so replies stream through Ably.

| | iOS (simulator, iOS 26.5) | Android (emulator, API 36.1, WebView 153) |
|---|---|---|
| Host app with the floating launcher | ![](ios-1-host-with-launcher.png) | ![](android-1-host-with-launcher.png) |
| Chat opened from the launcher | ![](ios-2-chat-from-launcher.png) | ![](android-2-chat-from-launcher.png) |
| Message sent, AI reply received | ![](ios-3-conversation.png) | ![](android-3-conversation.png) |
| Closed with the page's ✕, reopened with a plain "Open chat" button (`Sasana.present()`): same conversation | ![](ios-4-chat-from-button.png) | ![](android-4-chat-from-button.png) |

## Camera capture, 2026-11-16

Take photo, then send, on the Android emulator (API 36.1, `-camera-back virtualscene`), against the
same local stack. The capture reaches the page, `POST /v2/upload` succeeds, and the photo appears in
the conversation. Checked on disk: the file is still in `cache/sasana-chat` while the message is
being composed, the next capture sweeps the previous one, and `reset()` leaves the directory empty.

![](android-5-camera-capture-sent.png)

The "Dev Mode" ribbon comes from the local fe env (`NEXT_PUBLIC_ABLY_DEV_MODE=true`), not the SDK.
