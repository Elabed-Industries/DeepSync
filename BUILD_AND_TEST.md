# Reproduce the development build

## Android
Open the root project in Android Studio (AGP 8.7.3, Android SDK 35, min SDK 28). Use the included Gradle wrapper and assembleDebug. Alternatively run the lightweight build script with a working SDK and esbuild:
```sh
export ANDROID_HOME=/path/to/android-sdk
export ESBUILD=/path/to/esbuild
./build.sh
```
The script emits DeepSync.apk and verifies its signature. It creates a local debug key only if one is not supplied. To upgrade an existing debug install, sign using the same authorized development key; keys are not included in this package. For a new project use Android Studio's debug signing. No release signing or store publication was performed.

## Host checks
```sh
python -B workspace.py verify
python -B tests/test_companion.py
python -B test_workspace.py
javac -d test-classes java/RoutePolicy.java java/EventStream.java tests/RoutePolicyTest.java tests/EventStreamTest.java
java -cp test-classes app.stark.alfred.RoutePolicyTest
java -cp test-classes app.stark.alfred.EventStreamTest
# Browser tests require Playwright and a Chromium executable.
CHROMIUM=/path/to/chromium python test_ui.py
CHROMIUM=/path/to/chromium python tests/test_new_ui.py
CHROMIUM=/path/to/chromium python tests/test_deepsync_features.py
python preview.py DeepSync-Preview.html
CHROMIUM=/path/to/chromium python test_preview.py DeepSync-Preview.html
```
Automated tests use fictional credentials and local mocks; they do not make real model requests or execute device gestures. The browser preview does not simulate real providers, native approvals or phone permissions.

## Real-device acceptance checklist (not run here)
- Install/upgrade on target phone; confirm previous encrypted notes/tasks remain.
- Configure your own provider; approve one test. Verify live token updates, cancellation, endpoint changes, false key, timeout, and approved fallback during transient failures.
- Enable accessibility manually; test observation, exact text click, tap/swipe/back in a non-sensitive app. Deny a request, verify package mismatch/password-node rejection and cancellation.
- Check speech partial/final, microphone denial, TTS and notifications with required Android permissions.
- Test companion over trusted HTTPS with actual Portal service and allowlisted package; use authorized test HBC and APK for developer tools.
- Review retention, accessibility warnings, data handling and provider terms before production use.

The test signing key is not a production key. No live provider credentials, Android emulator or physical device, full upstream runtime dependencies or live companion service were provided for this build.
