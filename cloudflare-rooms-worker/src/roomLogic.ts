export type ControlMode = "ALL" | "ADMIN_ONLY";

export const MAX_MEMBERS = 50;
export const MAX_QUEUE = 100;
export const MAX_SUGGESTIONS = 50;
export const MAX_CHAT = 80;
export const SKIP_DEBOUNCE_MS = 1500;
export const ENDED_DEDUP_MS = 4000;
export const ALLOWED_REACTIONS = ["🔥", "❤️", "😂", "😭", "🎵", "👏", "⚡"] as const;

export interface RoomTrack {
  videoId: string;
  title: string;
  artist: string;
  album: string;
  durationSec: number;
  thumbnailUrl?: string | null;
  addedBy: string;
  addedById: string;
}

export interface RoomMember {
  id: string;
  nickname: string;
  isAdmin: boolean;
  muted: boolean;
  joinedAtMs: number;
}

export interface RoomSuggestion {
  id: string;
  track: RoomTrack;
  suggestedBy: string;
  suggestedById: string;
  createdAtMs: number;
}

export interface RoomChatMessage {
  id: string;
  senderId: string;
  senderName: string;
  text: string;
  system: boolean;
  createdAtMs: number;
}

export interface RoomPlaybackState {
  currentTrack: RoomTrack | null;
  isPlaying: boolean;
  positionMs: number;
  updatedAtServerMs: number;
  version: number;
}

export interface PersistedRoomState {
  code: string;
  name: string;
  controlMode: ControlMode;
  pinHash: string | null;
  adminMemberId: string;
  adminToken: string;
  members: RoomMember[];
  kickedIds: string[];
  playback: RoomPlaybackState;
  queue: RoomTrack[];
  suggestions: RoomSuggestion[];
  chat: RoomChatMessage[];
  lastSkipAtMs: number;
  lastEndedVideoId: string | null;
  lastEndedAtMs: number;
  createdAtMs: number;
}

export interface PublicRoomSnapshot {
  code: string;
  name: string;
  controlMode: ControlMode;
  hasPin: boolean;
  adminMemberId: string;
  members: RoomMember[];
  playback: RoomPlaybackState;
  queue: RoomTrack[];
  suggestions: RoomSuggestion[];
  chat: RoomChatMessage[];
  serverTimeMs: number;
}

export interface CommandOutcome {
  ok: boolean;
  error?: string;
  ignored?: boolean;
  broadcastState?: boolean;
  broadcastPlayback?: boolean;
  chatMessage?: RoomChatMessage;
  reaction?: {
    id: string;
    emoji: string;
    senderId: string;
    senderName: string;
    createdAtMs: number;
  };
  kickMemberId?: string;
  closeRoom?: boolean;
}

const CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

export function generateRoomCode(length = 6): string {
  const bytes = new Uint8Array(length);
  crypto.getRandomValues(bytes);
  let out = "";
  for (let i = 0; i < length; i++) {
    out += CODE_ALPHABET[bytes[i] % CODE_ALPHABET.length];
  }
  return out;
}

export function generateId(prefix: string): string {
  const bytes = new Uint8Array(8);
  crypto.getRandomValues(bytes);
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
  return `${prefix}_${hex}`;
}

export function normalizeRoomCode(raw: string): string {
  return raw
    .trim()
    .toUpperCase()
    .replace(/^GM-/, "")
    .replace(/[^A-Z0-9]/g, "");
}

export async function hashPin(code: string, pin?: string | null): Promise<string | null> {
  const trimmed = pin?.trim() ?? "";
  if (!trimmed) return null;
  const payload = new TextEncoder().encode(`${normalizeRoomCode(code)}:${trimmed}`);
  const digest = await crypto.subtle.digest("SHA-256", payload);
  return Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, "0")).join("");
}

export function sanitizeNickname(raw?: string | null): string {
  const clean = (raw ?? "").trim().replace(/\s+/g, " ").slice(0, 28);
  return clean.length > 0 ? clean : "Invitado";
}

export function computeLivePositionMs(playback: RoomPlaybackState, nowMs: number): number {
  if (!playback.currentTrack) return 0;
  let pos = playback.positionMs;
  if (playback.isPlaying) {
    pos += Math.max(0, nowMs - playback.updatedAtServerMs);
  }
  const maxMs =
    playback.currentTrack.durationSec > 0
      ? Math.round(playback.currentTrack.durationSec * 1000)
      : Number.MAX_SAFE_INTEGER;
  return Math.max(0, Math.min(pos, maxMs));
}

