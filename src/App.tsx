import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { acknowledgement, matchIntent, shouldEscalate } from './engine/reflex';
import {
  backendConfigured, escalateToClaude, fetchPendingCommands, flushOutbox,
  pollEscalationAnswer, postCommandResult, readOutbox, sendHeartbeat,
  getBackendUrl, getDeviceToken, savePairing, testConnection,
} from './lib/backend';
import { MODEL_MANIFEST, MODEL_TOTAL_MB, STT_CONFIG, TTS_CONFIG } from './lib/language';
import {
  callNumber, cancelReminder, clearNotifications, deleteModelFile, downloadModel,
  getContacts, getInstalledApps, getNetworkUsage,
  getDeviceStatus, getFocusState, getNativeLocation, getNotifications,
  getPermissionStates, getUsageReport, isNative, listModelFiles, openApp,
  requestPermission, scanStorage, scheduleReminder, setEmergencyPass,
  setFocusLock, setTorch, speak,
  type DeviceStatus, type FocusState, type NotificationItem,
  type Contact, type InstalledApp, type NetworkUsage,
  type PermissionStates, type StorageScan, type UsageApp,
} from './lib/native';
import {
  FOCUS_APPS, PRAYER_IDS, dateKey, dayScore, lastNDays, minutesLeft,
  packagesFor, prayerStreak, qazaOwed, timeTodayOrTomorrow,
  type PrayerId, type PrayerLog, type PrayerStatus,
} from './lib/planner';
import { formatMinutes, nextPrayer, prayerTimes } from './lib/prayer';
import {
  DEFAULT_SETTINGS, useStoredState,
  type HistoryEntry, type Reminder, type Settings,
} from './lib/store';

type Tab = 'home' | 'prayer' | 'focus' | 'history' | 'settings';
type Sub = 'permissions' | 'models' | 'usage' | 'organizer' | 'notifications' | 'schedule' | null;
type Lang = Settings['language'];

const I = {
  home: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><path d="M3 10.5 12 3l9 7.5"/><path d="M5 9.5V21h14V9.5"/></svg>,
  history: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><path d="M3 12a9 9 0 1 0 3-6.7"/><path d="M3 4v5h5"/><path d="M12 7v5l3 2"/></svg>,
  shield: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><path d="M12 3l7 3v5c0 5-3.5 8.5-7 10-3.5-1.5-7-5-7-10V6z"/><path d="m9 12 2 2 4-4"/></svg>,
  cpu: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><rect x="6" y="6" width="12" height="12" rx="2"/><path d="M9 2v4M15 2v4M9 18v4M15 18v4M2 9h4M2 15h4M18 9h4M18 15h4"/></svg>,
  gear: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><circle cx="12" cy="12" r="3.2"/><path d="M12 2v3M12 19v3M2 12h3M19 12h3M4.9 4.9l2.1 2.1M17 17l2.1 2.1M19.1 4.9 17 7M7 17l-2.1 2.1"/></svg>,
  mic: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><rect x="9" y="2" width="6" height="12" rx="3"/><path d="M5 10a7 7 0 0 0 14 0M12 19v3"/></svg>,
  send: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M12 19V5M5 12l7-7 7 7"/></svg>,
  fb: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><path d="M15 3h-2.5A3.5 3.5 0 0 0 9 6.5V9H6v4h3v8h4v-8h3l1-4h-4V6.8c0-.4.3-.8.8-.8H15z"/></svg>,
  torch: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><path d="M9 2h6l1 5H8z"/><path d="M10 7v13a2 2 0 0 0 4 0V7"/></svg>,
  battery: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><rect x="2" y="8" width="17" height="8" rx="2"/><path d="M22 11v2M6 11v2M10 11v2"/></svg>,
  bell: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><path d="M18 9a6 6 0 1 0-12 0c0 6-2 7-2 7h16s-2-1-2-7"/><path d="M10 20a2 2 0 0 0 4 0"/></svg>,
  moon: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><path d="M20 13.5A8.5 8.5 0 1 1 10.5 4 6.8 6.8 0 0 0 20 13.5z"/></svg>,
  folder: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/></svg>,
  check: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round"><path d="m4 12.5 5 5L20 6.5"/></svg>,
  download: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><path d="M12 3v12M6 10l6 6 6-6M4 21h16"/></svg>,
  back: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M15 5l-7 7 7 7"/></svg>,
  chart: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><path d="M4 20V10M10 20V4M16 20v-7M22 20H2"/></svg>,
  lock: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><rect x="4" y="11" width="16" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/></svg>,
  calendar: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><rect x="3" y="5" width="18" height="16" rx="2"/><path d="M3 10h18M8 3v4M16 3v4"/></svg>,
  trash: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><path d="M4 7h16M9 7V4h6v3M6 7l1 14h10l1-14"/></svg>,
};

const PERMISSIONS: { id: keyof PermissionStates; bn: string; en: string; whyBn: string; whyEn: string }[] = [
  { id: 'mic', bn: 'Microphone', en: 'Microphone', whyBn: 'তোমার কথা শোনার জন্য', whyEn: 'To hear your voice' },
  { id: 'notifications', bn: 'Notification access', en: 'Notification access', whyBn: 'দরকারি notification note রাখতে', whyEn: 'To note important notifications' },
  { id: 'accessibility', bn: 'Accessibility', en: 'Accessibility', whyBn: 'Study/prayer lock আর app control-এর জন্য', whyEn: 'For study/prayer lock and app control' },
  { id: 'usage', bn: 'Usage access', en: 'Usage access', whyBn: 'কোন app কতক্ষণ ব্যবহার করলে জানতে', whyEn: 'To report app usage time' },
  { id: 'overlay', bn: 'Display over apps', en: 'Display over apps', whyBn: 'Lock screen আর call reminder দেখাতে', whyEn: 'For lock and call-style reminders' },
  { id: 'alarms', bn: 'Exact alarms', en: 'Exact alarms', whyBn: 'আজান আর reminder ঠিক সময়ে বাজাতে', whyEn: 'For azan and reminders on time' },
  { id: 'battery', bn: 'Battery exemption', en: 'Battery exemption', whyBn: 'Huawei যাতে Jarvis-কে ঘুম পাড়িয়ে না দেয়', whyEn: 'So Huawei does not kill Jarvis' },
  { id: 'media', bn: 'Photos & media', en: 'Photos & media', whyBn: 'Gallery organize করার জন্য', whyEn: 'To organize your gallery' },
  { id: 'location', bn: 'Location', en: 'Location', whyBn: 'নামাজের সময় হিসাবের জন্য', whyEn: 'For prayer time calculation' },
  { id: 'camera', bn: 'Camera', en: 'Camera', whyBn: 'ছবি তোলা আর screenshot বোঝার জন্য', whyEn: 'For photos and screenshot help' },
];

function greeting(lang: Lang): string {
  const h = new Date().getHours();
  if (lang === 'en') return h < 5 ? 'Still up, boss?' : h < 12 ? 'Good morning, boss' : h < 17 ? 'Good afternoon, boss' : 'Good evening, boss';
  return h < 5 ? 'এত রাতে জেগে আছো বস?' : h < 12 ? 'সুপ্রভাত বস' : h < 16 ? 'শুভ দুপুর বস' : h < 19 ? 'শুভ বিকাল বস' : 'শুভ সন্ধ্যা বস';
}
const gb = (bytes: number) => `${(bytes / 1e9).toFixed(1)} GB`;
const mb = (bytes: number) => bytes >= 1e9 ? gb(bytes) : `${(bytes / 1e6).toFixed(0)} MB`;
const dur = (ms: number, bn: boolean) => {
  const min = Math.round(ms / 60000);
  if (min < 60) return bn ? `${min} মিনিট` : `${min}m`;
  return bn ? `${Math.floor(min / 60)} ঘণ্টা ${min % 60} মিনিট` : `${Math.floor(min / 60)}h ${min % 60}m`;
};

