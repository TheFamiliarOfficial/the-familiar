# FAMILIAR — Development Log

Living development memory for the Fabric 1.20.1 horror mod **FAMILIAR**.
Updated every work session: what changed, what is broken, what was tested, what is next.

- **Mod id:** `familiar`
- **Version:** `1.5.0`
- **Target:** Minecraft 1.20.1, Fabric Loader 0.16.5+, Java 17
- **Artifact:** `build/libs/familiar-1.5.0.jar`
- **Rule set in force:** local-only, no cost, non-destructive; no OS / personal-file / live-install edits; voice RAM-only with opt-out; no destructive world edits without explicit player approval.

---

## 1. Current state (verified)

| Area | Status |
| --- | --- |
| Build | `.\gradlew.bat build --console=plain` → **BUILD SUCCESSFUL** (deprecation/unchecked notes only) |
| Artifact | `build/libs/familiar-1.5.0.jar`, rebuilt after the v1.5.0 final feature pack |
| Jumpscare variants | 4 only: `0` Fog Strike, `1` Lunge & Camera Snap, `2` Phantom Whisper & Behind-Shoulder Breath, `3` Glitch Strobe & Fake Hit |
| Classic face flash (old Variant 4) | **Removed permanently** (code, networking constant, textures, docs) |
| Commands | `/familiar test jumpscare [0-3]` (forced spawns remain in attack phase), `/familiar test <event>` (incl. `phantom_block`, `reflection`, `bed_scare`, `f3_glitch`), `/familiar debug test_all`, `summon watch|stalk|hunt` present |
| Fog | `maxFogDistanceBlocks` default **68.0** (~4.25 chunks); terrain fog start ≈ 6–8 blocks, end at configured horizon even at Dread 0/no entity; tightens toward 36–48 during stalks/hunts or Dread 75+; `/familiar ignore fog` restores vanilla fog; screen-edge mist scales for shader users |
| Blindness/Darkness | Once per chase, hard-capped at 100 ticks (5 s); tracked on `FamiliarEntity.blindnessUsedThisChase` and `FamiliarDirector.BLINDNESS_USED` |
| Day split | `closeSightingUnlockDay` default **3**. Days 0–2: audio/voice/ambient gaslighting/delayed echoes/behind-shoulder breath can run (cooldowns/mic availability); physical appearances are distant fog sightings only (22–38 blocks in mist, silent, vanish into smoke within 16 blocks or on direct crosshair lock). No close manifestations, doppelgängers, spider climb/breach, or hunts before unlock. Day 3+: close encounters unlock. Admin/debug/test commands bypass the day gate. |
| Pre-appearance | Dread 0–39: no body spawns; only environmental/audio madness |
| Peripheral / doppelgänger | Close peripheral/doppelgänger behavior is Day 3+ (gated); doppelgänger snaps back on approach/stare. Distant Day 0–2 sightings use smoke-vanish fog silhouette. |
| Climb / breach | Active hunts climb walls/ceilings (Nyf-style); breach scans front-of-box at foot/eye level on `horizontalCollision` or stall >15 ticks, then staged cracks → `breakBlock(..., true)` on safe blocks only (natural hunts gated to Day 3+) |
| Xaero radar | **Zero presence**: no decoys, no name spoof, `variant:null` / `nothing` icon definition + transparent fallback; no icon/dot/blip/marker |
| Cross-mod mimicry | Local registry scan + per-player fear weights; TAB/map only feeds learning; `/familiar reset` clears weights |
| Sound assets | 43 registered keys, all `.ogg` present and valid Ogg Vorbis |
| Voice | SVC optional behind `VoiceBridge` / `VoiceBridgeHolder`; RAM-only ring buffer (`MAX_FRAMES = 1000`); `/familiar voice off` clears per-player bridge/vault data |
| Pause behavior | `ClientEffects.tick()` returns while paused; `GameMenuScreen` stops only `familiar:*` sound IDs |
| Runtime in-game checks | **Not yet performed in this environment** (see §6) |

---

## 2. Completed changes (session history)

### 1.2.0 polish / pre-release
- Sound asset repair: `sounds.json` slash-form keys + namespaced refs + subtitles; verified all 43 `.ogg` files are valid Ogg Vorbis.
- Client reset on world disconnect/join (`ClientEffects.reset()`): clears overlays/timers and stops hostile/ambient/music sounds.
- Non-forced jumpscares now require a real nearby Familiar (≈12 blocks, up to ≈24 with line of sight).
- Heartbeat proximity/sight gated (≈24 blocks or recently sighted; tempo scales with distance).
- Unprompted ambient/paranoia cues spaced ~45–90 s (`canPlayUnpromptedAmbientCue`).
- Server `PendingSound` queue cleared for disconnecting players; decoys cleaned across dimension changes.
- Summon modes (`watch|stalk|hunt`, default `hunt`), debug commands, full feature test sweep.
- README updated for summon modes, jumpscare test range, disconnect reset, gating/cooldowns.

### Face-overlay jumpscare removal (permanent)
- Deleted `JUMPSCARE_CLASSIC_FACE` and `FamiliarNetworking.FACE`.
- Removed `FACE` texture/fields/rendering + glitch-face draw from `ClientEffects`.
- `parseVariant` fallback → `JUMPSCARE_FOG_STRIKE`, valid range `0–3`.
- Removed `jumpscare_4` / `classic_face` director case and the two face effect usages in `FamiliarEntity` (hunt scare case 4, attack case 3) replaced with FLASH/STATIC.
- Jumpscare weights rebalanced to four equal 25 % variants.
- Command range changed to `integer(0, 3)`; README updated to `[0-3]`.
- Deleted `face.png` from source and stale build resources; `tools/gen_textures.py` no longer writes `face.png` (still generates the mod icon from `make_face()`).
- Jar inspected: only `static.png` / `vignette.png` under `textures/gui`, no `face.png`.

---

## 2a. Phase 1 — Bugs & Safety (COMPLETED this session)

User approved Phase 1 and chose to **keep the default `worldModificationLevel = FULL`** (destructive events remain on by default, but are now correctly gated so `COSMETIC_ONLY` / `NONE` actually behave as documented).

Fixes applied:
- **Jumpscare sting key** — `FamiliarSounds.java:39` now registers `"sting.jumpscare"` (path still `sting/jumpscare`). All four variants now find their sound; `/familiar test_sound sting.jumpscare` verifies.
- **Missing sound keys remapped** (no new assets needed):
  - `ambient.bass_drop` → `ambient.dread_high` (`ClientEffects.java`).
  - `ambient.infrasound` → `ambient.dread_low` (`FamiliarEntity.java` hunt scare).
  - `ambient.reverse_collapse` → `ambient.dread_high` (`FamiliarEntity.java` default hunt scare).
- **Destructive edits now config-gated behind `canModifyWorld()`:**
  - `torchSabotage` — breaks torch only in `FULL`; otherwise cosmetic flicker.
  - `door` — toggles the door only in `FULL`; otherwise plays a ghostly creak without changing it.
  - `gaslightEdit` — chest rotation / plank replacement only in `FULL`; otherwise fake base sound.
  - `handleCallingCard` — torch break / door open only in `FULL`; otherwise falls back to the non-destructive paper item.
- **Whisper-echo precedence** — `player.age % (20 * 60 * 2) == 0` (was firing every 20 ticks).
- **Generic debug jump-scare** — `testEvent("jumpscare")` now uses `testJumpscare(player, -1)` (random forced 0–3, bypasses proximity).
- **Hunt-spawn fallback hardened** — `spawnHuntNear` scans a few valid offsets and returns `null` instead of spawning inside geometry.
- **Banish range unified** — `banish` now expands 160 blocks to match `findStalker` (was 96).
- **`mimic()` voice call** wrapped in try/catch with stock-whisper fallback.
- Removed duplicate `BlockState` import in `FamiliarDirector`.

