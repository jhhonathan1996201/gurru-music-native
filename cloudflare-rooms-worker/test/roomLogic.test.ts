import { describe, expect, it } from "vitest";
import {
  addMember,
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
  normalizeRoomCode,
  publicSnapshot,
  removeMember,
  RoomTrack,
  SKIP_DEBOUNCE_MS,
  verifyJoin,
} from "../src/roomLogic";

function track(id: string, title = `Canción ${id}`): Omit<RoomTrack, "addedBy" | "addedById"> {
  return {
    videoId: id,
    title,
    artist: "Artista Test",
    album: "Álbum Test",
    durationSec: 200,
    thumbnailUrl: `https://i.ytimg.com/vi/${id}/hqdefault.jpg`,
  };
}

describe("roomLogic", () => {
  it("normalizes room codes including optional GM- prefix", () => {
    expect(normalizeRoomCode(" gm-ab23cd ")).toBe("AB23CD");
    expect(normalizeRoomCode("GMABCD")).toBe("GMABCD");
  });

  it("enforces PIN verification and allows admin token bypass", async () => {
    const pinHash = await hashPin("ABC123", "4321");
    const state = initRoom({
      code: "ABC123",
      name: "Noche",
      controlMode: "ALL",
      pinHash,
      adminMemberId: "adm1",
      adminToken: "tok1",
    });

    expect(verifyJoin(state, { memberId: "u2", pinHash: await hashPin("ABC123", "0000") }).ok).toBe(false);
    expect(verifyJoin(state, { memberId: "u2", pinHash }).ok).toBe(true);
    expect(verifyJoin(state, { memberId: "adm1", pinHash: null, adminToken: "tok1" }).ok).toBe(true);

    const snap = publicSnapshot(state);
    expect(snap.hasPin).toBe(true);
    expect("pinHash" in snap).toBe(false);
    expect("adminToken" in snap).toBe(false);
  });

  it("supports 12+ simultaneous friends and syncs chat/reactions", () => {
    const state = initRoom({
      code: "FIESTA",
      name: "Fiesta 12",
      controlMode: "ALL",
      pinHash: null,
      adminMemberId: "u1",
      adminToken: "tok",
    });

    for (let i = 1; i <= 12; i++) {
      const res = addMember(state, { memberId: `u${i}`, nickname: `Amigo ${i}`, nowMs: 1000 + i });
      expect(res.ok).toBe(true);
    }
    expect(state.members).toHaveLength(12);
    expect(state.members[0].isAdmin).toBe(true);

    const chatRes = handleChatSend(state, "u7", "¡Qué temazo!", 2000);
    expect(chatRes.ok).toBe(true);
    expect(chatRes.chatMessage?.senderName).toBe("Amigo 7");

    const rxRes = handleReaction(state, "u9", "🔥", 2100);
    expect(rxRes.ok).toBe(true);
    expect(rxRes.reaction?.emoji).toBe("🔥");
  });

  it("routes non-admin queue adds into suggestions in ADMIN_ONLY mode and supports approve/reject", () => {
    const state = initRoom({
      code: "DJROOM",
      name: "Solo DJ",
      controlMode: "ADMIN_ONLY",
      pinHash: null,
      adminMemberId: "u1",
      adminToken: "tok",
      nowMs: 1000,
    });
    addMember(state, { memberId: "u1", nickname: "DJ", nowMs: 1000 });
    addMember(state, { memberId: "u2", nickname: "Invitado", nowMs: 1010 });

    // Non-admin cannot pause/seek
    expect(handlePlaybackPause(state, "u2", 1100).ok).toBe(false);

    // Non-admin queue_add becomes a pending suggestion
    const addAsGuest = handleQueueAdd(state, "u2", track("vid1", "Rolita"), 1200);
    expect(addAsGuest.ok).toBe(true);
    expect(state.suggestions).toHaveLength(1);
    expect(state.playback.currentTrack).toBeNull();

    // Guest cannot approve own suggestion
    const sugId = state.suggestions[0].id;
    expect(handleSuggestionDecide(state, "u2", sugId, true, 1300).ok).toBe(false);

    // Admin approves -> starts playing immediately when idle
    const approve = handleSuggestionDecide(state, "u1", sugId, true, 1400);
    expect(approve.ok).toBe(true);
    expect(state.suggestions).toHaveLength(0);
    expect(state.playback.currentTrack?.videoId).toBe("vid1");
    expect(state.playback.isPlaying).toBe(true);

    // Second suggestion -> admin rejects
    const sug2 = handleSuggestTrack(state, "u2", track("vid2", "Otra"), 1500);
    expect(sug2.ok).toBe(true);
    const sug2Id = state.suggestions[0].id;
    const reject = handleSuggestionDecide(state, "u1", sug2Id, false, 1600);
    expect(reject.ok).toBe(true);
    expect(state.suggestions).toHaveLength(0);
    expect(state.queue).toHaveLength(0);
  });

  it("debounces rapid double-skips in ALL mode and deduplicates playback_ended across friends", () => {
    const state = initRoom({
      code: "SYNC01",
      name: "Sync",
      controlMode: "ALL",
      pinHash: null,
      adminMemberId: "u1",
      adminToken: "tok",
      initialTrack: { ...track("t1"), addedBy: "A", addedById: "u1" },
      nowMs: 10_000,
    });
    addMember(state, { memberId: "u1", nickname: "A", nowMs: 10_000 });
    addMember(state, { memberId: "u2", nickname: "B", nowMs: 10_001 });
    handleQueueAdd(state, "u1", track("t2"), 10_100);
    handleQueueAdd(state, "u2", track("t3"), 10_200);

    // Simultaneous next from u1 and u2 within 500ms -> only first skips
    const s1 = handlePlaybackNext(state, "u1", 11_000);
    expect(s1.ok).toBe(true);
    expect(s1.ignored).toBeUndefined();
    expect(state.playback.currentTrack?.videoId).toBe("t2");

    const s2 = handlePlaybackNext(state, "u2", 11_000 + SKIP_DEBOUNCE_MS - 100);
    expect(s2.ignored).toBe(true);
    expect(state.playback.currentTrack?.videoId).toBe("t2");

    // 2 clients report playback_ended for t2 -> advances to t3 only once
    const e1 = handlePlaybackEnded(state, "u1", "t2", 20_000);
    expect(e1.broadcastState).toBe(true);
    expect(state.playback.currentTrack?.videoId).toBe("t3");

    const e2 = handlePlaybackEnded(state, "u2", "t2", 20_250);
    expect(e2.ignored).toBe(true);
    expect(state.playback.currentTrack?.videoId).toBe("t3");
  });

  it("handles play, pause, seek, queue removal, admin transfer, mute, kick, pin update, and auto-promotion", async () => {
    const state = initRoom({
      code: "ADM01",
      name: "Admin Test",
      controlMode: "ALL",
      pinHash: null,
      adminMemberId: "u1",
      adminToken: "tok",
      nowMs: 1000,
    });
    addMember(state, { memberId: "u1", nickname: "Ana", nowMs: 1000 });
    addMember(state, { memberId: "u2", nickname: "Luis", nowMs: 2000 });
    addMember(state, { memberId: "u3", nickname: "Sofi", nowMs: 3000 });

    handleQueueAdd(state, "u1", track("v1"), 3100);
    handleQueueAdd(state, "u2", track("v2"), 3200);
    expect(handleQueueRemove(state, "u1", 0, 3300).ok).toBe(true);
    expect(state.queue).toHaveLength(0);

    expect(handlePlaybackSeek(state, "u1", 45_000, 4000).broadcastPlayback).toBe(true);
    expect(state.playback.positionMs).toBe(45_000);
    expect(handlePlaybackPause(state, "u1", 5000).broadcastPlayback).toBe(true);
    expect(state.playback.isPlaying).toBe(false);
    expect(handlePlaybackPlay(state, "u1", 6000).broadcastPlayback).toBe(true);
    expect(state.playback.isPlaying).toBe(true);

    // Mute u3
    expect(handleAdminMute(state, "u1", "u3", true, 6100).ok).toBe(true);
    expect(handleChatSend(state, "u3", "Hola", 6200).ok).toBe(false);

    // Switch mode & update PIN
    expect(handleAdminSetMode(state, "u1", "ADMIN_ONLY", 6300).ok).toBe(true);
    const newHash = await hashPin("ADM01", "9999");
    expect(handleAdminSetPin(state, "u1", newHash, 6400).ok).toBe(true);
    expect(state.pinHash).toBe(newHash);

    // Kick u3 and verify rejoin blocked
    const kick = handleAdminKick(state, "u1", "u3", 6500);
    expect(kick.kickMemberId).toBe("u3");
    expect(verifyJoin(state, { memberId: "u3", pinHash: newHash }).ok).toBe(false);

    // Admin u1 leaves -> u2 becomes admin automatically
    removeMember(state, "u1", 7000);
    expect(state.adminMemberId).toBe("u2");
    expect(state.members[0].isAdmin).toBe(true);

    // Re-add u1, transfer back, and close room
    addMember(state, { memberId: "u1", nickname: "Ana", nowMs: 7100 });
    expect(handleAdminTransfer(state, "u2", "u1", 7200).ok).toBe(true);
    expect(state.adminMemberId).toBe("u1");
    expect(handleAdminClose(state, "u1", 7300).closeRoom).toBe(true);
  });
});
