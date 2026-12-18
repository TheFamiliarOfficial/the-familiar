# FAMILIAR

**It knows your voice. It knows your face. It is already inside.**

A Minecraft horror mod for Fabric 1.20.1 that stalks a player over time. *The Familiar* is a single scripted presence: it watches from a distance, gaslights you with small world/sound anomalies, steals your voice (optionally, via Simple Voice Chat), and escalates from unease to full chase.

> Designed to feel tense out of the box. Timers, thresholds, and volumes are configurable.

## What it does

- **Day-based psychological escalation split (configurable).** **Days 0–2 (Unease / audio-first):** ambient horror sounds, delayed echo footsteps, behind-the-shoulder breathing, environmental gaslighting cues, and Simple Voice Chat whispers/shouts can play from the start (subject to normal event cooldowns and mic capture availability). Physical Familiar appearances stay at **distant fog sightings 22–38 blocks away** in the mist: it watches silently, then vanishes into smoke if you come within **16 blocks** or lock your crosshair directly onto it. No close manifestations, no Mimic Doppelgängers, no spider-climb/breach pursuits, and no active hunts. **Day 3+ (close encounters unlock):** close-range manifestations, doppelgängers, spider climbing, barrier breaching, and active hunts become possible. Admin/debug commands (`/familiar summon ...`, `/familiar test ...`, debug phase/tools) bypass the day gate for testing.
- **Stalker entity.** The Familiar uses the `hollowhorn_deer` Blockbench model (embedded 128x128 texture) with its own idle/walk/attack/scream/death animations, plus scripted behavior (watch, vanish, reposition, stalk, hunt, and a spider-like wall climb during hunts). It is meant to feel intentional, not like a normal mob.
- **Dense atmospheric fog (closer).** Visibility is clamped to `maxFogDistanceBlocks` (default **68.0**, ~4.25 chunks) whenever the world fog is active, even at Dread 0 with no entity nearby; `/familiar ignore fog` restores vanilla fog. Dense mist starts close (~6–8 blocks) and closes at ~68 blocks, keeping the horizon oppressive while leaving silhouettes readable. During active stalks/hunts or high Dread (75+), fog tightens toward ~36–48 blocks (never blind up close), and Iris/shader edge-tint reinforcement scales to match.
- **Pre-appearance madness (dread 0–39).** Before the body itself ever appears, the world misbehaves: footsteps behind walls, torches silently going out behind you in caves, empty furnaces/beds facing the wrong way, breathing when you open your inventory, peripheral silhouettes that vanish when your crosshair nears, and distorted fog whispers/shouts.
- **Peripheral hallucinations.** Rare edge-of-vision sightings can appear briefly and vanish into smoke when you look directly at them.
- **Mimic doppelgänger (dread 75+).** Occasionally it stands at the fog edge wearing an online teammate's skin and nametag (or your own in single-player). Get within a few blocks or stare at it for 1.5 s and it snaps violently back to the true crooked shape.
- **Sensory manipulation (client-side).** Subtle fog tightening, slight desaturation/darkening, and brief dead-silence moments before encounters (configurable).
- **Once-per-chase blindness.** Blindness/Darkness can fire at most once per chase and never lasts longer than 100 ticks (5 seconds); the token is cleared when a chase starts, ends, or the Familiar vanishes.
- **Variant 2 — Phantom Whisper & Behind-Shoulder Breath.** A distorted close-ear whisper, heavy breath, heartbeat and a small camera twitch. The Familiar vanishes; the screen never goes pitch-black for this variant.
- **Safe anti-cheese climbing/breach.** If horizontal movement is blocked or a hunt stalls for more than 15 ticks, the Familiar scans the blocks directly in front of its body at foot/eye level and stages a visible crack-and-break on safe materials only (wooden doors/trapdoors/gates, glass/panes, leaves, dirt, planks, cobblestone) with splintering/scraping audio. Chests, barrels, shulkers, furnaces, beds, redstone and anything with a block entity are never broken. Destructive breaching is gated by `worldModificationLevel`.
- **Environmental memory/lures.** It can remember a base/bed area, leave subtle dawn “calling cards,” and create lure sounds (including optional stolen-voice whispers) to pull players out of safety.
- **Optional voice mimicry (Simple Voice Chat).** If SVC is installed and the player has not opted out, the mod can capture a short rolling in-memory mic buffer and play distorted positional whisper/mimic clips. No audio is written to disk.
- **Zero Xaero radar presence.** No passive-mob decoy entities are spawned. Familiar ships a Xaero icon definition using the “nothing” rule plus a fully transparent fallback sprite, so the entity has no icon, dot, color blip, or radar marker. TAB/map context only feeds local fear learning; it never refreshes a disguise. Soft integration only (no Xaero mixins / no hard dependency).
- **Nyf's-spiders-style climbing.** During active hunts the Familiar can scramble up walls, crest ledges, and crawl across ceilings with wall-normal-aligned body orientation and rapid staggered limb animation.
- **Adaptive cross-mod horror mimicry (local only).** On startup the mod scans the local entity registry for other installed non-vanilla horror/stalker entities (safe try/catch, no hard deps). It can occasionally wear one of those appearances during stalks/ambushes, measures your fear reaction (camera jerk, sprint flee, shelter/doorway seal, damage panic, tab/map check) and stores per-player weights in the local learning profile so it favors what scares *you* most. TAB/map checks are fear signals only — they do not create radar decoys. `/familiar reset` clears the weights. If no other horror mod is present, it falls back to the native Familiar/doppelgänger forms.