Verification:
- `.\gradlew.bat build --console=plain` → **BUILD SUCCESSFUL** (only the pre-existing `FamiliarDirector` deprecation note).
- `rg` confirms no remaining `ambient.bass_drop` / `ambient.infrasound` / `ambient.reverse_collapse` references.
- Jar remains `build/libs/familiar-1.2.0.jar`; version unchanged.

---

## 2b. Phase 2 — Slow-burn pacing (COMPLETED this session)

User approved the slower-burn direction. All changes are local and asset-free.

- **Slower passive dread + per-day soft caps.** Base dread rate cut from `0.0022` to `0.0008`/tick (night/sleep `+0.0012`, depth `+0.0006`, low HP `+0.0009`, no-sky `+0.0004`). A per-day cap now clamps passive dread so one bad night can't skip the multi-day arc:

  | Days played | Cap | Resulting stage ceiling |
  | --- | ---: | --- |
  | 0 | 16 | stage 0 |
  | 1 | 24 | stage 1 |
  | 2 | 34 | stage 1 |
  | 3 | 46 | stage 2 |
  | 4 | 56 | stage 2 |
  | 5 | 68 | stage 3 |
  | 6 | 80 | stage 4 at the aggression gate |
  | 7+ | 100 | full |

  Event-driven dread (`jumpscare`, `hunt`, kills) still adds on top, but the tick cap pulls it back down to the day ceiling.
- **Post-hunt quiet window.** `QUIET_UNTIL` map: after a real hunt spawns, 45 s of calm before any new sighting/hunt; only occasional whispers during the window. Enforced in `fireRandom`, `spawnHunt`, `spawnStalker`, `spawnPeripheralGlimpse`, and the day-3 first-sighting auto-roll.
- **Activity-aware event weighting.** `classifyActivity()` reads the existing local `PlayerSample` deque (no new data) → `IDLE` / `TRAVEL` / `UNDERGROUND` / `CAUTIOUS`. `tryActivityEvent()` fires a fitting cue ~32 % of rolls: idle → knock/base sound/mimic; travel → footsteps/lure/peripheral; underground → dread+breath/torch flicker/shake; cautious → close breath/tooltip glitch/knock.
- **Daily major-scare budget.** `MAJOR_SCARES` map with `DAILY_MAJOR_SCARE_BUDGET = 5` per in-game day. Stage-3+ severe/terminal dispatches and hunt escalations spend from it; when exhausted, the director falls back to mid-events instead of stacking hard scares.
- Cleanup added for both new maps on disconnect and `/familiar reset`.

Verification:
- `.\gradlew.bat build --console=plain` → **BUILD SUCCESSFUL** (only the known `FamiliarDirector` deprecation note).
- Version unchanged: `build/libs/familiar-1.2.0.jar`.

Tuning note: these are first-pass numbers. Real feel (caps, 45 s quiet window, 5 scares/day, 32 % activity bias) needs an in-game pass and may be adjusted in a follow-up.

---

## 2c. Phase 3 — Adaptive behaviour & hunting intelligence (COMPLETED this session)

All learning is local, per player/world, stored in the world save; nothing is transmitted.

- **New `FamiliarMemory.java`** (persistent state `familiar_memory`): a per-player profile of activity time, low-light exposure, hole/pillar pressure, AFK ticks, ignored vs acknowledged sightings, and last death position/day.
- **Activity + light learning.** Once per second the director records `idle/travel/underground/cautious` (from the existing local samples) and whether block light is low (≤ 3).
- **Persistence across sessions.** `holeTicks` / `pillarTicks` are written to memory and seeded back into the live counters on join, so enclosure/pillar adaptation survives restarts.
- **Reaction memory / escalation.** When a Familiar vanishes, it records whether the player was looking (`seenTicks > 0`). Repeatedly ignored cues make the profile *bold*:
  - sightings spawn closer (≈12–20 blocks vs 18–30, night 18–30 vs 26–44);
  - stuck hunts teleport behind after 60 ticks instead of 100.
  - Players who engage (acknowledged > ignored + 3) get a longer 65 s post-hunt quiet window (de-escalation).
- **Death memory.** A hunt within 2 in-game days and 8–96 blocks of the last death site anchors its spawn near where the player died ("it remembers").
- **Smarter hunt steering** (`FamiliarEntity.tickHunt`): fire-immune; rises in water; steps out of lava; sidesteps around corners/walls while jumping rather than grinding into geometry.
- `/familiar reset` now also clears the learning profile.

Verification:
- `.\gradlew.bat build --console=plain` → **BUILD SUCCESSFUL** (known `FamiliarDirector` deprecation note only).
- Version unchanged: `build/libs/familiar-1.2.0.jar`.

---

## 2d. v1.2.1.0 — Pre-appearance madness, fog, doppelgänger, climb/breach (COMPLETED this session)

Requested update version bumped to `1.2.1.0` (`gradle.properties`). All new behavior is still local, config-gated, and non-destructive by default policy.

### Fog / visibility
- `FamiliarConfig.maxFogDistanceBlocks` (default `10.0`, clamped `4.0–48.0`) added to `config/familiar.json`.
- `ClientEffects.fogDistanceBlocks()` / `fogStartBlocks()` now compute absolute distances from config, dread, active sightings, proximity and sensory/fog events.
- `BackgroundRendererMixin` clamps shader fog start/end on `FOG_TERRAIN` only and never widens vanilla fog.
- Screen-edge mist HUD tint reinforces the limit for Iris/shaders users (replaces the old `fear > 0.78` red tint).

### Pre-appearance madness (dread 0–39, body never spawns)
- `bodyVisible(player)` gate added to `spawnStalker` / `apparition` / `spawnHunt` / `spawnPeripheralGlimpse`; below dread 40 only environmental cues fire.
- `handlePreAppearanceMadness` (≈28 s spacing, paced by `canPlayUnpromptedAmbientCue`) picks from: delayed wall footsteps, cave-torch pop-off behind the player (silent, smoke/ash, `canModifyWorld()` gated), empty furnace/bed rotation out of view, peripheral silhouette (`PERIPHERAL_SMOKE`), distorted fog whisper/shout, close breathing, torch flicker.
- Client: inventory-open breathing and peripheral shadow silhouette (draws a vanishing edge figure, cleared on reset).

### SVC shouts
- `VoiceBridge.playShout(...)` + `VoiceIntegration.playShout(...)` added; `VoiceFX.shout(...)` pitch-warps, overdrives (`tanh`) and adds long uneven room echo.
- Played 12–25 blocks away in fog/stalks/ambushes, preferring the player's own captured voice then a teammate's; respects `enableVoiceMimicry` and `/familiar voice off`; RAM-only.

### Mimic doppelgänger (dread 75+)
- `FamiliarDirector.handleDoppelganger` spawns at the fog edge (10–14 blocks, line of sight) wearing an online teammate's name (or the player's own in single-player).
- `FamiliarEntity` tracked state `DATA_DOPPEL` / `DATA_DOPPEL_NAME` / `DATA_CLIMBING`, `setDoppelganger` / `tickDoppelganger` / `revertDoppelganger`.
- Snaps back to the true crooked model with bone-crack + glitch cues when approached within 6 blocks or stared at for 1.5 s (30 ticks), then vanishes.
- `FamiliarRenderer` resolves the worn skin by name from the client player list and shows the borrowed nametag; falls back to the normal Familiar texture if unavailable.

