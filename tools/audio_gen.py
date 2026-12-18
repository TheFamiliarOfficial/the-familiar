"""
FAMILIAR - procedural horror audio generator.

Generates every .ogg shipped by the mod. Run from the project root:
    python tools/audio_gen.py

Requires numpy, scipy, soundfile. TTS source WAVs are produced by
tools/gen_tts.ps1 (Windows SAPI) and then destroyed here.
"""
from __future__ import annotations

import math
import os
import random
import subprocess
import wave
from pathlib import Path

import numpy as np
import soundfile as sf
from scipy import signal

SR = 44100
ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "src" / "main" / "resources" / "assets" / "familiar" / "sounds"
TTS = Path(__file__).resolve().parent / "tts"
OUT.mkdir(parents=True, exist_ok=True)
TTS.mkdir(parents=True, exist_ok=True)
random.seed(13)
np.random.seed(13)


# ---------------------------------------------------------------------------
# helpers
# ---------------------------------------------------------------------------
def t(dur: float) -> np.ndarray:
    return np.arange(int(SR * dur), dtype=np.float64) / SR


def silence(dur: float) -> np.ndarray:
    return np.zeros(int(SR * dur), dtype=np.float64)


def normalize(x: np.ndarray, peak: float = 0.9) -> np.ndarray:
    m = float(np.max(np.abs(x))) if len(x) else 0.0
    if m < 1e-9:
        return x
    return x * (peak / m)


def fade(x: np.ndarray, fin: float = 0.02, fout: float = 0.05) -> np.ndarray:
    x = x.copy()
    ni, no = int(SR * fin), int(SR * fout)
    if ni:
        x[:ni] *= np.linspace(0, 1, ni)
    if no:
        x[-no:] *= np.linspace(1, 0, no)
    return x


def lowpass(x: np.ndarray, fc: float, order: int = 4) -> np.ndarray:
    sos = signal.butter(order, min(fc, SR * 0.49) / (SR / 2), "low", output="sos")
    return signal.sosfilt(sos, x)


def highpass(x: np.ndarray, fc: float, order: int = 4) -> np.ndarray:
    sos = signal.butter(order, max(fc, 1.0) / (SR / 2), "high", output="sos")
    return signal.sosfilt(sos, x)


def bandpass(x: np.ndarray, lo: float, hi: float, order: int = 4) -> np.ndarray:
    sos = signal.butter(order, [max(lo, 1) / (SR / 2), min(hi, SR * 0.49) / (SR / 2)], "band", output="sos")
    return signal.sosfilt(sos, x)


def noise(dur: float, kind: str = "white") -> np.ndarray:
    n = int(SR * dur)
    if kind == "white":
        return np.random.randn(n)
    if kind == "pink":
        # Paul Kellet's pink noise approximation
        b = [0.049922035, -0.095993537, 0.050612699, -0.004408786]
        a = [1.0, -2.494956002, 2.017265875, -0.522189400]
        return signal.lfilter(b, a, np.random.randn(n))
    if kind == "brown":
        return np.cumsum(np.random.randn(n)) * 0.02
    raise ValueError(kind)


def reverb(x: np.ndarray, decay: float = 1.4, mix: float = 0.35, predelay: float = 0.02) -> np.ndarray:
    """Convolve with a synthetic, dark, slightly metallic impulse response."""
    n = int(SR * (predelay + decay))
    ir = noise(predelay + decay, "pink") * np.exp(-np.arange(n) / (SR * decay * 0.55))
    ir[: int(SR * predelay)] = 0
    ir = lowpass(ir, 5200)
    # a few early reflections
    for delay_ms, gain in [(31, 0.55), (67, 0.35), (113, 0.28), (191, 0.18)]:
        idx = int(SR * (predelay + delay_ms / 1000.0))
        if idx < n:
            ir[idx] += gain
    ir = ir / (np.max(np.abs(ir)) + 1e-9)
    wet = signal.fftconvolve(x, ir)[: len(x)]
    return x * (1 - mix) + wet * mix * 2.2


