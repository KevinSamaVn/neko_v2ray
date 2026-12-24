#!/usr/bin/env python3
"""Synthesizes the 8-bit interface sounds into the app's res/raw. Standard library only.

Every sound is a short run of notes played by a square, triangle or noise voice, the way the sound
chips of old consoles did it. Nothing here is sampled from a game.
"""
import random
import struct
import wave
from pathlib import Path

RATE = 22050
RAW = Path(__file__).resolve().parent.parent / "android/app/src/main/res/raw"


def tone(start, end, ms, volume=1.0, voice="square", duty=0.5, decay=3.0):
    """A note that slides from [start] to [end] Hz and fades out; decay 0 keeps it level."""
    n = int(RATE * ms / 1000)
    out, phase, held = [], 0.0, 0.0
    noise = random.Random(7)
    for i in range(n):
        t = i / n
        step = (start + (end - start) * t) / RATE
        if int(phase + step) != int(phase):
            held = noise.uniform(-1, 1)
        phase += step
        at = phase % 1
        if voice == "square":
            v = 1.0 if at < duty else -1.0
        elif voice == "triangle":
            # Sixteen levels, like a 4-bit triangle channel.
            v = round((4 * abs(at - 0.5) - 1) * 8) / 8
        else:
            v = held
        fade = min(1.0, i / (RATE * 0.002)) * min(1.0, (n - i) / (RATE * 0.004))
        out.append(v * volume * fade * (1 - t) ** (decay / 2))
    return out


def rest(ms):
    return [0.0] * int(RATE * ms / 1000)


def soften(samples, amount):
    """One-pole low-pass, so that the square edges do not sting on phone speakers."""
    out, last = [], 0.0
    for v in samples:
        last += (v - last) * amount
        out.append(last)
    return out


C5, E5, G5, A5, C6, E6, G6 = 523.3, 659.3, 784.0, 880.0, 1046.5, 1318.5, 1568.0

# name -> (notes, low-pass amount, peak level)
SOUNDS = {
    "sfx_tap": (tone(740, 880, 38, duty=0.25), 0.45, 0.34),
    "sfx_toggle_on": (tone(E5, E5, 45, duty=0.25) + tone(A5, A5, 75, duty=0.25), 0.45, 0.36),
    "sfx_toggle_off": (tone(A5, A5, 45, duty=0.25) + tone(E5, E5, 75, duty=0.25), 0.45, 0.36),
    "sfx_select": (tone(A5, A5, 50, decay=1) + tone(E6, E6, 170, decay=3), 0.4, 0.36),
    "sfx_swipe": (tone(1400, 5200, 95, voice="noise", decay=2), 0.25, 0.30),
    "sfx_scroll": (tone(1500, 1100, 14, voice="triangle"), 0.5, 0.20),
    "sfx_open": (tone(330, 990, 95, voice="triangle", decay=1), 0.6, 0.42),
    "sfx_close": (tone(880, 294, 95, voice="triangle", decay=1), 0.6, 0.42),
    "sfx_connect": (
        tone(C5, C5, 65, decay=1) + tone(E5, E5, 65, decay=1) + tone(G5, G5, 65, decay=1)
        + tone(C6, C6, 75, decay=1) + tone(G5, G5, 50, decay=1) + tone(C6, C6, 230, decay=3), 0.38, 0.40),
    "sfx_disconnect": (
        tone(G5, G5, 75, decay=1) + tone(E5, E5, 75, decay=1) + tone(C5, 392, 230, decay=3), 0.38, 0.40),
    # One letter of the guide being spoken; played at slightly different speeds.
    "sfx_talk": (tone(554, 554, 50, duty=0.25, decay=0.5), 0.45, 0.36),
    "sfx_test": (tone(C6, C6, 40, duty=0.25) + rest(35) + tone(C6, C6, 40, duty=0.25) + rest(35)
                 + tone(E6, E6, 80, duty=0.25), 0.42, 0.34),
    "sfx_success": (tone(G5, G5, 60, decay=1) + tone(C6, C6, 60, decay=1) + tone(G6, G6, 180, decay=3), 0.38, 0.36),
    "sfx_error": (tone(233, 220, 110, decay=1) + rest(25) + tone(185, 147, 190, decay=2), 0.35, 0.40),
    "sfx_delete": (tone(700, 110, 160, voice="noise", decay=2) , 0.35, 0.36),
}


def main():
    RAW.mkdir(exist_ok=True)
    for name, (samples, amount, level) in SOUNDS.items():
        samples = soften(samples, amount)
        peak = max(abs(v) for v in samples)
        data = b"".join(struct.pack("<h", round(v / peak * level * 32767)) for v in samples)
        with wave.open(str(RAW / f"{name}.wav"), "wb") as out:
            out.setnchannels(1)
            out.setsampwidth(2)
            out.setframerate(RATE)
            out.writeframes(data)


if __name__ == "__main__":
    main()
