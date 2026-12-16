import { describe, expect, it } from 'vitest';
import {
  LANGUAGE_CONFIG,
  MODEL_MANIFEST,
  MODEL_TOTAL_MB,
  SLM_CONFIG,
  STT_CONFIG,
  TTS_CONFIG,
  detectCommandLanguage,
  normalizeBanglish,
  replyLanguageFor,
} from './language';

describe('language config — Bangla main, English secondary', () => {
  it('defaults everything to Bangla', () => {
    expect(LANGUAGE_CONFIG.primary).toBe('bn');
    expect(LANGUAGE_CONFIG.primaryLocale).toBe('bn-BD');
    expect(LANGUAGE_CONFIG.secondary).toBe('en');
    expect(LANGUAGE_CONFIG.uiDefault).toBe('bn');
    expect(STT_CONFIG.order[0]).toBe('bn-BD');
    expect(TTS_CONFIG.defaultLocale).toBe('bn-BD');
    expect(TTS_CONFIG.replyFallback).toBe('bn');
    expect(SLM_CONFIG.primaryLanguage).toBe('bn');
  });

  it('SLM escalates below confidence and never decides', () => {
    expect(SLM_CONFIG.escalateBelowConfidence).toBe(0.6);
    expect(SLM_CONFIG.systemPrompt).toContain('Muse is the brain');
    expect(SLM_CONFIG.systemPrompt).toContain('Banglish');
  });
});

describe('detectCommandLanguage', () => {
  it('detects Bangla script as bn', () => {
    const d = detectCommandLanguage('ফেসবুক খোলো');
    expect(d.language).toBe('bn');
    expect(d.script).toBe('bangla');
  });

  it('detects Banglish as bn', () => {
    const d = detectCommandLanguage('namaj kokhon bolo');
    expect(d.language).toBe('bn');
    expect(d.script).toBe('banglish');
  });

  it('detects mixed Bangla + English app name as bn', () => {
    expect(detectCommandLanguage('WhatsApp খোলো').language).toBe('bn');
  });

  it('detects clear English as en', () => {
    expect(detectCommandLanguage('open YouTube please').language).toBe('en');
  });

  it('defaults ambiguous input to Bangla', () => {
    expect(replyLanguageFor('Facebook')).toBe('bn');
    expect(replyLanguageFor('')).toBe('bn');
  });
});

describe('normalizeBanglish', () => {
  it('rewrites command words to Bangla script, keeps names', () => {
    expect(normalizeBanglish('namaj kokhon')).toBe('নামাজ কখন');
    expect(normalizeBanglish('Facebook kholo')).toBe('Facebook খোলো');
  });
});

describe('model manifest', () => {
  it('has Bangla STT/TTS + SLM, download-on-demand, SHA-256 verified', () => {
    const ids = MODEL_MANIFEST.map((m) => m.id);
    expect(ids).toContain('stt-bn-zipformer');
    expect(ids).toContain('tts-bn-mms');
    expect(ids).toContain('slm-qwen25-05b');
    for (const m of MODEL_MANIFEST) {
      expect(m.downloadOnDemand).toBe(true);
      expect(m.verifySha256).toBe(true);
    }
  });

  it('fits the P30 and flags the MMS non-commercial license', () => {
    expect(MODEL_TOTAL_MB).toBeLessThan(1024);
    const tts = MODEL_MANIFEST.find((m) => m.id === 'tts-bn-mms');
    expect(tts?.licenseNote).toContain('non-commercial');
  });
});
