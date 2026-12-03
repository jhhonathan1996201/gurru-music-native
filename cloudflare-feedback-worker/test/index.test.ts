import { describe, expect, it, vi } from "vitest";
import worker from "../src/index";

interface StoredRow {
  ticket_id: string;
  client_ref: string | null;
  category: string;
  rating: number;
  message: string;
  contact_email: string | null;
  include_diagnostics: number;
  app_version: string | null;
  device_info: string | null;
  context_summary: string | null;
  crash_log: string | null;
  screenshot_base64: string | null;
  screenshot_mime: string | null;
  ip_hash: string | null;
  status: string;
  created_at: number;
}

function createMockD1() {
  const rows: StoredRow[] = [];
  return {
    rows,
    prepare(sql: string) {
      let bound: unknown[] = [];
      const stmt = {
        bind(...args: unknown[]) {
          bound = args;
          return stmt;
        },
        async first<T>() {
          if (sql.includes("WHERE ticket_id = ? LIMIT 1")) {
            const found = rows.find((r) => r.ticket_id === bound[0]);
            return (found ?? null) as T | null;
          }
          if (sql.includes("WHERE client_ref = ?")) {
            const found = rows.find((r) => r.client_ref === bound[0]);
            return (found ? { ticket_id: found.ticket_id, created_at: found.created_at } : null) as T | null;
          }
          if (sql.includes("SELECT COUNT(*) AS cnt")) {
            const [ipHash, windowStart] = bound as [string, number];
            const cnt = rows.filter((r) => r.ip_hash === ipHash && r.created_at >= windowStart).length;
            return { cnt } as T;
          }
          return null;
        },
        async all() {
          const ordered = [...rows].sort((a, b) => b.created_at - a.created_at);
          if (sql.includes("WHERE status = ?")) {
            const [status, limit] = bound as [string, number];
            return { results: ordered.filter((r) => r.status === status).slice(0, limit) };
          }
          const [limit] = bound as [number];
          return { results: ordered.slice(0, limit) };
        },
        async run() {
          if (sql.startsWith("INSERT INTO feedback_reports")) {
            const clientRef = bound[1] as string | null;
            if (clientRef && rows.some((r) => r.client_ref === clientRef)) {
              throw new Error("UNIQUE constraint failed: feedback_reports.client_ref");
            }
            rows.push({
              ticket_id: bound[0] as string,
              client_ref: clientRef,
              category: bound[2] as string,
              rating: bound[3] as number,
              message: bound[4] as string,
              contact_email: bound[5] as string | null,
              include_diagnostics: bound[6] as number,
              app_version: bound[7] as string | null,
              device_info: bound[8] as string | null,
              context_summary: bound[9] as string | null,
              crash_log: bound[10] as string | null,
              screenshot_base64: bound[11] as string | null,
              screenshot_mime: bound[12] as string | null,
              ip_hash: bound[13] as string | null,
              status: "open",
              created_at: bound[14] as number,
            });
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith("UPDATE feedback_reports SET status = ?")) {
            const [newStatus, ticketId] = bound as [string, string];
            const row = rows.find((r) => r.ticket_id === ticketId);
            if (!row) return { meta: { changes: 0 } };
            row.status = newStatus;
            return { meta: { changes: 1 } };
          }
          if (sql.startsWith("DELETE FROM feedback_reports WHERE ticket_id = ?")) {
            const [ticketId] = bound as [string];
            const idx = rows.findIndex((r) => r.ticket_id === ticketId);
            if (idx < 0) return { meta: { changes: 0 } };
            rows.splice(idx, 1);
            return { meta: { changes: 1 } };
          }
          return { meta: { changes: 0 } };
        },
      };
      return stmt;
    },
  };
}

function makeCtx(): { ctx: ExecutionContext; pending: Promise<unknown>[] } {
  const pending: Promise<unknown>[] = [];
  const ctx = {
    waitUntil(p: Promise<unknown>) {
      pending.push(p);
    },
    passThroughOnException() {},
    props: {},
  } as unknown as ExecutionContext;
  return { ctx, pending };
}

function makeEnv(db: ReturnType<typeof createMockD1>, overrides: Partial<Env> = {}): Env {
  return {
    FEEDBACK_DB: db as unknown as D1Database,
    RATE_LIMIT_MAX_PER_WINDOW: "5",
    RATE_LIMIT_WINDOW_SEC: "600",
    RESEND_FROM: "Gurru Music <onboarding@resend.dev>",
    ADMIN_API_TOKEN: "secret-admin-token",
    ...overrides,
  } as Env;
}

