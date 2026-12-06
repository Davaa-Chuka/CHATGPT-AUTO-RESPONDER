# ChatGPT Auto Responder (Android)

## What it does
- Listens for ChatGPT Android notifications through Android's Notification Listener service.
- AUTO is off by default.
- Sends the exact reply `3` only when a configured target phrase appears in notification chat identity metadata (title, subtitle, or conversation title).
- Does not match the message body to identify the chat. This is intentionally fail-closed: if Android does not expose the conversation name, the app will not reply.
- If an APK build, install, or hands-on phone test is requested, it alerts the user and does not send `3`.
- Can continue listening after the app window is closed, provided notification access remains enabled and Android/OEM battery management does not stop the service.

## Setup
1. Run the GitHub Actions workflow **Build Android APK**.
2. Download the `ChatGPT-Auto-Responder-debug` artifact and install the APK.
3. Grant notification permission and enable Notification Access.
4. Enter the exact target chat name as it appears in notification metadata.
5. Keep AUTO off for initial checks. Enable it only after confirming the notification identifies the correct chat and provides a reply action.
6. For background reliability, open the battery optimization settings and allow the app to run without battery restrictions if your phone offers that option.

## Important limitations
- Android notification metadata may not contain the ChatGPT conversation title. If it does not, this strict version will not send a reply. This is safer than replying in the wrong chat.
- ChatGPT may not expose a notification RemoteInput reply action. If absent, the app cannot reply from the notification.
- Closing the app window is different from using Android **Force stop**. Force stop prevents background components from running until the app is opened again.
- Real notification behavior must be verified on the target phone. A successful APK build does not prove notification reply works.
