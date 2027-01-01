# Turan Asistan – sürüm çıkarma (release) süreci

Uygulama, Google Drive'daki **`turan-guncelleme.json`** dosyasını okuyarak güncelleme arar.
Bu dosyanın kimliği uygulamaya gömülüdür ve **asla değişmemelidir**:

| Ne | Drive kimliği |
|---|---|
| Klasör “Turan Asistan Güncelleme” | `12c3jsyDZ0yDZmKi7YlxpWyNSr-1-Sot3` |
| Manifest `turan-guncelleme.json` (SABİT) | `1UwPuURLi9EZehR3Tya0xM3nF6BNi0V86` |
| v1.9.4 arm64 APK (güncelleyicinin indireceği – güncel; GitHub; olumsuz komutlar ve bilgi sorularında istenmeyen ayar değişikliği giderildi, dikte edilen not/görevler korundu, tema ve kibar görev komutları iyileştirildi, uydurma model turlarındaki eylemler engellendi; manifest 1.9.4/vc26, hibrit imzalı) 151019942 bayt sha256 `8609647942289d19dca30c0a437c533fd06a0791892bd44b6ec5ba9bdf63e111` sha384 `01a943fda5baacd49c16544118446530b26818f414d760b2728e9df985f77063d8ff52897960c1698ef0b0ec02ce9b99` | [turan-asistan-1.9.4-arm64.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.9.4/turan-asistan-1.9.4-arm64.apk) |
| v1.9.4 tam APK (elle kurulum için; GitHub) 286355321 bayt sha256 `2a4899f6cfa1d45d7fccfb3515b22740390607daccdecd2509dfffd07253fa8c` | [turan-asistan-1.9.4.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.9.4/turan-asistan-1.9.4.apk) |
| v1.9.4 Linux AppImage (x86_64, manifeste GİRMEZ) 99854646 bayt sha256 `a21d5850b185c99ac1ede2069a84fbd119a9f00e5b7070b0459672b91e3122ad` | `1blBGJJX4SvntRB07_FvfGUV6ZCjZAyI3` |
| v1.9.3 arm64 APK (güncelleyicinin indirdiği – önceki; GitHub; Vosk noktalama işaretsiz Türkçe soruların görev kapatma/matris tarafından yutulması giderildi, bilimsel kavram & canlı maç skoru ayrımı ve "acil değil yap" komutu eklendi; manifest 1.9.3/vc25, hibrit imzalı) 151018362 bayt sha256 `9e70f2847ba9f4599ca4c6301bac0ea706027b7d5a75fa5aaccb941878eb01da` sha384 `7d26702dfefbff0fb1ab814759f70558904d0f4feab0e7e42019ae6fd19e3b550c654aa3f3c5e51fed2814de77608af8` | [turan-asistan-1.9.3-arm64.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.9.3/turan-asistan-1.9.3-arm64.apk) |
| v1.9.3 tam APK (elle kurulum için; GitHub) 286353741 bayt sha256 `62dead05df2981e40c69cccf56b7a87e6e7ebfa4ac7b1c658381612c6380ed41` | [turan-asistan-1.9.3.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.9.3/turan-asistan-1.9.3.apk) |
| v1.9.3 Linux AppImage (x86_64, manifeste GİRMEZ) 99850535 bayt sha256 `1f463b6408f4a2167d8f1b6a77165ec387712e467fa460eae71163ee00c68435` | `1vB8bfz--A1FvVeXaOviuQ2zy8j5jB4bX` |
| v1.9.2 arm64 APK (güncelleyicinin indirdiği – önceki; GitHub; kavramsal genel bilgi sorularında yanlış çevrimdışı engeli giderildi, hızlı sohbet/düşünme kipi & kibar görev komutları & günlük planlama tanıma onarıldı; manifest 1.9.2/vc24, hibrit imzalı) 151018110 bayt sha256 `c1cfe3f9484b4dfa5d35a4e25ebaf5d8f66b55bb622afc53d7d76e175cb451af` sha384 `44fcd16e582d5ef52481416365a597bd568181935b48169fe3f34a17d65ce923ab828d6c0465e8a561428104473a9348` | [turan-asistan-1.9.2-arm64.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.9.2/turan-asistan-1.9.2-arm64.apk) |
| v1.9.2 tam APK (elle kurulum için; GitHub) 286353489 bayt sha256 `d4022cce11716990b658bb6f0c8d0fbcd693fa97c06ccb1e9fca68bfc5b0124e` | [turan-asistan-1.9.2.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.9.2/turan-asistan-1.9.2.apk) |
| v1.9.2 Linux AppImage (x86_64, manifeste GİRMEZ) 99850545 bayt sha256 `e81bb1c8746aac1ed7d5f93f4e0e2dd431bd15e4cd93f22474ad4cc4b7abff16` | `1n-WU5Qomh8olP_eajknoKynLrzKxrHl3` |
| v1.9.1 arm64 APK (güncelleyicinin indirdiği – önceki; GitHub; STT tam cümle biriktirme & Türkçe alan normalizasyonu, llama.cpp min_p/tekrar cezası, yalın istem, isteğe bağlı Orta Modeller Gemma 3 4B & Qwen2.5 3B, 3 düşünme/sohbet kipi Hızlı/Orta/Sosyal; manifest 1.9.1/vc23, hibrit imzalı) 151017802 bayt sha256 `52b6bb2d37516cb047f36d4ef060ca45a95f416ee2496681f011d8cdcf96fa15` sha384 `74cb28c975cda1161bb3b6f32b1d0ff54f4692d6e6c30dfad3caa4afe96e4ad89edf47616955de1746e966dc23a88245` | [turan-asistan-1.9.1-arm64.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.9.1/turan-asistan-1.9.1-arm64.apk) |
| v1.9.1 tam APK (elle kurulum için; GitHub) 286353177 bayt sha256 `11d498e2039ece60e90264cc415d543bb30d84b7b6aa84304c0457403a905e40` | [turan-asistan-1.9.1.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.9.1/turan-asistan-1.9.1.apk) |
| v1.9.1 Linux AppImage (x86_64, manifeste GİRMEZ) 99850539 bayt sha256 `0f63625a517e3581b4afbab7928859c9d9af8f23ab5fdbc17ccdc3159b3e6652` | `1AtJ5Is4n8_jy7p6Vtjmz0kYXMnBmAUkX` |
| v1.9.0 arm64 APK (güncelleyicinin indirdiği – önceki; GitHub; doğal sohbet & sesli yapay zeka modu, genel bilgi kilidi kaldırıldı, çok turlu bağlam, yapılandırılmış sistem eylemleri; manifest 1.9.0/vc22, hibrit imzalı) 151005122 bayt sha256 `5418721d81fd3eb8364b780d34d9bacb58208b1483231a7d03a509433f503fd6` sha384 `710e90fce2ad99b3dab8b060041bb30e274594abe46e75aae2f9ce667f5c48d58fff9e13238278355f0c563495241d97` | [turan-asistan-1.9.0-arm64.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.9.0/turan-asistan-1.9.0-arm64.apk) |
| v1.9.0 tam APK (elle kurulum için; GitHub) 286335221 bayt sha256 `f4d2bb2be32a8d6a8be9cd0616cedbd64e9fdb097b35e318ac48fa3195ebf4d6` | [turan-asistan-1.9.0.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.9.0/turan-asistan-1.9.0.apk) |
| v1.9.0 Linux AppImage (x86_64, manifeste GİRMEZ) 99850560 bayt sha256 `d44c26c20783ccbc7c8ebc66af9a01592fcc7e812418cad54a2085c96ab95975` | `1QiiSveIrn-VvL22JCMSDLd9aOu_OzjNK` |
| v1.8.2 arm64 APK (güncelleyicinin indirdiği – önceki; GitHub; temiz ilk kurulum, yeni kurt amblemli simge, modern taktik arayüz; manifest 1.8.2/vc21, hibrit imzalı) 150998510 bayt sha256 `83c9b2f48d7eb882aca619aee2e4968ec2e2d6c04277a2fa694ad910d41ffea1` sha384 `613754c7ea62e4ba3c6a01dfd2b909112899906c33e3476cd652680df9af6eeceb5d16432a4e655a8bb82bd972c22d49` | [turan-asistan-1.8.2-arm64.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.8.2/turan-asistan-1.8.2-arm64.apk) · Drive `1pOjxA33-VaMYoTSfYjkdouxLtJrwx5Xt` |
| v1.8.2 tam APK (elle kurulum için; GitHub) 286328657 bayt sha256 `ecb3b5264fda49363cf4a6585c9cbf2963de85918ee8e915f6459edfef674c1a` | [turan-asistan-1.8.2.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.8.2/turan-asistan-1.8.2.apk) · Drive `19caPs0BLLzh2AS-e_F_s4b0T8d2cfPKW` |
| v1.8.2 Linux AppImage (x86_64, manifeste GİRMEZ) 99846406 bayt sha256 `b238b7a53a6f883996f6622113f61602ff01d3eda3c09b201c1c563027ad2d4b` | `1M7hogffuFxR5Xthpz2wu-NxbV7-NmAOq` |
| v1.8.1 arm64 APK (güncelleyicinin indirdiği – önceki; GitHub; GERÇEK PARA, yalnız ana ağlar: BTC, XMR, ETH L1, SOL; test ağları kaldırıldı) 150119630 bayt sha256 `e1231525e2763ace85b68a27de685b138a9c96c3bc473136a75345504340eece` sha384 `740668a84f9b63785425da523ea0cafffb119899b86d3a8148f232098364f643bcd917bce321fe9ba546779dfd6c7938` | [turan-asistan-1.8.1-arm64.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.8.1/turan-asistan-1.8.1-arm64.apk) |
| v1.8.1 tam APK (elle kurulum için; GitHub) 285449777 bayt sha256 `3da4e7582983023b3da2a8f678b75894b0ee4758327ff20cb79c9db64f03495f` | [turan-asistan-1.8.1.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.8.1/turan-asistan-1.8.1.apk) |
| v1.8.1 Linux AppImage (x86_64, manifeste GİRMEZ) 99055182 bayt sha256 `0f706c66d35ba106de8e6164c67d32b81470712406d49dbab8ae108145181257` | `1Cy_y5od1N0kcUExh5wUQfnkxrqP1I7e7` |
| v1.8.0 arm64 APK (önceki; GitHub; hibrit kuantum direnci, K-1 düzeltmesi, güvenlik denetimi, YALNIZ TEST AĞI) 150113674 bayt sha256 `7f75fcde7ab686e91641ff33cd3fdb45d51e48944f28954a91b44aa3cdc4c000` sha384 `e2b3283fad830f1fb583ebca6206f8bedddffa18881fa5f775e880d9978d4b54b0e5c921472774dfb6b43176affbafe7` | [turan-asistan-1.8.0-arm64.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.8.0/turan-asistan-1.8.0-arm64.apk) |
| v1.8.0 tam APK (elle kurulum için; GitHub) 285432153 bayt sha256 `7b8ca2ecce848fa551f815e7e3a8eddee254458f080731798dfe02c5ab6fb6c7` | [turan-asistan-1.8.0.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.8.0/turan-asistan-1.8.0.apk) |
| v1.8.0 Linux AppImage (x86_64, manifeste GİRMEZ) 99051086 bayt sha256 `521d9b2271cb4f576fa7c4b5fe443164c26e67cbaf8c8d151d3e0f3896d04899` | `1Ezv3KXagUlGq6BlwRPtFcQK9G6ML-pj6` |
| v1.7.0 arm64 APK (önceki; GitHub; gizli cüzdan, YALNIZ TEST AĞI) sha256 `e9db550da5b9a561e94d68a21b26a038aa12ef5f2d07d37bd67ab489086ecc65` | [turan-asistan-1.7.0-arm64.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.7.0/turan-asistan-1.7.0-arm64.apk) |
| v1.7.0 tam ARM APK (elle kurulum için; GitHub) sha256 `14de0b8138edbb3e8ddfec0055c903de520313d8b5ce1efee2ceda57e75dc1f5` | [turan-asistan-1.7.0.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.7.0/turan-asistan-1.7.0.apk) |
| v1.7.0 Linux AppImage (x86_64, manifeste GİRMEZ) | `1-2cn8rmIcSntMQYYEzAtf14EQZbP-VUa` |
| v1.6.0 arm64 APK (önceki; GitHub; TUR-15: muhabere usulleri, KAPI, yakın muhabere, devir-teslim, güvenlik denetimi) | [turan-asistan-1.6.0-arm64.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.6.0/turan-asistan-1.6.0-arm64.apk) |
| v1.6.0 tam ARM APK (elle kurulum için; GitHub) | [turan-asistan-1.6.0.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.6.0/turan-asistan-1.6.0.apk) |
| v1.6.0 Linux AppImage (x86_64, manifeste GİRMEZ) | `1l8lILUvBIQverngh0enYe4SBw4_xTFmk` |
| v1.5.9 arm64 APK (önceki; GitHub; TUR-14: Gizli Hat Karartma seviyeleri, Hat aç) | [turan-asistan-1.5.9-arm64.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.5.9/turan-asistan-1.5.9-arm64.apk) |
| v1.5.9 tam ARM APK (elle kurulum için; GitHub) | [turan-asistan-1.5.9.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.5.9/turan-asistan-1.5.9.apk) |
| v1.5.9 Linux AppImage (x86_64, manifeste GİRMEZ) | `1z41gvFlW0Se2zLPfu9DCl4lmESWmZAWH` |
| v1.5.8 arm64 APK (önceki; GitHub; TUR-13: model otomatik etkin, durum satırı, Turan'a sor / Plan yap) | [turan-asistan-1.5.8-arm64.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.5.8/turan-asistan-1.5.8-arm64.apk) |
| v1.5.8 tam ARM APK (elle kurulum için; GitHub) | [turan-asistan-1.5.8.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.5.8/turan-asistan-1.5.8.apk) |
| v1.5.8 Linux AppImage (x86_64, manifeste GİRMEZ) | `1iVmRHqbhV1q-tppHBGDFYFYh_UoOu3Hx` |
| v1.5.7 arm64 APK (önceki; GitHub) | [turan-asistan-1.5.7-arm64.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.5.7/turan-asistan-1.5.7-arm64.apk) |
| v1.5.7 tam ARM APK (elle kurulum için; GitHub) | [turan-asistan-1.5.7.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.5.7/turan-asistan-1.5.7.apk) |
| v1.5.7 Linux AppImage (x86_64, manifeste GİRMEZ) | `133GGYSgzEUqSMoX1YdBbNkpWcyddlaVl` |
| v1.5.6 arm64 APK (önceki; GitHub) | [turan-asistan-1.5.6-arm64.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.5.6/turan-asistan-1.5.6-arm64.apk) |
| v1.5.6 tam ARM APK (elle kurulum için; GitHub) | [turan-asistan-1.5.6.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.5.6/turan-asistan-1.5.6.apk) |
| v1.5.6 Linux AppImage (x86_64, manifeste GİRMEZ) | `1MbBdsHCH2BcFhTQG7pOeOauH_eovBK5i` |
| v1.5.5 arm64 APK (önceki; GitHub) | [turan-asistan-1.5.5-arm64.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.5.5/turan-asistan-1.5.5-arm64.apk) |
| v1.5.5 tam ARM APK (elle kurulum için; GitHub) | [turan-asistan-1.5.5.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.5.5/turan-asistan-1.5.5.apk) |
| v1.5.5 Linux AppImage (x86_64, manifeste GİRMEZ) | `13il3Ylbd3cIAjCoKrz7a-2iAsyLhOosa` |
| v1.5.4 arm64 APK (önceki; GitHub) | [turan-asistan-1.5.4-arm64.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.5.4/turan-asistan-1.5.4-arm64.apk) |
| v1.5.4 tam ARM APK (elle kurulum için; GitHub) | [turan-asistan-1.5.4.apk](https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.5.4/turan-asistan-1.5.4.apk) |
| v1.5.4 Linux AppImage (x86_64, manifeste GİRMEZ) | `14ZloBFeke2ZZ23A6eG9eJjrqSCFDCV1A` |
| v1.5.3 (çekildi: arm64 açılış çökmesi, TUR-9) arm64 / tam APK | GitHub release v1.5.3 / AppImage `17OLIRB4ANONKWi41yaqtftaAeUHfD7Wd` |
| v1.5.2 arm64 / tam APK / AppImage (eski) | `1mZ7lKNZ35fimi__We7wLE26tshIBzCKy` / `1Ka2xaaS6jhe2sGZs-0OfgoCM8CCsH34B` / `1g9mS6qbp1g24b5DgBIxJhzZyeo2u5nEx` |
| v1.5.1 arm64 / tam APK / AppImage (eski) | `1OPY_eGRsxMFLaXoByjSvAVv9ANMV-2z_` / `1S2ky7XjDbrdN8wLJ2lMvVaUcqeOpeQw2` / `1Iel-6smZexQJqhusoWQLYWADAEvo_OAR` |
| v1.5.0 arm64 / tam APK / AppImage (eski) | `1hsVEfQB6gPJjxXp73BKuhh3AfSPM0Nhz` / `1bgHSG2WaL7yDcZjf4p_fw9_2yIBmNtvM` / `1b1hILP9dzYesoBnu5eOLrTaVwyam8C6E` |
| v1.4.0 arm64 / tam APK (eski) | `1Ma99F6vicQAyAYJKACnj15KVeXdbCawX` / `1i7-_A-MuQfAEYFocWkhlaHzHQqplbi3J` |
| v1.3.0 arm64 / tam APK (eski) | `1ObeNskON1yng_3JDncn5gdHx8Hsp_wH_` / `17fiL82lUqWBRLpCaF6xJKUQH15hD0ThK` |

Uygulamadaki adres (app/build.gradle → `UPDATE_MANIFEST_URL`):
`https://drive.usercontent.google.com/download?id=1UwPuURLi9EZehR3Tya0xM3nF6BNi0V86&export=download&confirm=t`

## Bir kerelik ön koşul
Drive'da **“Turan Asistan Güncelleme” klasörü** → Paylaş → Genel erişim: **Bağlantıya sahip olan herkes – Görüntüleyen**.
Klasöre sonradan eklenen her dosya bu erişimi devralır; her sürümde ayrıca paylaşmak gerekmez.
(Grok Bot'un Drive bağlayıcısı “bağlantıya sahip herkes” paylaşımı yapamıyor; bu adımı Ahmet Drive'dan elle yapar.)

## Manifest biçimi
```json
{ "versionCode": 20, "versionName": "1.8.1",
  "apkUrl": "https://github.com/ahmetyildirim/turan-asistan/releases/download/v1.8.1/turan-asistan-1.8.1-arm64.apk",
  "size": 150119630, "sha256": "<apk sha256>", "sha384": "<apk sha384>",
  "notes": "• Yenilik 1\n• Yenilik 2",
  "msig": { "ed": "<ed25519 imzası, hex>", "slh": "<SLH-DSA-SHA2-256s imzası, base64>" } }
```
- Uygulama `versionCode` kendi sürümünden büyükse onay sorar, APK'yı indirir; **boyut, SHA-256, (v1.8.0+ SHA-384), paket adı, sürüm ve imza sertifikası** tutmazsa kurmaz.
- v1.8.0+ (vc≥19): manifest **Ed25519 + SLH-DSA-SHA2-256s** ile hibrit imzalanır (`tools/sign-manifest.sh`); iki imza da geçerli değilse güncelleme reddedilir. Gizli anahtarlar `/home/box/turan-keys/` (0600) altındadır, depoda yoktur, asla yazdırılmaz.
- `apkUrl` herhangi bir https adresi olabilir; varsayılan olarak GitHub'daki **arm64 (küçük) APK**.
- v1.5.3'ten beri APK'lar Drive bağlayıcısının 100 MB tavanını aşıyor; güncelleyici `apkUrl` olarak genel GitHub release varlık adresini kullanır (arm64). AppImage (~99 MB) Drive klasöründedir (manifeste girmez).

## Yeni sürüm adımları (HER sürümde hepsi)
Ön koşul: `/workspace/turan-android` içinde imza bilgisi `keystore.properties` dosyasında (git'e girmez; örnek: `keystore.properties.example`) ya da `TURAN_*` ortam değişkenlerinde. Anahtar dosyası `turan-release.keystore` da git'e girmez. **Anahtar dosyası kaybolursa güncelleme zinciri kırılır**; yedeğini sakla, parolasını kimseyle paylaşma, hiçbir dosyaya/rapora yazma.

1. Kodu değiştir. Web arayüzü kaynağı `/workspace/emir-eri-turan`; `tools/sync-web.sh` bunu depodaki `web/` klasörüne eşitler (ekran görüntüleri hariç).
2. Derle + doğrula (sürüm numarasını build.gradle'da da günceller, web'i eşitler, iki APK'yı üretir, sürüm ve sertifikayı kontrol eder):
   ```bash
   tools/release.sh X.Y.Z <versionCode>     # → /workspace/turan-asistan-X.Y.Z.apk ve -arm64.apk
   ```
   Aynı komut sonunda `tools/build-desktop.sh X.Y.Z` ile **Linux AppImage**'ı da üretir (→ `/workspace/TuranAsistan-X.Y.Z-x86_64.AppImage`, sürüm `desktop/package.json` + `preload.js`'te eşitlenir) ve xvfb ile duman testi yapıp `/workspace/turan-linux-screenshot.png` alır. Yalnız masaüstü: `tools/build-desktop.sh X.Y.Z`; atlamak için `DESKTOP=0`.
   (Elle: `./gradlew assembleRelease` ve `./gradlew assembleRelease -Parm64 -Pslim`; kontrol `aapt dump badging` ve `apksigner verify --print-certs` → sertifika `1b04bcc7…b432`.)
3. APK'ları Drive'daki “Turan Asistan Güncelleme” klasörüne yükle (Grok Bot: `UploadFile`, folderId yukarıda). Yeni APK'ların Drive kimliklerini not et ve yukarıdaki tabloya yaz. **AppImage'ı da aynı klasöre yükle** (UploadFile sınırı 100 MB; şu an ~99 MB — büyürse `desktop/package.json` → `electronLanguages`'ı daralt). AppImage `turan-guncelleme.json` manifestine **eklenmez** (manifest yalnız Android içindir).
4. Manifest metnini üret, `apkUrl`'i GitHub arm64 adresine çevir, imzala: `tools/make-manifest.sh /workspace/turan-asistan-X.Y.Z-arm64.apk X "• yenilik 1\n• yenilik 2" > /tmp/turan-guncelleme.json` sonra `tools/sign-manifest.sh /tmp/turan-guncelleme.json /workspace/turan-asistan-X.Y.Z-arm64.apk` (sha384 + msig ekler).
5. Manifesti **yerinde** güncelle (kimlik değişmez): Grok Bot → `user-Google-drive.update_file_content` (fileId `1UwPuURLi9EZehR3Tya0xM3nF6BNi0V86`, contentMimeType `application/json`). Elle: Drive'da dosyaya sağ tık → Dosya bilgileri → *Sürümleri yönet* → *Yeni sürüm yükle* (aynı kimliği korur). **Yeni bir dosya yükleyip eskisini silme** — kimlik değişir ve eski uygulamalar güncellemeyi bulamaz. Manifesti imzasız veya eksik varlıkla yayımlama.
6. Doğrula: `tools/check-update.sh` → manifest JSON, APK boyutu/SHA-256/(vc≥19 SHA-384 + hibrit imza) TAMAM, sertifika aynı.
7. GitHub'a yayınla (depo: https://github.com/ahmetyildirim/turan-asistan):
   ```bash
   tools/release.sh --publish X.Y.Z "• yenilik 1
   • yenilik 2"
   ```
   Bu adım `web/`'i eşitler, izlenen dosyalarda anahtar/APK/parola olmadığını kontrol eder, commit eder, `vX.Y.Z` etiketini atar, `main` ve etiketi push eder ve iki APK'yı + `/workspace`'teki AppImage'ı ekleyerek GitHub release oluşturur (release zaten varsa AppImage'ı `--clobber` ile yükler).
8. Eski APK'lar Drive klasöründe kalabilir ya da silinebilir (manifestte artık geçmiyorlarsa).

## Test ipuçları (emülatör)
- `-Pemu` x86_64 ve http izinli derler; `-PupdateUrl=http://10.0.2.2:8098/turan-guncelleme.json` ile yerel test sunucusuna yönlendirilir; `-Pvc=6 -Pvn=1.3.1-test` ile deneme sürümü üretilir.
- Birim testleri: `./gradlew testReleaseUnitTest -Pemu` (JUnit: Gizli Hat yeniden deneme, bulut politikası/Gizli Hat yasağı, sahte sunucuyla bulut istemcisi, X kaldırma, görev sıralama/tekrar/tekmil). Web testleri: `node tests/comm.test.js`, `node tests/intent.test.js`, `node tests/tasks.test.js` (`WEB_SRC` ile kaynak klasör; `tests/vectors/tasks.json` Java ve JS tarafının ortak test vektörleridir).
- Bulut katmanı testi: `CloudClient` yalnız `localhost/127.0.0.1` için http'ye izin verir; emülatörde `adb reverse tcp:18080 tcp:18080` ile yerel sahte OpenAI sunucusu kullanılabilir.
- `-Pemu -Pslim` R8'li derlemeyi emülatörde denemeye yarar (PdfBox/WorkManager kuralları için).
- Uygulama günde en fazla bir kez otomatik kontrol eder (“Daha sonra” denen sürüm 3 gün sessiz kalır); Ayarlar → *Güncellemeleri kontrol et* her zaman hemen kontrol eder.

## Gizli Hat (v1.5.0+) notları
- Tor: `app/libs/tor-android-0.4.9.17-j17.aar`. Maven'deki orijinal AAR (sha1 Maven ile aynı, Guardian PGP imzası doğrulandı) Java 24 sınıf dosyası içerir; D8 bunu okuyamadığı için `tools/retarget-tor-aar.py` ile 6 sınıfın sürüm baytı 61'e (Java 17) çekildi (yalnızca NestHost/NestMembers ve lambda kullanıyorlar; davranış değişmez). Tor güncellenirse: yeni AAR'ı indir, imzasını doğrula, aynı betikle dönüştür, build.gradle'daki dosya adını değiştir.
- AAR'ın minCompileSdk=37 metadata kontrolü build.gradle'da kapatıldı (`check*AarMetadata`).
- `-PgzTestShots`: YALNIZ TEST. Gizli Hat ekranındaki FLAG_SECURE'u kapatır (emülatör ekran görüntüsü için) ve `GZDBG` logcat satırlarını açar. **Sürüm derlemesinde asla kullanma.** Sürümde Gizli Hat hiçbir log yazmaz.
- İki cihazlı test: `turan` + `turan2` AVD'leri (emulator-5554/5556), ikisi de gerçek Tor ağına bağlanır. `adb root` (google_apis imajı) ile `kill -3` iş parçacığı dökümü alınabilir.

## Linux masaüstü (AppImage) notları
- `desktop/build/` adı kutu yenilenince silinen klasör adlarındandır; `desktop/build/icon.png` git'te durur (`git checkout -- desktop/build/icon.png`), `release.sh` commit öncesi bunu kendisi geri yükler.
- Masaüstünde bulut komut katmanı, uygulama kilidi, tekmil PDF'i ve hassas bölge yoktur (Ayarlar'da “Linux sürümünde desteklenmiyor” notu). X özeti 1.5.1'de her iki sürümden de kaldırıldı. Acil/Önemli matrisi (1.5.2) masaüstünde de vardır (kadran değişimi fareyle sürükle-bırak ya da ⇄).
- Kaynak `desktop/` (Electron + electron-builder). Web arayüzü derlemede `web/` → `desktop/app-web/` kopyalanır; `app://turan/` şemasıyla sunulur. `node_modules/`, `dist/`, `app-web/` git'e girmez.
- Preload yalnız `window.TuranDesktop = {platform, version}` verir; Android köprüsü (`TuranNative`) yoktur. Web arayüzü `html.desktop` sınıfıyla Android'e özgü bölümleri gizler, “Linux sürümünde desteklenmiyor” notunu gösterir (web kaynağında `D`/`NA` değişkenleri, `.desktop-only`/`.desktop-hide` sınıfları).
- Kutuda FUSE yoktur: test `APPIMAGE_EXTRACT_AND_RUN=1 xvfb-run -a … --no-sandbox` ile yapılır. `TURAN_SCREENSHOT=/yol.png TURAN_QUIT=1` ortam değişkenleri ekran görüntüsü alıp çıkar; `TURAN_DEBUG=1` tüm web konsolunu yazar (hatalar her zaman yazılır).
- İmza yoktur (AppImage imzası gerekmez); güncelleyici yoktur.

## 1.8.1 notu (cüzdan ANA AĞ, GERÇEK PARA; t111u / t114u)
- Gizli cüzdan artık yalnız ana ağlarda çalışır: Bitcoin, Monero, Ethereum L1 (chainId 1), Solana mainnet-beta (Phantom yolu). Test ağları (stagenet, testnet/signet, Sepolia) ve L2 (Arbitrum, X Layer) kaldırıldı. Göç: eski test bakiyeleri/geçmişi ve kişilerin test adresleri silinir; tohum ve PIN aynı kalır.
- Onay ekranı ağ, tam adres, tutar, ücret ve toplamı gösterir. Adres sağlamaları ve ücret üst sınırları vardır. Geri yüklemede Monero tarama başlangıcı (yükseklik veya tarih; boş = 3.700.000; yeni cüzdan 3.800.000) girilebilir.
- Denetim: `docs/guvenlik-denetimi-1.8.1.md` — kritik/yüksek yok; A-1 (SOL belirsiz gönderim) ve A-2 (ETH bakiye/gaz sırası) düzeltildi. 1.8.0 PQ ve diğer sertleştirmeler duruyor.
- Manifest 1.8.1 / vc 20, `apkUrl` GitHub v1.8.1 arm64; `check-update.sh` sha256+sha384+imza+sertifika geçti (`ed25519=true slhdsa=true`). AppImage Drive `1Cy_y5od1N0kcUExh5wUQfnkxrqP1I7e7` (anonim indirme sha256 doğrulandı). APK'lar bu adımda Drive'a yüklenmedi.

## 1.8.0 notu (kuantum direnci + denetim, t109u)
- Hibrit PQ: X25519+ML-KEM-768, Ed25519+ML-DSA-65, manifest Ed25519+SLH-DSA-SHA2-256s, Argon2id, oturum içi anahtar yenileme, indirgeme koruması. Kütüphane: BouncyCastle 1.87. Ayrıntı: `docs/guvenlik-denetimi-1.8.0.md`.
- **K-1 (KRİTİK, 1.7.0):** Yakın muhabere sıfır anahtarla şifreleniyordu; düzeltildi. 1.7.0 kullanıcıları hemen güncellemeli.
- Manifest 1.8.0 / vc 19, `apkUrl` GitHub v1.8.0 arm64; `check-update.sh` sha256+sha384+imza+sertifika geçti (`ed25519=true slhdsa=true`). AppImage Drive `1Ezv3KXagUlGq6BlwRPtFcQK9G6ML-pj6` (anonim indirme sha256 doğrulandı). APK'lar bu adımda Drive'a yüklenmedi.
- Cüzdan bu sürümde **YALNIZ TEST AĞI** idi (1.8.1'de ana ağa alındı).

## 1.5.4 notu (TUR-9)
- 1.5.3 arm64 APK'sı `-Pslim` (R8) ile derlendiğinde sherpa-onnx sınıfları yeniden adlandırıldı; yerel kod `OfflineTtsModelConfig`'i bulamayıp açılışta SIGABRT verdi. Tam APK etkilenmedi.
- `proguard-rules.pro` sherpa-onnx/Vosk/JNA'yı korur; `tools/release.sh` bu sınıflar APK'da yoksa sürüm çıkarmaz. `-Pslim` derlemeyi öykünücüde (`-Pemu -Pslim`) denemeden yayınlama.

## 1.5.5 notu (TUR-10)
- 1.5.4’te uyanma sözcüğü servisi uygulama yeniden açılınca veya süreç öldükten sonra kendiliğinden kurulmuyordu; `MainActivity.onResume` artık `WakeWordService.sync()` çağırır.
- Uyanma izni `REQ_WAKEMIC` ile istenir; verildiğinde uygulama içi dinleme başlamaz, “uygulama dinliyor” takılmaz.

## 1.5.6 notu (TUR-11)
- Sebep: `TuranTts.play()` AudioTrack tamponunu yazıp hemen `stop()+release()` çağırıyordu; ses ~0,14 sn çalıp kesiliyordu. Artık `getPlaybackHeadPosition` toplam kareye varana dek beklenir.
- Askerî sesli yanıtlar, kural tabanlı kısa sohbet (`TuranIntent.SmallTalk`), TTS yedek bip+bildirim, konuşurken mikrofon durur.
- Web kaynağı gerçeği `/workspace/emir-eri-turan`; `tools/sync-web.sh` `web/` klasörünü onunla ezer — web değişikliklerini orada da yap.

## 1.5.7 notu (TUR-12)
- İsteğe bağlı çevrimdışı sohbet/planlama modeli (llama.cpp JNI, `libturan_llm.so`, yalnız arm64-v8a; ARMv8.2 dotprod gerekir). Model APK'da yok; Ayarlar'dan Hugging Face'ten indirilir (SHA-256 doğrulamalı).
- Derlemeden önce `tools/fetch-llama-cpp.sh` (llama.cpp b12904 → voice-cache/). release.sh koruması LlamaBridge sınıfını/yöntemlerini ve `lib/arm64-v8a/libturan_llm.so` dosyasını denetler.
- Manifest: 1.5.7 / vc 14 → GitHub v1.5.7 arm64 varlığı; check-update.sh geçti.
