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
export interface ModelFileSpec {
  name: string;
  url: string;
  sizeBytes: number;
  sha256: string;
}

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
  repo: string;
  revision: string;
  downloadUrl: string;
  files: ModelFileSpec[];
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
    approxSizeMB: 90,
    downloadOnDemand: true,
    sha256: '779f2412d6fa56f76be9fe71349cdf3edd10434ae9b1fc5e49834fb904320516',
    verifySha256: true,
    licenseNote: 'Apache-2.0 (Vosk/sherpa-onnx export).',
    repo: 'csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09',
    revision: 'a7c3c1547450a7c546c876be9ca8a6ab54464423',
    downloadUrl: 'https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/encoder.onnx',
    files: [
      {
            "name": "encoder.onnx",
            "url": "https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/encoder.onnx",
            "sizeBytes": 90994145,
            "sha256": "779f2412d6fa56f76be9fe71349cdf3edd10434ae9b1fc5e49834fb904320516"
      },
      {
            "name": "decoder.onnx",
            "url": "https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/decoder.onnx",
            "sizeBytes": 2093080,
            "sha256": "fc03e8ca154593b95748198a56de115d4e6048d97c41692f93dfefb05f3693b4"
      },
      {
            "name": "joiner.onnx",
            "url": "https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/joiner.onnx",
            "sizeBytes": 1026462,
            "sha256": "1df7319f4f9c36d7130cacaf629e1d52e904070e7a14bca9d4f209edeb162da6"
      },
      {
            "name": "tokens.txt",
            "url": "https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/tokens.txt",
            "sizeBytes": 6252,
            "sha256": "6f3a4d64d7da07e7dd7f3fd679e07607be3ec149d1b807726dbb8bbcc80a9fe1"
      },
      {
            "name": "bpe.model",
            "url": "https://huggingface.co/csukuangfj2/sherpa-onnx-streaming-zipformer-bn-vosk-2026-02-09/resolve/a7c3c1547450a7c546c876be9ca8a6ab54464423/bpe.model",
            "sizeBytes": 8485,
            "sha256": "c0581bb51956c647018fc6c0d6b625e203ca7b6460ea054d76582dc8aee0c8ad"
      }
],
    priority: 'required', // Bangla STT is the core of the app
  },
  {
    id: 'stt-en-small',
    role: 'stt',
    language: 'en',
    engine: 'sherpa-onnx',
    model: 'English small STT',
    approxSizeMB: 69,
    downloadOnDemand: true,
    sha256: '0d072fd4ef956294ba9db9e9a71a541ac70659095ec4934c8453d8b2fe740187',
    verifySha256: true,
    licenseNote: 'Apache-2.0.',
    repo: 'csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26',
    revision: '672fbf1b30579d6585301139bb363f42a0ad4a24',
    downloadUrl: 'https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/encoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx',
    files: [
      {
            "name": "encoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx",
            "url": "https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/encoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx",
            "sizeBytes": 71082637,
            "sha256": "0d072fd4ef956294ba9db9e9a71a541ac70659095ec4934c8453d8b2fe740187"
      },
      {
            "name": "decoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx",
            "url": "https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/decoder-epoch-99-avg-1-chunk-16-left-64.int8.onnx",
            "sizeBytes": 1307236,
            "sha256": "98da299f471e38bb4e1a8df579b8cc9122d6039576a77e357b3c60f17dd83b02"
      },
      {
            "name": "joiner-epoch-99-avg-1-chunk-16-left-64.int8.onnx",
            "url": "https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/joiner-epoch-99-avg-1-chunk-16-left-64.int8.onnx",
            "sizeBytes": 259335,
            "sha256": "d944208d660d67c8d72cd2acaeac971fa5ceb8c80e76c1968148846fedd6e297"
      },
      {
            "name": "tokens.txt",
            "url": "https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/tokens.txt",
            "sizeBytes": 5048,
            "sha256": "49e3c2646595fd907228b3c6787069658f67b17377c60aeb8619c4551b2316fb"
      },
      {
            "name": "bpe.model",
            "url": "https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/672fbf1b30579d6585301139bb363f42a0ad4a24/bpe.model",
            "sizeBytes": 244865,
            "sha256": "c53433de083c4a6ad12d034550ef22de68cec62c4f58932a7b6b8b2f1e743fa5"
      }
],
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
    sha256: '74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db',
    verifySha256: true,
    licenseNote: 'Apache-2.0 (Qwen2.5 0.5B).',
    repo: 'Qwen/Qwen2.5-0.5B-Instruct-GGUF',
    revision: '9217f5db79a29953eb74d5343926648285ec7e67',
    downloadUrl: 'https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/9217f5db79a29953eb74d5343926648285ec7e67/qwen2.5-0.5b-instruct-q4_k_m.gguf',
    files: [
      {
            "name": "qwen2.5-0.5b-instruct-q4_k_m.gguf",
            "url": "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/9217f5db79a29953eb74d5343926648285ec7e67/qwen2.5-0.5b-instruct-q4_k_m.gguf",
            "sizeBytes": 491400032,
            "sha256": "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db"
      }
],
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
    sha256: 'e59dbbb2c32aee0c1cdbf3bc4113e89761552c775090f8747fa1d11d7514b507',
    verifySha256: true,
    licenseNote:
      'MMS models are CC-BY-NC 4.0 — non-commercial only. Fine for ' +
      "Hadi's personal use; must be replaced before any commercial/" +
      'FBVS product release.',
    repo: 'sriram09764/itantra-tts-onnx',
    revision: 'd1ab0f5bbebd864ddc754e3f28e51cae1fc28c44',
    downloadUrl: 'https://huggingface.co/sriram09764/itantra-tts-onnx/resolve/d1ab0f5bbebd864ddc754e3f28e51cae1fc28c44/bn/model.onnx',
    files: [
      {
            "name": "model.onnx",
            "url": "https://huggingface.co/sriram09764/itantra-tts-onnx/resolve/d1ab0f5bbebd864ddc754e3f28e51cae1fc28c44/bn/model.onnx",
            "sizeBytes": 114417798,
            "sha256": "e59dbbb2c32aee0c1cdbf3bc4113e89761552c775090f8747fa1d11d7514b507"
      },
      {
            "name": "tokens.txt",
            "url": "https://huggingface.co/sriram09764/itantra-tts-onnx/resolve/d1ab0f5bbebd864ddc754e3f28e51cae1fc28c44/bn/tokens.txt",
            "sizeBytes": 554,
            "sha256": "dccea18a779700cf02507b18ae5a7c77f382a25802ed671bd9c28fa82635a031"
      },
      {
            "name": "config.json",
            "url": "https://huggingface.co/sriram09764/itantra-tts-onnx/resolve/d1ab0f5bbebd864ddc754e3f28e51cae1fc28c44/bn/config.json",
            "sizeBytes": 148,
            "sha256": "4b4d92ed839bbc1d810b5228b34f317a340e7a4fbfa504957ea9b14c53dd9d2e"
      }
],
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
