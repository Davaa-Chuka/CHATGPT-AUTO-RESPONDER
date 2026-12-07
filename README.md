# ChatGPT Auto Responder (Android)

## Purpose
Monitor registered ChatGPT conversations and, when enabled, automatically send the continuation command `3` after a completed assistant response.

## Chat profile manager
- Save multiple ChatGPT conversation profiles by name and URL.
- Add a continuation chat, update a profile URL, activate a profile, or archive an old profile without deleting it.
- The foreground service uses one authenticated WebView and checks non-archived, valid profiles sequentially (not simultaneously).
- Each profile has its own persisted message state so a response in one chat is not confused with another chat.

## Automatic reply rules
- AUTO is off by default and must be explicitly enabled by the user.
- A reply is considered only after the assistant message is complete; while the page indicates generation is still in progress, the service waits for a later pass.
- The exact registered conversation URL must match the page currently loaded.
- The app sends exactly `3` only when the composer is present, empty, and the send control is enabled. It never overwrites an unsent draft.
- After tapping Send, the app checks whether a user message containing exactly `3` appeared in the conversation. If that cannot be verified, it reports the uncertainty and does not send a duplicate.
- APK download links and explicit requests for manual phone/device testing, installation, or screenshots are skipped. AUTO does not bypass a required human action.
- If the page, login, composer, or send button cannot be verified, it does not send.

## Setup
1. Install the latest successful `ChatGPT-Auto-Responder-debug` APK from GitHub Actions.
2. Open the app and add the exact ChatGPT conversation URL for each chat you want monitored.
3. Tap **ChatGPT WebView нээх / нэвтрэх** and sign in to ChatGPT inside the app's WebView. This WebView session is separate from Chrome and the ChatGPT Android app.
4. Return to the app and start background monitoring.
5. Enable AUTO only after confirming the correct conversation is open and the service is reporting its status.
6. Allow notifications and set the app's battery use to unrestricted / allow background activity in Android settings where available.

## Reliability limits
- The app uses a foreground service and makes a best-effort restart after device reboot if monitoring was explicitly left enabled. Android/phone-vendor battery management, force stop, reboot restrictions, network loss, sign-in expiry, or ChatGPT website changes can still interrupt monitoring. Continuous 24/7 operation cannot be guaranteed.
- Multiple profiles are checked sequentially. With more profiles, each individual chat is revisited less frequently.
- This is browser UI automation through an authenticated WebView, not a supported ChatGPT API integration. ChatGPT may change its page structure; if the composer or message markers change, automatic sending fails closed and reports an error.
- Assistant text must remain identical across two separate polling visits before the app considers it complete.
- A successful unit test or APK build does not prove that a real ChatGPT conversation was read or that `3` was accepted. Real-device testing is required before relying on AUTO.
- The app does not store the user's ChatGPT password. The user signs in directly to ChatGPT inside the WebView.

## Development checks
The GitHub Actions workflow runs:
```sh
gradle testDebugUnitTest
gradle assembleDebug
```
The APK is uploaded as the `ChatGPT-Auto-Responder-debug` workflow artifact only if tests and build both pass.
