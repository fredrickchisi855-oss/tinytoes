# Tiny Toes Native Android

A standalone Android application for the Tiny Toes Daycare & Pre-School system.

## Source of truth

- GitLab project: `fredrickchisi855-oss/tinytoes`
- Native development branch: `native-android-rebuild`
- Existing website/design reference: `integration-preview`
- Existing API used for native development: `https://tinytoes-management-api-preview.tinytoes-preschool.workers.dev`

The native app does not embed the website in a WebView and does not create a second school backend. It uses native Kotlin/Jetpack Compose screens and the existing authenticated school API.

## Android stack

- Kotlin and Jetpack Compose
- Room for the local record cache and durable offline outbox
- WorkManager for network-constrained background synchronisation
- Firebase Cloud Messaging for native push notifications
- Encrypted SharedPreferences for the session cookie and recently verified offline session profile
- ZXing for pickup QR scanning and generation

## Offline behaviour

- A previously authenticated session profile is encrypted and can be restored offline for up to 72 hours after its last successful server verification.
- Server records are cached locally after a successful synchronisation.
- Screen reads use the cached records when network I/O fails.
- Pending upserts and deletes are merged into offline reads so queued work remains visible.
- Cached records and pending writes are isolated by signed-in user; a different account cannot read or sync another account's local queue.
- Push tokens are unregistered and scheduled sync is stopped on sign-out.
- Writes are stored in the local outbox before sync is requested.
- The existing API remains authoritative for account, branch, and record permissions.
- A fresh install still needs an internet connection for its first sign-in and initial data download.

## Build and validation

The GitLab CI job on `native-android-rebuild` is configured for compile and unit-test validation only. It does not publish an interim APK.

The final signed APK is a separate manual GitLab job named `android_native_signed_release`; it is not run automatically. Configure these protected CI/CD variables before using it: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`. Keep a secure offline backup of the keystore and its passwords.

The final release APK should be assembled only after:
1. Android compile and unit-test validation succeeds.
2. Native role flows are tested on supported Android versions and screen sizes.
3. Online/offline sync, Firebase delivery, pickup QR verification/release, and PDF export are tested end-to-end.
4. The release signing key and credentials are configured securely.

Do not deploy this branch to the live website or change the production API as part of native app development.
