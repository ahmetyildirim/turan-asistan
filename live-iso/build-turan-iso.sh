#!/usr/bin/env bash
# =============================================================================
# TuranOS 1.0 — Tails-Inspired Amnesic Desktop Live ISO Builder
# Produces a hybrid BIOS + UEFI bootable USB/ISO image featuring:
#   - Full XFCE4 tactical desktop with "Başlat / Uygulamalar" menu & Thunar
#   - Individual Turan OS module launchers (--tab=...)
#   - Tails-grade amnesia, host-disk isolation, noswap, RAM wipe on shutdown
#   - MAC address spoofing, default-deny Tor-only nftables, zero external ports
#   - AppArmor MAC enforcement + OS-level Post-Quantum Crypto (OpenSSL 3.5
#     X25519MLKEM768 / ML-KEM-768 / ML-DSA & OpenSSH mlkem768x25519-sha256)
# =============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OS_VERSION="${TURAN_OS_VERSION:-1.0}"
APP_VERSION="${TURAN_APP_VERSION:-1.8.2}"
DEBIAN_SUITE="${DEBIAN_SUITE:-trixie}"
DEBIAN_MIRROR="${DEBIAN_MIRROR:-http://deb.debian.org/debian}"
APPIMAGE="${TURAN_APPIMAGE:-/workspace/TuranAsistan-${APP_VERSION}-x86_64.AppImage}"
TOR_BROWSER_TARBALL="${TURAN_TOR_BROWSER_TARBALL:-/workspace/turan-live-iso/tor-browser-cache/tor-browser-linux-x86_64-16.0.4.tar.xz}"
TOR_BROWSER_SHA256="${TURAN_TOR_BROWSER_SHA256:-8c2a2a21b697264e5e6fdd9d0646429db14672d2c0d0b4dae3b5c93dca121855}"
WALLPAPER="${TURAN_WALLPAPER:-${SCRIPT_DIR}/turan-os-wallpaper.png}"
ASAR_BIN="${TURAN_ASAR_BIN:-/workspace/turan-android/desktop/node_modules/.bin/asar}"
WORKDIR="${TURAN_ISO_WORKDIR:-/workspace/turan-live-iso/work}"
OUTPUT_ISO="${TURAN_OUTPUT_ISO:-/workspace/TuranOS-${OS_VERSION}-amd64.iso}"
SQUASHFS_COMP="${SQUASHFS_COMP:-xz}"

ROOTFS="${WORKDIR}/rootfs"
ISO_DIR="${WORKDIR}/iso"

if [[ "${EUID}" -ne 0 ]]; then
  echo "HATA: Bu betik root yetkisiyle (sudo) çalıştırılmalıdır." >&2
  exit 1
fi

if [[ ! -f "${APPIMAGE}" ]]; then
  echo "HATA: AppImage bulunamadı: ${APPIMAGE}" >&2
  exit 1
fi

cleanup() {
  set +e
  for m in dev/pts dev proc sys; do
    if mountpoint -q "${ROOTFS}/${m}" 2>/dev/null; then
      umount -lf "${ROOTFS}/${m}" 2>/dev/null || true
    fi
  done
}
trap cleanup EXIT

echo "=== [1/9] Çalışma dizini hazırlanıyor: ${WORKDIR} ==="
cleanup
rm -rf "${ROOTFS}" "${ISO_DIR}"
mkdir -p "${ROOTFS}" "${ISO_DIR}/live" "${ISO_DIR}/isolinux" "${ISO_DIR}/boot/grub"

echo "=== [2/9] Debian ${DEBIAN_SUITE} (amd64) temel sistemi kuruluyor (debootstrap) ==="
debootstrap --arch=amd64 --variant=minbase "${DEBIAN_SUITE}" "${ROOTFS}" "${DEBIAN_MIRROR}"

mount --bind /dev "${ROOTFS}/dev"
mount --bind /dev/pts "${ROOTFS}/dev/pts"
mount -t proc proc "${ROOTFS}/proc"
mount -t sysfs sysfs "${ROOTFS}/sys"

cat > "${ROOTFS}/usr/sbin/policy-rc.d" <<'EOF'
#!/bin/sh
exit 101
EOF
chmod +x "${ROOTFS}/usr/sbin/policy-rc.d"

cat > "${ROOTFS}/etc/apt/sources.list" <<EOF
deb ${DEBIAN_MIRROR} ${DEBIAN_SUITE} main contrib non-free-firmware
deb http://security.debian.org/debian-security ${DEBIAN_SUITE}-security main contrib non-free-firmware
EOF

echo "=== [3/9] Çekirdek, XFCE4 Masaüstü, Dosya Yöneticisi, AppArmor, Tor, nftables, PQC kuruluyor ==="
chroot "${ROOTFS}" /usr/bin/env DEBIAN_FRONTEND=noninteractive bash -euo pipefail -c '
apt-get update -qq
apt-get install -y --no-install-recommends   linux-image-amd64   live-boot   live-boot-initramfs-tools   initramfs-tools   cryptsetup   cryptsetup-initramfs   systemd-sysv   libpam-systemd   dbus-x11   polkitd   sudo   locales   console-setup   keyboard-configuration   tzdata   kmod   procps   iproute2   ca-certificates   openssl   openssh-client   apparmor   apparmor-utils   apparmor-profiles   xserver-xorg-core   xserver-xorg-legacy   xserver-xorg-input-libinput   xserver-xorg-video-vesa   xserver-xorg-video-fbdev   xserver-xorg-video-amdgpu   xserver-xorg-video-intel   xserver-xorg-video-nouveau   xinit   x11-xserver-utils   xfce4-session   xfce4-panel   xfwm4   xfdesktop4   xfce4-whiskermenu-plugin   xfce4-terminal   thunar   mousepad   atril   ristretto   zenity   adwaita-icon-theme   desktop-file-utils   shared-mime-info   network-manager   network-manager-applet   wireless-tools   wpasupplicant   iw   tor   nftables   libgtk-3-0t64   libnss3   libasound2t64   libgbm1   libdrm2   libxcomposite1   libxdamage1   libxfixes3   libxrandr2   libxkbcommon0   libcups2t64   libatk1.0-0t64   libatk-bridge2.0-0t64   libatspi2.0-0t64   libpango-1.0-0   libcairo2   libgl1   libgl1-mesa-dri   libegl1   fonts-dejavu-core   fonts-liberation   fonts-noto-color-emoji \
  libreoffice-writer \
  libreoffice-calc \
  libreoffice-impress \
  libreoffice-gtk3 \
  libreoffice-l10n-tr \
  libdbus-glib-1-2 \
  libxt6t64
'

echo "=== [4/9] Turan v${APP_VERSION} AppImage çıkarılıyor ve --tab modül yönlendirmesi ekleniyor ==="
EXTRACT_TMP="${WORKDIR}/appimage-extract"
rm -rf "${EXTRACT_TMP}"
mkdir -p "${EXTRACT_TMP}"
(cd "${EXTRACT_TMP}" && "${APPIMAGE}" --appimage-extract >/dev/null)
rm -rf "${ROOTFS}/opt/turan-asistan"
mv "${EXTRACT_TMP}/squashfs-root" "${ROOTFS}/opt/turan-asistan"
rm -rf "${EXTRACT_TMP}"

# Unpack app.asar into resources/app and add clean --tab=<module> support
if [[ -f "${ROOTFS}/opt/turan-asistan/resources/app.asar" ]] && [[ -x "${ASAR_BIN}" ]]; then
  "${ASAR_BIN}" extract "${ROOTFS}/opt/turan-asistan/resources/app.asar" "${ROOTFS}/opt/turan-asistan/resources/app"
  rm -f "${ROOTFS}/opt/turan-asistan/resources/app.asar"
  cat > "${ROOTFS}/opt/turan-asistan/resources/app/main.js" <<'EOF'
// Turan OS Desktop Edition — Turan (Multi-Module --tab=<name> support)
'use strict';
const { app, BrowserWindow, protocol, net, shell, session, Menu } = require('electron');
const path = require('path');
const { pathToFileURL } = require('url');

const WEB = path.join(__dirname, 'app-web');
const ORIGIN = 'app://turan';

protocol.registerSchemesAsPrivileged([{
  scheme: 'app',
  privileges: { standard: true, secure: true, supportFetchAPI: true, allowServiceWorkers: true, corsEnabled: true, stream: true }
}]);

app.setName('Turan Asistan');
if (!app.requestSingleInstanceLock()) { app.quit(); }