export function publicSnapshot(state: PersistedRoomState, nowMs = Date.now()): PublicRoomSnapshot {
  return {
    code: state.code,
    name: state.name,
    controlMode: state.controlMode,
    hasPin: state.pinHash !== null,
    adminMemberId: state.adminMemberId,
    members: state.members,
    playback: state.playback,
    queue: state.queue,
    suggestions: state.suggestions,
    chat: state.chat,
    serverTimeMs: nowMs,
  };
}

function appendChat(state: PersistedRoomState, msg: RoomChatMessage): RoomChatMessage {
  state.chat.push(msg);
  if (state.chat.length > MAX_CHAT) {
    state.chat.splice(0, state.chat.length - MAX_CHAT);
  }
  return msg;
}

function makeSystemMessage(text: string, nowMs: number): RoomChatMessage {
  return {
    id: generateId("sys"),
    senderId: "system",
    senderName: "Sala",
    text,
    system: true,
    createdAtMs: nowMs,
  };
}

export function initRoom(params: {
  code: string;
  name: string;
  controlMode: ControlMode;
  pinHash: string | null;
  adminMemberId: string;
  adminToken: string;
  initialTrack?: RoomTrack | null;
  nowMs?: number;
}): PersistedRoomState {
  const nowMs = params.nowMs ?? Date.now();
  const cleanName = params.name.trim().slice(0, 48) || `Sala ${params.code}`;
  const firstTrack = params.initialTrack ?? null;
  return {
    code: normalizeRoomCode(params.code),
    name: cleanName,
    controlMode: params.controlMode,
    pinHash: params.pinHash,
    adminMemberId: params.adminMemberId,
    adminToken: params.adminToken,
    members: [],
    kickedIds: [],
    playback: {
      currentTrack: firstTrack,
      isPlaying: firstTrack !== null,
      positionMs: 0,
      updatedAtServerMs: nowMs,
      version: 1,
    },
    queue: [],
    suggestions: [],
    chat: [
      makeSystemMessage(
        params.pinHash
          ? `Sala privada "${cleanName}" creada con PIN.`
          : `Sala "${cleanName}" creada.`,
        nowMs,
      ),
    ],
    lastSkipAtMs: 0,
    lastEndedVideoId: null,
    lastEndedAtMs: 0,
    createdAtMs: nowMs,
  };
}

export function verifyJoin(
  state: PersistedRoomState | null,
  params: { memberId: string; pinHash: string | null; adminToken?: string | null },
): { ok: true } | { ok: false; status: number; closeCode: number; error: string } {
  if (!state) {
    return {
      ok: false,
      status: 404,
      closeCode: 4004,
      error: "La sala no existe o ya se cerró.",
    };
  }
  if (state.kickedIds.includes(params.memberId)) {
    return {
      ok: false,
      status: 403,
      closeCode: 4003,
      error: "Fuiste expulsado de esta sala.",
    };
  }
  const alreadyIn = state.members.some((m) => m.id === params.memberId);
  if (!alreadyIn && state.members.length >= MAX_MEMBERS) {
    return {
      ok: false,
      status: 429,
      closeCode: 4008,
      error: "La sala alcanzó el límite máximo de participantes.",
    };
  }
  if (state.pinHash !== null) {
    const isAdminBypass =
      !!params.adminToken &&
      params.adminToken === state.adminToken &&
      params.memberId === state.adminMemberId;
    if (!isAdminBypass && params.pinHash !== state.pinHash) {
      return {
        ok: false,
        status: 401,
        closeCode: 4001,
        error: "PIN o contraseña incorrecta.",
      };
    }
  }
  return { ok: true };
}

export function addMember(
  state: PersistedRoomState,
  params: { memberId: string; nickname: string; nowMs?: number },
): CommandOutcome {
  const nowMs = params.nowMs ?? Date.now();
  const cleanNick = sanitizeNickname(params.nickname);
  const existing = state.members.find((m) => m.id === params.memberId);
  if (existing) {
    existing.nickname = cleanNick;
    existing.isAdmin = state.adminMemberId === existing.id;
    return { ok: true, broadcastState: true };
  }

  if (!state.adminMemberId || state.members.length === 0 && !state.adminMemberId) {
    state.adminMemberId = params.memberId;
  }
  const isAdmin = state.adminMemberId === params.memberId;
  state.members.push({
    id: params.memberId,
    nickname: cleanNick,
    isAdmin,
    muted: false,
    joinedAtMs: nowMs,
  });

  const chatMessage = appendChat(state, makeSystemMessage(`${cleanNick} se unió a la sala`, nowMs));
  return { ok: true, broadcastState: true, chatMessage };
}

