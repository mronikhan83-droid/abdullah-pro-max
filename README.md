# ReplyPilot AI

A Kotlin + Jetpack Compose notification-listener auto-reply application for WhatsApp, WhatsApp Business, Facebook Messenger, Telegram and TikTok.

## Build without Android Studio

Requirements: JDK 17, Android SDK platform 34, Android build-tools 34.0.0, `curl` (or `wget`) and `unzip`.

```bash
./gradlew assembleDebug
```

The `gradlew` launcher bootstraps the pinned Gradle 8.9 distribution directly. It intentionally does not require `gradle-wrapper.jar`. The resulting APK is `app/build/outputs/apk/debug/app-debug.apk`.

Push to GitHub to run `.github/workflows/build-apk.yml`, or trigger it from Actions > Build debug APK > Run workflow. Download the `replypilot-debug-apk` artifact from the workflow run.

## Setup

1. Install the debug APK.
2. Open ReplyPilot AI and grant Notification Access from the permission card.
3. Add an OpenAI-compatible chat-completions endpoint, API key and model.
4. Configure platform and group-chat switches, ignored contacts and reply delay.
5. Save settings, then enable Master automation.

## Important behavior and limitations

- The app only responds to notifications posted by the supported package names that expose a notification action containing `RemoteInput`. It cannot reply where an app does not publish an inline-reply action.
- Group detection uses Android's group-conversation extra and a title `Group: Sender` fallback. Notification formats vary by app and version; validate on each target app/device before relying on it.
- The group-chat controls are applied to WhatsApp and WhatsApp Business group notifications. Other platforms use their available notification metadata and do not have a platform-specific group toggle in this first release.
- A six-message in-memory conversation context is maintained per thread. It is cleared when the Android service process is killed.
- Activity logs are in-memory and are cleared when the process is recreated. The clear button clears the visible dashboard list only.
- The API key is stored in DataStore Preferences as requested. Preferences are app-private but are not encrypted by this implementation. Do not use a shared or compromised device; a production release should encrypt secrets with Android Keystore-backed encryption.
- Auto-replies are sent automatically. The configured system prompt should instruct the model not to make commitments, disclose sensitive data, or handle financial, legal, medical or other high-impact decisions without the account owner's review.
- Android may restrict background execution or notification actions. This implementation uses a `NotificationListenerService`, coroutine scope, bounded reply delay, deduplication and per-thread cooldown, but cannot guarantee delivery.

## Package details

- Application ID: `com.replypilot.ai`
- Min SDK: 26 (Android 8.0)
- Target / compile SDK: 34
- Java / Kotlin target: 17
