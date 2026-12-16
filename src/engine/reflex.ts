/**
 * Reflex layer: instant local intents, no brain required.
 * Bangla script first, Banglish and English fully covered.
 * Anything unclear or heavy escalates to Muse — the SLM/reflex
 * layer parses and executes simple intents, it never decides.
 */

import {
  acknowledgementFor,
  detectCommandLanguage,
  normalizeBanglish,
  type SupportedLanguage,
} from '../lib/language';

export type IntentKind =
  | 'open_app'
  | 'torch'
  | 'reminder'
  | 'status'
  | 'prayer_time'
  | 'volume'
  | 'brightness'
  | 'call'
  | 'unknown';

export interface Intent {
  kind: IntentKind;
  /** 0..1 — below ESCALATE_BELOW the command goes to Muse instead. */
  confidence: number;
  slots: Record<string, string>;
  raw: string;
  /** Detected command language; replies follow it, Bangla default. */
  language: SupportedLanguage;
}

export const ESCALATE_BELOW = 0.6;

const APP_ALIASES: Record<string, string> = {
  facebook: 'Facebook', fb: 'Facebook', 'ফেসবুক': 'Facebook',
  messenger: 'Messenger', 'মেসেঞ্জার': 'Messenger',
  whatsapp: 'WhatsApp', 'হোয়াটসঅ্যাপ': 'WhatsApp',
  instagram: 'Instagram', 'ইনস্টাগ্রাম': 'Instagram',
  telegram: 'Telegram', 'টেলিগ্রাম': 'Telegram',
  youtube: 'YouTube', 'ইউটিউব': 'YouTube',
  camera: 'Camera', 'ক্যামেরা': 'Camera',
  chrome: 'Chrome', 'ক্রোম': 'Chrome',
  gmail: 'Gmail', 'জিমেইল': 'Gmail',
  gallery: 'Gallery', 'গ্যালারি': 'Gallery', 'ছবি': 'Gallery',
  settings: 'Settings', 'সেটিংস': 'Settings',
  calendar: 'Calendar', 'ক্যালেন্ডার': 'Calendar',
  clock: 'Clock', 'ঘড়ি': 'Clock', alarm: 'Clock', 'অ্যালার্ম': 'Clock',
  maps: 'Maps', 'ম্যাপ': 'Maps',
  drive: 'Drive', 'ড্রাইভ': 'Drive',
  contacts: 'Contacts', 'কন্টাক্ট': 'Contacts',
};

function normalize(text: string): string {
  // Banglish command words become Bangla script first, so one set of
  // Bangla patterns covers "namaj kokhon" and "নামাজ কখন" alike.
  return normalizeBanglish(text.toLowerCase())
    .replace(/[।.!?]+$/g, '')
    .trim();
}

export function matchIntent(input: string): Intent {
  const raw = input;
  const text = normalize(input);
  const language = detectCommandLanguage(input).language;
  const base = { raw, language };

  // Reminder first: "নামাজের আগে মনে করিয়ে দাও" is a reminder, not prayer_time.
  if (/(মনে করিয়ে|রিমাইন্ডার|remind)/.test(text)) {
    return { kind: 'reminder', confidence: 0.85, slots: { text: raw }, ...base };
  }

  // Torch
  if (/(টর্চ|লাইট|flashlight)/.test(text)) {
    const off = /(বন্ধ|নিভা|off)/.test(text);
    return { kind: 'torch', confidence: 0.95, slots: { state: off ? 'off' : 'on' }, ...base };
  }

  // Volume / brightness
  if (/(ভলিউম|volume|শব্দ)/.test(text)) {
    const down = /(কমা|কম|down|low)/.test(text);
    return { kind: 'volume', confidence: 0.9, slots: { direction: down ? 'down' : 'up' }, ...base };
  }
  if (/(ব্রাইটনেস|brightness|আলো)/.test(text) && !/(টর্চ|লাইট)/.test(text)) {
    const down = /(কমা|কম|down|low)/.test(text);
    return { kind: 'brightness', confidence: 0.9, slots: { direction: down ? 'down' : 'up' }, ...base };
  }

  // Status
  if (/(ব্যাটারি|চার্জ|স্টোরেজ|কত পার্সেন্ট|battery|storage)/.test(text)) {
    const metric = /স্টোরেজ|storage/.test(text) ? 'storage' : 'battery';
    return { kind: 'status', confidence: 0.9, slots: { metric }, ...base };
  }

  // Prayer time
  if (/(নামাজ|আজান|ফজর|যোহর|আসর|মাগরিব|এশা|prayer|azan)/.test(text) &&
      /(কখন|সময়|কয়টা|time|when)/.test(text)) {
    return { kind: 'prayer_time', confidence: 0.9, slots: {}, ...base };
  }

  // Call (contact resolution + confirmation happen before dialing)
  if (/(কল করো|কল দাও|ফোন করো|call)/.test(text)) {
    return { kind: 'call', confidence: 0.8, slots: { text: raw }, ...base };
  }

  // Open app
  const openVerb = /(খোলো|খুলো|খুলে|চালাও|চালু|ওপেন|দেখাও|open|launch)/.test(text);
  for (const [alias, app] of Object.entries(APP_ALIASES)) {
    const hit = /^[a-z]+$/.test(alias)
      ? new RegExp(`\\b${alias}\\b`).test(text)
      : text.includes(alias);
    // A bare app name only counts as "open it" in a short command.
    // In a long sentence ("আমার সব ছবি সাজিয়ে দাও") it is a heavy task
    // for Muse, not an app launch.
    const shortCommand = text.split(/\s+/).length <= 3;
    if (hit && (openVerb || shortCommand)) {
      return {
        kind: 'open_app',
        confidence: openVerb ? 0.95 : 0.7,
        slots: { app },
        ...base,
      };
    }
  }

  return { kind: 'unknown', confidence: 0, slots: {}, ...base };
}

export function shouldEscalate(intent: Intent): boolean {
  return intent.kind === 'unknown' || intent.confidence < ESCALATE_BELOW;
}

/** Short human acknowledgement in the command's language (Bangla default). */
export function acknowledgement(
  language: SupportedLanguage = 'bn',
  seed = Date.now(),
): string {
  return acknowledgementFor(language, seed);
}
