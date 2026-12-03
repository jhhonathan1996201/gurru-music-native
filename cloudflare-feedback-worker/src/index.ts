import { ADMIN_PANEL_HTML } from "./adminHtml";

const MAX_BODY_BYTES = 750_000;
const MAX_SCREENSHOT_B64_CHARS = 520_000;
const ALLOWED_CATEGORIES = new Set(["BUG", "SUGGESTION", "IMPROVEMENT", "OTHER"]);
const ALLOWED_MIME = new Set(["image/jpeg", "image/png", "image/webp"]);
const ALLOWED_STATUSES = new Set(["open", "in_progress", "resolved", "closed"]);
const TICKET_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

interface FeedbackRequestBody {
  clientRef?: unknown;
  category?: unknown;
  rating?: unknown;
  message?: unknown;
  contactEmail?: unknown;
  includeDiagnostics?: unknown;
  appVersion?: unknown;
  deviceInfo?: unknown;
  contextSummary?: unknown;
  crashLog?: unknown;
  screenshotBase64?: unknown;
  screenshotMime?: unknown;
}

class PayloadTooLargeError extends Error {}

function jsonResponse(data: unknown, status = 200): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
    },
  });
}

async function readBodyBounded(request: Request, maxBytes: number): Promise<string> {
  const contentLength = request.headers.get("Content-Length");
  if (contentLength) {
    const declared = Number(contentLength);
    if (Number.isFinite(declared) && declared > maxBytes) {
      throw new PayloadTooLargeError("Payload exceeds limit");
    }
  }
  if (!request.body) return "";
  const reader = request.body.getReader();
  const chunks: Uint8Array[] = [];
  let total = 0;
  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    if (!value) continue;
    total += value.byteLength;
    if (total > maxBytes) {
      await reader.cancel();
      throw new PayloadTooLargeError("Payload exceeds limit");
    }
    chunks.push(value);
  }
  const merged = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    merged.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return new TextDecoder("utf-8", { fatal: true, ignoreBOM: false }).decode(merged);
}

async function sha256Bytes(input: string): Promise<Uint8Array> {
  const encoded = new TextEncoder().encode(input);
  const digest = await crypto.subtle.digest("SHA-256", encoded);
  return new Uint8Array(digest);
}

