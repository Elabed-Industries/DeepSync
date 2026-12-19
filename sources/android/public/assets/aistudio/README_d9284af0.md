# Open Chat Studio 3.0 — Mobile Agentic Client

Expo 54 / React Native / TypeScript mobile client supporting both direct SSE chat and multi-step **Agent Mode (ReAct tool calling)**.

## Quick Start

```bash
npm install
npx expo install --fix
npm run check
npm run android
```

## Capabilities

- **Agent Mode (ReAct Loop)**: Connects to any OpenAI-compatible `/chat/completions` provider with native `tools` function calling, displaying live step-by-step tool traces.
- **Built-in Safe Tools**: Recursive-descent arithmetic calculator (no `eval()`), device clock, and persistent local `AsyncStorage` key-value memory.
- **DroidRun Portal Android Automation (Optional)**: Configure your DroidRun Portal URL and Bearer token in Settings to enable `portal_ping`, `portal_get_state`, `portal_tap`, `portal_swipe`, `portal_input_text`, `portal_start_app`, and `portal_global_action`.
- **Human-in-the-Loop (HITL) Safety**: Device-mutating actions prompt an explicit Approve/Deny dialog before execution (enabled by default in Settings).
- **Optional Python Backend Delegation**: Point **Python Agent Backend URL** in Settings to your local `agentic_studio` FastAPI server to run tool loops and SQLite WAL memory on desktop/server hardware.
- **Multimodal Suite**: Preserves SSE chat streaming, image generation, PDF/DOCX/text document analysis, camera/gallery OCR, voice transcription, device TTS, and Markdown + KaTeX rendering.