## Previous playtest fixes (v1.4.0 refresh)

- **Closer fog:** default `maxFogDistanceBlocks = 68.0`; terrain fog starts around 6–8 blocks and ends around 68 blocks (tightens to ~36–48 during active stalks/hunts/high dread).
- **One-shot blindness:** Blindness/Darkness is limited to once per chase and 100 ticks (5 seconds) maximum.
- **No-blackout Variant 2:** phantom whisper + behind-shoulder breath + subtle twitch, with no opaque black screen.
- **Reliable breaching:** doors/barriers directly in front of the Familiar are detected as soon as horizontal motion is blocked or a path stalls for >15 ticks; crack stages, splinter/scrape audio, and `breakBlock(..., true)` are used on whitelisted blocks only.
- **Zero radar presence:** no passive-mob decoys, no `it_hunts`/name spoof, and a transparent Xaero icon definition make Familiar invisible to Minimap/World Map radar.
- **Pause-safe audio/timers:** pause stops only FAMILIAR sounds; effect timers do not advance while paused.


## v1.5.0 psychological feature pack (local/client-side where noted)

- **Phantom block hallucinations (client-side only).** Rarely projects fake lone torch / cobblestone doorway / lantern blocks 20–35 blocks away in mist. They dissolve into dark smoke with a low hum when approached within ~8 blocks. Never modifies real server world blocks.
- **Mirror stalker reflections.** At Dread >= 35, looking down into still water or through glass at night can briefly show a faint translucent Familiar reflection behind you; it vanishes when you turn around.
- **Sleep subversion.** Rare night bed clicks can trigger a 2.5 s locked bed-camera scare with muffled breathing/footsteps outside the room, then wake with *"You couldn't sleep. Something is outside."* (no night advance, no world change).
- **F3 debug corruption (client-only).** At Dread 70+ underground while F3 is open, the XYZ/position line can briefly corrupt into static/Familiar coordinates for ~1.5 s.
- **Skinwalker voice & sound lure.** When isolated/separated (or alone in a dark cave at Dread 50+), the mod can bait with directional mining/chest/footstep sounds and, when SVC + a captured sample exist, a distorted SVC whisper/shout from behind/above to lure you into an ambush (respects unlock/cooldowns).
- **Secret corrupted advancements (silent).** Three hidden vanilla advancements unlock without toasts or chat announcements: `ST!LL BR3ATH1NG` (survive your first close hunt), `FAC3_1S_Y0URS` (witness a Mimic Doppelgänger), and `V01C3_L0CK` (trigger a Simple Voice Chat mimic). They are cosmetic records only and never reveal themselves when earned.
- **Ashen Ward / Tarnished Mirror (survival counterplay).** A craftable, single-use ward made from **1 Copper Ingot + 1 Amethyst Shard + 1 Charcoal** (shapeless). While held, it softly hums and vibrates when a real Familiar is within **24 blocks**, giving a fair diegetic warning against invisible radar threats. Right-click to burn it: nearby Familiar presence (including an active hunt) is banished in smoke and soul-fire, Dread drops by **25**, and the director grants a short calm window. No item is consumed in Creative mode.

