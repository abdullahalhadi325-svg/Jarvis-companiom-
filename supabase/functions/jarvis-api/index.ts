// Jarvis backend API — Supabase Edge Function (Deno).
// Brain: Muse. Phone: ears/mouth/hands. This function: the bridge.
//
// Auth: Authorization: Bearer <key>. The key is SHA-256 hashed and looked
// up in public.api_keys (role 'muse' | 'device', revoked_at is null).
// Tables have RLS with no policies; only this function (service role,
// after the bearer check) can touch them. No secrets in code: SUPABASE_URL
// and SUPABASE_SERVICE_ROLE_KEY come from the Edge Function environment.
//
// Deploy with --no-verify-jwt (we do our own bearer auth, keys are not JWTs):
//   supabase functions deploy jarvis-api --no-verify-jwt
// Base URL: https://<project-ref>.supabase.co/functions/v1/jarvis-api

const SUPABASE_URL = Deno.env.get("SUPABASE_URL")!;
const SERVICE_KEY = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ??
  (() => { try { return JSON.parse(Deno.env.get("SUPABASE_SECRET_KEYS") ?? "{}").default ?? ""; } catch { return ""; } })();

const ALLOWLIST = new Set([
  "get_storage", "get_battery", "open_app", "open_camera", "torch",
  "speak", "set_reminder", "list_notifications", "get_location",
]);

type Role = "muse" | "device";

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