### Vertical climbing + safe breach (active hunt/aggro only)
- `tickHunt` has a wall/pillar climbing branch with ledge top-out, synced as `CLIMBING`; `FamiliarModel.setAngles` adds a spider-like scramble pose (early-out before the normal walk/idle swing).
- `tryAntiCheese` now starts a staged breach instead of an instant break. `isBreachableBlock` protects anything with a block entity (chests, barrels, shulkers, furnaces, signs), iron doors/trapdoors, beds, redstone components, dispensers/droppers/hoppers, beacons, spawners, and unbreakable blocks.
- Allowed: wooden doors/trapdoors/fence gates/leaves, glass/panes, dirt, planks, cobblestone.
- Breach uses `World.setBlockBreakingInfo` over 10 stages with wood/glass hit + glitch scrape audio and a final break cue; `canModifyWorld()` gated; cleared on vanish/reset.

### Chat cleanup
- Deleted `CHAT_LINES`, `fakeChat`, `fakeJoin` and all poetic stage text.
- `sendStageMessage` is intentionally silent; stage changes are felt via fog/audio/behavior.
- "Something watches nearby" is now a plain dark-gray hint and is sent **only** while a real `FamiliarEntity` is spawned within tracking range (`findStalker`).
- `fake_base` now plays an environment cue instead of chat.

### Debug + docs
- New `/familiar test voice_shout`, `/familiar test doppelganger`, `/familiar test breach`; all three added to the `TEST_EVENTS` list and `test_all` sweep.
- `FamiliarEntity` debug hooks `debugBreach`, `debugClimb`, `isBreaching`.
- `README.md` and this log updated; build verified **BUILD SUCCESSFUL**.

---

## 2e. v1.4.0 — Radar theft, spider climbing, cross-mod mimicry (COMPLETED; radar portion superseded by §2f)

Version bumped directly from `1.2.1.0` to `1.4.0`; no `1.3.0` artifact or version state was present in this workspace. All work stays local-only, free, and non-destructive. The dynamic radar-theft approach below was intentionally replaced by zero radar presence in §2f.

### Dynamic Xaero radar theft
- `pickLocalRadarType` scans live entities within 48 blocks and copies a real passive/neutral type (`PassiveEntity`, villagers, ambient/water creatures, iron/snow golems) instead of always picking from a fixed farm-animal list.
- `spawnRadarDecoy` now spawns the copied `EntityType` as an invisible, silent, invulnerable, AI-disabled `MobEntity`; `cleanupDecoys` plus `removeDecoys` discard only tracked decoys on timeout, look-at, TAB/map refresh, disconnect, or reset.
- Added `FamiliarNetworking.EVENT_TAB_OPENED`; the client sends it on TAB press and on Xaero map/minimap/waypoint screen init (soft detection by class name, no hard dependency). Server refreshes the disguise on that event.
- `/familiar debug test_radar` and `test_all` report the copied `entityTypeId`.

### Nyf's-spiders-style climbing
- `FamiliarEntity` tracks `DATA_CLIMB_NORMAL` (packed wall/ceiling normal) alongside `DATA_CLIMBING`; `detectClimbNormal` picks a solid adjacent face, `isAtLedge` smooths the top-out, and ceiling-crawl engages under low overhangs.
- Hunt movement clings to the detected surface, pushes away from the wall instead of grinding, crawls up, crests the lip, and clears climb state on vanish/ledge/top-out.
- `FamiliarModel` uses staggered, rapid multi-joint scrabbling with head twist; `FamiliarRenderer.setupTransforms` aligns body pitch/roll to the wall or flips for ceiling crawl.

### Adaptive cross-mod horror mimicry
- Startup `scanHorrorMimics()` walks `Registries.ENTITY_TYPE` in safe try/catch blocks, skips `minecraft`, projectiles/items/vehicles/effects/bosses/tiny critters, and keeps only plausible non-vanilla stalker/horror names or namespaces. No hard dependency on any horror mod.
- `DATA_MIMIC_ID` syncs the borrowed entity type; `FamiliarRenderer` instantiates that registered client entity, copies transform/animation state, and renders its existing renderer. Any failure falls back to the native Familiar model; doppelgänger mode takes priority.
- Rare distant-stalk manifestation (`handleCrossMimic`, stage 2+, 9–48 blocks) and natural spawn application; borrowed shape clears on vanish and on doppelgänger activation.
- `FamiliarMemory.Profile.mimicFear` persists per-player fear weights (NBT `mimic_fear`, clamped 0–100) locally; `/familiar reset` clears it. Weight updates come from camera jerk, sprint flee, hurt/low-health panic, shelter/doorway proxy, map/TAB check, and timeout decay.
- `/familiar test spider_climb`, `/familiar test cross_mimic`, both in `TEST_EVENTS` and `test_all`.

### Verification
- `.\gradlew.bat build --console=plain` → **BUILD SUCCESSFUL**; `build/libs/familiar-1.4.0.jar` and sources jar generated.
- Only the pre-existing `FamiliarDirector` deprecation note remains; no new compile errors.

---

## 2g. v1.4.0 — Day-based psychological escalation split (COMPLETED this session)

Implemented the requested Day 0–2 / Day 3+ split (version stays `1.4.0`, local-only).

- **Config:** Added `closeSightingUnlockDay` (default `3`, clamped `0-60`) to `FamiliarConfig.java` with JSON load/save/getter. README documents it.
- **Director gates:** Added `closeSightingsUnlocked(player)` helper (`daysPlayed >= closeSightingUnlockDay`). Natural close physical spawns/hunts/doppelgängers/shadow movement/sleep-spawn/cross-mimic/peripheral-close/fake-calm ambush are blocked before unlock. Admin/debug paths keep `bypassDayGate=true` / direct forced methods.
- **Distant fog sightings (Days 0–2):** New `spawnDistantFogSighting(...)` spawns a silent silhouette 16–20 blocks away (visible line of sight), marked `distantSighting`. `FamiliarEntity` watches silently; if the player comes within 13 blocks or looks directly at it, it vanishes into smoke. No hunt escalation, no climb/breach, no doppelgänger/cross-mimic on that entity. Natural spawn selectors use distant sightings before unlock.
- **Audio/gaslighting/voice remain Day-0 active:** `handleDayOneGaslighting` still runs (adds breath cue too) and uses cooldown checks only; delayed echo footsteps, behind-shoulder breath, environmental cues, whispers/shouts/mimic/SVC paths remain available subject to existing cooldowns and mic capture availability. SVC capture remains RAM-only (`VoiceVault`) and respects `/familiar voice off` (`VoicePolicy`).
- **Docs:** README + DEV_LOG updated for the new day curve and config key.

Verification:
- `./gradlew.bat build --console=plain` → **BUILD SUCCESSFUL** (49s, 9 actionable tasks; deprecation/unchecked notes only). Fresh `build/libs/familiar-1.4.0.jar` and sources jar produced.

---


## 2h. v1.5.0 ? 6-chunk fog + psychological feature pack (COMPLETED this session)

Version bumped to `1.5.0` (`gradle.properties`). Local-only, no telemetry/network uploads.

