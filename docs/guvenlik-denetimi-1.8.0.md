# Turan Asistan 1.8.0 — Güvenlik Denetimi ve Kuantum Direnci Raporu

Tarih: 6 Aralık 2026 · Taban: v1.7.0 · Hedef: v1.8.0 (vc19)
Tehdit modeli: yüksek gizlilik dereceli; devlet düzeyinde ağ gözlemcisi, trafiği bugün kaydedip yarın kuantum bilgisayarla çözmeye çalışan saldırgan ("şimdi topla, sonra çöz"), cihaza el koyma, kötü niyetli kişi/eş, tedarik zinciri saldırısı.

## 1. Yöntem
- Otomatik tarama: gitleaks (gizli anahtar sızıntısı), semgrep (statik analiz), Android lint (release), OSV (Maven bağımlılıkları, 84 adet), npm audit + osv-scanner (masaüstü), bağımlılık ağacı (deps.txt).
- Elle inceleme: ayrıştırıcılar (kurye paketi, KAPI daveti, DEVİR QR, Yakın işareti, manifest, cüzdan ve denetim mesajları, el sıkışma), kripto kullanımı (nonce/IV, sabit zamanlı karşılaştırma, rastgele sayı üreteci, anahtar ömrü), JNI, WebView köprüleri, intent ve dışa açık bileşenler, FileProvider, günlükler, pano, ekran görüntüsü/son uygulamalar, yedekleme, bildirim içeriği, anahtarların bellekte silinmesi, Tor zorunluluğu, güncelleme kanalı, tedarik zinciri.
- Bulanıklaştırma (fuzz): GizliFuzzTest — her ayrıştırıcıya 1.500 (sürüm derlemesi), bir kez 10.000 rastgele bozulmuş girdi; beklenmeyen istisna yok, imzası bozulmuş hiçbir paket kabul edilmedi.

## 2. Bulgular

| Kimlik | Önem | Başlık | Durum |
|---|---|---|---|
| K-1 | KRİTİK | Yakın muhabere oturumu sıfır anahtarla şifreleniyordu | DÜZELTİLDİ |
| Y-1 | YÜKSEK | Kuantum sonrası koruma yok (şimdi topla, sonra çöz) | DÜZELTİLDİ (hibrit) |
| Y-2 | YÜKSEK | Güncelleme manifesti imzasızdı | DÜZELTİLDİ |
| O-1 | ORTA | BouncyCastle 1.72 (10 bilinen açık, GHSA) | DÜZELTİLDİ (1.87) |
| O-2 | ORTA | PIN türetme PBKDF2 (GPU ile kaba kuvvete açık) | DÜZELTİLDİ (Argon2id) |
| O-3 | ORTA | Monero cüzdan dosyaları Android yedeğine giriyordu | DÜZELTİLDİ |
| D-1 | DÜŞÜK | Gizli Hat WebView'inde file:// erişimi açıktı | DÜZELTİLDİ |
| D-2 | DÜŞÜK | Mesaj kopyalama "hassas" işaretsiz, kilitliyken de çalışıyordu | DÜZELTİLDİ |
| D-3 | DÜŞÜK | Oturum içinde ileri gizlilik (anahtar yenileme) yoktu | DÜZELTİLDİ (ratchet) |
| D-4 | DÜŞÜK | Android 9'da uygulama kilidi biyometrisi çöküyordu | DÜZELTİLDİ |
| D-5 | DÜŞÜK | Android 7'de sesli model dosyası okuma çöküyordu | DÜZELTİLDİ |
| D-6 | DÜŞÜK | Yerel üçüncü taraf ikililer (libmonerujo) sürümde doğrulanmıyordu | DÜZELTİLDİ |
| D-7 | DÜŞÜK | Masaüstü derleme araçlarında 25 bilinen açık (tar, minimatch, glob) | KABUL (yalnız derleme zamanı) |
| B-1 | BİLGİ | semgrep: 5 şifresiz soket uyarısı | YANLIŞ POZİTİF |
| B-2 | BİLGİ | lint: TrustAllX509TrustManager (bcpkix içinde) | YANLIŞ POZİTİF |

