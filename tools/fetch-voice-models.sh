#!/bin/bash
# Çevrimdışı ses modellerini ve sherpa-onnx AAR'ını indirir (git'te tutulmaz).
# STT: vosk-model-small-tr-0.3 (Apache 2.0; resmi büyük TR modeli herkese açık değil)
# TTS: Piper tr_TR-fettah-medium fp32 (MIT, veri CC0) — kalite öncelikli (int8 kullanılmaz)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CACHE="$ROOT/voice-cache"
ASSETS="$ROOT/app/src/main/assets/voice"
LIBS="$ROOT/app/libs"
mkdir -p "$CACHE" "$ASSETS/tts" "$LIBS"

dl() {
  local url="$1" dest="$2"
  if [ -f "$dest" ] && [ -s "$dest" ]; then echo "var: $dest"; return; fi
  echo "indiriliyor: $url"
  curl -L --fail --retry 3 --retry-delay 2 -o "$dest.part" "$url"
  mv "$dest.part" "$dest"
}

dl "https://alphacephei.com/vosk/models/vosk-model-small-tr-0.3.zip" "$CACHE/vosk-model-small-tr-0.3.zip"
dl "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-tr_TR-fettah-medium.tar.bz2" "$CACHE/vits-piper-tr_TR-fettah-medium.tar.bz2"
dl "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.0/sherpa-onnx-2.0.0.aar" "$CACHE/sherpa-onnx-2.0.0.aar"

# Vosk: APK'da zip olarak tutulur, ilk açılışta no_backup/voice altına açılır
cp -a "$CACHE/vosk-model-small-tr-0.3.zip" "$ASSETS/vosk-model-small-tr-0.3.zip"
rm -rf "$ASSETS/vosk-tr" "$ASSETS/vosk-model-small-tr-0.3"

# Piper fp32 + kırpılmış espeak-ng-data (Türkçe/çekirdek)
python3 - "$CACHE" "$ASSETS" << 'PY'
import sys, tarfile, shutil
from pathlib import Path
cache, assets = Path(sys.argv[1]), Path(sys.argv[2])
tb = cache / "vits-piper-tr_TR-fettah-medium.tar.bz2"
unpack = cache / "piper-unpack-fp32"
if unpack.exists(): shutil.rmtree(unpack)
unpack.mkdir()
with tarfile.open(tb, "r:bz2") as t:
    t.extractall(unpack)
onnx = next(unpack.rglob("*.onnx"))
root = onnx.parent
tts = assets / "tts"
if tts.exists(): shutil.rmtree(tts)
tts.mkdir()
shutil.copy2(onnx, tts / "fettah.onnx")
js = next(root.glob("*.onnx.json"), None)
if js: shutil.copy2(js, tts / "fettah.onnx.json")
for name in ("tokens.txt", "MODEL_CARD"):
    p = root / name
    if p.exists(): shutil.copy2(p, tts / name)
src = next((p for p in unpack.rglob("espeak-ng-data") if p.is_dir()), None)
dst = tts / "espeak-ng-data"
def want(rel):
    s = str(rel).replace("\\", "/")
    name = rel.name
    if name.startswith("phon") or name in ("intonations", "config"): return True
    if "tr" in s.lower(): return True
    if name == "en_dict": return True
    if s.startswith("voices/!v") or s.startswith("voices/tr"): return True
    if rel.parent == Path(".") and not name.endswith("_dict"): return True
    return False
if src:
    for p in src.rglob("*"):
        if not p.is_file(): continue
        rel = p.relative_to(src)
        if want(rel):
            dest = dst / rel
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(p, dest)
print("tts staged")
PY

cp -a "$CACHE/sherpa-onnx-2.0.0.aar" "$LIBS/sherpa-onnx-2.0.0.aar"
echo "TAMAM"
echo "vosk zip: $(du -sh "$ASSETS/vosk-model-small-tr-0.3.zip" | cut -f1)"
echo "tts:      $(du -sh "$ASSETS/tts" | cut -f1)"
echo "aar:      $(du -sh "$LIBS/sherpa-onnx-2.0.0.aar" | cut -f1)"