describe("Gurru Music Feedback Worker", () => {
  it("responde /health correctamente", async () => {
    const env = makeEnv(createMockD1());
    const { ctx } = makeCtx();
    const res = await worker.fetch(new Request("https://worker.example/health"), env, ctx);
    expect(res.status).toBe(200);
    const json = (await res.json()) as { ok: boolean };
    expect(json.ok).toBe(true);
  });

  it("valida campos (400) y tamaño máximo del cuerpo (413)", async () => {
    const env = makeEnv(createMockD1());
    const { ctx } = makeCtx();

    const badRes = await worker.fetch(
      new Request("https://worker.example/api/feedback", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ category: "BUG", rating: 9, message: "hi" }),
      }),
      env,
      ctx
    );
    expect(badRes.status).toBe(400);

    const bigBody = JSON.stringify({
      category: "BUG",
      rating: 4,
      message: "a".repeat(760_000),
    });
    const bigRes = await worker.fetch(
      new Request("https://worker.example/api/feedback", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: bigBody,
      }),
      env,
      ctx
    );
    expect(bigRes.status).toBe(413);
  });

  it("guarda reporte en D1, genera folio #GM-XXXXXX y envía correo con captura en waitUntil", async () => {
    const db = createMockD1();
    const env = makeEnv(db, {
      FEEDBACK_RECIPIENT_EMAIL: "dest@example.com",
      RESEND_API_KEY: "re_test_key",
      APP_CLIENT_KEY: "app-key-123",
    });
    const { ctx, pending } = makeCtx();

    const fetchSpy = vi.fn().mockResolvedValue(new Response(JSON.stringify({ id: "email-1" }), { status: 200 }));
    vi.stubGlobal("fetch", fetchSpy);
    try {
      const res = await worker.fetch(
        new Request("https://worker.example/api/feedback", {
          method: "POST",
          headers: {
            "Content-Type": "application/json",
            "X-Gurru-App-Key": "app-key-123",
            "CF-Connecting-IP": "203.0.113.10",
          },
          body: JSON.stringify({
            clientRef: "fb-uuid-1",
            category: "BUG",
            rating: 5,
            message: "Error visual en portada",
            contactEmail: "usuario@ejemplo.com",
            includeDiagnostics: true,
            appVersion: "1.0",
            deviceInfo: "Pixel 8",
            contextSummary: "YouTube · Reproduciendo · Cola: 4",
            screenshotBase64: "AAAA",
            screenshotMime: "image/jpeg",
          }),
        }),
        env,
        ctx
      );

      expect(res.status).toBe(201);
      const data = (await res.json()) as { ok: boolean; ticketId: string };
      expect(data.ok).toBe(true);
      expect(data.ticketId).toMatch(/^GM-[A-Z0-9]{6}$/);
      expect(db.rows).toHaveLength(1);
      expect(db.rows[0].contact_email).toBe("usuario@ejemplo.com");

      await Promise.all(pending);
      expect(fetchSpy).toHaveBeenCalledTimes(1);
      const resendBody = JSON.parse(String(fetchSpy.mock.calls[0][1]?.body)) as {
        reply_to: string;
        attachments: Array<{ filename: string }>;
      };
      expect(resendBody.reply_to).toBe("usuario@ejemplo.com");
      expect(resendBody.attachments).toHaveLength(1);
      expect(resendBody.attachments[0].filename).toBe(`captura-${data.ticketId}.jpg`);
    } finally {
      vi.unstubAllGlobals();
    }
  });

  it("garantiza idempotencia por clientRef sin duplicar registros", async () => {
    const db = createMockD1();
    const env = makeEnv(db);
    const payload = {
      clientRef: "fb-same-ref",
      category: "SUGGESTION",
      rating: 4,
      message: "Agregar ecualizador",
    };

    const { ctx: ctx1 } = makeCtx();
    const first = await worker.fetch(
      new Request("https://worker.example/api/feedback", {
        method: "POST",
        headers: { "Content-Type": "application/json", "CF-Connecting-IP": "198.51.100.2" },
        body: JSON.stringify(payload),
      }),
      env,
      ctx1
    );
    expect(first.status).toBe(201);
    const firstJson = (await first.json()) as { ticketId: string };

    const { ctx: ctx2 } = makeCtx();
    const second = await worker.fetch(
      new Request("https://worker.example/api/feedback", {
        method: "POST",
        headers: { "Content-Type": "application/json", "CF-Connecting-IP": "198.51.100.2" },
        body: JSON.stringify(payload),
      }),
      env,
      ctx2
    );
    expect(second.status).toBe(200);
    const secondJson = (await second.json()) as { ticketId: string; duplicate: boolean };
    expect(secondJson.ticketId).toBe(firstJson.ticketId);
    expect(secondJson.duplicate).toBe(true);
    expect(db.rows).toHaveLength(1);
  });

  it("aplica rate limiting por IP (429)", async () => {
    const db = createMockD1();
    const env = makeEnv(db);

    for (let i = 1; i <= 5; i++) {
      const { ctx } = makeCtx();
      const res = await worker.fetch(
        new Request("https://worker.example/api/feedback", {
          method: "POST",
          headers: { "Content-Type": "application/json", "CF-Connecting-IP": "198.51.100.9" },
          body: JSON.stringify({
            clientRef: `ref-${i}`,
            category: "OTHER",
            rating: 5,
            message: `Mensaje ${i}`,
          }),
        }),
        env,
        ctx
      );
      expect(res.status).toBe(201);
    }

    const { ctx: ctxBlocked } = makeCtx();
    const blocked = await worker.fetch(
      new Request("https://worker.example/api/feedback", {
        method: "POST",
        headers: { "Content-Type": "application/json", "CF-Connecting-IP": "198.51.100.9" },
        body: JSON.stringify({
          clientRef: "ref-6",
          category: "OTHER",
          rating: 5,
          message: "Mensaje 6",
        }),
      }),
      env,
      ctxBlocked
    );
    expect(blocked.status).toBe(429);
  });

  it("protege endpoints /api/admin/feedback con Bearer token y actualiza estado", async () => {
    const db = createMockD1();
    const env = makeEnv(db);
    const { ctx } = makeCtx();

    const createRes = await worker.fetch(
      new Request("https://worker.example/api/feedback", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          category: "IMPROVEMENT",
          rating: 5,
          message: "Mejorar caché offline",
        }),
      }),
      env,
      ctx
    );
    const { ticketId } = (await createRes.json()) as { ticketId: string };

    const unauth = await worker.fetch(
      new Request("https://worker.example/api/admin/feedback"),
      env,
      ctx
    );
    expect(unauth.status).toBe(401);

    const listRes = await worker.fetch(
      new Request("https://worker.example/api/admin/feedback", {
        headers: { Authorization: "Bearer secret-admin-token" },
      }),
      env,
      ctx
    );
    expect(listRes.status).toBe(200);
    const listJson = (await listRes.json()) as { items: Array<{ ticket_id: string }> };
    expect(listJson.items).toHaveLength(1);
    expect(listJson.items[0].ticket_id).toBe(ticketId);

    const patchRes = await worker.fetch(
      new Request(`https://worker.example/api/admin/feedback/${ticketId}`, {
        method: "PATCH",
        headers: {
          Authorization: "Bearer secret-admin-token",
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ status: "resolved" }),
      }),
      env,
      ctx
    );
    expect(patchRes.status).toBe(200);
    expect(db.rows[0].status).toBe("resolved");

    const detailRes = await worker.fetch(
      new Request(`https://worker.example/api/admin/feedback/${ticketId}`, {
        headers: { Authorization: "Bearer secret-admin-token" },
      }),
      env,
      ctx
    );
    expect(detailRes.status).toBe(200);
    const detailJson = (await detailRes.json()) as { item: { ticket_id: string } };
    expect(detailJson.item.ticket_id).toBe(ticketId);

    const adminHtmlRes = await worker.fetch(new Request("https://worker.example/admin"), env, ctx);
    expect(adminHtmlRes.status).toBe(200);
    const html = await adminHtmlRes.text();
    expect(html).toContain("Gurru Music");
    expect(html).not.toContain("Mejorar caché offline");

    const delRes = await worker.fetch(
      new Request(`https://worker.example/api/admin/feedback/${ticketId}`, {
        method: "DELETE",
        headers: { Authorization: "Bearer secret-admin-token" },
      }),
      env,
      ctx
    );
    expect(delRes.status).toBe(200);
    expect(db.rows).toHaveLength(0);
  });
});