async function sha256Hex(input: string): Promise<string> {
  const bytes = await sha256Bytes(input);
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

async function timingSafeStringEqual(a: string, b: string): Promise<boolean> {
  const [hashA, hashB] = await Promise.all([sha256Bytes(a), sha256Bytes(b)]);
  const subtleWithExt = crypto.subtle as SubtleCrypto & {
    timingSafeEqual?: (left: BufferSource, right: BufferSource) => boolean;
  };
  if (typeof subtleWithExt.timingSafeEqual === "function") {
    return subtleWithExt.timingSafeEqual(hashA, hashB);
  }
  let diff = 0;
  for (let i = 0; i < hashA.length; i++) {
    diff |= hashA[i] ^ hashB[i];
  }
  return diff === 0;
}

function generateTicketId(): string {
  const bytes = new Uint8Array(6);
  crypto.getRandomValues(bytes);
  let suffix = "";
  for (let i = 0; i < bytes.length; i++) {
    suffix += TICKET_ALPHABET[bytes[i] % TICKET_ALPHABET.length];
  }
  return `GM-${suffix}`;
}

function escapeHtml(text: string): string {
  return text
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function cleanString(value: unknown, maxLen: number): string {
  if (typeof value !== "string") return "";
  return value.trim().slice(0, maxLen);
}

function isValidEmail(email: string): boolean {
  if (!email) return true;
  if (email.length > 254) return false;
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email);
}

async function deliverNotifications(
  env: Env,
  report: {
    ticketId: string;
    category: string;
    rating: number;
    message: string;
    contactEmail: string;
    includeDiagnostics: boolean;
    appVersion: string;
    deviceInfo: string;
    contextSummary: string;
    crashLog: string;
    screenshotBase64: string;
    screenshotMime: string;
    createdAt: number;
  }
): Promise<void> {
  const tasks: Promise<void>[] = [];

  if (env.RESEND_API_KEY && env.FEEDBACK_RECIPIENT_EMAIL) {
    const fromAddr = env.RESEND_FROM || "Gurru Music Feedback <onboarding@resend.dev>";
    const stars = "★".repeat(report.rating) + "☆".repeat(5 - report.rating);
    const createdIso = new Date(report.createdAt).toISOString();

    const textLines = [
      `Nuevo feedback recibido — Folio #${report.ticketId}`,
      `Categoría: ${report.category}`,
      `Calificación: ${stars} (${report.rating}/5)`,
      `Fecha (UTC): ${createdIso}`,
      report.contactEmail ? `Contacto del usuario: ${report.contactEmail}` : "Contacto: No proporcionado",
      "",
      "Mensaje:",
      report.message,
    ];
    if (report.includeDiagnostics) {
      textLines.push(
        "",
        "--- Contexto técnico ---",
        `Versión app: ${report.appVersion || "N/D"}`,
        `Dispositivo: ${report.deviceInfo || "N/D"}`,
        `Reproducción: ${report.contextSummary || "N/D"}`,
        report.crashLog ? `\nÚltimo fallo:\n${report.crashLog}` : "Último fallo: Ninguno"
      );
    }

    const htmlBody = `
      <div style="font-family:system-ui,-apple-system,sans-serif;max-width:640px;margin:0 auto;color:#0f172a">
        <h2 style="margin-bottom:4px">Gurru Music — Reporte #${escapeHtml(report.ticketId)}</h2>
        <p style="color:#475569;margin-top:0">${escapeHtml(report.category)} · ${stars} (${report.rating}/5)</p>
        <div style="background:#f1f5f9;border-radius:8px;padding:14px;white-space:pre-wrap">${escapeHtml(report.message)}</div>
        <table style="width:100%;border-collapse:collapse;margin-top:16px;font-size:13px">
          <tr><td style="padding:4px 8px;color:#64748b">Contacto</td><td style="padding:4px 8px">${escapeHtml(report.contactEmail || "No proporcionado")}</td></tr>
          <tr><td style="padding:4px 8px;color:#64748b">Versión</td><td style="padding:4px 8px">${escapeHtml(report.appVersion || "N/D")}</td></tr>
          <tr><td style="padding:4px 8px;color:#64748b">Dispositivo</td><td style="padding:4px 8px">${escapeHtml(report.deviceInfo || "N/D")}</td></tr>
          <tr><td style="padding:4px 8px;color:#64748b">Contexto</td><td style="padding:4px 8px">${escapeHtml(report.contextSummary || "N/D")}</td></tr>
        </table>
        ${report.includeDiagnostics && report.crashLog ? `<pre style="background:#0f172a;color:#e2e8f0;padding:12px;border-radius:8px;overflow:auto;font-size:12px">${escapeHtml(report.crashLog)}</pre>` : ""}
      </div>
    `.trim();

    const resendPayload: Record<string, unknown> = {
      from: fromAddr,
      to: [env.FEEDBACK_RECIPIENT_EMAIL],
      subject: `[#${report.ticketId}] Gurru Music (${report.category} · ${report.rating}/5)`,
      text: textLines.join("\n"),
      html: htmlBody,
    };
    if (report.contactEmail) {
      resendPayload.reply_to = report.contactEmail;
    }
    if (report.screenshotBase64) {
      const ext = report.screenshotMime === "image/png" ? "png" : report.screenshotMime === "image/webp" ? "webp" : "jpg";
      resendPayload.attachments = [
        {
          filename: `captura-${report.ticketId}.${ext}`,
          content: report.screenshotBase64,
        },
      ];
    }

    tasks.push(
      fetch("https://api.resend.com/emails", {
        method: "POST",
        headers: {
          Authorization: `Bearer ${env.RESEND_API_KEY}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify(resendPayload),
      }).then(async (res) => {
        if (!res.ok) {
          console.error(JSON.stringify({ event: "resend_failed", status: res.status, ticketId: report.ticketId }));
        } else {
          console.log(JSON.stringify({ event: "resend_sent", ticketId: report.ticketId }));
        }
      }).catch((err) => {
        console.error(JSON.stringify({ event: "resend_error", ticketId: report.ticketId, error: String(err) }));
      })
    );
  }

  if (env.WEBHOOK_URL) {
    tasks.push(
      fetch(env.WEBHOOK_URL, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          ticketId: report.ticketId,
          category: report.category,
          rating: report.rating,
          message: report.message,
          appVersion: report.appVersion,
          deviceInfo: report.deviceInfo,
          contextSummary: report.contextSummary,
          hasScreenshot: report.screenshotBase64.length > 0,
          createdAt: report.createdAt,
        }),
      }).then((res) => {
        if (!res.ok) {
          console.error(JSON.stringify({ event: "webhook_failed", status: res.status, ticketId: report.ticketId }));
        }
      }).catch((err) => {
        console.error(JSON.stringify({ event: "webhook_error", ticketId: report.ticketId, error: String(err) }));
      })
    );
  }

  await Promise.allSettled(tasks);
}

async function handleSubmitFeedback(request: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
  if (env.APP_CLIENT_KEY) {
    const providedKey = request.headers.get("X-Gurru-App-Key") || "";
    if (!providedKey || !(await timingSafeStringEqual(providedKey, env.APP_CLIENT_KEY))) {
      return jsonResponse({ ok: false, error: "Unauthorized" }, 401);
    }
  }

  let rawBody: string;
  try {
    rawBody = await readBodyBounded(request, MAX_BODY_BYTES);
  } catch (err) {
    if (err instanceof PayloadTooLargeError) {
      return jsonResponse({ ok: false, error: "Payload too large" }, 413);
    }
    return jsonResponse({ ok: false, error: "Invalid request body" }, 400);
  }

  let body: FeedbackRequestBody;
  try {
    body = JSON.parse(rawBody) as FeedbackRequestBody;
  } catch {
    return jsonResponse({ ok: false, error: "Malformed JSON" }, 400);
  }

  const clientRef = cleanString(body.clientRef, 80);
  const category = cleanString(body.category, 32).toUpperCase();
  const rating = typeof body.rating === "number" ? Math.trunc(body.rating) : Number(body.rating);
  const message = cleanString(body.message, 4000);
  const contactEmail = cleanString(body.contactEmail, 254);
  const includeDiagnostics = body.includeDiagnostics !== false;
  const appVersion = includeDiagnostics ? cleanString(body.appVersion, 64) : "";
  const deviceInfo = includeDiagnostics ? cleanString(body.deviceInfo, 200) : "";
  const contextSummary = includeDiagnostics ? cleanString(body.contextSummary, 300) : "";
  const crashLog = includeDiagnostics ? cleanString(body.crashLog, 2000) : "";
  const screenshotBase64 = cleanString(body.screenshotBase64, MAX_SCREENSHOT_B64_CHARS + 1);
  const screenshotMime = cleanString(body.screenshotMime, 32) || "image/jpeg";

  if (!ALLOWED_CATEGORIES.has(category)) {
    return jsonResponse({ ok: false, error: "Invalid category" }, 400);
  }
  if (!Number.isInteger(rating) || rating < 1 || rating > 5) {
    return jsonResponse({ ok: false, error: "Rating must be between 1 and 5" }, 400);
  }
  if (message.length < 3) {
    return jsonResponse({ ok: false, error: "Message is too short" }, 400);
  }
  if (!isValidEmail(contactEmail)) {
    return jsonResponse({ ok: false, error: "Invalid contact email" }, 400);
  }
  if (screenshotBase64.length > MAX_SCREENSHOT_B64_CHARS) {
    return jsonResponse({ ok: false, error: "Screenshot exceeds size limit" }, 413);
  }
  if (screenshotBase64 && !ALLOWED_MIME.has(screenshotMime)) {
    return jsonResponse({ ok: false, error: "Unsupported screenshot MIME type" }, 400);
  }

  if (clientRef) {
    const existing = await env.FEEDBACK_DB
      .prepare("SELECT ticket_id, created_at FROM feedback_reports WHERE client_ref = ? LIMIT 1")
      .bind(clientRef)
      .first<{ ticket_id: string; created_at: number }>();
    if (existing) {
      return jsonResponse({
        ok: true,
        ticketId: existing.ticket_id,
        receivedAtMs: existing.created_at,
        duplicate: true,
      }, 200);
    }
  }

  const clientIp = request.headers.get("CF-Connecting-IP") || "unknown";
  const ipHash = await sha256Hex(clientIp);
  const nowMs = Date.now();
  const maxPerWindow = Math.max(1, Number(env.RATE_LIMIT_MAX_PER_WINDOW || "5") || 5);
  const windowSec = Math.max(60, Number(env.RATE_LIMIT_WINDOW_SEC || "600") || 600);
  const windowStart = nowMs - windowSec * 1000;

  const rateRow = await env.FEEDBACK_DB
    .prepare("SELECT COUNT(*) AS cnt FROM feedback_reports WHERE ip_hash = ? AND created_at >= ?")
    .bind(ipHash, windowStart)
    .first<{ cnt: number }>();
  if ((rateRow?.cnt ?? 0) >= maxPerWindow) {
    console.log(JSON.stringify({ event: "rate_limited", ipHashPrefix: ipHash.slice(0, 10) }));
    return jsonResponse({ ok: false, error: "Too many feedback submissions" }, 429);
  }

  let ticketId = generateTicketId();
  let inserted = false;
  for (let attempt = 0; attempt < 3; attempt++) {
    try {
      await env.FEEDBACK_DB
        .prepare(
          `INSERT INTO feedback_reports (
            ticket_id, client_ref, category, rating, message, contact_email,
            include_diagnostics, app_version, device_info, context_summary,
            crash_log, screenshot_base64, screenshot_mime, ip_hash, status, created_at
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'open', ?)`
        )
        .bind(
          ticketId,
          clientRef || null,
          category,
          rating,
          message,
          contactEmail || null,
          includeDiagnostics ? 1 : 0,
          appVersion || null,
          deviceInfo || null,
          contextSummary || null,
          crashLog || null,
          screenshotBase64 || null,
          screenshotBase64 ? screenshotMime : null,
          ipHash,
          nowMs
        )
        .run();
      inserted = true;
      break;
    } catch (err) {
      if (clientRef) {
        const dup = await env.FEEDBACK_DB
          .prepare("SELECT ticket_id, created_at FROM feedback_reports WHERE client_ref = ? LIMIT 1")
          .bind(clientRef)
          .first<{ ticket_id: string; created_at: number }>();
        if (dup) {
          return jsonResponse({
            ok: true,
            ticketId: dup.ticket_id,
            receivedAtMs: dup.created_at,
            duplicate: true,
          }, 200);
        }
      }
      ticketId = generateTicketId();
      if (attempt === 2) {
        console.error(JSON.stringify({ event: "db_insert_failed", error: String(err) }));
        return jsonResponse({ ok: false, error: "Could not persist feedback" }, 500);
      }
    }
  }

  if (!inserted) {
    return jsonResponse({ ok: false, error: "Could not persist feedback" }, 500);
  }

  console.log(JSON.stringify({
    event: "feedback_saved",
    ticketId,
    category,
    rating,
    hasScreenshot: screenshotBase64.length > 0,
  }));

  ctx.waitUntil(
    deliverNotifications(env, {
      ticketId,
      category,
      rating,
      message,
      contactEmail,
      includeDiagnostics,
      appVersion,
      deviceInfo,
      contextSummary,
      crashLog,
      screenshotBase64,
      screenshotMime,
      createdAt: nowMs,
    })
  );

  return jsonResponse({ ok: true, ticketId, receivedAtMs: nowMs }, 201);
}

async function authorizeAdmin(request: Request, env: Env): Promise<boolean> {
  if (!env.ADMIN_API_TOKEN) return false;
  const header = request.headers.get("Authorization") || "";
  if (!header.startsWith("Bearer ")) return false;
  const token = header.slice("Bearer ".length).trim();
  if (!token) return false;
  return timingSafeStringEqual(token, env.ADMIN_API_TOKEN);
}

export default {
  async fetch(request: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
    const url = new URL(request.url);

    if (request.method === "GET" && url.pathname === "/health") {
      return jsonResponse({ ok: true, service: "gurru-music-feedback" });
    }

    if (request.method === "POST" && url.pathname === "/api/feedback") {
      return handleSubmitFeedback(request, env, ctx);
    }

    if (request.method === "GET" && (url.pathname === "/admin" || url.pathname === "/admin/")) {
      return new Response(ADMIN_PANEL_HTML, {
        status: 200,
        headers: {
          "Content-Type": "text/html; charset=utf-8",
          "Cache-Control": "no-store",
          "X-Frame-Options": "DENY",
          "X-Content-Type-Options": "nosniff",
          "Content-Security-Policy":
            "default-src 'self'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src 'self' data:; frame-ancestors 'none';",
        },
      });
    }

    if (request.method === "GET" && url.pathname === "/api/admin/feedback") {
      if (!(await authorizeAdmin(request, env))) {
        return jsonResponse({ ok: false, error: "Unauthorized" }, 401);
      }
      const statusFilter = cleanString(url.searchParams.get("status"), 32);
      const limit = Math.min(100, Math.max(1, Number(url.searchParams.get("limit") || "50") || 50));
      const rows = statusFilter && ALLOWED_STATUSES.has(statusFilter)
        ? await env.FEEDBACK_DB
            .prepare(
              `SELECT ticket_id, category, rating, message, contact_email, app_version,
                      device_info, context_summary, status, created_at,
                      CASE WHEN screenshot_base64 IS NOT NULL AND screenshot_base64 != '' THEN 1 ELSE 0 END AS has_screenshot,
                      CASE WHEN crash_log IS NOT NULL AND crash_log != '' THEN 1 ELSE 0 END AS has_crash_log
               FROM feedback_reports WHERE status = ? ORDER BY created_at DESC LIMIT ?`
            )
            .bind(statusFilter, limit)
            .all()
        : await env.FEEDBACK_DB
            .prepare(
              `SELECT ticket_id, category, rating, message, contact_email, app_version,
                      device_info, context_summary, status, created_at,
                      CASE WHEN screenshot_base64 IS NOT NULL AND screenshot_base64 != '' THEN 1 ELSE 0 END AS has_screenshot,
                      CASE WHEN crash_log IS NOT NULL AND crash_log != '' THEN 1 ELSE 0 END AS has_crash_log
               FROM feedback_reports ORDER BY created_at DESC LIMIT ?`
            )
            .bind(limit)
            .all();
      return jsonResponse({ ok: true, items: rows.results ?? [] });
    }

    if (request.method === "GET" && url.pathname.startsWith("/api/admin/feedback/")) {
      if (!(await authorizeAdmin(request, env))) {
        return jsonResponse({ ok: false, error: "Unauthorized" }, 401);
      }
      const ticketId = cleanString(url.pathname.slice("/api/admin/feedback/".length), 32);
      if (!ticketId) {
        return jsonResponse({ ok: false, error: "Missing ticketId" }, 400);
      }
      const row = await env.FEEDBACK_DB
        .prepare(
          `SELECT ticket_id, category, rating, message, contact_email, app_version,
                  device_info, context_summary, crash_log, screenshot_base64, screenshot_mime,
                  status, created_at
           FROM feedback_reports WHERE ticket_id = ? LIMIT 1`
        )
        .bind(ticketId)
        .first();
      if (!row) {
        return jsonResponse({ ok: false, error: "Not found" }, 404);
      }
      return jsonResponse({ ok: true, item: row });
    }

    if (request.method === "DELETE" && url.pathname.startsWith("/api/admin/feedback/")) {
      if (!(await authorizeAdmin(request, env))) {
        return jsonResponse({ ok: false, error: "Unauthorized" }, 401);
      }
      const ticketId = cleanString(url.pathname.slice("/api/admin/feedback/".length), 32);
      if (!ticketId) {
        return jsonResponse({ ok: false, error: "Missing ticketId" }, 400);
      }
      const result = await env.FEEDBACK_DB
        .prepare("DELETE FROM feedback_reports WHERE ticket_id = ?")
        .bind(ticketId)
        .run();
      if ((result.meta?.changes ?? 0) === 0) {
        return jsonResponse({ ok: false, error: "Not found" }, 404);
      }
      return jsonResponse({ ok: true, ticketId, deleted: true });
    }

    if (request.method === "PATCH" && url.pathname.startsWith("/api/admin/feedback/")) {
      if (!(await authorizeAdmin(request, env))) {
        return jsonResponse({ ok: false, error: "Unauthorized" }, 401);
      }
      const ticketId = cleanString(url.pathname.slice("/api/admin/feedback/".length), 32);
      if (!ticketId) {
        return jsonResponse({ ok: false, error: "Missing ticketId" }, 400);
      }
      let body: { status?: unknown };
      try {
        body = JSON.parse(await readBodyBounded(request, 4096)) as { status?: unknown };
      } catch {
        return jsonResponse({ ok: false, error: "Malformed JSON" }, 400);
      }
      const newStatus = cleanString(body.status, 32);
      if (!ALLOWED_STATUSES.has(newStatus)) {
        return jsonResponse({ ok: false, error: "Invalid status" }, 400);
      }
      const result = await env.FEEDBACK_DB
        .prepare("UPDATE feedback_reports SET status = ? WHERE ticket_id = ?")
        .bind(newStatus, ticketId)
        .run();
      if ((result.meta?.changes ?? 0) === 0) {
        return jsonResponse({ ok: false, error: "Not found" }, 404);
      }
      return jsonResponse({ ok: true, ticketId, status: newStatus });
    }

    return jsonResponse({ ok: false, error: "Not found" }, 404);
  },
} satisfies ExportedHandler<Env>;
