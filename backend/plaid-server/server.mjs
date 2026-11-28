import crypto from "node:crypto";
import http from "node:http";

const PORT = Number(process.env.PORT || 8080);
const PLAID_CLIENT_ID = process.env.PLAID_CLIENT_ID || "";
const PLAID_SECRET = process.env.PLAID_SECRET || "";
const PRIVATE_API_TOKEN = process.env.PRIVATE_API_TOKEN || "";

const PLAID_HOSTS = {
  sandbox: "https://sandbox.plaid.com",
  production: "https://production.plaid.com",
};

// In-memory store for demo/prototype; replace with KMS-encrypted DB in multi-instance production.
const itemAccessTokens = new Map();

function timingSafeEquals(a, b) {
  const bufA = Buffer.from(a);
  const bufB = Buffer.from(b);
  if (bufA.length !== bufB.length) return false;
  return crypto.timingSafeEqual(bufA, bufB);
}

function sendJson(res, status, payload) {
  res.writeHead(status, { "Content-Type": "application/json; charset=utf-8" });
  res.end(JSON.stringify(payload));
}

async function readJsonBody(req) {
  const chunks = [];
  let total = 0;
  for await (const chunk of req) {
    total += chunk.length;
    if (total > 64 * 1024) throw new Error("Request body too large");
    chunks.push(chunk);
  }
  const raw = Buffer.concat(chunks).toString("utf8");
  return raw ? JSON.parse(raw) : {};
}

function verifyAuth(req) {
  if (!PRIVATE_API_TOKEN) return false;
  const auth = req.headers.authorization || "";
  if (!auth.startsWith("Bearer ")) return false;
  const token = auth.slice("Bearer ".length).trim();
  return timingSafeEquals(token, PRIVATE_API_TOKEN);
}

const server = http.createServer(async (req, res) => {
  if (req.method === "GET" && req.url === "/health") {
    return sendJson(res, 200, { ok: true, service: "corelens-plaid-backend" });
  }

  if (req.method !== "POST") {
    return sendJson(res, 405, { error: "Method not allowed" });
  }

  if (!PLAID_CLIENT_ID || !PLAID_SECRET || !PRIVATE_API_TOKEN) {
    return sendJson(res, 500, {
      error: "Server missing PLAID_CLIENT_ID, PLAID_SECRET, or PRIVATE_API_TOKEN env vars",
    });
  }

  if (!verifyAuth(req)) {
    return sendJson(res, 401, { error: "Unauthorized: invalid private Bearer token" });
  }

  try {
    const body = await readJsonBody(req);
    const envName = body.environment === "sandbox" ? "sandbox" : "production";
    const plaidBaseUrl = PLAID_HOSTS[envName];

    if (req.url === "/api/plaid/create_link_token") {
      const plaidRes = await fetch(`${plaidBaseUrl}/link/token/create`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          client_id: PLAID_CLIENT_ID,
          secret: PLAID_SECRET,
          client_name: body.client_name || "CoreLens",
          country_codes: body.country_codes || ["US"],
          language: body.language || "en",
          user: { client_user_id: String(body.client_user_id || "corelens_user_1") },
          products: body.products || ["auth"],
          android_package_name: "com.aistudio.corelens.bxkrtq",
        }),
      });
      const data = await plaidRes.json();
      return sendJson(res, plaidRes.status, data);
    }

    if (req.url === "/api/plaid/exchange_public_token") {
      if (!body.public_token) {
        return sendJson(res, 400, { error: "public_token is required" });
      }
      const plaidRes = await fetch(`${plaidBaseUrl}/item/public_token/exchange`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          client_id: PLAID_CLIENT_ID,
          secret: PLAID_SECRET,
          public_token: String(body.public_token),
        }),
      });
      const data = await plaidRes.json();
      if (!plaidRes.ok) {
        return sendJson(res, plaidRes.status, data);
      }

      // Keep access_token strictly server-side; return only opaque private_session_token + item_id to mobile.
      const privateSessionToken = `cl_sess_${crypto.randomBytes(24).toString("base64url")}`;
      itemAccessTokens.set(privateSessionToken, {
        itemId: data.item_id,
        accessToken: data.access_token,
        clientUserId: String(body.client_user_id || "corelens_user_1"),
        createdAt: new Date().toISOString(),
      });

      return sendJson(res, 200, {
        item_id: data.item_id,
        private_session_token: privateSessionToken,
      });
    }

    return sendJson(res, 404, { error: "Unknown route" });
  } catch (err) {
    return sendJson(res, 500, { error: err?.message || "Internal server error" });
  }
});

server.listen(PORT, () => {
  console.log(`CoreLens Plaid backend listening on port ${PORT}`);
});