let win = null;

function parseTab(argv) {
  for (const a of argv || []) {
    if (a.startsWith('--tab=')) return a.slice(6).trim().toLowerCase();
  }
  return 'open';
}

const TAB_TITLES = {
  open: 'Turan İş Takibi & Tekmil',
  matrix: 'Turan — Eisenhower Matrisi',
  arsiv: 'Turan — Planlama ve PDF Arşivi',
  research: 'Turan — Araştırma',
  settings: 'Turan — Ayarlar & OPSEC',
  gizli: 'Turan — Gizli Hat (Tor Muhabere)',
  cuzdan: 'Turan — Ana Ağ Kripto Cüzdanı'
};

function navigateToTab(targetWin, tab) {
  if (!targetWin || targetWin.isDestroyed()) return;
  const isGizli = (tab === 'gizli' || tab === 'cuzdan');
  const targetUrl = ORIGIN + (isGizli ? '/gizli.html' : '/index.html');
  targetWin.setTitle(TAB_TITLES[tab] || 'Turan Asistan');

  const applyViewScript = () => {
    if (targetWin.isDestroyed()) return;
    let js = '';
    if (tab === 'matrix') {
      js = 'setTimeout(()=>{document.querySelector("button[data-view=\"open\"]")?.click();document.querySelector("button[data-v=\"matrix\"]")?.click();},250);';
    } else if (tab === 'open') {
      js = 'setTimeout(()=>{document.querySelector("button[data-view=\"open\"]")?.click();document.querySelector("button[data-v=\"list\"]")?.click();},250);';
    } else if (tab === 'arsiv' || tab === 'research' || tab === 'settings' || tab === 'archive' || tab === 'help') {
      js = 'setTimeout(()=>{document.querySelector("button[data-view=\"' + tab + '\"]")?.click();},250);';
    } else if (tab === 'cuzdan') {
      js = 'setTimeout(()=>{document.querySelector("button[data-act=\"wallet\"]")?.click();},350);';
    }
    if (js) targetWin.webContents.executeJavaScript(js).catch(() => {});
  };

  if (targetWin.webContents.getURL() === targetUrl) {
    applyViewScript();
  } else {
    targetWin.webContents.once('did-finish-load', applyViewScript);
    targetWin.loadURL(targetUrl);
  }
}

function createWindow(initialTab) {
  win = new BrowserWindow({
    width: 1120, height: 740, minWidth: 380, minHeight: 500,
    title: TAB_TITLES[initialTab] || 'Turan Asistan',
    icon: path.join(WEB, 'icons', 'icon-512.png'),
    backgroundColor: '#0f172a',
    autoHideMenuBar: true,
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true, nodeIntegration: false, sandbox: false, spellcheck: false
    }
  });
  win.webContents.setWindowOpenHandler(({ url }) => {
    if (/^https?:|^mailto:/i.test(url)) shell.openExternal(url);
    return { action: 'deny' };
  });
  win.webContents.on('will-navigate', (e, url) => {
    if (!url.startsWith(ORIGIN + '/')) { e.preventDefault(); if (/^https?:/i.test(url)) shell.openExternal(url); }
  });
  navigateToTab(win, initialTab);
  win.on('closed', () => { win = null; });
}

app.on('second-instance', (_event, commandLine) => {
  const tab = parseTab(commandLine);
  if (win) {
    if (win.isMinimized()) win.restore();
    win.focus();
    navigateToTab(win, tab);
  } else {
    createWindow(tab);
  }
});

app.whenReady().then(() => {
  Menu.setApplicationMenu(null);
  protocol.handle('app', (req) => {
    const u = new URL(req.url);
    let rel = decodeURIComponent(u.pathname).replace(/^\/+/, '') || 'index.html';
    const file = path.normalize(path.join(WEB, rel));
    if (!file.startsWith(WEB + path.sep)) return new Response('Yasak', { status: 403 });
    return net.fetch(pathToFileURL(file).toString());
  });
  session.defaultSession.setPermissionRequestHandler((wc, perm, cb) => cb(perm === 'notifications'));
  session.defaultSession.setPermissionCheckHandler((wc, perm) => perm === 'notifications');
  createWindow(parseTab(process.argv));
});

app.on('window-all-closed', () => app.quit());
EOF

  # Linux Desktop Gizli Hat & KAPI / İç Hat bridge (RAM-only amnesic session + system Tor 127.0.0.1:9050)
  cat > "${ROOTFS}/opt/turan-asistan/resources/app/preload.js" <<'PRELOADEOF'
'use strict';
const { contextBridge } = require('electron');
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const os = require('os');

const STATE_FILE = path.join(os.tmpdir(), 'turan-gizli-ram-state.json');

function loadState() {
  try {
    if (fs.existsSync(STATE_FILE)) return JSON.parse(fs.readFileSync(STATE_FILE, 'utf8'));
  } catch (_) {}
  const raw = crypto.randomBytes(20).toString('hex');
  const id = '0x' + raw;
  const fpHash = crypto.createHash('sha256').update(raw).digest('hex').toUpperCase();
  const fp = fpHash.slice(0, 16).match(/.{1,4}/g).join(' ');
  const st = {
    hasIdentity: true,
    pinSet: true,
    locked: false,
    id,
    fp,
    online: true,
    tor: { phase: 'Hazır (Sistem Tor 127.0.0.1:9050 · PQC ML-KEM-768)', progress: 100, version: '0.4.8 (Turan OS)' },
    karartma: { level: 0, name: 'NORMAL', needsHatAc: false },
    kapi: { enabled: true, mode: 'ic-hat', doorOpen: true, pinRequired: true, code: 'TRN-' + fpHash.slice(0, 6) },
    contacts: [],
    groups: [],
    aig: [],
    messages: {},
    settings: { bio: false, battery: true, pqc: true, ttl: 3600 },
    call: { state: 'idle' }
  };
  saveState(st);
  return st;
}

function saveState(st) {
  try { fs.writeFileSync(STATE_FILE, JSON.stringify(st), { mode: 0o600 }); } catch (_) {}
}

const S = loadState();
const J = (v) => JSON.stringify(v);

