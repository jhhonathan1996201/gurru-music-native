import { DurableObject } from "cloudflare:workers";
import {
  addMember,
  CommandOutcome,
  ControlMode,
  handleAdminClose,
  handleAdminKick,
  handleAdminMute,
  handleAdminSetMode,
  handleAdminSetPin,
  handleAdminTransfer,
  handleChatSend,
  handlePlaybackEnded,
  handlePlaybackNext,
  handlePlaybackPause,
  handlePlaybackPlay,
  handlePlaybackSeek,
  handleQueueAdd,
  handleQueueRemove,
  handleReaction,
  handleSuggestTrack,
  handleSuggestionDecide,
  hashPin,
  initRoom,
  PersistedRoomState,
  publicSnapshot,
  removeMember,
  RoomTrack,
  verifyJoin,
} from "./roomLogic";

export interface Env {
  MUSIC_ROOM: DurableObjectNamespace<MusicRoomDurableObject>;
}

interface WsAttachment {
  memberId: string;
  nickname: string;
}

const ROOM_STORAGE_KEY = "room";
const IDLE_CLEANUP_MS = 15 * 60 * 1000;

export class MusicRoomDurableObject extends DurableObject<Env> {
  private room: PersistedRoomState | null = null;
  private loaded = false;

  private async ensureLoaded(): Promise<PersistedRoomState | null> {
    if (!this.loaded) {
      this.room = (await this.ctx.storage.get<PersistedRoomState>(ROOM_STORAGE_KEY)) ?? null;
      this.loaded = true;
      if (this.room) {
        // Reconciliar miembros tras hibernación con WebSockets realmente abiertos
        const activeIds = new Set<string>();
        for (const ws of this.ctx.getWebSockets()) {
          const att = ws.deserializeAttachment() as WsAttachment | null;
          if (att?.memberId) activeIds.add(att.memberId);
        }
        this.room.members = this.room.members.filter((m) => activeIds.has(m.id));
      }
    }
    return this.room;
  }

  private async save(): Promise<void> {
    if (this.room) {
      await this.ctx.storage.put(ROOM_STORAGE_KEY, this.room);
    }
  }

  private broadcastJson(payload: unknown): void {
    const raw = JSON.stringify(payload);
    for (const ws of this.ctx.getWebSockets()) {
      try {
        ws.send(raw);
      } catch {
        // WebSocket roto; se limpiará al cerrar
      }
    }
  }

  private sendJson(ws: WebSocket, payload: unknown): void {
    try {
      ws.send(JSON.stringify(payload));
    } catch {
      // Ignorar si ya cerró
    }
  }

  private async scheduleIdleCleanupIfEmpty(): Promise<void> {
    if (this.ctx.getWebSockets().length === 0) {
      await this.ctx.storage.setAlarm(Date.now() + IDLE_CLEANUP_MS);
    } else {
      await this.ctx.storage.deleteAlarm();
    }
  }