export default function App() {
  const [tab, setTab] = useState<Tab>('home');
  const [sub, setSub] = useState<Sub>(null);
  const [settings, setSettings] = useStoredState<Settings>('jarvis.settings.v1', DEFAULT_SETTINGS);
  const [history, setHistory] = useStoredState<HistoryEntry[]>('jarvis.history.v1', []);
  const [reminders, setReminders] = useStoredState<Reminder[]>('jarvis.reminders.v1', []);
  const [prayerLog, setPrayerLog] = useStoredState<PrayerLog>('jarvis.prayerlog.v1', {});
  const [recycleBin, setRecycleBin] = useStoredState<{ name: string; path: string; size: number; at: number }[]>('jarvis.recyclebin.v1', []);
  const [input, setInput] = useState('');
  const [reply, setReply] = useState('');
  const [listening, setListening] = useState(false);
  const [perms, setPerms] = useState<PermissionStates | null>(null);
  const [status, setStatus] = useState<DeviceStatus | null>(null);
  const [torchOn, setTorchOn] = useState(false);
  const [modelFiles, setModelFiles] = useState<Record<string, number>>({});
  const [downloading, setDownloading] = useState<Record<string, number>>({});
  const [usage, setUsage] = useState<UsageApp[] | null>(null);
  const [scan, setScan] = useState<StorageScan | null>(null);
  const [scanning, setScanning] = useState(false);
  const [notifs, setNotifs] = useState<NotificationItem[]>([]);
  const [focus, setFocus] = useState<FocusState | null>(null);
  const [heartbeatOk, setHeartbeatOk] = useState<boolean | null>(null);
  const [pairUrl, setPairUrl] = useState(getBackendUrl());
  const [pairToken, setPairToken] = useState(getDeviceToken());
  const [pairMsg, setPairMsg] = useState('');
  const [historyQuery, setHistoryQuery] = useState('');
  const [usageDays, setUsageDays] = useState(1);
  const [network, setNetwork] = useState<NetworkUsage | null>(null);
  const [contacts, setContacts] = useState<Contact[]>([]);
  const [installed, setInstalled] = useState<InstalledApp[]>([]);
  const [drafts, setDrafts] = useStoredState<{ id: string; text: string; at: number; source: 'slm' | 'Muse' }[]>('jarvis.drafts.v1', []);
  const [showCallScreen, setShowCallScreen] = useState(false);
  const [newReminderText, setNewReminderText] = useState('');
  const [newReminderAt, setNewReminderAt] = useState('');
  const recognitionRef = useRef<{ stop: () => void } | null>(null);

  const lang = settings.language;
  const bn = lang === 'bn';
  const themeClass = settings.theme === 'system' ? '' : `theme-${settings.theme}`;

  const refreshPerms = useCallback(async () => setPerms(await getPermissionStates()), []);
  const refreshStatus = useCallback(async () => setStatus(await getDeviceStatus()), []);
  const refreshModels = useCallback(async () => {
    const files = await listModelFiles();
    setModelFiles(Object.fromEntries(files.map((f) => [f.file, f.bytes])));
  }, []);
  const refreshFocus = useCallback(async () => setFocus(await getFocusState()), []);

  // Backend: heartbeat, outbox flush, pending Muse commands.
  const backendSync = useCallback(async () => {
    if (!backendConfigured()) { setHeartbeatOk(false); return; }
    const s = await getDeviceStatus();
    const ok = await sendHeartbeat({
      battery: s?.batteryPercent, charging: s?.charging,
      storage_free_gb: s ? Number((s.storageFreeBytes / 1e9).toFixed(2)) : undefined,
      network: s?.network, app_version: '11',
    });
    setHeartbeatOk(ok);
    await flushOutbox();
    const commands = await fetchPendingCommands();
    for (const cmd of commands) {
      let done = false;
      try {
        if (cmd.type === 'speak') { speak(String(cmd.params?.text ?? ''), 'bn'); done = true; }
        else if (cmd.type === 'open_app') done = await openApp(String(cmd.params?.app ?? ''));
        else if (cmd.type === 'torch') done = await setTorch(Boolean(cmd.params?.on));
        else if (cmd.type === 'get_battery' || cmd.type === 'get_storage') done = true;
      } catch { done = false; }
      await postCommandResult(cmd.id, done ? 'done' : 'failed');
    }
  }, []);

  useEffect(() => {
    // First launch: auto-open permission wizard + system runtime dialogs
    // (mic/camera/location/contacts/phone/media), like other apps.
    // Special permissions stay guided buttons in the wizard.
    if (isNative && !localStorage.getItem('jarvis-perm-wizard-done')) {
      localStorage.setItem('jarvis-perm-wizard-done', '1');
      setSub('permissions');
      setTimeout(() => {
        void Promise.resolve()
          .then(() => setTimeout(() => void refreshPerms(), 800))
          .catch(() => undefined);
      }, 600);
    }
    setTimeout(()=>{ void refreshPerms(); void refreshStatus(); void refreshModels(); void refreshFocus(); void backendSync(); },1500);
    // History retention: 30 days.
    setHistory((h) => h.filter((x) => Date.now() - x.at < 30 * 24 * 3600 * 1000));
    const onFocus = () => { void refreshPerms(); void refreshStatus(); void refreshFocus(); };
    window.addEventListener('focus', onFocus);
    document.addEventListener('visibilitychange', onFocus);
    return () => {
      window.removeEventListener('focus', onFocus);
      document.removeEventListener('visibilitychange', onFocus);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    if (sub === 'usage') {
      void getUsageReport(usageDays).then(setUsage);
      void getNetworkUsage(usageDays).then(setNetwork);
      void getContacts().then(setContacts);
    }
    if (sub === 'notifications') void getNotifications().then(setNotifs);
  }, [sub]);

  const prayers = useMemo(
    () => prayerTimes(new Date(), settings.lat, settings.lng),
    [settings.lat, settings.lng],
  );
  const upcoming = useMemo(
    () => nextPrayer(new Date(), settings.lat, settings.lng),
    [settings.lat, settings.lng],
  );
  const grantedCount = perms ? Object.values(perms).filter(Boolean).length : 0;
  const todayKey = dateKey();
  const todayScore = dayScore(prayerLog, todayKey);

  function say(text: string, replyLang: Lang) {
    setReply(text);
    if (settings.voiceReply) speak(text, replyLang);
  }
  function log(text: string, route: HistoryEntry['route']) {
    setHistory((h) => [{ id: crypto.randomUUID(), at: Date.now(), text, route }, ...h].slice(0, 500));
  }

  async function addReminder(text: string, fireAt: number) {
    const alarmId = Math.floor(Math.random() * 1_000_000) + 1;
    const reminder: Reminder = {
      id: crypto.randomUUID(), text, at: Date.now(), fireAt, done: false, alarmId,
    };
    setReminders((r) => [reminder, ...r].slice(0, 100));
    if (fireAt > Date.now()) {
      await scheduleReminder(alarmId, 'Jarvis reminder', text, fireAt);
    }
    return reminder;
  }

  async function runCommand(rawText: string) {
    const clean = rawText.trim();
    if (!clean) return;
    if (settings.killSwitch) {
      say(bn ? 'Kill switch চালু আছে বস — কোনো command চালাবো না। Settings থেকে বন্ধ করো।'
             : 'Kill switch is on, boss — executing nothing.', lang);
      log(clean, 'queued');
      return;
    }
    setInput('');
    const intent = matchIntent(clean);
    const rbn = intent.language === 'bn';

    if (!shouldEscalate(intent)) {
      let text = '';
      if (intent.kind === 'open_app') {
        const ok = await openApp(intent.slots.app);
        text = ok
          ? (rbn ? `${intent.slots.app} খুলছি বস।` : `Opening ${intent.slots.app}, boss.`)
          : (rbn ? `${intent.slots.app} খুলতে পারলাম না বস — app-টা আছে তো?` : `Could not open ${intent.slots.app}, boss.`);
      } else if (intent.kind === 'torch') {
        const on = intent.slots.state !== 'off';
        const ok = await setTorch(on);
        if (ok) setTorchOn(on);
        text = ok
          ? (on ? (rbn ? 'টর্চ জ্বালালাম বস।' : 'Torch on, boss.') : (rbn ? 'টর্চ বন্ধ করলাম।' : 'Torch off.'))
          : (rbn ? 'টর্চ জ্বালাতে পারলাম না বস।' : 'Torch failed, boss.');
      } else if (intent.kind === 'status') {
        const s = await getDeviceStatus();
        setStatus(s);
        text = s
          ? (rbn
              ? `ব্যাটারি ${s.batteryPercent}%${s.charging ? ', charge হচ্ছে' : ''}। Storage খালি ${gb(s.storageFreeBytes)}। Network ${s.network}।`
              : `Battery ${s.batteryPercent}%${s.charging ? ', charging' : ''}. ${gb(s.storageFreeBytes)} free. Network ${s.network}.`)
          : (rbn ? 'Phone status পাচ্ছি না বস।' : 'No device status, boss.');
      } else if (intent.kind === 'prayer_time') {
        text = rbn
          ? `পরের নামাজ ${upcoming.bn}, ${formatMinutes(upcoming.minutes, 'bn')}${upcoming.tomorrow ? ' (আগামীকাল)' : ''}।`
          : `Next prayer is ${upcoming.en} at ${formatMinutes(upcoming.minutes, 'en')}${upcoming.tomorrow ? ' tomorrow' : ''}.`;
      } else if (intent.kind === 'reminder') {
        await addReminder(clean, 0);
        text = rbn ? 'Note করে রাখলাম বস। সময় দিলে alarm-ও বাজাবো।' : 'Noted, boss.';
      } else {
        text = rbn ? 'হয়ে গেছে বস।' : 'Done, boss.';
      }
      say(text, intent.language);
      log(clean, 'reflex');
      return;
    }

    say(settings.phraseAck || acknowledgement(intent.language), intent.language);
    const result = await escalateToClaude({
      text: clean, language: intent.language,
      context: { language: intent.language, replyLanguage: intent.language },
    });
    log(clean, result.queued ? 'queued' : 'Muse');
    if (result.queued) {
      setDrafts((d) => [{ id: crypto.randomUUID(), text: clean, at: Date.now(), source: 'slm' as const }, ...d].slice(0, 20));
    }
    if (!result.queued && result.id) {
      const answer = await pollEscalationAnswer(result.id);
      if (answer?.answer_text) say(answer.answer_text, intent.language);
    }
  }

  function toggleVoice() {
    if (listening) { recognitionRef.current?.stop(); setListening(false); return; }
    const w = window as unknown as Record<string, unknown>;
    const Ctor = (w.SpeechRecognition ?? w.webkitSpeechRecognition) as
      | (new () => {
          lang: string; interimResults: boolean;
          onresult: ((e: { results: { [i: number]: { [j: number]: { transcript: string } } } }) => void) | null;
          onend: (() => void) | null; onerror: (() => void) | null;
          start: () => void; stop: () => void;
        }) | undefined;
    if (!Ctor) {
      say(bn ? 'Voice input model download হলে চালু হবে বস। আপাতত লিখে দাও।'
             : 'Voice input comes with the STT model, boss. Type for now.', lang);
      return;
    }
    const rec = new Ctor();
    rec.lang = 'bn-BD'; rec.interimResults = false;
    rec.onresult = (e) => { void runCommand(e.results[0][0].transcript); };
    rec.onend = () => setListening(false);
    rec.onerror = () => setListening(false);
    recognitionRef.current = rec;
    setListening(true);
    rec.start();
  }

  function setPrayerStatus(id: PrayerId, statusValue: PrayerStatus) {
    setPrayerLog((logState) => ({
      ...logState,
      [todayKey]: { ...(logState[todayKey] ?? {}), [id]: statusValue },
    }));
  }

  async function startLock(untilMillis: number) {
    const ok = await setFocusLock(untilMillis, packagesFor(settings.focusBlockedApps));
    await refreshFocus();
    say(ok || !isNative
      ? (bn ? `Focus lock চালু বস — ${minutesLeft(untilMillis)} মিনিট।` : `Focus lock on, boss — ${minutesLeft(untilMillis)} minutes.`)
      : (bn ? 'Lock চালু করতে পারলাম না বস।' : 'Could not start lock, boss.'), lang);
  }

  const quickActions = [
    { icon: I.fb, label: bn ? 'Facebook খোলো' : 'Open Facebook', run: () => void runCommand('Facebook খোলো') },
    { icon: I.torch, label: torchOn ? (bn ? 'টর্চ বন্ধ' : 'Torch off') : (bn ? 'টর্চ জ্বালাও' : 'Torch on'), run: () => void runCommand(torchOn ? 'টর্চ বন্ধ করো' : 'টর্চ জ্বালাও') },
    { icon: I.battery, label: bn ? 'Phone status' : 'Phone status', run: () => void runCommand('ব্যাটারি কত পার্সেন্ট') },
    { icon: I.bell, label: bn ? 'Reminder' : 'Reminder', run: () => setSub('schedule') },
    { icon: I.moon, label: bn ? 'নামাজ' : 'Prayer', run: () => setTab('prayer') },
    { icon: I.folder, label: bn ? 'Organize' : 'Organize', run: () => setSub('organizer') },
  ];

  const menuItems: { id: Exclude<Sub, null>; icon: React.ReactNode; label: string; subLabel: string }[] = [
    { id: 'schedule', icon: I.calendar, label: bn ? 'Schedule ও reminder' : 'Schedule & reminders', subLabel: bn ? `${reminders.filter((r) => !r.done).length}টা বাকি` : `${reminders.filter((r) => !r.done).length} pending` },
    { id: 'usage', icon: I.chart, label: bn ? 'Usage report' : 'Usage report', subLabel: bn ? 'কোন app কতক্ষণ' : 'Screen time by app' },
    { id: 'organizer', icon: I.folder, label: bn ? 'Phone organizer' : 'Phone organizer', subLabel: bn ? 'বড় file, duplicate, recycle bin' : 'Large files, duplicates, bin' },
    { id: 'notifications', icon: I.bell, label: bn ? 'Notification digest' : 'Notification digest', subLabel: bn ? 'শেষ notification গুলো' : 'Recent notifications' },
    { id: 'permissions', icon: I.shield, label: 'Permissions', subLabel: `${grantedCount}/${PERMISSIONS.length} ${bn ? 'দেওয়া' : 'granted'}` },
    { id: 'models', icon: I.cpu, label: 'Models', subLabel: `${Object.keys(modelFiles).length}/${MODEL_MANIFEST.length} ${bn ? 'download করা' : 'downloaded'}` },
  ];

  const tabs: { id: Tab; icon: React.ReactNode; label: string }[] = [
    { id: 'home', icon: I.home, label: bn ? 'হোম' : 'Home' },
    { id: 'prayer', icon: I.moon, label: bn ? 'নামাজ' : 'Prayer' },
    { id: 'focus', icon: I.lock, label: 'Focus' },
    { id: 'history', icon: I.history, label: 'History' },
    { id: 'settings', icon: I.gear, label: 'Settings' },
  ];

  const lockActive = focus !== null && focus.lockUntil > Date.now();
  const passActive = focus !== null && focus.passUntil > Date.now();

  return (
    <div className={`app ${themeClass}`}>
      <header className="topbar">
        <div className="wordmark"><span className="wordmark-dot" />Jarvis</div>
        <button className="lang" onClick={() => setSettings({ ...settings, language: bn ? 'en' : 'bn' })}>
          {bn ? 'EN' : 'বাংলা'}
        </button>
      </header>

      <main className="content">
        {sub !== null && (
          <button className="back-btn" onClick={() => setSub(null)}>{I.back}{bn ? 'ফিরে যাও' : 'Back'}</button>
        )}

        {sub === null && tab === 'home' && (
          <section className="home">
            <p className="date-line">
              {new Date().toLocaleDateString(bn ? 'bn-BD' : 'en-GB', { weekday: 'long', day: 'numeric', month: 'long' })}
            </p>
            <h1>{greeting(lang)}</h1>
            <button className={`orb ${listening ? 'listening' : ''}`} aria-label="Talk to Jarvis" onClick={toggleVoice}>
              <span className="orb-ring" /><span className="orb-core">{I.mic}</span>
            </button>
            <p className="hint">
              {reply || (listening
                ? (bn ? 'শুনছি বস…' : 'Listening, boss…')
                : (bn ? '“Jarvis, Facebook খোলো” — বলো বা লিখে দাও' : '“Jarvis, open Facebook” — speak or type'))}
            </p>
            <form className="composer" onSubmit={(e) => { e.preventDefault(); void runCommand(input); }}>
              <input value={input} onChange={(e) => setInput(e.target.value)}
                placeholder={bn ? 'Jarvis-কে বলো…' : 'Tell Jarvis…'} aria-label="Command" />
              <button type="submit" disabled={!input.trim()} aria-label="Send">{I.send}</button>
            </form>

            <div className="card prayer-card">
              <div className="card-head">
                <span>{bn ? 'নামাজ' : 'Prayer'}</span>
                <span className="muted small">{settings.locationLabel} · {bn ? 'হানাফি' : 'Hanafi'} · {todayScore.done}/5 {bn ? 'আজ' : 'today'}</span>
              </div>
              <div className="next-prayer">
                <div>
                  <div className="muted small">{bn ? 'পরের নামাজ' : 'Next prayer'}{upcoming.tomorrow ? (bn ? ' (আগামীকাল)' : ' (tomorrow)') : ''}</div>
                  <div className="next-prayer-name">{bn ? upcoming.bn : upcoming.en}</div>
                </div>
                <div className="next-prayer-time">{formatMinutes(upcoming.minutes, lang)}</div>
              </div>
              <div className="prayer-strip">
                {prayers.filter((p) => p.id !== 'sunrise').map((p) => (
                  <div key={p.id} className={`prayer-cell ${p.id === upcoming.id && !upcoming.tomorrow ? 'active' : ''}`}>
                    <span>{bn ? p.bn : p.en}</span>
                    <strong>{formatMinutes(p.minutes, lang).replace(/^(সকাল|দুপুর|বিকাল|রাত) /, '')}</strong>
                  </div>
                ))}
              </div>
            </div>

            <div className="quick-grid">
              {quickActions.map((a) => (
                <button key={a.label} className="quick" onClick={a.run}>
                  <span className="quick-icon">{a.icon}</span><span>{a.label}</span>
                </button>
              ))}
            </div>

            <div className="card">
              <div className="card-head">
                <span>{bn ? 'আজ' : 'Today'}</span>
                {status && <span className="muted small">{status.batteryPercent}% · {gb(status.storageFreeBytes)} {bn ? 'খালি' : 'free'} · {status.network}</span>}
              </div>
              {reminders.filter((r) => !r.done).length === 0 ? (
                <p className="muted card-empty">{bn ? 'আজ আর কোনো reminder নেই।' : 'No reminders for today.'}</p>
              ) : (
                <ul className="list">
                  {reminders.filter((r) => !r.done).slice(0, 5).map((r) => (
                    <li key={r.id} className="list-row">
                      <div>
                        <div>{r.text}</div>
                        {r.fireAt > 0 && <div className="muted small">{new Date(r.fireAt).toLocaleString(bn ? 'bn-BD' : 'en-GB')}</div>}
                      </div>
                      <button className="chip" onClick={() => setReminders((all) => all.map((x) => x.id === r.id ? { ...x, done: true } : x))}>
                        {bn ? 'হয়ে গেছে' : 'Done'}
                      </button>
                    </li>
                  ))}
                </ul>
              )}
              {lockActive && (
                <p className="notice" style={{ marginTop: 12 }}>
                  {bn ? `Focus lock চলছে — আর ${minutesLeft(focus.lockUntil)} মিনিট${passActive ? `, emergency pass ${minutesLeft(focus.passUntil)} মিনিট` : ''}।`
                      : `Focus lock active — ${minutesLeft(focus.lockUntil)} min left.`}
                </p>
              )}
              {isNative && grantedCount < PERMISSIONS.length && (
                <button className="setup-banner" onClick={() => setSub('permissions')}>
                  <span>{I.shield}</span>
                  <span>{bn ? `Setup বাকি আছে — ${grantedCount}/${PERMISSIONS.length} permission দেওয়া`
                            : `Setup incomplete — ${grantedCount}/${PERMISSIONS.length} permissions granted`}</span>
                </button>
              )}
            </div>

            <div className="card flush menu-card">
              <ul className="list">
                {menuItems.map((m) => (
                  <li key={m.id}>
                    <button className="menu-row" onClick={() => setSub(m.id)}>
                      <span className="quick-icon">{m.icon}</span>
                      <span className="menu-text">
                        <span>{m.label}</span>
                        <span className="muted small">{m.subLabel}</span>
                      </span>
                      <span className="menu-chevron">›</span>
                    </button>
                  </li>
                ))}
              </ul>
            </div>

            <div className="card">
              <div className="card-head"><span>Muse {bn ? 'সংযোগ' : 'connection'}</span></div>
              <p className="muted card-empty">
                {!backendConfigured()
                  ? (bn ? 'Backend setup lagbe — Supabase connection এখনো pair করা হয়নি। Command queue-তে জমছে।'
                        : 'Backend setup needed — not paired yet. Commands are queueing.')
                  : heartbeatOk
                    ? (bn ? 'Connected — Muse তোমার phone দেখতে পাচ্ছে।' : 'Connected — Muse can see your phone.')
                    : (bn ? 'Pair করা আছে, কিন্তু এখন পৌঁছানো যাচ্ছে না।' : 'Paired, but unreachable right now.')}
                {readOutbox().length > 0 && ` ${bn ? `Queue-তে ${readOutbox().length}টা command।` : `${readOutbox().length} queued.`}`}
              </p>
              <button className="chip" style={{ marginTop: 10 }} onClick={() => void backendSync()}>
                {bn ? 'আবার check করো' : 'Check again'}
              </button>
            </div>
          </section>
        )}

        {sub === null && tab === 'prayer' && (
          <section>
            <h1 className="page-title">{bn ? 'নামাজ' : 'Prayer'}</h1>
            <p className="muted page-sub">
              {settings.locationLabel} · {bn ? 'হানাফি আসর · offline হিসাব' : 'Hanafi Asr · offline calc'} ·
              {' '}{bn ? `আজ ${todayScore.done}/5 · streak ${prayerStreak(prayerLog)} দিন · কাযা বাকি ${qazaOwed(prayerLog)}টা`
                      : `Today ${todayScore.done}/5 · streak ${prayerStreak(prayerLog)}d · qaza owed ${qazaOwed(prayerLog)}`}
            </p>
            <div className="card flush">
              <ul className="list">
                {prayers.map((p) => {
                  const isPrayer = (PRAYER_IDS as string[]).includes(p.id);
                  const st = isPrayer ? prayerLog[todayKey]?.[p.id as PrayerId] : undefined;
                  return (
                    <li key={p.id} className="list-row prayer-row">
                      <div>
                        <div className={p.id === upcoming.id && !upcoming.tomorrow ? 'prayer-now' : ''}>
                          {bn ? p.bn : p.en}
                        </div>
                        <div className="muted small">{formatMinutes(p.minutes, lang)}</div>
                      </div>
                      {isPrayer && (
                        <div className="status-btns">
                          {(['prayed', 'late', 'missed'] as PrayerStatus[]).map((sv) => (
                            <button key={sv}
                              className={st === sv ? 'status-btn active' : 'status-btn'}
                              onClick={() => setPrayerStatus(p.id as PrayerId, sv)}>
                              {sv === 'prayed' ? (bn ? 'পড়েছি' : 'Prayed')
                                : sv === 'late' ? (bn ? 'দেরি' : 'Late')
                                : (bn ? 'কাযা' : 'Missed')}
                            </button>
                          ))}
                        </div>
                      )}
                    </li>
                  );
                })}
              </ul>
            </div>

            <h2 className="section-label">{bn ? 'গত ৭ দিন' : 'Last 7 days'}</h2>
            <div className="card">
              <div className="week-strip">
                {lastNDays(7).map((key) => {
                  const score = dayScore(prayerLog, key);
                  return (
                    <div key={key} className="week-cell">
                      <span className="muted small">{key.slice(8)}</span>
                      <strong className={score.done === 5 ? 'full-day' : ''}>{score.done}/5</strong>
                    </div>
                  );
                })}
              </div>
              {qazaOwed(prayerLog) > 0 && (
                <button className="chip primary" style={{ marginTop: 14 }}
                  onClick={() => {
                    // Mark the oldest missed prayer as made up.
                    const next = { ...prayerLog };
                    outer: for (const key of Object.keys(next).sort()) {
                      for (const id of PRAYER_IDS) {
                        if (next[key]?.[id] === 'missed') {
                          next[key] = { ...next[key], [id]: 'qaza-done' };
                          break outer;
                        }
                      }
                    }
                    setPrayerLog(next);
                  }}>
                  {bn ? 'একটা কাযা আদায় করলাম' : 'I made up one qaza'}
                </button>
              )}
            </div>

            <h2 className="section-label">{bn ? 'আজান ও reminder' : 'Azan & reminders'}</h2>
            <div className="card flush">
              <ul className="list">
                <li className="list-row">
                  <div><div>{bn ? 'আজান বাজবে' : 'Play azan'}</div>
                  <div className="muted small">{bn ? 'নামাজের সময়ে একবার' : 'Once at prayer time'}</div></div>
                  <button className={settings.azanEnabled ? 'switch on' : 'switch'} aria-label="Azan"
                    onClick={() => setSettings({ ...settings, azanEnabled: !settings.azanEnabled })}><span /></button>
                </li>
                <li className="list-row">
                  <span>{bn ? 'আজানের ringtone' : 'Azan ringtone'}</span>
                  <input className="text-input" value={settings.azanRingtone}
                    onChange={(e) => setSettings({ ...settings, azanRingtone: e.target.value })} />
                </li>
                <li className="list-row">
                  <div><div>{bn ? 'Reminder ব্যবধান' : 'Reminder interval'}</div>
                  <div className="muted small">{bn ? 'OK না বললে কত মিনিট পরপর' : 'Minutes between nudges'}</div></div>
                  <input type="number" min={1} max={30} value={settings.prayerReminderIntervalMin}
                    onChange={(e) => setSettings({ ...settings, prayerReminderIntervalMin: Number(e.target.value) })} />
                </li>
                <li className="list-row">
                  <div><div>{bn ? 'সর্বোচ্চ reminder' : 'Max reminders'}</div>
                  <div className="muted small">{bn ? 'এরপর চুপ, কাযা হিসেবে note' : 'Then quiet, logged as qaza'}</div></div>
                  <input type="number" min={1} max={20} value={settings.prayerReminderMaxCount}
                    onChange={(e) => setSettings({ ...settings, prayerReminderMaxCount: Number(e.target.value) })} />
                </li>
                <li className="list-row">
                  <div><div>{bn ? 'ফজরে কড়াকড়ি' : 'Strict Fajr'}</div>
                  <div className="muted small">{bn ? 'ঘুম থেকে তোলার জন্য বাড়তি চেষ্টা' : 'Extra effort to wake you'}</div></div>
                  <button className={settings.fajrStrict ? 'switch on' : 'switch'} aria-label="Strict Fajr"
                    onClick={() => setSettings({ ...settings, fajrStrict: !settings.fajrStrict })}><span /></button>
                </li>
                <li className="list-row">
                  <div><div>{bn ? 'নামাজের সময় lock' : 'Prayer-time lock'}</div>
                  <div className="muted small">{bn ? 'নামাজের window-তে distracting app বন্ধ' : 'Blocks distracting apps at prayer'}</div></div>
                  <button className={settings.prayerLock ? 'switch on' : 'switch'} aria-label="Prayer lock"
                    onClick={() => setSettings({ ...settings, prayerLock: !settings.prayerLock })}><span /></button>
                </li>
                <li className="list-row">
                  <span>{bn ? 'Location' : 'Location'}</span>
                  <button className="chip" onClick={() => {
                    void getNativeLocation().then((loc) => {
                      if (loc) {
                        setSettings({ ...settings, lat: loc.lat, lng: loc.lng, locationLabel: bn ? 'GPS location' : 'GPS location' });
                        say(bn ? 'Location update হলো বস, নামাজের সময় নতুন করে হিসাব হলো।' : 'Location updated, boss.', lang);
                      } else {
                        say(bn ? 'GPS location পাইনি বস — location permission দাও। ঢাকার হিসাবই চলছে।'
                               : 'No GPS yet, boss — grant location. Using Dhaka.', lang);
                      }
                    });
                  }}>
                    {settings.locationLabel} · {bn ? 'GPS নাও' : 'Use GPS'}
                  </button>
                </li>
              </ul>
            </div>
            <p className="muted small" style={{ marginTop: 12 }}>
              {bn ? 'সপ্তাহে একবার Muse দিয়ে সময় যাচাই হবে — setup lagbe (backend pair হলে)।'
                  : 'Weekly verification via Muse — setup needed (after backend pairing).'}
            </p>
          </section>
        )}

        {sub === null && tab === 'focus' && (
          <section>
            <h1 className="page-title">Focus lock</h1>
            <p className="muted page-sub">
              {lockActive
                ? (bn ? `Lock চলছে — আর ${minutesLeft(focus.lockUntil)} মিনিট${passActive ? ` · emergency pass ${minutesLeft(focus.passUntil)} মিনিট` : ''}।`
                      : `Lock active — ${minutesLeft(focus.lockUntil)} min left.`)
                : (bn ? 'পড়া আর নামাজের সময় distracting app বন্ধ থাকবে।' : 'Distracting apps stay blocked during study and prayer.')}
            </p>
            {!perms?.accessibility && isNative && (
              <p className="notice">
                {bn ? 'Lock কাজ করতে Accessibility permission লাগবে — setup lagbe।' : 'Accessibility permission needed — setup required.'}
                {' '}<button className="text-btn" onClick={() => setSub('permissions')}>{bn ? 'Permission দাও' : 'Grant it'}</button>
              </p>
            )}
            <div className="card">
              <div className="card-head"><span>{bn ? 'এখনই lock করো' : 'Lock now'}</span></div>
              <div className="btn-row">
                {[30, 60, 120].map((min) => (
                  <button key={min} className="chip primary"
                    onClick={() => void startLock(Date.now() + min * 60000)}>
                    {min} {bn ? 'মিনিট' : 'min'}
                  </button>
                ))}
                {lockActive && (
                  <button className="chip" onClick={() => void startLock(0)}>
                    {bn ? 'Lock বন্ধ' : 'Stop lock'}
                  </button>
                )}
              </div>
              {lockActive && !passActive && (
                <button className="chip" style={{ marginTop: 14 }}
                  onClick={() => {
                    void setEmergencyPass(settings.emergencyPassMinutes).then(() => refreshFocus());
                    say(bn ? `${settings.emergencyPassMinutes} মিনিটের emergency pass দিলাম বস। এরপর আর না এই session-এ।`
                           : `${settings.emergencyPassMinutes}-minute emergency pass, boss.`, lang);
                  }}>
                  {bn ? `Emergency pass (${settings.emergencyPassMinutes} মিনিট)` : `Emergency pass (${settings.emergencyPassMinutes} min)`}
                </button>
              )}
            </div>

            <h2 className="section-label">{bn ? 'Study schedule' : 'Study schedule'}</h2>
            <div className="card flush">
              <ul className="list">
                <li className="list-row">
                  <span>{bn ? 'শুরু' : 'Start'}</span>
                  <input type="time" className="text-input" value={settings.studyStart}
                    onChange={(e) => setSettings({ ...settings, studyStart: e.target.value })} />
                </li>
                <li className="list-row">
                  <span>{bn ? 'শেষ' : 'End'}</span>
                  <input type="time" className="text-input" value={settings.studyEnd}
                    onChange={(e) => setSettings({ ...settings, studyEnd: e.target.value })} />
                </li>
                <li className="list-row">
                  <div><div>Emergency pass</div>
                  <div className="muted small">{bn ? 'এক session-এ একবার (মিনিট)' : 'Once per session (minutes)'}</div></div>
                  <input type="number" min={1} max={15} value={settings.emergencyPassMinutes}
                    onChange={(e) => setSettings({ ...settings, emergencyPassMinutes: Number(e.target.value) })} />
                </li>
              </ul>
            </div>
            <button className="refresh-btn"
              onClick={() => void startLock(timeTodayOrTomorrow(settings.studyEnd))}>
              {bn ? `আজকের study lock (${settings.studyStart}–${settings.studyEnd}) চালু করো`
                  : `Start today's study lock (until ${settings.studyEnd})`}
            </button>

            <h2 className="section-label">{bn ? 'কোন app বন্ধ থাকবে' : 'Blocked apps'}</h2>
            <div className="card flush">
              <ul className="list">
                {FOCUS_APPS.map((app) => {
                  const on = settings.focusBlockedApps.includes(app.id);
                  return (
                    <li key={app.id} className="list-row">
                      <span>{app.label}</span>
                      <button className={on ? 'switch on' : 'switch'} aria-label={app.label}
                        onClick={() => setSettings({
                          ...settings,
                          focusBlockedApps: on
                            ? settings.focusBlockedApps.filter((x) => x !== app.id)
                            : [...settings.focusBlockedApps, app.id],
                        })}><span /></button>
                    </li>
                  );
                })}
              </ul>
            </div>
            <p className="muted small" style={{ marginTop: 12 }}>
              {bn ? 'Call আর দরকারি app কখনো বন্ধ হবে না। Protected routine Muse-এর অনুমতি ছাড়া বদলানো যাবে না — Settings-এ দেখো।'
                  : 'Calls and essentials are never blocked. Protected routine needs Muse approval — see Settings.'}
            </p>
          </section>
        )}

        {sub === null && tab === 'history' && (
          <section>
            <h1 className="page-title">History</h1>
            <p className="muted page-sub">{bn ? 'শেষ ৩০ দিনের command। এর আগেরগুলো নিজে থেকেই মুছে যায়।' : 'Last 30 days of commands.'}</p>
            <form className="composer" onSubmit={(e) => e.preventDefault()} style={{ marginBottom: 16 }}>
              <input value={historyQuery} onChange={(e) => setHistoryQuery(e.target.value)}
                placeholder={bn ? 'খুঁজো…' : 'Search…'} aria-label="Search history" />
            </form>
            {history.length === 0 && <p className="muted">{bn ? 'এখনো কোনো command হয়নি।' : 'No commands yet.'}</p>}
            <div className="card flush">
              <ul className="list">
                {history
                  .filter((h) => h.text.toLowerCase().includes(historyQuery.toLowerCase()))
                  .map((h) => (
                    <li key={h.id} className="list-row">
                      <div>
                        <div>{h.text}</div>
                        <div className="muted small">
                          {new Date(h.at).toLocaleString(bn ? 'bn-BD' : 'en-GB')} ·{' '}
                          {h.route === 'reflex' ? (bn ? 'সাথে সাথে হয়েছে' : 'Done instantly')
                            : h.route === 'Muse' ? (bn ? 'Muse-এর কাছে গেছে' : 'Sent to Muse')
                            : (bn ? 'Queue-তে আছে' : 'Queued')}
                        </div>
                      </div>
                      <span className={`route-dot ${h.route}`} />
                    </li>
                  ))}
              </ul>
            </div>
            {history.length > 0 && (
              <button className="refresh-btn" onClick={() => setHistory([])}>
                {bn ? 'History মুছে ফেলো' : 'Clear history'}
              </button>
            )}
          </section>
        )}

        {sub === 'schedule' && (
          <section>
            <h1 className="page-title">{bn ? 'Schedule ও reminder' : 'Schedule & reminders'}</h1>
            <p className="muted page-sub">
              {bn ? `সময় দিলে phone-এ alarm বাজবে। Schedule-এর ${settings.headsUpMinutes} মিনিট আগে Jarvis জানিয়ে দিবে।`
                  : `Timed reminders ring on your phone. Heads-up ${settings.headsUpMinutes} min before.`}
            </p>
            <div className="card">
              <input className="text-input wide" value={newReminderText}
                onChange={(e) => setNewReminderText(e.target.value)}
                placeholder={bn ? 'কী মনে করিয়ে দিবো?' : 'Remind me to…'} />
              <input type="datetime-local" className="text-input wide" value={newReminderAt}
                onChange={(e) => setNewReminderAt(e.target.value)} style={{ marginTop: 10 }} />
              <button className="chip primary" style={{ marginTop: 14 }} disabled={!newReminderText.trim()}
                onClick={() => {
                  const fireAt = newReminderAt ? new Date(newReminderAt).getTime() : 0;
                  void addReminder(newReminderText.trim(), fireAt);
                  if (fireAt > settings.headsUpMinutes * 60000) {
                    void scheduleReminder(
                      Math.floor(Math.random() * 1_000_000) + 1, 'Jarvis',
                      bn ? `বস, আর ${settings.headsUpMinutes} মিনিট: ${newReminderText.trim()}`
                         : `Boss, ${settings.headsUpMinutes} min left: ${newReminderText.trim()}`,
                      fireAt - settings.headsUpMinutes * 60000,
                    );
                  }
                  setNewReminderText(''); setNewReminderAt('');
                  say(bn ? 'Reminder set হলো বস।' : 'Reminder set, boss.', lang);
                }}>
                {bn ? 'Reminder দাও' : 'Add reminder'}
              </button>
            </div>
            <div className="card flush">
              <ul className="list">
                {reminders.length === 0 && (
                  <li className="list-row"><span className="muted">{bn ? 'কোনো reminder নেই।' : 'No reminders.'}</span></li>
                )}
                {reminders.map((r) => (
                  <li key={r.id} className="list-row">
                    <div>
                      <div className={r.done ? 'done-text' : ''}>{r.text}</div>
                      <div className="muted small">
                        {r.fireAt > 0 ? new Date(r.fireAt).toLocaleString(bn ? 'bn-BD' : 'en-GB') : (bn ? 'শুধু note' : 'Note only')}
                      </div>
                    </div>
                    <div className="btn-row">
                      {!r.done && (
                        <button className="chip" onClick={() => setReminders((all) => all.map((x) => x.id === r.id ? { ...x, done: true } : x))}>
                          {bn ? 'হয়ে গেছে' : 'Done'}
                        </button>
                      )}
                      <button className="chip" aria-label="Delete" onClick={() => {
                        if (r.alarmId) void cancelReminder(r.alarmId);
                        setReminders((all) => all.filter((x) => x.id !== r.id));
                      }}>{I.trash}</button>
                    </div>
                  </li>
                ))}
              </ul>
            </div>
            <p className="muted small" style={{ marginTop: 12 }}>
              {bn ? 'Muse আর calendar-এর সাথে sync — backend pair হলে চালু হবে (setup lagbe)।'
                  : 'Sync with Muse/calendar — after backend pairing (setup needed).'}
            </p>
          </section>
        )}

        {sub === 'usage' && (
          <section>
            <h1 className="page-title">{bn ? 'Phone management' : 'Phone management'}</h1>
            <p className="muted page-sub">{bn ? 'Battery, storage, data আর app usage — সব এক জায়গায়।' : 'Battery, storage, data and app usage.'}</p>
            <div className="segmented" style={{ marginBottom: 16 }}>
              {[1, 7].map((d) => (
                <button key={d} className={usageDays === d ? 'seg active' : 'seg'}
                  onClick={() => {
                    setUsageDays(d);
                    void getUsageReport(d).then(setUsage);
                    void getNetworkUsage(d).then(setNetwork);
                  }}>
                  {d === 1 ? (bn ? 'আজ' : 'Today') : (bn ? '৭ দিন' : '7 days')}
                </button>
              ))}
            </div>
            <div className="stat-grid">
              <div className="stat-card">
                <span className="muted small">Battery</span>
                <strong>{status ? `${status.batteryPercent}%` : '—'}</strong>
                <span className="muted small">{status?.charging ? (bn ? 'charge হচ্ছে' : 'charging') : (bn ? 'charge হচ্ছে না' : 'not charging')}</span>
              </div>
              <div className="stat-card">
                <span className="muted small">Storage</span>
                <strong>{status ? gb(status.storageFreeBytes) : '—'}</strong>
                <span className="muted small">{bn ? 'খালি' : 'free'} / {status ? gb(status.storageTotalBytes) : '—'}</span>
              </div>
              <div className="stat-card">
                <span className="muted small">Wi-Fi data</span>
                <strong>{network ? mb(network.wifiBytes) : '—'}</strong>
                <span className="muted small">{usageDays === 1 ? (bn ? 'আজ' : 'today') : (bn ? '৭ দিনে' : '7 days')}</span>
              </div>
              <div className="stat-card">
                <span className="muted small">Mobile data</span>
                <strong>{network ? mb(network.mobileBytes) : '—'}</strong>
                <span className="muted small">{status?.network ?? ''}</span>
              </div>
            </div>
            {!perms?.usage && isNative && (
              <p className="notice" style={{ marginTop: 16 }}>
                {bn ? 'Usage আর data report-এর জন্য Usage access লাগবে — setup lagbe।' : 'Usage access needed — setup required.'}
                {' '}<button className="text-btn" onClick={() => setSub('permissions')}>{bn ? 'Permission দাও' : 'Grant it'}</button>
              </p>
            )}
            <h2 className="section-label">{bn ? 'কোন app কতক্ষণ' : 'App usage time'}</h2>
            <div className="card flush">
              <ul className="list">
                {(usage ?? []).length === 0 && (
                  <li className="list-row"><span className="muted">{bn ? 'Data পাওয়া যায়নি — usage access দাও।' : 'No data — grant usage access.'}</span></li>
                )}
                {(usage ?? []).slice(0, 15).map((u) => {
                  const max = usage?.[0]?.foregroundMs || 1;
                  const data = network?.perApp.find((x) => x.package === u.package);
                  return (
                    <li key={u.package} className="usage-row">
                      <div className="usage-head">
                        <span>{u.label}</span>
                        <span className="muted small">
                          {dur(u.foregroundMs, bn)}{data ? ` · ${mb(data.bytes)}` : ''}
                        </span>
                      </div>
                      <div className="progress-track">
                        <div className="progress-fill" style={{ width: `${Math.max(2, (u.foregroundMs / max) * 100)}%` }} />
                      </div>
                    </li>
                  );
                })}
              </ul>
            </div>
            <h2 className="section-label">Contacts</h2>
            <div className="card flush">
              <ul className="list">
                {contacts.length === 0 && (
                  <li className="list-row">
                    <span className="muted">{bn ? 'Contacts দেখতে permission লাগবে।' : 'Contacts permission needed.'}</span>
                    <button className="chip" onClick={() => {
                      void requestPermission('contacts').then(() =>
                        setTimeout(() => void getContacts().then(setContacts), 800));
                    }}>{bn ? 'দাও' : 'Grant'}</button>
                  </li>
                )}
                {contacts.slice(0, 30).map((c) => (
                  <li key={c.name + c.number} className="list-row">
                    <div><div>{c.name}</div><div className="muted small">{c.number}</div></div>
                    <button className="chip" onClick={() => void callNumber(c.number)}>
                      {bn ? 'কল' : 'Call'}
                    </button>
                  </li>
                ))}
              </ul>
            </div>
          </section>
        )}

        {sub === 'organizer' && (
          <section>
            <h1 className="page-title">{bn ? 'Phone organizer' : 'Phone organizer'}</h1>
            <p className="muted page-sub">
              {bn ? 'কিছুই সরাসরি delete হবে না — আগে recycle bin, তুমি approve করলেই সরবে।'
                  : 'Nothing is deleted directly — recycle bin first, your approval moves it.'}
            </p>
            <button className="refresh-btn" disabled={scanning} onClick={() => {
              setScanning(true);
              void scanStorage().then((result) => { setScan(result); setScanning(false); });
              void getInstalledApps().then(setInstalled);
            }}>
              {scanning ? (bn ? 'Scan হচ্ছে…' : 'Scanning…') : (bn ? 'Phone scan করো' : 'Scan phone')}
            </button>
            {!perms?.media && isNative && (
              <p className="notice" style={{ marginTop: 14 }}>
                {bn ? 'Gallery scan-এর জন্য Photos & media permission লাগবে — setup lagbe।' : 'Media permission needed — setup required.'}
                {' '}<button className="text-btn" onClick={() => setSub('permissions')}>{bn ? 'Permission দাও' : 'Grant it'}</button>
              </p>
            )}
            {scan && (
              <>
                <div className="stat-grid" style={{ marginTop: 16 }}>
                  {Object.entries(scan.totals).map(([kind, t]) => (
                    <div key={kind} className="stat-card">
                      <span className="muted small">{kind}</span>
                      <strong>{mb(t.bytes)}</strong>
                      <span className="muted small">{t.count} {bn ? 'টা file' : 'files'}</span>
                    </div>
                  ))}
                </div>
                <h2 className="section-label">{bn ? 'সবচেয়ে বড় file' : 'Largest files'}</h2>
                <div className="card flush">
                  <ul className="list">
                    {scan.largeFiles.slice(0, 10).map((f) => (
                      <li key={f.path} className="list-row">
                        <div className="file-cell"><div>{f.name}</div>
                        <div className="muted small">{f.kind}</div></div>
                        <span className="muted">{mb(f.size)}</span>
                      </li>
                    ))}
                  </ul>
                </div>
                <h2 className="section-label">{bn ? 'Duplicate file' : 'Duplicates'}</h2>
                <div className="card flush">
                  <ul className="list">
                    {scan.duplicates.length === 0 && (
                      <li className="list-row"><span className="muted">{bn ? 'Duplicate পাওয়া যায়নি।' : 'No duplicates found.'}</span></li>
                    )}
                    {scan.duplicates.map((d) => (
                      <li key={d.name + d.size} className="list-row">
                        <div className="file-cell">
                          <div>{d.name}</div>
                          <div className="muted small">{d.count} {bn ? 'কপি' : 'copies'} · {mb(d.size)} {bn ? 'করে' : 'each'}</div>
                        </div>
                        <button className="chip" onClick={() => {
                          setRecycleBin((bin) => [
                            ...d.paths.slice(1).map((path) => ({ name: d.name, path, size: d.size, at: Date.now() })),
                            ...bin,
                          ]);
                          say(bn ? 'বাড়তি কপিগুলো recycle bin-এ রাখলাম বস। Delete হয়নি।'
                                 : 'Extra copies moved to recycle bin, boss. Not deleted.', lang);
                        }}>
                          {bn ? 'Bin-এ রাখো' : 'To bin'}
                        </button>
                      </li>
                    ))}
                  </ul>
                </div>
              </>
            )}
            <h2 className="section-label">{bn ? 'Recycle bin' : 'Recycle bin'}</h2>
            <div className="card flush">
              <ul className="list">
                {recycleBin.length === 0 && (
                  <li className="list-row"><span className="muted">{bn ? 'Bin খালি।' : 'Bin is empty.'}</span></li>
                )}
                {recycleBin.map((item, i) => (
                  <li key={item.path + i} className="list-row">
                    <div className="file-cell"><div>{item.name}</div>
                    <div className="muted small">{mb(item.size)}</div></div>
                    <button className="chip" onClick={() => setRecycleBin((bin) => bin.filter((_, j) => j !== i))}>
                      {bn ? 'ফেরত নাও' : 'Restore'}
                    </button>
                  </li>
                ))}
              </ul>
            </div>
            <p className="muted small" style={{ marginTop: 10 }}>
              {bn ? 'Bin থেকে আসল delete Muse-এর plan + তোমার approval ছাড়া হবে না।'
                  : 'Real deletion needs Muse plan + your approval.'}
            </p>
            {installed.length > 0 && (
              <>
                <h2 className="section-label">{bn ? 'অনেকদিন ব্যবহার হয়নি' : 'Unused apps'}</h2>
                <div className="card flush">
                  <ul className="list">
                    {installed
                      .filter((a) => a.lastUsed === 0 || Date.now() - a.lastUsed > 30 * 24 * 3600 * 1000)
                      .slice(0, 10)
                      .map((a) => (
                        <li key={a.package} className="list-row">
                          <span>{a.label}</span>
                          <span className="muted small">
                            {a.lastUsed === 0 ? (bn ? '৩০ দিনে খোলা হয়নি' : 'not opened in 30d')
                              : new Date(a.lastUsed).toLocaleDateString(bn ? 'bn-BD' : 'en-GB')}
                          </span>
                        </li>
                      ))}
                  </ul>
                </div>
              </>
            )}
          </section>
        )}

        {sub === 'notifications' && (
          <section>
            <h1 className="page-title">{bn ? 'Notification digest' : 'Notification digest'}</h1>
            <p className="muted page-sub">{bn ? 'শেষ ৫০টা notification, phone-এই থাকে।' : 'Last 50 notifications, stored on-device.'}</p>
            {!perms?.notifications && isNative && (
              <p className="notice">
                {bn ? 'Notification access দিলে এখানে digest আসবে — setup lagbe।' : 'Grant notification access — setup needed.'}
                {' '}<button className="text-btn" onClick={() => setSub('permissions')}>{bn ? 'Permission দাও' : 'Grant it'}</button>
              </p>
            )}
            <div className="card flush">
              <ul className="list">
                {notifs.length === 0 && (
                  <li className="list-row"><span className="muted">{bn ? 'এখনো কোনো notification জমেনি।' : 'Nothing collected yet.'}</span></li>
                )}
                {notifs.map((n, i) => (
                  <li key={i} className="list-row">
                    <div>
                      <div>{n.title || n.app}</div>
                      <div className="muted small">{n.text}</div>
                      <div className="muted small">{n.app} · {new Date(n.at).toLocaleString(bn ? 'bn-BD' : 'en-GB')}</div>
                    </div>
                  </li>
                ))}
              </ul>
            </div>
            {notifs.length > 0 && (
              <button className="refresh-btn" onClick={() => { void clearNotifications(); setNotifs([]); }}>
                {bn ? 'Digest মুছে ফেলো' : 'Clear digest'}
              </button>
            )}
          </section>
        )}

        {sub === 'permissions' && (
          <section>
            <h1 className="page-title">Permissions</h1>
            <p className="muted page-sub">
              {bn ? 'একবারে সব দিয়ে দিলে কোনো কাজ মাঝপথে আটকাবে না। এখানে যা দেখছো, সেটা phone-এর আসল অবস্থা।'
                  : 'Grant everything once so no task gets stuck. This is the real state from your phone.'}
            </p>
            {!isNative && (
              <p className="notice">{bn ? 'Web preview-তে permission দেখা যায় না — phone app-এ আসল অবস্থা দেখাবে।'
                                        : 'Permissions are only visible in the phone app.'}</p>
            )}
            <div className="progress-line">
              <div className="progress-track">
                <div className="progress-fill" style={{ width: `${(grantedCount / PERMISSIONS.length) * 100}%` }} />
              </div>
              <span className="muted small">{grantedCount}/{PERMISSIONS.length}</span>
            </div>
            <div className="card flush">
              <ul className="list">
                {PERMISSIONS.map((p) => {
                  const on = perms?.[p.id] ?? false;
                  return (
                    <li key={p.id} className="list-row">
                      <div>
                        <div>{bn ? p.bn : p.en}</div>
                        <div className="muted small">{bn ? p.whyBn : p.whyEn}</div>
                      </div>
                      {on ? (
                        <span className="granted-badge">{I.check}{bn ? 'দেওয়া আছে' : 'Granted'}</span>
                      ) : (
                        <button className="chip primary" onClick={() => { void requestPermission(p.id).then(() => setTimeout(() => void refreshPerms(), 600)); }}>
                          {bn ? 'দাও' : 'Grant'}
                        </button>
                      )}
                    </li>
                  );
                })}
              </ul>
            </div>
            <button className="refresh-btn" onClick={() => void refreshPerms()}>
              {bn ? 'আবার check করো' : 'Re-check'}
            </button>
          </section>
        )}

        {sub === 'models' && (
          <section>
            <h1 className="page-title">Models</h1>
            <p className="muted page-sub">
              {bn ? `Offline voice আর বোঝার জন্য। মোট প্রায় ${MODEL_TOTAL_MB} MB — APK-তে থাকে না, দরকার হলে download হয়।`
                  : `For offline voice and understanding. About ${MODEL_TOTAL_MB} MB — downloaded on demand.`}
            </p>
            <div className="model-list">
              {MODEL_MANIFEST.map((m) => {
                const fileNames = m.files.map((f) => `${m.id}__${f.name}`);
                const downloaded = fileNames.every((fn) => fn in modelFiles);
                const pct = downloading[m.id];
                return (
                  <div key={m.id} className="card model-card">
                    <div className="model-head">
                      <div>
                        <div className="model-name">{m.model}</div>
                        <div className="muted small">
                          {m.role.toUpperCase()} · {m.engine} · ~{m.approxSizeMB} MB
                          {m.priority === 'required' ? (bn ? ' · দরকারি' : ' · required') : (bn ? ' · fallback' : ' · fallback')}
                        </div>
                      </div>
                      {downloaded ? (
                        <span className="granted-badge">{I.check}{bn ? 'Ready ✓ download করা আছে' : 'Ready ✓'}</span>
                      ) : pct !== undefined ? (
                        <span className="muted small">{pct}%</span>
                      ) : (
                        <button className="chip primary" onClick={() => {
                          setDownloading((d) => ({ ...d, [m.id]: 0 }));
                          void (async () => {
                            const total = m.files.reduce((sum, f) => sum + f.sizeBytes, 0);
                            let doneBytes = 0;
                            for (const f of m.files) {
                              const ok = await downloadModel(f.url, `${m.id}__${f.name}`,
                                (p) => setDownloading((d) => ({ ...d, [m.id]: Math.min(99, Math.floor(((doneBytes + (f.sizeBytes * p) / 100) / total) * 100)) })),
                                f.sha256);
                              if (!ok) { say(bn ? 'Download বা SHA check fail হয়েছে বস।' : 'Download or SHA check failed, boss.', lang); break; }
                              doneBytes += f.sizeBytes;
                            }
                            setDownloading((d) => { const n = { ...d }; delete n[m.id]; return n; });
                            void refreshModels();
                          })();
                        }}>
                          {I.download}{bn ? `Download করো (~${m.approxSizeMB} MB)` : `Download (~${m.approxSizeMB} MB)`}
                        </button>
                      )}
                    </div>
                    {pct !== undefined && !downloaded && (
                      <div className="progress-track">
                        <div className="progress-fill" style={{ width: `${pct}%` }} />
                      </div>
                    )}
                    <p className="muted small model-note">{m.licenseNote}</p>
                    {downloaded && (
                      <button className="text-btn" onClick={() => { void Promise.all(fileNames.map((fn) => deleteModelFile(fn))).then(refreshModels); }}>
                        {bn ? 'মুছে ফেলো' : 'Delete'}
                      </button>
                    )}
                  </div>
                );
              })}
            </div>
            <p className="muted small" style={{ marginTop: 14 }}>
              {bn ? 'Download হলে SHA-256 check করে তবেই চালু হবে। একবারে একটা model-ই RAM-এ থাকবে।'
                  : 'SHA-256 verified before first use. One model in RAM at a time.'}
            </p>
          </section>
        )}

        {sub === null && tab === 'settings' && (
          <section>
            <h1 className="page-title">Settings</h1>

            <h2 className="section-label">Voice</h2>
            <div className="card flush">
              <ul className="list">
                <li className="list-row">
                  <div><div>Wake word “Jarvis”</div>
                  <div className="muted small">{bn ? 'ডাকলেই শুনবে (model download হলে)' : 'Listens when called (after model download)'}</div></div>
                  <button className={settings.wakeWord ? 'switch on' : 'switch'} aria-label="Wake word"
                    onClick={() => setSettings({ ...settings, wakeWord: !settings.wakeWord })}><span /></button>
                </li>
                <li className="list-row">
                  <div><div>{bn ? 'Wake word sensitivity' : 'Wake sensitivity'}</div>
                  <div className="muted small">1–10</div></div>
                  <input type="number" min={1} max={10} value={settings.wakeWordSensitivity}
                    onChange={(e) => setSettings({ ...settings, wakeWordSensitivity: Number(e.target.value) })} />
                </li>
                <li className="list-row">
                  <div><div>Voice reply</div>
                  <div className="muted small">{bn ? 'উত্তর মুখে বলবে (বাংলা voice)' : 'Speaks replies aloud'}</div></div>
                  <button className={settings.voiceReply ? 'switch on' : 'switch'} aria-label="Voice reply"
                    onClick={() => setSettings({ ...settings, voiceReply: !settings.voiceReply })}><span /></button>
                </li>
                <li className="list-row">
                  <span>{bn ? 'প্রধান ভাষা' : 'Primary language'}</span>
                  <div className="segmented">
                    {(['bn', 'en'] as Lang[]).map((l) => (
                      <button key={l} className={settings.primaryLanguage === l ? 'seg active' : 'seg'}
                        onClick={() => setSettings({ ...settings, primaryLanguage: l, secondaryLanguage: l === 'bn' ? 'en' : 'bn' })}>
                        {l === 'bn' ? 'বাংলা' : 'English'}
                      </button>
                    ))}
                  </div>
                </li>
                <li className="list-row">
                  <span>{bn ? 'কথা বোঝা (STT)' : 'Speech recognition'}</span>
                  <span className="muted">{STT_CONFIG.order.join(' → ')}</span>
                </li>
                <li className="list-row">
                  <span>{bn ? 'কথা বলা (TTS)' : 'Voice (TTS)'}</span>
                  <span className="muted">{TTS_CONFIG.defaultLocale}</span>
                </li>
              </ul>
            </div>

            <h2 className="section-label">{bn ? 'Jarvis-এর কথা' : 'Jarvis phrases'}</h2>
            <div className="card flush">
              <ul className="list">
                <li className="list-row col">
                  <span>{bn ? 'Check করার সময় বলবে' : 'Acknowledgement'}</span>
                  <input className="text-input wide" value={settings.phraseAck}
                    onChange={(e) => setSettings({ ...settings, phraseAck: e.target.value })} />
                </li>
                <li className="list-row col">
                  <span>{bn ? 'নামাজের reminder' : 'Prayer reminder'}</span>
                  <input className="text-input wide" value={settings.phrasePrayerReminder}
                    onChange={(e) => setSettings({ ...settings, phrasePrayerReminder: e.target.value })} />
                </li>
                <li className="list-row col">
                  <span>{bn ? 'ঘুম থেকে তোলার কথা' : 'Wake-up phrase'}</span>
                  <input className="text-input wide" value={settings.phraseWake}
                    onChange={(e) => setSettings({ ...settings, phraseWake: e.target.value })} />
                </li>
              </ul>
            </div>

            <h2 className="section-label">{bn ? 'Routine ও সুরক্ষা' : 'Routine & safety'}</h2>
            <div className="card flush">
              <ul className="list">
                <li className="list-row">
                  <div><div>{bn ? 'আগে জানানো' : 'Heads-up'}</div>
                  <div className="muted small">{bn ? 'Schedule-এর কত মিনিট আগে' : 'Minutes before a schedule'}</div></div>
                  <input type="number" min={0} max={60} value={settings.headsUpMinutes}
                    onChange={(e) => setSettings({ ...settings, headsUpMinutes: Number(e.target.value) })} />
                </li>
                <li className="list-row">
                  <div><div>{bn ? 'সাড়া না দিলে' : 'No-response escalation'}</div>
                  <div className="muted small">{bn ? 'কত মিনিট পর Jarvis call screen আসবে' : 'Minutes before Jarvis call screen'}</div></div>
                  <input type="number" min={1} max={15} value={settings.noResponseMinutes}
                    onChange={(e) => setSettings({ ...settings, noResponseMinutes: Number(e.target.value) })} />
                </li>
                <li className="list-row">
                  <div><div>Jarvis call screen</div>
                  <div className="muted small">{bn ? 'Call-এর মতো ring করে reminder দেখাবে' : 'Rings like a call with the reminder'}</div></div>
                  <button className={settings.callScreenEnabled ? 'switch on' : 'switch'} aria-label="Call screen"
                    onClick={() => setSettings({ ...settings, callScreenEnabled: !settings.callScreenEnabled })}><span /></button>
                </li>
                <li className="list-row">
                  <span>{bn ? 'Call ringtone' : 'Call ringtone'}</span>
                  <input className="text-input" value={settings.callScreenRingtone}
                    onChange={(e) => setSettings({ ...settings, callScreenRingtone: e.target.value })} />
                </li>
                <li className="list-row">
                  <div><div>Kill switch</div>
                  <div className="muted small">{bn ? 'চালু থাকলে Jarvis কোনো command চালাবে না' : 'When on, Jarvis executes nothing'}</div></div>
                  <button className={settings.killSwitch ? 'switch on danger' : 'switch'} aria-label="Kill switch"
                    onClick={() => setSettings({ ...settings, killSwitch: !settings.killSwitch })}><span /></button>
                </li>
              </ul>
            </div>

            <h2 className="section-label">{bn ? 'Protected routine' : 'Protected routine'}</h2>
            <div className="card">
              <p className="muted card-empty">
                {bn ? 'Wake alarm, আজান আর study lock — এগুলো ঘুমঘুম চোখে voice command দিয়ে বন্ধ করা যাবে না। বদলাতে হলে Muse-কে বলতে হবে, Muse সিদ্ধান্ত নিবে।'
                    : 'Wake alarm, azan and study lock cannot be cancelled by a sleepy voice command. Ask Muse — Muse decides.'}
              </p>
              <div className="btn-row" style={{ marginTop: 14 }}>
                <button className="chip" onClick={() => void runCommand('আগামীকাল ফজরের alarm বন্ধ রাখতে চাই, Muse সিদ্ধান্ত নাও')}>
                  {bn ? 'Exception চাও' : 'Request exception'}
                </button>
                <button className="chip" onClick={() => setShowCallScreen(true)}>
                  {bn ? 'Call screen দেখো' : 'Preview call screen'}
                </button>
              </div>
            </div>

            <h2 className="section-label">{bn ? 'Draft approval' : 'Draft approval'}</h2>
            <div className="card flush">
              <ul className="list">
                {drafts.length === 0 && (
                  <li className="list-row"><span className="muted">
                    {bn ? 'Offline draft নেই। Internet না থাকলে Jarvis draft বানিয়ে রাখবে, পাঠানোর আগে তোমার approval নিবে।'
                        : 'No offline drafts. Jarvis drafts offline and asks before sending.'}
                  </span></li>
                )}
                {drafts.map((d) => (
                  <li key={d.id} className="list-row">
                    <div><div>{d.text}</div>
                    <div className="muted small">{d.source === 'slm' ? 'SLM draft' : 'Muse version'} · {new Date(d.at).toLocaleString(bn ? 'bn-BD' : 'en-GB')}</div></div>
                    <div className="btn-row">
                      <button className="chip primary" onClick={() => {
                        void escalateToClaude({ text: d.text, language: 'bn' });
                        setDrafts((all) => all.filter((x) => x.id !== d.id));
                        say(bn ? 'Draft পাঠিয়ে দিলাম বস।' : 'Draft sent, boss.', lang);
                      }}>{bn ? 'পাঠাও' : 'Send'}</button>
                      <button className="chip" onClick={() => setDrafts((all) => all.filter((x) => x.id !== d.id))}>
                        {bn ? 'বাদ' : 'Discard'}
                      </button>
                    </div>
                  </li>
                ))}
              </ul>
            </div>

            <h2 className="section-label">{bn ? 'Muse pairing' : 'Muse pairing'}</h2>
            <div className="card">
              <div className="muted small">{bn ? 'Backend URL (Supabase)' : 'Backend URL'}</div>
              <input style={{width:'100%',margin:'6px 0 12px'}} value={pairUrl} onChange={(e)=>setPairUrl(e.target.value)} />
              <div className="muted small">Device token</div>
              <input style={{width:'100%',margin:'6px 0 12px'}} type="password" placeholder={bn?'Token paste koro':'Paste token'} value={pairToken} onChange={(e)=>setPairToken(e.target.value)} />
              <button className="chip primary" onClick={async()=>{savePairing(pairUrl,pairToken);const r=await testConnection();setHeartbeatOk(r.ok);setPairMsg(r.ok?(bn?'Connected ✓ Muse er sathe jogajog hocche':'Connected ✓'):(r.error||'Fail'));}}>
                {bn ? 'Save + Test connection' : 'Save + Test connection'}
              </button>
              {pairMsg && <p className="muted small" style={{marginTop:10}}>{pairMsg}</p>}
              <p className="muted small">{backendConfigured()?(heartbeatOk?'Status: Connected':'Status: token ache, test koro'):'Status: pair kora nai'}</p>
            </div>

            <h2 className="section-label">App</h2>
            <div className="card flush">
              <ul className="list">
                <li className="list-row">
                  <span>Theme</span>
                  <div className="segmented">
                    {(['system', 'light', 'dark'] as Settings['theme'][]).map((th) => (
                      <button key={th} className={settings.theme === th ? 'seg active' : 'seg'}
                        onClick={() => setSettings({ ...settings, theme: th })}>
                        {th === 'system' ? 'System' : th === 'light' ? 'Light' : 'Dark'}
                      </button>
                    ))}
                  </div>
                </li>
                <li className="list-row">
                  <span>Muse {bn ? 'সংযোগ' : 'connection'}</span>
                  <span className="muted">
                    {!backendConfigured() ? (bn ? 'setup lagbe' : 'setup needed')
                      : heartbeatOk ? 'Connected' : (bn ? 'পৌঁছানো যাচ্ছে না' : 'unreachable')}
                  </span>
                </li>
                <li className="list-row">
                  <span>Models</span>
                  <button className="chip" onClick={() => setSub('models')}>
                    {Object.keys(modelFiles).length}/{MODEL_MANIFEST.length}
                  </button>
                </li>
                <li className="list-row">
                  <span>Permissions</span>
                  <button className="chip" onClick={() => setSub('permissions')}>
                    {grantedCount}/{PERMISSIONS.length}
                  </button>
                </li>
                {status && (
                  <li className="list-row">
                    <span>Phone</span>
                    <span className="muted">{status.model} · Android {status.androidVersion}</span>
                  </li>
                )}
                <li className="list-row">
                  <span>Version</span>
                  <span className="muted">Jarvis v20 · Muse brain, Jarvis hands</span>
                </li>
              </ul>
            </div>

            <h2 className="section-label">{bn ? 'Audit log' : 'Audit log'}</h2>
            <div className="card flush">
              <ul className="list">
                {history.slice(0, 10).map((h) => (
                  <li key={h.id} className="list-row">
                    <div><div>{h.text}</div>
                    <div className="muted small">{new Date(h.at).toLocaleString(bn ? 'bn-BD' : 'en-GB')} · {h.route}</div></div>
                    <span className={`route-dot ${h.route}`} />
                  </li>
                ))}
                {history.length === 0 && (
                  <li className="list-row"><span className="muted">{bn ? 'এখনো কিছু হয়নি।' : 'Nothing yet.'}</span></li>
                )}
              </ul>
            </div>
          </section>
        )}
      </main>

      {showCallScreen && (
        <div className="call-screen" role="dialog" aria-label="Jarvis call">
          <div className="call-avatar">{I.moon}</div>
          <div className="call-name">Jarvis</div>
          <div className="call-sub">
            {settings.phrasePrayerReminder.replace('{prayer}', bn ? upcoming.bn : upcoming.en)}
          </div>
          <div className="call-actions">
            <button className="call-btn decline" onClick={() => setShowCallScreen(false)}>
              {bn ? 'পরে' : 'Later'}
            </button>
            <button className="call-btn accept" onClick={() => {
              setShowCallScreen(false);
              if ((PRAYER_IDS as string[]).includes(upcoming.id)) {
                setPrayerStatus(upcoming.id as PrayerId, 'prayed');
              }
              say(bn ? 'মাশাআল্লাহ বস, note করে রাখলাম।' : 'Noted, boss.', lang);
            }}>
              {bn ? 'পড়ছি' : 'Praying'}
            </button>
          </div>
        </div>
      )}

      <nav className="tabbar">
        {tabs.map((t) => (
          <button key={t.id} className={tab === t.id && sub === null ? 'tab active' : 'tab'}
            onClick={() => { setTab(t.id); setSub(null); }}>
            <span className="tab-icon">{t.icon}</span>
            <span className="tab-label">{t.label}</span>
          </button>
        ))}
      </nav>
    </div>
  );
}
