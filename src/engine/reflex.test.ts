import { describe, expect, it } from 'vitest';
import { matchIntent, shouldEscalate } from './reflex';

describe('matchIntent — Banglish', () => {
  it('opens apps in Banglish', () => {
    const i = matchIntent('Jarvis, Facebook kholo');
    expect(i.kind).toBe('open_app');
    expect(i.slots.app).toBe('Facebook');
    expect(i.language).toBe('bn');
    expect(shouldEscalate(i)).toBe(false);
  });

  it('understands Banglish prayer time via normalization', () => {
    expect(matchIntent('asorer namaj kokhon?').kind).toBe('prayer_time');
    expect(matchIntent('magrib er azan koytay').kind).toBe('prayer_time');
  });

  it('understands Banglish reminder and torch', () => {
    expect(matchIntent('ratre mone koriye diyo').kind).toBe('reminder');
    const t = matchIntent('torch bondho koro');
    expect(t.kind).toBe('torch');
    expect(t.slots.state).toBe('off');
  });
});

describe('matchIntent — Bangla script', () => {
  it('opens apps in Bangla script', () => {
    const i = matchIntent('জার্ভিস, ফেসবুক খোলো');
    expect(i.kind).toBe('open_app');
    expect(i.slots.app).toBe('Facebook');
    expect(i.language).toBe('bn');
    expect(shouldEscalate(i)).toBe(false);
  });

  it('opens mixed Bangla + English app names', () => {
    const i = matchIntent('WhatsApp চালু করো');
    expect(i.kind).toBe('open_app');
    expect(i.slots.app).toBe('WhatsApp');
    expect(i.language).toBe('bn');
  });

  it('understands Bangla torch on/off', () => {
    expect(matchIntent('টর্চ জ্বালাও').slots.state).toBe('on');
    const off = matchIntent('টর্চ বন্ধ করো');
    expect(off.kind).toBe('torch');
    expect(off.slots.state).toBe('off');
  });

  it('routes Bangla prayer time questions locally', () => {
    expect(matchIntent('আসরের নামাজ কয়টায়?').kind).toBe('prayer_time');
    expect(matchIntent('মাগরিবের আজান কখন?').kind).toBe('prayer_time');
    expect(matchIntent('ফজরের নামাজের সময় কখন').kind).toBe('prayer_time');
  });

  it('understands Bangla reminders, even about prayer', () => {
    expect(matchIntent('রাতে মনে করিয়ে দিও').kind).toBe('reminder');
    expect(matchIntent('নামাজের আগে মনে করিয়ে দাও').kind).toBe('reminder');
  });

  it('understands Bangla status questions', () => {
    const b = matchIntent('ব্যাটারি কত পার্সেন্ট আছে?');
    expect(b.kind).toBe('status');
    expect(b.slots.metric).toBe('battery');
    const s = matchIntent('স্টোরেজ কতটুকু বাকি আছে?');
    expect(s.kind).toBe('status');
    expect(s.slots.metric).toBe('storage');
  });

  it('understands Bangla volume, brightness and call', () => {
    expect(matchIntent('ভলিউম কমাও').kind).toBe('volume');
    expect(matchIntent('ব্রাইটনেস বাড়াও').kind).toBe('brightness');
    expect(matchIntent('আব্বুকে কল করো').kind).toBe('call');
  });
});

describe('matchIntent — English (secondary)', () => {
  it('opens apps in English and replies in English', () => {
    const i = matchIntent('Jarvis, open YouTube please');
    expect(i.kind).toBe('open_app');
    expect(i.slots.app).toBe('YouTube');
    expect(i.language).toBe('en');
  });

  it('understands English status and reminder', () => {
    expect(matchIntent('how much battery is left?').kind).toBe('status');
    expect(matchIntent('remind me tonight').kind).toBe('reminder');
  });
});

describe('escalation', () => {
  it('escalates anything unclear to Muse', () => {
    const i = matchIntent('FBVS er jonno ekta plan baniye dao');
    expect(shouldEscalate(i)).toBe(true);
  });

  it('escalates heavy Bangla requests to Muse', () => {
    const i = matchIntent('আমার ফোনের সব ছবি সুন্দর করে সাজিয়ে দাও');
    expect(shouldEscalate(i)).toBe(true);
    expect(i.language).toBe('bn');
  });
});
