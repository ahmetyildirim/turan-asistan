# Turan Asistan 1.7.0 — Gizli cüzdan güvenlik denetimi

Tarih: 6 Aralık 2026 (Europe/Istanbul). Kapsam: v1.7.0 gizli cüzdan (Monero stagenet, Bitcoin testnet/signet, Ethereum Sepolia) ve Gizli Hat entegrasyonu. **Bu sürüm YALNIZ TEST AĞINDA çalışır; ana ağ derlemede kapalıdır.**

## Araçlar ve sonuçlar
| Araç | Kapsam | Sonuç |
|---|---|---|
| gitleaks | depo, 58 commit | sızıntı yok (testlerdeki anvil anahtarı ve "abandon…about" bilinen herkese açık test vektörleri) |
| semgrep (p/java, p/kotlin, p/javascript, p/secrets) | Cuzdan*.java, CuzdanBdk.kt, com.m2049r.*, GizliNet/GizliActivity, cuzdan.js, gizli.js | 3 uyarı "unencrypted-socket": CuzdanAg yalnız 127.0.0.1 Tor SOCKS'a bağlanır (https için TLS bunun üzerine kurulur), GizliNet'teki ikisi önceden incelenmiş Tor SOCKS bağlantıları → yanlış pozitif |
| npm audit (masaüstü, üretim) | desktop/ | 0 açık |
| JUnit | 169 test (3'ü yerel ağ gerektiren entegrasyon testi, ayrıca koşuldu ve geçti) | 0 hata |
| Emülatör (tcg30, API 30) | uçtan uca cüzdan (dev170) + 1.6.0 regresyonu (dev160) + sahte arayüz (m170) | 44/45 (tek ✗ betikte grep hatası; FLAG_SECURE elle doğrulandı), 20/20, 11/11 |

## Elle inceleme
1. **Anahtar saklama:** BIP39 tohumu CuzdanKasa'da ChaCha20-Poly1305; anahtar = HKDF(cihaz anahtarı ‖ PBKDF2-SHA256(PIN, 120 000)). Cihaz anahtarı Gizli Hat'in Android Keystore (gizli_kek) ile sarılı veritabanında. Biyometri: kimlik doğrulamaya bağlı, yeni parmak izi kaydında geçersizleşen Keystore anahtarı yalnız PIN anahtarını sarar. Tohum bir kez gösterilir, 3 kelimeyle yedek onayı alınır, sonra bir daha verilmez. Türetilen özel anahtar baytları kullanım sonrası sıfırlanır. Günlükte anahtar/tohum/adres yok (logcat taraması: 0).
2. **JNI sınırı (libmonerujo.so):** Java model sınıflarının native imzaları monerujo v4.1.7 ile birebir; wallet2'ye giden adres hem kendi denetleyicimizden hem wallet2 isAddressValid'den geçer, düğüm adresi katı düzenli ifadeyle, tutar >0 ve 63 bit sınırıyla denetlenir. Yerel kütüphaneden dönen işlem kimliği ve işlem anahtarı, imzalı kanıta girmeden biçim denetiminden geçer (O-2). Monero kendi adresimizi açılışta tohumdan bağımsız hesaplayıp wallet2'nin adresiyle karşılaştırırız; uyuşmazsa cüzdan açılmaz. Anahtar türetimi resmi monero-wallet-rpc v0.18.5.4 ile çapraz doğrulandı.
3. **RPC yanıt ayrıştırma:** Ethereum: yanıt 4 MB sınırı, yalnız HTTP 200, chunked çözme, JSON-RPC id eşleşmesi, katı onaltılık nicelik, 32 baytlık özet biçimi; zincir kimliği her bağlantıda denetlenir (yalnız Sepolia/yerel anvil), RPC'nin döndürdüğü işlem özeti bizim hesapladığımızla aynı olmalı. Bitcoin/Monero ayrıştırması BDK (Rust) ve wallet2 (C++) içinde — üçüncü taraf, aşağıda kabul edilen risk.
4. **Yalnız Tor (sızıntı yok):** Ethereum: CuzdanAg yalnız 127.0.0.1:Tor portuna bağlanır, SOCKS5 ATYP=alan adı (yerel DNS yok), port yoksa bağlanmaz. Bitcoin: BDK ElectrumClient her zaman socks5 ile kurulur. Monero: wallet2 vekili; .onion dışı düğüm reddedilir, wallet2 .onion adlarını yerelde çözmez (is_privacy_preserving_network). Emülatörde cüzdan bağlantıları kayıt tutan SOCKS vekilinden alan adıyla geçti (son koşuda ETH RPC 19 SOCKS5, Monero 2 SOCKS4a, IP ile 0; Bitcoin regtest gönderimi de yalnız bu vekil üzerinden ulaşılabilen Electrum ile yapıldı). Karartma: SİYAH'ta ağ kapalı (cihazda doğrulandı), KIRMIZI'da yalnız kullanıcı başlatınca; arka plan eşitleme yok.
5. **Gizli Hat mesajları:** adres/kanıt/istek gönderenin kimlik anahtarıyla imzalı, alıcıya ve ağa bağlı, zaman ve yeniden oynatma denetimli; sahte/imzasız/başka ağ reddedilir; adres değişikliği uyarılır ve onaylanana kadar kullanılmaz; cüzdan mesajı yeniden adreslenemez; kart metni HTML kaçışlı (XSS sınaması geçti).

## Bulgular
| No | Önem | Bulgu | Durum |
|---|---|---|---|
| Y-1 | **YÜKSEK** | wallet2 `init()` vekil adresini sıfırlıyordu; vekil init'ten önce ayarlandığı için Monero düğümüne Tor'suz bağlanmaya çalışılıyor ve .onion adı sistem çözücüsüne gidebiliyordu (emülatörde vekil kaydında hiç Monero bağlantısı görülmemesiyle bulundu; hiçbir sürümde yayımlanmadı). | Düzeltildi: vekil init'ten sonra ayarlanıyor, kurulamazsa bağlanılmıyor; düğüme ulaşılamazsa sessiz 0 bakiye yerine hata. Cihazda yeniden doğrulandı; CuzdanXmrVekilTest regresyon testi. |
| O-1 | ORTA | Cüzdan PIN'inde deneme sınırı yoktu. | Düzeltildi: 5. yanlıştan sonra 30 sn × 2ⁿ (en çok 1 saat) bekleme; test. |
| O-2 | ORTA | Ağdan/yerel kütüphaneden dönen txid/işlem anahtarı denetimsiz kanıta giriyordu. | Düzeltildi: biçim denetimi; test. |
| O-3 | ORTA | `BigInteger.longValueExact` Android 12 öncesinde yok → API 24–30'da ücret önizlemesi/ETH bakiyesi çöküyordu (emülatörde bulundu). | Düzeltildi + CuzdanApiSeviyeTest. |
| D-1 | DÜŞÜK | Gizli Hat "her şeyi sil" cüzdan dosyalarını ve biyometri anahtarını silmiyordu. | Düzeltildi. |
| D-3 | DÜŞÜK | Yedek onayında sorulan 3 kelimenin sırası arayüzde rastgele seçilir; sunucu tarafı yalnız en az 3 doğru kelimeyi denetler. | Kabul edildi (yerel arayüz, saldırı yüzeyi yok). |
| D-2 | DÜŞÜK | Monero 25 kelime boş dönüyordu (tohum dili). | Düzeltildi, cihazda 25 kelime. |

Açık YÜKSEK/KRİTİK bulgu yok. Denetim sonrası düzeltmeler (O-1, O-2, D-1) JUnit ile doğrulandı; emülatörde ayrıca koşulmadı.

## Kabul edilen riskler
- **Monero gönderimi test edilmedi.** Yerel stagenet'te blok üretilemiyor (generateblocks yalnız regtest), bu makineden herkese açık stagenet düğümlerine erişilemedi. Monero'da cüzdan oluşturma, adres/alt adres, 25 kelime ve Tor vekiliyle düğüm eşitlemesi doğrulandı; gönderim, onay sayısı ve işlem anahtarı kanıtı gerçek ağda denenmedi.
- Kilit açıkken kurtarma kelimeleri Java `String` olarak bellekte durur (silinemez); 5 dk hareketsizlikte ve kilitlemede referans bırakılır.
- BDK (Rust) ve wallet2 (C++) anahtarları kilit açıkken kendi belleklerinde tutar; ayrıştırma bu kütüphanelere güvenir.
- libmonerujo.so kaynaktan yeniden derlenmedi; resmi monerujo v4.1.7 sürüm APK'sından alındı (sha256'lar third_party/monerujo/NOTICE.md).
- Monero anahtarı için kendi ed25519 çarpımımız (BigInteger) sabit zamanlı değildir; yalnız cüzdan oluşturma/açılışta yerelde çalışır.
- Bitcoin ve Ethereum gerçek testnet/Sepolia'da değil, yerel regtest/anvil üzerinde Tor yerine kayıt tutan SOCKS vekiliyle denendi; gerçek Tor üzerinden halka açık sunuculara bağlantı denenmedi.
- Tek telefonda iki kimlik olmadığından sohbet içi adres değişimi/ödeme kartı akışı cihazda değil, JUnit ve sahte arayüzle sınandı.
- Bitcoin cüzdan geçmişi diske yazılmaz; her açılışta Electrum'dan yeniden taranır (gizlilik için, yavaş).