export function removeMember(
  state: PersistedRoomState,
  memberId: string,
  nowMs = Date.now(),
): CommandOutcome {
  const idx = state.members.findIndex((m) => m.id === memberId);
  if (idx === -1) return { ok: true, ignored: true };
  const [removed] = state.members.splice(idx, 1);

  let text = `${removed.nickname} salió de la sala`;
  if (state.adminMemberId === memberId && state.members.length > 0) {
    state.members.sort((a, b) => a.joinedAtMs - b.joinedAtMs);
    const nextAdmin = state.members[0];
    nextAdmin.isAdmin = true;
    state.adminMemberId = nextAdmin.id;
    text = `${removed.nickname} salió · ${nextAdmin.nickname} ahora es el admin`;
  }
  const chatMessage = appendChat(state, makeSystemMessage(text, nowMs));
  return { ok: true, broadcastState: true, chatMessage };
}

export function canControl(state: PersistedRoomState, memberId: string): boolean {
  const isMember = state.members.some((m) => m.id === memberId);
  if (!isMember) return false;
  return state.controlMode === "ALL" || state.adminMemberId === memberId;
}

export function isAdmin(state: PersistedRoomState, memberId: string): boolean {
  return state.adminMemberId === memberId && state.members.some((m) => m.id === memberId);
}

export function handlePlaybackPlay(
  state: PersistedRoomState,
  memberId: string,
  nowMs = Date.now(),
): CommandOutcome {
  if (!canControl(state, memberId)) {
    return { ok: false, error: "Solo el admin puede controlar la reproducción." };
  }
  if (!state.playback.currentTrack) {
    const next = state.queue.shift();
    if (!next) {
      return { ok: false, error: "Agrega una canción a la cola para iniciar." };
    }
    state.playback = {
      currentTrack: next,
      isPlaying: true,
      positionMs: 0,
      updatedAtServerMs: nowMs,
      version: state.playback.version + 1,
    };
    return { ok: true, broadcastState: true };
  }
  const livePos = computeLivePositionMs(state.playback, nowMs);
  state.playback = {
    ...state.playback,
    isPlaying: true,
    positionMs: livePos,
    updatedAtServerMs: nowMs,
    version: state.playback.version + 1,
  };
  return { ok: true, broadcastPlayback: true };
}

export function handlePlaybackPause(
  state: PersistedRoomState,
  memberId: string,
  nowMs = Date.now(),
): CommandOutcome {
  if (!canControl(state, memberId)) {
    return { ok: false, error: "Solo el admin puede pausar." };
  }
  if (!state.playback.currentTrack) {
    return { ok: true, ignored: true };
  }
  const livePos = computeLivePositionMs(state.playback, nowMs);
  state.playback = {
    ...state.playback,
    isPlaying: false,
    positionMs: livePos,
    updatedAtServerMs: nowMs,
    version: state.playback.version + 1,
  };
  return { ok: true, broadcastPlayback: true };
}

export function handlePlaybackSeek(
  state: PersistedRoomState,
  memberId: string,
  positionMs: number,
  nowMs = Date.now(),
): CommandOutcome {
  if (!canControl(state, memberId)) {
    return { ok: false, error: "Solo el admin puede mover la barra de progreso." };
  }
  if (!state.playback.currentTrack) {
    return { ok: true, ignored: true };
  }
  const maxMs =
    state.playback.currentTrack.durationSec > 0
      ? Math.round(state.playback.currentTrack.durationSec * 1000)
      : Number.MAX_SAFE_INTEGER;
  const clamped = Math.max(0, Math.min(Math.round(positionMs), maxMs));
  state.playback = {
    ...state.playback,
    positionMs: clamped,
    updatedAtServerMs: nowMs,
    version: state.playback.version + 1,
  };
  return { ok: true, broadcastPlayback: true };
}

function advanceQueueInternal(state: PersistedRoomState, nowMs: number, reasonText?: string): CommandOutcome {
  const next = state.queue.shift() ?? null;
  state.playback = {
    currentTrack: next,
    isPlaying: next !== null,
    positionMs: 0,
    updatedAtServerMs: nowMs,
    version: state.playback.version + 1,
  };
  let chatMessage: RoomChatMessage | undefined;
  if (reasonText) {
    chatMessage = appendChat(state, makeSystemMessage(reasonText, nowMs));
  }
  return { ok: true, broadcastState: true, chatMessage };
}

