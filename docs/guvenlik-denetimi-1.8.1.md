# Turan Asistan 1.8.1 — Güvenlik Denetimi (cüzdan ANA AĞ)

Kapsam: 1.8.0 → 1.8.1 arasında değişen/yeni tüm kod — `CuzdanAdres`, `CuzdanTutar`, `CuzdanEth`, `CuzdanSol` (yeni), `CuzdanXmr`,
`CuzdanBdk.kt`, `CuzdanMesaj` (biçim v2), `CuzdanServis` (göç, Solana, ücret denetimleri, Monero geri yükleme başlangıcı),
`GizliActivity` köprüsü (`restore2`, `xmrRescan`), monerujo ağ sabitleri, arayüz (`cuzdan.js`, `gizli.html`, `intent.js`), `tools/release.sh`.
Ahmet onayı: t111u (ana ağ), t114u (her coin yalnız kendi ana ağında: BTC, XMR, ETH L1 chainId 1, SOL mainnet-beta; Arbitrum/X Layer YOK).

## 1. Yöntem
- Otomatik: gitleaks (depo + web kaynağı), semgrep (p/java, p/kotlin, p/javascript, p/secrets; değişen dosyalar), bağımlılık farkı
  (1.8.0'a göre yeni bağımlılık YOK → 1.8.0 OSV/npm taraması geçerli), release.sh korumaları (BuildConfig, test-ağı/L2 izi, dex sınıfları).
- Elle inceleme: anahtar türetme, imza/kodlama, adres doğrulama, ücret sınırları, RPC'ye güven sınırları, göç, belirsiz gönderim, günlük/sızıntı.
- Bağımsız doğrulama: Python (bip_utils, eth-account, solders) ile üretilen vektörler JUnit'te bayt bayt karşılaştırıldı.

## 2. Bulgular
| No | Önem | Bulgu | Durum |
|---|---|---|---|
| A-1 | ORTA | SOL: Tor zaman aşımı gibi belirsiz gönderimde işlem zincire girmiş olabilir; Solana'da nonce yok → kullanıcı yeniden gönderirse çift ödeme | DÜZELTİLDİ |
| A-2 | DÜŞÜK | ETH: bakiye denetimi gaz kestiriminden sonraydı → bakiyesiz denemede ham "EVM error: OutOfFunds" | DÜZELTİLDİ |
| A-3 | DÜŞÜK | Solana türetme yolu düzeni 10 basamaklı sertleştirilmiş dizini reddediyordu (SLIP-10 resmi vektörü) | DÜZELTİLDİ |
| A-4 | BİLGİ | ETH adresi tüm EVM zincirlerinde aynı; başka zincirden gönderilen coin görünmez | UYARI EKLENDİ (alma ekranı + yardım) |
| A-5 | BİLGİ | Kötü niyetli RPC/Electrum yanlış bakiye/nonce/ücret bildirebilir | KABUL — imzalanan alıcı ve tutar kullanıcıdan; zincir kimliği imzada (1); ücret mutlak üst sınırlı |
| B-1 | BİLGİ | semgrep unencrypted-socket CuzdanAg:40 | YANLIŞ POZİTİF (Tor SOCKS; içerik TLS/onion) |
Kritik veya yüksek bulgu YOK.

### A-1 — ORTA: Solana belirsiz gönderim → çift ödeme riski
Sorun: `confirm` içinde `sendTransaction` Tor üzerinden zaman aşımına uğrarsa işlem ağa ulaşmış olabilir. ETH (nonce), BTC (UTXO) ve XMR
(anahtar görüntüsü) aynı ödemenin iki kez gitmesini doğal olarak engeller; Solana'da her hazırlık yeni blok özetiyle YENİ bir işlemdir.
Düzeltme: imza gönderimden önce `solTx`'e yazılır; ağ hatasında "Gönderim sonucu BELİRSİZ … tekrar göndermeden önce 2 dakika bekleyip
Geçmiş'i yenileyin" iletisi gösterilir (blok özeti ~1–2 dk'da geçersizleşir; sonra işlem kesin düşer). RPC farklı imza döndürürse reddedilir.

