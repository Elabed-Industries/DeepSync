# DeepSync 0.4 — observed validation
- Android SDK 35 Gradle build: PASS; package app.stark.alfred, version 0.4.0 / 4, minimum API 28, visible label DeepSync.
- Java policy: 7 assertions PASS.
- SSE framing: 3 assertions PASS.
- Companion service dispatcher: 6 unit tests PASS (mock Portal and fixed Python runner).
- Workspace tests: PASS.
- Preview JavaScript syntax check: PASS.
- New browser regression `tests/test_deepsync_features.py`: ADDED, NOT RUN because Chromium system libraries are unavailable in the sandbox.
- Reference source integrity: PASS for 5,368 available files after correcting stale index rows; two unavailable entries are explicitly marked `missing`.
- Source export: PASS; project report and validation document are included.
- Physical Android device, emulator UI, live provider API keys, speech service, accessibility execution, external HTTPS companion and production signing: NOT TESTED. No live costs or performance were measured.

Do not interpret host checks as device or production acceptance.