async function sha256Hex(text: string): Promise<string> {
  const digest = await crypto.subtle.digest(
    "SHA-256",
    new TextEncoder().encode(text),
  );
  return [...new Uint8Array(digest)]
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

/** PostgREST call with the service-role key (bypasses RLS). */
async function db(
  path: string,
  init: RequestInit = {},
): Promise<{ status: number; data: unknown }> {
  const res = await fetch(`${SUPABASE_URL}/rest/v1/${path}`, {
    ...init,
    headers: {
      apikey: SERVICE_KEY,
      Authorization: `Bearer ${SERVICE_KEY}`,
      "Content-Type": "application/json",
      Prefer: "return=representation",
      ...(init.headers ?? {}),
    },
  });
  const text = await res.text();
  let data: unknown = null;
  try {
    data = text ? JSON.parse(text) : null;
  } catch {
    data = text;
  }
  return { status: res.status, data };
}

async function authenticate(req: Request): Promise<Role | null> {
  const header = req.headers.get("authorization") ?? "";
  const key = header.startsWith("Bearer ") ? header.slice(7).trim() : "";
  if (!key) return null;
  const hash = await sha256Hex(key);
  const anon = Deno.env.get("SUPABASE_ANON_KEY") ?? (() => { try { return JSON.parse(Deno.env.get("SUPABASE_PUBLISHABLE_KEYS") ?? "{}").default ?? ""; } catch { return ""; } })();
  const res = await fetch(`${SUPABASE_URL}/rest/v1/rpc/jarvis_auth`, { method: "POST", headers: { apikey: anon, Authorization: `Bearer ${anon}`, "Content-Type": "application/json" }, body: JSON.stringify({ p_hash: hash }) });
  const data = await res.json().catch(() => null);
  return (data === "muse" || data === "device") ? data : null;
}

/** Stale pending/sent commands become expired; never silently retried. */
async function expireOldCommands(): Promise<void> {
  await db("rpc/expire_old_commands", { method: "POST", body: "{}" });
}

async function readBody(req: Request): Promise<Record<string, unknown>> {
  try {
    return (await req.json()) as Record<string, unknown>;
  } catch {
    return {};
  }
}

Deno.serve(async (req: Request) => {
  const url = new URL(req.url);
  // Strip /functions/v1/jarvis-api and an optional /api prefix so both
  // .../jarvis-api/commands and .../jarvis-api/api/commands work.
  const path = url.pathname
    .replace(/^.*\/jarvis-api/, "")
    .replace(/^\/api/, "")
    .replace(/\/$/, "") || "/";
  const method = req.method;
  const seg = path.split("/").filter(Boolean);

  if (path === "/health") return json({ ok: true });

  const role = await authenticate(req);
  if (!role) return json({ error: "unauthorized" }, 401);

  const need = (r: Role) =>
    role === r ? null : json({ error: `requires ${r} key` }, 403);

  // ---------------------------------------------------------- Muse role
  // POST /commands {type, params} -> 201 command
  if (method === "POST" && path === "/commands") {
    const denied = need("muse");
    if (denied) return denied;
    const body = await readBody(req);
    const type = String(body.type ?? "");
    if (!ALLOWLIST.has(type)) {
      return json({ error: `command type not allowlisted: ${type}` }, 400);
    }
    const { status, data } = await db("commands", {
      method: "POST",
      body: JSON.stringify({ type, params: body.params ?? {} }),
    });
    if (status >= 300) return json({ error: "insert failed", detail: data }, 500);
    return json((data as unknown[])[0], 201);
  }

  // GET /commands/:id -> command with status/result
  if (method === "GET" && seg[0] === "commands" && seg.length === 2) {
    const denied = need("muse");
    if (denied) return denied;
    await expireOldCommands();
    const { data } = await db(`commands?id=eq.${seg[1]}&select=*&limit=1`);
    const row = (data as unknown[])?.[0];
    return row ? json(row) : json({ error: "not found" }, 404);
  }

  // GET /device/status -> last heartbeat + online flag (seen < 2 min)
  if (method === "GET" && path === "/device/status") {
    const denied = need("muse");
    if (denied) return denied;
    const { data } = await db("device_status?id=eq.1&select=*&limit=1");
    const row = (data as Array<Record<string, unknown>>)?.[0] ?? null;
    const online = row?.last_seen_at
      ? Date.now() - new Date(String(row.last_seen_at)).getTime() < 120_000
      : false;
    return json({ ...(row ?? {}), online });
  }

  // GET /escalations?status=waiting
  if (method === "GET" && path === "/escalations") {
    const denied = need("muse");
    if (denied) return denied;
    const status = url.searchParams.get("status") ?? "waiting";
    const { data } = await db(
      `escalations?status=eq.${encodeURIComponent(status)}&select=*&order=created_at.asc`,
    );
    return json({ items: data ?? [] });
  }

  // POST /escalations/:id/answer {answer_text, commands?}
  if (
    method === "POST" && seg[0] === "escalations" && seg.length === 3 &&
    seg[2] === "answer"
  ) {
    const denied = need("muse");
    if (denied) return denied;
    const body = await readBody(req);
    const commands = Array.isArray(body.commands) ? body.commands : [];
    for (const c of commands as Array<Record<string, unknown>>) {
      if (!ALLOWLIST.has(String(c.type ?? ""))) {
        return json({ error: `command type not allowlisted: ${c.type}` }, 400);
      }
    }
    const { status, data } = await db(`escalations?id=eq.${seg[1]}`, {
      method: "PATCH",
      body: JSON.stringify({
        status: "answered",
        answer_text: body.answer_text ?? null,
        answer_commands: commands,
        answered_at: new Date().toISOString(),
      }),
    });
    if (status >= 300) return json({ error: "update failed", detail: data }, 500);
    const row = (data as unknown[])?.[0];
    return row ? json(row) : json({ error: "not found" }, 404);
  }

  // --------------------------------------------------------- device role
  // GET /device/commands/pending -> pending commands, marked "sent"
  if (method === "GET" && path === "/device/commands/pending") {
    const denied = need("device");
    if (denied) return denied;
    await expireOldCommands();
    const { data } = await db(
      "commands?status=eq.pending&select=*&order=created_at.asc",
    );
    const rows = (data as Array<{ id: string }>) ?? [];
    if (rows.length > 0) {
      const ids = rows.map((r) => r.id).join(",");
      await db(`commands?id=in.(${ids})`, {
        method: "PATCH",
        body: JSON.stringify({ status: "sent" }),
      });
    }
    return json({ items: rows });
  }

  // POST /device/commands/:id/result {status: done|failed, result?, error?}
  if (
    method === "POST" && seg[0] === "device" && seg[1] === "commands" &&
    seg.length === 4 && seg[3] === "result"
  ) {
    const denied = need("device");
    if (denied) return denied;
    const body = await readBody(req);
    const status = body.status === "failed" ? "failed" : "done";
    const { status: httpStatus, data } = await db(
      `commands?id=eq.${seg[2]}&status=in.(pending,sent)`,
      {
        method: "PATCH",
        body: JSON.stringify({
          status,
          result: body.result ?? null,
          error: body.error ?? null,
        }),
      },
    );
    if (httpStatus >= 300) {
      return json({ error: "update failed", detail: data }, 500);
    }
    const row = (data as unknown[])?.[0];
    return row
      ? json(row)
      : json({ error: "not found or already finished/expired" }, 404);
  }

  // POST /device/heartbeat {battery, charging, storage_free_gb, network, app_version}
  if (method === "POST" && path === "/device/heartbeat") {
    const denied = need("device");
    if (denied) return denied;
    const body = await readBody(req);
    const { status, data } = await db("device_status?on_conflict=id", {
      method: "POST",
      headers: { Prefer: "resolution=merge-duplicates,return=representation" },
      body: JSON.stringify({
        id: 1,
        battery: body.battery ?? null,
        charging: body.charging ?? null,
        storage_free_gb: body.storage_free_gb ?? null,
        network: body.network ?? null,
        app_version: body.app_version ?? null,
        last_seen_at: new Date().toISOString(),
      }),
    });
    if (status >= 300) return json({ error: "upsert failed", detail: data }, 500);
    return json({ ok: true });
  }

  // POST /device/escalations {text, context} -> 201 {id, status: waiting}
  if (method === "POST" && path === "/device/escalations") {
    const denied = need("device");
    if (denied) return denied;
    const body = await readBody(req);
    if (!body.text) return json({ error: "text required" }, 400);
    const context = {
      ...((body.context as Record<string, unknown>) ?? {}),
      ...(body.sttConfidence !== undefined
        ? { stt_confidence: body.sttConfidence }
        : {}),
      ...(body.language ? { language: body.language } : {}),
    };
    const { status, data } = await db("escalations", {
      method: "POST",
      body: JSON.stringify({ text: body.text, context }),
    });
    if (status >= 300) return json({ error: "insert failed", detail: data }, 500);
    return json((data as unknown[])[0], 201);
  }

  // GET /device/escalations/:id -> answer when Muse has replied
  if (
    method === "GET" && seg[0] === "device" && seg[1] === "escalations" &&
    seg.length === 3
  ) {
    const denied = need("device");
    if (denied) return denied;
    const { data } = await db(`escalations?id=eq.${seg[2]}&select=*&limit=1`);
    const row = (data as unknown[])?.[0];
    return row ? json(row) : json({ error: "not found" }, 404);
  }

  return json({ error: "no such route", method, path }, 404);
});
