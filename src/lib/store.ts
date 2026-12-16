import { useEffect, useState } from 'react';

/** Tiny persisted state hook — settings/history live on-device. */
export function useStoredState<T>(key: string, initial: T) {
  const [value, setValue] = useState<T>(() => {
    try {
      const raw = localStorage.getItem(key);
      if (!raw) return initial;
      const parsed = JSON.parse(raw) as T;
      // Merge so new settings fields get defaults on existing installs.
      return initial && typeof initial === 'object' && !Array.isArray(initial)
        ? { ...initial, ...parsed }
        : parsed;
    } catch {
      return initial;
    }
  });
  useEffect(() => {
    localStorage.setItem(key, JSON.stringify(value));
  }, [key, value]);
  return [value, setValue] as const;
}

export interface HistoryEntry {
  id: string;
  at: number;
  text: string;
  route: 'reflex' | 'Muse' | 'queued';
}

export interface Settings {
  /** UI language. Bangla script by default; English toggle remains. */
  language: 'bn' | 'en';
  /** Main language of STT/TTS/SLM/replies. Bangla (bn-BD) per Hadi. */
  primaryLanguage: 'bn' | 'en';
  /** Secondary/fallback language. */
  secondaryLanguage: 'bn' | 'en';
  theme: 'system' | 'light' | 'dark';
  wakeWord: boolean;
  headsUpMinutes: number;
  emergencyPassMinutes: number;
  azanRingtone: string;
  /** Speak replies aloud (bn-BD voice by default). */
  voiceReply: boolean;
  // Prayer module — nothing hard-coded, all editable in Settings.
  azanEnabled: boolean;
  prayerReminderIntervalMin: number;
  prayerReminderMaxCount: number;
  fajrStrict: boolean;
  // Focus lock
  studyStart: string; // "17:00"
  studyEnd: string;   // "22:00"
  focusBlockedApps: string[];
  // Custom phrases (varied, human — Hadi can edit every one)
  phraseAck: string;
  phrasePrayerReminder: string;
  phraseWake: string;
  // Location for prayer calc (Dhaka default until GPS granted)
  lat: number;
  lng: number;
  locationLabel: string;
  // Safety / escalation
  killSwitch: boolean;
  callScreenEnabled: boolean;
  noResponseMinutes: number;
  callScreenRingtone: string;
  prayerLock: boolean;
  wakeWordSensitivity: number;
}

export const DEFAULT_SETTINGS: Settings = {
  language: 'bn',
  primaryLanguage: 'bn',
  secondaryLanguage: 'en',
  theme: 'system',
  wakeWord: true,
  headsUpMinutes: 5,
  emergencyPassMinutes: 3,
  azanRingtone: 'default',
  voiceReply: true,
  azanEnabled: true,
  prayerReminderIntervalMin: 5,
  prayerReminderMaxCount: 6,
  fajrStrict: true,
  studyStart: '17:00',
  studyEnd: '22:00',
  focusBlockedApps: ['facebook', 'youtube', 'instagram'],
  phraseAck: 'আচ্ছা বস, check করতেছি।',
  phrasePrayerReminder: 'বস, {prayer}-এর সময় হয়ে গেছে।',
  phraseWake: 'বস, উঠো। ফজরের সময়।',
  lat: 23.8103,
  lng: 90.4125,
  locationLabel: 'ঢাকা',
  killSwitch: false,
  callScreenEnabled: true,
  noResponseMinutes: 2,
  callScreenRingtone: 'default',
  prayerLock: true,
  wakeWordSensitivity: 5,
};

export interface Reminder {
  id: string;
  text: string;
  at: number;
  /** When it should fire (ms epoch); 0 = note only. */
  fireAt: number;
  done: boolean;
  /** Native alarm id, for cancellation. */
  alarmId?: number;
}
