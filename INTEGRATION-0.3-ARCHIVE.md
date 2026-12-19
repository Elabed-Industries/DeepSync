# Alfred 0.3 • Source map

Open the folder containing this file in Android Studio. Start with README.md. Only one Android application module is enabled. The original uploads remain in a separate reference folder at the project root. This combined archive contains third-party source under its existing terms. It is intended for private development. Do not publish it under a single proprietary license.

## What is connected

| Source folder | Files retained | Connection to Alfred | Remaining scope |
|---|---:|---|---|
| sources/android | 2,059 | Independent Android implementation of chat, model comparison, voice, tasks, local notes, approvals, usage reports and selected device intents. The embedded companion command format is translated into editable steps. | No bundled Node agent, terminal, local model weights, animated companions, remote desktop or global input control. |
| sources/mobile | 520 | The mobile app reads selected flat schema-3 recordings. See sources/mobile/mobilerun/macro/models.py and models/recording.py. | No execution of the Python agent on Android. Guards and gesture timings are not replayed. |
| sources/portal | 20 | workspace.py uses the supplied Python HTTP client to create a reviewable launch plan from explicitly selected installed app IDs. | Requires a user-managed local Portal connection. No remote device actions are sent by this adapter. |
| sources/java-tools | 2,581 | Developer reference only. Android Java source inspection tooling is separate from the mobile build. | No embedded decompiler. |
| sources/bytecode-tools | 189 | Developer reference only. The Hermes bytecode tooling is kept out of Gradle. | No embedded bytecode disassembler. |
| sources/requirements.md | 1 | Original uploaded feature brief. | Its roadmap describes goals, not validation results. |

The APK includes only the root manifest, java/, res/ and assets/. Original project identifiers and notices remain in reference material. The optional desktop bridge imports the Portal client, which retains its MIT notice. The original Android host and Hermes utility have AGPL notices. The other projects and subcomponents retain their own notices. No commercial rights for upstream code are implied.

## Source integrity

Run `python -B workspace.py verify` in this folder with Python 3.11+. It checks 5,370 retained files by size and SHA-256. sources/index.csv records each file, including the paths, sizes and hashes of 196 non-text files and nine generated disassembly fixtures excluded from the original trees. The reference copies are for reading and reuse under the relevant terms. They do not constitute independently buildable upstream distributions. sources/inputs.sha256 identifies all three input files. The root Gradle wrapper JAR is included as build tooling.

To export only the independently buildable app, use `python -B workspace.py app-source Alfred-App.zip`. This excludes all five reference trees, their optional Python adapter, and local credentials. Use a fresh output name. No build step executes reference Gradle scripts.

## Import and review

From Chat, tap + and Import routine. Paste an example below or choose Open document and then Import routine. Each accepted import opens the editable routine screen. Review the converted steps, save and choose Run. Launches, search, maps and drafts require a tap at the individual step. Only the user can mark an external step complete. Imported gestures remain descriptive instructions. Timers run while that step stays open. Pausing or leaving a timer cancels advancement.

Supported plain commands include open, note, say, task, search, map, email and wait in milliseconds from 0 to 10000. Point, highlight, arrow, circle, click, drag, scroll and done are manual cues. At most 15 steps are accepted.

```text
say "Start your reading session"
wait 1000
open Calendar
note "Review the reading list"
```

Flat schema-3 JSON lines support start_app by package ID without a specific activity, wait in seconds, and manual tap, swipe and drag cues. Unsupported actions reject the entire import. This is a conversion to Alfred steps. No device fingerprint checks are performed. Do not use it for unattended replay.

```jsonl
{"schema_version":3,"i":1,"action":"start_app","args":{"app_id":"com.android.settings"}}
{"schema_version":3,"i":2,"action":"wait","args":{"seconds":1}}
{"schema_version":3,"i":3,"action":"tap","args":{"x":100,"y":250}}
```

## Optional local desktop adapter

Use a dedicated Python 3.11+ environment. Run `python -m pip install -r requirements-portal.txt` then `python -B test_workspace.py` for an offline HTTP mock. The adapter expects an existing user-authorized Portal endpoint on 127.0.0.1 port 8080. Set PORTAL_TOKEN privately in the process environment. Run `python -B workspace.py portal-plan selected.txt com.android.settings` with IDs available on your device. Only ping and package listing are requested. The file contains only selected IDs in a proposed launch sequence. Transfer this file to your phone and review through Open document. No service, token or live connection is bundled.

## Validation boundaries

The regression suite exercises the UI using a mock Android bridge, including command conversion, rejection, manual gestures, timers as data, conversation separation and provider approval. Portal checks use a simulated HTTP transport. Android system services, real device compatibility, provider availability and the independent upstream builds require separate testing.
