/**
 * Escalation bridge: Jarvis -> backend -> Muse (the brain).
 * Backend: Supabase Edge Function `jarvis-api` (see supabase/README.md).
 * No secrets in code. URL/token come from env for web testing and from
 * on-device pairing storage in production.
 *
 * VITE_BACKEND_URL = https://<ref>.supabase.co/functions/v1/jarvis-api
 * VITE_DEVICE_TOKEN = device bearer token (phone role only)
 */

export const DEFAULT_BACKEND_URL='https://eoaiibfadxhqkfmggthn.supabase.co/functions/v1/jarvis-api';
const URL_KEY='jarvis.backendUrl'; const TOKEN_KEY='jarvis.deviceToken';
function ls(k:string){try{return localStorage.getItem(k)||''}catch{return ''}}
export function getBackendUrl(){return (ls(URL_KEY)||(import.meta.env.VITE_BACKEND_URL as string|undefined)||DEFAULT_BACKEND_URL).replace(/\/$/,'');}
export function getDeviceToken(){return ls(TOKEN_KEY)||((import.meta.env.VITE_DEVICE_TOKEN as string|undefined)??'');}
export function savePairing(url:string,token:string){try{localStorage.setItem(URL_KEY,url.trim());localStorage.setItem(TOKEN_KEY,token.trim());}catch{}}

export interface Escalation {
  text: string;
  /** STT confidence 0..1 when known; low confidence ships the recording too. */
  sttConfidence?: number;
  language?: string;
  context?: Record<string, unknown>;
}

export interface EscalationResult {
  queued: boolean;
  id?: string;
  error?: string;
}

export interface EscalationAnswer {
  status: 'waiting' | 'answered' | 'expired';
  answer_text: string | null;
  answer_commands: Array<{ type: string; params?: Record<string, unknown> }>;
}

export interface Heartbeat {
  battery?: number;
  charging?: boolean;
  storage_free_gb?: number;
  network?: string;
  app_version?: string;
}

export function backendConfigured(): boolean {
  return Boolean(getBackendUrl() && getDeviceToken());
}

async function deviceFetch(path: string, init: RequestInit = {}): Promise<Response> {
  return fetch(`${getBackendUrl()}${path}`, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${getDeviceToken()}`,
      ...(init.headers ?? {}),
    },
  });
}

/** Outbox: escalations that could not be sent yet. Never lose a command. */
const OUTBOX_KEY = 'jarvis.outbox.v1';

export function readOutbox(): Escalation[] {
  try {
    return JSON.parse(localStorage.getItem(OUTBOX_KEY) ?? '[]') as Escalation[];
  } catch {
    return [];
  }
}

function writeOutbox(items: Escalation[]): void {
  localStorage.setItem(OUTBOX_KEY, JSON.stringify(items));
}

export async function escalateToClaude(item: Escalation): Promise<EscalationResult> {
  if (!backendConfigured()) {
    writeOutbox([...readOutbox(), item]);
    return { queued: true, error: 'backend not configured yet' };
  }
  try {
    const res = await deviceFetch('/device/escalations', {
      method: 'POST',
      body: JSON.stringify(item),
    });
    if (!res.ok) throw new Error(`backend ${res.status}`);
    const data = (await res.json()) as { id?: string };
    return { queued: false, id: data.id };
  } catch (err) {
    writeOutbox([...readOutbox(), item]);
    return { queued: true, error: err instanceof Error ? err.message : 'offline' };
  }
}

/**
 * Poll for Muse's answer to an escalation. Resolves with the answer, or
 * null on timeout (caller speaks a fallback / keeps it queued — never hangs
 * silently). Defaults: check every 5s for up to 3 minutes.
 */
export async function pollEscalationAnswer(
  id: string,
  { timeoutMs = 180_000, intervalMs = 5_000 }: { timeoutMs?: number; intervalMs?: number } = {},
): Promise<EscalationAnswer | null> {
  if (!backendConfigured()) return null;
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    try {
      const res = await deviceFetch(`/device/escalations/${id}`);
      if (res.ok) {
        const data = (await res.json()) as EscalationAnswer;
        if (data.status === 'answered') return data;
        if (data.status === 'expired') return null;
      }
    } catch {
      // offline blip: keep polling until the deadline
    }
    await new Promise((r) => setTimeout(r, intervalMs));
  }
  return null;
}

/** Heartbeat so Muse can see battery/storage/last-seen. Fire-and-forget. */
export async function sendHeartbeat(status: Heartbeat): Promise<boolean> {
  if (!backendConfigured()) return false;
  try {
    const res = await deviceFetch('/device/heartbeat', {
      method: 'POST',
      body: JSON.stringify(status),
    });
    return res.ok;
  } catch {
    return false;
  }
}

/** Fetch Muse's pending commands for the phone (marks them sent server-side). */
export async function fetchPendingCommands(): Promise<
  Array<{ id: string; type: string; params: Record<string, unknown> }>
> {
  if (!backendConfigured()) return [];
  try {
    const res = await deviceFetch('/device/commands/pending');
    if (!res.ok) return [];
    const data = (await res.json()) as {
      items?: Array<{ id: string; type: string; params: Record<string, unknown> }>;
    };
    return data.items ?? [];
  } catch {
    return [];
  }
}

export async function postCommandResult(
  id: string,
  status: 'done' | 'failed',
  result?: Record<string, unknown>,
  error?: string,
): Promise<boolean> {
  if (!backendConfigured()) return false;
  try {
    const res = await deviceFetch(`/device/commands/${id}/result`, {
      method: 'POST',
      body: JSON.stringify({ status, result, error }),
    });
    return res.ok;
  } catch {
    return false;
  }
}

/** Retry queued escalations when connectivity returns. */
export async function flushOutbox(): Promise<number> {
  const items = readOutbox();
  if (items.length === 0 || !backendConfigured()) return 0;
  writeOutbox([]);
  let sent = 0;
  for (const item of items) {
    const result = await escalateToClaude(item);
    if (!result.queued) sent += 1;
    // failures re-queue themselves inside escalateToClaude
  }
  return sent;
}

export async function testConnection(): Promise<{ok:boolean;error?:string}> {
  if(!getDeviceToken()) return {ok:false,error:'device token nai'};
  const ok = await sendHeartbeat({app_version:'20'});
  return ok?{ok:true}:{ok:false,error:'heartbeat fail — token/URL check koro'};
}
