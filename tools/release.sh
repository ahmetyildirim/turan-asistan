#!/bin/bash
# Turan Asistan sürüm çıkarma yardımcısı (bkz. RELEASE.md).
# Kullanım: tools/release.sh X.Y.Z VERSION_CODE        → derler, doğrular, APK'ları /workspace'e kopyalar
#           (derleme modu ayrıca tools/build-desktop.sh ile Linux AppImage'ı da üretir; DESKTOP=0 ile atlanır)
#           tools/release.sh --publish X.Y.Z "notlar"   → Drive adımlarından SONRA: commit + tag + push + GitHub release
# Drive yükleme ve manifest güncelleme Grok Bot'un Drive araçlarıyla yapılır (bu betik Drive'a dokunmaz).
# İmza: keystore.properties (git'e girmez) ya da TURAN_* ortam değişkenleri. Parolayı asla yazdırma/commit etme.
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-/opt/jdk17}"; export PATH="$JAVA_HOME/bin:$PATH"
BT="${BUILD_TOOLS:-/opt/android-sdk/build-tools/34.0.0}"
CERT=1b04bcc7428da5333a32021a11aa56e5741393fcf59cce83f30fea04f9efb432
OUT="${OUT_DIR:-/workspace}"

if [ "${1:-}" = "--publish" ]; then
  V="$2"; NOTES="${3:-Turan Asistan $V}"
  [ -f "$OUT/turan-asistan-$V.apk" ] && [ -f "$OUT/turan-asistan-$V-arm64.apk" ] || { echo "APK'lar yok: $OUT/turan-asistan-$V*.apk"; exit 1; }
  tools/sync-web.sh
  # Güvenlik: izlenen dosyalarda imza/anahtar olmamalı
  # Kutu yenilenince 'build' adlı klasörler silinebilir; izlenen simge silinmiş olarak commit edilmesin.
  [ -f desktop/build/icon.png ] || git checkout -- desktop/build/icon.png
  git add -A
  if git diff --cached --name-only | grep -Ei '\.(keystore|jks|p12|apk|aab)$|keystore\.properties$|\.env'; then echo "HATA: gizli/ikili dosya commit edilmek üzere!"; exit 1; fi
  if [ -f keystore.properties ]; then
    PW=$(grep -oP '^storePassword=\K.*' keystore.properties || true)
    if [ -n "$PW" ] && git grep --cached -q -F -- "$PW"; then echo "HATA: imza parolası izlenen bir dosyada!"; exit 1; fi
  fi
  git diff --cached --quiet || git commit -q -m "Sürüm $V"
  git rev-parse -q --verify "refs/tags/v$V" >/dev/null || git tag -a "v$V" -m "Turan Asistan $V"
  gh auth setup-git >/dev/null 2>&1 || true   # git push için gh kimlik bilgisi
  git push -q origin main "v$V"
  AI="$OUT/TuranAsistan-$V-x86_64.AppImage"; EXTRA=(); [ -f "$AI" ] && EXTRA=("$AI")
  if gh release view "v$V" >/dev/null 2>&1; then
    echo "Release v$V zaten var"; [ -f "$AI" ] && gh release upload "v$V" "$AI" --clobber; exit 0
  fi
  gh release create "v$V" "$OUT/turan-asistan-$V-arm64.apk" "$OUT/turan-asistan-$V.apk" "${EXTRA[@]}" --title "Turan Asistan $V" --notes "$NOTES"
  echo "Yayınlandı: v$V"; exit 0
fi