- **6-chunk dense atmospheric fog:** `FamiliarConfig.maxFogDistanceBlocks` default changed to `96.0` (6 chunks). Legacy 10/20 values migrate to 96.0; custom values clamp `24.0?160.0`. `BackgroundRendererMixin` clamps fog start ~8?12 and end to the configured horizon (never pulls fog out). `ClientEffects.fogDistanceBlocks()` tightens toward 48?64 during active stalks/hunts or Dread >= 75 (not blind up close). HUD edge-tint reinforcement scales with dread/hunt for shader/Iris users.
- **Day 0?2 distant sightings adjusted for 96-block fog:** `FamiliarDirector.spawnDistantFogSighting(...)` now spawns at 24?42 blocks; `FamiliarEntity` distant-sighting vanish triggers within 16 blocks or when crosshair locks directly on the hitbox (smoke vanish).
- **Phantom block hallucinations (client-side only):** `FAMILIAR:PHANTOM_BLOCK` effect spawns fake torch/cobblestone-doorway/lantern client block states 20?35 blocks away. Restored to original client state and dissolved into dark smoke + low hum when player approaches within 8 blocks or timeout. Never modifies server world.
- **Mirror stalker reflection:** `FAMILIAR:REFLECTION` effect renders a faint translucent silhouette when looking at still water or glass at night (Dread >= 35 trigger in director; debug command available). Vanishes when player turns away.
- **Sleep subversion / bed scare:** `UseBlockCallback` cancels rare night bed interaction and triggers `FAMILIAR:BED_SCARE` (2.5s camera lock + muffled breathing/footsteps). Client shows ?You couldn't sleep. Something is outside.? No night advance, no world mutation.
- **F3 debug corruption (client-only):** `DebugHudMixin` (`getLeftText`) briefly corrupts XYZ/position line underground at high dread when `FAMILIAR:F3_GLITCH` is active (static/Familiar coords) for ~1.5s.
- **Skinwalker voice & sound lure:** isolated/separated/dark-cave bait plays directional mining/chest/footstep/whisper sounds; when SVC sample exists uses distorted SVC whisper/shout bridge call; can escalate to ambush only when close sightings unlocked.
- **Commands/tests:** added `/familiar test phantom_block|reflection|bed_scare|f3_glitch` and included them in `test_all`.
- **Safety/privacy preserved:** no telemetry/uploads/sockets; destructive edits remain gated by existing worldModificationLevel whitelist logic; phantom blocks and F3 corruption are client-side only; voice remains RAM-only and respects opt-out.

Verification:
- `./gradlew.bat build --console=plain` ? **BUILD SUCCESSFUL** (see terminal/build output for this session).

---

## 2i. v1.5.0 final survival integration & fourth-wall polish (COMPLETED this session)

Version remains `1.5.0`. Still local-only, free, non-destructive; no telemetry/uploads/sockets.

### Secret corrupted advancements
- New data files under `src/main/resources/data/familiar/advancements/`:
  - `survive_first_hunt.json` — granted when a Familiar finishes a hunt without killing the player (`FamiliarEntity.endHunt`).
  - `witness_doppelganger.json` — granted when `FamiliarDirector.spawnDoppelganger` succeeds.
  - `heard_voice_mimic.json` — granted only when a real SVC clip actually plays (`mimic`, `tryVoiceShout`, `tryVoiceWhisper` / `tryMimicNearbyPlayer`); stock-audio fallbacks do not count.
- All three use `minecraft:impossible` criteria (code-granted only), `hidden: true`, `show_toast: false`, `announce_to_chat: false`, so they are silent and never spoil themselves.
- New `FamiliarAdvancements.grant(...)` helper resolves the advancement via `MinecraftServer.getAdvancementLoader()` and grants all unobtained criteria inside a try/catch so cosmetics never break gameplay.
- Glitched titles/descriptions added to `assets/familiar/lang/en_us.json` (`ST!LL BR3ATH1NG`, `FAC3_1S_Y0URS`, `V01C3_L0CK`).

### Survival counterplay: Ashen Ward / Tarnished Mirror
- New `AshenWardItem.java` (`familiar:ashen_ward`), registered in `FamiliarModItems` and added to the Tools creative group; `FamiliarMod.onInitialize()` calls `FamiliarModItems.init()`.
- Crafting: shapeless `minecraft:copper_ingot` + `minecraft:amethyst_shard` + `minecraft:charcoal` (data/familiar/recipes/ashen_ward.json). Item model + 16x16 generated texture added; no paid/assets-from-disk dependencies.
- Held (main or offhand): every 30 ticks, if a real Familiar is within **24 blocks**, plays a soft amethyst resonance + low bass note with volume/pitch scaled by closeness and a tiny ash particle tick. This is a diegetic proximity cue, not a radar marker/UI overlay.
- Right-click: finds nearby Familiar for the player (48-block scan), banishes it and any other nearby Familiar via `beginVanish`, emits smoke + soul-fire + extinguish/break sounds, reduces Dread by **25**, and calls new `FamiliarDirector.clearHuntPressure(player)` (clears blindness/mimic/quiet tokens, sends `HUNT_TIMER` 0, and sets a 45 s calm window). Copies are consumed once outside Creative.
- `clearHuntPressure` was added next to `clearChaseBlindness`; it deliberately does not touch the daily major-scare budget or persisted learning.

### Verification
- `./gradlew.bat build --console=plain` → **BUILD SUCCESSFUL** (9s, 9 actionable tasks; only existing deprecation/unchecked notes).
- Fixed two compile errors during implementation: restored `SoundEvents.BLOCK_NOTE_BLOCK_BASS.value()` (a `Reference<SoundEvent>` in this mapping) and replaced an unconditional `instanceof ServerWorld` pattern with a direct `getServerWorld()` assignment (Java 17 source level).
- Resource JSONs (3 advancements, 1 recipe, 1 item model) and `en_us.json` updated; no server block writes from the ward.

---
## 2f. v1.4.0 refresh — playtest fixes (COMPLETED this session)

All five playtest fixes were applied in source, rebuilt, and packaged into a fresh `build/libs/familiar-1.4.0.jar`. Version state remains `1.4.0`.

### 1. Wider fog
- `FamiliarConfig.maxFogDistanceBlocks` default is now **20.0**; explicit old `10.0` values migrate to `20.0` on config load.
- `ClientEffects.fogStartBlocks()` clamps terrain fog start to **4.0–6.0** blocks; the fallback fog distance is 20.0.
- `BackgroundRendererMixin` clamps `FOG_TERRAIN` start to 4.0–6.0 and end to **20.0–22.0**, and never pulls fog outward for underwater/Nether/End cases.
- README now documents the 20-block default and the effective shader window.

### 2. Single-use, capped blindness
- Added `FamiliarEntity.blindnessUsedThisChase` plus `consumeChaseBlindness(ServerPlayerEntity, int)`; duration is clamped to 1–100 ticks and both Blindness and Darkness are applied with `showParticles = false`.
- `FamiliarDirector.applyChaseBlindnessOnce(...)` now delegates to the source entity token, with `BLINDNESS_USED` as the forced-test fallback. The helper marks the director token only when the entity actually consumes the hit.
- The director token and entity set are cleared when a hunt starts, ends, or the Familiar vanishes.
- Removed the raw `DARKNESS 120` / `BLINDNESS 40` stack from `FamiliarEntity.attackTarget`; Variant 0 now uses the same once-per-chase 100-tick helper.
- Hunt scare case 3 and the attack default no longer send `BLACKOUT`; they dispatch the phantom-whisper variant instead.

### 3. Variant 2 — Phantom Whisper & Behind-Shoulder Breath
- `FamiliarNetworking.JUMPSCARE_PHANTOM_WHISPER` (2) is the canonical name; `JUMPSCARE_BLACKOUT_WHISPER` remains only as a legacy alias.
- Client handling plays `whisper.behind_you_rev`, `body.breath_close` and `body.heartbeat_fast`, with light static and a small `shakeTicks`/`CameraMixin` twitch.
- `drawJumpscare` for variant 2 uses faint edge gradients and hazy banding only — no opaque fill, no face overlay, no pitch-black screen.
- Director case 2 plays the private distorted whisper, fades the entity with `vanishNowPublic`, and keeps 0–3 as the only jumpscare range. `/familiar test jumpscare` still forces a spawned Familiar into attack phase.

