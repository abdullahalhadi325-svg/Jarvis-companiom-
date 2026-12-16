/**
 * Escalation bridge: Jarvis -> backend -> Muse (the brain).
 * No secrets in code. URL/token come from env for web testing and from
 * on-device pairing storage in production.
 */

const BACKEND_URL = import.meta.env.VITE_BACKEND_URL as string | undefined;
const DEVICE_TOKEN = import.meta.env.VITE_DEVICE_TOKEN as string | undefined;

export interface Escalation {
  text: string;
  /** STT confidence 0..1 when known; low confidence ships the recording too. */
  sttConfidence?: number;
  context?: Record<string, unknown>;
}

export interface EscalationResult {
  queued: boolean;
  id?: string;
  error?: string;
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
  if (!BACKEND_URL || !DEVICE_TOKEN) {
    writeOutbox([...readOutbox(), item]);
    return { queued: true, error: 'backend not configured yet' };
  }
  try {
    const res = await fetch(`${BACKEND_URL}/escalations`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${DEVICE_TOKEN}`,
      },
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

/** Retry queued escalations when connectivity returns. */
export async function flushOutbox(): Promise<number> {
  const items = readOutbox();
  if (items.length === 0 || !BACKEND_URL || !DEVICE_TOKEN) return 0;
  const remaining: Escalation[] = [];
  let sent = 0;
  for (const item of items) {
    const result = await escalateToClaude(item);
    if (result.queued) remaining.push(item);
    else sent += 1;
  }
  writeOutbox(remaining);
  return sent;
}
