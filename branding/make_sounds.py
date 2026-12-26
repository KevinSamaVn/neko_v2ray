"""Makes the samples of both apps from the 8-bit sounds of 1.0.7 in branding/sounds: the same tunes, but
rounder, with a soft start and end, a little echo behind the longer ones, and all equally loud.

python3 branding/make_sounds.py    needs numpy
"""
import pathlib
import wave

import numpy as np

RATE = 44100
ROOT = pathlib.Path(__file__).resolve().parent.parent
TARGETS = [ROOT / "android/app/src/main/res/raw", ROOT / "windows/ui/sounds"]
ECHO = {"connect", "disconnect", "success", "select", "test", "open", "close"}
# Heard at every touch, so they stay behind the others.
QUIET = {"tap": .7, "scroll": .4, "swipe": .75, "talk": .6}

for source in sorted((ROOT / "branding/sounds").glob("sfx_*.wav")):
    name = source.stem[4:]
    with wave.open(str(source)) as w:
        old = np.frombuffer(w.readframes(w.getnframes()), "<i2") / 32768
    old = np.concatenate([old, np.zeros(441)])
    spectrum = np.fft.rfft(old)
    hz = np.arange(len(spectrum)) * RATE / 2 / len(old)
    # The harsh part of a square wave is above its first few overtones.
    spectrum *= (hz > 60) / np.sqrt(1 + (hz / 2600) ** 4)
    out = np.fft.irfft(np.concatenate([spectrum, np.zeros(len(old) - len(spectrum) + 1)]), 2 * len(old))
    fade = int(.004 * RATE)
    out[:fade] *= np.sin(np.linspace(0, np.pi / 2, fade)) ** 2
    out[-3 * fade:] *= np.cos(np.linspace(0, np.pi / 2, 3 * fade)) ** 2
    if name in ECHO:
        echoed = np.concatenate([out, np.zeros(int(.18 * RATE))])
        for delay, gain in ((.055, .22), (.11, .1), (.165, .04)):
            at = int(delay * RATE)
            echoed[at:at + len(out)] += (out * gain)[:len(echoed) - at]
        out = echoed
    # Loudness of the loudest 50 ms, which is what the ear compares.
    window = np.ones(min(len(out), RATE // 20))
    loud = np.sqrt(np.convolve(out ** 2, window / len(window), "same").max())
    out = np.tanh(out * .3 / loud * QUIET.get(name, 1)) * .9
    for target in TARGETS:
        with wave.open(str(target / source.name), "wb") as w:
            w.setnchannels(1)
            w.setsampwidth(2)
            w.setframerate(RATE)
            w.writeframes((out * 32767).astype("<i2").tobytes())