### A-2 — DÜŞÜK: ETH hazırlık sırası
Bakiye artık önce denetlenir; `eth_estimateGas` hatası Türkçe ve anlaşılır iletiyle sarılır. (Salt-okunur ana ağ testinde bakiyesiz test cüzdanı
için RPC'nin OutOfFunds döndürdüğü görüldü.)

### A-3 — DÜŞÜK: SLIP-10 yol ayrıştırma
`m/0'/1'/2'/2'/1000000000'` reddediliyordu; düzen 10 basamağa genişletildi, aralık (< 2^31) ayrıca denetleniyor. Resmi vektörler JUnit'te.

## 3. Elle incelenen ve sorunsuz bulunan alanlar
- Ağ kısıtı: BuildConfig.WALLET_MAINNET=true ve CuzdanAdres.MAINNET=true birlikte gerekli; test SOCKS kapalı (release.sh denetler).
  Kaynakta Stagenet/Testnet/Signet/Regtest, 11155111, 42161, 196 izi yok (release.sh grep).
- Adres doğrulama: BTC bech32/bech32m sağlama + hrp `bc`; tb/bcrt ve 0x6f/0xc4 reddi. XMR önek 18/19/42; stagenet/testnet önekleri reddi;
  Keccak sağlama. ETH EIP-55 (küçük harf uyarılı). SOL base58 32 bayt + gidiş-dönüş kodlama + sıfır anahtar reddi + eğri dışı (PDA) uyarısı.
- ETH: EIP-1559 imzası chainId 1 (eth-account ile bayt bayt aynı); RPC zincir kimliği hazırlıkta VE imzadan hemen önce denetlenir;
  maxFee ≤ 500 gwei, bahşiş ≤ 5 gwei, gaz 21000–100000, değer > 0; ücret ≤ 0,01 ETH.
- SOL: SLIP-10 ed25519 (Phantom yolu), yalnız SystemProgram.Transfer; mesaj ve imzalı işlem solders ile bayt bayt aynı; genesis özeti
  mainnet-beta değilse ret; kendine/sistem programına gönderim ve sıfır tutar reddi; kira muafiyeti kuralları; ücret ≤ 0,001 SOL.
- BTC: BDK Network.BITCOIN; ücret oranı 1–500 sat/vB, mutlak ≤ 200.000 sat. XMR: monerujo ağ türü Mainnet sabit; cüzdan ağ türü ve adres
  tohumla eşleşmezse açılmaz; ücret ≤ 0,01 XMR. Tüm coinlerde ücret tutarın %5'ini aşarsa uyarı.
- Onay ekranı: ağ, tam adres, tutar, ücret (ayrıntı), toplam; gönderim PIN/biyometri ister (değişmedi). Değerler servis tarafında hesaplanır.
- Göç: eski test bakiyeleri/geçmişi/işlem listeleri ve kişilerin TEST adresleri silinir (ana ağ parası test adresine gidemez); test
  RPC/Electrum/Monero düğümü ayarları temizlenir; stagenet wallet2 dosyaları güvenli silinir; tohum ve PIN korunur. Eski (v1) eş mesajları reddedilir.
- Monero geri yükleme başlangıcı: girdi yalnız rakam ya da YYYY-AA-GG; gelecek tarih/yükseklik reddi; yeniden tarama yalnız kilit açıkken
  ve yalnız `xmr-mainnet*` dosyalarını siler.
- Karartma: SİYAH'ta cüzdan ağı kapalı, KIRMIZI'da yalnız kullanıcı eylemiyle (değişmedi, testli). Tüm cüzdan RPC'si yalnız Tor.
- Sızıntı: sürümde günlük yok; emülatör logcat'inde tohum/adres yok; anahtar baytları kullanım sonrası siliniyor. gitleaks: sızıntı yok.
- 1.8.0 PQ sertleştirmesi (hibrit imzalı cüzdan mesajları, Argon2id kasa, imzalı manifest) korunuyor; GizliPQTest yeşil.

## 4. Testler (özet; ayrıntı PROGRESS.md / kanıt klasörü)
- JUnit: tam takım yeşil (sayılar yayın raporunda). Yeni: CuzdanSolTest, ana ağ vektörleri, Monero başlangıç ayrıştırma.
- Yerel anvil `--chain-id 1`: iki cüzdan arası gönder/al OK (yerel, gerçek para yok).
- Ana ağ SALT-OKUNUR (işlem yayınlanmadı): ETH chainId/baseFee/tip/estimateGas/bakiye/nonce; SOL genesis/getFeeForMessage/kira/bakiye/imzalar;
  BTC Esplora tip/ücret/test adresleri; XMR yükseklik.
- Arayüz (mock) ve emülatör göç testi (1.8.0 test ağı → 1.8.1).

## 5. Kalan riskler
- Gerçek ana ağ GÖNDERİMİ hiç denenmedi (kural gereği); imzalar bağımsız kütüphanelerle doğrulandı, ETH ayrıca yerel düğümde kabul edildi.
  BTC imzası BDK'ya dayanır; BTC/XMR için canlı yayın testi yok. Kutudan Electrum (50002) ve Monero düğümü erişilemediği için uygulamanın
  BTC/XMR eşitlemesi ana ağda uçtan uca denenmedi.
- Varsayılan genel RPC'ler (publicnode, api.mainnet-beta.solana.com, electrum.blockstream.info) Tor çıkışlarını sınırlayabilir/hız sınırlayabilir.
- Monero: boş bırakılan geri yükleme 3.700.000'den tarar; daha eski alımı olan kullanıcı tarih/yükseklik girmeli (Ayarlar'dan sonradan da).
- Telefon güvenliği (root/kötü amaçlı yazılım) kapsam dışı; seed tek yedek.