export function handlePlaybackNext(
  state: PersistedRoomState,
  memberId: string,
  nowMs = Date.now(),
): CommandOutcome {
  if (!canControl(state, memberId)) {
    return { ok: false, error: "Solo el admin puede saltar de canción." };
  }
  if (state.controlMode === "ALL" && nowMs - state.lastSkipAtMs < SKIP_DEBOUNCE_MS) {
    return { ok: true, ignored: true };
  }
  state.lastSkipAtMs = nowMs;
  const member = state.members.find((m) => m.id === memberId);
  const label = member ? `${member.nickname} pasó a la siguiente canción` : undefined;
  return advanceQueueInternal(state, nowMs, label);
}

export function handlePlaybackEnded(
  state: PersistedRoomState,
  memberId: string,
  videoId: string,
  nowMs = Date.now(),
): CommandOutcome {
  if (!state.members.some((m) => m.id === memberId)) {
    return { ok: true, ignored: true };
  }
  const active = state.playback.currentTrack;
  if (!active || active.videoId !== videoId) {
    return { ok: true, ignored: true };
  }
  if (state.lastEndedVideoId === videoId && nowMs - state.lastEndedAtMs < ENDED_DEDUP_MS) {
    return { ok: true, ignored: true };
  }
  state.lastEndedVideoId = videoId;
  state.lastEndedAtMs = nowMs;
  return advanceQueueInternal(state, nowMs);
}

export function handleQueueAdd(
  state: PersistedRoomState,
  memberId: string,
  rawTrack: Omit<RoomTrack, "addedBy" | "addedById">,
  nowMs = Date.now(),
): CommandOutcome {
  const member = state.members.find((m) => m.id === memberId);
  if (!member) {
    return { ok: false, error: "No perteneces a esta sala." };
  }
  if (!canControl(state, memberId)) {
    return handleSuggestTrack(state, memberId, rawTrack, nowMs);
  }
  const track: RoomTrack = {
    ...rawTrack,
    videoId: rawTrack.videoId.trim(),
    title: rawTrack.title.trim().slice(0, 140),
    artist: rawTrack.artist.trim().slice(0, 100),
    album: rawTrack.album.trim().slice(0, 100),
    addedBy: member.nickname,
    addedById: member.id,
  };
  if (!track.videoId || !track.title) {
    return { ok: false, error: "Canción inválida." };
  }

  if (!state.playback.currentTrack) {
    state.playback = {
      currentTrack: track,
      isPlaying: true,
      positionMs: 0,
      updatedAtServerMs: nowMs,
      version: state.playback.version + 1,
    };
    const chatMessage = appendChat(
      state,
      makeSystemMessage(`${member.nickname} puso "${track.title}"`, nowMs),
    );
    return { ok: true, broadcastState: true, chatMessage };
  }

  if (state.queue.length >= MAX_QUEUE) {
    return { ok: false, error: "La cola compartida está llena (máximo 100 canciones)." };
  }
  state.queue.push(track);
  const chatMessage = appendChat(
    state,
    makeSystemMessage(`${member.nickname} agregó "${track.title}" a la cola`, nowMs),
  );
  return { ok: true, broadcastState: true, chatMessage };
}

export function handleQueueRemove(
  state: PersistedRoomState,
  memberId: string,
  index: number,
  nowMs = Date.now(),
): CommandOutcome {
  if (!canControl(state, memberId)) {
    return { ok: false, error: "Solo el admin puede modificar la cola." };
  }
  if (index < 0 || index >= state.queue.length) {
    return { ok: false, error: "Elemento de cola no encontrado." };
  }
  const [removed] = state.queue.splice(index, 1);
  const member = state.members.find((m) => m.id === memberId);
  const chatMessage = appendChat(
    state,
    makeSystemMessage(
      `${member?.nickname ?? "Alguien"} quitó "${removed.title}" de la cola`,
      nowMs,
    ),
  );
  return { ok: true, broadcastState: true, chatMessage };
}

