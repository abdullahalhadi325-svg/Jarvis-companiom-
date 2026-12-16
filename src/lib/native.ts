/**
 * Bridge to the JarvisNative Capacitor plugin (Kotlin).
 * On web (no plugin) everything reports honestly as unavailable —
 * permission states are never faked.
 */
import { Capacitor, registerPlugin } from '@capacitor/core';

export interface PermissionStates {
  mic: boolean;
  notifications: boolean;
  accessibility: boolean;
  usage: boolean;
  overlay: boolean;
  alarms: boolean;
  battery: boolean;
  media: boolean;
  location: boolean;
  camera: boolean;
}

export interface DeviceStatus {
  batteryPercent: number;
  charging: boolean;
  storageFreeBytes: number;
  storageTotalBytes: number;
  network: string;
  androidVersion: string;
  sdkInt: number;
  model: string;
}

export interface ModelFile {
  file: string;
  bytes: number;
}

interface JarvisNativePlugin {
  getPermissionStates(): Promise<PermissionStates>;
  requestPermission(options: { name: string }): Promise<{ opened: string }>;
  getDeviceStatus(): Promise<DeviceStatus>;
  openApp(options: { app: string }): Promise<{ opened: string }>;
  setTorch(options: { on: boolean }): Promise<{ on: boolean }>;
  listModels(): Promise<{ models: ModelFile[] }>;
  downloadModel(options: { url: string; file: string; sha256?: string }): Promise<ModelFile>;
  deleteModel(options: { file: string }): Promise<{ deleted: boolean }>;
  scheduleReminder(options: { id: number; title: string; body: string; atMillis: number }): Promise<{ scheduled: number }>;
  cancelReminder(options: { id: number }): Promise<{ cancelled: number }>;
  getUsageReport(options: { days: number }): Promise<{ apps: UsageApp[] }>;
  scanStorage(): Promise<StorageScan>;
  getNotifications(): Promise<{ items: NotificationItem[] }>;
  clearNotifications(): Promise<{ cleared: boolean }>;
  setFocusLock(options: { untilMillis: number; blockedPackages: string[] }): Promise<{ lockUntil: number }>;
  setEmergencyPass(options: { minutes: number }): Promise<{ passUntil: number }>;
  getFocusState(): Promise<FocusState>;
  getLocation(): Promise<{ lat: number; lng: number; at: number }>;
  getNetworkUsage(options: { days: number }): Promise<NetworkUsage>;
  getContacts(): Promise<{ contacts: Contact[] }>;
  callNumber(options: { number: string }): Promise<{ dialing: string }>;
  getInstalledApps(): Promise<{ apps: InstalledApp[] }>;
  addListener(
    event: 'modelDownloadProgress',
    listener: (data: { file: string; percent: number; bytes: number; totalBytes: number }) => void,
  ): Promise<{ remove: () => void }>;
}

export interface UsageApp { package: string; label: string; foregroundMs: number }
export interface ScanEntry { name: string; size: number; path: string; kind: string }
export interface StorageScan {
  totals: Record<string, { count: number; bytes: number }>;
  largeFiles: ScanEntry[];
  duplicates: { name: string; size: number; count: number; paths: string[] }[];
  fileCount: number;
  storageFreeBytes: number;
  storageTotalBytes: number;
}
export interface NotificationItem { app: string; title: string; text: string; at: number }
export interface FocusState {
  lockUntil: number; passUntil: number; blocked: string;
  lastBlocked: string; lastBlockedAt: number;
}

export interface NetworkUsage {
  wifiBytes: number; mobileBytes: number;
  perApp: { package: string; label: string; bytes: number }[];
}
export interface Contact { name: string; number: string }
export interface InstalledApp { package: string; label: string; lastUsed: number }

const JarvisNative = registerPlugin<JarvisNativePlugin>('JarvisNative');

export const isNative = Capacitor.isNativePlatform();

const ALL_FALSE: PermissionStates = {
  mic: false, notifications: false, accessibility: false, usage: false,
  overlay: false, alarms: false, battery: false, media: false,
  location: false, camera: false,
};

export async function getPermissionStates(): Promise<PermissionStates> {
  if (!isNative) return ALL_FALSE;
  try {
    return await JarvisNative.getPermissionStates();
  } catch {
    return ALL_FALSE;
  }
}

export async function requestPermission(name: string): Promise<void> {
  if (!isNative) return;
  try { await JarvisNative.requestPermission({ name }); } catch { /* user can retry */ }
}

export async function getDeviceStatus(): Promise<DeviceStatus | null> {
  if (!isNative) return null;
  try {
    return await JarvisNative.getDeviceStatus();
  } catch {
    return null;
  }
}