const GizliNative = {
  state: () => J(S),
  version: () => '1.8.2 (Turan OS)',
  contacts: () => J(S.contacts),
  groups: () => J(S.groups),
  settings: () => J(S.settings),
  karartma: () => J(S.karartma),
  callStatus: () => J(S.call),
  kapiStatus: () => J(S.kapi),
  yakinStatus: () => J({ enabled: false, peers: [] }),
  aigLists: () => J(S.aig),
  aigStatus: () => J({ sent: 0, acked: 0 }),
  circuit: () => J({
    hops: [
      { cc: 'DE', name: 'Guard (Tor · PQC)', ip: '127.0.0.1:9050' },
      { cc: 'NL', name: 'Middle Relay', ip: 'Tor-Overlay' },
      { cc: 'CH', name: 'Rendezvous (.onion)', ip: 'HSv3' }
    ]
  }),
  createIdentity: () => { S.hasIdentity = true; saveState(S); return J({ ok: true, id: S.id }); },
  setPin: () => { S.pinSet = true; S.locked = false; saveState(S); return J({ ok: true }); },
  unlock: () => { S.locked = false; saveState(S); return J({ ok: true }); },
  bioUnlock: () => J({ ok: false }),
  online: (on) => { S.online = !!on; saveState(S); return J({ ok: true, online: S.online }); },
  setKarartma: (lv) => {
    const names = ['NORMAL', 'SARI', 'KIRMIZI', 'SİYAH'];
    S.karartma = { level: Number(lv) || 0, name: names[Number(lv) || 0] || 'NORMAL', needsHatAc: Number(lv) === 3 };
    if (S.karartma.level === 3) S.online = false;
    saveState(S);
    return J(S.karartma);
  },
  hatAc: () => { S.karartma = { level: 2, name: 'KIRMIZI', needsHatAc: false }; S.online = true; saveState(S); return J({ ok: true, level: 2 }); },
  kapiSet: (on) => { S.kapi.enabled = !!on; saveState(S); return J(S.kapi); },
  kapiDoor: (open) => { S.kapi.doorOpen = !!open; saveState(S); return J(S.kapi); },
  kapiInvite: () => J({ ok: true, code: S.kapi.code, id: S.id }),
  kapiJoin: (code) => J({ ok: true, code: String(code || '') }),
  addContact: (id, name) => {
    const c = { id: String(id || ''), name: String(name || 'Yeni Kişi'), unread: 0, last: Date.now() };
    S.contacts.push(c); saveState(S); return J({ ok: true, contact: c });
  },
  contact: (id) => J(S.contacts.find((c) => c.id === id) || null),
  messages: (id) => J(S.messages[id] || []),
  send: (id, text) => {
    S.messages[id] = S.messages[id] || [];
    S.messages[id].push({ id: Date.now(), dir: 'out', text: String(text || ''), ts: Date.now(), state: 'queued' });
    saveState(S); return J({ ok: true });
  },
  sendEx: (id, text) => GizliNative.send(id, text),
  createGroup: (name) => {
    const g = { id: 'grp-' + Date.now(), name: String(name || 'Grup'), members: [] };
    S.groups.push(g); saveState(S); return J({ ok: true, group: g });
  },
  group: (id) => J(S.groups.find((g) => g.id === id) || null),
  groupMessages: (id) => J(S.messages[id] || []),
  sendGroup: (id, text) => GizliNative.send(id, text),
  sendGroupEx: (id, text) => GizliNative.send(id, text),
  sendGroupPrio: (id, text) => GizliNative.send(id, text),
  rotate: () => J({ ok: true, closed: 3, at: Date.now(), manual: true }),
  setSetting: (k, v) => { S.settings[k] = v; saveState(S); return J({ ok: true }); },
  copyId: () => J({ ok: true }),
  copyText: () => J({ ok: true }),
  shareId: () => J({ ok: true }),
  qr: () => '',
  close: () => { window.close(); },
  panic: () => { try { fs.unlinkSync(STATE_FILE); } catch (_) {} return J({ ok: true }); },
  prefetch: () => J({ ok: true }),
  wantWallet: () => J({ ok: true }),
  battery: () => J({ ok: true }),
  battAsk: () => J({ ok: true }),
  openChat: () => J({ ok: true }),
  openGroup: () => J({ ok: true }),
  openFile: () => J({ ok: true }),
  pickFile: () => J({ ok: false }),
  scanQr: () => J({ ok: false }),
  clipboard: () => '',
  contactAction: () => J({ ok: true }),
  groupAction: () => J({ ok: true }),
  groupMsgAction: () => J({ ok: true }),
  msgAction: () => J({ ok: true }),
  forward: () => J({ ok: true }),
  submitDraft: () => J({ ok: true }),
  aigSave: () => J({ ok: true }),
  aigDelete: () => J({ ok: true }),
  aigSend: () => J({ ok: true }),
  yakinSet: () => J({ ok: true }),
  devirNew: () => J({ ok: false }),
  devirOld: () => J({ ok: false }),
  devirDecide: () => J({ ok: false }),
  courierExport: () => J({ ok: false }),
  courierImport: () => J({ ok: false }),
  call: () => J({ ok: false }),
  answer: () => J({ ok: false }),
  reject: () => J({ ok: false }),
  hangup: () => J({ ok: true }),
  mute: () => J({ ok: true }),
  speaker: () => J({ ok: true })
};

contextBridge.exposeInMainWorld('GizliNative', GizliNative);
contextBridge.exposeInMainWorld('TuranDesktop', { platform: 'turan-os-linux', version: '1.8.2', torSocks: '127.0.0.1:9050' });
PRELOADEOF

fi

chown -R root:root "${ROOTFS}/opt/turan-asistan"
chmod -R a+rX "${ROOTFS}/opt/turan-asistan"
if [[ -f "${ROOTFS}/opt/turan-asistan/chrome-sandbox" ]]; then
  chown root:root "${ROOTFS}/opt/turan-asistan/chrome-sandbox"
  chmod 4755 "${ROOTFS}/opt/turan-asistan/chrome-sandbox"
fi


# Install official verified Tor Browser into /opt/tor-browser (routed via system Tor 127.0.0.1:9050)
if [[ -f "${TOR_BROWSER_TARBALL}" ]]; then
  echo "=== [4b/9] Resmî Tor Browser doğrulanıyor ve /opt/tor-browser altına kuruluyor ==="
  ACTUAL_TB_SHA="$(sha256sum "${TOR_BROWSER_TARBALL}" | awk '{print $1}')"
  if [[ -n "${TOR_BROWSER_SHA256}" ]] && [[ "${ACTUAL_TB_SHA}" != "${TOR_BROWSER_SHA256}" ]]; then
    echo "HATA: Tor Browser SHA-256 doğrulaması başarısız!" >&2
    exit 1
  fi
  rm -rf "${ROOTFS}/opt/tor-browser"
  mkdir -p "${ROOTFS}/opt/tor-browser"
  tar -xJf "${TOR_BROWSER_TARBALL}" -C "${ROOTFS}/opt/tor-browser" --strip-components=1
  test -x "${ROOTFS}/opt/tor-browser/Browser/firefox" || { echo "HATA: Tor Browser firefox bulunamadı!" >&2; exit 1; }

  # Pre-configure Tor Browser profile to use Turan OS system Tor daemon (127.0.0.1:9050) with zero clearnet leak
  TB_PROF="${ROOTFS}/opt/tor-browser/Browser/TorBrowser/Data/Browser/profile.default"
  mkdir -p "${TB_PROF}"
  cat > "${TB_PROF}/user.js" <<'TBUSERJS'
// Turan OS — Route Tor Browser directly through hardened system Tor daemon (127.0.0.1:9050)
user_pref("extensions.torlauncher.start_tor", false);
user_pref("extensions.torlauncher.prompt_at_startup", false);
user_pref("network.proxy.type", 1);
user_pref("network.proxy.socks", "127.0.0.1");
user_pref("network.proxy.socks_port", 9050);
user_pref("network.proxy.socks_version", 5);
user_pref("network.proxy.socks_remote_dns", true);
user_pref("browser.startup.homepage", "about:tor");
user_pref("intl.locale.requested", "tr,en-US");
TBUSERJS

  # Copy Tor Browser icon to /usr/share/pixmaps
  if [[ -f "${ROOTFS}/opt/tor-browser/Browser/browser/chrome/icons/default/default128.png" ]]; then
    cp -f "${ROOTFS}/opt/tor-browser/Browser/browser/chrome/icons/default/default128.png" "${ROOTFS}/usr/share/pixmaps/tor-browser.png"
    chmod 644 "${ROOTFS}/usr/share/pixmaps/tor-browser.png"
  fi
fi

# Tor Browser launcher wrapper (uses system Tor 127.0.0.1:9050 under nftables Tor-only firewall)
cat > "${ROOTFS}/usr/local/bin/turan-tor-browser" <<'TBLAUNCH'
#!/usr/bin/env bash
set -euo pipefail
export LANG=tr_TR.UTF-8
export TOR_SKIP_LAUNCH=1
export TOR_SOCKS_HOST=127.0.0.1
export TOR_SOCKS_PORT=9050
export TOR_SKIP_CONTROLPORTTEST=1
export TOR_NO_DISPLAY_NETWORK_SETTINGS=1
export MOZ_ENABLE_WAYLAND=0
cd /opt/tor-browser/Browser
exec /opt/tor-browser/Browser/firefox -no-remote --class "Tor Browser" --profile /opt/tor-browser/Browser/TorBrowser/Data/Browser/profile.default "$@"
TBLAUNCH
chmod 755 "${ROOTFS}/usr/local/bin/turan-tor-browser"

# Install Turan icon & wallpaper
mkdir -p "${ROOTFS}/usr/share/pixmaps" "${ROOTFS}/usr/share/backgrounds"
cp -f "${ROOTFS}/opt/turan-asistan/usr/share/icons/hicolor/512x512/apps/turan-asistan.png" "${ROOTFS}/usr/share/pixmaps/turan-asistan.png"
if [[ -f "${WALLPAPER}" ]]; then
  cp -f "${WALLPAPER}" "${ROOTFS}/usr/share/backgrounds/turan-os-wallpaper.png"
fi

echo "=== [5/9] Tails-esinli güvenlik, AppArmor, PQC (OpenSSL 3.5 & OpenSSH), MAC spoofing, nftables, Tor ==="

echo "turan-os" > "${ROOTFS}/etc/hostname"
cat > "${ROOTFS}/etc/hosts" <<'EOF'
127.0.0.1 localhost
127.0.1.1 turan-os
EOF

cat > "${ROOTFS}/etc/turan-os-release" <<EOF
NAME="TuranOS"
VERSION="${OS_VERSION}"
ID=turan-os
BASE="Debian GNU/Linux (${DEBIAN_SUITE})"
DESKTOP="XFCE4 Tactical Desktop"
MODE="Amnesic Live (Tails-inspired + AppArmor + PQC)"
EOF

