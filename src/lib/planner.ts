/**
 * Prayer log / qaza accounting + focus-lock helpers.
 * Pure functions, unit-tested. Storage shapes live here so the UI
 * and (later) Muse summaries share one definition.
 */

export type PrayerId = 'fajr' | 'dhuhr' | 'asr' | 'maghrib' | 'isha';
export type PrayerStatus = 'prayed' | 'late' | 'missed' | 'qaza-done';

/** dateKey "2026-12-16" -> prayerId -> status */
export type PrayerLog = Record<string, Partial<Record<PrayerId, PrayerStatus>>>;

export const PRAYER_IDS: PrayerId[] = ['fajr', 'dhuhr', 'asr', 'maghrib', 'isha'];

export function dateKey(date = new Date()): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

/** Qaza still owed: missed and not yet made up. */
export function qazaOwed(log: PrayerLog): number {
  let owed = 0;
  for (const day of Object.values(log)) {
    for (const id of PRAYER_IDS) {
      if (day[id] === 'missed') owed += 1;
      if (day[id] === 'qaza-done') owed -= 0; // made up that day, no debt added
    }
  }
  return Math.max(0, owed);
}

export function dayScore(log: PrayerLog, key: string): { done: number; total: number } {
  const day = log[key] ?? {};
  const done = PRAYER_IDS.filter(
    (id) => day[id] === 'prayed' || day[id] === 'late' || day[id] === 'qaza-done',
  ).length;
  return { done, total: PRAYER_IDS.length };
}

/** Consecutive full days (all 5 prayed/late) ending today or yesterday. */
export function prayerStreak(log: PrayerLog, today = new Date()): number {
  let streak = 0;
  const cursor = new Date(today);
  // Today may still be in progress; don't break the streak for it.
  if (dayScore(log, dateKey(cursor)).done < 5) cursor.setDate(cursor.getDate() - 1);
  while (dayScore(log, dateKey(cursor)).done === 5) {
    streak += 1;
    cursor.setDate(cursor.getDate() - 1);
  }
  return streak;
}

export function lastNDays(n: number, today = new Date()): string[] {
  const keys: string[] = [];
  for (let i = n - 1; i >= 0; i--) {
    const d = new Date(today);
    d.setDate(d.getDate() - i);
    keys.push(dateKey(d));
  }
  return keys;
}

/* ---------- focus lock ---------- */

export const FOCUS_APPS: { id: string; label: string; pkg: string }[] = [
  { id: 'facebook', label: 'Facebook', pkg: 'com.facebook.katana' },
  { id: 'messenger', label: 'Messenger', pkg: 'com.facebook.orca' },
  { id: 'whatsapp', label: 'WhatsApp', pkg: 'com.whatsapp' },
  { id: 'youtube', label: 'YouTube', pkg: 'com.google.android.youtube' },
  { id: 'instagram', label: 'Instagram', pkg: 'com.instagram.android' },
  { id: 'chrome', label: 'Chrome', pkg: 'com.android.chrome' },
  { id: 'telegram', label: 'Telegram', pkg: 'org.telegram.messenger' },
];

export function packagesFor(appIds: string[]): string[] {
  return FOCUS_APPS.filter((a) => appIds.includes(a.id)).map((a) => a.pkg);
}

/** "17:00" today -> ms epoch; if already past, tomorrow. */
export function timeTodayOrTomorrow(hhmm: string, now = new Date()): number {
  const [h, m] = hhmm.split(':').map(Number);
  const d = new Date(now);
  d.setHours(h || 0, m || 0, 0, 0);
  if (d.getTime() <= now.getTime()) d.setDate(d.getDate() + 1);
  return d.getTime();
}

export function minutesLeft(untilMillis: number, now = Date.now()): number {
  return Math.max(0, Math.ceil((untilMillis - now) / 60000));
}
