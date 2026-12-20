# DeepSync 0.4 — observed validation
- Android SDK 35 Gradle build: PASS; package app.stark.alfred, version 0.4.0 / 4, minimum API 28, visible label DeepSync.
- Java policy: 7 assertions PASS.
- SSE framing: 3 assertions PASS.
- Companion service dispatcher: 6 unit tests PASS (mock Portal and fixed Python runner).
- Workspace tests: PASS.
- Preview JavaScript syntax check: PASS.
- Reference source integrity: pre-existing `gradlew.bat` checksum mismatch; the file is unchanged in this DeepSync update.
- Physical Android device, live provider API keys, speech service, accessibility execution, external HTTPS companion and production signing: NOT TESTED. No live costs or performance were measured.

Do not interpret host checks as device or production acceptance.
