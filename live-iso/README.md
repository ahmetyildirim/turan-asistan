# TuranOS 1.0 — İz Bırakmayan Canlı İşletim Sistemi (Live ISO)

**TuranOS 1.0**, Tails işletim sisteminin amnezi ve güvenlik ilkelerinden esinlenerek Debian 13 (*trixie*, amd64) tabanı üzerine inşa edilmiş, **BIOS + UEFI hibrit önyüklenebilir** canlı USB işletim sistemidir. Bilgisayarın dahili diskine hiçbir şey kurmadan doğrudan USB flash bellekten açılır ve modern askerî **XFCE4 masaüstü**, bağımsız **Gizli Hat**, resmî **Tor Browser 16.0.4**, çevrimdışı sertleştirilmiş **LibreOffice Ofis** ve **Turan** modüllerini sunar.

## Temel Özellikler

### 1. Tails Esinli Amnezi, AppArmor ve Kuantum Sonrası Güvenlik (PQC)
- **Salt-Okunur SquashFS + RAM OverlayFS:** Sistem tamamen RAM üzerinde çalışır; kapatıldığında veya USB çıkarıldığında ana bilgisayarda hiçbir iz kalmaz.
- **Ana Disk İzolasyonu ve Sıfır Takas (Swap):** `noswap`, `noautomount`, `systemd.gpt_auto=0` ve `99-turan-no-automount.rules` udev kuralı sayesinde dahili diskler asla otomatik bağlanmaz ve takas alanı açılmaz.
- **Çekirdek Bellek Sertleştirme ve RAM İmha:** `slab_nomerge`, `init_on_alloc=1`, `init_on_free=1`, `page_poison=1`, `vsyscall=none`, `pti=on`, `randomize_kstack_offset=on`; `kptr_restrict=2`, `dmesg_restrict=1`, `yama.ptrace_scope=2`, IPv6 kapalı + **Acil RAM İmha & Kapat** aracı.
- **AppArmor MAC:** `apparmor=1 security=apparmor` önyükleme parametresi ile çekirdek düzeyinde aktiftir.
- **MAC Adresi Rastgeleleştirme:** NetworkManager her bağlantıda Wi-Fi/Ethernet MAC adresini rastgele değiştirir.
- **Varsayılan-Red (Default-Deny) Yalnız-Tor Güvenlik Duvarı (`nftables`):** Tüm clearnet trafiği ve harici DNS sorguları engellenir; yalnızca yerel geri dönüş (`127.0.0.1`), DHCP istemcisi ve `debian-tor` kullanıcısının trafiğine izin verilir (yalnızca `127.0.0.1:9050` ve `127.0.0.1:5353` yerel dinleyen portları).
- **OS Düzeyi PQC:** OpenSSL 3.5 (`X25519MLKEM768` / `ML-KEM-768`) ve OpenSSH (`mlkem768x25519-sha256`) sistem genelinde etkindir.
- **İsteğe Bağlı Şifreli Kalıcı Alan (LUKS Persistence):** Önyükleme menüsünde varsayılan İz Bırakmayan Mod yanında LUKS Şifreli Kalıcı Alan seçeneği bulunur.

### 2. Modern Askerî Masaüstü, Bağımsız Gizli Hat, Tor Browser & Çevrimdışı Ofis
- **Üst Panel Hızlı Başlat:** **Başlat / Uygulamalar**, **Gizli Hat**, **Tor Tarayıcı**, **Ofis (Belgeler)**, **Dosyalar (Thunar)**, **Tor & PQC Güvenlik Durumu**, Wi-Fi/Ağ, İstanbul saati ve **Acil RAM İmha & Kapat**.
- **Bağımsız Gizli Hat Uygulaması:** Masaüstünde ve üst panelde ayrı bir uygulama olarak açılır; Tor (127.0.0.1:9050) + PQC durumu, kimlik/QR, **KAPI / İç hat**, Adres grupları (AIG), Yakın muhabere, Kişiler ve Gruplar ekranlarını sunar.
- **Resmî Tor Browser 16.0.4:** SHA-256 doğrulamasıyla `/opt/tor-browser` altına gömülüdür ve doğrudan sistem Tor servisi (`127.0.0.1:9050`) üzerinden clearnet sızıntısı olmadan çalışır.
- **Sertleştirilmiş Çevrimdışı Ofis:** LibreOffice Writer, Calc ve Impress (Türkçe arayüz, makrolar zorunlu kapalı, çevrimdışı yapılandırma) + Atril PDF görüntüleyici, Mousepad, Ristretto ve Thunar dosya yöneticisi.

## USB Flash Belleğe Yazdırma

1. SHA-256 doğrulaması:
   ```bash
   sha256sum -c TuranOS-1.0-amd64.iso.sha256
   ```
2. USB belleğe (en az 2 GB) yazdırın:
   - **Windows (Rufus):** `TuranOS-1.0-amd64.iso` dosyasını seçin ve **DD Yansıması (DD Image)** modunda yazdırın.
   - **Windows / macOS / Linux (BalenaEtcher):** "Flash from file" ile doğrudan USB belleğe yazdırın.
   - **Linux (`dd`):**
     ```bash
     sudo dd if=TuranOS-1.0-amd64.iso of=/dev/sdX bs=4M status=progress oflag=sync
     ```
3. Bilgisayarı yeniden başlatıp BIOS/UEFI önyükleme menüsünden (`F12`/`F8`/`ESC`/`F2`) USB belleği ilk sıraya alın *(yeni bilgisayarlarda Secure Boot açıksa geçici olarak kapatmanız gerekebilir)*.

## Tekrarlanabilir ISO Derleme

Debian 13 (*trixie*, amd64) üzerinde:
```bash
sudo ./live-iso/build-turan-iso.sh
```
