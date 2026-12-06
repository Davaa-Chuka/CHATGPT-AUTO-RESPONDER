# ChatGPT Auto Responder (Android)

## Chat Profile Manager
- Saves multiple chat profiles with a display name and ChatGPT conversation URL.
- Add a continuation chat, update a profile URL, activate one profile, and archive old profiles without deleting them.
- The active profile name is the only identity used by the notification listener.
- URLs are saved for profile organization. Android ChatGPT notifications do not reliably expose conversation URLs or IDs, so a saved URL cannot prove which conversation generated a notification.

## Safety
- AUTO is off by default.
- Sends exactly `3` only if the active profile name appears in notification identity metadata (title, subtitle, or conversation title).
- Never identifies a chat from the message body.
- If chat identity is missing or uncertain, it does nothing.
- APK build/install/device-test requests trigger an alert and never send `3`.
- Uses notification RemoteInput only when ChatGPT provides a reply action; otherwise it alerts.

## Setup
1. Download the latest successful `ChatGPT-Auto-Responder-debug` artifact from GitHub Actions and install it.
2. Grant notification permission and enable Notification Access.
3. Add a chat profile with its recognizable title and copied ChatGPT conversation URL.
4. Select it and tap **Сонгосон профайлыг идэвхжүүлэх**.
5. Keep AUTO off until notification identity and reply behavior are verified on the phone.
6. Allow background operation in Android battery settings if available. Do not Force stop the app.

A successful APK build does not prove notification replies work. The Android app may omit chat identity metadata or a RemoteInput action; the app intentionally fails closed.


## APK download skip rule (new)
- `MessageReplyPolicy.shouldSendAutomaticThree(messageBody)` is the message-body rule for the intended conversation reader.
- If the actual message contains a direct `.apk` download URL, an APK download path, or a URL explicitly described as an APK download, the policy returns `false`: do not send `3`.
- For an ordinary non-empty message without an APK download link, the policy returns `true`.
- This is only the content decision rule. It does not itself read a ChatGPT conversation or send a reply.
- The existing notification-listener implementation is not the required background conversation reader/sender and must not be represented as satisfying that requirement. The policy must be called by the eventual registered-conversation message reader before any reply is sent.
