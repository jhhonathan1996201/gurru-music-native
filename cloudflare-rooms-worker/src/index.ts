import {
  ControlMode,
  generateId,
  generateRoomCode,
  normalizeRoomCode,
  RoomTrack,
} from "./roomLogic";
import { Env, MusicRoomDurableObject } from "./roomObject";

export { MusicRoomDurableObject };

const CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type",
};

function jsonResponse(data: unknown, status = 200): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      ...CORS_HEADERS,
    },
  });
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }

    const url = new URL(request.url);
    const path = url.pathname;

    if (path === "/health" && request.method === "GET") {
      return jsonResponse({
        ok: true,
        service: "gurru-music-rooms",
        serverTimeMs: Date.now(),
      });
    }

    if (path === "/api/rooms" && request.method === "POST") {
      let body: {
        name?: string;
        nickname?: string;
        controlMode?: ControlMode;
        pin?: string | null;
        memberId?: string;
        initialTrack?: RoomTrack | null;
      };
      try {
        body = (await request.json()) as typeof body;
      } catch {
        return jsonResponse({ error: "JSON inválido." }, 400);
      }

      const memberId = body.memberId?.trim() || generateId("usr");
      const adminToken = generateId("adm");

      let chosenCode = "";
      for (let attempt = 0; attempt < 4; attempt++) {
        const candidate = generateRoomCode(6);
        const stub = env.MUSIC_ROOM.getByName(candidate);
        const infoRes = await stub.fetch("https://room.internal/internal/info");
        const info = (await infoRes.json()) as { exists?: boolean };
        if (!info.exists) {
          chosenCode = candidate;
          break;
        }
      }
      if (!chosenCode) {
        return jsonResponse({ error: "No se pudo reservar código único. Intenta de nuevo." }, 503);
      }

      const stub = env.MUSIC_ROOM.getByName(chosenCode);
      const createRes = await stub.fetch("https://room.internal/internal/create", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          code: chosenCode,
          name: body.name?.trim() || `Sala de ${body.nickname?.trim() || "Gurru"}`,
          controlMode: body.controlMode === "ADMIN_ONLY" ? "ADMIN_ONLY" : "ALL",
          pin: body.pin ?? null,
          adminMemberId: memberId,
          adminToken,
          initialTrack: body.initialTrack ?? null,
        }),
      });
      const created = (await createRes.json()) as {
        code: string;
        name: string;
        hasPin: boolean;
        controlMode: ControlMode;
      };

      return jsonResponse({
        ...created,
        memberId,
        adminToken,
        wsPath: `/ws/rooms/${created.code}`,
      }, 201);
    }

    const infoMatch = path.match(/^\/api\/rooms\/([^/]+)\/info$/);
    if (infoMatch && request.method === "GET") {
      const code = normalizeRoomCode(decodeURIComponent(infoMatch[1]));
      if (code.length < 4) {
        return jsonResponse({ exists: false }, 400);
      }
      const stub = env.MUSIC_ROOM.getByName(code);
      const resp = await stub.fetch("https://room.internal/internal/info");
      const data = await resp.json();
      return jsonResponse(data, resp.status);
    }

    const wsMatch = path.match(/^\/ws\/rooms\/([^/]+)$/);
    if (wsMatch) {
      if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") {
        return jsonResponse({ error: "Se requiere conexión WebSocket." }, 426);
      }
      const code = normalizeRoomCode(decodeURIComponent(wsMatch[1]));
      if (code.length < 4) {
        return jsonResponse({ error: "Código de sala inválido." }, 400);
      }
      const stub = env.MUSIC_ROOM.getByName(code);
      const forwardUrl = new URL(request.url);
      forwardUrl.pathname = "/ws";
      return stub.fetch(new Request(forwardUrl.toString(), request));
    }

    return jsonResponse({ error: "Ruta no encontrada." }, 404);
  },
};