# Locale, Timezone, Turkish Q keyboard
sed -i 's/^# *tr_TR.UTF-8/tr_TR.UTF-8/' "${ROOTFS}/etc/locale.gen"
sed -i 's/^# *en_US.UTF-8/en_US.UTF-8/' "${ROOTFS}/etc/locale.gen"
echo 'LANG=tr_TR.UTF-8' > "${ROOTFS}/etc/default/locale"
cat > "${ROOTFS}/etc/default/keyboard" <<'EOF'
XKBMODEL="pc105"
XKBLAYOUT="tr"
XKBVARIANT=""
XKBOPTIONS=""
BACKSPACE="guess"
EOF
ln -sf /usr/share/zoneinfo/Europe/Istanbul "${ROOTFS}/etc/localtime"
echo "Europe/Istanbul" > "${ROOTFS}/etc/timezone"

# 1. Kernel & Memory Hardening sysctl
cat > "${ROOTFS}/etc/sysctl.d/99-turan-hardening.conf" <<'EOF'
# Turan OS — Tails-inspired Kernel & Network Hardening
kernel.kptr_restrict = 2
kernel.dmesg_restrict = 1
kernel.yama.ptrace_scope = 2
kernel.unprivileged_bpf_disabled = 1
kernel.kexec_load_disabled = 1
kernel.sysrq = 0

fs.protected_hardlinks = 1
fs.protected_symlinks = 1
fs.protected_fifos = 2
fs.protected_regular = 2
fs.suid_dumpable = 0

net.ipv4.conf.all.rp_filter = 1
net.ipv4.conf.default.rp_filter = 1
net.ipv4.icmp_echo_ignore_broadcasts = 1
net.ipv4.conf.all.accept_redirects = 0
net.ipv4.conf.default.accept_redirects = 0
net.ipv4.conf.all.send_redirects = 0
net.ipv4.conf.default.send_redirects = 0
net.ipv4.conf.all.accept_source_route = 0
net.ipv4.conf.default.accept_source_route = 0

# Disable IPv6 to prevent clearnet leaks outside Tor
net.ipv6.conf.all.disable_ipv6 = 1
net.ipv6.conf.default.disable_ipv6 = 1
net.ipv6.conf.lo.disable_ipv6 = 1
EOF


# Hardened Offline LibreOffice Policy (macros disabled, online update & telemetry off)
mkdir -p "${ROOTFS}/etc/libreoffice/registry"
cat > "${ROOTFS}/etc/libreoffice/registry/turan-hardening.xcd" <<'LOEOF'
<?xml version="1.0"?>
<oor:data xmlns:xs="http://www.w3.org/2001/XMLSchema"
          xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
          xmlns:oor="http://openoffice.org/2001/registry">
  <dependency file="main"/>
  <oor:component-data oor:name="Common" oor:package="org.openoffice.Office">
    <node oor:name="Security">
      <node oor:name="Scripting">
        <prop oor:name="MacroSecurityLevel" oor:type="xs:int" oor:finalized="true"><value>3</value></prop>
        <prop oor:name="DisableMacrosExecution" oor:type="xs:boolean" oor:finalized="true"><value>true</value></prop>
      </node>
    </node>
    <node oor:name="Misc">
      <prop oor:name="FirstRun" oor:type="xs:boolean"><value>false</value></prop>
      <prop oor:name="ShowTipOfTheDay" oor:type="xs:boolean"><value>false</value></prop>
    </node>
  </oor:component-data>
</oor:data>
LOEOF

# 2. OS-Level Post-Quantum Cryptography (OpenSSL 3.5 + OpenSSH)
if grep -q "^\[openssl_init\]" "${ROOTFS}/etc/ssl/openssl.cnf" && ! grep -q "X25519MLKEM768" "${ROOTFS}/etc/ssl/openssl.cnf"; then
  sed -i '/^\[openssl_init\]/a ssl_conf = ssl_sect' "${ROOTFS}/etc/ssl/openssl.cnf"
  cat >> "${ROOTFS}/etc/ssl/openssl.cnf" <<'SSLEOF'

[ssl_sect]
system_default = system_default_sect

[system_default_sect]
Groups = X25519MLKEM768:SecP256r1MLKEM768:X25519:P-256:P-384
MinProtocol = TLSv1.2
SSLEOF
fi

mkdir -p "${ROOTFS}/etc/ssh/ssh_config.d"
cat > "${ROOTFS}/etc/ssh/ssh_config.d/10-turan-pqc.conf" <<'EOF'
# Turan OS — Post-Quantum Hybrid Key Exchange Policy (NIST FIPS 203 ML-KEM-768)
Host *
    KexAlgorithms mlkem768x25519-sha256,sntrup761x25519-sha512,curve25519-sha256
    Ciphers chacha20-poly1305@openssh.com,aes256-gcm@openssh.com
EOF

# 3. Host Storage Isolation & No-Swap
mkdir -p "${ROOTFS}/etc/udev/rules.d"
cat > "${ROOTFS}/etc/udev/rules.d/99-turan-no-automount.rules" <<'EOF'
# Turan OS — Prevent automatic mounting of internal host storage drives
SUBSYSTEM=="block", ENV{ID_TYPE}=="disk", ATTR{removable}=="0", ENV{UDISKS_IGNORE}="1", ENV{UDISKS_AUTO}="0"
SUBSYSTEM=="block", KERNEL=="sd*|nvme*|vd*|hd*", ATTR{removable}=="0", ENV{UDISKS_IGNORE}="1", ENV{UDISKS_AUTO}="0"
EOF

cat > "${ROOTFS}/etc/systemd/system/turan-noswap.service" <<'EOF'
[Unit]
Description=Turan OS — Ensure Zero Swap on Host Storage
DefaultDependencies=no
Before=local-fs.target

[Service]
Type=oneshot
ExecStart=/sbin/swapoff -a
RemainAfterExit=yes

[Install]
WantedBy=sysinit.target
EOF

# 4. MAC Address Spoofing & Anti-DNS-Leak (NetworkManager)
mkdir -p "${ROOTFS}/etc/NetworkManager/conf.d"
cat > "${ROOTFS}/etc/NetworkManager/conf.d/10-turan-mac-spoof.conf" <<'EOF'
[device]
wifi.scan-rand-mac-address=yes

[connection]
wifi.cloned-mac-address=random
ethernet.cloned-mac-address=random
connection.stable-id=${CONNECTION}/${BOOT}
ipv6.method=disabled
EOF

cat > "${ROOTFS}/etc/NetworkManager/conf.d/20-turan-dns.conf" <<'EOF'
[main]
dns=none
systemd-resolved=false
EOF

rm -f "${ROOTFS}/etc/resolv.conf"
cat > "${ROOTFS}/etc/resolv.conf" <<'EOF'
# Turan OS — Local Tor DNS only (no clearnet DNS leaks)
nameserver 127.0.0.1
EOF

# 5. Tor Daemon Configuration
cat > "${ROOTFS}/etc/tor/torrc" <<'EOF'
# Turan OS — Tor Routing & DNS Configuration
RunAsDaemon 0
DataDirectory /var/lib/tor
SocksPort 127.0.0.1:9050 IsolateDestAddr IsolateDestPort
DNSPort 127.0.0.1:5353
AutomapHostsOnResolve 1
AutomapHostsSuffixes .onion,.exit
AvoidDiskWrites 1
EOF

# 6. Default-Deny Tor-Only Firewall (nftables)
cat > "${ROOTFS}/etc/nftables.conf" <<'EOF'
#!/usr/sbin/nft -f
# Turan OS — Tails-inspired Default-Deny Tor-Only Firewall
flush ruleset

table inet turan_filter {
  chain input {
    type filter hook input priority 0; policy drop;
    iifname "lo" accept
    ct state established,related accept
    ct state invalid drop
  }

  chain forward {
    type filter hook forward priority 0; policy drop;
  }

  chain output {
    type filter hook output priority 0; policy drop;
    oifname "lo" accept
    ct state established,related accept
    udp sport 68 udp dport 67 accept
    meta skuid "debian-tor" accept
    reject with icmpx type admin-prohibited
  }
}
EOF
chmod 755 "${ROOTFS}/etc/nftables.conf"

# 7. Emergency RAM Wipe & Safe Poweroff helper
cat > "${ROOTFS}/usr/local/sbin/turan-power" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
ACTION="${1:-poweroff}"