### K-1 — KRİTİK: Yakın muhabere sıfır anahtar
- Açıklama: 1.7.0'da `yakinSession`, oturum anahtarlarını (`r.tx/r.rx`) güvenlik için sildi; ancak `Aead` aynı diziye referans tuttuğundan Yakın oturumları tamamen sıfırlardan oluşan bir anahtarla şifrelendi.
- Etki: Yakın (Wi-Fi/yerel ağ) muhabere trafiğini kaydeden herkes içeriği çözebilir ve sahte çerçeve üretebilirdi. Tor üzerinden normal Gizli Hat oturumları etkilenmedi.
- Düzeltme: `Aead` anahtarın kopyasını alır; çağıranın silmesi oturumu bozmaz. Oturum kapanınca kopya da silinir.
- Test: `GizliPQTest.ratchetVeAnahtarKopyasi` (anahtar silindikten sonra şifreli metnin sıfır anahtarla açılamadığını doğrular), `GizliYakinTest`.
- Öneri: 1.7.0 kullanıcıları hemen 1.8.0'a güncellemeli; 1.7.0 ile Yakın üzerinden yapılmış yazışmalar ifşa olmuş sayılmalı.

### Y-1 — YÜKSEK: Kuantum sonrası koruma yok
- Açıklama: Tüm anahtar anlaşması X25519, imzalar Ed25519 idi. Bugün kaydedilen trafik, yeterli büyüklükte bir kuantum bilgisayarla ileride çözülebilir.
- Düzeltme: Bölüm 3'teki hibrit tasarım. Test: `GizliPQTest` (11 test, iki kimlik arasında yerel soket üzerinde tam v2 el sıkışma dahil), `GizliFuzzTest`.

### Y-2 — YÜKSEK: İmzasız güncelleme manifesti
- Açıklama: Uygulama, Drive'daki `turan-guncelleme.json` dosyasına ve içindeki sha256'ya güveniyordu; Drive hesabı veya bağlantı ele geçirilirse sahte APK önerilebilirdi (APK imza sertifikası Android tarafından yine denetlenir, ancak bu tek savunma hattıydı).
- Düzeltme: Manifest Ed25519 + SLH-DSA-SHA2-256s ile hibrit imzalanır; ileti `TURANMAN1|vc|vn|apkUrl|boyut|sha256|sha384|sha384(notlar)`. Daha yeni bir sürüm ancak iki imza da geçerliyse önerilir; indirilen APK ayrıca SHA-384 ile doğrulanır. Özel anahtarlar depo dışında, çevrimdışı tutulur.
- Test: `ManifestSigTest` (2), `GizliFuzzTest.davetDevirIsaretManifest`, `tools/check-update.sh` (vc≥19 için imza + sha384 doğrular).

### O-1 — ORTA: BouncyCastle 1.72
- 1.72 sürümü (pdfbox-android üzerinden geçişli) OSV'de 10 kayıtlı açık içeriyordu ve 1.7.0'da yer alıyordu. 1.87'ye yükseltildi; release.sh APK'da tek BC sürümü olduğunu doğrular. OSV yeniden tarama: 0 açık.

### O-2 — ORTA: PBKDF2 PIN
- Gizli Hat PIN'i ve cüzdan kasası PBKDF2 ile korunuyordu; ele geçirilen cihazda GPU ile kısa PIN'ler hızla denenebilir. Argon2id (32 MiB, 3 geçiş, 1 şerit) ile değiştirildi; doğru PIN girildiğinde eski biçim otomatik yükseltilir (cüzdanda biyometri yeniden açılmalı). Test: `CuzdanCekirdekTest`, `GizliPQTest`.

### O-3 — ORTA: Cüzdan dosyaları yedekte
- wallet2 dosyaları `files/cuzdan` altındaydı; Android bulut yedeği/cihaz aktarımı bunları alabiliyordu (şifreli, ama cüzdanın varlığı bile yüksek tehditte bilgi sızıntısıdır). Artık `no_backup/cuzdan` altında; eski dosyalar ilk kullanımda taşınır; yedek kuralları eski konumu da dışlar. Test: `DenetimKurallariTest.o3_cuzdanDosyalariYedegeGirmez`.

