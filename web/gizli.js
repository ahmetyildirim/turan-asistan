/* Gizli Hat arayüzü — yerel köprü: window.GizliNative */
(function () {
  'use strict';
  var G = window.GizliNative;
  var $ = function (id) { return document.getElementById(id); };
  var S = { st: null, cur: 0, contact: null, circ: null, prevHops: null, pin: '', pinMode: 'unlock', pin1: '', view: '', helpFrom: 'vHome', progress: {}, rtt: {}, timers: {} };

  function esc(s) { return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]; }); }
  function J(s, d) { try { return JSON.parse(s); } catch (e) { return d; } }
  function toast(t, ms) { var e = $('toast'); e.textContent = t; e.classList.remove('hidden'); clearTimeout(S.timers.toast); S.timers.toast = setTimeout(function () { e.classList.add('hidden'); }, ms || 3200); }
  function show(v) { ['vLock', 'vSetup', 'vHome', 'vChat', 'vSettings', 'vHelp', 'vWallet'].forEach(function (x) { $(x).classList.toggle('hidden', x !== v); }); S.view = v; }
  function hhmm(t) { var d = new Date(t); return ('0' + d.getHours()).slice(-2) + ':' + ('0' + d.getMinutes()).slice(-2); }
  function ago(t) { var s = Math.round((Date.now() - t) / 1000); if (s < 60) return s + ' sn önce'; if (s < 3600) return Math.round(s / 60) + ' dk önce'; return Math.round(s / 3600) + ' saat önce'; }
  function size(n) { return n > 1048576 ? (n / 1048576).toFixed(1) + ' MB' : Math.max(1, Math.round(n / 1024)) + ' KB'; }
  function flag(cc) { if (!cc || cc.length !== 2 || cc === '??') return '🏳️'; return String.fromCodePoint(0x1F1E6 + cc.charCodeAt(0) - 65, 0x1F1E6 + cc.charCodeAt(1) - 65); }
  function ttlText(s) { if (!s) return 'kapalı'; if (s < 60) return s + ' sn'; if (s < 3600) return (s / 60) + ' dk'; if (s < 86400) return (s / 3600) + ' saat'; if (s < 604800) return (s / 86400) + ' gün'; return (s / 604800) + ' hafta'; }

  if (!G) { document.body.innerHTML = '<p style="padding:24px">Gizli Hat yalnızca Turan Asistan Android uygulamasında çalışır.</p>'; return; }

  // ---------- genel alt sayfa ----------
  function sheet(title, items) {
    $('sheetTitle').textContent = title; var b = $('sheetBody'); b.innerHTML = '';
    items.forEach(function (it) {
      if (it.html) { var d = document.createElement('div'); d.innerHTML = it.html; b.appendChild(d); return; }
      var btn = document.createElement('button'); btn.textContent = it.label; if (it.cls) btn.className = it.cls;
      btn.onclick = function () { if (!it.keep) closeSheet(); it.fn && it.fn(); }; b.appendChild(btn);
    });
    $('sheet').classList.remove('hidden');
  }
  function closeSheet() { $('sheet').classList.add('hidden'); }
  $('sheet').onclick = function (e) { if (e.target === $('sheet')) closeSheet(); };
  function prompt2(title, ph, val, okText, cb, multiline, okCls) {
    sheet(title, [{ html: (multiline ? '<textarea id="pIn" rows="4" placeholder="' + esc(ph) + '"></textarea>' : '<input type="text" id="pIn" placeholder="' + esc(ph) + '">') }, { label: okText, cls: okCls || 'primary', fn: function () { cb($('pIn').value); } }, { label: 'Vazgeç' }]);
    $('pIn').value = val || ''; setTimeout(function () { $('pIn').focus(); }, 50);
  }

  // ---------- durum ----------
  function refresh() {
    S.st = J(G.state(), {});
    if (!S.st.hasIdentity) { show('vSetup'); return; }
    if (!S.st.pinSet) { startPin('set'); return; }
    if (S.st.locked) { startPin('unlock'); return; }
    if (S.view === 'vLock' || S.view === 'vSetup' || !S.view) show('vHome');
    renderKarartma(); renderHome(); renderTor(S.st.tor, S.st.online);
    if (S.view === 'vChat' && S.cur) { loadChat(true); }
    if (S.st.call && S.st.call.state !== 'idle') renderCall(S.st.call);
  }

  // ---------- PIN ----------
  function startPin(mode) {
    S.pinMode = mode; S.pin = ''; show('vLock');
    $('lockMsg').textContent = mode === 'set' ? 'Gizli Hat için 4–10 haneli bir PIN belirleyin' : mode === 'set2' ? 'PIN\'i tekrar girin' : mode === 'old' ? 'Mevcut PIN\'i girin' : 'PIN kodunuzu girin';
    $('bioBtn').classList.toggle('hidden', !(mode === 'unlock' && S.st && S.st.bio && S.st.settings && S.st.settings.bio));
    dots();
    if (mode === 'unlock' && S.st && S.st.settings && S.st.settings.bio) setTimeout(function () { G.bioUnlock(); }, 300);
  }
  function dots() { var d = $('pinDots'); d.innerHTML = ''; var n = Math.max(4, S.pin.length); for (var i = 0; i < n; i++) { var x = document.createElement('i'); if (i < S.pin.length) x.className = 'on'; d.appendChild(x); } }
  (function buildPad() {
    var p = $('pad'); ['1', '2', '3', '4', '5', '6', '7', '8', '9', '⌫', '0', '✓'].forEach(function (k) {
      var b = document.createElement('button'); b.textContent = k; b.onclick = function () { padKey(k); }; p.appendChild(b);
    });
  })();
  function padKey(k) {
    if (k === '⌫') { S.pin = S.pin.slice(0, -1); dots(); return; }
    if (k !== '✓') { if (S.pin.length < 10) S.pin += k; dots(); return; }
    if (S.pin.length < 4) { toast('PIN en az 4 haneli olmalı.'); return; }
    var pin = S.pin; S.pin = '';
    if (S.pinMode === 'set') { S.pin1 = pin; startPin('set2'); return; }
    if (S.pinMode === 'set2') {
      if (pin !== S.pin1) { toast('PIN\'ler uyuşmadı, tekrar deneyin.'); startPin('set'); return; }
      if (G.setPin(pin)) { toast('PIN belirlendi. Unutmayın: PIN unutulursa veriler kurtarılamaz.', 4500); S.view = ''; refresh(); } else toast('PIN kaydedilemedi.');
      return;
    }
    var r = J(G.unlock(pin), {});
    if (r.ok) { if (S.pinMode === 'old') { startPin('set'); return; } S.view = ''; refresh(); return; }
    if (r.wiped) return;
    $('lockMsg').textContent = 'Hatalı PIN (' + (r.fails || 1) + '. deneme)'; dots();
  }
  $('bioBtn').onclick = function () { G.bioUnlock(); };
  window.__gzUnlocked = function () { S.view = ''; refresh(); };

  // ---------- kurulum ----------
  $('createBtn').onclick = function () { S.st = J(G.createIdentity(), {}); toast('Kimliğiniz bu telefonda oluşturuldu.'); startPin('set'); };

  // ---------- v1.5.9 Karartma ----------
  var KRT_AD = ['NORMAL', 'SARI', 'KIRMIZI', 'SİYAH'];
  function krtLevel() { var k = S.st && S.st.karartma; return k && typeof k.level === 'number' ? k.level : 0; }
  function renderKarartma() {
    var lv = krtLevel(), b = $('krtBadge'), n = $('krtNow');
    [b, n].forEach(function (e) { if (!e) return; e.className = 'krt k' + lv; e.lastChild.textContent = KRT_AD[lv]; });
    b.title = 'Karartma seviyesi: ' + KRT_AD[lv];
    document.body.classList.toggle('blackout', lv === 3);
    if ($('setRead')) { $('setRead').disabled = lv >= 1; $('setRead').title = lv >= 1 ? 'Karartma ' + KRT_AD[lv] + ' seviyesinde okundu bilgisi gönderilmez' : ''; }
    var radios = document.querySelectorAll('#krtList input'); 
    for (var i = 0; i < radios.length; i++) { radios[i].checked = (+radios[i].value === lv); radios[i].parentNode.classList.toggle('on', +radios[i].value === lv); radios[i].disabled = (lv === 3 && +radios[i].value !== 3); }
    $('krtBlackNote').classList.toggle('hidden', lv !== 3);
  }
  function setKrt(r) { r = J(r, {}); S.st = S.st || {}; S.st.karartma = r; if (r.level === 3) S.st.online = false; renderKarartma(); renderTor((S.st && S.st.tor) || {}, !!S.st.online); return r; }
  function hatAc() {
    var r = setKrt(G.hatAc());
    if (r.ok) { S.st.online = true; renderTor({ phase: 'Tor başlatılıyor', progress: 1 }, true); toast('Hat açılıyor (' + KRT_AD[r.level] + ' seviye). Normal için Ayarlar → Karartma.', 4500); }
    return r;
  }
  $('krtOpen').onclick = hatAc;
  document.querySelectorAll('#krtList input').forEach(function (rd) {
    rd.onchange = function () {
      var lv = +this.value; if (lv === krtLevel()) return;
      if (krtLevel() === 3) { renderKarartma(); toast('Hat SİYAH: önce “Hat aç”.', 3500); return; }
      if (lv === 3 && !confirm('SİYAH karartma: hat tamamen kapanır. Tor/onion hizmeti durur; bu telefona kimse ulaşamaz, siz de mesaj gönderemezsiniz (giden mesajlar kuyrukta bekler). Hat yalnızca “Hat aç” düğmesiyle ya da sesle “hat aç” diyerek açılır. Devam edilsin mi?')) { renderKarartma(); return; }
      if (S.st && S.st.call && S.st.call.state !== 'idle' && lv >= 2 && !confirm('Görüşme sürüyor. Devam edilirse görüşme kesilebilir. Devam edilsin mi?')) { renderKarartma(); return; }
      var r = setKrt(G.setKarartma(lv));
      if (!r.ok) toast('Seviye değiştirilemedi.', 3500);
      else toast('Karartma: ' + KRT_AD[r.level] + (r.level === 3 ? '. Hat kapandı; “Hat aç” ile açılır.' : ''), 3500);
    };
  });

  // ---------- Tor durumu ----------
  function renderTor(t, online) {
    t = t || {}; var on = !!online;
    if (krtLevel() === 3) {
      $('torPhase').textContent = '⬛ Hat kapalı · SİYAH karartma';
      $('torSub').textContent = 'Tor/onion hizmeti kapalı; yoklama ve gönderim yok. Giden mesajlar kuyrukta bekler. Hat yalnızca siz “Hat aç”a basınca ya da sesle “hat aç” deyince açılır.';
      $('onlineBtn').textContent = 'Hat aç'; $('onlineBtn').className = 'primary';
      $('torBar').classList.add('hidden'); $('battBadge').classList.add('hidden');
      if (S.view === 'vChat') chatBanner();
      return;
    }
    var ph = on ? (t.phase || 'Tor başlatılıyor') : 'Çevrimdışı';
    $('torPhase').textContent = (on && t.published ? '🟢 ' : on ? '🟡 ' : '⚪ ') + ph;
    $('torSub').textContent = !on ? 'Tor kapalı. Mesaj alıp göndermek için çevrimiçi olun.' :
      t.published ? 'Onion hizmetiniz Tor ağında yayında; kişileriniz size ulaşabilir. Trafik yalnızca Tor üzerinden.' :
      t.ready ? 'Tor bağlı. Onion tanımınız yayınlanıyor (ilk seferde ~1 dk sürebilir).' : 'Tor ağına bağlanılıyor… (açık internete geri dönüş yok)';
    if (t.error) $('torSub').textContent = '⚠️ ' + t.error;
    $('onlineBtn').textContent = on ? 'Çevrimdışı ol' : 'Çevrimiçi ol';
    $('onlineBtn').className = on ? '' : 'primary';
    var bar = $('torBar'); bar.classList.toggle('hidden', !on || t.published);
    $('battBadge').classList.toggle('hidden', !(on && S.st && S.st.settings && S.st.settings.battery === false));
    bar.firstChild.style.width = (t.ready ? 95 : Math.min(90, t.progress || 3)) + '%';
    if (S.view === 'vChat') chatBanner();
  }
  $('onlineBtn').onclick = function () {
    if (krtLevel() === 3) { hatAc(); return; }
    var on = !(S.st && S.st.online);
    G.online(on); S.st.online = on; renderTor(on ? { phase: 'Tor başlatılıyor', progress: 1 } : {}, on);
    if (on) toast('Tor başlatılıyor. Gizli Hat çevrimiçiyken bildirim çubuğunda bir simge görünür.');
    // v1.5.1: pil optimizasyonu açıksa (7 günde bir) muafiyet iste — Doze, Tor bağlantısını arka planda keser
    if (on && G.battAsk && G.battAsk()) setTimeout(function () {
      sheet('Pil optimizasyonu', [
        { html: '<p class="small">Android pil optimizasyonu Gizli Hat\'ı arka planda uyutabilir: Tor bağlantısı kopar, mesajlar ve onaylar gecikir. Kesintisiz çalışması için Gizli Hat\'ı pil optimizasyonundan <b>muaf tutun</b>.</p><p class="small muted">Bu ayar yalnızca bu uygulamanın arka planda ağ kullanmasına izin verir; hiçbir veri paylaşılmaz.</p>' },
        { label: 'Muaf tut', cls: 'primary', fn: function () { G.battery(); } },
        { label: 'Şimdi değil' }
      ]);
    }, 600);
  };

  // ---------- ana ekran ----------
  function renderHome() {
    if (G.wantWallet && G.wantWallet() && window.Cz) { setTimeout(function () { Cz.open(); }, 0); }
    if (!S.st || !S.st.id) return;
    $('myId').textContent = S.st.id; $('myFp').textContent = 'Parmak izi: ' + S.st.fp;
    var list = J(G.contacts(), []); var box = $('contactList'); box.innerHTML = '';
    if (G.prefetch && S.st.online && Date.now() - (S.lastPrefetch || 0) > 60000) { S.lastPrefetch = Date.now(); G.prefetch(); }
    renderGroups();
    $('noContacts').classList.toggle('hidden', list.length > 0);
    list.sort(function (a, b) { return (b.state === 'in') - (a.state === 'in') || b.last - a.last; });
    list.forEach(function (c) {
      var d = document.createElement('div'); d.className = 'ct';
      var tag = c.state === 'in' ? '<span class="tag">Bağlantı isteği</span>' : c.state === 'out' ? '<span class="tag">Onay bekleniyor</span>' : (c.verified ? '<span class="tag" style="border-color:#7bd389;color:#7bd389">✔ doğrulandı</span>' : '') + (c.state === 'ok' && !c.pq ? '<span class="tag" style="border-color:#e0a040;color:#e0a040" title="Bu kişiyle henüz kuantum dirençli (hibrit) bağlantı kurulmadı ya da kişi eski sürümde">⚠ kuantum korumasız</span>' : '');
      d.innerHTML = '<div class="av' + (c.online ? ' on' : '') + '">' + esc(c.alias ? c.alias.slice(0, 2).toUpperCase() : String(c.short || c.name || '').replace(/^0x/i, '').slice(0, 2).toUpperCase()) + '</div>' +
        '<div class="mid"><div class="ell"><b>' + esc(c.name) + '</b>' + tag + '</div><div class="small muted ell">' + (c.ttl ? '⏱ ' : '') + esc(c.prev || c.short) + '</div></div>' +
        (c.unread ? '<span class="badge">' + c.unread + '</span>' : '<span class="small muted">' + (c.last ? hhmm(c.last) : '') + '</span>');
      d.onclick = function () { openChat(c.cid); };
      box.appendChild(d);
    });
  }

  function renderGroups() {
    if (!G.groups) { if ($('noGroups')) $('noGroups').classList.remove('hidden'); return; }
    var list = J(G.groups(), []); var box = $('groupList'); if (!box) return; box.innerHTML = '';
    $('noGroups').classList.toggle('hidden', list.length > 0);
    list.sort(function (a, b) { return (b.last || 0) - (a.last || 0); });
    list.forEach(function (g) {
      var d = document.createElement('div'); d.className = 'ct';
      var st = g.state === 'closed' ? '<span class="tag">kapatıldı</span>' : g.role === 'admin' ? '<span class="tag">yönetici</span>' : '';
      d.innerHTML = '<div class="av">G</div><div class="mid"><div class="ell"><b>' + esc(g.name) + '</b>' + st + '</div><div class="small muted ell">' + esc(g.preview || 'Grup hattı') + '</div></div>' +
        (g.unread ? '<span class="badge">' + g.unread + '</span>' : '<span class="small muted">' + (g.last ? hhmm(g.last) : '') + '</span>');
      d.onclick = function () { openGroup(g.gid); };
      box.appendChild(d);
    });
  }
  function newGroup() {
    var cts = J(G.contacts(), []).filter(function (c) { return c.state === 'ok'; });
    if (!cts.length) { toast('Grup kurmak için önce onaylı bir kişi ekleyin.'); return; }
    var checks = cts.map(function (c) { return '<label class="row"><input type="checkbox" data-cid="' + c.cid + '"> ' + esc(c.name) + '</label>'; }).join('');
    sheet('Grup kur', [
      { html: '<p class="small muted">Grup, seçilen onaylı kişilerle kurulur. Her üye kendi ikili hattı üzerinden alır; yönetici üyeyi çıkarınca dönem anahtarı yenilenir.</p><input type="text" id="gName" placeholder="Grup adı (ör. Nöbet hattı)"><div class="mt">' + checks + '</div>' },
      { label: 'Kur', cls: 'primary', keep: true, fn: function () {
        var ids = []; document.querySelectorAll('#sheet input[type=checkbox]:checked').forEach(function (x) { ids.push(x.getAttribute('data-cid')); });
        var r = J(G.createGroup($('gName').value, JSON.stringify(ids)), {});
        if (!r.ok) { toast(r.error || 'Kurulamadı', 5000); return; }
        closeSheet(); toast('Grup kuruldu.'); renderHome(); openGroup(r.gid);
      } },
      { label: 'Vazgeç' }
    ]);
    setTimeout(function () { if ($('gName')) $('gName').focus(); }, 50);
  }
  function addContact(prefill) {
    sheet('Kişi ekle', [
      { html: '<p class="small muted">Karşı tarafın <b>0x</b> ile başlayan kimliğini yapıştırın (70 karakter) ya da QR kodunu tarayın.</p><textarea id="addId" rows="3" class="mono" placeholder="0x…"></textarea><input type="text" id="addAlias" placeholder="Takma ad (yalnız sizde görünür, örn. Mehmet)" style="margin-top:8px">' },
      { label: '📋 Panodan yapıştır', keep: true, fn: function () { $('addId').value = G.clipboard(); } },
      { label: '📷 QR tara (kamera)', keep: true, fn: function () { G.scanQr(true); } },
      { label: '🖼 QR görselini seç', keep: true, fn: function () { G.scanQr(false); } },
      { label: 'Ekle ve bağlan', cls: 'primary', keep: true, fn: function () {
        var v = $('addId').value.trim();
        var r = /^gizlihat:davet:/.test(v) && G.kapiJoin ? J(G.kapiJoin(v, $('addAlias').value), {}) : J(G.addContact(v, $('addAlias').value), {});
        if (!r.ok) { toast(r.error || 'Eklenemedi', 5000); return; }
        closeSheet(); if (r.note) toast(r.note); renderHome(); openChat(r.cid);
      } },
      { label: 'Vazgeç' }
    ]);
    if (prefill) $('addId').value = prefill;
  }
  window.__gzScanned = function (t) { if ($('devQr')) { $('devQr').value = t; toast('QR okundu.'); return; } if ($('addId')) $('addId').value = t; else addContact(t); toast('QR okundu.'); };

  // ---------- sohbet ----------
  function openChat(cid) {
    if (S.gid) { G.openGroup(S.gid, false); S.gid = null; }
    S.cur = cid; S.prevHops = null; S.circ = null; show('vChat'); $('msgList').innerHTML = '';
    G.openChat(cid, true); loadChat(true); pollCircuit();
    clearInterval(S.timers.chat); S.timers.chat = setInterval(function () { if (S.view === 'vChat') { loadHeader(); tickTtl(); } }, 1000);
    clearInterval(S.timers.circ); S.timers.circ = setInterval(pollCircuit, 5000);
  }
  function groupMenu() {
    var g = S.group || J(G.group(S.gid), {});
    var items = [];
    if (g.role === 'admin' && g.state === 'ok') {
      items.push({ label: 'Adını değiştir', fn: function () {
        prompt2('Grup adı', 'Yeni ad', g.name, 'Kaydet', function (v) {
          var r = J(G.groupAction(S.gid, 'rename', v), {}); if (!r.ok) toast(r.error || 'Olmadı'); else { toast('Ad güncellendi.'); loadHeader(); }
        });
      }});
      items.push({ label: 'Üye ekle', fn: function () {
        var have = {}; (g.members || []).forEach(function (m) { have[m.id] = m.state; });
        var cts = J(G.contacts(), []).filter(function (c) { return c.state === 'ok' && have[c.id] !== 'ok'; });
        if (!cts.length) { toast('Eklenecek onaylı kişi yok.'); return; }
        sheet('Üye ekle', cts.map(function (c) {
          return { label: c.name, fn: function () { var r = J(G.groupAction(S.gid, 'add', String(c.cid)), {}); toast(r.ok ? 'Eklendi.' : (r.error || 'Eklenemedi')); loadChat(true); } };
        }).concat([{ label: 'Vazgeç' }]));
      }});
      (g.members || []).forEach(function (m) {
        if (m.role === 'admin' || m.state === 'removed' || m.state === 'left') return;
        items.push({ label: 'Çıkar: ' + (m.alias || m.id.slice(0, 10)), fn: function () {
          var r = J(G.groupAction(S.gid, 'remove', m.id), {}); toast(r.ok ? 'Çıkarıldı; anahtar yenilendi.' : (r.error || 'Olmadı')); loadChat(true);
        }});
      });
    }
    items.push({ label: g.role === 'admin' ? 'Grubu kapat ve ayrıl' : 'Gruptan ayrıl', cls: 'dangerBtn', fn: function () {
      var r = J(G.groupAction(S.gid, 'leave', ''), {}); if (!r.ok) toast(r.error || 'Olmadı'); else { toast('Ayrıldınız.'); leaveChat(); }
    }});
    items.push({ label: 'Vazgeç' });
    sheet(g.name || 'Grup', items);
  }
  function leaveChat() {
    if (S.gid) { G.openGroup(S.gid, false); S.gid = null; }
    if (S.cur) G.openChat(S.cur, false); S.cur = 0; clearInterval(S.timers.chat); clearInterval(S.timers.circ); show('vHome'); renderHome();
  }
  function openGroup(gid) {
    if (S.cur) { G.openChat(S.cur, false); S.cur = 0; }
    S.gid = gid; S.prevHops = null; S.circ = null; show('vChat'); $('msgList').innerHTML = '';
    G.openGroup(gid, true); loadChat(true);
    clearInterval(S.timers.chat); S.timers.chat = setInterval(function () { if (S.view === 'vChat') loadHeader(); }, 2000);
    clearInterval(S.timers.circ);
  }

  function loadHeader() {
    if ($('prioBtn')) $('prioBtn').classList.toggle('hidden', !S.gid);
    if (S.gid) {
      var g = J(G.group(S.gid), null); if (!g || !g.gid) { leaveChat(); return; } S.group = g; S.contact = null;
      $('chatName').textContent = (g.role === 'admin' ? '★ ' : '') + g.name;
      var n = (g.members || []).filter(function (m) { return m.state === 'ok' || m.state === 'pending'; }).length;
      var sub = g.state === 'closed' ? 'grup kapatıldı' : g.state === 'left' || g.state === 'removed' ? 'artık üye değilsiniz' : (n + ' üye · ikili hat üzerinden, uçtan uca');
      $('chatSub').textContent = sub;
      if ($('circChip')) $('circChip').classList.add('hidden');
      var b = $('chatBanner'); if (!b) return;
      if (!(S.st && S.st.online)) { b.className = 'banner'; b.innerHTML = '⚪ Gizli Hat çevrimdışı. Grup iletileri kuyrukta bekler.'; return; }
      b.classList.add('hidden');
      return;
    }
    if ($('circChip')) $('circChip').classList.remove('hidden');
    var c = J(G.contact(S.cur), null); if (!c || !c.cid) { leaveChat(); return; } S.contact = c;
    $('chatName').textContent = (c.verified ? '✔ ' : '') + c.name;
    var sub = c.online ? '🟢 bağlı · uçtan uca şifreli' : c.connecting ? '🟡 Tor üzerinden bağlanıyor…' : '⚪ bağlı değil';
    if (S.rtt[S.cur] && c.online) sub += ' · gecikme ~' + (S.rtt[S.cur] / 1000).toFixed(1) + ' sn';
    if (c.ttl) sub += ' · ⏱ ' + ttlText(c.ttl);
    $('chatSub').textContent = sub;
    chatBanner();
  }
  function chatBanner() {
    var c = S.contact, b = $('chatBanner'); if (!c) return; b.className = 'banner'; var h = '';
    if (krtLevel() === 3) h = '⬛ Hat SİYAH karartmada: kapalı. Yazdıklarınız kuyrukta bekler ve hat açılınca gider. <button id="bOn" class="primary">Hat aç</button>';
    else if (!(S.st && S.st.online)) h = '⚪ Gizli Hat çevrimdışı. Yazdıklarınız kuyrukta bekler. <button id="bOn" class="primary">Çevrimiçi ol</button>';
    else if (c.state === 'in') { b.className = 'banner req'; h = '🔔 Bu kişi sizinle bağlantı kurmak istiyor.<br><span class="mono small">' + esc(c.id) + '</span><br>Kabul etmeden önce kimliği güvendiğiniz bir kanaldan doğrulayın.<br><button id="bAcc" class="primary">Kabul et</button><button id="bRej">Reddet ve engelle</button>'; }
    else if (c.state === 'out') h = '⏳ Onay bekleniyor. Karşı taraf sizi kabul edince (veya o da sizi ekleyince) bağlantı kurulur. İkiniz de çevrimiçi olmalısınız.' + (c.error ? '<br>⚠️ ' + esc(c.error) : '');
    else if (!c.online && c.error) h = '⚠️ ' + esc(c.error) + '<br>Mesajlar telefonunuzda şifreli bekliyor; ikiniz de çevrimiçi olunca iletilecek.' + (c.retry ? ' Sonraki deneme: ' + Math.ceil(c.retry / 1000) + ' sn.' : '');
    if (!h) { b.classList.add('hidden'); return; }
    b.innerHTML = h;
    if ($('bOn')) $('bOn').onclick = function () { $('onlineBtn').onclick(); };
    if ($('bAcc')) $('bAcc').onclick = function () { G.contactAction(S.cur, 'accept', ''); toast('Kabul edildi.'); loadChat(true); };
    if ($('bRej')) $('bRej').onclick = function () { G.contactAction(S.cur, 'block', ''); toast('Reddedildi ve engellendi.'); leaveChat(); };
  }

  function loadChat(scroll) {
    loadHeader();
    var list = S.gid ? J(G.groupMessages(S.gid, 0), []) : J(G.messages(S.cur, 0), []); var box = $('msgList');
    var atBottom = box.scrollHeight - box.scrollTop - box.clientHeight < 80;
    box.innerHTML = '';
    list.forEach(function (m) {
      var d = document.createElement('div');
      if (m.kind === 'sys') { d.className = 'm sys'; d.textContent = m.text; box.appendChild(d); return; }
      d.className = 'm' + (m.dir === 1 ? ' me' : ''); d.dataset.id = m.id; if (m.exp) d.dataset.exp = m.exp;
      var body = '';
      if (m.kind === 'f') {
        body = (m.thumb ? '<img src="' + m.thumb + '" alt="">' : '') + '<div>📎 ' + esc(m.name) + ' · ' + size(m.size) + '</div>';
        var p = S.progress[m.id + ''] ; if (p && m.dir === 1 && m.st < 1) body += '<div class="prog">gönderiliyor %' + p + '</div>';
      } else body = (S.gid && m.dir !== 1 && m.from ? '<div class="small muted">' + esc(m.from.slice(0, 10)) + '…</div>' : '') + (m.voice ? '🎙 ' : '') + esc(m.text);
      if (m.kind === 'r') { d.className += ' recalled'; body = '<div class="stamp rc">↩︎ Geri çekildi</div><div class="small muted">Bu mesaj telefonunuzdan hiç çıkmadı.</div>'; }
      if (m.kind === 'd') body = draftHtml(m);
      if (m.kind === 'q') body = qHtml(m);
      if (m.kind === 'p') {
        var st2 = m.status || 'receiving', hv = m.have || 0, nn = m.n || 1;
        body = (m.thumb ? '<img src="' + m.thumb + '" alt="">' : '') + '<div>📎 ' + esc(m.name) + ' · ' + size(m.size || 0) + '</div>' +
          '<div class="prog">' + (st2 === 'missing' ? '⚠ Eksik: ' + (nn - hv) + ' parça (' + hv + '/' + nn + ')' + (m.bad ? ' · bozuk gelen: ' + m.bad : '') : st2 === 'corrupt' ? '⚠ Dosya özeti tutmadı; parçalar silindi' : 'alınıyor ' + hv + '/' + nn + ' parça') + '</div>' +
          (m.cancelled ? '' : '<button class="rrBtn">↻ TEKRAR İSTE</button>');
      }
      if (m.wc && window.Cz) body = Cz.card(m);   // v1.7.0 imzalı cüzdan kartı
      body = ctlDecor(m, body);
      var stx = '';
      if (m.dir === 1) {
        if (S.gid && m.ack) stx = ' <span title="Teslim">' + (m.ack.delivered || 0) + '/' + (m.ack.n || 0) + '</span>';
        else stx = m.st === 0 ? ' <span title="Kuyrukta">🕓</span>' : m.st === 1 ? ' ✓' : m.st === 2 ? ' ✓✓' : ' <span class="st3">✓✓</span>';
      }
      d.innerHTML = body + '<div class="meta">' + (m.ttl ? '<span class="ttl">⏱</span> ' : '') + hhmm(m.ts) + stx + '</div>';
      d.onclick = function () { if (m.kind === 'f') openFile(m); };
      d.oncontextmenu = function (e) { e.preventDefault(); msgMenu(m); };
      var lp; d.addEventListener('touchstart', function () { lp = setTimeout(function () { msgMenu(m); }, 600); }, { passive: true });
      d.addEventListener('touchend', function () { clearTimeout(lp); }); d.addEventListener('touchmove', function () { clearTimeout(lp); }, { passive: true });
      box.appendChild(d);
      if (m.kind === 'd') wireDraft(d, m);
      if (m.kind === 'q') wireQ(d, m);
      var rr = d.querySelector('.rrBtn'); if (rr) rr.onclick = function (e) { e.stopPropagation(); var r = J(G.msgAction(S.cur, m.id, 'rerequest', ''), {}); toast(r.text || r.error || '', 4000); loadChat(false); };
      if (m.corrected) { var hl = d.querySelector('.histLink'); if (hl) hl.onclick = function (e) { e.stopPropagation(); showHist(m); }; }
      var rb = d.querySelector('.reackBtn'); if (rb) rb.onclick = function (e) { e.stopPropagation(); doAct(m, 'wilco'); };
    });
    if (scroll || atBottom) box.scrollTop = box.scrollHeight;
    tickTtl();
  }
  function tickTtl() {
    var now = Date.now();
    document.querySelectorAll('.m[data-exp]').forEach(function (d) {
      var left = Math.max(0, Math.round((+d.dataset.exp - now) / 1000)); var t = d.querySelector('.ttl');
      if (t) t.textContent = '⏱ ' + (left >= 3600 ? Math.floor(left / 3600) + 'sa' : Math.floor(left / 60) + ':' + ('0' + left % 60).slice(-2));
    });
  }
  // ---------- v1.6.0 GERİ ÇEK / İPTAL / DÜZELTME / ANLAŞILDI / iki aşamalı yayın ----------
  var PRIOS = ['FLASH', 'IMMEDIATE', 'PRIORITY', 'ROUTINE'], PRIO_TR = { FLASH: 'FLASH · Yıldırım', IMMEDIATE: 'IMMEDIATE · Acele', PRIORITY: 'PRIORITY · Öncelikli', ROUTINE: 'ROUTINE · Olağan' };
  function isCmd() { return !!(S.gid && S.group && S.group.role === 'admin'); }
  function prioBadge(p) { return p ? '<span class="prio p' + esc(p) + '">' + esc(PRIO_TR[p] || p) + '</span> ' : ''; }
  function ctlDecor(m, body) {
    var h = '';
    if (m.kind === 'd' || m.kind === 'q') return body;
    if (m.kind === 'p' && m.cancelled) return '<div class="stamp cx">İPTAL EDİLDİ — ' + esc(m.cancelled.dtg || '') + '</div><div class="small muted">Gönderen dosyayı iptal etti; alınan parçalar silindi.</div>';   // kartlar kendi bilgisini gösterir
    if (m.fwd) body = '<div class="fwd"><div class="b small">↪ YENİDEN ADRESLENDİ</div><div class="small">İLK GÖNDEREN: <b>' + esc(m.fwd.fromName) + '</b> · ' + esc(m.fwd.dtg) + '</div><div class="small muted">Asıl alıcı: ' + esc(m.fwd.to) + '</div><div class="small">YENİDEN ADRESLEYEN: <b>' + esc(m.fwd.by) + '</b></div>' +
      (m.fwd.verified ? '<div class="small ok">✔ asıl gönderenin imzası doğrulandı</div>' : '<div class="small warnTxt">⚠ imza doğrulanamadı</div>') + '</div>' + body;
    if (m.nf) body += '<div class="small muted">🔒 YENİDEN ADRESLENEMEZ</div>';
    if (m.aig) {
      if (m.dir === 1) body += '<div class="small muted">📇 AIG' + (m.aig.list ? ' “' + esc(m.aig.list) + '”' : '') + ' · ' + esc(m.aig.role) + '</div>';
      else if (m.aig.role === 'EYLEM') body += (m.wilco && !m.reack) ? '<div class="small ok">EYLEM İÇİN · ✔ ANLAŞILDI verildi</div>' : '<div class="stamp re">EYLEM İÇİN — ANLAŞILDI verin <button class="reackBtn">ANLAŞILDI</button></div>';
      else body += '<div class="small muted">BİLGİ İÇİN (teyit gerekmez)</div>';
    }
    if (m.verify) body += m.verify.ans === 'yes' ? '<div class="small ok">✔ GÖNDEREN DOĞRULADI · ' + esc(m.verify.dtg || '') + '</div>' : '<div class="stamp cx">⛔ DOĞRULANMADI · ' + esc(m.verify.dtg || '') + '</div>';
    else if (m.vq) body += '<div class="small muted">🔐 Doğrulama soruldu (' + esc(m.vq.dtg || '') + ') — yanıt bekleniyor</div>';
    if (m.prio) h += '<div>' + prioBadge(m.prio) + (m.annSigned ? '<span class="small ok" title="Komutan imzası doğrulandı">✔ komutan imzalı</span>' : '') + '</div>';
    if (m.warn) h += '<div class="stamp warn">⚠️ ' + esc(m.warn) + '</div>';
    if (m.cancelled) {
      body = '<div class="stamp cx">İPTAL EDİLDİ — ' + esc(m.cancelled.dtg || '') + (m.cancelled.by === 'komutan' ? ' (komutan)' : '') + '</div>' +
        (m.origText ? '<div class="small muted strike">' + esc(m.origText) + '</div>' : '<div class="small muted">İçerik gönderen tarafından kaldırıldı.</div>');
    } else if (m.corrected) body += '<div class="stamp cr"><a class="histLink">DÜZELTİLDİ (geçmişi gör)</a> · ' + esc(m.corrected.dtg || '') + (m.corrected.by === 'komutan' ? ' (komutan)' : '') + '</div>';
    if (m.drafterName) body += '<div class="small muted sub">Hazırlayan: ' + esc(m.drafterName) + '</div>';
    if (m.dir !== 1 && m.reack && !(m.aig && m.aig.role === 'EYLEM')) body += '<div class="stamp re">YENİDEN TEYİT GEREKLİ <button class="reackBtn">ANLAŞILDI</button></div>';
    else if (m.dir !== 1 && m.wilco) body += '<div class="small ok">✔ ANLAŞILDI</div>';
    if (m.dir === 1 && (m.wilcoCur || m.wilcoStale)) body += '<div class="small ' + (m.wilcoStale ? 'warnTxt' : 'ok') + '">ANLAŞILDI: ' + m.wilcoCur + (m.wilcoStale ? ' · yeniden teyit bekleniyor: ' + m.wilcoStale : '') + '</div>';
    if (m.dir === 1 && (m.cancelled || m.corrected)) {
      var del = S.gid ? (m.ctlN ? (m.ctlDelivered || 0) + '/' + m.ctlN + ' üyeye ulaştı' : '') : (m.ctlSt >= 2 ? 'karşıya ulaştı' : m.ctlSt === 1 ? 'gönderildi' : 'kuyrukta (hat açılınca gider)');
      if (del) body += '<div class="small muted">' + (m.cancelled ? 'İptal' : 'Düzeltme') + ' bildirimi: ' + del + '</div>';
    }
    return h + body;
  }
  function draftHtml(m) {
    var p = m.prio || 'ROUTINE', s = m.status || 'pending', who = m.dir === 1 ? 'Sizin taslağınız' : 'Hazırlayan: ' + esc(m.drafterName || (m.from || '').slice(0, 10) + '…');
    var h = '<div class="draft"><div class="b">📝 Onay bekleyen duyuru</div><div class="small muted">' + who + ' · önerilen ' + esc(PRIO_TR[p] || p) + '</div><div class="dtx">' + esc(m.text) + '</div>';
    if (s === 'pending' && m.dir !== 1 && isCmd()) {
      h += '<select class="dPrio">' + PRIOS.map(function (x) { return '<option value="' + x + '"' + (x === p ? ' selected' : '') + '>' + PRIO_TR[x] + '</option>'; }).join('') + '</select>' +
        '<div class="row"><button class="primary dPub">YAYINLA</button><button class="dangerBtn dRej">REDDET</button></div>';
    } else if (s === 'pending') h += '<div class="small">⏳ Komutan onayı bekleniyor (Yayın Subayı)</div>';
    else if (s.indexOf('pub') === 0) { var pp = s.indexOf('pub:') === 0 ? s.slice(4) : (m.prio || ''); h += '<div class="small ok">✔ Yayınlandı' + (pp ? ' — ' + esc(PRIO_TR[pp] || pp) : '') + '</div>'; }
    else if (s === 'rej' || s === 'rejected') h += '<div class="small warnTxt">✖ Komutan reddetti</div>';
    return h + '</div>';
  }
  function qHtml(m) {
    var mt = m.match === 1 ? '✔ Kayıtta: bu metni siz gönderdiniz.' : m.match === 2 ? '⚠ Kayıtta FARKLI bir metin var.' : '⚠ Kayıtta böyle bir ileti yok.';
    var h = '<div class="draft vq"><div class="b">🔐 DOĞRULAMA İSTEĞİ</div><div class="small">“Bu emri siz mi verdiniz?”</div><div class="dtx">' + esc(m.text) + '</div><div class="small">' + mt + '</div>';
    var st = m.status || 'pending';
    if (st === 'pending' && m.dir !== 1) h += '<div class="row"><button class="primary qYes">EVET, BEN VERDİM</button><button class="dangerBtn qNo">HAYIR, BEN VERMEDİM</button></div>';
    else h += '<div class="small ' + (st === 'no' ? 'warnTxt' : 'ok') + '">' + (st === 'yes' ? '✔ EVET yanıtı verildi' : st === 'no' ? '⛔ HAYIR yanıtı verildi' : '') + '</div>';
    return h + '</div>';
  }
  function wireQ(d, m) {
    var y = d.querySelector('.qYes'), n = d.querySelector('.qNo');
    if (y) y.onclick = function (e) { e.stopPropagation(); doAct(m, 'vyes'); };
    if (n) n.onclick = function (e) { e.stopPropagation(); if (confirm('HAYIR: karşı tarafta ileti DOĞRULANMADI olarak işaretlenir ve cihazınızın ele geçirilmiş olabileceği uyarısı gösterilir. Devam edilsin mi?')) doAct(m, 'vno'); };
  }
  function fwdTo(m) {
    var items = [], src = S.gid ? 'g' : 'd';
    J(G.contacts(), []).filter(function (c) { return c.state === 'ok' && !(src === 'd' && c.cid === S.cur); }).forEach(function (c) { items.push({ label: '👤 ' + c.name, fn: function () { var r = J(G.forward(src, m.id, 'd', String(c.cid)), {}); toast(r.text || r.error || '', 4500); } }); });
    J(G.groups ? G.groups() : '[]', []).filter(function (g) { return g.state === 'ok' && !(src === 'g' && g.gid === S.gid); }).forEach(function (g) { items.push({ label: '👥 ' + g.name, fn: function () { var r = J(G.forward(src, m.id, 'g', g.gid), {}); toast(r.text || r.error || '', 4500); } }); });
    if (!items.length) { toast('Yeniden adreslenecek başka kişi ya da grup yok.'); return; }
    items.unshift({ html: '<p class="small muted">İleti değiştirilmeden, asıl gönderenin imzası, DTG’si ve kimliğiyle iletilir. Alıcı imzayı doğrular.</p>' });
    items.push({ label: 'Vazgeç' }); sheet('YENİDEN ADRESLE', items);
  }
  function wireDraft(d, m) {
    var pub = d.querySelector('.dPub'), rej = d.querySelector('.dRej'), sel = d.querySelector('.dPrio');
    if (sel) sel.onclick = function (e) { e.stopPropagation(); };
    if (pub) pub.onclick = function (e) { e.stopPropagation(); var r = J(G.groupMsgAction(S.gid, m.id, 'publish', sel ? sel.value : 'ROUTINE'), {}); toast(r.text || r.error || '', 4000); loadChat(true); };
    if (rej) rej.onclick = function (e) { e.stopPropagation(); if (!confirm('Taslak reddedilsin mi? Hazırlayana bildirilir.')) return; var r = J(G.groupMsgAction(S.gid, m.id, 'reject', ''), {}); toast(r.text || r.error || '', 4000); loadChat(true); };
  }
  function showHist(m) {
    var items = (m.hist || []).map(function (x, i) { return { html: '<div class="hist"><div class="small muted">' + (i + 1) + '. sürüm · ' + (x.ts ? hhmm(x.ts) : '') + '</div>' + esc(x.text) + '</div>' }; });
    items.push({ html: '<div class="hist cur"><div class="small muted">Güncel · ' + esc((m.corrected && m.corrected.dtg) || '') + '</div>' + esc(m.text) + '</div>' });
    items.push({ label: 'Kapat' });
    sheet('Düzeltme geçmişi', items);
  }
  var SHOT_NOTE = 'Not: İPTAL/DÜZELTME karşı tarafın daha önce aldığı ekran görüntüsünü, fotoğrafı ya da ezberini silemez.';
  function doAct(m, action, arg) {
    var r = J(S.gid ? G.groupMsgAction(S.gid, m.id, action, arg || '') : G.msgAction(S.cur, m.id, action, arg || ''), {});
    toast((r.text || r.error || '') + ((action === 'cancel' || action === 'correct') && r.ok ? ' ' + SHOT_NOTE : ''), action === 'cancel' || action === 'correct' ? 6000 : 3500);
    loadChat(false); return r;
  }
  function askCancel(m) { if (confirm('İPTAL: mesaj karşı tarafta "İPTAL EDİLDİ" mührü ve tarih-saat grubuyla işaretlenir; içeriği kaldırılır. Sessiz silme yapılmaz.\n\n' + SHOT_NOTE + '\n\nDevam edilsin mi?')) doAct(m, 'cancel'); }
  function askCorrect(m) { prompt2('DÜZELTME — yeni metin', 'Düzeltilmiş metin', m.text, 'Düzelt ve imzala', function (v) { if (v && v.trim()) doAct(m, 'correct', v.trim()); }, true); }
  function msgMenu(m) {
    var items = [], cmd = isCmd(), mine = m.dir === 1, live = !m.cancelled && m.kind !== 'r' && m.kind !== 'd' && m.kind !== 'q' && m.kind !== 'sys';
    if (m.kind !== 'f' && m.kind !== 'r' && !m.cancelled) items.push({ label: '📋 Metni kopyala (60 sn sonra panodan silinir)', fn: function () { G.copyText(m.text); toast('Kopyalandı.'); } });
    if (mine && live && m.st === 0) items.push({ label: '↩︎ GERİ ÇEK (henüz gönderilmedi)', cls: 'primary', fn: function () { doAct(m, 'recall'); } });
    if (live && (mine || cmd) && (m.kind === 't' || m.kind === 'f' || m.kind === 'v' || m.voice)) items.push({ label: '⛔ İPTAL' + (!mine ? ' (komutan)' : ''), fn: function () { askCancel(m); } });
    if (live && (mine || cmd) && (m.kind === 't' || (!m.kind && !m.voice))) items.push({ label: '✏️ DÜZELTME' + (!mine ? ' (komutan)' : ''), fn: function () { askCorrect(m); } });
    if (!mine && live) items.push({ label: m.reack ? '✔ ANLAŞILDI (yeniden teyit)' : m.wilco ? '✔ ANLAŞILDI (verildi)' : '✔ ANLAŞILDI', fn: function () { if (m.wilco && !m.reack) { toast('Zaten teyit edildi.'); return; } doAct(m, 'wilco'); } });
    if (!mine && live && m.kind === 't' && !m.verify) items.push({ label: m.vq ? '🔐 DOĞRULA (soruldu, tekrar sor)' : '🔐 DOĞRULA — “Bu emri siz mi verdiniz?”', fn: function () { doAct(m, 'verify'); } });
    if (live && m.kind === 't' && m.signed && !m.corrected && !m.nf && G.forward) items.push({ label: '↪ YENİDEN ADRESLE', fn: function () { fwdTo(m); } });
    if (m.corrected) items.push({ label: '🕘 Düzeltme geçmişi', fn: function () { showHist(m); } });
    items.push({ label: '🗑 Bu telefondan sil', fn: function () { if (S.gid) { G.groupMsgAction(S.gid, m.id, 'delete', ''); loadChat(false); } else G.contactAction(S.cur, 'delmsg', String(m.id)); } });
    items.push({ label: 'Vazgeç' });
    sheet(m.dir === 1 ? 'Gönderdiğiniz mesaj' : 'Gelen mesaj', items);
  }
  // Son kuyruktaki kendi mesajı (GERİ ÇEK/İPTAL/DÜZELTME komutları için)
  function lastMine() { var list = S.gid ? J(G.groupMessages(S.gid, 0), []) : J(G.messages(S.cur, 0), []); for (var i = list.length - 1; i >= 0; i--) { var m = list[i]; if (m.dir === 1 && m.kind !== 'sys' && m.kind !== 'd') return m; } return null; }
  function lastTheirs() { var list = S.gid ? J(G.groupMessages(S.gid, 0), []) : J(G.messages(S.cur, 0), []); for (var i = list.length - 1; i >= 0; i--) { var m = list[i]; if (m.dir !== 1 && m.kind !== 'sys' && m.kind !== 'd' && !m.cancelled) return m; } return null; }
  function norm(t) { return t.toLocaleLowerCase('tr').replace(/\s+/g, ' ').trim(); }
  /** Bileşen komutları: /geri çek, /iptal, /düzelt <metin>, /onaya sun [FLASH|…] <metin>, /anlaşıldı, /flash <metin> */
  function slash(t) {
    var n = norm(t); if (n.charAt(0) !== '/') return false;
    var m;
    if (n === '/geri çek' || n === '/gericek') { m = lastMine(); if (!m) toast('Geri çekilecek mesaj yok.'); else doAct(m, 'recall'); return true; }
    if (n === '/iptal') { m = lastMine(); if (!m) toast('İptal edilecek mesaj yok.'); else askCancel(m); return true; }
    if (n.indexOf('/düzelt') === 0 || n.indexOf('/duzelt') === 0) { m = lastMine(); var nt = t.replace(/^\s*\/\S+\s*/, ''); if (!m) toast('Düzeltilecek mesaj yok.'); else if (!nt.trim()) askCorrect(m); else doAct(m, 'correct', nt.trim()); return true; }
    if (n === '/devir') { devirOld(); return true; }
    if (n === '/yakın' || n === '/yakin') { yakinMenu(); return true; }
    if (n === '/kapı' || n === '/kapi') { kapiMenu(); return true; }
    if (n === '/davet') { kapiInvite(); return true; }
    if (n === '/doğrula' || n === '/dogrula') { m = lastTheirs(); if (!m) toast('Doğrulatılacak mesaj yok.'); else doAct(m, 'verify'); return true; }
    if (n === '/anlaşıldı' || n === '/anlasildi') { m = lastTheirs(); if (!m) toast('Teyit edilecek mesaj yok.'); else doAct(m, 'wilco'); return true; }
    var om = /^\/(onaya sun|onayasun)\s*(flash|immediate|priority|routine)?\s*([\s\S]*)$/i.exec(t.trim().replace(/^\/onaya\s+sun/i, '/onaya sun'));
    if (om) { submitDraftUi(om[3], (om[2] || 'ROUTINE').toUpperCase()); return true; }
    var pm = /^\/(flash|immediate|priority|routine)\s+([\s\S]+)$/i.exec(t.trim());
    if (pm) { sendPrio(pm[2], pm[1].toUpperCase()); return true; }
    if (n === '/yardım' || n === '/yardim') { toast('/geri çek · /iptal · /düzelt <metin> · /anlaşıldı · /doğrula · /onaya sun [FLASH] <metin> · /flash <metin>', 7000); return true; }
    return false;
  }
  function submitDraftUi(text, prio) {
    if (!S.gid) { toast('Onaya sunma yalnız grupta.'); return false; }
    if (!text || !text.trim()) { toast('Taslak boş.'); return false; }
    var r = J(G.submitDraft(S.gid, text, prio), {}); toast(r.text || r.error || '', 4000);
    if (r.ok) { $('msgInput').value = ''; autosize(); loadChat(true); } return !!r.ok;
  }
  function sendPrio(text, prio) {
    if (!S.gid) { toast('Öncelikli duyuru yalnız grupta.'); return; }
    var id = G.sendGroupPrio(S.gid, text, prio);
    if (id === -2) { if (confirm('FLASH duyuruyu yalnız komutan doğrudan yayınlar. Taslak komutana onaya sunulsun mu?')) submitDraftUi(text, prio); return; }
    if (id < 0) { toast('Gönderilemedi.'); return; }
    $('msgInput').value = ''; autosize(); loadChat(true);
  }
  function composeMenu() {
    var t = $('msgInput').value, items = [];
    if (!S.gid) { toast('Öncelik ve onaya sunma grup sohbetinde kullanılır.'); return; }
    if (!t.trim()) { toast('Önce duyuru metnini yazın.'); return; }
    if (isCmd()) PRIOS.forEach(function (p) { items.push({ label: '📣 ' + PRIO_TR[p] + ' olarak yayınla', fn: function () { sendPrio(t, p); } }); });
    else {
      PRIOS.forEach(function (p) { items.push({ label: '📝 Onaya sun — ' + PRIO_TR[p], fn: function () { submitDraftUi(t, p); } }); });
      items.push({ html: '<p class="small muted">Taslak şifreli olarak yalnız komutana gider. Komutan onaylarsa kendi imzasıyla “Hazırlayan: siz” alt satırıyla yayınlanır. FLASH duyurular komutan onayı olmadan çıkamaz.</p>' });
    }
    items.push({ label: 'Vazgeç' }); sheet('Duyuru', items);
  }
  function openFile(m) {
    var r = J(G.openFile(m.id), {});
    if (!r.ok) { toast(r.error || 'Açılamadı'); return; }
    if (r.img) { $('imgView').src = r.img; $('imgCap').textContent = m.name + ' · ' + size(m.size); $('imgOv').classList.remove('hidden'); }
    else toast('Dosya başka bir uygulamada açılıyor. O uygulama ekran görüntüsünü engellemeyebilir; geçici kopya 10 dk sonra silinir.', 5000);
  }
  function send() {
    var t = $('msgInput').value; if (!t.trim()) return;
    if (slash(t)) { if (/^\s*\/(geri|iptal|düzelt|duzelt|anla|doğrula|dogrula)/i.test(t)) { $('msgInput').value = ''; autosize(); } return; }
    if (S.gid) { if ((G.sendGroupEx ? G.sendGroupEx(S.gid, t, '', !!S.nf) : G.sendGroup(S.gid, t)) < 0) { toast('Gönderilemedi. Grup kapalı olabilir.'); return; } }
    else if ((G.sendEx ? G.sendEx(S.cur, t, !!S.nf) : G.send(S.cur, t)) < 0) { toast('Gönderilemedi.'); return; }
    $('msgInput').value = ''; autosize(); loadChat(true);
  }
  $('sendBtn').onclick = send;
  if ($('prioBtn')) $('prioBtn').onclick = composeMenu;
  function renderNf() { var b = $('nfBtn'); if (!b) return; b.classList.toggle('on', !!S.nf); b.title = S.nf ? 'YENİDEN ADRESLENEMEZ: açık' : 'YENİDEN ADRESLENEMEZ: kapalı'; }
  if ($('nfBtn')) $('nfBtn').onclick = function () { S.nf = !S.nf; renderNf(); toast(S.nf ? '🔒 Sonraki mesajlar YENİDEN ADRESLENEMEZ işaretli gider (imza kapsamında; alıcı yine de ekran görüntüsü alabilir).' : 'YENİDEN ADRESLENEMEZ kapalı.', 4500); };
  function autosize() { var t = $('msgInput'); t.style.height = 'auto'; t.style.height = Math.min(120, t.scrollHeight) + 'px'; }
  $('msgInput').addEventListener('input', autosize);
  window.__gzFileQueued = function (note) { toast(note, 4500); loadChat(true); };

  // ---------- devre ----------
  function pollCircuit() {
    if (!S.cur) return;
    var c = J(G.circuit(S.cur), {}); S.circ = c;
    var chip = $('circChip');
    if (!c.ok) chip.textContent = '🧅 devre yok';
    else chip.textContent = '🧅 ' + c.hops.map(function (h) { return h.ip; }).join(' · ');
    if (!$('circOv').classList.contains('hidden')) renderCirc();
  }
  function renderCirc() {
    var c = S.circ || {}, b = $('circBody'), h = '';
    if (!c.ok) {
      h = '<p class="note">Bu kişiyle şu an kurulu bir Tor devresi yok' + (S.contact && S.contact.online ? '' : ' (bağlantı yok)') + '. Bağlantı kurulunca röleler burada görünür.</p>';
    } else {
      h = '<p class="note">' + (c.kind === 'client' ? 'Bu, <b>sizin kurduğunuz</b> buluşma devresidir.' : 'Bağlantıyı karşı taraf başlattı; bu, <b>sizin onion hizmetinizin</b> buluşma devresidir.') +
        ' Onion↔onion trafikte çıkış düğümü ve tek bir "çıkış IP\'si" yoktur. Karşı tarafın kendi 3 rölesi de vardır; onları göremezsiniz.</p>';
      var prev = S.prevHops || [];
      c.hops.forEach(function (x, i) {
        var isNew = prev.length && prev.indexOf(x.fp) < 0;
        h += '<div class="hop' + (isNew ? ' new' : '') + '"><div class="r1"><b>' + (i + 1) + '. ' + esc(x.role) + '</b>' + (isNew ? '<span class="newtag">YENİ</span>' : '') + '</div>' +
          '<div>' + flag(x.cc) + ' ' + esc(x.country) + ' · <span class="mono">' + esc(x.ip) + '</span></div>' +
          '<div class="small muted">Takma ad: ' + esc(x.nick) + ' · <span class="mono">' + esc((x.fp || '').slice(0, 16)) + '…</span></div></div>';
      });
    }
    b.innerHTML = h;
    var rm = c.rotateMin || 0, lr = c.lastRotate || 0;
    $('circTimes').textContent = 'Son değişim: ' + (lr ? ago(lr) : '—') + (rm ? ' · Otomatik: her ' + rm + ' dk (sonraki ~' + Math.max(0, Math.ceil((lr + rm * 60000 - Date.now()) / 60000)) + ' dk)' : ' · Otomatik değişim kapalı');
  }
  $('rotateBtn').onclick = function () {
    if (S.st && S.st.call && S.st.call.state === 'active') { if (!confirm('Görüşme sürüyor. Devre değişirse görüşme birkaç saniye kesilebilir. Devam edilsin mi?')) return; }
    S.prevHops = S.circ && S.circ.ok ? S.circ.hops.map(function (h) { return h.fp; }) : null;
    G.rotate(); toast('Devreler kapatılıyor, yeni rölelerle yeniden bağlanılıyor…', 4000);
    $('circBody').innerHTML = '<p class="note">⟳ Yeni devre kuruluyor… (Tor üzerinden 5–30 sn)</p>';
  };

  // ---------- arama ----------
  function renderCall(c) {
    S.st = S.st || {}; S.st.call = c; var ov = $('callOv');
    if (!c || c.state === 'idle') {
      if (!ov.classList.contains('hidden')) { ov.classList.add('hidden'); if (c && c.reason) toast(c.reason, 4000); }
      return;
    }
    ov.classList.remove('hidden');
    $('callName').textContent = c.name || '';
    var st = { calling: c.rtt >= 0 ? 'Çalıyor…' : 'Tor üzerinden bağlanılıyor…', ringing: '📞 Gelen arama', active: 'Görüşme ' + Math.floor((c.dur || 0) / 60) + ':' + ('0' + (c.dur || 0) % 60).slice(-2) }[c.state] || '';
    if (c.peerDown) st += ' · bağlantı koptu, yeniden kuruluyor…';
    $('callState').textContent = st;
    $('callQual').textContent = c.state === 'active' ? ('Gecikme ~' + (c.rtt >= 0 ? (c.rtt / 1000).toFixed(1) + ' sn' : '?') + ' · Kalite: ' + c.quality + (c.loss ? ' · kayıp %' + c.loss : '') + ' · ' + (c.codec === 'opus' ? 'Opus 16 kbit/sn' : 'G.711 64 kbit/sn')) : '';
    var b = $('callBtns'); b.innerHTML = '';
    function btn(t, cls, fn) { var x = document.createElement('button'); x.textContent = t; if (cls) x.className = cls; x.onclick = fn; b.appendChild(x); }
    if (c.state === 'ringing') { btn('✅ Cevapla', 'primary', function () { var r = J(G.answer(), {}); if (r.error) toast(r.error); }); btn('❌ Reddet', 'dangerBtn', function () { G.reject(); }); }
    else {
      if (c.state === 'active') { btn(c.muted ? '🎙 Sesi aç' : '🔇 Sessiz', '', function () { G.mute(!c.muted); }); btn(c.speaker ? '📱 Ahize' : '🔊 Hoparlör', '', function () { G.speaker(!c.speaker); }); }
      btn('📕 Kapat', 'dangerBtn', function () { G.hangup(); });
    }
  }

  // ---------- menüler ----------
  function chatMenu() {
    var c = S.contact; if (!c) return;
    sheet(c.name, (window.Cz ? Cz.chatItems(c.cid) : []).concat([
      { label: '📞 Sesli ara (Tor)', fn: doCall },
      { label: '⏱ Kaybolan mesajlar: ' + ttlText(c.ttl), fn: ttlMenu },
      { label: '🔐 Güvenlik numarası / doğrula', fn: safety },
      { label: '📦 Kurye paketi hazırla (SD/USB)', fn: courierOut },
      { label: '✎ Takma adı değiştir', fn: function () { prompt2('Takma ad', 'Örn. Mehmet', c.alias, 'Kaydet', function (v) { G.contactAction(c.cid, 'rename', v); loadHeader(); }); } },
      { label: '📋 Kişinin kimliğini kopyala', fn: function () { G.copyText(c.id); toast('Kopyalandı (60 sn sonra panodan silinir).'); } },
      { label: '🧹 Sohbeti bu telefondan temizle', fn: function () { if (confirm('Bu sohbetteki tüm mesajlar ve dosyalar bu telefondan silinsin mi?')) { G.contactAction(c.cid, 'clear', ''); loadChat(true); } } },
      { label: '⛔ Engelle', fn: function () { if (confirm('Bu kişi engellensin mi? Size bağlanamaz, sohbet silinir.')) { G.contactAction(c.cid, 'block', ''); leaveChat(); } } },
      { label: '🗑 Kişiyi sil', fn: function () { if (confirm('Kişi ve tüm sohbet silinsin mi?')) { G.contactAction(c.cid, 'remove', ''); leaveChat(); } } },
      { label: 'Kapat' }
    ]));
  }
  // v1.6.0 Kurye paketi
  function courierOut() {
    if (!G.courierExport) { toast('Bu sürümde yok.'); return; }
    if (!confirm('Bu kişiye bekleyen giden mesajlar (metin ve imzalı denetim iletileri) onun anahtarına şifreli, sizin imzanızla bir dosyaya yazılacak. Dosya yalnız SD kart ya da USB belleğe kaydedilir; bulut ve dahili alan reddedilir. Dosyalar/sesli notlar pakete girmez. Devam edilsin mi?')) return;
    var r = J(G.courierExport(S.cur), {}); if (!r.ok) toast(r.text || r.error || 'Hazırlanamadı', 5000); else toast(r.text, 4000);
  }
  // v1.6.0 Adres grupları (AIG)



  // ---------- v1.6.0 DEVİR-TESLİM ----------
  function devirNew() {
    var r = J(G.devirNew(), {}); if (!r.ok) { toast(r.error || 'Devir başlatılamadı', 5000); return; }
    $('imgView').src = r.png || ''; $('imgCap').textContent = 'DEVİR-TESLİM: eski telefonda Gizli Hat › 📲 DEVİR-TESLİM ile bu QR\u2019ı okutun. İki telefon aynı Wi-Fi\u2019de ya da hotspot\u2019ta olmalı. 10 dakika geçerli.';
    $('imgOv').classList.remove('hidden');
  }
  function devirOld() {
    sheet('DEVİR-TESLİM (yeni telefona aktar)', [
      { html: '<p class="small muted">Yeni telefonda <b>Eski telefondan devral</b> ile çıkan QR\u2019ı tarayın. İki ekranda aynı kodu onaylayınca kimlik, kişiler, mesajlar ve dosyalar yerel ağdan şifreli aktarılır. <b>Başarılı olursa bu telefondaki Gizli Hat verileri kalıcı olarak silinir.</b> Bulut yok.</p><textarea id="devQr" rows="2" class="mono" placeholder="gizlihat:devir:…"></textarea>' },
      { label: '📷 QR tara (kamera)', keep: true, fn: function () { G.scanQr(true); } },
      { label: 'Bağlan', cls: 'primary', keep: true, fn: function () { var r = J(G.devirOld($('devQr').value), {}); if (!r.ok) { toast(r.error || 'Bağlanılamadı', 5000); return; } closeSheet(); toast('Yeni telefona bağlanılıyor…'); } },
      { label: 'Vazgeç' }
    ]);
  }
  window.__gzDevir = function (ph, o) {
    o = o || {};
    if (ph === 'connected') { $('imgOv').classList.add('hidden'); toast('Bağlandı. Kodu karşılaştırın.'); }
    else if (ph === 'code') { $('imgOv').classList.add('hidden'); } if (ph === 'code') sheet('Kodları karşılaştırın', [
      { html: '<p class="small muted">İki telefonda da aynı kod görünmeli. Farklıysa araya biri girmiş olabilir: İPTAL edin.</p><p class="devcode" id="devCode" style="font-size:34px;text-align:center;letter-spacing:4px"><b>' + esc(o.code) + '</b></p>' },
      { label: 'Kodlar aynı — onayla', cls: 'primary', fn: function () { G.devirDecide(true); toast('Onaylandı. Aktarım karşı tarafın da onayını bekliyor.'); } },
      { label: 'Kod farklı — İPTAL', cls: 'danger', fn: function () { G.devirDecide(false); toast('Devir iptal edildi.'); } }
    ]);
    else if (ph === 'done') { closeSheet(); toast('Devir tamam (' + o.files + ' parça). Eski PIN\u2019inizle girin.', 6000); refresh(); }
    else if (ph === 'sent') toast('Aktarım doğrulandı. Bu telefondaki Gizli Hat verileri siliniyor…', 6000);
    else if (ph === 'cancel') { closeSheet(); toast('Devir iptal edildi; hiçbir şey silinmedi.', 5000); }
    else if (ph === 'error') { closeSheet(); toast('Devir başarısız: ' + (o.error || '') + ' — hiçbir şey silinmedi.', 6000); }
  };
  // ---------- v1.6.0 Yakın muhabere ----------
  function yakinMenu() {
    var y = J(G.yakinStatus(), {}); if (!y.ok) { toast(y.error || 'Okunamadı'); return; }
    var st = !y.on ? 'KAPALI' : y.blocked ? 'KARARTMA (' + esc(y.level) + ') nedeniyle durduruldu' : y.active ? 'AÇIK · yakında bağlı kişi: ' + y.peers : 'AÇIK · başlatılıyor';
    sheet('Yakın muhabere', [
      { html: '<p class="small muted">Aynı yerel Wi-Fi ağındaki kişilerinize Tor\u2019a çıkmadan doğrudan bağlanır. Aynı kimlik anahtarları ve uçtan uca şifreleme; yalnız onaylı kişiler; <b>aktarma yok</b> (grup ve başkasının mesajı bu yoldan geçmez). İşaret kimlik içermez. Karartma NORMAL dışındaki her seviyede kendiliğinden kapanır. Varsayılan KAPALI. Bluetooth yoktur.</p><p class="small" id="yakinSt">Durum: <b>' + st + '</b></p>' },
      y.on ? { label: 'Yakın muhabereyi KAPAT', cls: 'danger', fn: function () { J(G.yakinSet(false), {}); toast('Yakın muhabere kapandı.'); } }
           : { label: '📡 Yakın muhabereyi AÇ', cls: 'primary', fn: function () { var r = J(G.yakinSet(true), {}); toast(r.blocked ? 'Açıldı ama Karartma ' + r.level + ' olduğu için yayın yapmıyor.' : 'Yakın muhabere açık: aynı ağdaki kişileriniz aranıyor.', 4500); } },
      { label: 'Kapat' }
    ]);
  }
  // ---------- v1.6.0 KAPI / İÇ HAT ----------
  function kapiMenu() {
    var k = J(G.kapiStatus(), {}); if (!k.ok) { toast(k.error || 'KAPI okunamadı'); return; }
    var info = '<p class="small muted">KAPI kipinde 0x kimliğiniz yalnız tanışma kapısıdır. Yabancılar sizi yalnız <b>10 dakika geçerli, tek kullanımlık</b> davet QR\u2019ı ile ekleyebilir. Her kişiye ona özel, yetkili bir <b>iç hat</b> verilir; kapıyı kapatmak/değiştirmek mevcut kişileri bozmaz. Bulut yok.</p>' +
      '<p class="small" id="kapiSt">Durum: <b>' + (k.on ? 'AÇIK' : 'KAPALI') + '</b>' + (k.on ? ' · Kapı: <b>' + (k.open ? 'açık' : 'kapalı') + '</b> · Geçerli davet: ' + k.invites + ' · İç hat: ' + k.moved + '/' + (k.moved + k.pending) + (k.identity ? ' · 0x onion hâlâ yayında (' + k.pending + ' kişi iç hatta geçmedi)' : ' · 0x onion yayında değil') : '') + '</p>';
    var items = [{ html: info }];
    if (!k.on) items.push({ label: '🚪 KAPI kipini aç', cls: 'primary', fn: function () { J(G.kapiSet(true), {}); toast('KAPI açık: yabancılar yalnız davetle girebilir.'); kapiMenu(); } });
    else {
      items.push({ label: '▦ Davet QR\u2019ı oluştur (10 dk)', cls: 'primary', fn: kapiInvite });
      items.push({ label: k.open ? '🔒 KAPIYI KAPAT' : '🔓 Kapıyı aç', fn: function () { J(G.kapiDoor(k.open ? 'close' : 'open'), {}); toast(k.open ? 'Kapı kapandı; bekleyen davetler iptal.' : 'Kapı açıldı.'); kapiMenu(); } });
      items.push({ label: '♻ KAPIYI DEĞİŞTİR', fn: function () { J(G.kapiDoor('rotate'), {}); toast('Yeni kapı adresi; eski davetler geçersiz. Kişileriniz etkilenmedi.'); kapiMenu(); } });
      items.push({ label: 'KAPI kipini kapat', cls: 'danger', fn: function () { J(G.kapiSet(false), {}); toast('KAPI kapalı: 0x kimliğiniz yeniden doğrudan bağlantı kabul eder.'); kapiMenu(); } });
    }
    items.push({ label: 'Kapat' });
    sheet('KAPI / İç hat', items);
  }
  function kapiInvite() {
    var r = J(G.kapiInvite(), {}); if (!r.ok) { toast(r.error || 'Davet oluşturulamadı', 5000); return; }
    var until = new Date(r.exp); S.lastInvite = r.qr;
    $('imgView').src = r.png || ''; $('imgCap').textContent = 'Tek kullanımlık davet · ' + String(until.getHours()).padStart(2, '0') + ':' + String(until.getMinutes()).padStart(2, '0') + '\u2019e kadar geçerli. Karşı taraf Kişi ekle › QR tara ile okutsun. Ekran görüntüsü alınamaz.';
    $('imgOv').classList.remove('hidden');
  }
  function aigMenu() {
    var lists = J(G.aigLists ? G.aigLists() : '[]', []), items = [{ html: '<p class="small muted">Kayıtlı adres listeleri yalnız bu telefonda, şifreli durur. Gönderimde her muhataba <b>ayrı</b> şifreli kopya kendi Tor hattından gider; muhataplar birbirini görmez. Yalnız <b>EYLEM</b> muhatapları ANLAŞILDI verir; <b>BİLGİ</b> muhatapları teyit vermez.</p>' }];
    lists.forEach(function (l) {
      var e = l.members.filter(function (m) { return m.role === 'EYLEM'; }).length;
      items.push({ label: '📇 ' + l.name + ' (' + l.members.length + ' muhatap · ' + e + ' EYLEM)', fn: function () { aigOne(l); } });
    });
    items.push({ label: '＋ Yeni adres grubu', cls: 'primary', fn: function () { aigEdit(null); } });
    items.push({ label: 'Kapat' }); sheet('Adres grupları (AIG)', items);
  }
  function aigOne(l) {
    sheet(l.name, [
      { html: '<div class="small">' + l.members.map(function (m) { return esc(m.name) + ' — <b>' + esc(m.role) + '</b>'; }).join('<br>') + '</div>' },
      { label: '📣 Bu gruba gönder', cls: 'primary', fn: function () { prompt2('AIG: ' + l.name, 'Emir / mesaj metni', '', 'Her muhataba ayrı gönder', function (v) { if (!v.trim()) return; var r = J(G.aigSend(l.id, v, !!S.nf), {}); toast(r.text || r.error || '', 5000); renderHome(); }, true); } },
      { label: '📊 Son gönderimin durumu', fn: function () { aigStat(l); } },
      { label: '✎ Düzenle', fn: function () { aigEdit(l); } },
      { label: '🗑 Sil', fn: function () { if (confirm('“' + l.name + '” adres grubu silinsin mi? (Gönderilmiş mesajlar silinmez.)')) { var r = J(G.aigDelete(l.id), {}); toast(r.text || ''); } } },
      { label: 'Kapat' }
    ]);
  }
  function aigStat(l) {
    var r = J(G.aigStatus(l.id), {}); if (!r.ok || !r.n) { toast('Bu grupla henüz gönderim yapılmadı.'); return; }
    var h = '<p class="small">' + hhmm(r.ts) + ' · iletildi ' + r.delivered + '/' + r.n + ' · ANLAŞILDI ' + r.wilco + '/' + r.eylem + ' (EYLEM)</p>' + r.items.map(function (x) {
      return '<div class="small">' + esc(x.name) + ' — ' + esc(x.role) + ' · ' + (x.st >= 3 ? 'okundu' : x.st === 2 ? 'iletildi' : x.st === 1 ? 'gönderildi' : x.st === 0 ? 'kuyrukta' : '—') + (x.role === 'EYLEM' ? (x.wilco ? ' · ✔ ANLAŞILDI' : ' · ⏳ teyit bekleniyor') : '') + '</div>';
    }).join('');
    sheet('Durum: ' + l.name, [{ html: h }, { label: 'Kapat' }]);
  }
  function aigEdit(l) {
    var cts = J(G.contacts(), []).filter(function (c) { return c.state === 'ok'; });
    if (!cts.length) { toast('Önce onaylı kişi ekleyin.'); return; }
    var cur = {}; if (l) l.members.forEach(function (m) { cur[m.cid] = m.role; });
    var rows = cts.map(function (c) { var r = cur[c.cid] || ''; return '<label class="row between"><span>' + esc(c.name) + '</span><select data-cid="' + c.cid + '"><option value=""' + (r ? '' : ' selected') + '>—</option><option value="EYLEM"' + (r === 'EYLEM' ? ' selected' : '') + '>EYLEM</option><option value="BİLGİ"' + (r === 'BİLGİ' ? ' selected' : '') + '>BİLGİ</option></select></label>'; }).join('');
    sheet(l ? 'Adres grubunu düzenle' : 'Yeni adres grubu', [
      { html: '<input type="text" id="aigName" placeholder="Ad (ör. Bölük komutanları)" maxlength="60"><div class="mt">' + rows + '</div>' },
      { label: 'Kaydet', cls: 'primary', keep: true, fn: function () {
        var ms = []; document.querySelectorAll('#sheet select[data-cid]').forEach(function (x) { if (x.value) ms.push({ cid: +x.getAttribute('data-cid'), role: x.value }); });
        var r = J(G.aigSave(l ? l.id : '', $('aigName').value, JSON.stringify(ms)), {});
        if (!r.ok) { toast(r.text || r.error || 'Kaydedilemedi', 4000); return; }
        closeSheet(); toast(r.text); aigMenu();
      } },
      { label: 'Vazgeç' }
    ]);
    $('aigName').value = l ? l.name : '';
  }
  function courierIn() { if (!G.courierImport) { toast('Bu sürümde yok.'); return; } G.courierImport(); toast('SD kart ya da USB bellekteki kurye paketini (.gzk) seçin.', 4000); }
  window.__gzCourier = function (r) { r = typeof r === 'string' ? J(r, {}) : r; toast(r.text || '', 6000); if (r.ok && r.cid) { renderHome(); } if (S.view === 'vChat') loadChat(true); };
  function ttlMenu() {
    var opts = [[0, 'Kapalı'], [30, '30 saniye'], [300, '5 dakika'], [3600, '1 saat'], [86400, '1 gün'], [604800, '1 hafta']];
    sheet('Kaybolan mesajlar', [{ html: '<p class="small muted">Yeni mesajlar, okunduktan (gelen) / iletildikten (giden) sonra bu süre dolunca iki telefondan da silinir. Karşı tarafa da bildirilir.</p>' }].concat(opts.map(function (o) {
      return { label: (S.contact.ttl === o[0] ? '● ' : '○ ') + o[1], fn: function () { G.contactAction(S.cur, 'ttl', String(o[0])); setTimeout(function () { loadChat(true); }, 200); } };
    })).concat([{ label: 'Vazgeç' }]));
  }
  function safety() {
    var c = S.contact;
    sheet('Güvenlik numarası', [
      { html: '<p class="small">Bu numara sizin ve ' + esc(c.name) + ' kimliklerinden hesaplanır; iki telefonda da <b>aynı</b> görünmelidir. Yüz yüze ya da güvendiğiniz başka bir kanaldan karşılaştırın.</p><div class="safety mono">' + esc(c.safety) + '</div><p class="small muted">Kişinin kimliği:<br><span class="mono" style="word-break:break-all">' + esc(c.id) + '</span></p>' +
        (c.pq ? '<p class="small">Kuantum anahtar parmak izleri (ML-DSA-65 + ML-KEM-768, SHA-384) — karşı telefonda tersi görünmeli:<br>Onun: <span class="mono">' + esc(c.pqfp) + '</span><br>Sizin: <span class="mono">' + esc(c.mypqfp) + '</span></p>'
              : '<p class="small warnTxt">⚠ Kuantum korumasız: bu kişiyle henüz hibrit (kuantum dirençli) bağlantı kurulmadı ya da kişi eski sürümde. Kişiden Turan Asistan 1.8.0\'a güncellemesini isteyin.</p>') },
      { label: c.verified ? '✖ Doğrulama işaretini kaldır' : '✔ Karşılaştırdım, aynı — doğrulandı olarak işaretle', cls: c.verified ? '' : 'primary', fn: function () { G.contactAction(c.cid, 'verify', c.verified ? '0' : '1'); loadChat(true); } },
      { label: 'Kapat' }
    ]);
  }
  function doCall() {
    if (!S.contact || S.contact.state !== 'ok') { toast('Arama için bağlantının iki tarafça onaylanmış olması gerekir.'); return; }
    var r = J(G.call(S.cur), {}); if (r.error) toast(r.error, 4000);
  }

  // ---------- ayarlar ----------
  function renderSettings() {
    var s = J(G.settings(), {}); S.st = S.st || {}; S.st.karartma = J(G.karartma(), S.st.karartma || {}); renderKarartma();
    $('setRotate').value = String(s.rotateMin); $('setLock').value = String(s.lockSec);
    $('setRead').checked = !!s.readReceipts; $('setBoot').checked = !!s.bootOnline; $('setWipeFail').checked = !!s.wipeOnFail; $('setBio').checked = !!s.bio;
    $('setBio').disabled = !(S.st && S.st.bio);
    $('battState').textContent = s.battery ? '(muaf ✔)' : '(açık)';
    $('verInfo').textContent = 'Turan Asistan ' + G.version() + ' · Tor ' + ((S.st && S.st.tor && S.st.tor.version) || '') + ' · Ses: ' + (S.st && S.st.opus ? 'Opus' : 'G.711');
  }
  $('setRotate').onchange = function () { G.setSetting('rotateMin', this.value); toast(this.value === '0' ? 'Otomatik devre değişimi kapatıldı.' : 'Devre her ' + this.value + ' dakikada bir değişecek.'); };
  $('setLock').onchange = function () { G.setSetting('lockSec', this.value); };
  $('setRead').onchange = function () { G.setSetting('readReceipts', this.checked ? '1' : '0'); };
  $('setBoot').onchange = function () { G.setSetting('bootOnline', this.checked ? '1' : '0'); };
  $('setWipeFail').onchange = function () { G.setSetting('wipeOnFail', this.checked ? '1' : '0'); if (this.checked) toast('Dikkat: 10 hatalı PIN denemesinde tüm Gizli Hat verileri silinir.', 4500); };
  $('setBio').onchange = function () { G.setSetting('bio', this.checked ? '1' : '0'); };

  // ---------- eylemler ----------
  var ACT = {
    close: function () { G.close(); },
    help: function () { S.helpFrom = S.view; show('vHelp'); $('vHelp').querySelector('.scroll').scrollTop = 0; },
    helpBack: function () { show(S.helpFrom || 'vHome'); },
    settings: function () { renderSettings(); show('vSettings'); },
    home: function () { show('vHome'); renderHome(); },
    back: leaveChat,
    copyId: function () { G.copyId(); toast('Kimlik kopyalandı. Güvenlik için 60 sn sonra panodan silinecek.'); },
    shareId: function () { G.shareId(); },
    showQr: function () { $('imgView').src = G.qr(); $('imgCap').textContent = 'Karşı taraf bu QR kodu Gizli Hat › Kişi ekle › QR tara ile okutabilir.'; $('imgOv').classList.remove('hidden'); },
    closeImg: function () { $('imgOv').classList.add('hidden'); $('imgView').src = ''; },
    add: function () { addContact(''); },
    attach: function () { G.pickFile(S.cur); },
    call: doCall,
    chatMenu: function () { if (S.gid) groupMenu(); else chatMenu(); },
    wallet: function () { if (window.Cz) Cz.open(); },
    walletBack: function () { if (window.Cz) Cz.back(); renderHome(); },
    newGroup: newGroup,
    courierIn: courierIn,
    aig: aigMenu,
    kapi: kapiMenu,
    yakin: yakinMenu,
    devirNew: devirNew,
    devirOld: devirOld,
    safety: function () { if (S.contact) safety(); },
    circuit: function () { pollCircuit(); renderCirc(); $('circOv').classList.remove('hidden'); },
    closeCirc: function () { $('circOv').classList.add('hidden'); },
    battery: function () { G.battery(); },
    changePin: function () { startPin('old'); },
    panic: function () {
      prompt2('Panik silme', 'Onay için SİL yazın', '', '🚨 Kalıcı olarak sil', function (v) {
        if (v.trim().toLocaleUpperCase('tr-TR') !== 'SİL') { toast('Onay metni hatalı; hiçbir şey silinmedi.'); return; }
        G.panic('SİL');
      }, false, 'dangerBtn');
    }
  };
  document.addEventListener('click', function (e) {
    var t = e.target.closest('[data-act]'); if (!t) return;
    if (t.id === 'imgOv' && e.target !== t && e.target.id !== 'imgView') return;
    var f = ACT[t.dataset.act]; if (f) { e.preventDefault(); f(); }
  });
  $('circOv').onclick = function (e) { if (e.target === $('circOv')) $('circOv').classList.add('hidden'); };

  // ---------- yerel olaylar ----------
  window.__gz = function (type, d) {
    d = d || {};
    switch (type) {
      case 'karartma': if (S.st) { S.st.karartma = { level: d.level, name: d.name, needsHatAc: d.level === 3 }; if (d.level === 3) S.st.online = false; renderKarartma(); renderTor(S.st.tor, S.st.online); } break;
      case 'tor': if (S.st) { renderTor(d, S.st.online); } break;
      case 'contacts': if (S.view === 'vHome') renderHome(); else if (S.view === 'vChat') loadHeader(); break;
      case 'groups': if (S.view === 'vHome') renderHome(); else if (S.view === 'vChat' && S.gid) loadHeader(); break;
      case 'gmsgs': if (S.view === 'vChat' && S.gid && d.gid === S.gid) loadChat(false); else if (S.view === 'vHome') renderHome(); break;
      case 'msgs': if (S.view === 'vChat' && !S.gid && (d.cid === S.cur || d.cid === -1)) loadChat(false); else if (S.view === 'vHome') renderHome(); break;
      case 'presence': if (S.view === 'vChat' && d.cid === S.cur) { loadHeader(); if (d.online) setTimeout(pollCircuit, 800); } else if (S.view === 'vHome') renderHome(); break;
      case 'rtt': S.rtt[d.cid] = d.rtt; break;
      case 'rotated': S.st && (S.st.lastRotate = d.at); setTimeout(pollCircuit, 3000); setTimeout(pollCircuit, 8000); setTimeout(pollCircuit, 15000); if (d.manual) toast('Tor devresi değiştirildi (' + d.closed + ' devre kapatıldı). Yeni röleler kuruluyor.', 4000); break;
      case 'call': renderCall(d); break;
      case 'progress': S.progress[d.mid] = Math.round(100 * d.done / Math.max(1, d.size)); break;
      case 'error': if (!d.cid || d.cid === S.cur) toast(d.text, 4500); break;
    }
  };
  window.__gzResume = function () { refresh(); };
  window.__gzPause = function () {};
  window.__gzWiped = function () { S.cur = 0; S.gid = null; S.view = ''; ['sheet', 'circOv', 'callOv', 'imgOv'].forEach(function (x) { $(x).classList.add('hidden'); }); refresh(); };
  window.__gzBack = function () {
    var ovs = ['sheet', 'circOv', 'imgOv']; for (var i = 0; i < ovs.length; i++) if (!$(ovs[i]).classList.contains('hidden')) { $(ovs[i]).classList.add('hidden'); return true; }
    if (S.view === 'vWallet' && window.Cz) return Cz.back();
    if (S.view === 'vChat') { leaveChat(); return true; }
    if (S.view === 'vSettings' || S.view === 'vHelp') { show(S.view === 'vHelp' ? (S.helpFrom || 'vHome') : 'vHome'); return true; }
    return false;
  };
  // v1.7.0 cüzdan arayüzüne yardımcılar
  window.GZ = { esc: esc, J: J, toast: toast, show: show, sheet: sheet, closeSheet: closeSheet, prompt2: prompt2, ago: ago, S: S, loadChat: function (x) { loadChat(x); } };
  setInterval(function () { if (S.st && S.st.call && S.st.call.state !== 'idle') renderCall(J(G.callStatus(), {})); }, 1000);
  refresh();
})();