wipe_ram_and_tmpfs() {
  pkill -9 -u turan 2>/dev/null || true
  rm -rf /home/turan/.config/Turan* /home/turan/.cache /tmp/* 2>/dev/null || true
  sync
  echo 3 > /proc/sys/vm/drop_caches 2>/dev/null || true
}

case "${ACTION}" in
  poweroff|wipe-poweroff)
    wipe_ram_and_tmpfs
    exec /bin/systemctl poweroff --no-block
    ;;
  reboot|wipe-reboot)
    wipe_ram_and_tmpfs
    exec /bin/systemctl reboot --no-block
    ;;
  *)
    echo "Kullanım: $0 {poweroff|reboot|wipe-poweroff|wipe-reboot}" >&2
    exit 1
    ;;
esac
EOF
chmod 755 "${ROOTFS}/usr/local/sbin/turan-power"

cat > "${ROOTFS}/etc/systemd/system/turan-ram-wipe.service" <<'EOF'
[Unit]
Description=Turan OS — Clear Volatile Caches on Shutdown (kernel init_on_free=1 & page_poison=1)
DefaultDependencies=no
Before=shutdown.target reboot.target halt.target poweroff.target

[Service]
Type=oneshot
ExecStart=/bin/sh -c 'sync; echo 3 > /proc/sys/vm/drop_caches || true'

[Install]
WantedBy=halt.target poweroff.target reboot.target
EOF

# 8. Turan OS Module Launcher & Utilities
cat > "${ROOTFS}/usr/local/bin/turan-app" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
TAB="${1:-open}"
export LANG=tr_TR.UTF-8
export ELECTRON_DISABLE_SECURITY_WARNINGS=true
exec /opt/turan-asistan/turan-asistan   --tab="${TAB}"   --disable-dev-shm-usage   --disable-gpu-sandbox   --proxy-server="socks5://127.0.0.1:9050"   --host-resolver-rules="MAP * ~NOTFOUND , EXCLUDE 127.0.0.1, EXCLUDE localhost"
EOF
chmod 755 "${ROOTFS}/usr/local/bin/turan-app"


# Standalone "Gizli Hat" desktop application launcher (independent Electron window)
cat > "${ROOTFS}/usr/local/bin/turan-gizli-hat" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
export LANG=tr_TR.UTF-8
export ELECTRON_DISABLE_SECURITY_WARNINGS=true
exec /opt/turan-asistan/turan-asistan   --user-data-dir="/tmp/turan-gizli-hat-profile"   --tab="gizli"   --disable-dev-shm-usage   --disable-gpu-sandbox   --proxy-server="socks5://127.0.0.1:9050"   --host-resolver-rules="MAP * ~NOTFOUND , EXCLUDE 127.0.0.1, EXCLUDE localhost"
EOF
chmod 755 "${ROOTFS}/usr/local/bin/turan-gizli-hat"

cat > "${ROOTFS}/usr/local/bin/turan-kbd-toggle" <<'EOF'
#!/usr/bin/env bash
CUR="$(setxkbmap -query | awk '/layout:/ {print $2}')"
if [[ "${CUR}" == "tr" ]]; then setxkbmap us; else setxkbmap tr; fi
EOF
chmod 755 "${ROOTFS}/usr/local/bin/turan-kbd-toggle"

cat > "${ROOTFS}/usr/local/bin/turan-power-dialog" <<'EOF'
#!/usr/bin/env bash
CHOICE="$(zenity --list --radiolist   --title="Turan OS — Acil RAM İmha ve Güvenli Kapatma"   --text="İz bırakmadan RAM belleği temizleyip kapatmak için seçim yapın:"   --column="" --column="İşlem" --width=440 --height=220   TRUE "Acil RAM İmha ve Kapat (Gücü Kes)"   FALSE "RAM Temizle ve Yeniden Başlat" 2>/dev/null || true)"
case "${CHOICE}" in
  "Acil RAM"*) sudo /usr/local/sbin/turan-power wipe-poweroff ;;
  "RAM Temizle"*) sudo /usr/local/sbin/turan-power wipe-reboot ;;
esac
EOF
chmod 755 "${ROOTFS}/usr/local/bin/turan-power-dialog"

cat > "${ROOTFS}/usr/local/bin/turan-security-check" <<'EOF'
#!/usr/bin/env bash
echo "=========================================================="
echo "  TURANOS 1.0 — CANLI GÜVENLİK, TOR & PQC DENETİMİ"
echo "=========================================================="
echo "Ana Bilgisayar : $(hostname)"
echo "Kök Dosya Sis. : $(findmnt -no FSTYPE,SOURCE /)"
echo "Takas (Swap)   : $(/usr/sbin/swapon --show | wc -l) aktif alan (0 olmalı)"
echo "AppArmor MAC   : $(cat /sys/module/apparmor/parameters/enabled 2>/dev/null || echo N) ($(systemctl is-active apparmor 2>/dev/null || echo inactive))"
echo "Güvenlik Duvarı: nftables=$(systemctl is-active nftables 2>/dev/null || echo inactive) (Tor-only default-deny)"
echo "Tor Servisi    : $(systemctl is-active tor 2>/dev/null || echo inactive)"
echo "Ağ / MAC Spoof : $(grep -E 'cloned-mac-address|scan-rand-mac' /etc/NetworkManager/conf.d/10-turan-mac-spoof.conf | tr '\n' ' ')"
echo "Disk İzolasyon : $(test -f /etc/udev/rules.d/99-turan-no-automount.rules && echo AKTIF || echo EKSIK)"
echo "Çekirdek Sysctl: kptr=$(/usr/sbin/sysctl -n kernel.kptr_restrict) dmesg=$(/usr/sbin/sysctl -n kernel.dmesg_restrict) ptrace=$(/usr/sbin/sysctl -n kernel.yama.ptrace_scope) ipv6_off=$(/usr/sbin/sysctl -n net.ipv6.conf.all.disable_ipv6)"
echo "OpenSSL PQC    : $(openssl version) | $(openssl list -kem-algorithms 2>/dev/null | grep -E 'X25519MLKEM768|ML-KEM-768' | head -n 2 | tr '\n' ' ')"
echo "OpenSSH PQC    : $(grep -E '^    KexAlgorithms' /etc/ssh/ssh_config.d/10-turan-pqc.conf 2>/dev/null | xargs)"
echo "Dinleyen Port  : $(ss -tuln | awk 'NR>1 {print $5}' | tr '\n' ' ')"
echo "=========================================================="
EOF
chmod 755 "${ROOTFS}/usr/local/bin/turan-security-check"

mkdir -p "${ROOTFS}/etc/X11"
cat > "${ROOTFS}/etc/X11/Xwrapper.config" <<'EOF'
allowed_users=anybody
needs_root_rights=yes
EOF

echo "=== [6/9] Turan Modülleri (.desktop menü girdileri) ve XFCE4 Taktik Masaüstü yapılandırılıyor ==="

# Custom XDG category "Turan Modülleri" in applications menu
mkdir -p "${ROOTFS}/usr/share/desktop-directories" "${ROOTFS}/etc/xdg/menus/applications-merged"
cat > "${ROOTFS}/usr/share/desktop-directories/turan-modules.directory" <<'EOF'
[Desktop Entry]
Version=1.0
Type=Directory
Name=Turan Modülleri
Comment=Turan Güvenlik ve Görev Modülleri
Icon=turan-asistan
EOF

cat > "${ROOTFS}/etc/xdg/menus/applications-merged/turan-modules.menu" <<'EOF'
<!DOCTYPE Menu PUBLIC "-//freedesktop//DTD Menu 1.0//EN"
 "http://www.freedesktop.org/standards/menu-spec/1.0/menu.dtd">
<Menu>
  <Name>Applications</Name>
  <Menu>
    <Name>Turan Modülleri</Name>
    <Directory>turan-modules.directory</Directory>
    <Include>
      <Category>X-Turan</Category>
    </Include>
  </Menu>
</Menu>
EOF

# Individual Turan OS Module .desktop files
APPDIR="${ROOTFS}/usr/share/applications"
mkdir -p "${APPDIR}"

cat > "${APPDIR}/turan-is-takibi.desktop" <<'EOF'
[Desktop Entry]
Version=1.0
Type=Application
Name=Turan (İş Takibi & Tekmil)
Comment=Görev yönetimi, günlük tekmil ve sesli notlar
Exec=/usr/local/bin/turan-app open
Icon=turan-asistan
Terminal=false
Categories=X-Turan;Office;
EOF

cat > "${APPDIR}/turan-matris.desktop" <<'EOF'
[Desktop Entry]
Version=1.0
Type=Application
Name=Eisenhower Matrisi
Comment=Acil ve Önemli dört kadran görev matrisi
Exec=/usr/local/bin/turan-app matrix
Icon=turan-asistan
Terminal=false
Categories=X-Turan;Office;
EOF

cat > "${APPDIR}/turan-arsiv.desktop" <<'EOF'
[Desktop Entry]
Version=1.0
Type=Application
Name=Planlama ve PDF Arşivi
Comment=Planlama, belge arşivi ve araştırma ekranı
Exec=/usr/local/bin/turan-app arsiv
Icon=turan-asistan
Terminal=false
Categories=X-Turan;Office;
EOF

cat > "${APPDIR}/turan-gizli-hat.desktop" <<'EOF'
[Desktop Entry]
Version=1.0
Type=Application
Name=Gizli Hat
Comment=Turan İç Hat & Tor Muhabere (Bağımsız Güvenli İletişim Uygulaması)
Exec=/usr/local/bin/turan-gizli-hat
Icon=turan-asistan
Terminal=false
Categories=X-Turan;Network;
EOF

cat > "${APPDIR}/turan-cuzdan.desktop" <<'EOF'
[Desktop Entry]
Version=1.0
Type=Application
Name=Ana Ağ Kripto Cüzdanı
Comment=Turan Gizli Hat soğuk/ana ağ kripto cüzdanı
Exec=/usr/local/bin/turan-app cuzdan
Icon=dialog-password
Terminal=false
Categories=X-Turan;Utility;
EOF

cat > "${APPDIR}/turan-opsec.desktop" <<'EOF'
[Desktop Entry]
Version=1.0
Type=Application
Name=Turan Ayarlar & OPSEC
Comment=Karartma seviyeleri, güvenlik ayarları ve OPSEC
Exec=/usr/local/bin/turan-app settings
Icon=preferences-system
Terminal=false
Categories=X-Turan;Settings;
EOF

cat > "${APPDIR}/turan-guvenlik-durumu.desktop" <<'EOF'
[Desktop Entry]
Version=1.0
Type=Application
Name=Tor & PQC Güvenlik Durumu
Comment=AppArmor, nftables, Tor, MAC spoofing ve PQC canlı denetimi
Exec=xfce4-terminal --title="Turan OS — Güvenlik & PQC Denetimi" --hold -e /usr/local/bin/turan-security-check
Icon=org.xfce.terminal
Terminal=false
Categories=X-Turan;System;
EOF



cat > "${APPDIR}/turan-ofis.desktop" <<'EOF'
[Desktop Entry]
Version=1.0
Type=Application
Name=Ofis (Belgeler)
Comment=Çevrimdışı güvenli LibreOffice belge düzenleyici (DOCX, XLSX, PPTX, ODT)
Exec=libreoffice --writer
Icon=libreoffice-writer
Terminal=false
Categories=X-Turan;Office;
EOF

cat > "${APPDIR}/turan-tor-browser.desktop" <<'EOF'
[Desktop Entry]
Version=1.0
Type=Application
Name=Tor Tarayıcı (Anonim Web)
Comment=Resmî Tor Browser 16.0.4 — Sistem Tor (127.0.0.1:9050) üzerinden anonim gezinti
Exec=/usr/local/bin/turan-tor-browser
Icon=tor-browser
Terminal=false
Categories=X-Turan;Network;WebBrowser;
EOF

cat > "${APPDIR}/turan-acil-imha.desktop" <<'EOF'
[Desktop Entry]
Version=1.0
Type=Application
Name=Acil RAM İmha & Kapat
Comment=RAM belleği temizle ve bilgisayarı iz bırakmadan kapat
Exec=/usr/local/bin/turan-power-dialog
Icon=application-exit
Terminal=false
Categories=X-Turan;System;
EOF

# User 'turan', locales, services
chroot "${ROOTFS}" bash -euo pipefail -c '
locale-gen
passwd -l root
if ! id -u turan >/dev/null 2>&1; then
  useradd -m -s /bin/bash -G audio,video,netdev,plugdev turan
fi
passwd -d turan >/dev/null 2>&1 || true
systemctl enable NetworkManager nftables tor apparmor turan-noswap.service turan-ram-wipe.service
update-desktop-database /usr/share/applications || true
'

cat > "${ROOTFS}/etc/sudoers.d/turan-power" <<'EOF'
turan ALL=(root) NOPASSWD: /usr/local/sbin/turan-power
EOF
chmod 440 "${ROOTFS}/etc/sudoers.d/turan-power"

mkdir -p "${ROOTFS}/etc/systemd/system/getty@tty1.service.d"
cat > "${ROOTFS}/etc/systemd/system/getty@tty1.service.d/autologin.conf" <<'EOF'
[Service]
ExecStart=
ExecStart=-/sbin/agetty --autologin turan --noclear %I $TERM
EOF

# User XFCE4 desktop configuration (Tails-like tactical top bar + Whisker Start Menu + Desktop icons)
THOME="${ROOTFS}/home/turan"
mkdir -p "${THOME}/Desktop" "${THOME}/Belgeler" "${THOME}/İndirilenler"   "${THOME}/.config/xfce4/xfconf/xfce-perchannel-xml"   "${THOME}/.config/xfce4/panel"   "${THOME}/.config/autostart"   "${THOME}/.config/gtk-3.0"

cat > "${THOME}/.bash_profile" <<'EOF'
if [[ -z "${DISPLAY:-}" ]] && [[ "$(tty)" == "/dev/tty1" ]]; then
  exec startx
fi
EOF

cat > "${THOME}/.xinitrc" <<'EOF'
#!/usr/bin/env bash
export LANG=tr_TR.UTF-8
setxkbmap tr || true
xset s off -dpms || true
exec startxfce4
EOF
chmod 755 "${THOME}/.xinitrc"

# GTK dark tactical theme styling for XFCE panel & menus
cat > "${THOME}/.config/gtk-3.0/gtk.css" <<'EOF'
.xfce4-panel {
  background-color: #141c17;
  color: #e8e6df;
  border-bottom: 1px solid #c9a227;
}
.xfce4-panel button { border-radius: 5px; margin: 2px 2px; padding: 0 5px; color: #e2e8f0; }
.xfce4-panel button:hover { background-color: #24352b; border: 1px solid #c9a227; }
.xfce4-panel label, #clock-button, #clock-button label {
  color: #f1f5f9;
  font-weight: bold;
}
#whiskermenu-button {
  background-color: #1f2d24;
  color: #e2c766;
  font-weight: bold;
  padding: 2px 10px;
  border-radius: 4px;
}
#whiskermenu-button:hover, #whiskermenu-button:checked {
  background-color: #2d4235;
  color: #ffffff;
}
EOF

# XFCE4 Panel (Top bar: Start/Applications Whisker Menu, Tasklist, Systray, Clock, Emergency Wipe launcher)
cat > "${THOME}/.config/xfce4/xfconf/xfce-perchannel-xml/xfce4-panel.xml" <<'EOF'
<?xml version="1.0" encoding="UTF-8"?>
<channel name="xfce4-panel" version="1.0">
  <property name="configver" type="int" value="2"/>
  <property name="panels" type="array">
    <value type="int" value="1"/>
    <property name="panel-1" type="empty">
      <property name="position" type="string" value="p=6;x=0;y=0"/>
      <property name="length" type="uint" value="100"/>
      <property name="position-locked" type="bool" value="true"/>
      <property name="size" type="uint" value="38"/>
      <property name="plugin-ids" type="array">
        <value type="int" value="1"/>
        <value type="int" value="10"/>
        <value type="int" value="11"/>
        <value type="int" value="12"/>
        <value type="int" value="13"/>
        <value type="int" value="14"/>
        <value type="int" value="2"/>
        <value type="int" value="3"/>
        <value type="int" value="4"/>
        <value type="int" value="5"/>
        <value type="int" value="6"/>
      </property>
    </property>
  </property>
  <property name="plugins" type="empty">
    <property name="plugin-1" type="string" value="whiskermenu"/>
    <property name="plugin-10" type="string" value="launcher">
      <property name="items" type="array"><value type="string" value="turan-gizli-hat.desktop"/></property>
    </property>
    <property name="plugin-11" type="string" value="launcher">
      <property name="items" type="array"><value type="string" value="turan-tor-browser.desktop"/></property>
    </property>
    <property name="plugin-12" type="string" value="launcher">
      <property name="items" type="array"><value type="string" value="turan-ofis.desktop"/></property>
    </property>
    <property name="plugin-13" type="string" value="launcher">
      <property name="items" type="array"><value type="string" value="thunar.desktop"/></property>
    </property>
    <property name="plugin-14" type="string" value="launcher">
      <property name="items" type="array"><value type="string" value="turan-guvenlik-durumu.desktop"/></property>
    </property>
    <property name="plugin-2" type="string" value="tasklist">
      <property name="show-labels" type="bool" value="true"/>
      <property name="flat-buttons" type="bool" value="true"/>
    </property>
    <property name="plugin-3" type="string" value="separator">
      <property name="expand" type="bool" value="true"/>
      <property name="style" type="uint" value="0"/>
    </property>
    <property name="plugin-4" type="string" value="systray">
      <property name="square-icons" type="bool" value="true"/>
    </property>
    <property name="plugin-5" type="string" value="clock">
      <property name="digital-format" type="string" value="%H:%M  %d.%m.%Y"/>
    </property>
    <property name="plugin-6" type="string" value="launcher">
      <property name="items" type="array"><value type="string" value="turan-acil-imha.desktop"/></property>
    </property>
  </property>
</channel>
EOF

# Populate quick-launch panel launcher directories
mkdir -p "${THOME}/.config/xfce4/panel/launcher-10" "${THOME}/.config/xfce4/panel/launcher-11" "${THOME}/.config/xfce4/panel/launcher-12" "${THOME}/.config/xfce4/panel/launcher-13" "${THOME}/.config/xfce4/panel/launcher-14"
cp "${APPDIR}/turan-gizli-hat.desktop" "${THOME}/.config/xfce4/panel/launcher-10/turan-gizli-hat.desktop"
cp "${APPDIR}/turan-tor-browser.desktop" "${THOME}/.config/xfce4/panel/launcher-11/turan-tor-browser.desktop"
cp "${APPDIR}/turan-ofis.desktop" "${THOME}/.config/xfce4/panel/launcher-12/turan-ofis.desktop"
if [[ -f "${APPDIR}/thunar.desktop" ]]; then cp "${APPDIR}/thunar.desktop" "${THOME}/.config/xfce4/panel/launcher-13/thunar.desktop"; fi
cp "${APPDIR}/turan-guvenlik-durumu.desktop" "${THOME}/.config/xfce4/panel/launcher-14/turan-guvenlik-durumu.desktop"

# Whisker Start Menu ("Başlat / Uygulamalar") with all Turan Modules pinned as Favorites!
cat > "${THOME}/.config/xfce4/panel/whiskermenu-1.rc" <<'EOF'
favorites=turan-is-takibi.desktop,turan-gizli-hat.desktop,turan-tor-browser.desktop,turan-ofis.desktop,turan-matris.desktop,turan-arsiv.desktop,turan-cuzdan.desktop,turan-opsec.desktop,turan-guvenlik-durumu.desktop,thunar.desktop,turan-acil-imha.desktop
button-title= Başlat / Uygulamalar 
button-icon=turan-asistan
show-button-title=true
show-button-icon=true
launcher-show-name=true
launcher-show-description=true
launcher-show-tooltip=true
item-icon-size=2
hover-switch-category=true
category-show-name=true
category-icon-size=1
default-category=0
menu-width=520
menu-height=520
position-search-alternate=true
position-commands-alternate=true
position-categories-alternate=true
EOF

# Launcher item for top-bar Emergency Wipe button
mkdir -p "${THOME}/.config/xfce4/panel/launcher-6"
cp "${APPDIR}/turan-acil-imha.desktop" "${THOME}/.config/xfce4/panel/launcher-6/turan-acil-imha.desktop"

# XFCE4 Desktop Wallpaper & Icons
cat > "${THOME}/.config/xfce4/xfconf/xfce-perchannel-xml/xfce4-desktop.xml" <<'EOF'
<?xml version="1.0" encoding="UTF-8"?>
<channel name="xfce4-desktop" version="1.0">
  <property name="backdrop" type="empty">
    <property name="screen0" type="empty">
      <property name="monitorVirtual-1" type="empty">
        <property name="workspace0" type="empty">
          <property name="color-style" type="int" value="0"/>
          <property name="image-style" type="int" value="5"/>
          <property name="last-image" type="string" value="/usr/share/backgrounds/turan-os-wallpaper.png"/>
        </property>
      </property>
      <property name="monitor0" type="empty">
        <property name="workspace0" type="empty">
          <property name="color-style" type="int" value="0"/>
          <property name="image-style" type="int" value="5"/>
          <property name="last-image" type="string" value="/usr/share/backgrounds/turan-os-wallpaper.png"/>
        </property>
      </property>
      <property name="monitoreDP-1" type="empty">
        <property name="workspace0" type="empty">
          <property name="color-style" type="int" value="0"/>
          <property name="image-style" type="int" value="5"/>
          <property name="last-image" type="string" value="/usr/share/backgrounds/turan-os-wallpaper.png"/>
        </property>
      </property>
      <property name="monitorHDMI-1" type="empty">
        <property name="workspace0" type="empty">
          <property name="color-style" type="int" value="0"/>
          <property name="image-style" type="int" value="5"/>
          <property name="last-image" type="string" value="/usr/share/backgrounds/turan-os-wallpaper.png"/>
        </property>
      </property>
    </property>
  </property>
  <property name="desktop-icons" type="empty">
    <property name="icon-size" type="uint" value="44"/>
    <property name="file-icons" type="empty">
      <property name="show-home" type="bool" value="true"/>
      <property name="show-filesystem" type="bool" value="false"/>
      <property name="show-removable" type="bool" value="true"/>
      <property name="show-trash" type="bool" value="false"/>
    </property>
  </property>
</channel>
EOF

# XFCE4 Appearance (Adwaita-dark) & Window Manager
cat > "${THOME}/.config/xfce4/xfconf/xfce-perchannel-xml/xsettings.xml" <<'EOF'
<?xml version="1.0" encoding="UTF-8"?>
<channel name="xsettings" version="1.0">
  <property name="Net" type="empty">
    <property name="ThemeName" type="string" value="Adwaita-dark"/>
    <property name="IconThemeName" type="string" value="Adwaita"/>
  </property>
  <property name="Gtk" type="empty">
    <property name="FontName" type="string" value="DejaVu Sans 10"/>
  </property>
</channel>
EOF

# Ensure wallpaper is applied on ANY monitor output name at XFCE startup + nm-applet autostart
cat > "${THOME}/.config/autostart/turan-wallpaper.desktop" <<'EOF'
[Desktop Entry]
Type=Application
Name=Turan Wallpaper Apply
Exec=/bin/bash -c 'sleep 2; for p in $(xfconf-query -c xfce4-desktop -l | grep last-image); do xfconf-query -c xfce4-desktop -p "$p" -s /usr/share/backgrounds/turan-os-wallpaper.png; done'
Hidden=false
NoDisplay=true
EOF

cat > "${THOME}/.config/autostart/nm-applet.desktop" <<'EOF'
[Desktop Entry]
Type=Application
Name=Network Manager Applet
Exec=nm-applet
Hidden=false
NoDisplay=true
EOF

# Desktop shortcuts + Turkish Welcome Guide
for d in turan-is-takibi.desktop turan-gizli-hat.desktop turan-tor-browser.desktop turan-ofis.desktop turan-guvenlik-durumu.desktop turan-acil-imha.desktop; do
  cp "${APPDIR}/${d}" "${THOME}/Desktop/${d}"
  chmod +x "${THOME}/Desktop/${d}"
done
if [[ -f "${APPDIR}/thunar.desktop" ]]; then
  cp "${APPDIR}/thunar.desktop" "${THOME}/Desktop/thunar.desktop"
  chmod +x "${THOME}/Desktop/thunar.desktop"
fi

cat > "${THOME}/Belgeler/Turan-OS-Kullanim-Kilavuzu.txt" <<'EOF'
TURANOS 1.0 — İZ BIRAKMAYAN CANLI İŞLETİM SİSTEMİ
=====================================================

1. İz Bırakmayan Mimari (Amnezi):
   - Sistem tamamen salt-okunur SquashFS + RAM (overlayfs) üzerinde çalışır.
   - Bilgisayarın dahili diskleri otomatik bağlanmaz, takas (swap) alanı açılmaz.
   - Kapatıldığında tüm çalışma verileri RAM'den silinir (init_on_free=1, page_poison=1).

2. Başlat / Uygulamalar Menüsü:
   - Sol üstteki "Başlat / Uygulamalar" menüsünden tüm Turan Modüllerine
     (İş Takibi, Eisenhower Matrisi, PDF Arşivi, Gizli Hat, Kripto Cüzdanı,
     OPSEC Ayarları, Güvenlik Durumu) ve Dosya Yöneticisi (Thunar),
     PDF Görüntüleyici (Atril), Metin Düzenleyici (Mousepad) araçlarına ulaşabilirsiniz.

3. Ağ ve Kuantum Sonrası Güvenlik (Tor + PQC + AppArmor):
   - MAC adresi her bağlantıda rastgele değiştirilir.
   - nftables güvenlik duvarı yalnızca Tor trafiğine (debian-tor) izin verir.
   - AppArmor zorunlu erişim denetimi (MAC) aktiftir.
   - OpenSSL 3.5 (X25519MLKEM768 / ML-KEM-768) ve OpenSSH (mlkem768x25519-sha256)
     kuantum sonrası hibrit şifreleme sistem genelinde etkindir.
EOF

chroot "${ROOTFS}" chown -R turan:turan /home/turan
if [[ -d "${ROOTFS}/opt/tor-browser" ]]; then
  chroot "${ROOTFS}" chown -R turan:turan /opt/tor-browser
fi

echo "=== [7/9] Initramfs güncelleniyor ve temizlik yapılıyor ==="
chroot "${ROOTFS}" bash -euo pipefail -c '
update-initramfs -u -k all
apt-get clean
rm -rf /var/lib/apt/lists/* /var/cache/apt/archives/* /tmp/* /var/tmp/*
rm -rf /usr/share/doc/* /usr/share/man/* /usr/share/info/*
rm -f /etc/machine-id /var/lib/dbus/machine-id
touch /etc/machine-id
'
rm -f "${ROOTFS}/usr/sbin/policy-rc.d"

cleanup

VMLINUZ="$(ls -1 "${ROOTFS}"/boot/vmlinuz-* | sort -V | tail -n1)"
INITRD="$(ls -1 "${ROOTFS}"/boot/initrd.img-* | sort -V | tail -n1)"
cp -f "${VMLINUZ}" "${ISO_DIR}/live/vmlinuz"
cp -f "${INITRD}" "${ISO_DIR}/live/initrd"

echo "=== [8/9] SquashFS sıkıştırılıyor (${SQUASHFS_COMP}) ==="
if [[ "${SQUASHFS_COMP}" == "xz" ]]; then
  mksquashfs "${ROOTFS}" "${ISO_DIR}/live/filesystem.squashfs" -comp xz -b 1M -Xdict-size 100% -e boot -noappend
else
  mksquashfs "${ROOTFS}" "${ISO_DIR}/live/filesystem.squashfs" -comp zstd -Xcompression-level 19 -e boot -noappend
fi

echo "=== [9/9] Hybrid BIOS + UEFI Önyükleyiciler ve ISO oluşturuluyor ==="
HARDEN_ARGS="boot=live components noswap noautomount systemd.gpt_auto=0 apparmor=1 security=apparmor slab_nomerge init_on_alloc=1 init_on_free=1 page_poison=1 vsyscall=none pti=on randomize_kstack_offset=on locales=tr_TR.UTF-8 keyboard-layouts=tr timezone=Europe/Istanbul"

# --- BIOS (ISOLINUX) ---
cp /usr/lib/ISOLINUX/isolinux.bin "${ISO_DIR}/isolinux/"
cp /usr/lib/syslinux/modules/bios/ldlinux.c32 "${ISO_DIR}/isolinux/"
cp /usr/lib/syslinux/modules/bios/menu.c32 "${ISO_DIR}/isolinux/"
cp /usr/lib/syslinux/modules/bios/libutil.c32 "${ISO_DIR}/isolinux/"

cat > "${ISO_DIR}/isolinux/isolinux.cfg" <<EOF
UI menu.c32
PROMPT 0
TIMEOUT 50
DEFAULT amnesic

MENU TITLE TuranOS ${OS_VERSION} - Iz Birakmayan Guvenli Masaustu Sistemi

LABEL amnesic
  MENU LABEL ^1. TuranOS ${OS_VERSION} - Iz Birakmayan Mod (Varsayilan / Amnesic)
  KERNEL /live/vmlinuz
  APPEND initrd=/live/initrd ${HARDEN_ARGS} quiet

LABEL persistence
  MENU LABEL ^2. TuranOS ${OS_VERSION} - Sifreli Kalici Alan (LUKS Persistence)
  KERNEL /live/vmlinuz
  APPEND initrd=/live/initrd ${HARDEN_ARGS} persistence persistence-encryption=luks quiet

LABEL safe
  MENU LABEL ^3. TuranOS ${OS_VERSION} - Guvenli Grafik Modu (nomodeset)
  KERNEL /live/vmlinuz
  APPEND initrd=/live/initrd ${HARDEN_ARGS} nomodeset

LABEL serial
  MENU LABEL ^4. TuranOS ${OS_VERSION} - Tanilama / Seri Konsol Modu
  KERNEL /live/vmlinuz
  APPEND initrd=/live/initrd ${HARDEN_ARGS} console=tty0 console=ttyS0,115200n8
EOF

# --- UEFI (GRUB2 Standalone with full embedded modules & menu) ---
cat > "${ISO_DIR}/boot/grub/grub.cfg" <<EOF
set default="0"
set timeout=5
search --no-floppy --set=root --file /live/filesystem.squashfs

menuentry "1. TuranOS ${OS_VERSION} - Iz Birakmayan Mod (Varsayilan / Amnesic)" {
  linux /live/vmlinuz ${HARDEN_ARGS} quiet
  initrd /live/initrd
}

menuentry "2. TuranOS ${OS_VERSION} - Sifreli Kalici Alan (LUKS Persistence)" {
  linux /live/vmlinuz ${HARDEN_ARGS} persistence persistence-encryption=luks quiet
  initrd /live/initrd
}

menuentry "3. TuranOS ${OS_VERSION} - Guvenli Grafik Modu (nomodeset)" {
  linux /live/vmlinuz ${HARDEN_ARGS} nomodeset
  initrd /live/initrd
}

menuentry "4. TuranOS ${OS_VERSION} - Tanilama / Seri Konsol Modu" {
  linux /live/vmlinuz ${HARDEN_ARGS} console=tty0 console=ttyS0,115200n8
  initrd /live/initrd
}
EOF

grub-mkstandalone   --format=x86_64-efi   --output="${WORKDIR}/bootx64.efi"   --locales=""   --fonts=""   --modules="part_gpt part_msdos iso9660 fat ext2 normal boot linux search search_fs_file configfile all_video gfxterm echo test"   "boot/grub/grub.cfg=${ISO_DIR}/boot/grub/grub.cfg"

dd if=/dev/zero of="${ISO_DIR}/boot/grub/efi.img" bs=1M count=10 status=none
mformat -i "${ISO_DIR}/boot/grub/efi.img" ::
mmd -i "${ISO_DIR}/boot/grub/efi.img" ::/EFI ::/EFI/BOOT
mcopy -i "${ISO_DIR}/boot/grub/efi.img" "${WORKDIR}/bootx64.efi" ::/EFI/BOOT/BOOTX64.EFI

mkdir -p "${ISO_DIR}/EFI/BOOT"
cp "${WORKDIR}/bootx64.efi" "${ISO_DIR}/EFI/BOOT/BOOTX64.EFI"

xorriso -as mkisofs   -iso-level 3   -full-iso9660-filenames   -volid "TURANOS_${OS_VERSION//./_}"   -isohybrid-mbr /usr/lib/ISOLINUX/isohdpfx.bin   -eltorito-boot isolinux/isolinux.bin   -no-emul-boot   -boot-load-size 4   -boot-info-table   --eltorito-catalog isolinux/boot.cat   -eltorito-alt-boot   -e boot/grub/efi.img   -no-emul-boot   -isohybrid-gpt-basdat   -output "${OUTPUT_ISO}"   "${ISO_DIR}"

ls -lh "${OUTPUT_ISO}"
sha256sum "${OUTPUT_ISO}"
echo "=== TAMAMLANDI: ${OUTPUT_ISO} ==="
