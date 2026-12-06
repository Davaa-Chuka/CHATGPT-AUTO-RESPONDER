# ChatGPT Auto Responder (Android starter)

## Important limitation
This is a starter implementation, not a verified production APK. Android only permits a notification reply when the ChatGPT notification exposes a RemoteInput reply action. If it does not, this app sends no reply and alerts the user instead.

## Setup
1. Run the GitHub Actions workflow Build Android APK.
2. Download the ChatGPT-Auto-Responder-debug artifact.
3. Install the APK on your Android phone.
4. Enable notification access in Android settings.
5. Enter a distinctive phrase visible in notifications from the target chat. Keep AUTO off until testing is complete.
6. Enable AUTO and test with a harmless message first.

## Known limitations
- ChatGPT may not include the conversation title/keyword in Android notifications, so isolating one chat may not be possible.
- ChatGPT may not expose a notification reply action. If absent, this version cannot send 3 and will alert you instead.
- Keyword detection is phrase-based, not semantic AI classification.
