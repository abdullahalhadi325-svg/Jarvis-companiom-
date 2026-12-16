/**
 * Language configuration — Bangla is the main language of Jarvis.
 *
 * Hadi's rule: bn + en both supported, but Bangla is primary everywhere:
 * UI defaults to Bangla script, STT tries Bangla first, TTS speaks
 * bn-BD by default, the SLM parses Bangla/Banglish first, and replies
 * follow the command's language with Bangla as the fallback.
 * English is the secondary/fallback language, never the default.
 */

export type SupportedLanguage = 'bn' | 'en';
export type CommandScript = 'bangla' | 'banglish' | 'english' | 'mixed';

export const LANGUAGE_CONFIG = {
  /** Main language of the whole app. */
  primary: 'bn' as SupportedLanguage,
  primaryLocale: 'bn-BD',
  /** Secondary language: understood, toggleable, fallback only. */
  secondary: 'en' as SupportedLanguage,
  secondaryLocale: 'en-US',
  uiDefault: 'bn' as SupportedLanguage,
  uiScript: 'Bangla (Bengali) script',
  supported: ['bn', 'en'] as SupportedLanguage[],
} as const;

/** Speech-to-text: Bangla first, English only as fallback. */
export const STT_CONFIG = {
  /** Try recognizers in this order. Bangla always first. */
  order: ['bn-BD', 'en-US'] as const,
  primaryLocale: 'bn-BD',
  fallbackLocale: 'en-US',
  /**
   * If the Bangla pass returns below this confidence AND the English
   * pass is clearly better, accept English. Otherwise keep Bangla —
   * Hadi speaks Bangla/Banglish most of the time, so a tie goes Bangla.
   */
  banglaAcceptConfidence: 0.55,
  englishMustBeatBanglaBy: 0.2,
  /** Below this, ship the recording + transcript to Muse to decide. */
  escalateBelowConfidence: 0.6,
  /** Code-switching (Bangla sentence, English app names) is normal. */
  expectCodeSwitching: true,
} as const;

/** Text-to-speech: bn-BD voice by default, English only for English replies. */
export const TTS_CONFIG = {
  defaultLocale: 'bn-BD',
  voiceByLanguage: { bn: 'bn-BD', en: 'en-US' } as Record<SupportedLanguage, string>,
  /** Reply in the command's language; unknown/mixed commands get Bangla. */
  replyLanguage: 'command' as const,
  replyFallback: 'bn' as SupportedLanguage,
  rate: 1.0,
  pitch: 1.0,
} as const;

export interface DetectedLanguage {
  language: SupportedLanguage;
  script: CommandScript;
  /** 0..1 — how sure the detector is. Low means default-to-Bangla applied. */
  confidence: number;
}

const BANGLA_SCRIPT = /[\u0980-\u09FF]/;

/** Common Banglish (Roman-script Bangla) words Hadi actually uses. */
const BANGLISH_WORDS = new Set([
  'ami', 'tumi', 'amar', 'tomar', 'koro', 'korbo', 'korchi', 'kortesi',
  'kholo', 'khol', 'khule', 'chalao', 'chalu', 'bondho', 'namaj', 'azan',
  'kokhon', 'koytay', 'koyta', 'mone', 'koriye', 'dao', 'diyo', 'bolo',
  'dekho', 'dekhao', 'jalo', 'jalao', 'nivao', 'ache', 'ase', 'hobe',
  'lagbe', 'chai', 'ekhon', 'pore', 'age', 'ratre', 'sokale', 'bikale',
  'boss', 'bhai', 'achha', 'thik', 'na', 'ha', 'keno', 'kivabe', 'kothay',
  'koto', 'tuku', 'baki', 'ghum', 'utho', 'poro', 'likho', 'pathao',
  'message', 'call', 'diye', 'theke', 'jonno', 'sathe', 'kore', 'hoy',
]);

const ENGLISH_WORDS = new Set([
  'open', 'close', 'turn', 'on', 'off', 'please', 'remind', 'me', 'what',
  'when', 'where', 'how', 'much', 'battery', 'charge', 'storage', 'time',
  'prayer', 'call', 'send', 'show', 'tell', 'set', 'alarm', 'tomorrow',
  'today', 'tonight', 'morning', 'the', 'is', 'my', 'to', 'at', 'for',
]);

