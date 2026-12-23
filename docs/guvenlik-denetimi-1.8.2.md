# Turan Asistan 1.8.2 — Güvenlik Denetimi (temiz ilk kurulum, yeni simge, arayüz yenileme)

Kapsam: 1.8.1 (`a0a355b`) → 1.8.2 arasında değişen tüm dosyalar:
- `web/app.js`: `SEED` (beş örnek iş) kaldırıldı.
- `web/style.css`, `web/gizli.css`: yalnız CSS eklendi.
- `web/sw.js`: önbellek sürümü `eet-v19`.
- `app/build.gradle`, `desktop/package.json`, `desktop/package-lock.json`, `desktop/preload.js`: sürüm 1.8.2 / 21.
- Simgeler: `app/src/main/res/mipmap-*/ic_launcher*.png`, `values/colors.xml`, `web/icons/*.png`, `desktop/build/icon.png`.
- Yeni test: `tests/fresh182.test.js`.

## 1. Yöntem
- Otomatik tarama:
  - gitleaks: depo geçmişi ve çalışma ağacı, ayrıca web kaynağı (`/workspace/emir-eri-turan`).
  - semgrep: p/javascript, p/secrets ve p/xss kuralları, değişen metin dosyaları üzerinde.
- Elle inceleme:
  - durum yükleme ve kaydetme akışı;
  - yükseltmede veri korunması;
  - CSS'in CSP uyumu;
  - simge dosyalarının içeriği;
  - izlenen dosyalarda gizli bilgi olup olmadığı.

## 2. Bulgular
| No | Önem | Bulgu | Durum |
|---|---|---|---|
| A-1 | BİLGİ | Bozuk (JSON olarak ayrıştırılamayan) kayıtlı durum, ilk kurulum gibi boş durumla başlar. Bu davranış 1.8.1'de de aynıydı ve 1.8.2'de değişmedi. | KABUL (önceden var olan davranış; olağan kullanımda oluşmaz) |
| B-1 | UYARI | semgrep `raw-html-concat`, web/app.js:563 | YANLIŞ POZİTİF: Google Takvim bağlantısı `encodeURIComponent` ile kuruluyor ve `rel="noopener"` taşıyor; 1.8.1'den beri aynı |
| B-2 | UYARI | semgrep `unencrypted-socket` (Tor SOCKS yolları: CuzdanAg, GizliDevirRun, GizliNet) | YANLIŞ POZİTİF / önceden var olan: yerel Tor SOCKS; içerik onion/TLS ile korunuyor; bu dosyalar 1.8.2'de değişmedi |

Kritik veya yüksek bulgu YOK.

## 3. Elle incelenen ve sorunsuz bulunan alanlar
- **İlk açılış ve yükseltme:**
  - `load()` kayıtlı durumu önce yerel köprüden (`TuranNative.getState()`), yoksa `localStorage`'dan okur.
  - Boş durum yalnız `if (!state)` dalında kurulur; artık bu dalda hiçbir iş eklenmez.
  - Kayıtlı durum olduğu gibi `JSON.parse` ile alınır. Hiçbir göç, silme veya üzerine yazma eklenmedi.
  - Emülatörde 1.8.1 → 1.8.2 `install -r` sonrasında işler ve ayarlar bayt bayt aynı kaldı (10/10).
- **Kalan örnek veri:** `SEED` ve `seed` kimlikli işler kaynakta, web'de ve derlenen APK varlıklarında yok. Arşiv, Gizli Hat ve cüzdan boş başlar. Yardım metinlerindeki örnek cümleler veri değildir.
- **CSS:**
  - `@import`, `url(...)` ve dış yazı tipi yok; `default-src 'self'` CSP'siyle uyumlu.
  - Kimlikler, sınıflar ve JS kancaları değişmedi (`.m`, `.m.me`, `.m .meta`, `.view`, `.ov`, `.sheet`, `.toast` …).
  - Animasyonlar yalnız görünüm içindir. `prefers-reduced-motion` ile kapatılır.
- **Service worker:** `VERSION` artırıldığı için eski kabuk önbelleği yenilenir. Kullanıcı verisi önbelleği (`eet-data`) etkilenmez.
- **Simgeler:** tüm yeni PNG'ler geçerli ve beklenen boyutlarda. Gömülü metin veya EXIF üstverisi yok.
- **Masaüstü:** `preload.js` yalnız sürüm dizesini değiştirir. `contextBridge` ile açılan nesne yine dondurulmuş; yeni yetki açılmadı.
- **Gizli bilgi:** `keystore.properties` ve `turan-release.keystore` git tarafından yok sayılıyor ve izlenmiyor. gitleaks sızıntı bulmadı.
- **Değişmeyenler:** cüzdan (ana ağ), Gizli Hat şifrelemesi, güncelleme imzası ve manifest denetimi 1.8.2'de değişmedi; 1.8.1 denetimi geçerliliğini korur.

## 4. Testler
- JUnit: 195 test, 0 hata, 2 atlanan.
- Node: 7/7 dosya geçti (yeni `tests/fresh182.test.js` 11/11).
- Başsız tarayıcı (fresh182): 13/13. Aynı test 1.8.1 web'inde 5 denetimde başarısız oluyor, yani eski örnek işleri yakalıyor.
- Emülatör:
  - temiz 1.8.2 kurulumu: 6/6;
  - 1.8.1 + eklenen işler → 1.8.2 yükseltmesi: 10/10.
