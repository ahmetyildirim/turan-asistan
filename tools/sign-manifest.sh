#!/bin/bash
# v1.8.0: manifeste sha384 + hibrit imza (Ed25519 + SLH-DSA-SHA2-256s) ekler ve doğrular.
# Kullanım: tools/sign-manifest.sh <manifest.json> <APK yolu>   (gizli anahtarlar: /home/box/turan-keys, 0600; asla yazdırılmaz)
set -euo pipefail
MF="$1"; APK="$2"; KEYS=${TURAN_KEYS:-/home/box/turan-keys}
D=$(cd "$(dirname "$0")" && pwd); J=$(find ~/.gradle/caches/modules-2 -name "bcprov-jdk15to18-1.87.jar" | head -1)
[ "$(sha1sum "$J" | cut -c1-40)" = "ba01e5ad8e7e66374e850f7204f72c4e75e82785" ] || { echo "bcprov 1.87 sha1 tutmuyor"; exit 1; }
for f in "$KEYS"/manifest-*.key; do [ "$(stat -c %a "$f")" = 600 ] || { echo "anahtar izni 600 değil: $f"; exit 1; }; done
ED=$(grep -oP 'ED_PUB = "\K[0-9a-f]+' "$D/../app/src/main/java/com/ahmet/emirerituran/ManifestSig.java"); SLH=$(grep -oP 'SLH_PUB = "\K[0-9a-f]+' "$D/../app/src/main/java/com/ahmet/emirerituran/ManifestSig.java")
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
python3 - "$MF" "$APK" "$T/msg" <<'PY'
import json, hashlib, sys
mf, apk, out = sys.argv[1:4]
m = json.load(open(mf)); b = open(apk, 'rb').read()
assert m["sha256"] == hashlib.sha256(b).hexdigest() and m["size"] == len(b), "manifest APK ile tutmuyor"
m["sha384"] = hashlib.sha384(b).hexdigest(); m.pop("msig", None)
s = "TURANMAN1|%d|%s|%s|%d|%s|%s|%s" % (m["versionCode"], m["versionName"], m["apkUrl"], m["size"], m["sha256"].lower(), m["sha384"].lower(), hashlib.sha384(m.get("notes", "").encode()).hexdigest())
open(out, 'wb').write(s.encode()); json.dump(m, open(mf, 'w'), ensure_ascii=False, indent=2)
PY
java -cp "$J" "$D/manifest-imza/ManifestSign.java" sign "$KEYS" "$T/msg" > "$T/sig.json"
java -cp "$J" "$D/manifest-imza/ManifestSign.java" verify - "$T/msg" "$T/sig.json" "$ED" "$SLH"
python3 - "$MF" "$T/sig.json" <<'PY'
import json, sys
m = json.load(open(sys.argv[1])); m["msig"] = json.load(open(sys.argv[2])); json.dump(m, open(sys.argv[1], 'w'), ensure_ascii=False, indent=2)
PY
echo "imzalandı: $MF"
