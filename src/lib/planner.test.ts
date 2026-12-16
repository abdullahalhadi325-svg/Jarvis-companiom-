import { describe, expect, it } from 'vitest';
import {
  dateKey, dayScore, minutesLeft, packagesFor, prayerStreak, qazaOwed,
  timeTodayOrTomorrow, type PrayerLog,
} from './planner';

const full = { fajr: 'prayed', dhuhr: 'prayed', asr: 'late', maghrib: 'prayed', isha: 'prayed' } as const;

describe('prayer log', () => {
  it('counts qaza owed from missed prayers', () => {
    const log: PrayerLog = {
      '2026-12-14': { fajr: 'missed', dhuhr: 'prayed' },
      '2026-12-15': { isha: 'missed' },
    };
    expect(qazaOwed(log)).toBe(2);
  });

  it('scores a day and computes streak', () => {
    const today = new Date(2026, 11, 16, 20, 0);
    const log: PrayerLog = {
      [dateKey(new Date(2026, 11, 14))]: { ...full },
      [dateKey(new Date(2026, 11, 15))]: { ...full },
      [dateKey(today)]: { fajr: 'prayed', dhuhr: 'prayed' },
    };
    expect(dayScore(log, dateKey(today))).toEqual({ done: 2, total: 5 });
    expect(prayerStreak(log, today)).toBe(2);
  });
});

describe('focus helpers', () => {
  it('maps app ids to packages', () => {
    expect(packagesFor(['facebook', 'youtube'])).toEqual([
      'com.facebook.katana', 'com.google.android.youtube',
    ]);
  });

  it('timeTodayOrTomorrow rolls past times to tomorrow', () => {
    const now = new Date(2026, 11, 16, 18, 0);
    expect(new Date(timeTodayOrTomorrow('17:00', now)).getDate()).toBe(17);
    expect(new Date(timeTodayOrTomorrow('22:00', now)).getDate()).toBe(16);
  });

  it('minutesLeft never goes negative', () => {
    expect(minutesLeft(1000, 5000)).toBe(0);
    expect(minutesLeft(125000, 5000)).toBe(2);
  });
});
