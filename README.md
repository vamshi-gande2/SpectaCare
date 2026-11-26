# SpectaCare – AI-Powered Smart Spectacle Reminder & Family Alert System

SpectaCare is a privacy-first Android application built with **Kotlin**, **Jetpack Compose**, **CameraX**, **Google ML Kit Face Detection**, **TensorFlow Lite**, **Room**, **WorkManager**, and optional **Firebase Cloud Messaging (FCM)** to help new spectacle wearers build a consistent habit while using their smartphones.

---

## System Architecture

```text
+-------------------------------------------------------------------+
| Jetpack Compose UI (Material 3)                                   |
|  - HomeScreen (status, test/confirm, recent Room logs)            |
|  - SpectacleCheckScreen (user-initiated CameraX + ML Kit + TFLite)|
|  - SettingsScreen (intervals, cooldown, app usage, family FCM)    |
|  - PrivacyGuideScreen (runtime & special permission checklist)    |
+-------------------------------------------------------------------+
          |                                       |
          v                                       v
+------------------------------+     +------------------------------+
| SpectaCareViewModel          |     | On-Device Vision Pipeline    |
| & SpectaCareRepository       |     |  - CameraX Preview + Analysis|
+------------------------------+     |  - ML Kit Face & Eye Landmarks
          |                          |  - FaceCropCalculator (eye)  |
          v                          |  - TFLite MobileNetV2 (.tflite)
+------------------------------+     +------------------------------+
| Room DB (spectacare.db)      |
|  - UserSettingsEntity (v3)   |     +------------------------------+
|  - ReminderLogEntity         |     | Background & Alerts          |
+------------------------------+     |  - WorkManager (15m+ policy) |
                                     |  - UsageStatsManager (opt.)  |
                                     |  - NotificationHelper        |
                                     |  - FamilyAlertDispatcher/FCM |
                                     +------------------------------+
```

---

## Completed Phases & Features

- **Phase 1 – Core App, Room & Smart Reminders**
  - Material 3 Compose UI (`Home`, `AI Check`, `Settings`, `Privacy`).
  - Room local persistence (`UserSettingsEntity`, `ReminderLogEntity`) with explicit schema migrations (`v1 -> v2 -> v3`) and `android:allowBackup="false"`.
  - WorkManager periodic + one-time snooze/test reminders respecting Android Doze/battery limits (`15m` minimum periodic interval) and configurable cooldowns (`ReminderPolicy`).
  - Actionable notifications (`Wearing Them`, `Snooze 10m`) handled by `ReminderActionReceiver`.
- **Phase 2 – User-Initiated CameraX + ML Kit + App Usage Trigger**
  - Explicit user-initiated front-camera session (`SpectacleCheckScreen`) — never activates silently in the background.
  - Real-time Google ML Kit Face Detection with bounding box + eye-landmark crop overlay (`FaceDetectionAnalyzer`, `FaceCropCalculator`).
  - Optional selected-app foreground check via `UsageStatsManager` (`AppUsageMonitor`).
- **Phase 3 – Custom On-Device Spectacle Classification (TFLite)**
  - Python training pipeline (`ml/prepare_dataset.py`, `ml/train_spectacle_model.py`, `ml/tflite_exporter.py`) trained on 1,899 public labeled face images (`youngp5/detecting_glasses` + `giqu/glasses_celeb`).
  - Fine-tuned **MobileNetV2** (`128x128x3` eye-bridge crop) exported as a standard TFLite v3 FlatBuffer (`android/app/src/main/assets/spectacle_classifier.tflite`, `8,641.58 KB`).
  - **Verified evaluation metrics** ([ml/artifacts/training_metrics.json](ml/artifacts/training_metrics.json)):
    - Held-out test accuracy: **98.51%** (`n = 201`, confusion matrix `[[144, 1], [2, 54]]`)
    - Exported TFLite vs PyTorch max absolute probability difference: **`2.67e-06`**
  - Zero-disk-save in-memory `Bitmap` inference via `TfliteSpectacleClassifier` with optional auto-alert after 3 consecutive un-spectacled frames.
- **Phase 4 – Optional Family Alerts (FCM Topics + Free Relay)**
  - `FamilyAlertPolicy` enforces threshold checks, normalized FCM topic names (`spectacare_family_<code>`), and a **60-minute** family-alert cooldown.
  - `SpectaCareFirebaseMessagingService` receives topic alerts in **Family Receiver Mode**.
  - Free Firebase Cloud Function relay sample in [firebase/functions/index.js](firebase/functions/index.js) and setup guide in [firebase/README.md](firebase/README.md). Works locally without `google-services.json` and activates Google Services automatically when `android/app/google-services.json` is added.
- **Phase 5 – R8 Optimization, Privacy Audit & Verification**
  - Release build shrinks code and resources (`isMinifyEnabled = true`, `isShrinkResources = true`) with explicit ProGuard rules for TFLite, ML Kit, and CameraX.
  - Full Android unit test suite (`ReminderPolicyTest`, `FamilyAlertPolicyTest`, `FaceCropCalculatorTest`, `SpectacleClassifierPostprocessorTest`) + Android Lint + Debug/Release APK builds.

---

## Privacy Guarantees

- **Zero background camera access**: CameraX binds only while `SpectacleCheckScreen` is open and the user explicitly taps **Start Camera Check**.
- **Zero image storage or upload**: Every `Bitmap` is processed in memory and recycled immediately after ML Kit + TFLite inference.
- **No internal OS hacks**: Does not depend on Android's internal Screen Attention feed or Accessibility abuse.
- **Local-only logs**: `allowBackup="false"`, `backup_rules.xml`, and `data_extraction_rules.xml` exclude local Room databases from cloud backup/transfer.

---

## Setup & Build Instructions (100% Free Tools)

### Option A: Android Studio
1. Install **Android Studio** (https://developer.android.com/studio) and complete the **Standard** SDK setup (API 35).
2. Open `SpectaCare/android` in Android Studio and wait for Gradle Sync (`8.11.1`).
3. Click **Run** on an Android emulator (API 26–35) or physical Android phone with USB Debugging enabled.

### Option B: One-Command Emulator Launch (Pre-Configured)
From `SpectaCare/`:
```powershell
.\run-spectacare.ps1
```
This script builds `app-debug.apk`, boots the pre-configured `SpectaCare_Pixel_API35` Android 15 emulator (if no device is connected), installs the app, and launches `MainActivity`.

### Option C: Command Line (Gradle)
From `SpectaCare/android`:
```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleRelease
```
Outputs:
- Debug APK: `android/app/build/outputs/apk/debug/app-debug.apk`
- Release APK (R8 minified, unsigned): `android/app/build/outputs/apk/release/app-release-unsigned.apk`

---

## Troubleshooting

| Issue | Cause | Solution |
| :--- | :--- | :--- |
| **No notifications on Android 13+** | `POST_NOTIFICATIONS` not granted | Tap **Grant** in **Privacy** or **Allow Notifications** on **Home**. |
| **Periodic interval minimum 15m** | Android `WorkManager` OS policy | Intentional battery limit (`ReminderPolicy.MIN_WORKMANAGER_INTERVAL_MINUTES`). Use **Test Reminder** for instant checks. |
| **Family alert says "local mode"** | No `google-services.json` / HTTPS relay URL | Follow [firebase/README.md](firebase/README.md) to connect a free Firebase Spark project. |
| **KSP / Room schema error after update** | Stale build cache | Run `.\gradlew.bat clean` or **Build -> Clean Project** in Android Studio. |
