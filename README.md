# Turan Asistan

**Turan Asistan**, askerî üslupla konuşan (“Komutanım”, “Arz ederim”) kişisel bir Android asistanıdır: iş takibi, hatırlatma, belge/PDF arşivi tarama, **çevrimdışı Türkçe sesli/yazılı komut katmanı** (isteğe bağlı bulut katmanı), tekmil raporu (PDF), tekrarlayan görevler, uygulama kilidi, hassas bölge modu, arama/mesaj/WhatsApp kısayolları ve Tor üzerinden çalışan, numarasız ve hesapsız **Gizli Hat** iletişimi.

Arayüz tamamen Türkçedir. Uygulama WebView içinde çalışan bir web arayüzü (`web/`) ile yerel Android kodundan (`app/`) oluşur. Aynı web arayüzünün Linux masaüstü sürümü (AppImage) `desktop/` klasöründedir.

## İndir / kur

Resmî, imzalı APK'lar Google Drive klasöründedir:
**https://drive.google.com/drive/folders/12c3jsyDZ0yDZmKi7YlxpWyNSr-1-Sot3**

- `turan-asistan-X.Y.Z-arm64.apk` — güncel telefonlar (arm64) için küçük APK; uygulama içi güncelleyici bunu indirir.
- `turan-asistan-X.Y.Z.apk` — arm64 + armv7 (eski telefonlar dahil) tam APK.

## Linux kurulum (masaüstü, AppImage)

v1.5.0'dan itibaren aynı web arayüzü Linux masaüstünde de çalışır (Electron, x86_64). `TuranAsistan-X.Y.Z-x86_64.AppImage` dosyasını Drive klasöründen ya da GitHub **Releases** sayfasından indirin, sonra:

```bash
chmod +x TuranAsistan-1.5.2-x86_64.AppImage
./TuranAsistan-1.5.2-x86_64.AppImage
```

- AppImage FUSE 2 ister. Ubuntu 22.04+: `sudo apt install libfuse2` (24.04: `libfuse2t64`). FUSE kurulamıyorsa: `APPIMAGE_EXTRACT_AND_RUN=1 ./TuranAsistan-1.5.2-x86_64.AppImage`
- Sandbox hatası verirse (bazı dağıtımlarda kullanıcı ad alanları kapalıdır) `--no-sandbox` ile başlatın.
- Veriler yalnızca bu bilgisayarda saklanır: `~/.config/Turan Asistan`. Telefondan veri taşımak için Ayarlar → Yedek (dışa/içe aktar).

**Linux'ta çalışan:** iş takibi, notlar, ekler, öncelik (Acil/Normal)/son tarih/hatırlatma, süresi yaklaşan/geçen işlerin üste sıralanması, tekrarlayan görevler, arz ve not alma programı, Turan ile yazılı komutlar, internette araştırma, kapananlar, yedekleme, takvime ekleme (.ics) ve masaüstü bildirimleri (uygulama açıkken).

**Linux sürümünde desteklenmiyor:** WhatsApp otomatik gönderme, telefon araması/SMS, Gizli Hat (Tor), arşiv tarama (PDF/OCR), yapay zekâ ile analiz, bulut komut katmanı, tekmil raporu PDF'i, uygulama kilidi (biyometrik/PIN), hassas bölge modu, Android güncelleyici (Drive APK), hızlı erişim kutucukları ve sesle not alma/sesli komut (konuşma tanıma). Uygulama içinde bu bölümler gizlenir ve “Linux sürümünde desteklenmiyor” notu gösterilir. Sesli okuma, sistemde Türkçe ses (speech-dispatcher) varsa çalışır. Masaüstü sürümünün kendi güncelleyicisi yoktur; yeni sürümü indirip eskisinin yerine koyun.

Kaynaktan derleme (Node.js 20+): `tools/build-desktop.sh 1.5.2` ya da `cd desktop && npm ci && npm run dist` → `desktop/dist/`.

Aynı APK'lar GitHub **Releases** sayfasında da yayınlanır. Kurulumda Android “Bilinmeyen uygulamaları yükle” iznini ister. En düşük Android sürümü: 7.0 (API 24).

## Sürümlere göre özellikler