export function handleSuggestTrack(
  state: PersistedRoomState,
  memberId: string,
  rawTrack: Omit<RoomTrack, "addedBy" | "addedById">,
  nowMs = Date.now(),
): CommandOutcome {
  const member = state.members.find((m) => m.id === memberId);
  if (!member) {
    return { ok: false, error: "No perteneces a esta sala." };
  }
  const videoId = rawTrack.videoId.trim();
  const title = rawTrack.title.trim().slice(0, 140);
  if (!videoId || !title) {
    return { ok: false, error: "Canción inválida." };
  }
  if (state.suggestions.some((s) => s.track.videoId === videoId)) {
    return { ok: false, error: "Esa canción ya está pendiente de aprobación." };
  }
  if (state.suggestions.length >= MAX_SUGGESTIONS) {
    return { ok: false, error: "Hay demasiadas sugerencias pendientes." };
  }

  const suggestion: RoomSuggestion = {
    id: generateId("sug"),
    track: {
      ...rawTrack,
      videoId,
      title,
      artist: rawTrack.artist.trim().slice(0, 100),
      album: rawTrack.album.trim().slice(0, 100),
      addedBy: member.nickname,
      addedById: member.id,
    },
    suggestedBy: member.nickname,
    suggestedById: member.id,
    createdAtMs: nowMs,
  };
  state.suggestions.push(suggestion);
  const chatMessage = appendChat(
    state,
    makeSystemMessage(`${member.nickname} sugirió "${title}"`, nowMs),
  );
  return { ok: true, broadcastState: true, chatMessage };
}

export function handleSuggestionDecide(
  state: PersistedRoomState,
  memberId: string,
  suggestionId: string,
  approve: boolean,
  nowMs = Date.now(),
): CommandOutcome {
  if (!isAdmin(state, memberId)) {
    return { ok: false, error: "Solo el admin puede aceptar o rechazar sugerencias." };
  }
  const idx = state.suggestions.findIndex((s) => s.id === suggestionId);
  if (idx === -1) {
    return { ok: false, error: "La sugerencia ya fue procesada." };
  }
  const [sug] = state.suggestions.splice(idx, 1);
  const admin = state.members.find((m) => m.id === memberId);
  const adminName = admin?.nickname ?? "Admin";

  if (!approve) {
    const chatMessage = appendChat(
      state,
      makeSystemMessage(
        `${adminName} rechazó "${sug.track.title}" (sugerida por ${sug.suggestedBy})`,
        nowMs,
      ),
    );
    return { ok: true, broadcastState: true, chatMessage };
  }

  if (!state.playback.currentTrack) {
    state.playback = {
      currentTrack: sug.track,
      isPlaying: true,
      positionMs: 0,
      updatedAtServerMs: nowMs,
      version: state.playback.version + 1,
    };
  } else if (state.queue.length < MAX_QUEUE) {
    state.queue.push(sug.track);
  } else {
    return { ok: false, error: "La cola está llena." };
  }

  const chatMessage = appendChat(
    state,
    makeSystemMessage(
      `${adminName} aceptó "${sug.track.title}" (sugerida por ${sug.suggestedBy})`,
      nowMs,
    ),
  );
  return { ok: true, broadcastState: true, chatMessage };
}

export function handleChatSend(
  state: PersistedRoomState,
  memberId: string,
  rawText: string,
  nowMs = Date.now(),
): CommandOutcome {
  const member = state.members.find((m) => m.id === memberId);
  if (!member) {
    return { ok: false, error: "No perteneces a esta sala." };
  }
  if (member.muted) {
    return { ok: false, error: "El admin te silenció en el chat." };
  }
  const text = rawText.trim().slice(0, 300);
  if (!text) {
    return { ok: true, ignored: true };
  }
  const msg: RoomChatMessage = {
    id: generateId("msg"),
    senderId: member.id,
    senderName: member.nickname,
    text,
    system: false,
    createdAtMs: nowMs,
  };
  appendChat(state, msg);
  return { ok: true, chatMessage: msg };
}

export function handleReaction(
  state: PersistedRoomState,
  memberId: string,
  emoji: string,
  nowMs = Date.now(),
): CommandOutcome {
  const member = state.members.find((m) => m.id === memberId);
  if (!member) {
    return { ok: false, error: "No perteneces a esta sala." };
  }
  if (!(ALLOWED_REACTIONS as readonly string[]).includes(emoji)) {
    return { ok: false, error: "Reacción no permitida." };
  }
  return {
    ok: true,
    reaction: {
      id: generateId("rx"),
      emoji,
      senderId: member.id,
      senderName: member.nickname,
      createdAtMs: nowMs,
    },
  };
}