### 4. Reliable, safe breaching
- `tryAntiCheese` now attempts a breach as soon as `horizontalCollision` is set or `stuckTicks > 15`; the old 80-tick wait applies only to the retreat-to-watch fallback.
- `tryStartBreach` scans directly in front of the Familiar's bounding box at foot, leg and eye level, over ~2 blocks, and refuses to dig past the first protected collision block.
- Whitelist unchanged: wooden doors/trapdoors/fence gates, glass/panes, leaves, dirt, planks, cobblestone. Block entities, beds, iron doors, unbreakable blocks, redstone and storage remain protected.
- `tickBreach` uses `world.setBlockBreakingInfo` for visible crack stages every 2 ticks, wood/glass hit + `FOLEY_GLITCH` scrape audio, and finishes with `world.breakBlock(pos, true)` plus break/wet-step cues.
- `debugBreach` respects `worldModificationLevel`, faces the target before scanning, and the director fallback positions the entity in front of a nearby safe barrier.

### 5. Zero Xaero radar presence
- Removed all passive-mob decoy spawning/tracking/refresh logic and the `enableXaeroSpoof` config option.
- `FamiliarEntity.setHunting` no longer renames the entity to `it_hunts`; there is no name or mob-type spoof at any phase.
- `assets/xaerominimap/entity/icon/definition/familiar/familiar.json` maps both the literal `null` variant id and `default` to Xaero's unrecognized `nothing` form, so the icon resolver returns no icon. A mirrored definition is kept under `assets/familiar/xaerominimap/...` for documentation.
- Added a 100% transparent 16×16 RGBA fallback sprite (`familiar_none.png`) in both locations.
- `/familiar debug test_radar` now reports `hidden (zero radar identity; no decoy entities)` and no longer claims to spawn a blip.

### 6. Pause-safe client timing/audio
- `ClientEffects.tick(MinecraftClient)` returns immediately when `client == null`, `client.isPaused()` or `client.world == null`; no overlay/heartbeat timers advance on pause.
- `ScreenEvents.AFTER_INIT` calls `ClientEffects.pauseAudio()` when a `GameMenuScreen` opens in a paused single-player world.
- `pauseAudio()` / `reset()` now stop only the IDs returned by `FamiliarSounds.ids()` instead of flushing all MASTER/HOSTILE/AMBIENT/MUSIC sounds. Vanilla and other mods' audio is unaffected.

### Supporting cleanup
- Peripheral silhouettes and doppelgängers now spawn **12–17** blocks away (`12.0 + random*5.0`) so they sit inside the new fog window.
- README and DEV_LOG current-state/checklists updated; no stale radar-decoy or 10-block-fog claims remain in player-facing docs.

### Verification
- `.\gradlew.bat build --console=plain` → **BUILD SUCCESSFUL**; fresh `familiar-1.4.0.jar` and sources jar generated.
- Compile notes only: generic deprecation note in main sources and unchecked-cast note in `FamiliarRenderer.java`.
- In-game verification is still required for feel-sensitive behavior (see §6).

---

## 3. Read-only audit — findings

### 3.1 Bug: jumpscare sting is silent (key mismatch) — HIGH
`FamiliarSounds.java:39` registers the event under the **dotted** key `"sting/jumpscare"` inside the `BY_KEY` map, but every consumer looks it up as `"sting.jumpscare"`:

- `ClientEffects.java:269`, `:271` — Fog Strike / fallback variant sound.
- `FamiliarEntity.java:504` — hunt scare case 5.
- `FamiliarDirector.java:305` — `test_all` audio sample.

`FamiliarSounds.get("sting.jumpscare")` returns `null`, so the jumpscare fire-and-forget sting is **completely silent** on all four variants (other layered sounds still play). The asset `sting/jumpscare.ogg` and the `sounds.json` entry are correct; only the registry key is wrong.

**Fix:** register as `register("sting.jumpscare", "sting/jumpscare")`. One line. Verify with `/familiar test_sound sting.jumpscare`.

### 3.2 Bug: three scare branches reference non-existent sounds — HIGH (content gap)
Unregistered keys, no `.ogg`, no `sounds.json` entry (all null-safe, so no crash — they simply do nothing):

| Key | Used at | Effect lost |
| --- | --- | --- |
| `ambient.bass_drop` | `ClientEffects.java:264` | Lunge/Snap body impact |
| `ambient.infrasound` | `FamiliarEntity.java:515` | hunt scare case 8 |
| `ambient.reverse_collapse` | `FamiliarEntity.java:528` | hunt scare default |

**Fix options:** (a) generate + register the three assets, or (b) remap to existing keys (`ambient.dread_high`, `sting.hit`, `ambient.chase`). Option (b) is instant and free.

### 3.3 Bug: destructive world edits are not config-gated — HIGH (also a policy conflict)
`FamiliarConfig.worldModificationLevel` defaults to `FULL` and several events bypass it entirely:

| Location | Effect | Gate present? |
| --- | --- | --- |
| `FamiliarDirector.java:720` `torchSabotage` | `breakBlock(..., true)` destroys torch, drops item | **No** |
| `FamiliarDirector.java:735, 741` `gaslightEdit` | rotates chests; replaces `OAK_PLANKS` with `STRIPPED_OAK_LOG` (permanent) | **No** |
| `FamiliarDirector.java:1252` `door` | toggles any nearby door | **No** |
| `FamiliarDirector.java:1016, 1028` `handleCallingCard` | breaks torches / opens doors | only `canPlaceCosmetic()` (too weak — lets COSMETIC_ONLY destroy) |
| `FamiliarDirector.java:713–729` `tryAntiCheese` | breaks weak blocks / places dirt | `canModifyWorld()` ✅ |
| `FamiliarDirector.java:1680` `mimicArchitecture` | places planks | `canModifyWorld()` ✅ |

This contradicts the standing "never make destructive world changes without explicit player approval" rule. **Recommended fix:** gate every destructive edit behind `canModifyWorld()`, make `handleCallingCard` never destroy blocks (cosmetic only: item drop / sign / open door), and consider changing the **default** to `COSMETIC_ONLY` so out-of-the-box play is non-destructive. Needs the user's decision on default before Phase 1.

### 3.4 Bug: operator-precedence error in whisper-echo cadence — MEDIUM
`FamiliarDirector.java:215`
```java
if (stage >= 3 && player.age % 20 * 60 * 2 == 0) tryWhisperEchoChain(player);
```
`%`, `*` share precedence (left-to-right) → `((age % 20) * 120) == 0`, i.e. fires every 20 ticks (1 s) instead of every 2 minutes. Impact is limited because `tryWhisperEchoChain` has its own 10-minute internal cooldown, but the condition is wrong.

**Fix:** `player.age % (20 * 60 * 2) == 0`.

### 3.5 Bug: `/familiar test jumpscare` (generic) can no-op — LOW (debug)
`testEvent("jumpscare")` → `jumpscare(player)` → `jumpscareInternal(..., forcedVariant = -1, allowSpawnAssist = false)`, which returns early unless `hasNearbyFamiliar(...)`. In `test_all`, the generic `jumpscare` entry therefore silently does nothing unless a familiar was spawned by an earlier event. Numbered variants (`jumpscare_0..3`) are forced and work.

**Fix:** make the generic debug jump-scare pick a random forced variant.

### 3.6 Bug: hunt-spawn fallback can place the entity inside geometry — LOW
`FamiliarDirector.java:1480` `spawnHuntNear` last-resort returns `spawnAt(player, x, y, z + 2.0, true)` without a spawnability check. Non-collidable ghost so low severity, but can appear inside a wall.

### 3.7 Inconsistency: banish vs find vs count ranges — LOW
`findStalker` searches 160 blocks, `count` uses 180, but `banish` only discards within 96 (`FamiliarDirector.java:1902`). A familiar beyond 96 blocks survives `/familiar banish` and `reset`; a persistent far entity could leak past a cleanup.

### 3.8 Cleanup: duplicate import — cosmetic
`FamiliarDirector.java:23` and `:42` both import `net.minecraft.block.BlockState`.

