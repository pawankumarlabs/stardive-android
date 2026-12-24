# Stardive for Android

**Tell your Android phone what to do, and watch it happen.**

Native Kotlin + Jetpack Compose Android port of [DanielOu1208/stardive](https://github.com/DanielOu1208/stardive).

Unlike iOS (which requires a separate Mac-launched `iCTRLUITests-Runner` app), Android runs everything **directly on your phone** using Android's native `AccessibilityService`, `takeScreenshot()` (Android 11+), `dispatchGesture()`, and a floating **Dynamic Island–style pill overlay** (`SYSTEM_ALERT_WINDOW`).

## Features

- **No Mac / No runner / No pairing needed.** Enable the Stardive Accessibility Service once and start talking.
- **Starts before you finish.** With streaming transcription (Soniox Realtime or OpenRouter Live), turns can begin two words into your sentence. Safe actions like opening an app run immediately; typing and risky actions wait for the full utterance.
- **Acts as the answer streams.** Parses plain action lines (`tap`, `tap_xy`, `type`, `enter`, `swipe`, `home`, `back`, `open`, `wait`, `confirm`, `say`, `done`) as they stream over OpenRouter SSE.
- **Grouped taps & freshness checks.** Consecutive keypad/keyboard taps are dispatched together in one gesture sequence. Stale targets (>2s) are rechecked before tapping.
- **Interruptible + Local commands.** Speak anytime to change course. `"stop"`, `"home"`, `"go back"`, `"scroll down"`, and `"scroll up"` execute locally without calling the action model.
- **Safety countdown.** Three-second cancellable countdown for send, post, payment, and deletion actions (configurable in Settings → Safety).
- **Floating Pill Overlay.** Top-center pill showing live status, heard text, countdown, and **Stop / Cancel** buttons over any app.
- **Secure key storage.** OpenRouter and Soniox API keys are encrypted in Android Keystore via `EncryptedSharedPreferences`.
- **Full Model Picker.** Search OpenRouter vision models, pin favorites, pick routing tiers (`Recommended`, `Ultra Fast`, `Fastest response`, `Fastest generation`, `Cheapest`), override provider endpoints, and select reasoning effort.
- **Diagnostics.** Settings → Diagnostics → Recent taps shows the last 20 tap attempts in memory with coordinates and screen age.

## Requirements

- Android 8.0+ (API 26+); **Android 11+ (API 30+) recommended** for screenshot capture (`AccessibilityService.takeScreenshot`).
- An [OpenRouter API key](https://openrouter.ai/settings/keys) for actions (and optionally STT).
- Optional [Soniox API key](https://console.soniox.com/) for ultra-low-latency streaming voice input (otherwise falls back to Android Speech).

## Build

```bash
cd stardive-android
gradle testDebugUnitTest assembleDebug
```

Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## Setup on Phone

1. Install `app-debug.apk`.
2. Open **Stardive → Settings**:
   - Enable **Accessibility Service** (`Stardive Voice Agent`).
   - Enable **Floating Pill Overlay** (for the Dynamic Island–style status pill).
   - Add your **OpenRouter** API key (tap **Test Connection**, then **Save Key**).
   - Optionally add your **Soniox** API key.
3. Go back to the main screen and tap **Talk**. Allow Microphone (and Notifications on Android 13+).
4. Leave the app and speak!

## License

Apache License 2.0. Based on [DanielOu1208/stardive](https://github.com/DanielOu1208/stardive).