  override async fetch(request: Request): Promise<Response> {
    const url = new URL(request.url);

    if (url.pathname === "/internal/info" && request.method === "GET") {
      const state = await this.ensureLoaded();
      if (!state) {
        return Response.json({ exists: false });
      }
      return Response.json({
        exists: true,
        code: state.code,
        name: state.name,
        hasPin: state.pinHash !== null,
        controlMode: state.controlMode,
        memberCount: state.members.length,
      });
    }

    if (url.pathname === "/internal/create" && request.method === "POST") {
      const body = (await request.json()) as {
        code: string;
        name: string;
        controlMode?: ControlMode;
        pin?: string | null;
        adminMemberId: string;
        adminToken: string;
        initialTrack?: RoomTrack | null;
      };
      const pinHash = await hashPin(body.code, body.pin);
      const state = initRoom({
        code: body.code,
        name: body.name,
        controlMode: body.controlMode === "ADMIN_ONLY" ? "ADMIN_ONLY" : "ALL",
        pinHash,
        adminMemberId: body.adminMemberId,
        adminToken: body.adminToken,
        initialTrack: body.initialTrack ?? null,
      });
      this.room = state;
      this.loaded = true;
      await this.save();
      await this.ctx.storage.setAlarm(Date.now() + IDLE_CLEANUP_MS);
      return Response.json({
        code: state.code,
        name: state.name,
        hasPin: state.pinHash !== null,
        controlMode: state.controlMode,
      });
    }

    if (request.headers.get("Upgrade")?.toLowerCase() === "websocket") {
      const state = await this.ensureLoaded();
      const memberId = url.searchParams.get("memberId")?.trim() || "";
      const nickname = url.searchParams.get("nickname")?.trim() || "Invitado";
      const pin = url.searchParams.get("pin");
      const token = url.searchParams.get("token");

      if (!memberId) {
        return Response.json({ error: "Falta memberId" }, { status: 400 });
      }

      const pinHash = state ? await hashPin(state.code, pin) : null;
      const check = verifyJoin(state, { memberId, pinHash, adminToken: token });
      if (!check.ok || !state) {
        return Response.json(
          { error: check.ok ? "Sala no disponible" : check.error, code: check.ok ? 4004 : check.closeCode },
          { status: check.ok ? 404 : check.status },
        );
      }

      // Cerrar posible socket previo del mismo memberId (reconexión)
      for (const oldWs of this.ctx.getWebSockets()) {
        const att = oldWs.deserializeAttachment() as WsAttachment | null;
        if (att?.memberId === memberId) {
          try {
            oldWs.close(1000, "Replaced by new session");
          } catch {
            // Ignorar
          }
        }
      }

      const pair = new WebSocketPair();
      const [client, server] = Object.values(pair);
      server.serializeAttachment({ memberId, nickname } satisfies WsAttachment);
      this.ctx.acceptWebSocket(server);

      const outcome = addMember(state, { memberId, nickname });
      await this.save();
      await this.ctx.storage.deleteAlarm();

      this.broadcastJson({ type: "room_state", room: publicSnapshot(state) });
      if (outcome.chatMessage) {
        this.broadcastJson({ type: "chat_message", message: outcome.chatMessage });
      }

      return new Response(null, { status: 101, webSocket: client });
    }

    return new Response("Not found", { status: 404 });
  }

