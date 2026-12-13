const MAX_BYTES = 5 * 1024 * 1024;
const TTL_MS = 10 * 60 * 1000;
const FILE = /^\/files\/([a-f0-9-]{36})\.gpx$/;
const encoder = new TextEncoder();
const cors = { "Access-Control-Allow-Origin": "https://mapy.com", Vary: "Origin" };

function reply(value, status = 200) {
  return new Response(JSON.stringify(value), {
    status, headers: { "Content-Type": "application/json", "Cache-Control": "no-store" },
  });
}

function decodeBase64(value) {
  if (!/^[\w-]+$/.test(value)) throw new Error("encoding");
  return Uint8Array.from(atob(value.replace(/-/g, "+").replace(/_/g, "/")), c => c.charCodeAt(0));
}

async function identity(request, env, now) {
  const token = request.headers.get("Authorization")?.match(/^Bearer ([\w-]+\.[\w-]+)$/)?.[1];
  if (!token || token.length > 2048) return null;
  try {
    const [payload, signature] = token.split(".");
    const key = await crypto.subtle.importKey("raw", encoder.encode(env.TOKEN_SIGNING_KEY),
      { name: "HMAC", hash: "SHA-256" }, false, ["verify"]);
    if (!await crypto.subtle.verify("HMAC", key, decodeBase64(signature), encoder.encode(payload))) return null;
    const claims = JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(decodeBase64(payload)));
    if (claims.scope !== "gpx-upload" || !/^[a-f0-9-]{36}$/.test(claims.sub) ||
        !Number.isSafeInteger(claims.exp) || claims.exp * 1000 <= now) return null;
    return claims.sub;
  } catch { return null; }
}

async function limitedBody(request) {
  const length = request.headers.get("Content-Length");
  if (length !== null && (!/^\d+$/.test(length) || Number(length) > MAX_BYTES)) return null;
  if (!request.body) return null;
  const reader = request.body.getReader();
  const parts = [];
  let total = 0;
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > MAX_BYTES) { await reader.cancel(); return null; }
      parts.push(value);
    }
  } finally { reader.releaseLock(); }
  const bytes = new Uint8Array(total);
  let offset = 0;
  for (const part of parts) { bytes.set(part, offset); offset += part.byteLength; }
  return bytes;
}

// Envelope checks only: no DTDs or custom entities; Mapy performs full GPX/XML validation.
function gpxEnvelope(bytes) {
  try {
    const xml = new TextDecoder("utf-8", { fatal: true }).decode(bytes).trim();
    if (/<!DOCTYPE|<!ENTITY/i.test(xml)) return false;
    return /^(?:<\?xml\s[^?]*\?>\s*)?<gpx(?:\s|>)/.test(xml) &&
      /xmlns\s*=\s*["']http:\/\/www\.topografix\.com\/GPX\/1\/[01]["']/.test(xml) &&
      /<\/(?:gpx)>\s*$/.test(xml) && /<(?:trkpt|rtept|wpt)\s/.test(xml);
  } catch { return false; }
}

export async function handle(request, env, now = Date.now()) {
  if (!env.GPX || !env.TOKEN_SIGNING_KEY || env.TOKEN_SIGNING_KEY.length < 32 || !env.UPLOAD_LIMITER) {
    return reply({ error: "Transfer service is not configured" }, 503);
  }
  const url = new URL(request.url);
  const match = FILE.exec(url.pathname);
  if (request.method === "OPTIONS" && match) return new Response(null, {
    status: 204, headers: { ...cors, "Cache-Control": "no-store", "Access-Control-Allow-Methods": "GET, HEAD, OPTIONS" },
  });
  if (request.method === "POST" && url.pathname === "/v1/transfers") {
    const owner = await identity(request, env, now);
    if (!owner) return reply({ error: "Invalid or expired upload token" }, 401);
    if (!(await env.UPLOAD_LIMITER.limit({ key: owner })).success) return reply({ error: "Too many uploads" }, 429);
    if (request.headers.get("Content-Type")?.split(";")[0].trim() !== "application/gpx+xml") {
      return reply({ error: "Expected application/gpx+xml" }, 415);
    }
    const bytes = await limitedBody(request);
    if (!bytes) return reply({ error: "GPX exceeds 5 MiB" }, 413);
    if (!gpxEnvelope(bytes)) return reply({ error: "Invalid GPX envelope" }, 400);
    const id = crypto.randomUUID();
    const expiresAt = now + TTL_MS;
    await env.GPX.put(`transfers/${id}.gpx`, bytes, {
      httpMetadata: { contentType: "application/gpx+xml", cacheControl: "no-store" },
      customMetadata: { owner, expiresAt: String(expiresAt) },
    });
    return reply({ url: `${url.origin}/files/${id}.gpx`, expiresAt }, 201);
  }
  if (match && ["GET", "HEAD", "DELETE"].includes(request.method)) {
    const key = `transfers/${match[1]}.gpx`;
    // HEAD/DELETE use metadata only; never consume the object on a read.
    const object = request.method === "GET" ? await env.GPX.get(key) : await env.GPX.head(key);
    if (!object) return reply({ error: "Not found" }, 404);
    if (request.method === "DELETE") {
      const owner = await identity(request, env, now);
      if (!owner || owner !== object.customMetadata?.owner) return reply({ error: "Unauthorized" }, 401);
      await env.GPX.delete(key);
      return new Response(null, { status: 204, headers: { "Cache-Control": "no-store" } });
    }
    if (!Number.isFinite(Number(object.customMetadata?.expiresAt)) || Number(object.customMetadata?.expiresAt) <= now) {
      // Cron cleans physical bytes; expiry is enforced even if cron did not run.
      if (request.method === "GET") await object.body?.cancel();
      return reply({ error: "Link expired" }, 410);
    }
    return new Response(request.method === "HEAD" ? null : object.body, {
      headers: { ...cors, "Content-Type": "application/gpx+xml", "Cache-Control": "no-store",
        "Content-Length": String(object.size), "X-Content-Type-Options": "nosniff" },
    });
  }
  return reply({ error: "Not found" }, 404);
}

export async function cleanup(env, now = Date.now()) {
  let cursor;
  do {
    const page = await env.GPX.list({ prefix: "transfers/", include: ["customMetadata"], limit: 1000, cursor });
    const expired = page.objects.filter(object => {
      const expiry = Number(object.customMetadata?.expiresAt);
      return !Number.isFinite(expiry) || expiry <= now;
    }).map(object => object.key);
    if (expired.length) await env.GPX.delete(expired);
    cursor = page.truncated ? page.cursor : undefined;
  } while (cursor);
}

export default {
  async fetch(request, env) {
    try { return await handle(request, env); }
    catch { return reply({ error: "Transfer service unavailable" }, 503); }
  },
  async scheduled(_event, env, ctx) { ctx.waitUntil(cleanup(env)); },
};
