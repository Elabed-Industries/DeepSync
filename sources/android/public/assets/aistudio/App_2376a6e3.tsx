import React, { useEffect, useState, useRef } from 'react';
import {
  SafeAreaView,
  View,
  Text,
  TextInput,
  Pressable,
  ScrollView,
  StyleSheet,
  Alert,
  Image,
  Switch,
} from 'react-native';
import AsyncStorage from '@react-native-async-storage/async-storage';
import * as SecureStore from 'expo-secure-store';
import * as Picker from 'expo-image-picker';
import * as Speech from 'expo-speech';
import {
  useAudioRecorder,
  RecordingPresets,
  AudioModule,
  setAudioModeAsync,
} from 'expo-audio';
import {
  ask,
  Config,
  generate,
  isLocalUrl,
  Message,
  pdf,
  transcribe,
  vision,
} from './src/api';
import { runAgent } from './src/agent';
import { pickDocument } from './src/documents';
import Rich from './src/Rich';

type Chat = { id: string; title: string; messages: Message[] };

const fresh = (): Chat => ({
  id: Date.now().toString(),
  title: 'New chat',
  messages: [],
});

export default function App() {
  const [chats, setChats] = useState<Chat[]>(() => [fresh()]);
  const [active, setActive] = useState('');
  const [ready, setReady] = useState(false);
  const [draft, setDraft] = useState('');
  const [screen, setScreen] = useState<'chat' | 'history' | 'settings'>('chat');
  const [agentMode, setAgentMode] = useState(true);

  // LLM & Multimodal Config
  const [base, setBase] = useState('https://api.openai.com/v1');
  const [model, setModel] = useState('gpt-4o-mini');
  const [key, setKey] = useState('');
  const [imageModel, setImageModel] = useState('gpt-image-1');
  const [ocrModel, setOcrModel] = useState('gpt-4o-mini');
  const [voiceModel, setVoiceModel] = useState('whisper-1');

  // Agent & DroidRun Portal Config
  const [portalUrl, setPortalUrl] = useState('');
  const [portalToken, setPortalToken] = useState('');
  const [backendUrl, setBackendUrl] = useState('');
  const [maxSteps, setMaxSteps] = useState('8');
  const [requireApproval, setRequireApproval] = useState(true);

  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [recording, setRecording] = useState(false);
  const controller = useRef<AbortController | null>(null);
  const recorder = useAudioRecorder(RecordingPresets.HIGH_QUALITY);

  const cfg: Config = {
    base,
    key,
    model,
    imageModel,
    ocrModel,
    voiceModel,
    portalUrl,
    portalToken,
    backendUrl,
    maxSteps: Math.max(1, Math.min(25, Number(maxSteps) || 8)),
    requireApproval,
  };

  const chat = chats.find((c) => c.id === active) || chats[0];

  useEffect(() => {
    (async () => {
      try {
        const raw = await AsyncStorage.getItem('chats');
        if (raw) {
          const v = JSON.parse(raw);
          if (Array.isArray(v) && v.length) setChats(v);
        }
        const savedCfg = await AsyncStorage.getItem('config');
        if (savedCfg) {
          const c = JSON.parse(savedCfg);
          if (c.base) setBase(c.base);
          if (c.model) setModel(c.model);
          setImageModel(c.imageModel || 'gpt-image-1');
          setOcrModel(c.ocrModel || 'gpt-4o-mini');
          setVoiceModel(c.voiceModel || 'whisper-1');
          setPortalUrl(c.portalUrl || '');
          setBackendUrl(c.backendUrl || '');
          setMaxSteps(String(c.maxSteps || 8));
          setRequireApproval(c.requireApproval !== false);
        }
        setKey((await SecureStore.getItemAsync('providerKey')) || '');
        setPortalToken((await SecureStore.getItemAsync('portalToken')) || '');
      } catch {
        setError('Could not load local data');
      } finally {
        setReady(true);
      }
    })();
    return () => controller.current?.abort();
  }, []);

  useEffect(() => {
    if (ready) {
      AsyncStorage.setItem('chats', JSON.stringify(chats)).catch(() =>
        setError('Could not save history')
      );
    }
  }, [chats, ready]);

  const update = (id: string, messages: Message[]) =>
    setChats((old) =>
      old.map((c) =>
        c.id === id
          ? {
              ...c,
              messages,
              title: messages[0]?.content.slice(0, 45) || 'New chat',
            }
          : c
      )
    );

  const confirmDeviceAction = (
    toolName: string,
    args: Record<string, unknown>
  ): Promise<boolean> =>
    new Promise((resolve) => {
      Alert.alert(
        `Approve ${toolName}?`,
        JSON.stringify(args, null, 2),
        [
          { text: 'Deny', style: 'cancel', onPress: () => resolve(false) },
          { text: 'Approve', onPress: () => resolve(true) },
        ],
        { cancelable: false }
      );
    });

  async function send() {
    if (!draft.trim() || busy || !ready || recording) return;
    const needsRemoteKey = !backendUrl.trim() && !isLocalUrl(base);
    if ((needsRemoteKey && !key) || !model) {
      setScreen('settings');
      return;
    }

    const id = chat.id;
    const goal = draft.trim();
    const prior = chat.messages;
    const messages: Message[] = [...prior, { role: 'user', content: goal }];
    setDraft('');
    setError('');
    update(id, messages);
    setBusy(true);
    const ctrl = new AbortController();
    controller.current = ctrl;

    try {
      if (agentMode) {
        const result = await runAgent(cfg, prior, goal, {
          signal: ctrl.signal,
          onStep: (steps) => {
            update(id, [
              ...messages,
              {
                role: 'assistant',
                content: `Running agent (${steps.length} tool step${
                  steps.length === 1 ? '' : 's'
                })…`,
                steps,
              },
            ]);
          },
          requestApproval: confirmDeviceAction,
        });
        update(id, [
          ...messages,
          { role: 'assistant', content: result.answer, steps: result.steps },
        ]);
      } else {
        const content = await ask(
          cfg,
          messages,
          (partial) => update(id, [...messages, { role: 'assistant', content: partial }]),
          ctrl.signal
        );
        update(id, [...messages, { role: 'assistant', content }]);
      }
    } catch (e) {
      setError(ctrl.signal.aborted ? 'Request cancelled' : String(e));
    } finally {
      setBusy(false);
      controller.current = null;
    }
  }

  async function task(kind: string) {
    if (busy || !ready || recording) return;
    if (!key && !isLocalUrl(base)) {
      setScreen('settings');
      return;
    }
    const id = chat.id;
    const prompt = draft.trim();
    setBusy(true);
    setError('');
    try {
      let content = '';
      let image: string | undefined;
      let label = prompt || kind;
      if (kind === 'Image') {
        if (!prompt) throw Error('Enter an image prompt');
        image = await generate(cfg, prompt);
        content = 'Generated image';
      } else if (kind === 'Document') {
        const d = await pickDocument();
        if (!d) return;
        label = d.name + ': ' + (prompt || 'Summarize');
        if (d.pdf) {
          content = await pdf(cfg, d.name, d.pdf, prompt || 'Summarize this PDF');
        } else {
          const ctrl = new AbortController();
          controller.current = ctrl;
          content = await ask(
            cfg,
            [{ role: 'user', content: (prompt || 'Summarize this document') + '\n\n' + d.text }],
            () => {},
            ctrl.signal
          );
        }
      } else {
        const camera = kind === 'Camera';
        const perm = camera
          ? await Picker.requestCameraPermissionsAsync()
          : await Picker.requestMediaLibraryPermissionsAsync();
        if (!perm.granted) throw Error('Permission denied');
        const r = await (camera
          ? Picker.launchCameraAsync({ base64: true, quality: 0.65 })
          : Picker.launchImageLibraryAsync({ base64: true, quality: 0.65 }));
        if (r.canceled) return;
        const a = r.assets[0];
        if (!a.base64) throw Error('No image data');
        content = await vision(
          cfg,
          `data:${a.mimeType || 'image/jpeg'};base64,${a.base64}`,
          prompt || 'Extract visible text accurately'
        );
      }
      update(id, [
        ...chat.messages,
        { role: 'user', content: label },
        { role: 'assistant', content, image },
      ]);
      setDraft('');
    } catch (e) {
      setError(String(e));
    } finally {
      setBusy(false);
      controller.current = null;
    }
  }

  async function voice() {
    if (busy) return;
    try {
      if (recording) {
        await recorder.stop();
        setRecording(false);
        if (!recorder.uri) throw Error('No recording');
        setBusy(true);
        setDraft(await transcribe(cfg, recorder.uri));
      } else {
        if (!key && !isLocalUrl(base)) {
          setScreen('settings');
          return;
        }
        const p = await AudioModule.requestRecordingPermissionsAsync();
        if (!p.granted) throw Error('Microphone permission denied');
        await setAudioModeAsync({
          allowsRecording: true,
          playsInSilentMode: true,
        });
        await recorder.prepareToRecordAsync();
        recorder.record();
        setRecording(true);
      }
    } catch (e) {
      setError(String(e));
    } finally {
      setBusy(false);
    }
  }

  function add() {
    const c = fresh();
    setChats((old) => [c, ...old]);
    setActive(c.id);
    setScreen('chat');
  }

  const button = (label: string, fn: () => void, accent = false) => (
    <Pressable style={[s.button, accent && s.accentButton]} onPress={fn}>
      <Text style={s.buttonText}>{label}</Text>
    </Pressable>
  );

  return (
    <SafeAreaView style={s.root}>
      <View style={s.header}>
        <Text style={s.heading}>Open Chat Studio 3.0</Text>
        <Text style={s.muted}>
          {agentMode ? 'Agent Mode (ReAct Tools)' : 'Direct Chat'} ·{' '}
          {model || 'Configure provider'}
          {portalUrl ? ' · Portal Connected' : ''}
        </Text>
      </View>

      <View style={s.nav}>
        {button('Chat', () => setScreen('chat'), screen === 'chat')}
        {button('History', () => setScreen('history'), screen === 'history')}
        {button('Settings', () => setScreen('settings'), screen === 'settings')}
        {button(
          agentMode ? 'Mode: Agent' : 'Mode: Chat',
          () => setAgentMode((v) => !v),
          agentMode
        )}
      </View>

      {screen === 'settings' ? (
        <ScrollView contentContainerStyle={s.pad}>
          <Text style={s.sectionTitle}>LLM Provider (OpenAI-Compatible)</Text>
          <Text style={s.text}>API base URL</Text>
          <TextInput style={s.input} value={base} onChangeText={setBase} autoCapitalize="none" />
          <Text style={s.text}>Model identifier</Text>
          <TextInput style={s.input} value={model} onChangeText={setModel} autoCapitalize="none" />
          <Text style={s.text}>API key (stored in SecureStore)</Text>
          <TextInput
            style={s.input}
            value={key}
            onChangeText={setKey}
            secureTextEntry
            autoCapitalize="none"
          />

          <Text style={s.sectionTitle}>Multimodal Models</Text>
          <Text style={s.text}>Image model</Text>
          <TextInput style={s.input} value={imageModel} onChangeText={setImageModel} />
          <Text style={s.text}>Vision / PDF model</Text>
          <TextInput style={s.input} value={ocrModel} onChangeText={setOcrModel} />
          <Text style={s.text}>Transcription model</Text>
          <TextInput style={s.input} value={voiceModel} onChangeText={setVoiceModel} />

          <Text style={s.sectionTitle}>Agent & DroidRun Portal (Optional)</Text>
          <Text style={s.text}>DroidRun Portal URL (e.g. http://192.168.1.50:8080)</Text>
          <TextInput
            style={s.input}
            value={portalUrl}
            onChangeText={setPortalUrl}
            autoCapitalize="none"
            placeholder="Optional"
            placeholderTextColor="#64748b"
          />
          <Text style={s.text}>DroidRun Portal Bearer Token</Text>
          <TextInput
            style={s.input}
            value={portalToken}
            onChangeText={setPortalToken}
            secureTextEntry
            autoCapitalize="none"
          />
          <Text style={s.text}>Python Agent Backend URL (optional server delegation)</Text>
          <TextInput
            style={s.input}
            value={backendUrl}
            onChangeText={setBackendUrl}
            autoCapitalize="none"
            placeholder="http://192.168.1.10:8000"
            placeholderTextColor="#64748b"
          />
          <Text style={s.text}>Max agent steps (1–25)</Text>
          <TextInput
            style={s.input}
            value={maxSteps}
            onChangeText={setMaxSteps}
            keyboardType="numeric"
          />
          <View style={s.switchRow}>
            <Text style={s.text}>Require approval before device actions</Text>
            <Switch value={requireApproval} onValueChange={setRequireApproval} />
          </View>

          {button(
            'Save settings',
            async () => {
              try {
                if (!/^https:\/\//i.test(base) && !isLocalUrl(base)) {
                  throw new Error('HTTPS required for remote providers');
                }
                await SecureStore.setItemAsync('providerKey', key);
                await SecureStore.setItemAsync('portalToken', portalToken);
                await AsyncStorage.setItem(
                  'config',
                  JSON.stringify({
                    base,
                    model,
                    imageModel,
                    ocrModel,
                    voiceModel,
                    portalUrl,
                    backendUrl,
                    maxSteps: Number(maxSteps) || 8,
                    requireApproval,
                  })
                );
                setError('');
                setScreen('chat');
              } catch (e) {
                setError(String(e));
              }
            },
            true
          )}
        </ScrollView>
      ) : screen === 'history' ? (
        <ScrollView contentContainerStyle={s.pad}>
          {button('New conversation', add, true)}
          {chats.map((c) => (
            <View key={c.id} style={s.nav}>
              {button(c.title, () => {
                setActive(c.id);
                setScreen('chat');
              })}
              {button('Delete', () => {
                if (busy) return;
                Alert.alert('Delete conversation?', 'This removes local history.', [
                  { text: 'Cancel' },
                  {
                    text: 'Delete',
                    onPress: () =>
                      setChats((old) => {
                        const n = old.filter((x) => x.id !== c.id);
                        return n.length ? n : [fresh()];
                      }),
                  },
                ]);
              })}
            </View>
          ))}
        </ScrollView>
      ) : (
        <>
          <ScrollView style={{ flex: 1 }} contentContainerStyle={s.pad}>
            {chat.messages.length === 0 && (
              <Text style={s.heading}>
                {agentMode
                  ? 'Give the agent a goal to execute'
                  : 'What would you like to explore?'}
              </Text>
            )}
            {chat.messages.map((m, i) => (
              <View key={i} style={[s.bubble, m.role === 'user' && s.user]}>
                <Text style={s.muted}>{m.role === 'user' ? 'You' : 'Agent'}</Text>
                {m.steps && m.steps.length > 0 && (
                  <View style={s.traceBox}>
                    <Text style={s.traceHeader}>
                      Tool Trace ({m.steps.length} step{m.steps.length === 1 ? '' : 's'})
                    </Text>
                    {m.steps.map((st, idx) => (
                      <View key={idx} style={s.traceStep}>
                        <Text style={s.traceTool}>
                          #{st.step} {st.toolName} {st.approved ? '' : '[DENIED]'}
                        </Text>
                        <Text style={s.traceCode}>
                          args: {JSON.stringify(st.arguments)}
                        </Text>
                        <Text style={s.traceCode} numberOfLines={3}>
                          out: {st.observation}
                        </Text>
                      </View>
                    ))}
                  </View>
                )}
                <Rich content={m.content} />
                {m.image && (
                  <Image
                    source={{ uri: m.image }}
                    style={{ width: '100%', height: 260 }}
                    resizeMode="contain"
                  />
                )}
                {m.role === 'assistant' &&
                  button('Read aloud', () => {
                    Speech.stop();
                    Speech.speak(m.content);
                  })}
              </View>
            ))}
            {busy && (
              <Text style={s.muted}>
                {agentMode ? 'Agent reasoning and running tools…' : 'Waiting for response…'}
              </Text>
            )}
          </ScrollView>
          <View style={s.pad}>
            <TextInput
              style={s.input}
              multiline
              placeholder={agentMode ? 'Describe a task or goal…' : 'Ask anything'}
              placeholderTextColor="#94a3b8"
              value={draft}
              onChangeText={setDraft}
            />
            <View style={s.nav}>
              {button(
                busy ? 'Cancel' : agentMode ? 'Run Agent' : 'Send',
                () => (busy ? controller.current?.abort() : void send()),
                true
              )}
              {button('New', add)}
              {button('Image', () => void task('Image'))}
              {button('Document', () => void task('Document'))}
              {button('Camera', () => void task('Camera'))}
              {button('OCR', () => void task('OCR'))}
              {button(recording ? 'Stop recording' : 'Voice', () => void voice())}
              {button('Stop speech', () => void Speech.stop())}
            </View>
          </View>
        </>
      )}
      {!!error && <Text style={s.error}>{error}</Text>}
    </SafeAreaView>
  );
}

const s = StyleSheet.create({
  root: { flex: 1, backgroundColor: '#0f172a', paddingTop: 24 },
  header: { paddingHorizontal: 18, paddingTop: 14, paddingBottom: 8 },
  heading: { color: '#f8fafc', fontSize: 22, fontWeight: '700' },
  sectionTitle: {
    color: '#38bdf8',
    fontSize: 15,
    fontWeight: '700',
    marginTop: 12,
    marginBottom: 2,
  },
  muted: { color: '#94a3b8', marginVertical: 4, fontSize: 13 },
  text: { color: '#f1f5f9', fontSize: 15, lineHeight: 22 },
  nav: { flexDirection: 'row', flexWrap: 'wrap', gap: 8, paddingHorizontal: 10 },
  button: {
    backgroundColor: '#26364a',
    paddingVertical: 10,
    paddingHorizontal: 13,
    borderRadius: 10,
    marginVertical: 3,
  },
  accentButton: { backgroundColor: '#0284c7' },
  buttonText: { color: '#fff', fontWeight: '600', fontSize: 13 },
  pad: { padding: 14, gap: 10 },
  input: {
    backgroundColor: '#1e293b',
    color: '#fff',
    padding: 13,
    borderRadius: 12,
    minHeight: 46,
  },
  switchRow: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
    paddingVertical: 6,
  },
  bubble: { backgroundColor: '#1c2634', padding: 14, borderRadius: 16 },
  user: { backgroundColor: '#1e3a5f', marginLeft: 24 },
  traceBox: {
    backgroundColor: '#0b1220',
    borderRadius: 10,
    padding: 10,
    marginVertical: 6,
    borderWidth: 1,
    borderColor: '#334155',
  },
  traceHeader: { color: '#38bdf8', fontWeight: '700', fontSize: 12, marginBottom: 4 },
  traceStep: { marginBottom: 6 },
  traceTool: { color: '#f8fafc', fontWeight: '600', fontSize: 12 },
  traceCode: { color: '#cbd5e1', fontSize: 11, fontFamily: 'monospace' },
  error: { color: '#fca5a5', padding: 12 },
});
