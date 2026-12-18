# FAMILIAR – Features (v1.2.0)

All features are server/client-safe, use cooldowns, and respect `config/familiar.json`.

## Config (`config/familiar.json`)
- `worldModificationLevel`: `FULL` | `COSMETIC_ONLY` | `NONE` (default `FULL`)
- `enableLogArgEntries`: `true/false` (default `true`) - writes `[TheFamiliar]` warnings to latest.log
- `eventCooldownMultiplier`: `1.0` default, range `0.25..5.0`

## Commands
- `/familiar status` - show dread/stage/encounters/voice/nearby.
- `/familiar voice on|off` - opt out/in of voice capture mimicry.
- Admin: `/familiar dread add|set <amount>`, `/familiar summon`, `/familiar banish`, `/familiar reset`
- Admin: `/familiar test all` - list testable events; `/familiar test <event>` - trigger event immediately.

## Feature List

| # | Feature | Dread/Stage | What it does | Test key |
|---|---|---:|---|---|
| 1 | Creeping Fog | 1+ | Gradually pulls fog closer by dread; pulse events intensify it client-side. | `fog` |
| 2 | Peripheral Freeze & Vanish | 2+ | When seen at screen edge, Familiar freezes briefly, plays thump/shake, vanishes into smoke. | `peripheral` |
| 3 | Wrong Reflection/Shadow Movement | 2+ | Brief night/mine silhouette appears behind/side and vanishes after ~1s. | `shadow` |
| 4 | Fake Daylight/Weather Desync | 2+ | Client-side rain/twilight-like overlay/glitch for ~10s (no real weather change). | `fake_weather` |
| 5 | False Map/Hotbar Tooltip Glitch | 1+ | Client tooltip mixin scrambles non-valuable item tooltip text while glitch active; no server NBT changed. | `tooltip_glitch` |
| 6 | Delayed Echo Footsteps | 1+ | Plays footsteps behind player ~0.4s after movement/trigger. | `delayed_echo` |
| 7 | Fake Base Sounds Behind Walls | 1+ | Muffled door/knock/step/bone sounds played behind nearby walls. | `fake_base` |
| 8 | Inventory/Crafting Ambience | 1+ | Subtle breath/cave ambience when opening inventory/crafting/container screens. | `inventory_ambience` |
| 9 | Audio Bleed-Through | 2+ | Plays muffled ~1s snippet from player's older voice buffer under floor (Voice Chat required). | `bleed_through` |
| 10 | Torch/Light Sabotage | 2+ | Breaks/repositions nearby torch safely as item drop; cosmetic whitelist. | `torch_sabotage` |
| 11 | Subtle Gaslighting Edits | 2+ | Rotates chest/furnace or swaps cosmetic plank/log block; never valuable/complex redstone. | `gaslight` |
| 12 | Mimic Architecture / Shadow Builder | 2+ | Places 3–5 simple blocks in clear air on solid ground; never overwrites builds/chests/beds/redstone. | `mimic_architecture` |
| 13 | Fake Multiplayer Signs/Leftover Evidence | 2+ | Leaves redstone torch, stripped log, dirt pillar, or fake `<Player> ...` chat trace. | `evidence` |
| 14 | Fake Calm Reset | 3+ | Drops dread/HUD feel to calm briefly, can play front decoy then behind breath before ambush. | `fake_calm` |
| 15 | Uncanny Movement Mimicry | 2+ | Replays recent player sneak/sprint/yaw samples on distant stalker. | `uncanny_mimicry` |
| 16 | Pause Menu/Tab-List Subversion | 3+ / 60+ dread | Screen-close event can advance stalker silently; tab glitch injects duplicate entry client-side. | `tab_glitch` |
| 17 | Prolonged Silent Stalk | 3+ | 3–5 minute silent watch period with no random events. | `silent_stalk` |
| 18 | Adaptive Smart Stalker Learning | 2+ | Tracks 1x2 hole hiding and pillar use; counters with overhead sounds or base watcher. | `adaptive_hole` |
| 19 | Safe-Room Audio Pressure | 2+ | Enclosed underground safe rooms get breath/shake/static pressure over time. | `safe_room` |
| 20 | Animal/Villager Panic | 2+ | Nearby passive/tame mobs look at hidden stalker; tame wolves may growl. | `animal_panic` |
| 21 | Whisper Echo Chain (MP) | 3+ | Plays muffled old voice snippet from Player A near Player C (Voice Chat required). | `whisper_echo` |
| 22 | Dread Contagion (MP) | 80+ dread | High-dread player bleeds subtle static/heartbeat to nearby lower-dread players. | `dread_contagion` |
| 23 | In-World Vanilla Lore | 3+ | Rarely places Oak Sign or Written Book in chest with corrupted coords/timestamps. | `lore` |
| 24 | Ruined Portal/Ancient City Found Media | worldgen loot | Loot table modifier gives ~6% chance to add cryptic book to ruined portal/ancient city chests. | n/a (loot) |
| 25 | Corrupted latest.log ARG Entries | severe events | Writes `[WARN] [TheFamiliar] ...` lines on jumpscare/blackout/manual test when enabled. | `log_arg` |

## Pacing, Sightings & Hunting (1.2.0)
- **Slow burn / day gate:** ordinary sightings and apparitions stay hidden until roughly in-game day 3, then ramp with dread. `/familiar test` events still work immediately.
- **Forest ambience:** players in forest, taiga, jungle, grove, or woods biomes hear distant vanilla bird/leaf/bat/chicken ambience, with a faint uncanny undercurrent.
- **Eye contact:** during sightings the Familiar continuously turns its body, head, and pitch toward the watched player instead of standing blankly.
- **Day-3 disappearance:** the first sighting vanishes about 0.5s before the player's crosshair can reach its hitbox, using the player's current turn rate.
- **Later sightings:** after the first sighting, sightings last at most about 1 second once noticed.
- **30-second hunt:** hunts are capped at 30 seconds. A countdown (`IT IS COMING  Ns`) appears just above the XP bar, and the Familiar vanishes when the deadline expires.
- **Reduced damage:** hunt hits deal 4.0 damage instead of 7.0, with lower dread gain per hit.
- **More proximity scares:** entering the player's immediate proximity can trigger a guaranteed jumpscare, then frequent varied scares (jumpscare, face, static, blackout, flash, glitch, shake, sting).
- **Crosshair contact scare:** when the player's crosshair actually intersects the Familiar's hitbox, it occasionally answers with a jumpscare and sting before vanishing.

## Notes
- Voice features require Simple Voice Chat installed and enabled; mod remains functional without it.
- World edits are guarded by block-safety checks and config level.
- Some features are intentionally subtle/rare and may need `/familiar test <event>` for verification.