V="${1:?sürüm (X.Y.Z)}"; VC="${2:?versionCode}"
# build.gradle'daki varsayılan sürümü güncelle (depoda da doğru sürüm görünsün)
sed -i -E "s/(findProperty\('vc'\) \?: ')[0-9]+(')/\1$VC\2/; s/(findProperty\('vn'\) \?: ')[^']+(')/\1$V\2/" app/build.gradle
grep -q "?: '$VC') as int" app/build.gradle && grep -q "?: '$V') as String" app/build.gradle || { echo "build.gradle sürümü güncellenemedi"; exit 1; }
tools/sync-web.sh
tools/fetch-llama-cpp.sh
G="./gradlew --no-daemon -q -Pvn=$V -Pvc=$VC"
# v1.7.0/v1.8.1: cüzdan bayrakları gradle.properties ile değiştirilemez (ana ağ build.gradle'da sabit; test SOCKS kapalı)
grep -qsE '^[^#]*walletTestSocks|^[^#]*walletMainnet' gradle.properties ~/.gradle/gradle.properties && { echo "HATA: gradle.properties cüzdan test/mainnet bayrağı içeriyor"; exit 1; }
# v1.8.0: BouncyCastle tek sürüm (1.87) olmalı — eski 1.72 geri gelirse ML-KEM/ML-DSA yok
BCD=$(./gradlew -q app:dependencies --configuration releaseRuntimeClasspath 2>/dev/null | grep -oE "org.bouncycastle:[a-z0-9-]+:[0-9.]+( -> [0-9.]+)?" || true)
grep -q "bcprov-jdk15to18:1.87" <<<"$BCD" || { echo "HATA: bcprov 1.87 bulunamadı"; exit 1; }
grep -vE "1\.87$" <<<"$BCD" | grep -v " -> 1.87" | grep -q . && { echo "HATA: BouncyCastle 1.87 dışı sürüm"; exit 1; }
# v1.8.0: manifest imza anahtarları depoda olamaz
git ls-files | grep -E "turan-keys|manifest-.*\.key$" && { echo "HATA: imza anahtarı depoda"; exit 1; }
walletcheck() { local B=app/build/generated/source/buildConfig/release/com/ahmet/emirerituran/BuildConfig.java
  # v1.8.1: ANA AĞ AÇIK (Ahmet onayı t111u) — emülatör test SOCKS'u yine KAPALI olmalı; kaynakta test ağı sabiti kalmamalı
  grep -q 'WALLET_MAINNET = true;' "$B" && grep -q 'WALLET_TEST_SOCKS = 0;' "$B" || { echo "HATA: BuildConfig cüzdan bayrakları beklenmedik"; grep WALLET "$B"; exit 1; }
  grep -q 'static final boolean MAINNET = true;' app/src/main/java/com/ahmet/emirerituran/CuzdanAdres.java || { echo "HATA: CuzdanAdres.MAINNET true değil"; exit 1; }
  grep -rnE 'NetworkType_Stagenet|NetworkType_Testnet|Network\.(TESTNET|SIGNET|REGTEST)|11155111|42161|chainId 196' app/src/main/java/com/ahmet app/src/main/kotlin && { echo "HATA: kaynakta test ağı/L2 izi"; exit 1; } || true; }
$G assembleRelease;                walletcheck; cp app/build/outputs/apk/release/app-release.apk "$OUT/turan-asistan-$V.apk"
$G assembleRelease -Parm64 -Pslim; walletcheck; cp app/build/outputs/apk/release/app-release.apk "$OUT/turan-asistan-$V-arm64.apk"
for f in "$OUT/turan-asistan-$V.apk" "$OUT/turan-asistan-$V-arm64.apk"; do
  # Çıktı önce değişkene alınır: "| grep -q" erken çıkınca pipefail altında SIGPIPE yanlış hata veriyordu
  BADGE=$("$BT/aapt" dump badging "$f"); grep -q "versionCode='$VC' versionName='$V'" <<<"$BADGE" || { echo "Sürüm tutmuyor: $f"; exit 1; }
  SIGN=$("$BT/apksigner" verify --print-certs "$f"); grep -q "$CERT" <<<"$SIGN" || { echo "Sertifika tutmuyor: $f"; exit 1; }
  # v1.5.4: R8 yerel ses sınıflarını yeniden adlandırırsa uygulama açılışta SIGABRT ile kapanır (1.5.3 arm64).
  python3 - "$f" <<'PYX' || { echo "R8 ses/sohbet sınıflarını bozmuş ya da libturan_llm.so eksik: $f"; exit 1; }