def loopify(x: np.ndarray, fade_sec: float = 1.5) -> np.ndarray:
    """Crossfade the tail into the head so the result loops cleanly."""
    n = int(SR * fade_sec)
    if len(x) <= n * 2:
        return x
    head = x[:n].copy()
    tail = x[-n:].copy()
    w = np.linspace(0, 1, n) ** 0.5
    x = x[:-n]
    x[:n] = head * (1 - w) + tail * w
    return x


def soft_clip(x: np.ndarray, drive: float = 2.0) -> np.ndarray:
    return np.tanh(x * drive) / np.tanh(drive)


def write(name: str, x: np.ndarray, peak: float = 0.85, quality: float = 0.5) -> None:
    x = np.asarray(x, dtype=np.float64)
    x = np.nan_to_num(x)
    x = normalize(x, peak)
    path = OUT / f"{name}.ogg"
    path.parent.mkdir(parents=True, exist_ok=True)
    # libsndfile's Vorbis encoder overflows the stack on this machine for long
    # buffers, so feed it one second at a time through a SoundFile handle.
    pcm = np.int16(x * 32767)
    tmp = path.with_suffix(".ogg.tmp")
    with sf.SoundFile(tmp, mode="w", samplerate=SR, channels=1, format="OGG", subtype="VORBIS") as out:
        for i in range(0, len(pcm), SR):
            out.write(pcm[i:i + SR])
    os.replace(tmp, path)
    print(f"  {name:32s} {len(x)/SR:6.2f}s  {path.stat().st_size/1024:8.1f} KiB")


# ---------------------------------------------------------------------------
# TTS
# ---------------------------------------------------------------------------
def read_wav(path: Path) -> np.ndarray:
    with wave.open(str(path), "rb") as w:
        ch, sw, sr, n = w.getnchannels(), w.getsampwidth(), w.getframerate(), w.getnframes()
        data = w.readframes(n)
    if sw != 2:
        raise ValueError(f"{path}: expected 16-bit")
    x = np.frombuffer(data, dtype=np.int16).astype(np.float64) / 32768.0
    if ch > 1:
        x = x.reshape(-1, ch).mean(axis=1)
    if sr != SR:
        x = signal.resample_poly(x, SR, sr)
    return x


def ensure_tts() -> bool:
    if any(TTS.glob("*.wav")):
        return True
    script = Path(__file__).resolve().parent / "gen_tts.ps1"
    if os.name != "nt" or not script.exists():
        return False
    try:
        subprocess.run(
            ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(script), "-OutDir", str(TTS)],
            check=True,
            stdout=subprocess.DEVNULL,
        )
        return True
    except Exception as exc:  # noqa: BLE001
        print(f" ! TTS unavailable: {exc}")
        return False


def whisperize(x: np.ndarray, pitch: float = 0.78, wet: float = 0.6, reverse_layer: float = 0.0) -> np.ndarray:
    """
    Turn clean TTS into a close, wet, unvoiced whisper.

    The trick: resample downward (pitch and time), gate into short grains,
    then rebuild the articulation with noise instead of the voiced harmonics.
    """
    # pitch + time down. This gives the uncanny "too slow" delivery.
    x = signal.resample_poly(x, 1000, int(1000 / pitch))
    x = fade(x, 0.01, 0.05)

    # remove silence / compress dynamics
    env = np.abs(signal.hilbert(x))
    env = lowpass(env, 40)
    gate = env > (np.percentile(env, 55) * 0.6)
    x = x * (0.25 + 0.75 * gate)

    # whisper body: band-limited noise shaped by the original envelope
    grain_n = np.random.randn(len(x))
    grain_n = bandpass(grain_n, 900, 7800)
    env_slow = lowpass(np.abs(x), 90)
    env_slow = env_slow / (np.max(env_slow) + 1e-9)
    whisper_noise = grain_n * (0.15 + 1.6 * env_slow)

    # keep some voiced content but make it thin and breathy
    voiced = bandpass(x, 250, 5200) * 0.55
    mixed = voiced + whisper_noise * 0.55

    # slow tremolo, like air passing over a mouth
    trem = 1.0 + 0.18 * np.sin(2 * np.pi * 0.7 * (np.arange(len(mixed)) / SR) + 1.2)
    mixed *= trem

    # crushed high end / room
    mixed = reverb(mixed, decay=1.2, mix=wet)
    mixed = highpass(mixed, 180)
    if reverse_layer > 0:
        rev = mixed[::-1].copy()
        rev = reverb(rev, decay=2.0, mix=0.75)
        mixed = mixed + rev * reverse_layer
    return fade(mixed, 0.03, 0.12)