### 3.9 Robustness: unguarded SVC call in `mimic()` — LOW
`FamiliarDirector.mimic()` (`:1506–1510`) calls `VoiceBridgeHolder.get().playMimic(...)` without try/catch, unlike the other voice paths. `VoiceBridge.NONE` is safe, but a real SVC implementation that throws would propagate. Wrap it.

### 3.10 Side effect: `ClientEffects.reset()` stops all hostile/ambient/music sounds — LOW/acceptable
On join/disconnect it calls `stopSounds(null, HOSTILE/AMBIENT/MUSIC)`, which can also cut vanilla mobs/music for one instent. Acceptable, but scope-stop to mod sounds if it ever feels wrong.

---

## 4. Audit — adaptive systems & pacing assessment

### 4.1 What adaptive behaviour exists today
- **Dread accrual** (`FamiliarDirector.tickPlayer`): time + night + depth + sleeping + low health + no sky visibility, clamped 0–100, persisted per player/world (`FamiliarAttachments`, overworld `PersistentState`).
- **Hole / pillar detection** (`handleAdaptiveLearning`): counts ticks fully enclosed or perched; triggers overhead sounds or a silent watcher.
- **Movement sampling** (`capturePlayerSample`): 24 samples @ 0.5 s (pos/yaw/pitch/sneak/sprint) replayed onto a distant stalker (`tryUncannyMimicry`).
- **Base memory + calling cards**: remembers bed/base within 256 blocks; dawn calling cards (torch/door/paper).
- **Dread contagion**: high-dread player leaks static/low heartbeat to nearby players.
- **Anti-cheese**: unreachable target → break weak blocks / place dirt / retreat-and-ambush.

### 4.2 Gaps / incomplete adaptation
- Adaptive counters (`HOLE_TICKS`, `PILLAR_TICKS`, `LAST_*`, `PLAYER_SAMPLES`) are **in-memory only** and reset on restart/disconnect; only `DreadState` (dread, encounters, stage, flags, firstDay, base, last calling card) persists. So "learning" is per-session.
- No habit model: doesn't learn frequented paths, mining-vs-building behaviour, preferred light level, AFK windows, door/portal usage, or last-death location.
- Movement mimicry replays posture but does not reproduce actual pathing/gaze direction over time.
- No per-player difficulty adaptation (e.g., ease off after repeated scares, escalate after ignoring cues).

### 4.3 Slow-burn pacing
- Grace after join **2–3 min**; day-1 cap 90 s; `nextDelay` scales 45–180 s by dread and `eventCooldownMultiplier`.
- Day gates: watch **day 1**, active stalk **day 3**, aggression/hunt **day 6**; first sighting auto-rolls around day 3.
- Dread ramp is fairly fast: base ≈0.044/s, night/sleep add ≈0.070/s → a sleeping/night player can reach stage 4 in roughly 15–25 min. Day gates still block hunts until day 6, so it mostly affects stage messages and severity text.
- **Tuning item:** consider slower passive dread and/or per-day caps so stage progression matches the intended multi-day burn.
- `SILENT_STALK` early-returns before the event timer decrements, pausing scheduled events for the 2–4 min silence window (likely intentional).

### 4.4 Stalking / hunting AI
- Attack movement is scripted `setVelocity` + jump-on-collision with navigation disabled — no pathfinding, no water/lava handling, can stall on complex terrain (mitigated by stuck teleport after 100 ticks and anti-cheese after 4 s unreachable).
- Hunt = 30 s chase, damage 4 + Darkness/Blindness, then vanish. Adds HUNT_TIMER HUD.
- Stalk = stare/step-closer/vanish logic, crosshair-triggered vanish, first-sight timing budget, peripheral hallucination variants.
- Good enough for a ghost; the main jank risk is terrain/verticality and the residual fallback spawn.

---

## 5. Prioritized roadmap (all items local & free of cost)

Order per assignment: **bugs → slow-burn pacing → adaptive & hunting intelligence → encounter variety → animations/models.**

### Phase 1 — Bugs & safety (COMPLETED — see §2a)
1. Fix `sting.jumpscare` registry key (§3.1) and remap/register the 3 missing sounds (§3.2). ✅
2. Gate **all** destructive edits behind `canModifyWorld()`; make calling cards non-destructive (§3.3). ✅ (default kept `FULL` per user choice)
3. Fix whisper-echo precedence (§3.4). ✅
4. Make generic debug jump-scare select a forced variant (§3.5). ✅
5. Harden `spawnHuntNear` fallback with a spawnability check (§3.6); unify banish/find/count ranges (§3.7). ✅
6. Wrap `mimic()` voice call; remove duplicate import (§3.8–3.9). ✅
7. Rebuild + update this log; keep version `1.2.0`. ✅

### Phase 2 — Slow-burn pacing (COMPLETED — see §2b)
- Re-tune passive dread ramp and add per-day soft caps so stages track days, not minutes. ✅
- Add explicit "quiet window" after a hunt/vanish before any new sighting. ✅
- Activity-aware event weighting (mining vs building vs travelling vs idle) using existing samples (local only). ✅
- Optional "day budget": cap simultaneous scare types per in-game day. ✅

### Phase 3 — Adaptive behaviour & hunting intelligence (COMPLETED — see §2c)
- Persist adaptive counters (hole/pillar/afk/base-visits) in `DreadState` (local NBT). ✅ (dedicated `FamiliarMemory` state)
- Habit model per player/world: frequented positions/time-of-day, door/portal use, light preference, AFK detection, last-death site. ✅ (activity/light/AFK/death; path & door histogram deferred)
- Smarter hunt steering: simple obstacle avoidance / node teleports instead of raw velocity; water/lava/vertical handling; prefer ambush points the player can't see. ✅ (sidestep, water/lava, fire immunity, death-site ambush)
- Escalation/de-escalation based on reactions (ignored cues → bolder; repeated panic → back off), all computed locally with `/familiar reset` control. ✅ (ignored/acknowledged cues)
- Per-player difficulty adaptation (never transmits data off-machine). ✅ (bold vs engaged profile)

### Phase 4 — Encounter variety (SUPERSEDED by v1.2.1.0)
- The requested v1.2.1.0 update replaced this plan: pre-appearance madness, fog limits, SVC shouts, mimic doppelgänger, and staged climb/breach were implemented instead (see §2d).
- Deferred ideas from the old plan (water reflections, tooltip swaps, door-lock rattle, animal-flight wave) remain candidates for a later session.

### Phase 5 — Animations & models (partial)
- Wall/ceiling climb scramble pose + wall-normal body alignment and doppelgänger borrowed-skin rendering delivered in v1.2.1.0/v1.4.0.
- Remaining: idle sway/breathing refinement, head-track polish, lunge/vanish animation, crawl-under-covers pose, alternate silhouettes.

All phases are 100 % local and free: procedurally generated textures/audio (existing `tools/gen_textures.py`, `tools/audio_gen.py`), no paid services, no external telemetry.

---