### 1.5.2 — Acil/Önemli (Eisenhower) matrisi
- **Matris görünümü:** Açık işler dört kadranda: **1) Acil ve Önemli — Derhal**, **2) Önemli — Planla**, **3) Acil — Devret / Hızlı bitir**, **4) Ne acil ne önemli — Sonraya**. Açık işler ekranındaki “☰ Liste / ▦ Acil/Önemli matrisi” düğmesiyle ya da çevrimdışı sesli/yazılı komutla (“Turan, matrisi göster”, “listeye dön”) açılır; seçim hatırlanır. Filtreler ve arama matriste de geçerlidir.
- **Acil:** Öncelik “Acil” ya da son tarihi geçmiş / en geç 2 gün içinde (listedeki “Yaklaşıyor” kuralıyla aynı).
- **Önemli (tasarım kararı):** Görevlere isteğe bağlı bir “Önemli” alanı eklendi (Otomatik / ⭐ Önemli / Önemli değil). Elle seçilmemişse önem **türetilir**: Acil öncelikli ya da son tarihli işler önemli sayılır. Eski kayıtlara dokunulmaz (veri taşıma yok); alan yalnızca siz bir görevi düzenleyince ya da kadranını değiştirince yazılır; eski sürümler bu alanı yok sayar. Sesle: “önemli olarak bütçe planı görevini ekle”.
- **Dokun ve taşı:** Göreve dokununca düzenleme açılır; ⇄ ile (masaüstünde fareyle sürükle-bırak ile de) başka kadrana taşınır, “Geri al” ile birebir geri döner. Taşıma önemi ve Acil önceliğini ayarlar; son tarihi yakın/geçmiş bir iş “acil olmayan” kadrana taşınamaz (son tarih sessizce değiştirilmez, açıklama gösterilir).
- **Gizlilik:** Matris yalnız cihazda hesaplanır; bulut komut katmanının bağlamına ve araçlarına girmez (testle denetlenir), komut her zaman çevrimdışı çözülür ve Hassas bölge modunda da çalışır. Android ve Linux'ta aynı.