def tts_sources() -> dict[str, np.ndarray]:
    src = {}
    if not ensure_tts():
        return src
    for p in sorted(TTS.glob("*.wav")):
        try:
            src[p.stem] = read_wav(p)
        except Exception as exc:  # noqa: BLE001
            print(f" ! could not read {p}: {exc}")
    return src


# ---------------------------------------------------------------------------
# ambient beds
# ---------------------------------------------------------------------------
def make_dread_low() -> None:
    dur = 42.0
    tt = t(dur)
    x = np.zeros_like(tt)
    # detuned sub cluster, slow beating
    for f, a, ph in [(36.7, 0.35, 0.0), (55.0, 0.28, 1.1), (55.7, 0.22, 2.7), (82.4, 0.10, 0.4)]:
        x += a * np.sin(2 * np.pi * f * tt + ph + 0.07 * np.sin(2 * np.pi * 0.03 * tt))
    # breathy air, filtered
    air = bandpass(noise(dur, "pink"), 180, 1600) * 0.10
    air *= 0.55 + 0.45 * np.sin(2 * np.pi * 0.045 * tt + 0.3)
    x += air
    # distant metallic scrape every ~13 s
    for start in (6.5, 19.0, 31.5):
        d = 4.0
        seg = bandpass(noise(d, "white"), 1200, 3400)
        seg *= np.exp(-np.linspace(0, 6, len(seg))) * 0.05
        s = int(start * SR)
        x[s : s + len(seg)] += seg[: max(0, len(x) - s)]
    # sub pulse (heartbeat without the heart)
    for start in (2.0, 14.0, 26.0, 38.0):
        d = 1.4
        seg = np.sin(2 * np.pi * (45 - 12 * t(d)) * t(d)) * np.exp(-t(d) * 5.0)
        s = int(start * SR)
        x[s : s + len(seg)] += seg * 0.28
    x = lowpass(x, 6000)
    x = reverb(x, decay=3.5, mix=0.22)
    write("ambient/dread_low", loopify(x, 2.0), peak=0.55)


def make_dread_high() -> None:
    dur = 34.0
    tt = t(dur)
    x = np.zeros_like(tt)
    # a minor-second cluster, barely there
    for f, a in [(110.0, 0.08), (116.5, 0.06), (220.0, 0.035), (233.1, 0.028), (466.2, 0.012)]:
        x += a * np.sin(2 * np.pi * f * tt + 0.4 * np.sin(2 * np.pi * 0.02 * tt))
    # reversed swells
    for _ in range(9):
        d = random.uniform(2.0, 5.0)
        seg = bandpass(noise(d, "pink"), 300, 3000)
        seg *= np.linspace(0, 1, len(seg)) ** 2.5
        s = random.randint(0, max(0, len(x) - len(seg)))
        x[s : s + len(seg)] += seg * 0.12
    x = reverb(x, decay=4.0, mix=0.55)
    write("ambient/dread_high", loopify(x, 2.5), peak=0.55)


def make_chase() -> None:
    dur = 18.0
    tt = t(dur)
    pulse = (np.sin(2 * np.pi * 2.1 * tt) > 0.6).astype(float)
    pulse = lowpass(pulse, 20) * 0.5
    bass = np.sin(2 * np.pi * (41 + 4 * np.sin(2 * np.pi * 0.11 * tt)) * tt) * (0.3 + pulse)
    screech = bandpass(noise(dur, "white"), 1800, 7000) * 0.06
    screech *= 0.5 + 0.5 * np.sin(2 * np.pi * 0.7 * tt)
    cluster = sum(np.sin(2 * np.pi * f * tt + i) * 0.035 for i, f in enumerate([311.1, 329.6, 466.2]))
    x = bass + screech + cluster
    x = reverb(x, decay=1.2, mix=0.18)
    x = soft_clip(x, 1.4)
    write("ambient/chase", loopify(x, 1.0), peak=0.75)