## Dread / phases

Dread is a per-player persistent value (`0-100`) saved with player state.

| Stage | Dread | General feel |
| --- | ---: | --- |
| 0 | < 20 | Subtle unease |
| 1 | 20-39 | Noticed |
| 2 | 40-59 | Active stalking pressure |
| 3 | 60-79 | Dangerous / unstable |
| 4 | 80+ | Full escalation |

Day/phase gates and pacing are configurable in `config/familiar.json` (spawn delays, close-sighting/watch/active/aggression day thresholds, volumes, toggles). Default: `closeSightingUnlockDay = 3` (Days 0–2 are distant-fog/audio only; close encounters unlock on Day 3+). Admin/debug commands bypass the day gate.

## Commands

Player commands:

| Command | Description |
| --- | --- |
| `/familiar status` | Shows stage, dread, encounters, day, voice state, and nearby Familiar count. |
| `/familiar voice on` | Re-enables voice mimicry capture/use for you (if SVC is installed). |
| `/familiar voice off` | Opts out of voice capture/mimicry for you. |
| `/familiar features` | Lists per-feature toggles and their current state. |
| `/familiar ignore <feature>` | Disables a feature for you (saved per player). |
| `/familiar unignore <feature>` | Re-enables a feature for you. |
| `/familiar toggle <feature>` | Toggles a feature on/off. |

Admin commands (permission level 2):

| Command | Description |
| --- | --- |
| `/familiar summon [watch|stalk|hunt]` | Spawns a Familiar (default: `hunt`, immediate chase). |
| `/familiar banish` | Removes nearby Familiar entities for you. |
| `/familiar reset` | Clears dread/encounters/state, learning weights, and active Familiar entities. |
| `/familiar dread add <amount>` | Adds dread. |
| `/familiar dread set <amount>` | Sets dread. |
| `/familiar test <chest_peek|event>` | Triggers a specific event (`lure`, `calling_card`, `voice_shout`, `doppelganger`, `breach`, `spider_climb`, `cross_mimic`, `phantom_block`, `reflection`, `bed_scare`, `f3_glitch`, etc.). |
| `/familiar test_sound <key|all>` | Plays a registered sound key (or sample set) for audio debugging. |
| `/familiar test jumpscare [0-3]` | Triggers a proximity-jumpscare variant (0=fog strike, 1=lunge+camera snap, 2=phantom whisper/behind-shoulder breath, 3=glitch strobe/fake hit). Omit the number for a random variant; forced tests still spawn the entity in attack phase. |
| `/familiar debug test_sound <key|all>` | Same as `test_sound` (debug alias). |
| `/familiar debug test_mimic` | Tests SVC mimic playback (or safe fallback when unavailable). |
| `/familiar debug test_radar` | Reports the zero-radar identity; verifies that no decoy entities are spawned. |
| `/familiar debug set_phase <watch|stalk|aggro>` | Forces phase/state for fast playtesting. |
| `/familiar debug test_all` | Runs a full sweep: sounds, mimic/SVC fallback, zero-radar identity, phase transitions, sensory effects, spider climb, safe breach, cross-mod mimic, and all event features. |

## Configuration

On first run, the mod creates `config/familiar.json`.

