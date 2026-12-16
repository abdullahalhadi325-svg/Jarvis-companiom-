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
};