/**
 * Detect the command's language. Bangla script or Banglish → bn.
 * Clear English → en. Anything ambiguous → bn (Bangla is main).
 */
export function detectCommandLanguage(text: string): DetectedLanguage {
  const clean = text.trim();
  if (!clean) return { language: 'bn', script: 'bangla', confidence: 0.3 };

  const hasBangla = BANGLA_SCRIPT.test(clean);
  const latinWords = clean.toLowerCase().match(/[a-z]+/g) ?? [];
  const banglishHits = latinWords.filter((w) => BANGLISH_WORDS.has(w)).length;
  const englishHits = latinWords.filter((w) => ENGLISH_WORDS.has(w)).length;

  if (hasBangla) {
    return {
      language: 'bn',
      script: latinWords.length > 0 ? 'mixed' : 'bangla',
      confidence: 0.98,
    };
  }
  if (banglishHits > 0 && banglishHits >= englishHits) {
    return { language: 'bn', script: 'banglish', confidence: 0.9 };
  }
  if (englishHits > 0 && englishHits > banglishHits) {
    return { language: 'en', script: 'english', confidence: 0.85 };
  }
  // App names alone ("Facebook") or anything unclear: Bangla default.
  return { language: 'bn', script: 'banglish', confidence: 0.4 };
}

/** Reply language = command language, Bangla fallback. Never English-default. */
export function replyLanguageFor(commandText: string): SupportedLanguage {
  return detectCommandLanguage(commandText).language;
}

/**
 * Banglish → Bangla-script normalization for the reflex layer and SLM,
 * so "namaj kokhon" and "নামাজ কখন" hit the same intent patterns.
 * Only well-known command words are rewritten; names pass through.
 */
const BANGLISH_TO_BANGLA: Record<string, string> = {
  kholo: 'খোলো', khol: 'খোলো', khule: 'খুলে', chalao: 'চালাও',
  chalu: 'চালু', bondho: 'বন্ধ', namaj: 'নামাজ', azan: 'আজান',
  kokhon: 'কখন', koytay: 'কয়টায়', koyta: 'কয়টা', mone: 'মনে',
  koriye: 'করিয়ে', dao: 'দাও', diyo: 'দিও', jalo: 'জ্বালাও',
  jalao: 'জ্বালাও', nivao: 'নিভাও', torch: 'টর্চ', light: 'লাইট',
  battery: 'ব্যাটারি', charge: 'চার্জ', storage: 'স্টোরেজ',
  reminder: 'রিমাইন্ডার', remind: 'রিমাইন্ডার', dekhao: 'দেখাও',
  bolo: 'বলো', koto: 'কত', baki: 'বাকি', volume: 'ভলিউম',
  brightness: 'ব্রাইটনেস', call: 'কল', koro: 'করো',
  fajr: 'ফজর', fojor: 'ফজর', johar: 'যোহর', zuhr: 'যোহর',
  asor: 'আসর', asr: 'আসর', magrib: 'মাগরিব', maghrib: 'মাগরিব',
  esha: 'এশা', isha: 'এশা',
};

export function normalizeBanglish(text: string): string {
  return text.replace(/[a-zA-Z]+/g, (word) => {
    const mapped = BANGLISH_TO_BANGLA[word.toLowerCase()];
    return mapped ?? word;
  });
}

/**
 * On-device model manifest. Models are NOT baked into the APK:
 * download-on-demand on first use (Wi-Fi preferred), SHA-256 verified
 * against the pinned hash before first load, resumable, deletable from
 * settings. Sized for the Huawei P30 (8 GB RAM): load one heavy model
 * at a time (STT → SLM → TTS sequentially), never all resident.
 *
 * sha256 is pinned when the exact release file is chosen at build time;
 * a null hash means "do not load until pinned" — verification is
 * mandatory, never skipped.
 */
export interface ModelSpec {
  id: string;
  role: 'stt' | 'tts' | 'slm';
  language: SupportedLanguage | 'multi';
  engine: string;
  model: string;
  approxSizeMB: number;
  downloadOnDemand: true;
  sha256: string | null;
  verifySha256: true;
  licenseNote: string;
  priority: 'required' | 'fallback' | 'optional';
}