Common options include:
- `worldModificationLevel` (`FULL`, `COSMETIC_ONLY`, `NONE`)
- `eventCooldownMultiplier`
- `enableVoiceMimicry`, `enableSensoryManipulation`
- `minSpawnDelaySeconds`, `maxSpawnDelaySeconds`
- `closeSightingUnlockDay` (default `3`), `watchUnlockDay`, `activeStalkDay`, `aggroDay`
- `ambientVolume`, `scareVolume`, `whisperVolume`
- `maxFogDistanceBlocks` (default `68.0`, ~4.25 chunks; legacy 10/20/96 values migrate to 68.0, custom values clamped `24.0–160.0`) — fog horizon target; dense mist starts close (~6–8 blocks) and tightens toward ~36–48 during high dread/hunts/stalks; edge-tint scales for shader users.
- `enableAntiCheese`, `enableLures`, `enableBaseMemory`

## Requirements

- Minecraft **1.20.1**
- Fabric Loader **0.16.5+**
- Java **17**
- Fabric API

Optional (soft dependencies):
- [Simple Voice Chat](https://modrinth.com/mod/simple-voice-chat) for voice capture/mimicry
- [Xaero's Minimap](https://modrinth.com/mod/xaerominimap) / [Xaero's World Map](https://modrinth.com/mod/xaeroworldmap) — the bundled transparent icon definition simply guarantees Familiar stays off their radar

The mod is designed to run without SVC/Xaero installed.

## Installation

1. Install Fabric Loader (1.20.1), Fabric API, and Java 17.
2. Drop the `familiar` jar into your `mods` folder.
3. (Optional) Install Simple Voice Chat for voice mimicry.
4. (Optional) Install Xaero's Minimap/World Map to verify that Familiar produces no radar marker.
5. Launch the game.

## Privacy / safety notes

- Voice capture is opt-in/controllable per player via `/familiar voice off`.

Feature toggles (per player, local-only, saved): `fog`, `jumpscares`, `static`, `shake`, `sounds`, `phantom_blocks`, `reflection`, `bed_scare`, `f3_glitch`, `peripheral`, `fake_weather`, `sensory`, `tab_glitch`, `tooltip_glitch`, `hunt`, `gaslight`, `torch_sabotage`, `mimic_builds`, `footsteps`, `skinwalker_lure` (or `all`). Use `/familiar ignore <feature>` / `/familiar unignore <feature>` / `/familiar toggle <feature>`.
- When enabled, captured voice audio is kept in a short rolling **RAM-only** buffer (hard-capped) for mimicry effects.
- No voice audio is written to disk by the mod.
- Voice buffer/state is cleared on disconnect/opt-out.
- Client-side horror overlays/timers are reset on world disconnect/join. Only FAMILIAR-owned sounds are stopped on pause/disconnect, so other mods and vanilla audio keep playing.
- Cross-mod mimicry only reads locally installed entity registries and stores fear weights in the same local per-player memory; nothing is uploaded. `/familiar reset` clears those weights.
- Secret corrupted advancements are granted from local events only (no toasts/chat, nothing transmitted). The Ashen Ward reads only existing in-world Familiar state and dread, and its effects never modify blocks; it is a purely local counterplay item.

## Notes

- Heartbeat and proximity jumpscares are proximity/sight gated (they require a real nearby/recently seen Familiar context), and unprompted ambient/paranoia cues are cooldown-spaced to avoid spam.

## Build

Built with Gradle + Fabric Loom (Yarn mappings, Minecraft 1.20.1 / Java 17).

```powershell
.\gradlew.bat build
```

For a clean rebuild:

```powershell
.\gradlew.bat clean build
```

Output jar: `build/libs/familiar-1.5.0.jar`

## Notes

- FAMILIAR is a horror mod; effects can include sudden audio/visual scares.
- Xaero integration is intentionally conservative/soft (resource-based zero-icon definition), not a hard mod API hook. No decoys, name spoofs, or radar markers.
- Variant 2 never uses the full-screen blackout effect. Its visual is only faint edge darkening and hazy banding.
- Pausing a single-player world stops active FAMILIAR audio and freezes its effect timers, then resumes cleanly when unpaused.
