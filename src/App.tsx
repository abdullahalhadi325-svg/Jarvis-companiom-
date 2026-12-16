import { useMemo, useState } from 'react';
import { acknowledgement, matchIntent, shouldEscalate } from './engine/reflex';
import { escalateToClaude } from './lib/backend';
import { STT_CONFIG, TTS_CONFIG } from './lib/language';
import {
  DEFAULT_SETTINGS,
  useStoredState,
  type HistoryEntry,
  type Settings,
} from './lib/store';

type Tab = 'home' | 'history' | 'permissions' | 'settings';

const STRINGS = {
  bn: {
    greeting: 'বস, বলো কী করতে হবে?',
    hint: '“Jarvis, Facebook খোলো” — বা নিচে লিখে দাও',
    placeholder: 'Jarvis-কে বলো…',
    send: 'পাঠাও',
    today: 'আজ',
    nextPrayer: 'পরের নামাজ',
    schedule: 'Schedule',
    noSchedule: 'আজ আর কোনো schedule নেই',
    history: 'History',
    permissions: 'Permissions',
    settings: 'Settings',
    home: 'Home',
    emptyHistory: 'এখনো কোনো command হয়নি',
    reflex: 'সাথে সাথে হয়েছে',
    Muse: 'Muse-এর কাছে পাঠানো হয়েছে',
    queued: 'Queue-তে আছে, online হলেই যাবে',
  },
  en: {
    greeting: 'Boss, what should I do?',
    hint: '“Jarvis, open Facebook” — or type below',
    placeholder: 'Tell Jarvis…',
    send: 'Send',
    today: 'Today',
    nextPrayer: 'Next prayer',
    schedule: 'Schedule',
    noSchedule: 'Nothing else scheduled today',
    history: 'History',
    permissions: 'Permissions',
    settings: 'Settings',
    home: 'Home',
    emptyHistory: 'No commands yet',
    reflex: 'Done instantly',
    Muse: 'Sent to Muse',
    queued: 'Queued, will send when online',
  },
} as const;

const PERMISSIONS = [
  { id: 'mic', bn: 'Microphone', en: 'Microphone', whyBn: 'তোমার কথা শোনার জন্য', whyEn: 'To hear your voice' },
  { id: 'notifications', bn: 'Notification access', en: 'Notification access', whyBn: 'দরকারি notification note রাখতে', whyEn: 'To note important notifications' },
  { id: 'accessibility', bn: 'Accessibility', en: 'Accessibility', whyBn: 'Study/prayer lock আর app control-এর জন্য', whyEn: 'For study/prayer lock and app control' },
  { id: 'usage', bn: 'Usage access', en: 'Usage access', whyBn: 'কোন app কতক্ষণ ব্যবহার করলে জানতে', whyEn: 'To report app usage time' },
  { id: 'overlay', bn: 'Display over apps', en: 'Display over apps', whyBn: 'Lock screen আর call reminder দেখাতে', whyEn: 'For lock and call-style reminders' },
  { id: 'alarms', bn: 'Exact alarms', en: 'Exact alarms', whyBn: 'আজান আর reminder ঠিক সময়ে বাজাতে', whyEn: 'For azan and reminders on time' },
  { id: 'battery', bn: 'Battery exemption', en: 'Battery exemption', whyBn: 'Huawei যাতে Jarvis-কে ঘুম পাড়িয়ে না দেয়', whyEn: 'So Huawei does not kill Jarvis' },
  { id: 'media', bn: 'Photos & media', en: 'Photos & media', whyBn: 'Gallery organize করার জন্য', whyEn: 'To organize your gallery' },
  { id: 'location', bn: 'Location', en: 'Location', whyBn: 'নামাজের সময় হিসাবের জন্য', whyEn: 'For prayer time calculation' },
];

