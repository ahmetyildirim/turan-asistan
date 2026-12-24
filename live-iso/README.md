# Turan OS v1.8.2 — İz Bırakmayan Canlı İşletim Sistemi (Live ISO)

**Turan OS**, Tails işletim sisteminin amnezi ve güvenlik ilkelerinden esinlenerek Debian 13 (*trixie*, amd64) tabanı üzerine sıfırdan inşa edilmiş, **BIOS + UEFI hibrit önyüklenebilir** canlı USB işletim sistemidir. Bilgisayarın dahili diskine hiçbir şey kurmadan doğrudan USB flash bellekten açılır ve tam teşekküllü **XFCE4 taktik masaüstü** ile **Turan Asistan v1.8.2** modüllerini sunar.

## Temel Özellikler

### 1. Tails Esinli Amnezi ve Güvenlik Mimarisi
- **Salt-Okunur SquashFS + RAM OverlayFS:** Sistem tamamen RAM üzerinde çalışır; kapatıldığında veya USB çıkarıldığında ana bilgisayarda hiçbir iz kalmaz.
- **Ana Disk İzolasyonu ve Sıfır Takas (Swap):** `noswap`, `noautomount`, `systemd.gpt_auto=0` çekirdek parametreleri ve `99-turan-no-automount.rules` udev kuralı sayesinde bilgisayarın dahili diskleri (Windows/Linux bölümleri) asla otomatik bağlanmaz ve takas alanı açılmaz.
- **Çekirdek Bellek Sertleştirme ve RAM İmha:** `slab_nomerge`, `init_on_alloc=1`, `init_on_free=1`, `page_poison=1`, `vsyscall=none`, `pti=on`, `randomize_kstack_offset=on` ve `kptr_restrict=2`, `dmesg_restrict=1`, `yama.ptrace_scope=2`, IPv6 kapalı. Kapatma sırasında **Acil RAM İmha & Kapat** aracı kullanıcı süreçlerini sonlandırır, tmpfs verilerini ve sayfa önbelleğini temizler.
- **AppArmor Zorunlu Erişim Denetimi (MAC):** `apparmor=1 security=apparmor` önyükleme parametresi ile çekirdek düzeyinde aktiftir.
- **MAC Adresi Rastgeleleştirme:** NetworkManager her bağlantıda Wi-Fi tarama ve Ethernet/Wi-Fi MAC adresini rastgele değiştirir.
- **Varsayılan-Red (Default-Deny) Yalnız-Tor Güvenlik Duvarı (`nftables`):** Giden tüm clearnet trafiği ve harici DNS sorguları engellenir; yalnızca yerel geri dönüş (`127.0.0.1`), DHCP istemcisi ve `debian-tor` kullanıcısının trafiğine izin verilir. Dışa açık hiçbir dinleyen port bulunmaz (yalnızca `127.0.0.1:9050` Tor SOCKS ve `127.0.0.1:5353` Tor DNS).
- **İşletim Sistemi Düzeyinde Kuantum Sonrası Kriptografi (PQC):**
  - **OpenSSL 3.5:** `X25519MLKEM768` / `ML-KEM-768` (NIST FIPS 203) hibrit anahtar değişimi sistem genelinde önceliklidir.
  - **OpenSSH:** `mlkem768x25519-sha256` ve `sntrup761x25519-sha512` öncelikli yapılandırılmıştır.
  - **Turan Asistan v1.8.2:** Uygulama içi ML-KEM-768 ve Ed25519+SLH-DSA hibrit imzalama.
- **İsteğe Bağlı Şifreli Kalıcı Alan (LUKS Persistence):** Önyükleme menüsünde varsayılan **İz Bırakmayan Mod** yanında **Şifreli Kalıcı Alan (LUKS Persistence)** seçeneği bulunur.

### 2. Taktik XFCE4 Masaüstü ve Turan Modülleri
Üst paneldeki **Başlat / Uygulamalar** menüsünde ve masaüstünde her modül ayrı bir uygulama olarak yer alır:
- **Turan İş Takibi & Tekmil**
- **Eisenhower Matrisi**
- **Planlama ve PDF Arşivi**
- **Gizli Hat (Tor Muhabere)**
- **Ana Ağ Kripto Cüzdanı**
- **Turan Ayarlar & OPSEC**
- **Tor & PQC Güvenlik Durumu** (canlı güvenlik denetim terminali)
- **Acil RAM İmha & Kapat**
- Standart işletim sistemi araçları: **Thunar Dosya Yöneticisi**, **Atril (PDF)**, **Mousepad (Metin)**, **Ristretto (Görsel)**, **XFCE Terminal**, **NetworkManager (Wi-Fi)**.

## USB Flash Belleğe Yazdırma

1. Önce SHA-256 doğrulaması yapın:
   ```bash
   sha256sum -c TuranOS-1.8.2-amd64.iso.sha256
   ```
2. ISO dosyasını bir USB belleğe (en az 2 GB) yazdırın:
   - **Windows (Rufus):** Rufus'u açın, USB belleği ve `TuranOS-1.8.2-amd64.iso` dosyasını seçin, **DD Yansıması (DD Image)** modunda yazdırın.
   - **Windows / macOS / Linux (BalenaEtcher):** "Flash from file" ile ISO'yu seçip doğrudan USB belleğe yazdırın.
   - **Linux (`dd`):**
     ```bash
     sudo dd if=TuranOS-1.8.2-amd64.iso of=/dev/sdX bs=4M status=progress oflag=sync
     ```
     *(Uyarı: `/dev/sdX` yerine kendi USB diskinizin adını yazın.)*
3. Bilgisayarı yeniden başlatın, BIOS/UEFI önyükleme menüsünden (genellikle `F12`, `F8`, `ESC` veya `F2`) USB belleği ilk sıraya alın. *(Yeni bilgisayarlarda Secure Boot açıksa özel Linux çekirdeği için BIOS'tan geçici olarak kapatmanız gerekebilir.)*

## Tekrarlanabilir ISO Derleme

Debian 13 (*trixie*, amd64) üzerinde:
```bash
sudo ./live-iso/build-turan-iso.sh
```