### 1.5.1 — Komut katmanı, tekmil, kilit, hassas bölge; Gizli Hat iyileştirmeleri
- **Çevrimdışı Türkçe komut katmanı:** Konuşma tanıma ve sesli okuma uygulamanın kendi cihaz üstü motorudur (**Vosk** Türkçe STT + **Piper Fettah** TTS); Google konuşma hizmeti kullanılmaz, ağ gerekmez. Komutlar kural + bulanık eşleştirme + küçük bir sınıflandırıcı ile **tamamen telefonda** çözülür: görev kaydet/ekle (tarih, detay, öncelik, tekrar), görev kapat (bulanık eşleşme; birden çok aday varsa sorar), not al, listele/oku, ayar değiştir, konuşma hızı, hatırlatıcı kur, tekmil raporu, hassas bölge aç/kapat. Örnek: “Turan, şu görevi kaydet”, “daha yavaş konuş”, “toner sayımını tamamladık kapat”, “gizli hattı aç”. Komut penceresinde eller serbest dinleme (ilk komuttan sonra “Turan” ile başlatılır, “Turan dur” ile biter) durur. Ayrıca Ayarlar’dan (varsayılan **kapalı**) ekran açıkken sürekli **uyanma sözcüğü** açılabilir: “Turan” / “Hey Turan” deyince “emret komutanım, dinliyorum” der, ardından “kaydet” (isteğe bağlı acil/önemli) kaydeder, “iptal” vazgeçer. Hassas bölgede, ekran kapalıyken ve görüşmede bu sürekli dinleme durur.
- **Bulut komut katmanı (isteğe bağlı, varsayılan KAPALI):** OpenAI uyumlu uç nokta, *function calling* ile aynı eylemlere eşlenir. Uç nokta/model/anahtar Ayarlar'dan girilir; anahtar Android Keystore ile şifreli saklanır, depoda asla yoktur. Bulut yanıt vermezse çevrimdışı katmana dönülür; buluta giden her istek ☁️ ile açıkça gösterilir.
- **Tekmil raporu:** Bugünün ya da bu haftanın açık/kapanan işleri (tarih, konu, detay, durum, açılış/kapanış) tek dokunuşla “Emir eri Turan tekmil raporu” başlıklı PDF olarak paylaşılır ya da İndirilenler'e kaydedilir. Gizli Hat verisi içermez.
- **Öncelik ve son tarih:** Acil/Normal ve son tarih; süresi geçen/yaklaşan işler listenin ve sabah arzının en üstünde, rozetli.
- **Tekrarlayan görevler:** Günlük/haftalık/aylık; kapatılınca ya da dönem gelince sıradaki otomatik açılır (“her pazartesi”, “her ayın 15'i” gibi sesli komutlarla da).
- **Uygulama kilidi (varsayılan kapalı):** Açılışta ve arka plandan ayarlanabilir süre sonra dönüşte biyometrik ya da cihaz PIN'i. Kilitliyken içerik ne ekranda ne erişilebilirlik ağacında görünür; son uygulamalar önizlemesi gizlenir (Android 13+).
- **Hassas bölge modu:** Ayarlar, sesli komut (“hassas bölge modunu aç/kapat”) ya da hızlı ayar kutucuğu ile tek dokunuş. Bulut katmanını, yapay zekâ analizini/araştırmayı, kamerayı ve ağ tabanlı konuşma tanımayı kapatır; yalnız çevrimdışı komutlar kalır. Açıkken kalıcı bildirim ve uygulama içi şerit gösterilir.
- **Gizli Hat:** Otomatik devre değişimi bağlantıyı koparmadan (make-before-break), ölü bağlantının hızlı tespiti ve yeniden gönderim, ağ değişince/ön plana gelince hızlı yeniden bağlanma (rastgele gecikmeli geri çekilme), onion tanımlayıcılarının önceden alınması, panik silmede Tor veri klasörünün de silinmesi, pil kısıtlaması uyarısı.
- **Kaldırılan:** X (Twitter) zaman tüneli özeti tamamen kaldırıldı. Güncellemede telefonda kalmış X oturum çerezleri ve site verileri bir kez silinir (görevler ve diğer veriler korunur).

### 1.5 — Gizli Hat (Tor)
- **Numarasız, e-postasız kimlik:** Telefonda üretilen Ed25519 anahtarından türetilen `0x…` kimlik (aynı anahtardan Tor v3 onion adresi). Kopyala / paylaş / QR; kişi eklemek için kimliği yapıştırın ya da QR okutun.
- **Yalnızca Tor:** Gömülü Tor (Guardian Project tor-android). Tüm Gizli Hat trafiği Tor'dan geçer; Tor yoksa bağlantı kurulmaz (açık internete geri dönüş yok). Her telefon kendi onion hizmetini yayınlar; sunucu yoktur.
- **Sohbette Tor röleleri:** Sağ üstte devre; dokununca röle takma adları, ülkeleri ve IP'leri. Varsayılan **10 dakikada bir** otomatik, istenirse **“Anlık değiştir”** ile devre değişimi.
- **Uçtan uca şifreleme:** Tor'un üstüne ayrıca X25519 + ChaCha20-Poly1305, her oturumda yeni anahtar (oturum bazlı ileri gizlilik); güvenlik numarası ile karşı tarafı doğrulama.
- İletildi/okundu bilgisi, çevrimdışı kuyruk (iki taraf aynı anda çevrimiçi olunca iletilir), kaybolan mesajlar, dosya/fotoğraf (fotoğraflarda EXIF/konum silinir).
- **Tor üzerinden sesli arama** (Opus; 1–3 sn gecikme olabilir). Görüntülü arama yoktur.
- PIN / biyometrik kilit, şifreli yerel veritabanı (Android Keystore), ekran görüntüsü engeli, panik silme, pano otomatik temizleme, öğrenmeyen klavye modu. Analitik, FCM ya da Google hizmeti kullanılmaz; rehbere erişmez.

### 1.4 — Arşiv tarama, sesli komut, WhatsApp
- **Arşiv tarama:** PDF arşivleri oluşturun; taranmış sayfalar dahil (OCR) tüm sayfalar dizinlenir, sorulara sayfa numarasıyla kaynak gösterilerek cevap verilir.
- **Sesli komutlar:** iş ekleme/kapatma, hatırlatma, araştırma, “gizli hattı aç” vb.
- **Arama, SMS ve WhatsApp komutları:** “Mehmet'i ara”, “Ayşe'ye yola çıktığımı söyle”, “Ali'ye WhatsApp'tan … yaz”. (İsteğe bağlı erişilebilirlik hizmetiyle otomatik gönderim.)
- (1.4'teki X zaman tüneli özeti 1.5.1'de kaldırıldı.)

### 1.3 — Drive üzerinden güncelleme
- Uygulama, Drive'daki sabit kimlikli `turan-guncelleme.json` manifestini kontrol eder; yeni sürümü indirir ve **boyut, SHA-256, paket adı, sürüm ve imza sertifikası** tutarsa kurar.

### Temel özellikler
Takipteki işler (öncelik, son tarih, hatırlatma), fotoğraf/dosya ekleri, bildirimler ve günlük rapor, widget ve hızlı ayar kutucuğu, yedekleme, isteğe bağlı yapay zekâ ile belge analizi (kendi OpenAI uyumlu anahtarınızla).

## Gizlilik ve güvenlik notları

- Kayıtlar ve ekler yalnızca telefonda tutulur. Yapay zekâ analizi **yalnızca** siz bir API anahtarı girerseniz, analiz edilen belge için o servise gönderilir.
- **Bulut komut katmanı ve Gizli Hat:** Gizli Hat verisi (kişiler, 0x kimlikleri, mesajlar, onion adresleri, arama bilgisi) buluta **asla** gönderilmez; bu kodda zorlanır: buluta yalnızca izin listesindeki alanlar (görev metni/son tarih/öncelik, birkaç ayar, saat) gider; Gizli Hat'a değinen görevler bağlamdan çıkarılır, böyle bir istek hiç gönderilmeden reddedilir; bulut araçları Gizli Hat ekranlarını açamaz. Birim testleri (`CloudPolicyTest`) bunu denetler.
- Bulut katmanı varsayılan kapalıdır ve hassas bölge modunda tamamen devre dışıdır.
- Arşiv taramadaki OCR, telefonda çalışan Google ML Kit kütüphanesini kullanır (çevrimdışı). Gizli Hat bu kütüphaneyi kullanmaz.
- **Gizli Hat'ın sınırları (dürüstçe):**
  - Tor IP adresinizi gizler; **telefonun ele geçirilmesine (zararlı yazılım, kilitsiz cihaz) karşı koruma sağlamaz.** Telefon en zayıf halkadır.
  - Onion↔onion trafikte “çıkış IP'si” yoktur; görünen röleler yalnızca sizin taraftaki devredir.
  - Giriş (guard) rölesi Tor'un güvenlik tasarımı gereği uzun süre sabit kalır.
  - Kimliğinizi bilen biri ne zaman çevrimiçi olduğunuzu görebilir. Mesajlar ancak iki taraf aynı anda çevrimiçiyken iletilir.
  - Arka planda Tor pil tüketir; pil optimizasyonundan muaf tutmak gerekebilir.
  - Şifreleme Signal tarzı “double ratchet” değildir (oturum başına yeni anahtar kullanılır).
  - Bu uygulama **onaylı/akredite bir askerî haberleşme sistemi değildir.**
- Güvenlik açığı bildirmek için lütfen herkese açık issue yerine depo sahibine özel olarak ulaşın.

## Kaynaktan derleme

Gereksinimler: JDK 17, Android SDK (platform 34, build-tools 34.0.0).

```bash
git clone https://github.com/ahmetyildirim/turan-asistan.git
cd turan-asistan
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew assembleRelease                    # arm64 + armv7
./gradlew assembleRelease -Parm64 -Pslim     # yalnız arm64, R8 ile küçültülmüş
./gradlew assembleRelease -Pemu              # emülatör (x86_64)
```

Çıktı: `app/build/outputs/apk/release/`. Web arayüzü derleme sırasında `web/` klasöründen APK'ya kopyalanır.

### Kendi imza anahtarınız

İmza bilgileri depoda **yoktur**. Kendi anahtarınızı oluşturun:

```bash
keytool -genkeypair -v -keystore my-release.keystore -alias mykey -keyalg RSA -keysize 4096 -validity 10000
cp keystore.properties.example keystore.properties   # değerleri doldurun (bu dosya git'e girmez)
```

Ya da ortam değişkenleri: `TURAN_STORE_FILE`, `TURAN_STORE_PASSWORD`, `TURAN_KEY_ALIAS`, `TURAN_KEY_PASSWORD`. İmza bilgisi yoksa imzasız `app-release-unsigned.apk` üretilir.

> **Önemli:** Resmî sürümler depo sahibinin özel anahtarıyla imzalanır. Kendi derlediğiniz APK farklı bir anahtarla imzalanacağı için **resmî APK'nın üzerine güncelleme olarak kurulamaz** (önce resmî sürümü kaldırmanız gerekir; bu, telefondaki verileri siler). Uygulama içi güncelleyici de yalnızca resmî sertifikayla imzalı APK'ları kabul eder.

### Notlar
- `app/libs/tor-android-0.4.9.17-j17.aar`: Maven Central'daki Guardian Project tor-android 0.4.9.17 AAR'ının (imzası doğrulanmış) Java sınıf sürümü `tools/retarget-tor-aar.py` ile 61'e (Java 17) çekilmiş halidir; `libtor.so` değiştirilmemiştir.
- Sürüm çıkarma süreci: [RELEASE.md](RELEASE.md).

## Lisans

Bu proje **GNU General Public License v3.0** ile lisanslanmıştır — bkz. [LICENSE](LICENSE). Üçüncü taraf bileşenler ve GPL §7 ek izni için bkz. [NOTICE.md](NOTICE.md).
