# AutoExpand report relay (Cloudflare Worker)

One job: `POST /` takes a report ZIP and forwards it to the owner's Telegram chat with
`sendDocument`. The bot token is a Worker secret; the APK never contains it.

## Routes

| Route | Method | Purpose |
|---|---|---|
| `/` | POST | Upload one `multipart/form-data` report. Requires `X-AutoExpand-Key: <RELAY_KEY>`. Returns `{"ok":true,"ticket":"000123"}`. |
| `/health` | GET | `{"ok":true}` |

- File cap **5 MB** (`413 too_large`).
- Rate limit: global **2 s** then per-IP **60 s**, enforced by the `LIMITER` Durable Object
  (`429 rate_limited`).
- A sequential 6-digit ticket is allocated by the `ticket-seq` Durable Object instance and
  substituted into the caption (`Ticket #PENDING` → `Ticket #000123`).
- The document goes only to `TELEGRAM_CHAT_ID` (a private owner chat).

## Secrets (names only)

Set with `wrangler secret put`; none is stored in the repository or the APK.

```
TELEGRAM_BOT_TOKEN
TELEGRAM_CHAT_ID
RELAY_KEY
```

`RELAY_KEY` is the shared request key; it filters noise and is not a secret, but it is still not
committed. The app reads `RELAY_URL` and `RELAY_KEY` from Gradle properties at build time; both
are empty in the committed tree.

## Deploy (owner action only)

```bash
cd relay
npx wrangler login
npx wrangler secret put TELEGRAM_BOT_TOKEN
npx wrangler secret put TELEGRAM_CHAT_ID
npx wrangler secret put RELAY_KEY
npx wrangler deploy
```

Then build the APK with:

```bash
./gradlew :app:assembleRelease -PRELAY_URL=https://<worker>.workers.dev -PRELAY_KEY=<shared-key>
```

R5 does **not** deploy this Worker and does **not** send any network request.