### D-1 … D-6
- D-1: Gizli Hat WebView'i `setAllowFileAccess(false)`, `setAllowContentAccess(false)`; ağ yüklemesi zaten kapalı. Olası bir betik enjeksiyonunda uygulama dosyalarına file:// ile erişim engellenir. Test: `DenetimKurallariTest.d1_…`.
- D-2: Mesaj kopyalama artık kilitliyken yapılamaz, Android 13+ pano önizlemesi/klavye geçmişi için "hassas" işaretlenir, 30 sn sonra pano temizlenir. Test: `d2_…`.
- D-3: PQ oturumlarında her 256 çerçevede HKDF-SHA384 ile anahtar yenileme; eski anahtar silinir. Test: `GizliPQTest.ratchetVeAnahtarKopyasi`.
- D-4/D-5: lint NewApi hataları (Android 9 biyometri, Android 7 dosya okuma) — kilit/erişilebilirlik çökmesi. Test: `d4d5_apiSeviyeleri`.
- D-6: libmonerujo.so ve libc++_shared.so artık AGP tarafından değiştirilmeden paketlenir; release.sh APK içindeki sha256'yı third_party/monerujo/NOTICE.md sabitleriyle karşılaştırır, uyuşmazsa yayını durdurur.

### D-7 — KABUL: Masaüstü derleme bağımlılıkları
- electron-builder'ın derleme zamanı bağımlılıklarında 25 kayıt (tar ×20, minimatch ×4, glob ×1). Çalışma zamanı bağımlılığı yok (npm audit --omit=dev: 0). Saldırı yüzeyi yalnız derleme makinesi; güvenilmeyen arşiv işlenmez. Sonraki sürümde electron-builder yükseltilecek.

### Yanlış pozitifler
- B-1 semgrep: CuzdanAg:40, GizliDevirRun:55/109, GizliNet:428/779 — Tor SOCKS bağlantısı (Tor kendi şifrelemesini yapar) veya kendi hibrit AEAD'imizle şifrelenen yerel TCP.
- B-2 lint TrustAllX509TrustManager: bcpkix içindeki örnek sınıf, uygulamada kullanılmaz.
- lint NewApi (GizliActivity 187/189/655, GizliCall 213 izin): çalışma zamanı sürüm/izin denetimiyle korunuyor.

### Sorunsuz bulunan alanlar
Bildirimler yalnız genel başlık içerir ve kilit ekranında gizlidir; Gizli Hat ekranı FLAG_SECURE + son uygulamalar önizlemesi kapalı; sürüm derlemesinde günlük (Log) çağrısı yok (`dlog` GZ_SECURE ile kapalı), WebView hata ayıklama kapalı; FileProvider ve alıcılar dışa kapalı; Gizli Hat verileri `no_backup` altında ve SQLite şifreli anahtarlar Keystore ile sarılı; nonce'lar SecureRandom / sayaç; MAC ve PIN karşılaştırmaları sabit zamanlı; sürümde açık metin trafiği kapalı (`usesCleartextTraffic=false`); Gizli Hat ve cüzdan ağı yalnız Tor; gitleaks sızıntı bulmadı.

## 3. Kuantum direnci — "şimdi topla, sonra çöz"
Saldırgan bugün şifreli trafiği kaydedip, ileride kuantum bilgisayarla klasik anahtar anlaşmasını (X25519) kırarak çözmeyi hedefler. 1.8.0'da buna karşı:

- Kütüphane: yalnız test edilmiş BouncyCastle 1.87 (FIPS 203 ML-KEM, FIPS 204 ML-DSA, FIPS 205 SLH-DSA, Argon2). Kendi PQ kodu yazılmadı.
- Her şey HİBRİT: klasik + PQ birlikte; biri kırılsa bile diğeri korur. Asla yalnız PQ.
- Anahtar anlaşması: X25519 + ML-KEM-768, HKDF-SHA384 ile birleştirilir. Uygulandığı yerler: Gizli Hat el sıkışması, Yakın muhabere, DEVİR (telefon taşıma), kurye (çevrimdışı paket), KAPI davetleri.
- İmzalar: Ed25519 + ML-DSA-65; karşı taraf PQ yetenekliyse İKİ imza da zorunlu. Mesajlar, denetim/emir mesajları, grup duyuruları, cüzdan mesajları (adres/ödeme/istek), ödeme kanıtları.
- Uzun ömürlü güncelleme anahtarı: Ed25519 + SLH-DSA-SHA2-256s (yalnız karma fonksiyonlarına dayanır; en muhafazakâr seçim).
- İndirgeme koruması: el sıkışma döküm karması (SHA-384) oturum anahtarına bağlanır; PQ olduğu bilinen bir kişiden v1 gelirse reddedilir ve uyarı gösterilir. Eski sürüm kişilerle bağlantı sessizce değil, "⚠ kuantum korumasız" uyarısıyla kurulur.
- İleri gizlilik: oturum başına geçici anahtarlar + 256 çerçevede bir anahtar yenileme.
- Durağan veri: AES-256-GCM, 256-bit anahtarlar; PIN'ler Argon2id; uzun ömürlü karmalar SHA-384. SHA-1 ve 128-bit anahtar yok.
- Güvenlik numarası: kişi ekranında PQ parmak izi de gösterilir.