export const MODEL_MANIFEST: ModelSpec[] = [
  {
    id: 'stt-bn-zipformer',
    role: 'stt',
    language: 'bn',
    engine: 'sherpa-onnx',
    model: 'Zipformer Bangla STT (streaming)',
    approxSizeMB: 90, // ~83–95 MB depending on quantization
    downloadOnDemand: true,
    sha256: null,
    verifySha256: true,
    licenseNote: 'Check upstream model license before redistribution.',
    priority: 'required', // Bangla STT is the core of the app
  },
  {
    id: 'stt-en-small',
    role: 'stt',
    language: 'en',
    engine: 'sherpa-onnx',
    model: 'English small STT',
    approxSizeMB: 46,
    downloadOnDemand: true,
    sha256: null,
    verifySha256: true,
    licenseNote: 'Check upstream model license before redistribution.',
    priority: 'fallback', // only when Bangla pass clearly fails
  },
  {
    id: 'slm-qwen25-05b',
    role: 'slm',
    language: 'multi',
    engine: 'llama.cpp',
    model: 'Qwen2.5-0.5B-Instruct (quantized)',
    approxSizeMB: 491,
    downloadOnDemand: true,
    sha256: null,
    verifySha256: true,
    licenseNote: 'Apache-2.0 (Qwen2.5 0.5B).',
    priority: 'required',
  },
  {
    id: 'tts-bn-mms',
    role: 'tts',
    language: 'bn',
    engine: 'sherpa-onnx',
    model: 'MMS Bangla TTS (VITS)',
    approxSizeMB: 114,
    downloadOnDemand: true,
    sha256: null,
    verifySha256: true,
    licenseNote:
      'MMS models are CC-BY-NC 4.0 — non-commercial only. Fine for ' +
      "Hadi's personal use; must be replaced before any commercial/" +
      'FBVS product release.',
    priority: 'required',
  },
];

export const MODEL_TOTAL_MB = MODEL_MANIFEST.reduce(
  (sum, m) => sum + m.approxSizeMB,
  0,
);

/**
 * SLM configuration. The SLM is a fast local reflex + fallback ONLY:
 * it parses intent and drafts, it never decides. Muse is the brain.
 */
export const SLM_CONFIG = {
  modelId: 'slm-qwen25-05b',
  primaryLanguage: 'bn' as SupportedLanguage,
  secondaryLanguage: 'en' as SupportedLanguage,
  /** Below this intent confidence, escalate to Muse. No guessing. */
  escalateBelowConfidence: 0.6,
  temperature: 0.1,
  /** Grammar-constrained JSON output (GBNF) — intent, slots, confidence. */
  outputFormat: 'json-grammar' as const,
  systemPrompt: [
    'তুমি Jarvis-এর local reflex parser। তোমার কাজ শুধু command বোঝা, সিদ্ধান্ত নেওয়া নয়।',
    'Main language Bangla (bn-BD). English is secondary.',
    'Input may be Bangla script, Banglish (Roman-script Bangla), English, or mixed/code-switched. Normalize Banglish to Bangla meaning first.',
    'Parse the command into JSON only: {"intent": string, "slots": object, "confidence": 0..1, "language": "bn"|"en", "reply_draft": string}.',
    'reply_draft must be in the command language; Bangla commands get Bangla-script replies. Default to Bangla when unsure.',
    'You are NOT the decision-maker. Muse is the brain. Never approve sending messages, posting, payments, deletions, or cancelling protected routine (prayer, wake alarm, study lock).',
    'If confidence is below 0.6, or the task needs judgment/memory/planning, output intent "escalate" so it goes to Muse.',
    'Never invent facts, times, or results. Short, human, varied phrasing — never canned or robotic.',
  ].join('\n'),
} as const;

/** Varied acknowledgements per reply language (Bangla default). */
const ACKS: Record<SupportedLanguage, string[]> = {
  bn: [
    'আচ্ছা বস, check করতেছি।',
    'এক সেকেন্ড বস, দেখছি।',
    'ঠিক আছে, জেনে বলছি।',
    'হুম, একটু দাঁড়াও বস।',
  ],
  en: [
    'One second, boss — checking.',
    'Got it, let me check.',
    'Hang on, boss.',
  ],
};

export function acknowledgementFor(
  language: SupportedLanguage = LANGUAGE_CONFIG.primary,
  seed = Date.now(),
): string {
  const list = ACKS[language];
  return list[Math.abs(seed) % list.length];
}