# ---------------------------------------------------------------------------
# heartbeat / breath / body
# ---------------------------------------------------------------------------
def heartbeat(dur: float = 1.15, bpm: float = 56.0, hard: bool = False) -> np.ndarray:
    n = int(SR * dur)
    x = np.zeros(n)

    def thump(at: float, amp: float):
        d = 0.30 if hard else 0.24
        s = int(at * SR)
        seg = np.sin(2 * np.pi * (58 - 24 * t(d)) * t(d)) * np.exp(-t(d) * (10 if not hard else 7))
        seg += lowpass(np.random.randn(len(seg)), 90) * np.exp(-t(d) * 22) * 0.25
        end = min(n, s + len(seg))
        x[s:end] += seg[: end - s] * amp

    thump(0.02, 1.0)
    thump(0.30, 0.62)
    x = lowpass(x, 220)
    return x


def make_heartbeat(name: str, bpm: float = 56.0, hard: bool = False, peak: float = 0.8) -> None:
    beat = heartbeat(60.0 / bpm, bpm, hard)
    reps = 3
    x = np.concatenate([beat] * reps)
    write(name, loopify(x, 0.05), peak=peak)


def make_breath() -> None:
    dur = 6.5
    tt = t(dur)
    x = np.zeros_like(tt)
    # inhale
    inh = bandpass(noise(2.6, "pink"), 500, 4800)
    inh *= np.sin(np.linspace(0, np.pi, len(inh))) ** 1.6
    x[: len(inh)] += inh * 0.32
    # exhale
    exh = bandpass(noise(3.4, "pink"), 240, 2500)
    exh *= np.sin(np.linspace(0, np.pi, len(exh))) ** 1.2
    x[int(2.9 * SR) : int(2.9 * SR) + len(exh)] += exh * 0.24
    x = reverb(x, decay=1.0, mix=0.25)
    write("body/breath", x, peak=0.5)


def make_breath_close() -> None:
    dur = 4.2
    tt = t(dur)
    x = zeros = np.zeros_like(tt)
    inh = bandpass(noise(1.8, "pink"), 350, 6000)
    inh *= np.linspace(0, 1, len(inh)) ** 2
    x[: len(inh)] += inh * 0.5
    exh = bandpass(noise(2.2, "pink"), 180, 3500)
    exh *= np.exp(-np.linspace(0, 3, len(exh)))
    x[-len(exh) :] += exh * 0.45
    x = highpass(x, 100)
    write("body/breath_close", x, peak=0.55)


def make_wake() -> None:
    dur = 3.0
    x = silence(dur)
    gasp = bandpass(noise(0.7, "pink"), 600, 7200) * np.sin(np.linspace(0, np.pi, int(0.7 * SR))) ** 0.8
    x[int(0.15 * SR) : int(0.15 * SR) + len(gasp)] += gasp * 0.7
    sub = np.sin(2 * np.pi * (70 - 20 * t(2.0)) * t(2.0)) * np.exp(-t(2.0) * 1.5)
    x[int(0.6 * SR) : int(0.6 * SR) + len(sub)] += sub * 0.35
    x = reverb(x, decay=1.6, mix=0.35)
    write("body/wake", x, peak=0.75)


# ---------------------------------------------------------------------------
# foley
# ---------------------------------------------------------------------------
def make_knock() -> None:
    dur = 2.2
    x = silence(dur)
    for i, at in enumerate((0.05, 0.55, 1.05)):
        d = 0.35
        s = int(at * SR)
        body = np.sin(2 * np.pi * 92 * t(d)) * np.exp(-t(d) * 19)
        click = bandpass(noise(d, "white"), 700, 2600) * np.exp(-t(d) * 55)
        x[s : s + len(body)] += (body * 0.8 + click * 0.35) * (1.0 - i * 0.14)
    x = reverb(x, decay=1.3, mix=0.3)
    write("foley/knock", x, peak=0.8)