Bu sayede bugün kaydedilen Gizli Hat, Yakın, kurye, DEVİR ve KAPI trafiği, X25519 kırılsa bile ML-KEM-768 kırılmadıkça çözülemez.

PQ yapılamayanlar (belgelenmiştir):
- Tor bağlantısı ve onion istemci yetkilendirmesi (X25519) klasiktir; Tor Projesi PQ'ya geçene kadar Tor katmanı "şimdi topla" riskine açıktır — ancak içerik ayrıca bizim hibrit PQ katmanımızla şifrelidir, açığa çıkabilecek olan yalnız üst veridir.
- Zincir üstü imzalar (Bitcoin/Ethereum ECDSA/Schnorr, Monero ed25519): blok zinciri protokolüne bağlıdır, uygulamada değiştirilemez.
- APK imza sertifikası (RSA): Android platformu PQ APK imzasını desteklemiyor; manifestin hibrit imzası ek katmandır.
- Yakın işaret etiketleri (yalnız üst veri) klasik kalır.
- Yalnız kimlik numarasıyla eklenen kişide ilk bağlantı TOFU'dur (ilk görüşte güven); güvenlik numarası karşılaştırılmalı.
- Alıcının KEM anahtarı bilinmiyorsa kurye paketi v1 (klasik) gider ve uyarı gösterilir.

## 4. Gerileme testleri
- JUnit: 190 test, 3 entegrasyon testi (regtest/anvil/monerod gerektirir) atlandı, 0 hata. Yeni: GizliPQTest 11, ManifestSigTest 2, GizliFuzzTest 4, DenetimKurallariTest 4.
- Node (web arayüzü): 6/6 dosya geçti. Sahte köprüyle arayüz (headless Chrome): 11/11.
- TCG emülatör (Android 11, x86_64): 1.7.0 üzerine 1.8.0 yükseltmesi, Gizli PIN'in Argon2id'ye yükseltilmesi, D-1 (file:// engeli), cüzdan GZK2 kasa, yanlış PIN reddi, TEST AĞI uyarısı, çökme yok: 14/14. O-3 taşıma senaryosu (1.7.0 düzeninde wallet2 dosyaları): 6/6.
- APK gizli anahtar taraması (gitleaks; assets/res/dex): sızıntı yok. (apkleaks/MobSF kurulmadı; yerine bu tarama yapıldı.)

## 5. Kalan ve kabul edilen riskler
- Cüzdan YALNIZ TESTNET; ana ağ derleme dışı. Monero gönderimi gerçek ağda test edilmedi.
- İki fiziksel telefonla Yakın ve DEVİR denenmedi (birim testleri + yerel soket ile doğrulandı).
- Argon2id (32 MiB) eski/zayıf telefonlarda kilit açmayı birkaç saniye yavaşlatabilir.
- Monero matematiğinde BigInteger kullanımı sabit zamanlı değildir (yerel yan kanal; 1.7.0'dan kabul).
- DEVİR v2 her iki telefonun 1.8.0 olmasını ister.
- Ana uygulamanın güncelleme denetimi Tor'suz (GitHub/Drive) yapılır; ağ gözlemcisi uygulamanın kullanıldığını görebilir.
- 1.7.0 raporundaki kabul edilen riskler geçerliliğini korur.

## 6. Test edilmeyenler
Gerçek iki cihaz arası Yakın/DEVİR; ana ağ cüzdan; gerçek Monero gönderimi; ARM telefon üzerinde Argon2 süresi (emülatörde Gizli PIN ilk yükseltmesi ~16–22 sn, cüzdan açılışı ~4 sn — yazılım öykünmesi, gerçek telefonda çok daha hızlı beklenir); MobSF/apkleaks tam analiz; emülatörde kişi olmadığından PQ parmak izi ekranı yalnız birim testiyle doğrulandı.
