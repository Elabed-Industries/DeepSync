# Alfred 0.4 — observed validation
- Android SDK 35 lightweight build: PASS; package app.stark.alfred, version 0.4.0 / 4, minimum API 28.
- APK signature verification: PASS; certificate matches previously provided Alfred development APK.
- Java policy: 7 assertions PASS.
- SSE framing: 3 assertions PASS.
- Companion service dispatcher: 4 unit tests PASS (mock Portal).
- Previous Portal adapter host test: PASS (mock HTTP transport).
- Reference source integrity: 5,370 files PASS.
- Previous UI regression: PASS with mock bridge.
- New UI regression: PASS with mock bridge (routing, preapproval, live chunks, cancel, device review, automatic local-only routine).
- Standalone bilingual preview interactions and generated export blob: PASS. Actual browser download canceled by the headless environment and is not verified.
- Physical Android device, live provider API keys, speech service, accessibility execution, external HTTPS companion and production signing: NOT TESTED. No live costs or performance were measured.

Do not interpret host checks as device or production acceptance.