def make_bone_crack() -> None:
    dur = 1.8
    x = silence(dur)
    for _ in range(16):
        at = random.uniform(0.0, 1.4)
        d = random.uniform(0.02, 0.12)
        s = int(at * SR)
        seg = bandpass(noise(d, "white"), 800, 9000) * np.exp(-t(d) * 70)
        x[s : s + len(seg)] += seg * random.uniform(0.1, 0.7)
    low = np.sin(2 * np.pi * 55 * t(1.2)) * np.exp(-t(1.2) * 3) * 0.2
    x[int(0.3 * SR) : int(0.3 * SR) + len(low)] += low
    write("foley/bone_crack", reverb(x, 0.8, 0.25), peak=0.7)


def make_wet_step() -> None:
    d = 0.55
    x = bandpass(noise(d, "pink"), 150, 1800) * np.exp(-t(d) * 12)
    squelch = np.sin(2 * np.pi * (140 - 90 * t(d)) * t(d)) * np.exp(-t(d) * 8) * 0.4
    write("foley/wet_step", x + squelch, peak=0.6)


def make_door_creak() -> None:
    dur = 3.6
    tt = t(dur)
    # slow FM squeal
    f = 380 + 140 * np.sin(2 * np.pi * 0.35 * tt) + 60 * np.sin(2 * np.pi * 1.7 * tt)
    x = np.sin(2 * np.pi * np.cumsum(f) / SR) * 0.08
    x *= 0.5 + 0.5 * np.sin(2 * np.pi * 0.22 * tt + 0.3)
    x += bandpass(noise(dur, "pink"), 500, 2500) * 0.04
    x = reverb(x, 1.8, 0.4)
    write("foley/door_creak", x, peak=0.5)


def make_static_burst() -> None:
    dur = 1.4
    tt = t(dur)
    x = bandpass(noise(dur, "white"), 700, 12000)
    crackle = (np.random.rand(len(x)) > 0.9985) * np.random.randn(len(x)) * 4.0
    x = x * (0.25 + 0.75 * (np.sin(2 * np.pi * 23 * tt) > -0.4)) + crackle
    x *= np.exp(-np.linspace(0, 1.4, len(x)))
    write("foley/static_burst", soft_clip(x, 1.2), peak=0.75)


