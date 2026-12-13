import test from "node:test";
import assert from "node:assert/strict";
import { handle, cleanup } from "../src/worker.mjs";
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const now = 1800000000000;
const secret = "test-secret-not-a-real-credential-123456";
const user = "11111111-1111-4111-8111-111111111111";
const gpx = '<gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1"><trk><trkseg><trkpt lat="50" lon="20"/></trkseg></trk></gpx>';

async function token(subject = user, exp = now / 1000 + 3600) {
  const data = Buffer.from(JSON.stringify({ sub: subject, exp, scope: "gpx-upload" })).toString("base64url");
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(data));
  return `${data}.${Buffer.from(sig).toString("base64url")}`;
}

function environment() {
  const records = new Map();
  return { TOKEN_SIGNING_KEY: secret, UPLOAD_LIMITER: { limit: async () => ({ success: true }) },
    GPX: {
      async put(key, bytes, meta) { records.set(key, { ...meta, bytes, size: bytes.length, key }); },
      async head(key) { return records.get(key) ?? null; },
      async get(key) { const obj = records.get(key); return obj ? { ...obj, body: new Blob([obj.bytes]).stream() } : null; },
      async delete(keys) { for (const key of Array.isArray(keys) ? keys : [keys]) records.delete(key); },
      async list() { return { objects: [...records.values()], truncated: false }; },
    }, records,
  };
}

async function upload(env, body = gpx, bearer = null) {
  return handle(new Request("https://transfer.example/v1/transfers", {
    method: "POST", body, headers: { "Content-Type": "application/gpx+xml", Authorization: `Bearer ${bearer ?? await token()}` },
  }), env, now);
}

test("authenticated upload, repeat GET/HEAD, expiry independent of cron, then cleanup", async () => {
  const env = environment();
  const response = await upload(env);
  assert.equal(response.status, 201);
  const result = await response.json();
  assert.equal(result.expiresAt, now + 600000);
  for (const method of ["HEAD", "GET", "GET"]) {
    const read = await handle(new Request(result.url, { method }), env, now + 1000);
    assert.equal(read.status, 200);
    assert.equal(read.headers.get("Cache-Control"), "no-store");
    assert.equal(await read.text(), method === "HEAD" ? "" : gpx);
  }
  assert.equal((await handle(new Request(result.url), env, result.expiresAt)).status, 410);
  assert.equal(env.records.size, 1);
  await cleanup(env, result.expiresAt);
  assert.equal(env.records.size, 0);
  assert.equal((await handle(new Request(result.url), env, now)).status, 404);
});

test("forged and expired tokens cannot create objects", async () => {
  const env = environment();
  for (const value of ["fake.signature", await token(user, now / 1000), `${await token()}x`]) {
    assert.equal((await upload(env, gpx, value)).status, 401);
  }
  assert.equal(env.records.size, 0);
});

test("the operator Python script issues tokens accepted by the Worker", async () => {
  const directory = fileURLToPath(new URL("../", import.meta.url));
  const issued = execFileSync("python3", ["-c",
    `from issue_upload_token import issue; print(issue(${JSON.stringify(secret)}, ${JSON.stringify(user)}, ${now / 1000 + 3600}))`],
    { cwd: directory, encoding: "utf8" }).trim();
  assert.equal((await upload(environment(), gpx, issued)).status, 201);
});

test("only owning tester can delete the transfer", async () => {
  const env = environment();
  const { url } = await (await upload(env)).json();
  const remove = bearer => handle(new Request(url, { method: "DELETE", headers: { Authorization: `Bearer ${bearer}` } }), env, now);
  assert.equal((await remove(await token("22222222-2222-4222-8222-222222222222"))).status, 401);
  assert.equal(env.records.size, 1);
  assert.equal((await remove(await token())).status, 204);
  assert.equal(env.records.size, 0);
});

test("limit and envelope rejection do not store data", async () => {
  const env = environment();
  for (const body of ["not xml", gpx.replace('<gpx ', '<!DOCTYPE gpx><gpx '), "\ufffd"]) {
    assert.equal((await upload(env, body)).status, 400);
  }
  assert.equal((await upload(env, "x".repeat(5 * 1024 * 1024 + 1))).status, 413);
  env.UPLOAD_LIMITER.limit = async () => ({ success: false });
  assert.equal((await upload(env)).status, 429);
  assert.equal(env.records.size, 0);
});

test("missing bindings fail closed and CORS is not upload authorization", async () => {
  const env = environment();
  const request = new Request("https://transfer.example/v1/transfers", {
    method: "POST", body: gpx, headers: { Origin: "https://mapy.com", "Content-Type": "application/gpx+xml" },
  });
  assert.equal((await handle(request, env, now)).status, 401);
  delete env.UPLOAD_LIMITER;
  assert.equal((await upload(env)).status, 503);
  assert.equal(env.records.size, 0);
});

test("cron pagination deletes only expired files", async () => {
  const env = environment();
  let pages = 0;
  const deleted = [];
  env.GPX.list = async ({ cursor }) => {
    pages++;
    return cursor ? { objects: [{ key: "old-2", customMetadata: { expiresAt: String(now - 1) } }], truncated: false }
      : { objects: [{ key: "old-1", customMetadata: { expiresAt: String(now) } },
        { key: "keep", customMetadata: { expiresAt: String(now + 1) } }], truncated: true, cursor: "next" };
  };
  env.GPX.delete = async keys => deleted.push(...keys);
  await cleanup(env, now);
  assert.equal(pages, 2);
  assert.deepEqual(deleted, ["old-1", "old-2"]);
});