export default function App() {
  const [tab, setTab] = useState<Tab>('home');
  const [settings, setSettings] = useStoredState<Settings>('jarvis.settings.v1', DEFAULT_SETTINGS);
  const [history, setHistory] = useStoredState<HistoryEntry[]>('jarvis.history.v1', []);
  const [granted, setGranted] = useStoredState<string[]>('jarvis.permissions.v1', []);
  const [input, setInput] = useState('');
  const [reply, setReply] = useState<string>('');
  const [listening, setListening] = useState(false);

  const t = STRINGS[settings.language];
  const themeClass = settings.theme === 'system' ? '' : `theme-${settings.theme}`;

  // Placeholders wired to local state; real prayer calc + calendar sync land
  // with the native module. Shape is final so UI will not change.
  const today = useMemo(
    () => ({
      nextPrayer: { name: settings.language === 'bn' ? 'আসর' : 'Asr', time: '4:12 PM' },
      schedule: [] as { title: string; time: string }[],
    }),
    [settings.language],
  );

  async function runCommand(text: string) {
    const clean = text.trim();
    if (!clean) return;
    setInput('');
    const intent = matchIntent(clean);

    // Reply in the command's language; Bangla is the default/fallback.
    const bn = intent.language === 'bn';
    if (!shouldEscalate(intent)) {
      setReply(
        intent.kind === 'open_app'
          ? bn ? `${intent.slots.app} খুলছি বস।` : `Opening ${intent.slots.app}, boss.`
          : intent.kind === 'torch'
            ? intent.slots.state === 'off'
              ? bn ? 'টর্চ বন্ধ করলাম।' : 'Torch off.'
              : bn ? 'টর্চ জ্বালালাম বস।' : 'Torch on, boss.'
            : bn ? 'হয়ে গেছে বস।' : 'Done, boss.',
      );
      setHistory((h) => [
        { id: crypto.randomUUID(), at: Date.now(), text: clean, route: 'reflex' as const },
        ...h,
      ].slice(0, 200));
      return;
    }

    setReply(acknowledgement(intent.language));
    const result = await escalateToClaude({
      text: clean,
      context: { language: intent.language, replyLanguage: intent.language },
    });
    setHistory((h) => [
      {
        id: crypto.randomUUID(),
        at: Date.now(),
        text: clean,
        route: result.queued ? ('queued' as const) : ('Muse' as const),
      },
      ...h,
    ].slice(0, 200));
  }

  function togglePermission(id: string) {
    // Real grant flows open Android Settings via the native plugin;
    // this records wizard progress so setup can resume.
    setGranted((g) => (g.includes(id) ? g.filter((x) => x !== id) : [...g, id]));
  }

  return (
    <div className={`app ${themeClass}`}>
      <header className="topbar">
        <span className="wordmark">Jarvis</span>
        <button
          className="lang"
          onClick={() =>
            setSettings({ ...settings, language: settings.language === 'bn' ? 'en' : 'bn' })
          }
        >
          {settings.language === 'bn' ? 'EN' : 'বাংলা'}
        </button>
      </header>

      <main className="content">
        {tab === 'home' && (
          <section className="home">
            <button
              className={`orb ${listening ? 'listening' : ''}`}
              aria-label="Talk to Jarvis"
              onClick={() => setListening((v) => !v)}
            >
              <span className="orb-core" />
            </button>
            <h1>{t.greeting}</h1>
            <p className="hint">{reply || t.hint}</p>

            <form
              className="composer"
              onSubmit={(e) => {
                e.preventDefault();
                void runCommand(input);
              }}
            >
              <input
                value={input}
                onChange={(e) => setInput(e.target.value)}
                placeholder={t.placeholder}
                aria-label={t.placeholder}
              />
              <button type="submit" disabled={!input.trim()}>{t.send}</button>
            </form>

            <div className="today">
              <h2>{t.today}</h2>
              <div className="row">
                <span>{t.nextPrayer}</span>
                <strong>{today.nextPrayer.name} · {today.nextPrayer.time}</strong>
              </div>
              <div className="row">
                <span>{t.schedule}</span>
                <span className="muted">
                  {today.schedule.length === 0 ? t.noSchedule : today.schedule[0].title}
                </span>
              </div>
            </div>
          </section>
        )}

        {tab === 'history' && (
          <section>
            <h1 className="page-title">{t.history}</h1>
            {history.length === 0 && <p className="muted">{t.emptyHistory}</p>}
            <ul className="list">
              {history.map((h) => (
                <li key={h.id} className="list-row">
                  <div>
                    <div>{h.text}</div>
                    <div className="muted small">
                      {new Date(h.at).toLocaleString()} ·{' '}
                      {h.route === 'reflex' ? t.reflex : h.route === 'Muse' ? t.Muse : t.queued}
                    </div>
                  </div>
                </li>
              ))}
            </ul>
          </section>
        )}

        {tab === 'permissions' && (
          <section>
            <h1 className="page-title">{t.permissions}</h1>
            <p className="muted">
              {settings.language === 'bn'
                ? 'একবারে সব permission দিয়ে দিলে কোনো কাজ মাঝপথে আটকাবে না।'
                : 'Grant everything once, so no task gets stuck midway.'}
            </p>
            <ul className="list">
              {PERMISSIONS.map((p) => (
                <li key={p.id} className="list-row">
                  <div>
                    <div>{settings.language === 'bn' ? p.bn : p.en}</div>
                    <div className="muted small">
                      {settings.language === 'bn' ? p.whyBn : p.whyEn}
                    </div>
                  </div>
                  <button
                    className={granted.includes(p.id) ? 'chip on' : 'chip'}
                    onClick={() => togglePermission(p.id)}
                  >
                    {granted.includes(p.id) ? '✓' : 'Grant'}
                  </button>
                </li>
              ))}
            </ul>
          </section>
        )}

        {tab === 'settings' && (
          <section>
            <h1 className="page-title">{t.settings}</h1>
            <ul className="list">
              <li className="list-row">
                <span>Wake word “Jarvis”</span>
                <button
                  className={settings.wakeWord ? 'chip on' : 'chip'}
                  onClick={() => setSettings({ ...settings, wakeWord: !settings.wakeWord })}
                >
                  {settings.wakeWord ? 'On' : 'Off'}
                </button>
              </li>
              <li className="list-row">
                <span>{settings.language === 'bn' ? 'প্রধান ভাষা' : 'Primary language'}</span>
                <select
                  value={settings.primaryLanguage}
                  onChange={(e) => {
                    const primary = e.target.value as Settings['primaryLanguage'];
                    setSettings({
                      ...settings,
                      primaryLanguage: primary,
                      secondaryLanguage: primary === 'bn' ? 'en' : 'bn',
                    });
                  }}
                >
                  <option value="bn">বাংলা (bn-BD)</option>
                  <option value="en">English</option>
                </select>
              </li>
              <li className="list-row">
                <span>{settings.language === 'bn' ? 'দ্বিতীয় ভাষা' : 'Secondary language'}</span>
                <span className="muted">
                  {settings.secondaryLanguage === 'bn' ? 'বাংলা (bn-BD)' : 'English'}
                </span>
              </li>
              <li className="list-row">
                <span>{settings.language === 'bn' ? 'কথা বোঝা (STT)' : 'Speech recognition (STT)'}</span>
                <span className="muted">{STT_CONFIG.order.join(' → ')}</span>
              </li>
              <li className="list-row">
                <span>{settings.language === 'bn' ? 'কথা বলা (TTS)' : 'Voice reply (TTS)'}</span>
                <span className="muted">{TTS_CONFIG.defaultLocale}</span>
              </li>
              <li className="list-row">
                <span>Theme</span>
                <select
                  value={settings.theme}
                  onChange={(e) =>
                    setSettings({ ...settings, theme: e.target.value as Settings['theme'] })
                  }
                >
                  <option value="system">System</option>
                  <option value="light">Light</option>
                  <option value="dark">Dark</option>
                </select>
              </li>
              <li className="list-row">
                <span>{settings.language === 'bn' ? 'আগে জানানো (মিনিট)' : 'Heads-up (minutes)'}</span>
                <input
                  type="number"
                  min={0}
                  max={60}
                  value={settings.headsUpMinutes}
                  onChange={(e) =>
                    setSettings({ ...settings, headsUpMinutes: Number(e.target.value) })
                  }
                />
              </li>
              <li className="list-row">
                <span>{settings.language === 'bn' ? 'Emergency pass (মিনিট)' : 'Emergency pass (minutes)'}</span>
                <input
                  type="number"
                  min={0}
                  max={15}
                  value={settings.emergencyPassMinutes}
                  onChange={(e) =>
                    setSettings({ ...settings, emergencyPassMinutes: Number(e.target.value) })
                  }
                />
              </li>
              <li className="list-row">
                <span>{settings.language === 'bn' ? 'আজানের ringtone' : 'Azan ringtone'}</span>
                <span className="muted">{settings.azanRingtone}</span>
              </li>
            </ul>
          </section>
        )}
      </main>

      <nav className="tabbar">
        {(
          [
            ['home', t.home],
            ['history', t.history],
            ['permissions', t.permissions],
            ['settings', t.settings],
          ] as [Tab, string][]
        ).map(([id, label]) => (
          <button key={id} className={tab === id ? 'tab active' : 'tab'} onClick={() => setTab(id)}>
            {label}
          </button>
        ))}
      </nav>
    </div>
  );
}
