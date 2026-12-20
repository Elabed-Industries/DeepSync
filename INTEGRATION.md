# Integration map and companion tool interface

## Source status
| Original project | How 0.4 connects it | Verification boundary |
|---|---|---|
| Droy/JARVIS Android | DeepSync native permissions, local reminder, resident encrypted state, one-shot accessibility, model adapter, SSE transport; separate independently implemented code | Android binary compiles. Original DSH Node/Compose and native runtime not linked. |
| Freefall | Reviewable command imports and manual/approved local routines | UI mocks; no original overlay runtime or arbitrary script execution. |
| MobileRun | Schema-3 conversion on the app and companion, launch/wait/gesture cue validation | Host conversion tests; no Python automated agent deployed on phone. |
| DroidRun Portal | Existing upstream Python HTTP client called through companion; ping, launcher listing, approved launch/stop, state and coordinate actions | Unit tests mock Portal. Live endpoint and device required. |
| DeepSync tasks | Fixed local Python planner/report/aggregate analyzer on staged JSON; no arbitrary code or network | Host tests only; no device execution |
| Hermes-dec | Server invokes provided source parser on explicitly staged authorized HBC/bundle | Source connection, live HBC fixture needed. |
| JADX | Companion calls user-installed executable on staged APK or Dex, leaves artifacts in its staging folder | Requires local JADX; not tested with actual executable. |

Source references are retained with index.csv and original notices. Run `python -B workspace.py verify`. Full binary resources omitted in 0.3 remain omitted. No source is relabeled as an operational Android integration.

## Optional HTTPS companion
The companion uses Python 3.11+ standard library, plus `httpx` for the upstream Portal client. Install the Portal dependencies in a dedicated environment:
```sh
python -m pip install -r requirements-portal.txt
```
Have a trusted TLS certificate/key for the hostname that your Android device will reach. The application uses Android's normal TLS trust validation, not an insecure certificate bypass. Set a strong API token through your process environment (the shell below illustrates variable names only):
```sh
export DEEPSYNC_TOOL_TOKEN='<your random token, at least 32 chars>'
export PORTAL_TOKEN='<your separately authorized local portal token>'
python companion.py --cert /path/to/cert.pem --key /path/to/key.pem \
  --stage staged --enable portal.ping --enable portal.apps \
  --enable portal.launch --app com.example.app --enable recording.inspect \
  --enable hermes.inspect --enable jadx.version --enable jadx.decompile \
  --jadx /path/to/jadx
```
Default bind is loopback. To reach the phone, configure a private trusted HTTPS host or reverse proxy and a restricted LAN bind. Never expose an unauthenticated Portal endpoint. Only authenticated, explicitly trusted devices can use the companion; this is not unrestricted access for any device. Use a low-privilege dedicated user or isolated environment for untrusted input inspection; no arbitrary shell tool or arbitrary Python code is exposed. Legacy `ALFRED_TOOL_TOKEN` remains accepted as a fallback.

On Android: Tools → Capabilities → External tool API, enter HTTPS URL ending in /tools, token, and comma-separated exact tool names you enabled. The connector posts `{"tool":"portal.ping","arguments":{}}`. Each call is approved in a native dialog; 2xx means HTTP response received, not that every side effect succeeded. Look at returned status and review actual device result.

Supported names: system.capabilities, portal.ping, portal.apps, portal.launch, portal.stop_app, portal.state, portal.phone_state, portal.tap, portal.swipe, python.run, recording.inspect, hermes.inspect, jadx.version, jadx.decompile.

`python.run` accepts `{"file":"staged.json","command":"plan"}`, `{"file":"staged.json","command":"report"}`, or `{"file":"staged.json","command":"analyze"}`. It runs only the fixed `deepsync_tasks.py` script with isolated Python. `plan` validates a goal and up to 12 reviewable steps; `report` summarizes a staged task log; `analyze` returns aggregate counts and numeric statistics for a staged list or an object with an `items` list, without returning raw text. Arbitrary Python, shell, network access, keyboard input, screenshots and paths outside the staging directory are not exposed.

`portal.launch` and `portal.stop_app` require an explicitly allowlisted `app_id`. `portal.tap` requires integer `x` and `y`; `portal.swipe` requires integer `start_x`, `start_y`, `end_x`, `end_y` and `duration` (0–5000 ms). `portal.state` and `portal.phone_state` return bounded status for approved work following. Every call still requires native confirmation on Android.

Stage files locally in the companion directory; no upload/download or arbitrary path API. Hermes and JADX are developer tools for material you have permission to analyze. Results are returned as bounded JSON. Use Android’s Open document for routine imports, or manually copy the plan from the approved tool output. Never run the companion as a privileged user.