import sys, zipfile
z = zipfile.ZipFile(sys.argv[1]); dex = b"".join(z.read(n) for n in z.namelist() if n.startswith("classes") and n.endswith(".dex"))
need = [b"Lcom/k2fsa/sherpa/onnx/OfflineTtsModelConfig;", b"Lcom/k2fsa/sherpa/onnx/OfflineTtsVitsModelConfig;", b"Lorg/vosk/Model;", b"Lcom/sun/jna/Native;",
        # v1.5.7: llama.cpp JNI köprüsü (yerel kod Java_com_ahmet_emirerituran_LlamaBridge_native* adlarını bekler)
        b"Lcom/ahmet/emirerituran/LlamaBridge;", b"nativeLoad", b"nativeChat", b"nativeCpuFeatures", b"nativeAbort", b"nativeFree", b"nativeStats",
        # v1.5.9: Karartma (Gizli Hat) sınıfı ve köprü adları (arayüz ad ile çağırır)
        b"Lcom/ahmet/emirerituran/Karartma;", b"gizliKarartma", b"setKarartma", b"hatAc",
        # v1.6.0: kontrol/parça/kurye/AIG/KAPI/yakın/devir sınıfları ve köprü adları
        b"Lcom/ahmet/emirerituran/GizliCtl;", b"Lcom/ahmet/emirerituran/GizliChunks;", b"Lcom/ahmet/emirerituran/GizliCourier;", b"Lcom/ahmet/emirerituran/GizliAig;",
        b"Lcom/ahmet/emirerituran/GizliKapi;", b"Lcom/ahmet/emirerituran/GizliYakin;", b"Lcom/ahmet/emirerituran/GizliHandshake;", b"Lcom/ahmet/emirerituran/GizliDevir;",
        b"Lcom/ahmet/emirerituran/GizliDevirRun;", b"Lnet/freehaven/tor/control/GzControl;", b"ONION_CLIENT_AUTH_ADD", b"ClientAuthV3",
        b"msgAction", b"groupMsgAction", b"submitDraft", b"sendGroupPrio", b"gizliGeriCek", b"sendEx", b"sendGroupEx", b"forward",
        b"courierExport", b"courierImport", b"aigSend", b"aigSave", b"aigStatus", b"kapiInvite", b"kapiJoin", b"kapiDoor", b"kapiSet", b"kapiStatus",
        b"yakinSet", b"yakinStatus", b"devirNew", b"devirOld", b"devirDecide",
        # v1.7.0: gizli cüzdan (köprü adları, BDK/JNA, monerujo JNI modeli)
        b"Lcom/ahmet/emirerituran/CuzdanServis;", b"Lcom/ahmet/emirerituran/CuzdanXmr;", b"Lcom/ahmet/emirerituran/CuzdanEth;", b"Lcom/ahmet/emirerituran/CuzdanSol;", b"Lorg/bouncycastle/math/ec/rfc8032/Ed25519;", b"Lcom/ahmet/emirerituran/GizliActivity$Cuzdan;",
        b"Lorg/bitcoindevkit/", b"Lcom/m2049r/xmrwallet/model/Wallet;", b"Lcom/m2049r/xmrwallet/model/WalletManager;", b"createWalletFromKeysJ",
        # v1.8.0 hibrit PQ (BouncyCastle 1.87): ML-KEM-768, ML-DSA-65, SLH-DSA (manifest), Argon2id + uygulama sınıfları
        b"Lorg/bouncycastle/crypto/kems/MLKEMGenerator;", b"Lorg/bouncycastle/crypto/kems/MLKEMExtractor;", b"Lorg/bouncycastle/crypto/signers/MLDSASigner;",
        b"Lorg/bouncycastle/crypto/signers/SLHDSASigner;", b"Lorg/bouncycastle/crypto/generators/Argon2BytesGenerator;",
        b"Lcom/ahmet/emirerituran/GizliPQ;", b"Lcom/ahmet/emirerituran/GizliKdf;", b"Lcom/ahmet/emirerituran/ManifestSig;"]
miss = [n.decode() for n in need if n not in dex]
# v1.8.0 D-6: üçüncü taraf yerel ikililer sabit sha256 ile (third_party/monerujo/NOTICE.md)
import hashlib
PIN = {"arm64-v8a/libmonerujo.so": "e8f95ce80e1adec53f6efa78d39280f648b19119c79368b72a7d5e6446d7c80c",
       "armeabi-v7a/libmonerujo.so": "4bf3f325d1809715a389aa4603d02b6a3c7a864103b47cdc547852b104e85498",
       "x86_64/libmonerujo.so": "b6061aaa20ff8f3b2b8f58eba8cf330111e943d484174e8832443fb6f88521e8",
       "arm64-v8a/libc++_shared.so": "cbf48c05fd429d280da9947a3e59623bc2918a4522e47335330b3fac8bc4c4e1",
       "armeabi-v7a/libc++_shared.so": "2eea1a2b0a983dc53ff1caf994789c7c37046c9e22c50e503b8f001bc764a688",
       "x86_64/libc++_shared.so": "73554239dda5ee6589ac66b341067a0a4ea1b646298d9e3349ff632b44a37573"}
for k, h in PIN.items():
    if "lib/" + k in z.namelist() and hashlib.sha256(z.read("lib/" + k)).hexdigest() != h: miss.append("sha256 uyuşmuyor: lib/" + k)
miss += [l for l in ("lib/arm64-v8a/libmonerujo.so", "lib/arm64-v8a/libc++_shared.so", "lib/arm64-v8a/libbdkffi.so", "lib/arm64-v8a/libjnidispatch.so") if l not in z.namelist()]
if "lib/arm64-v8a/libturan_llm.so" not in z.namelist(): miss.append("lib/arm64-v8a/libturan_llm.so")
else:
    so = z.read("lib/arm64-v8a/libturan_llm.so")
    miss += [s for s in ("Java_com_ahmet_emirerituran_LlamaBridge_nativeLoad", "Java_com_ahmet_emirerituran_LlamaBridge_nativeChat", "Java_com_ahmet_emirerituran_LlamaBridge_nativeCpuFeatures") if s.encode() not in so]
sys.exit("eksik: " + ", ".join(miss) if miss else 0)
PYX
  echo "TAMAM $(stat -c %s "$f") bayt  $f"
done
[ "${DESKTOP:-1}" = 0 ] || tools/build-desktop.sh "$V"
echo "Sıradaki: APK'ları + AppImage'ı Drive'a yükle (AppImage manifeste GİRMEZ) → tools/make-manifest.sh → manifesti yerinde güncelle → tools/check-update.sh → tools/release.sh --publish $V \"notlar\""
