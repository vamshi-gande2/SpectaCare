# Optional Free Firebase Cloud Messaging Setup (Phase 4)

SpectaCare works completely offline by default. When you want live push notifications sent to a paired family member's Android phone, follow these free steps:

1. Create a free Firebase project at https://console.firebase.google.com/ (Spark plan).
2. Add an Android app with package name `com.spectacare.app`.
3. Download `google-services.json` and place it at `android/app/google-services.json` (gitignored automatically). `android/app/build.gradle.kts` activates the Google Services plugin automatically when this file exists.
4. (Optional remote push relay) Deploy `firebase/functions/index.js` using Firebase CLI (`firebase deploy --only functions`) and paste the HTTPS function URL into **Settings -> Optional HTTPS FCM Relay URL**.
5. On the family member's phone, install SpectaCare, enter the exact same **Shared Family Pair Code**, and turn on **Family Receiver Mode** to subscribe to `spectacare_family_<code>`.
