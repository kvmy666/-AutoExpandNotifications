/**
 * AutoExpand report relay (Cloudflare Worker).
 *
 * POST / receives one report ZIP and forwards it to Telegram `sendDocument`. The bot token is a
 * Worker secret (`TELEGRAM_BOT_TOKEN`), never in this file and never in the APK. The app carries
 * only the relay URL and a shared `RELAY_KEY` (a noise filter, not a secret).
 *
 * Rate limit: one global 2 s gate, then a 60 s per-caller-IP gate, both in the LIMITER Durable
 * Object. A sequential ticket number is allocated in the same object and returned to the app.
 *
 * Required secrets (set with `wrangler secret put`):
 *   TELEGRAM_BOT_TOKEN, TELEGRAM_CHAT_ID, RELAY_KEY
 * Required binding: LIMITER (RateLimiter Durable Object).
 *
 * Deploying is a release action and is not part of the R5 build.
 */

const MAX_BYTES = 5 * 1024 * 1024;
const COOLDOWN_SECONDS = 60;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "GET" && url.pathname === "/health") {
      return json({ ok: true });
    }
    if (request.method !== "POST" || url.pathname !== "/") {
      return json({ ok: false, error: "method" }, 405);
    }
    return handleUpload(request, env);
  },
};

async function handleUpload(request, env) {
  if (!env.RELAY_KEY) return json({ ok: false, error: "relay_key_missing" }, 503);
  if (request.headers.get("x-autoexpand-key") !== env.RELAY_KEY) {
    return json({ ok: false, error: "forbidden" }, 403);
  }
  if (!env.TELEGRAM_BOT_TOKEN || !env.TELEGRAM_CHAT_ID) {
    return json({ ok: false, error: "telegram_not_configured" }, 503);
  }

  const ip = request.headers.get("cf-connecting-ip") || "unknown";
  const globalGate = await env.LIMITER.get(env.LIMITER.idFromName("global")).fetch(
    "https://do/",
    { method: "POST", body: JSON.stringify({ cooldownMs: 2000 }) }
  );
  if (globalGate.status === 429) return json({ ok: false, error: "rate_limited" }, 429);

  const gate = await env.LIMITER.get(env.LIMITER.idFromName(ip)).fetch(
    "https://do/",
    { method: "POST", body: JSON.stringify({ cooldownMs: COOLDOWN_SECONDS * 1000 }) }
  );
  if (gate.status === 429) return json({ ok: false, error: "rate_limited" }, 429);

  let form;
  try {
    form = await request.formData();
  } catch {
    return json({ ok: false, error: "bad_form" }, 400);
  }
  const document = form.get("document");
  if (!(document instanceof File)) return json({ ok: false, error: "no_document" }, 400);
  if (document.size > MAX_BYTES) return json({ ok: false, error: "too_large" }, 413);

  const ticket = await nextTicket(env);
  const rawCaption = String(form.get("caption") || "").slice(0, 200);
  const caption = rawCaption.replace(/^Ticket #\S+/, `Ticket #${ticket}`);

  const telegram = new FormData();
  telegram.append("chat_id", env.TELEGRAM_CHAT_ID);
  if (caption) telegram.append("caption", caption);
  telegram.append("document", document, document.name || "autoexpand-report.zip");

  const res = await fetch(
    `https://api.telegram.org/bot${env.TELEGRAM_BOT_TOKEN}/sendDocument`,
    { method: "POST", body: telegram }
  );
  if (!res.ok) {
    const detail = (await res.text()).slice(0, 200);
    return json({ ok: false, error: "telegram", status: res.status, detail }, 502);
  }
  return json({ ok: true, ticket });
}

async function nextTicket(env) {
  const res = await env.LIMITER.get(env.LIMITER.idFromName("ticket-seq")).fetch(
    "https://do/",
    { method: "POST", body: JSON.stringify({ action: "next" }) }
  );
  const n = Number(await res.text());
  return String(Number.isFinite(n) ? n : 0).padStart(6, "0");
}

/** One instance per gate key; stores the last accepted time and the ticket sequence. */
export class RateLimiter {
  constructor(state) {
    this.state = state;
  }

  async fetch(request) {
    let body = {};
    try {
      body = await request.json();
    } catch {
      body = {};
    }
    if (body && body.action === "next") {
      const current = Number(await this.state.storage.get("ticket")) || 0;
      const next = current + 1;
      await this.state.storage.put("ticket", next);
      return new Response(String(next), { status: 200 });
    }
    const cooldownMs = Number(body?.cooldownMs) || 0;
    const now = Date.now();
    const last = (await this.state.storage.get("last")) || 0;
    if (cooldownMs > 0 && now - last < cooldownMs) {
      return new Response("", { status: 429 });
    }
    await this.state.storage.put("last", now);
    return new Response("", { status: 200 });
  }
}

function json(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}
