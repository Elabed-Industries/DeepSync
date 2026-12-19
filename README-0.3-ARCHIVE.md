# Alfred for Android • 0.3.0

Private engineering build. Keep this archive private. The test APK is signed with a development certificate. Use a permanent owner-controlled certificate before distributing updates. The application build excludes local signing credentials and prior build outputs. A rebuild with another key requires uninstalling the test APK, which removes local data.
## Build from source in Android Studio

Open the extracted Alfred folder containing settings.gradle as a project. Choose the embedded JDK 17 or 21, install Android SDK Platform 35 and Build Tools 35.0.0, sync, then Run. Command line alternatives are ./gradlew assembleDebug on Linux or macOS and gradlew.bat assembleDebug on Windows. The APK is produced under build/outputs/apk/debug/. Gradle 8.9 and the Android plugin 8.7.3 download on the first build. Gradle uses the readable UI source directly. No Node, Python, API key or third-party backend is required for this route.

The root project is the Android application module. Java sources are under java/, the offline user interface and logic are in assets/index.html and the icon is under res/. Gradle wrapper tooling is from gradle/gradle v8.9.0. See gradle/LICENSE.txt and the wrapper script headers. Private credentials and third-party SDK installations are deliberately excluded.

## Try the assistant

- Tap + and Plan a goal. In offline mode use separate lines such as “search Cairo trains”, “task Pack a bag”, “map Cairo station”. Edit the resulting routine, save it, then run each step. The external step confirmation records what you report, without claiming the external transaction succeeded.
- AI planning sends the reviewed prompt to your configured provider. A valid JSON response gets a Review plan button. Nine supported action types can be reviewed, including timers, speech and manual cues. Invalid responses remain plain text. Nothing executes on receipt.
- Under + choose Routines to resume after pausing. Activity report exports a plain text file. It contains your tasks and latest routine progress. File export is outside encrypted app storage.
- Open document accepts UTF-8 text via Android's document picker. A file is limited to 30,000 characters. Build checklist offers the first 40 non-empty lines. Combine replies lets you select at least two previous successful AI answers and approve a synthesis prompt.
- Generate a transient HTML edition with python3 preview.py and open Alfred-Preview.html. This optional preview has no persistent storage, Android services or cloud credentials. Test it with python3 test_preview.py Alfred-Preview.html.


## First run

Use Android 9 or later with a recent Android System WebView. Start with “task review slides”, “note meeting room B”, “Remind me in 20 minutes to stretch” or “فكرني بعد ٢٠ دقيقة أراجع التقرير”. Save the proposed reminder. Android may defer notifications. Do not rely on these for precise alarms. The clock action hands off to a clock app. Calendar opens a one-hour event draft.

Use Settings to choose a provider and enter both a model ID available to your account and a personal API key. No trial credits, default model or shared secrets are included. Verify the model supports chat completions and images before attaching an image. Sending incurs provider charges according to your account. The plus menu can compare two or three configured connections. Select More on a reply to turn individual lines into tasks. The model cannot call device tools directly.

## Data and limits

Tasks, notes, the latest 80 messages and provider credentials are encrypted using a device Keystore key. The OS can access notification previews, text shared with external apps and system voice services. Images are sampled, converted to JPEG in memory and included only in approved requests. No custom backend. Avoid sensitive production data until device and security testing. The UI is a packaged, minified local web asset. Minification does not prevent inspection. Keep business secrets off the client.

Planning assigns fixed 30-minute slots and considers only Alfred tasks. There is no calendar read access. Usage totals estimate completed foreground sessions. Search, maps, email, dialer and calendar open external apps. No unattended navigation, email sync, live call handling, background AI service, purchases, Python runtime or terminal. This independent implementation does not import the supplied projects.

## Alternative build on Linux

Use Android SDK platform 35, build-tools 35.0.0, JDK 21, Bash, Python 3 and esbuild 0.25.5 on PATH. Set ANDROID_HOME to the SDK root. Run ./build.sh to create Alfred.apk. For a private release set KEYSTORE to your own single-key keystore and STOREPASS in the build environment. The script otherwise generates a local test key. Never commit keys. The signed test APK used Eclipse ECJ 3.38.0 at the SDK root as ecj.jar with the Android boot classpath. The script also supports javac as an alternative.

## Validation

Run python3 -m pip install playwright and set CHROMIUM to a local Chromium executable. Run python3 test_ui.py. Set TEST_PAGE to an extracted APK index.html to test the minified asset. The harness mocks device storage, external intents and provider replies. It does not execute Android Java code.

Before release test fresh install, screen insets and keyboard, offline edits after process death, notification denial and reboot, voice services in both languages, image selection and removal, usage permission, system intents, real provider success and failures, network loss, updates, data deletion and accessibility on supported Android versions. A physical Android run, paid APIs and store review remain outstanding.

## Version 0.3

Tap + and Conversations to create a chat with its own history, notes, optional instructions and selected provider. Instructions are shown in the editable approval prompt. The task agenda, saved routines and credentials are shared locally. Switching chats requires finishing pending requests and clearing drafts. Up to 20 conversations are retained, with the last 80 messages in each.

Tap + and Import routine to review local command lines or compatible JSON. Export steps saves the routine definition as text without its progress log. An exported file is outside encrypted app storage.

If this is the combined development workspace, INTEGRATION.md explains the optional Python client, supported command formats, source inventory and application-only export.