### 2026-12-17 (model replacement) - Hollowhorn Deer Blockbench model + preserved climb animation
- `Request`: "Inside my downloads folder there is a new .bmmodel, delete anything used in the prevous model including animations other than the climbing one and use this one that comes w its own animations". The new file found in Downloads was `hollowhorn-deer.bbmodel` (Blockbench free model, 128x128, 35 groups, 162 cubes, 5 animations: `idle`, `walk`, `attack`, `scream`, `death`); no climb clip exists in that file.
- `Previous model/animation assets removed/retired`: deleted `assets/familiar/textures/entity/familiar.png` (old humanoid 128x128 texture) and `tools/bbmodel_texture.png`. Removed the old humanoid body-part model (`bb_main`/shoulders/elbows/hips/knees/head/jaw walk-idle-climb pose) and replaced the procedural walk/idle/jaw animation with the new clip-driven system. The legacy `make_familiar_skin()` generator in `tools/gen_textures.py` was retired (no longer writes `familiar.png`).
- `New model integration (Java, no runtime loader dependency)`: added `tools/gen_model_from_bbmodel.py` which extracts the embedded texture and converts the `.bbmodel` geometry/UVs + `idle/walk/attack/scream/death` keyframes into `FamiliarModelData.java` (part hierarchy/cuboids) + a compact animation resource `assets/familiar/models/entity/hollowhorn_deer.anim`. `FamiliarModel.java` now renders that hierarchy and samples the new clips (idle/walk/attack/scream/death) while **preserving the old climbing animation** as a procedural wall/ceiling scramble override when `FamiliarEntity.isWallClimbing()` (same climb-normal contract; renderer `setupTransforms` unchanged).
- `Renderer/resource wiring`: `FamiliarRenderer` now uses `textures/entity/hollowhorn_deer.png`; old `textures/entity/familiar.png` removed. Dread/panic/SVC/mimic/doppelganger/cross-mimic behavior unchanged (doppelganger still uses player skin/model path when a borrowed skin is resolved).
- `Validation`: `./gradlew.bat build --console=plain` PASS after replacement (`BUILD SUCCESSFUL`). Manual in-game visual/animation verification (especially climb pose on the new deer rig) still required.

## 6. Testing status

### Verified this session
- `./gradlew.bat build --console=plain` → **BUILD SUCCESSFUL** after the v1.5.0 final feature pack and again after the 2026-12-18 visibility/audio/fog/HUD fixes; `familiar-1.5.0.jar` and sources jar regenerated.
- Secret advancement JSONs parse and use `minecraft:impossible` + hidden/silent display flags; grants are wired to hunt survival, doppelgänger spawn, and real SVC playback only.
- Ashen Ward compiles, is registered/craftable, uses existing entity + dread APIs, and performs no block mutations.
- README and this log document the 68-block fog, 22–38 block distant sightings / 16-block vanish, new tests, advancements, and ward behavior.
- No stale `ambient.bass_drop` / `ambient.infrasound` / `ambient.reverse_collapse` references remain.
- No stale `it_hunts`, `enableXaeroSpoof`, decoy-spawn, or Variant-2 blackout paths in the active source.
- New `FamiliarMemory` persistent state compiles and is wired into join/reset/death/activity paths.
- Jar contents: no `face.png`; only `static.png` / `vignette.png` under `textures/gui`.
- Xaero definition JSON parses; transparent 16×16 RGBA fallback sprite written to both resource locations.
- 43 sound keys registered; 43 `.ogg` assets present and valid Ogg Vorbis.
- Static code audit of `FamiliarDirector`, `FamiliarEntity`, config, attachments, lore, voice stack, client effects/model, and the latest fog/blindness/breach/radar/pause paths.

### Manual in-game checks still pending (cannot run a client here)
- [ ] Jumpscares 0–3 after the face removal (visuals + audio).
- [ ] Jumpscare sting audible after the key fix (Phase 1).
- [ ] Sound/subtitle playback across events; `/familiar test_sound all`.
- [ ] SVC / Xaero none / one / both compatibility matrix.
- [ ] Disconnect/join overlay + sound reset.
- [ ] Proximity/sight gating feel; ambient 45–90 s spacing.
- [ ] Phase 2 pacing: day caps stage progression (stay low on day 0–2), 45 s post-hunt calm, activity-biased cues, max 5 major scares/day.
- [ ] Phase 3 learning: activity profile accumulates, memory persists across restart, bold players get closer sightings, engaged players get 65 s calm, death-site ambush triggers within 2 days/8–96 blocks, hunt handles water/lava/corners.
- [ ] World-modification gating after Phase 1 (destructive events blocked in `COSMETIC_ONLY`/`NONE`).
- [ ] Hunt AI on complex terrain; anti-cheese behaviour.
- [ ] v1.4.0 refresh: fog reads as ~20-block visibility with a 4–6 block fade with and without Iris shaders; silhouettes at 12–17 blocks remain visible; screen-edge mist does not over-darken.
- [ ] v1.2.1.0: dread 0–39 produces no body, only madness cues (wall steps, cave torch pop-off behind, rotated empty furnace/bed, peripheral silhouette, fog whisper/shout, inventory breathing).
- [ ] v1.2.1.0: SVC shout is louder and farther (12–25 blocks), pitch-warped/echoed, and still obeys `/familiar voice off`.
- [ ] v1.2.1.0: doppelgänger wears teammate/own skin + nametag at the fog edge, then snaps to the crooked model on approach or 1.5 s stare.
- [ ] v1.4.0 refresh: wall/pillar climb tops out cleanly (3-block pillar no longer cheeses); breach starts as soon as motion is blocked or stalled >15 ticks, shows crack stages/scrape audio, drops blocks, never touches chests/beds/furnaces/redstone/block entities, and respects `worldModificationLevel`.
- [ ] v1.2.1.0: chat is clean (no roleplay lines); "Something watches nearby" only appears with a real nearby Familiar.
- [ ] v1.4.0 refresh: with Xaero Minimap/World Map installed, Familiar produces no icon, dot, color blip, name marker or entity marker; `/familiar debug test_radar` reports zero radar identity and spawns nothing.
- [ ] v1.4.0 refresh: variant 2 plays distorted whisper/breath/heartbeat with a subtle twitch, vanishes the entity, and never paints the screen black.
- [ ] v1.4.0 refresh: Blindness/Darkness fires once per chase for ≤5 s; repeated hits during the same hunt do not restack it.
- [ ] v1.4.0 refresh: single-player pause stops only FAMILIAR audio (other mods/vanilla keep playing) and freezes overlays/heartbeat until unpause.
- [ ] v1.4.0: spider climb clings to walls/overhangs, tops out cleanly, and the staggered limb/head animation reads as intended.
- [ ] v1.4.0: with another horror mod installed, the borrowed renderer appears at distance, fear-weight learning persists, `/familiar reset` clears it, and native/doppelgänger fallback works with no other horror mod.
- [ ] v1.5.0: secret advancements unlock silently (no toast/chat) on first survived hunt, doppelgänger sighting, and real SVC mimic; they do not unlock from stock-audio fallbacks.
- [ ] v1.5.0: Ashen Ward craft appears/render correctly, hums only for real Familiars inside 24 blocks, and burning it breaks a hunt, drops Dread by 25, and gives a calm window without consuming the item in Creative.
- [ ] v1.5.0: 68-block fog reads correctly with/without Iris, is always active at Dread 0/no entity, `/familiar ignore fog` restores vanilla distance, 22–38 block distant sightings vanish at 16 blocks or on crosshair lock, phantom blocks restore cleanly, reflection/bed/F3/voice-lure effects feel right.

---

## 7. Next step / approval gate

**Phases 1–3, v1.2.1.0, v1.4.0, and the v1.5.0 feature pack are complete and build green.** The current jar is `build/libs/familiar-1.5.0.jar`.

Manual in-game verification (fog/Iris, madness cues, SVC shout, doppelgänger, climb/breach, zero radar presence, variant 2/no-blackout, one-shot blindness, pause audio, cross-mod mimic renderer/fear weights, and all v1.5.0 features above) still needs a real client; it is listed in §6.

Awaiting the next direction. Candidate future work (local, asset-light): the deferred old-Phase-4 non-destructive events and refined idle/lunge animations.



## 6.1) Per-player feature ignore commands (this pass)
## 6.3) Fog distance adjustment (this pass)
- **Closer default atmospheric fog:** `FamiliarConfig.maxFogDistanceBlocks` default changed from 96.0 to **68.0** (~4.25 chunks). Legacy 10/20/96 values migrate to 68.0 on load; custom values still clamp `24.0–160.0`.
- **Fog shape:** `ClientEffects.fogStartBlocks()` now holds start at ~6.0–8.0 blocks; `fogDistanceBlocks()` defaults to 68.0 and tightens to ~36–48 blocks during active stalks/hunts or high dread (75+). `BackgroundRendererMixin` clamps start 6–8 and end 36–160 (and still returns early when fog is ignored).
- **Day 0–2 distant sightings kept readable:** `spawnDistantFogSighting(...)` distance adjusted to **22–38 blocks** (inside the 68-block mist).
- Docs updated (`README.md` / this log). Build verified after change.