def make_glitch() -> None:
    dur = 0.9
    x = np.zeros(int(SR * dur))
    seg = bandpass(noise(dur, "white"), 400, 9000)
    # bitcrush
    steps = 6
    seg = np.round(seg * steps) / steps
    # stutter gates
    gate = (np.arange(len(seg)) // int(SR * 0.04)) % 3 != 0
    x += seg * gate * 0.5
    for f in (880, 1240, 2100):
        beep = np.sign(np.sin(2 * np.pi * f * t(0.05))) * 0.08
        s = random.randint(0, len(x) - len(beep))
        x[s : s + len(beep)] += beep
    write("foley/glitch", x, peak=0.7)


def make_radio() -> None:
    dur = 9.0
    tt = t(dur)
    bed = bandpass(noise(dur, "white"), 500, 4200) * 0.06
    bed *= 0.4 + 0.6 * (np.sin(2 * np.pi * 0.24 * tt) > -0.2)
    # speech formants under the noise
    whisper = np.zeros_like(tt)
    for _ in range(28):
        at = random.uniform(0.0, dur - 0.4)
        d = random.uniform(0.1, 0.35)
        s = int(at * SR)
        seg = bandpass(noise(d, "white"), random.uniform(500, 900), random.uniform(1500, 3000))
        seg *= np.sin(np.linspace(0, np.pi, len(seg)))
        whisper[s : s + len(seg)] += seg * 0.12
    x = bed + whisper
    x = reverb(x, 1.0, 0.2)
    write("ambient/radio", loopify(x, 1.0), peak=0.5)


# ---------------------------------------------------------------------------
# voices / stings
# ---------------------------------------------------------------------------
def make_scream() -> None:
    dur = 2.6
    tt = t(dur)
    # pitch rising and breaking apart
    f0 = 180 + 520 * (tt / dur) ** 1.5 + 35 * np.sin(2 * np.pi * 9 * tt)
    ph = 2 * np.pi * np.cumsum(f0) / SR
    voice = np.sin(ph) * 0.25 + np.sin(ph * 2.01) * 0.18 + np.sin(ph * 3.02) * 0.10
    voice *= np.sin(np.linspace(0, np.pi, len(tt))) ** 0.7
    voice = soft_clip(voice * 2.4, 2.0)
    shriek = bandpass(noise(dur, "white"), 1800, 9000) * 0.22
    shriek *= np.exp(-np.linspace(0, 2.5, len(tt)))
    x = reverb(voice + shriek, 1.8, 0.35)
    write("sting/scream", x, peak=0.95)


def make_sting() -> None:
    dur = 3.0
    tt = t(dur)
    x = np.zeros_like(tt)
    for f, a in [(1046.5, 0.18), (1108.7, 0.16), (1480.0, 0.12), (1568.0, 0.10), (2093.0, 0.07)]:
        x += a * np.sign(np.sin(2 * np.pi * f * tt))
    # slow-bend into a cluster
    x *= np.exp(-tt * 1.3)
    x += np.sin(2 * np.pi * 42 * tt) * np.exp(-tt * 2.5) * 0.6
    x += bandpass(noise(dur, "white"), 2000, 12000) * np.exp(-tt * 8) * 0.4
    x = reverb(x, 2.2, 0.45)
    write("sting/hit", soft_clip(x, 1.5), peak=0.95)


def make_jumpscare() -> None:
    dur = 1.9
    tt = t(dur)
    f0 = 300 + 1400 * (tt / dur) ** 0.7
    ph = 2 * np.pi * np.cumsum(f0) / SR
    scream = np.sin(ph) + 0.5 * np.sin(ph * 1.98) + 0.3 * np.sin(ph * 2.99)
    scream *= np.exp(-tt * 1.2)
    noise_hit = bandpass(noise(dur, "white"), 300, 16000) * np.exp(-tt * 7) * 0.9
    boom = np.sin(2 * np.pi * (60 - 20 * tt) * tt) * np.exp(-tt * 3) * 1.2
    x = soft_clip((scream * 0.55 + noise_hit + boom) * 1.8, 3.0)
    write("sting/jumpscare", x, peak=1.0)


def make_entity_sounds(src: dict[str, np.ndarray]) -> None:
    # Idle: a wet, quiet reverse breath
    base = src.get("hello")
    if base is not None:
        idle = whisperize(base[: int(SR * 0.9)], pitch=0.55, wet=0.8)
    else:
        idle = bandpass(noise(1.8, "pink"), 120, 1800) * 0.2
    write("entity/idle", idle, peak=0.55)

    # Hurt: compressed shriek
    hurt = make_scream_segment(1.1)
    write("entity/hurt", hurt, peak=0.85)

    # Death: body collapsing, then a last breath
    d = silence(3.2)
    crack = silence(0.9)
    for _ in range(12):
        at = random.uniform(0, 0.7)
        s = int(at * SR)
        seg = bandpass(noise(0.08, "white"), 500, 6000) * np.exp(-t(0.08) * 50)
        crack[s : s + len(seg)] += seg * random.uniform(0.2, 0.8)
    d[: len(crack)] += crack * 0.7
    b = bandpass(noise(1.8, "pink"), 100, 1000) * np.linspace(1, 0, int(1.8 * SR)) * 0.15
    d[int(1.2 * SR) : int(1.2 * SR) + len(b)] += b
    write("entity/death", reverb(d, 1.5, 0.35), peak=0.7)


def make_scream_segment(dur: float) -> np.ndarray:
    tt = t(dur)
    f0 = 240 + 260 * np.sin(np.linspace(0, np.pi, len(tt))) + 30 * np.sin(2 * np.pi * 14 * tt)
    ph = 2 * np.pi * np.cumsum(f0) / SR
    v = np.sin(ph) + 0.5 * np.sin(ph * 2.02) + 0.25 * np.sin(ph * 3.03)
    v *= np.sin(np.linspace(0, np.pi, len(tt))) ** 0.5
    v = soft_clip(v * 2.0, 2.0)
    n = bandpass(noise(dur, "white"), 1200, 8000) * np.exp(-tt * 2.0) * 0.3
    return reverb(v * 0.5 + n, 1.2, 0.3)


def make_tts_whispers(src: dict[str, np.ndarray]) -> None:
    wanted = {
        "behind_you": ("whisper/behind_you", 0.72, 0.65),
        "dont_look": ("whisper/dont_look", 0.66, 0.72),
        "i_see_you": ("whisper/i_see_you", 0.60, 0.75),
        "your_name": ("whisper/your_name", 0.58, 0.8),
        "let_me_in": ("whisper/let_me_in", 0.62, 0.72),
        "hello": ("whisper/hello", 0.56, 0.8),
        "im_sorry": ("whisper/im_sorry", 0.64, 0.65),
        "look_at_me": ("whisper/look_at_me", 0.55, 0.75),
        "why_did_you_leave": ("whisper/why_did_you_leave", 0.60, 0.8),
        "shouldnt_come": ("whisper/shouldnt_come", 0.58, 0.75),
        "so_dark": ("whisper/so_dark", 0.60, 0.7),
        "already_inside": ("whisper/already_inside", 0.52, 0.85),
        "dont_turn_around": ("whisper/dont_turn_around", 0.57, 0.8),
        "i_can_hear_you": ("whisper/i_can_hear_you", 0.60, 0.7),
        "stay": ("whisper/stay", 0.54, 0.8),
        "wake_up": ("whisper/wake_up", 0.60, 0.75),
        "not_alone": ("whisper/not_alone", 0.58, 0.7),
        "closer": ("whisper/closer", 0.56, 0.8),
    }
    for key, (name, pitch, wet) in wanted.items():
        if key not in src:
            continue
        x = whisperize(src[key], pitch=pitch, wet=wet, reverse_layer=0.12)
        write(name, x, peak=0.6)

    # Reverse-only variants used for "it speaks backwards" moments.
    for key, name in [("behind_you", "whisper/behind_you_rev"), ("your_name", "whisper/your_name_rev")]:
        if key in src:
            x = whisperize(src[key], pitch=0.55, wet=0.9)[::-1].copy()
            x = reverb(x, 1.6, 0.5)
            write(name, x, peak=0.55)

    # A mangled chorus of every line, used for the deep-dread event.
    if src:
        chunks = []
        for key in ("your_name", "i_see_you", "dont_look", "already_inside", "stay"):
            if key in src:
                chunks.append(whisperize(src[key], pitch=0.5, wet=0.9, reverse_layer=0.2)[: int(SR * 3.5)])
        if chunks:
            n = max(len(c) for c in chunks)
            mix = np.zeros(n)
            for i, c in enumerate(chunks):
                mix[: len(c)] += c * (0.8 - i * 0.1)
            mix = reverb(mix, 3.0, 0.6)
            write("whisper/chorus", mix, peak=0.6)


def make_bell() -> None:
    dur = 9.0
    tt = t(dur)
    x = np.zeros_like(tt)
    for ratio, amp, decay in [(1.0, 0.5, 1.2), (2.01, 0.25, 0.8), (2.98, 0.12, 0.6), (4.2, 0.06, 0.4)]:
        x += amp * np.sin(2 * np.pi * 146.8 * ratio * tt) * np.exp(-tt * decay)
    strike = bandpass(noise(dur, "white"), 1000, 5000) * np.exp(-tt * 40) * 0.3
    x = reverb(x + strike, 4.0, 0.65)
    write("ambient/bell", x, peak=0.55)


def main() -> None:
    print("FAMILIAR audio generation")
    print(f"  output: {OUT}")
    src = tts_sources()
    print(f"  TTS sources: {len(src)}")

    print("ambient:")
    make_dread_low()
    make_dread_high()
    make_chase()
    make_radio()
    make_bell()

    print("body:")
    make_heartbeat("body/heartbeat", bpm=52, hard=False, peak=0.7)
    make_heartbeat("body/heartbeat_fast", bpm=104, hard=True, peak=0.8)
    make_breath()
    make_breath_close()
    make_wake()

    print("foley:")
    make_knock()
    make_bone_crack()
    make_wet_step()
    make_door_creak()
    make_static_burst()
    make_glitch()

    print("stings:")
    make_scream()
    make_sting()
    make_jumpscare()

    print("entity:")
    make_entity_sounds(src)

    print("whispers:")
    make_tts_whispers(src)

    # Remove raw TTS sources so they don't end up in the repository.
    for p in TTS.glob("*.wav"):
        try:
            p.unlink()
        except OSError:
            pass

    print("done")


if __name__ == "__main__":
    main()
