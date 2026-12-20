# DeepSync 0.4 — Adaptive agent integration build

One Android application with a bundled, local, network-blocked WebView UI and native Java services. This is a development build, not a production release. No API credentials or remote service are bundled.

## Install and start

1. Install the supplied APK on Android 9+ (API 28+). Android 11+ recommended. The Android package and applicationId remain `app.stark.alfred` for upgrade compatibility; only the visible app name changes to DeepSync. Back up local data before upgrading. Avoid installing if Android reports a signature conflict; do not uninstall a previous version without saving your data.
2. Open Settings → AI connections. Choose OpenAI, DeepSeek, Gemini, Qwen or Custom. Enter a model ID you have access to and your API key. Qwen and Custom require your own compatible HTTPS chat completions endpoint. Save. Test connection requires explicit confirmation and may incur provider charges.
3. Select adaptive routing preference (Balanced, Quality, Speed, Economy). Set model quality, speed and relative cost from 1–5, and explicitly indicate image and planning support. The app filters unavailable and incompatible providers, scores candidates and uses observed response-header latency as a small tie-breaker. The route review names every eligible fallback. This is a heuristic, not a trained classifier or measured provider benchmark.
4. In Chat, describe a request or goal. Review the exact text, optional attached image, local-note suggestions and recent conversation history. A native dialog confirms the approved destinations. The app uses SSE token streaming, cancellation, transient-failure fallback before any reply, and nonstreaming JSON compatibility. Provider errors are surfaced. Comparison runs up to three providers sequentially with individual native consent.
5. Structured plans appear with Review plan. Edit and save a routine. Local note/task/timer-only routines can execute automatically after review of every remaining step. External intents, API tools and accessibility actions require their own user authorization; manual completion is labeled as user-confirmed. **Calendar event** opens the system calendar after review, and **Response workspace** lets you edit, keep or reject model replies before combining selected answers.
6. Tools → Capabilities provides launcher-visible applications, battery, permission shortcuts, external API setup and approval history. **Python & agent tasks** runs only the fixed `deepsync_tasks.py` planner/report/analyzer on staged JSON. **Follow device work** uses authenticated Portal state and approved coordinate actions. Every call requires native confirmation. Arbitrary Python, keyboard input, screenshots and unrestricted device control are not exposed. Images are sent only to providers whose vision capability is enabled. Device control needs manual Android Accessibility enablement. Each action has a native approval, target package check, bounded wait and password-node rejection. It opens the selected app first and performs one observation/tap/swipe/exact-text click/back action. Results report dispatch, not proof of task completion. Never use it for passwords, payments, permission dialogs or other security-sensitive actions.
7. Dictate uses Android SpeechRecognizer partial transcript events when available (one turn, user-initiated). Tap the send button to approve transmitting the final text. Read replies with the existing text-to-speech action. Speech services may use a network connection outside DeepSync. This is not duplex calling or PSTN integration.

## Architecture

- `java/RoutePolicy.java`: deterministic capability filtering and route score.
- `java/AgentClient.java`, `EventStream.java`: HTTPS provider transport, streaming, retry policy and stop control.
- `java/Main.java`: native approval broker, system intents, app discovery, battery, live speech and encrypted approval record.
- `java/DeviceControl.java`: one approved accessibility action scoped to an explicit package. No continuous screen collection.
- `java/ToolGateway.java`: authenticated HTTPS JSON tool connector, exact local allowlist, explicit destination/payload approval.
- `java/Vault.java`, `Reminder.java`: encrypted app data, keys and local reminders.
- `assets/index.html`: local interface, agent plan review, session separation, tasks, notes, routines, context selection and connection setup.
- `companion.py`: optional authenticated service for selected Portal operations, fixed DeepSync Python planning/reporting, staged MobileRun recording conversion, Hermes parser, and installed jadx operations. See INTEGRATION.md.
- `deepsync_tasks.py`: fixed local planner/report/analyzer script used by `python.run`; it does not accept arbitrary Python code.
- `DEEPSYNC_PROJECT_REPORT.md`: comprehensive conversation, capability, safety, economics and implementation report.
- `sources/`: original reference code and notices (5,368 verified files; two unavailable entries are marked `missing` in `sources/index.csv`). These are not all linked into the Android binary.

### Security and limitations

An approval allows only the displayed request. A user can deny it; closing a request cancels local processing, but a remote request or Android gesture already delivered cannot be undone. Keys are encrypted by Android Keystore, are never sent to another provider as prompt text, and are cleared when a custom endpoint changes. Do not use the Android app as a service for receiving uncontrolled third-party instructions. Do not expose the companion publicly without appropriate network controls. All tool output is untrusted; it can be manually reviewed or supplied as context on the next model turn. The user remains responsible for confirming actions in other apps. There are no root, Shizuku, hidden input interception or login bypass features.

The application is still a development version. Full upstream Droy/DSH Node runtime, a general terminal/Python sandbox, direct cloud-service OAuth integrations, multimodal generation, always-on proactive agent loops, low-latency duplex voice and telephone integration remain separate engineering work. The fixed DeepSync planner/report/analyzer runner is not a general Python sandbox. Only approved single accessibility actions, fixed local Python tasks and allowlisted Portal operations are implemented here; there is no claim of unrestricted device access. Android framework, real providers, speech and accessibility require physical-device verification.

## Build

See BUILD_AND_TEST.md. Keep all third-party notices and comply with applicable OSS licenses before distributing. The source package excludes build caches, private signing keys, API credentials and runtime data.
