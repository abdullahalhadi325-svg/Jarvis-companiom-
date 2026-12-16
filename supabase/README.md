# Jarvis backend (Supabase)

Project: `jarvis-backend`, ref `eoaiibfadxhqkfmggthn`, region Mumbai.
Tables `commands`, `escalations`, `device_status`, `api_keys` already exist
(RLS on, no policies — only the Edge Function's service role can touch them).

Function: `functions/jarvis-api/index.ts`
Base URL after deploy:
`https://eoaiibfadxhqkfmggthn.supabase.co/functions/v1/jarvis-api`

## Deploy (not done yet — needs Hadi's go-ahead)

```bash
# one-time: install CLI, log in, link
supabase login
supabase link --project-ref eoaiibfadxhqkfmggthn

# deploy (own bearer auth, keys are not JWTs, so skip JWT verification)
supabase functions deploy jarvis-api --no-verify-jwt
```

`SUPABASE_URL` and `SUPABASE_SERVICE_ROLE_KEY` are injected automatically
into Edge Functions. Never put the service-role key in the app or in git.

## Generate the two keys (hash only in DB)

Generate each key locally, e.g. `openssl rand -hex 32`. Keep the raw keys
out of chat and git: the Muse key goes into Muse's secure connect link,
the device token into the phone (Android Keystore / pairing screen).
Only the SHA-256 hash goes into the database:

```bash
# hash a key without printing it into shell history files
printf '%s' 'PASTE_KEY_HERE' | sha256sum
```

```sql
-- Dashboard -> SQL Editor. Replace the hashes; never paste raw keys here.
insert into public.api_keys (role, key_hash) values
  ('muse',   '<sha256-hex-of-muse-key>'),
  ('device', '<sha256-hex-of-device-token>');

-- revoke a key later:
-- update public.api_keys set revoked_at = now() where role = 'device';
```

## Endpoints

Muse key: `POST /commands`, `GET /commands/:id`, `GET /device/status`,
`GET /escalations?status=waiting`, `POST /escalations/:id/answer`.
Device key: `GET /device/commands/pending`,
`POST /device/commands/:id/result`, `POST /device/heartbeat`,
`POST /device/escalations`, `GET /device/escalations/:id`.
Command types are allowlisted server-side; commands expire after 5 minutes.

## Curl test loop (after deploy + keys)

```bash
BASE=https://eoaiibfadxhqkfmggthn.supabase.co/functions/v1/jarvis-api
MUSE_KEY=...    # from secure storage, not chat
DEVICE_KEY=...

# 1. Muse creates a speak command
curl -s -X POST $BASE/commands -H "Authorization: Bearer $MUSE_KEY" \
  -H 'Content-Type: application/json' \
  -d '{"type":"speak","params":{"text":"Boss, test","lang":"bn"}}'

# 2. Phone fetches pending (marks sent)
curl -s $BASE/device/commands/pending -H "Authorization: Bearer $DEVICE_KEY"

# 3. Phone posts result (use the id from step 1)
curl -s -X POST $BASE/device/commands/<id>/result \
  -H "Authorization: Bearer $DEVICE_KEY" -H 'Content-Type: application/json' \
  -d '{"status":"done","result":{"spoken":true}}'

# 4. Muse reads result + device status
curl -s $BASE/commands/<id> -H "Authorization: Bearer $MUSE_KEY"
curl -s $BASE/device/status -H "Authorization: Bearer $MUSE_KEY"

# 5. Escalation loop: phone asks, Muse answers, phone polls
curl -s -X POST $BASE/device/escalations -H "Authorization: Bearer $DEVICE_KEY" \
  -H 'Content-Type: application/json' -d '{"text":"Jarvis, kalke ki kaj ache?","context":{}}'
curl -s "$BASE/escalations?status=waiting" -H "Authorization: Bearer $MUSE_KEY"
curl -s -X POST $BASE/escalations/<id>/answer -H "Authorization: Bearer $MUSE_KEY" \
  -H 'Content-Type: application/json' -d '{"answer_text":"...","commands":[]}'
curl -s $BASE/device/escalations/<id> -H "Authorization: Bearer $DEVICE_KEY"

# heartbeat
curl -s -X POST $BASE/device/heartbeat -H "Authorization: Bearer $DEVICE_KEY" \
  -H 'Content-Type: application/json' \
  -d '{"battery":47,"charging":false,"storage_free_gb":2.5,"network":"mobile","app_version":"0.1.0"}'
```

App env (web testing only; production token lives on-device):
`VITE_BACKEND_URL=$BASE`, `VITE_DEVICE_TOKEN=<device token>`.