## 6.2) Screenshot-feedback fixes (this pass)
- **Invisible Familiar (shadow only):** Audited `FamiliarEntity`/renderer. No `setInvisible(true)`/`isInvisible()` override existed (good), but normal sightings set a custom name (minimap/name leak risk) — normal stalk targets now keep name null/hidden (only doppelganger sets a name, still hidden). Renderer no longer copies `source.isInvisible()` onto cross-mimic entities (forces mimic `setInvisible(false)`). Texture verified opaque where expected (128x128, 11472 opaque pixels). Model bounds are in normal model space (y roughly -34.8..24 in model units, rendered with vanilla /16 scale) and renderer still applies the existing 180° Y transform for non-doppelgangers.
- **F3 glitch:** `DebugHudMixin` now corrupts both left and right debug text (right side `require=0` for safety) and explicitly mangles `XYZ`/`Block`/`Facing`/`Chunk` lines with static-symbol/fake-coordinate values while `hasF3Glitch()` is active (no sky-visible cave-only gate).
- **Ignore fog:** `BackgroundRendererMixin` now checks `ClientEffects.isFeatureIgnored(FamiliarFeatures.FOG)` (alias added in `ClientEffects`) and returns before applying any custom fog clamp, so vanilla fog/render distance is restored immediately when fog is ignored.
- **Audio overhaul:** Fuzz/buzz/static/breath cues made rare accents (~85% reduced). `staticBurst` and `breath` gated by a 120-240s cooldown (`canPlayFuzzBuzz`, 160s base) plus an extra random 85% drop; static burst no longer shakes/adds heavy buzz. Stalking/echo/unseen movement footsteps now sample the real `BlockSoundGroup.getStepSound()` from the block under the offset position (6–14 blocks away, behind/around walls/roofline) and play rhythmic 3–6 step bursts at natural ~0.35–0.55s spacing (`queueFootstepBurst`/`sampleStepSound`); `distantBaseSound` also uses sampled block step sound for its fallback.
- **Unseen chest/doorless container scare:** Added `chest_peek` gaslight event. Only triggers when no `FamiliarEntity` is in the player's forward sight cone and picks a real `ChestBlock`/`BarrelBlock` 6–16 blocks away outside the player's FOV; plays real vanilla open sound + `world.addSyncedBlockEvent(pos, block, 1, 1)` (lid opens), then schedules close 1.2–2.2s later (`PENDING_CHEST`) to send `addSyncedBlockEvent(pos, block, 1, 0)` and the real close sound — so a quick turn can catch the lid snapping shut with nobody there. Respects `FamiliarFeatures.GASLIGHT` and `/familiar ignore gaslight`. Wired to `/familiar test chest_peek` and command suggestions.
- **Manual in-game verification still required** (I cannot run the GUI client): confirm hollowhorn model is actually visible now (not only shadow), confirm F3 lines corrupt in the real debug HUD, confirm `/familiar ignore fog` restores vanilla distance immediately (with/without shaders), confirm footsteps match local block material and buzz is rare, confirm chest_peek opens/closes a real nearby chest/barrel out of sight.


- Added per-player, persisted feature-disable bitmask (`disabledMask`) to `FamiliarAttachments.DreadState` (saved in existing per-player NBT; default 0 = all enabled). `reset` preserves the player's feature choices.
- New `FamiliarFeatures` registry: one toggle per feature — `fog`, `jumpscares`, `static` (static/flash/glitch/blackout/wake), `shake`, `sounds` (local sounds/whispers), `phantom_blocks`, `reflection`, `bed_scare`, `f3_glitch`, `peripheral`, `fake_weather` (incl. fake calm), `sensory`, `tab_glitch`, `tooltip_glitch`, `hunt` (blocks hunt spawns + caps escalation stage), `gaslight`, `torch_sabotage`, `mimic_builds`, `footsteps`, `skinwalker_lure` (+ `all`).
- New commands: `/familiar features` (list), `/familiar ignore <feature>`, `/familiar unignore <feature>`, `/familiar toggle <feature>` (tab-suggested). Status line shows ignored set.
- Enforcement: server-side `FamiliarNetworking.sendEffect` drops blocked effect types per player; `syncSettings` sent on join/respawn and on change; client also honors `SETTINGS`/fog disable (fog distance forced out + fog overlay gated) so "ignore fog" is reliable. Bed-scare trigger and hunt spawn/footstep/gaslight/torch/lure entry points are gated server-side. `test`/debug commands still route through normal send (so they respect ignores) — intentional, since these are player comfort toggles.
- **Caveat:** soft per-player preference (suppresses delivery/triggers), not a full simulation removal; disabling `hunt` stops hunts but existing ambient dread pacing remains. Manual in-game verification still needed.

---

### 2026-12-18 (live-playtest fixes) — visibility, audio pacing, fog, HUD placement

Four reported playtest bugs fixed:

- **Invisible hollowhorn deer (shadow only):** root cause found in `tools/gen_model_from_bbmodel.py`: missing/zero Blockbench scale channels were sampled as `0.0`, collapsing bones to 1% scale in `FamiliarModel.applyClip`. Generator now defaults unanimated scale to `1.0`, refuses to emit non-positive scales, and regenerated `FamiliarModelData.java` + `hollowhorn_deer.anim` (all 8,862 keyframes positive; roots 1.0). `FamiliarModel.java` also forces opaque alpha, treats non-positive scale as unanimated 1.0 at runtime, and draws a visible fallback box if generated geometry is ever empty. `FamiliarRenderer.java` now forces `RenderLayer.getEntityCutoutNoCull(TEXTURE)` for the native deer and logs one-time part/cuboid/texture diagnostics.
- **Constant sound spam near the entity:** `FamiliarEntity` now has a per-entity 80–180 tick quiet-cue cooldown covering ambient chase, idle, breath, vanish/teleport foley, and the shared ambient sound hook (`getAmbientSound`/`playAmbientSound` are cooldown-aware). Footsteps require real horizontal travel (`>=0.65` block from the previous step, with a 10–18 tick step cooldown), and teleports reset the step baseline so they do not count as walking. `FamiliarDirector` adds a matching 80–180 tick shared quiet-cue gate that also detects a nearby entity's recent cue, applied to whispers, breath, static, fog drone, footstep bursts, screen-event ambience, and Day 0–5 low drones; all quiet-cue maps are cleared on join/disconnect/respawn/reset. Major scares/jumpscares/hunt stings are intentionally unaffected.
- **68-block fog not always active:** removed duplicate ignore checks in `BackgroundRendererMixin`; the terrain-fog clamp is now unconditional except `/familiar ignore fog`. `ClientEffects.fogDistanceBlocks()` returns the configured 68-block baseline at Dread 0 with no entity, still tightens to 36–48 during stalks/hunts/high dread, and returns 160 for non-mixin callers when fog is ignored. Removed redundant day-split doc drift (22–38 block distant sightings).
- **Subliminal/jumpscare text position:** bed-scare text is no longer sent to chat/action-bar via `player.sendMessage`; it is drawn only in the HUD at bottom-center `height - 38` (with a small backing plate), below the chat/action-bar zone. Removed the obsolete `bedScareMessageShown` flag.

Verification: source audit + `./gradlew.bat build --console=plain` after the changes (see §7). Manual client checks remain pending for visual/audio feel, especially model visibility and text placement.