export function handleAdminSetMode(
  state: PersistedRoomState,
  memberId: string,
  controlMode: ControlMode,
  nowMs = Date.now(),
): CommandOutcome {
  if (!isAdmin(state, memberId)) {
    return { ok: false, error: "Solo el admin puede cambiar el modo de control." };
  }
  if (state.controlMode === controlMode) {
    return { ok: true, ignored: true };
  }
  state.controlMode = controlMode;
  const label =
    controlMode === "ALL" ? "Todos pueden controlar la música" : "Solo el Admin controla (con sugerencias)";
  const chatMessage = appendChat(state, makeSystemMessage(`Modo cambiado: ${label}`, nowMs));
  return { ok: true, broadcastState: true, chatMessage };
}

export function handleAdminSetPin(
  state: PersistedRoomState,
  memberId: string,
  pinHash: string | null,
  nowMs = Date.now(),
): CommandOutcome {
  if (!isAdmin(state, memberId)) {
    return { ok: false, error: "Solo el admin puede cambiar el PIN de la sala." };
  }
  state.pinHash = pinHash;
  const msg = pinHash
    ? "El admin configuró un PIN de acceso para la sala."
    : "El admin quitó el PIN de la sala.";
  const chatMessage = appendChat(state, makeSystemMessage(msg, nowMs));
  return { ok: true, broadcastState: true, chatMessage };
}

export function handleAdminTransfer(
  state: PersistedRoomState,
  memberId: string,
  targetMemberId: string,
  nowMs = Date.now(),
): CommandOutcome {
  if (!isAdmin(state, memberId)) {
    return { ok: false, error: "Solo el admin puede transferir el rol." };
  }
  if (memberId === targetMemberId) {
    return { ok: true, ignored: true };
  }
  const target = state.members.find((m) => m.id === targetMemberId);
  if (!target) {
    return { ok: false, error: "Participante no encontrado." };
  }
  for (const m of state.members) {
    m.isAdmin = m.id === target.id;
  }
  state.adminMemberId = target.id;
  const chatMessage = appendChat(
    state,
    makeSystemMessage(`${target.nickname} ahora es el admin de la sala.`, nowMs),
  );
  return { ok: true, broadcastState: true, chatMessage };
}

export function handleAdminKick(
  state: PersistedRoomState,
  memberId: string,
  targetMemberId: string,
  nowMs = Date.now(),
): CommandOutcome {
  if (!isAdmin(state, memberId)) {
    return { ok: false, error: "Solo el admin puede expulsar participantes." };
  }
  if (memberId === targetMemberId) {
    return { ok: false, error: "No puedes expulsarte a ti mismo." };
  }
  const idx = state.members.findIndex((m) => m.id === targetMemberId);
  if (idx === -1) {
    return { ok: false, error: "Participante no encontrado." };
  }
  const [kicked] = state.members.splice(idx, 1);
  if (!state.kickedIds.includes(targetMemberId)) {
    state.kickedIds.push(targetMemberId);
  }
  const chatMessage = appendChat(
    state,
    makeSystemMessage(`${kicked.nickname} fue expulsado de la sala.`, nowMs),
  );
  return {
    ok: true,
    broadcastState: true,
    chatMessage,
    kickMemberId: targetMemberId,
  };
}

export function handleAdminMute(
  state: PersistedRoomState,
  memberId: string,
  targetMemberId: string,
  muted: boolean,
  nowMs = Date.now(),
): CommandOutcome {
  if (!isAdmin(state, memberId)) {
    return { ok: false, error: "Solo el admin puede silenciar participantes." };
  }
  if (memberId === targetMemberId) {
    return { ok: false, error: "No puedes silenciarte a ti mismo." };
  }
  const target = state.members.find((m) => m.id === targetMemberId);
  if (!target) {
    return { ok: false, error: "Participante no encontrado." };
  }
  target.muted = muted;
  const chatMessage = appendChat(
    state,
    makeSystemMessage(
      muted
        ? `${target.nickname} fue silenciado en el chat.`
        : `${target.nickname} ya puede escribir en el chat.`,
      nowMs,
    ),
  );
  return { ok: true, broadcastState: true, chatMessage };
}

export function handleAdminClose(
  state: PersistedRoomState,
  memberId: string,
  nowMs = Date.now(),
): CommandOutcome {
  if (!isAdmin(state, memberId)) {
    return { ok: false, error: "Solo el admin puede cerrar la sala." };
  }
  const chatMessage = appendChat(state, makeSystemMessage("El admin cerró la sala.", nowMs));
  return { ok: true, closeRoom: true, chatMessage };
}