export async function openApp(app: string): Promise<boolean> {
  if (!isNative) return false;
  try {
    await JarvisNative.openApp({ app: app.toLowerCase() });
    return true;
  } catch {
    return false;
  }
}

export async function setTorch(on: boolean): Promise<boolean> {
  if (!isNative) return false;
  try {
    await JarvisNative.setTorch({ on });
    return true;
  } catch {
    return false;
  }
}

export async function listModelFiles(): Promise<ModelFile[]> {
  if (!isNative) return [];
  try {
    return (await JarvisNative.listModels()).models;
  } catch {
    return [];
  }
}

export async function downloadModel(
  url: string,
  file: string,
  onProgress: (percent: number) => void,
  sha256?: string,
): Promise<boolean> {
  if (!isNative) return false;
  const handle = await JarvisNative.addListener('modelDownloadProgress', (d) => {
    if (d.file === file) onProgress(d.percent);
  });
  try {
    await JarvisNative.downloadModel({ url, file, sha256 });
    return true;
  } catch {
    return false;
  } finally {
    handle.remove();
  }
}

export async function deleteModelFile(file: string): Promise<void> {
  if (!isNative) return;
  try {
    await JarvisNative.deleteModel({ file });
  } catch {
    /* already gone */
  }
}

/** Speak a reply. Bangla voice by default, per Hadi's language rule. */
export function speak(text: string, language: 'bn' | 'en'): void {
  try {
    const utter = new SpeechSynthesisUtterance(text);
    utter.lang = language === 'bn' ? 'bn-BD' : 'en-US';
    utter.rate = 1.0;
    window.speechSynthesis.cancel();
    window.speechSynthesis.speak(utter);
  } catch {
    /* TTS unavailable — text reply still shows */
  }
}

export async function scheduleReminder(id: number, title: string, body: string, atMillis: number): Promise<boolean> {
  if (!isNative) return false;
  try { await JarvisNative.scheduleReminder({ id, title, body, atMillis }); return true; }
  catch { return false; }
}
export async function cancelReminder(id: number): Promise<void> {
  if (!isNative) return;
  try { await JarvisNative.cancelReminder({ id }); } catch { /* gone */ }
}
export async function getUsageReport(days = 1): Promise<UsageApp[]> {
  if (!isNative) return [];
  try { return (await JarvisNative.getUsageReport({ days })).apps; } catch { return []; }
}
export async function scanStorage(): Promise<StorageScan | null> {
  if (!isNative) return null;
  try { return await JarvisNative.scanStorage(); } catch { return null; }
}
export async function getNotifications(): Promise<NotificationItem[]> {
  if (!isNative) return [];
  try { return (await JarvisNative.getNotifications()).items; } catch { return []; }
}
export async function clearNotifications(): Promise<void> {
  if (!isNative) return;
  try { await JarvisNative.clearNotifications(); } catch { /* noop */ }
}
export async function setFocusLock(untilMillis: number, blockedPackages: string[]): Promise<boolean> {
  if (!isNative) return false;
  try { await JarvisNative.setFocusLock({ untilMillis, blockedPackages }); return true; }
  catch { return false; }
}
export async function setEmergencyPass(minutes: number): Promise<number> {
  if (!isNative) return Date.now() + minutes * 60000;
  try { return (await JarvisNative.setEmergencyPass({ minutes })).passUntil; }
  catch { return Date.now() + minutes * 60000; }
}
export async function getFocusState(): Promise<FocusState | null> {
  if (!isNative) return null;
  try { return await JarvisNative.getFocusState(); } catch { return null; }
}
export async function getNativeLocation(): Promise<{ lat: number; lng: number } | null> {
  if (!isNative) return null;
  try { const l = await JarvisNative.getLocation(); return { lat: l.lat, lng: l.lng }; }
  catch { return null; }
}

export async function getNetworkUsage(days = 1): Promise<NetworkUsage | null> {
  if (!isNative) return null;
  try { return await JarvisNative.getNetworkUsage({ days }); } catch { return null; }
}
export async function getContacts(): Promise<Contact[]> {
  if (!isNative) return [];
  try { return (await JarvisNative.getContacts()).contacts; } catch { return []; }
}
export async function callNumber(number: string): Promise<boolean> {
  if (!isNative) return false;
  try { await JarvisNative.callNumber({ number }); return true; } catch { return false; }
}
export async function getInstalledApps(): Promise<InstalledApp[]> {
  if (!isNative) return [];
  try { return (await JarvisNative.getInstalledApps()).apps; } catch { return []; }
}