  override async webSocketMessage(ws: WebSocket, message: string | ArrayBuffer): Promise<void> {
    if (typeof message !== "string") return;
    const att = ws.deserializeAttachment() as WsAttachment | null;
    if (!att?.memberId) return;

    let parsed: Record<string, unknown>;
    try {
      parsed = JSON.parse(message) as Record<string, unknown>;
    } catch {
      this.sendJson(ws, { type: "error", message: "JSON inválido." });
      return;
    }

    const type = String(parsed.type ?? "");
    if (type === "ping") {
      this.sendJson(ws, {
        type: "pong",
        clientSentMs: typeof parsed.clientSentMs === "number" ? parsed.clientSentMs : 0,
        serverTimeMs: Date.now(),
      });
      return;
    }

    const state = await this.ensureLoaded();
    if (!state) {
      this.sendJson(ws, { type: "room_closed", reason: "La sala ya no existe." });
      try {
        ws.close(4004, "Room closed");
      } catch {
        // Ignorar
      }
      return;
    }

    const memberId = att.memberId;
    const nowMs = Date.now();
    let outcome: CommandOutcome = { ok: false, error: "Acción desconocida." };

    switch (type) {
      case "playback_play":
        outcome = handlePlaybackPlay(state, memberId, nowMs);
        break;
      case "playback_pause":
        outcome = handlePlaybackPause(state, memberId, nowMs);
        break;
      case "playback_seek":
        outcome = handlePlaybackSeek(state, memberId, Number(parsed.positionMs ?? 0), nowMs);
        break;
      case "playback_next":
        outcome = handlePlaybackNext(state, memberId, nowMs);
        break;
      case "playback_ended":
        outcome = handlePlaybackEnded(state, memberId, String(parsed.videoId ?? ""), nowMs);
        break;
      case "queue_add":
        outcome = handleQueueAdd(state, memberId, parsed.track as Omit<RoomTrack, "addedBy" | "addedById">, nowMs);
        break;
      case "queue_remove":
        outcome = handleQueueRemove(state, memberId, Number(parsed.index ?? -1), nowMs);
        break;
      case "suggest_track":
        outcome = handleSuggestTrack(state, memberId, parsed.track as Omit<RoomTrack, "addedBy" | "addedById">, nowMs);
        break;
      case "suggestion_decide":
        outcome = handleSuggestionDecide(
          state,
          memberId,
          String(parsed.suggestionId ?? ""),
          Boolean(parsed.approve),
          nowMs,
        );
        break;
      case "chat_send":
        outcome = handleChatSend(state, memberId, String(parsed.text ?? ""), nowMs);
        break;
      case "reaction":
        outcome = handleReaction(state, memberId, String(parsed.emoji ?? ""), nowMs);
        break;
      case "admin_set_mode":
        outcome = handleAdminSetMode(
          state,
          memberId,
          parsed.controlMode === "ADMIN_ONLY" ? "ADMIN_ONLY" : "ALL",
          nowMs,
        );
        break;
      case "admin_set_pin": {
        const rawPin = typeof parsed.pin === "string" ? parsed.pin : null;
        const nextHash = await hashPin(state.code, rawPin);
        outcome = handleAdminSetPin(state, memberId, nextHash, nowMs);
        break;
      }
      case "admin_transfer":
        outcome = handleAdminTransfer(state, memberId, String(parsed.targetMemberId ?? ""), nowMs);
        break;
      case "admin_kick":
        outcome = handleAdminKick(state, memberId, String(parsed.targetMemberId ?? ""), nowMs);
        break;
      case "admin_mute":
        outcome = handleAdminMute(
          state,
          memberId,
          String(parsed.targetMemberId ?? ""),
          Boolean(parsed.muted),
          nowMs,
        );
        break;
      case "admin_close_room":
        outcome = handleAdminClose(state, memberId, nowMs);
        break;
    }

    if (!outcome.ok) {
      this.sendJson(ws, { type: "error", message: outcome.error ?? "No permitido." });
      return;
    }
    if (outcome.ignored) {
      return;
    }

    if (outcome.closeRoom) {
      this.broadcastJson({ type: "room_closed", reason: "El admin cerró la sala." });
      for (const sock of this.ctx.getWebSockets()) {
        try {
          sock.close(1000, "Room closed by admin");
        } catch {
          // Ignorar
        }
      }
      this.room = null;
      await this.ctx.storage.deleteAll();
      return;
    }

    await this.save();

    if (outcome.kickMemberId) {
      for (const sock of this.ctx.getWebSockets()) {
        const sockAtt = sock.deserializeAttachment() as WsAttachment | null;
        if (sockAtt?.memberId === outcome.kickMemberId) {
          this.sendJson(sock, { type: "kicked", reason: "Fuiste expulsado por el admin." });
          try {
            sock.close(4003, "Kicked by admin");
          } catch {
            // Ignorar
          }
        }
      }
    }

    if (outcome.broadcastState) {
      this.broadcastJson({ type: "room_state", room: publicSnapshot(state) });
    } else if (outcome.broadcastPlayback) {
      this.broadcastJson({
        type: "playback_sync",
        playback: state.playback,
        serverTimeMs: Date.now(),
      });
    }

    if (outcome.chatMessage && !outcome.broadcastState) {
      this.broadcastJson({ type: "chat_message", message: outcome.chatMessage });
    }

    if (outcome.reaction) {
      this.broadcastJson({ type: "reaction", reaction: outcome.reaction });
    }
  }

  override async webSocketClose(ws: WebSocket): Promise<void> {
    await this.handleDisconnect(ws);
  }

  override async webSocketError(ws: WebSocket): Promise<void> {
    await this.handleDisconnect(ws);
  }

  private async handleDisconnect(ws: WebSocket): Promise<void> {
    const att = ws.deserializeAttachment() as WsAttachment | null;
    if (!att?.memberId) return;

    // Verificar si el mismo memberId tiene otro WebSocket aún activo (reconexión)
    const hasAnotherSocket = this.ctx.getWebSockets().some((other) => {
      if (other === ws) return false;
      const otherAtt = other.deserializeAttachment() as WsAttachment | null;
      return otherAtt?.memberId === att.memberId;
    });

    if (!hasAnotherSocket) {
      const state = await this.ensureLoaded();
      if (state) {
        const outcome = removeMember(state, att.memberId);
        await this.save();
        if (!outcome.ignored && outcome.broadcastState) {
          this.broadcastJson({ type: "room_state", room: publicSnapshot(state) });
        }
      }
    }

    await this.scheduleIdleCleanupIfEmpty();
  }

  override async alarm(): Promise<void> {
    if (this.ctx.getWebSockets().length === 0) {
      this.room = null;
      await this.ctx.storage.deleteAll();
    }
  }
}
