/* v1.8.1 Gizli cüzdan arayüzü (GERÇEK PARA — yalnız ana ağlar: BTC, XMR, ETH L1, SOL) — yerel köprü: window.CuzdanNative. Anahtar/tohum/adres günlüğe yazılmaz. */
(function () {
  'use strict';
  var N = window.CuzdanNative, Z = window.GZ;
  if (!N || !Z) return;
  var $ = function (id) { return document.getElementById(id); };
  var esc = Z.esc, J = Z.J, toast = Z.toast;
  var C = { st: null, words: null, xseed: null, prep: null, busy: {} };
  // [kod, ad, birim, ondalık, ağ (her coin yalnız kendi ana ağında), ücret nasıl ödenir]
  var COINS = [['BTC', 'Bitcoin', 'BTC', 8, 'Bitcoin ana ağı', 'BTC'], ['XMR', 'Monero', 'XMR', 12, 'Monero ana ağı', 'XMR'],
    ['ETH', 'Ethereum', 'ETH', 18, 'Ethereum ana ağı (L1, chainId 1)', 'ETH (gaz)'], ['SOL', 'Solana', 'SOL', 9, 'Solana ana ağı (mainnet-beta)', 'SOL']];
  function unitOf(c) { for (var i = 0; i < COINS.length; i++) if (COINS[i][0] === c) return COINS[i]; return COINS[0]; }
  function fmt(c, units) { var u = unitOf(c), s = String(units == null ? '0' : units), neg = s.charAt(0) === '-'; if (neg) s = s.slice(1); while (s.length <= u[3]) s = '0' + s; var a = s.slice(0, s.length - u[3]), b = s.slice(s.length - u[3]).replace(/0+$/, ''); return (neg ? '-' : '') + a + (b ? ',' + b : '') + ' ' + u[2]; }
  function pinSheet(title, okText, cb, withBio) {
    var h = '<div class="small muted">' + esc(title) + '</div><input id="czPin" type="password" inputmode="numeric" autocomplete="off" maxlength="12" placeholder="Cüzdan PIN\'i (4–12 rakam)" class="wide">' +
      '<button id="czPinOk" class="primary wide">' + esc(okText) + '</button>' + (withBio ? '<button id="czPinBio" class="link wide">Parmak izi / yüz ile</button>' : '');
    Z.sheet('🔐 ' + title, [{ html: h }]);
    setTimeout(function () { var i = $('czPin'); if (i) i.focus(); }, 50);
    $('czPinOk').onclick = function () { var v = $('czPin').value; $('czPin').value = ''; Z.closeSheet(); cb(v, false); };
    if (withBio && $('czPinBio')) $('czPinBio').onclick = function () { Z.closeSheet(); cb(null, true); };
  }
  function open() { Z.show('vWallet'); render(); }
  function back() { if (C.words) { if (!confirm('Tohum kelimelerini yedeklediğinizi onaylamadan çıkılsın mı? Kelimeler bir daha GÖSTERİLMEZ.')) return true; C.words = null; C.xseed = null; } Z.show('vHome'); return true; }
  function banner(st) {
    var w = st.why ? '<div class="czWarn">⚠ ' + esc(st.why) + '</div>' : '';
    var m = st.migrated ? '<div class="czWarn">ℹ Test ağları kaldırıldı: eski test bakiyeleri/geçmişi ve kişilerin test adresleri silindi; kurtarma kelimeleriniz aynı. Kişilerinizden yeni (ana ağ) adres isteyin.</div>' : '';
    return '<div class="czMain">⚠ GERÇEK PARA — ANA AĞLAR. Bitcoin · Monero · Ethereum (L1) · Solana. Gönderimler geri alınamaz.</div>' + m + w;
  }
  function render() {
    var b = $('czBody'); C.st = J(N.status(), {}); var st = C.st;
    if (st.ok === false) { b.innerHTML = '<p>' + esc(st.error || 'Kilitli') + '</p>'; return; }
    var h = banner(st);
    if (C.words) {
      var ws = C.words.split(' ');
      h += '<h2>Kurtarma kelimeleri (BIP39, ' + ws.length + ' kelime)</h2><div class="czWarn">⚠ <b>GERÇEK PARA.</b> Bu kelimeler tüm coinlerinizin (BTC, XMR, ETH, SOL) TEK yedeğidir. Telefon kaybolursa ya da silinirse paranız yalnız bunlarla kurtarılır; bilen herkes paranızı alır.</div><p class="small"><b>Yalnız bir kez gösterilir.</b> Kâğıda yazın; fotoğraf çekmeyin, ekran görüntüsü almayın, buluta/mesaja koymayın, kimseyle (Turan dahil) paylaşmayın.</p><ol class="czWords">' +
        ws.map(function (w) { return '<li>' + esc(w) + '</li>'; }).join('') + '</ol>';
      if (C.xseed) h += '<h3>Monero tohumu (25 kelime)</h3><p class="small">Monero cüzdanı yukarıdaki kelimelerden türetilir; bu 25 kelime yalnız başka Monero uygulamalarında (ana ağ, geri yükleme yüksekliği 3800000) geri yükleme içindir.</p><div class="mono small czX">' + esc(C.xseed) + '</div>';
      h += '<button id="czBackup" class="primary wide">Yazdım — doğrula</button>';
      b.innerHTML = h; $('czBackup').onclick = quiz; return;
    }
    if (!st.exists) {
      h += '<p>Bu telefonda cüzdan yok. Saklamasız: anahtarlar yalnız bu telefonda, PIN ve donanım anahtarıyla şifreli. Tüm bağlantılar Tor üzerinden.</p>' +
        '<button id="czNew" class="primary wide">Yeni cüzdan oluştur</button><button id="czRestore" class="link wide">Kelimelerle geri yükle</button>';
      b.innerHTML = h;
      $('czNew').onclick = function () { pinSheet('Yeni cüzdan PIN\'i', 'Devam', function (p1) { pinSheet('PIN\'i tekrar girin', 'Oluştur', function (p2) { if (p1 !== p2) return toast('PIN\'ler aynı değil.'); var r = J(N.create(p1), {}); if (!r.ok) return toast(r.error); C.words = r.words; C.xseed = r.xmrSeed; render(); }); }); };
      $('czRestore').onclick = function () { Z.prompt2('Kurtarma kelimeleri', '12 veya 24 kelime, boşlukla', '', 'Devam', function (w) { if (!w) return; Z.prompt2('Monero tarama başlangıcı', 'Boş = 3700000 (≈ Haziran 2026). Daha önce Monero aldıysanız ilk alım tarihinden ÖNCESİNİ girin: yükseklik (ör. 3500000) ya da tarih YYYY-AA-GG', '', 'Devam', function (xf) { if (xf == null) return; pinSheet('Yeni cüzdan PIN\'i', 'Geri yükle', function (p) { var r = J(N.restore2 ? N.restore2(w, p, xf || '') : N.restore(w, p), {}); if (!r.ok) return toast(r.error, 5000); toast('Cüzdan geri yüklendi. Monero ' + (r.xmrHeight != null ? r.xmrHeight : '') + ' yüksekliğinden taranır.', 5000); render(); }); }); }, true); };
      return;
    }
    if (!st.unlocked) {
      h += '<p>Cüzdan kilitli.</p><button id="czUnlock" class="primary wide">PIN ile aç</button>' + (st.bio ? '<button id="czBio" class="link wide">Parmak izi / yüz ile aç</button>' : '');
      b.innerHTML = h;
      $('czUnlock').onclick = function () { pinSheet('Cüzdanı aç', 'Aç', function (p) { var r = J(N.unlock(p), {}); if (!r.ok) return toast(r.error); render(); }); };
      if ($('czBio')) $('czBio').onclick = function () { N.bio(1, ''); };
      return;
    }
    if (!st.backedUp) h += '<div class="czWarn">⚠ Kurtarma kelimelerinin yedeği doğrulanmadı.</div>';
    var bal = st.bal || {};
    COINS.forEach(function (c) {
      var x = bal[c[0]], line = x ? fmt(c[0], x.total) + (c[0] === 'XMR' && x.unlocked != null && String(x.unlocked) !== String(x.total) ? ' <span class="small muted">(harcanabilir ' + fmt(c[0], x.unlocked) + ')</span>' : '') + '<div class="small muted">' + Z.ago(x.at) + ' güncellendi</div>' : '<span class="muted">— yenilenmedi</span>';
      h += '<div class="czCoin"><div class="row between"><b>' + c[1] + ' <span class="small muted">· ' + esc(c[4]) + '</span></b><span>' + line + '</span></div><div class="row czBtns">' +
        '<button data-cz="refresh" data-c="' + c[0] + '">⟳ Yenile</button><button data-cz="recv" data-c="' + c[0] + '">⬇ Al</button><button data-cz="send" data-c="' + c[0] + '">⬆ Gönder</button><button data-cz="hist" data-c="' + c[0] + '">☰ Geçmiş</button></div></div>';
    });
    h += '<div class="row czBtns mt"><button data-cz="refresh" data-c="ALL">⟳ Hepsini yenile</button><button data-cz="settings">⚙︎ Ayarlar</button><button data-cz="lock">🔒 Kilitle</button></div>' +
      '<p class="small muted">Arka planda eşitleme yapılmaz; bakiye yalnız “Yenile” ile ve Tor üzerinden alınır. KIRMIZI karartmada yalnız sizin başlattığınız işlem bağlanır, SİYAH’ta cüzdan ağı tamamen kapalıdır.</p>';
    b.innerHTML = h;
  }
  function quiz() {
    var n = C.words.split(' ').length, pos = []; while (pos.length < 3) { var r = 1 + Math.floor(Math.random() * n); if (pos.indexOf(r) < 0) pos.push(r); }
    pos.sort(function (a, b) { return a - b; });
    var h = '<p class="small">Yedeğinize bakarak şu sıradaki kelimeleri yazın:</p>' + pos.map(function (p) { return '<input class="wide czQ" data-p="' + p + '" autocomplete="off" autocapitalize="none" placeholder="' + p + '. kelime">'; }).join('') + '<button id="czQok" class="primary wide">Doğrula</button>';
    Z.sheet('Yedek doğrulama', [{ html: h }]);
    $('czQok').onclick = function () { var a = {}; document.querySelectorAll('.czQ').forEach(function (i) { a[i.dataset.p] = i.value; }); var r = J(N.confirmBackup(JSON.stringify(a)), {}); if (!r.ok) return toast(r.error, 5000); Z.closeSheet(); C.words = null; C.xseed = null; toast('Yedek doğrulandı. Kelimeler artık gösterilmez.'); render(); };
  }
  function recv(coin, fresh) {
    var r = J(N.receive(coin, !!fresh), {}); if (!r.ok) return toast(r.error);
    var u = unitOf(coin);
    Z.sheet(u[1] + ' alma adresi — ' + u[4], [
      { html: '<img class="czQr" src="' + r.png + '" alt="QR"><div class="mono small czAddr">' + esc(r.address) + '</div><p class="small"><b>Ağ: ' + esc(u[4]) + '.</b> Bu adrese yalnız ' + esc(u[4]) + ' üzerinden ' + esc(u[2]) + ' gönderilmeli.' + (coin === 'ETH' ? ' Aynı adres başka EVM zincirlerinde (L2, BSC vb.) de geçerli görünür; oralardan gönderilen coinleri bu cüzdan GÖSTERMEZ.' : '') + '</p>' },
      { label: '📋 Kopyala (30 sn sonra panodan silinir)', fn: function () { N.copy(r.address); toast('Kopyalandı.'); } },
      { label: (coin === 'ETH' || coin === 'SOL') ? 'Kapat' : '♻ Taze adres üret', fn: function () { if (coin !== 'ETH' && coin !== 'SOL') recv(coin, true); } }
    ]);
  }
  function send(coin, cid) {
    var u = unitOf(coin);
    if (cid) { Z.prompt2('💰 ' + u[1] + ' gönder — ' + u[4], 'Tutar (' + u[2] + ')', '', 'Ücreti hesapla', function (a) { if (!a) return; toast('Tor üzerinden hazırlanıyor…'); N.payContact(cid, coin, a); }); return; }
    Z.prompt2(u[1] + ' — alıcı adresi (' + u[4] + ')', 'Adres (' + u[4] + ')', '', 'Devam', function (to) {
      if (!to) return;
      Z.prompt2(u[1] + ' — tutar', 'Tutar (' + u[2] + ')', '', 'Ücreti hesapla', function (a) { if (!a) return; toast('Tor üzerinden hazırlanıyor…'); N.prepare(coin, to, a); });
    });
  }
  function preview(d) {
    if (!d.ok) return toast(d.error, 5500);
    C.prep = d;
    var h = '<div class="czMain">⚠ GERÇEK PARA · ' + esc(d.net || unitOf(d.coin)[4]) + '</div><table class="czT"><tr><td>Ağ</td><td><b>' + esc(d.net || unitOf(d.coin)[4]) + '</b></td></tr><tr><td>Gönderilen</td><td>' + esc(d.unit) + '</td></tr><tr><td>Alıcı (tam adres)</td><td class="mono small czAddr">' + esc(d.to) + '</td></tr><tr><td>Tutar</td><td>' + esc(d.amount) + ' ' + esc(d.unit) + '</td></tr><tr><td>Ağ ücreti' + (d.coin === 'ETH' ? ' (en çok)' : '') + '</td><td>' + esc(d.fee) + ' ' + esc(d.unit) + (d.feeInfo ? '<div class="small muted">' + esc(d.feeInfo) + '</div>' : '') + '</td></tr><tr><td><b>Toplam (bakiyeden düşecek)</b></td><td><b>' + esc(d.total) + ' ' + esc(d.unit) + '</b></td></tr></table>' + (d.warn ? '<div class="czWarn">⚠ ' + esc(d.warn) + '</div>' : '') +
      '<p class="small">Adresi karakter karakter son kez kontrol edin. Gönderim <b>geri alınamaz</b>; yanlış adrese/ağa giden para kurtarılamaz.</p>';
    Z.sheet('Gönderimi onayla', [{ html: h },
      { label: '🔐 PIN ile onayla ve gönder', cls: 'primary', fn: function () { pinSheet('Gönderimi onayla', 'Gönder', function (p, bio) { if (bio) N.bio(2, ''); else N.confirm(p); toast('Gönderiliyor (Tor)…'); }, C.st && C.st.bio); } },
      { label: 'Vazgeç', fn: function () { N.cancelSend(); C.prep = null; } }]);
  }
  function hist(coin) {
    var a = J(N.history(coin), []);
    var h = a.length ? a.map(function (t) { return '<div class="czH"><span class="mono small">' + esc(String(t.txid).slice(0, 14)) + '…</span> <b>' + fmt(coin, t['in']) + '</b> <span class="small muted">' + (t.pending ? 'bekliyor' : (t.conf || 0) + ' onay') + '</span></div>'; }).join('') : '<p class="muted">Kayıt yok (önce Yenile).</p>';
    Z.sheet(unitOf(coin)[1] + ' geçmişi', [{ html: h }]);
  }
  function settings() {
    var s = J(N.settings(), {});
    function ed(k, title, ph) { return { label: title + ': ' + (s[k] || '—'), fn: function () { Z.prompt2(title, ph, s[k] || '', 'Kaydet', function (v) { if (v == null) return; var r = J(N.setSetting(k, v), {}); toast(r.ok ? 'Kaydedildi.' : r.error, 4500); }); } }; }
    Z.sheet('Cüzdan ayarları (Tor üzerinden)', [
      ed('xmrNode', 'Monero ana ağ düğümü (.onion)', 'abc…xyz.onion:18081'),
      ed('electrum', 'Bitcoin ana ağ Electrum', 'ssl://ad:port veya tcp://ad.onion:port'),
      ed('ethRpc', 'Ethereum ana ağ RPC (chainId 1)', 'https://… veya http://….onion'),
      ed('solRpc', 'Solana ana ağ RPC (mainnet-beta)', 'https://… veya http://….onion'),
      { label: '⟲ Monero\'yu baştan tara (şu an ' + (J(N.status(), {}).xmrHeight || '—') + ')', fn: function () { Z.prompt2('Monero tarama başlangıcı', 'Yükseklik (ör. 3500000) ya da tarih YYYY-AA-GG; boş = 3700000', '', 'Yeniden tara', function (v) { if (v == null) return; var r = J(N.xmrRescan ? N.xmrRescan(v) : '{"ok":false,"error":"Desteklenmiyor"}', {}); toast(r.ok ? 'Monero ' + r.xmrHeight + ' yüksekliğinden yeniden taranacak; Yenile\'ye basın.' : r.error, 5000); }); } },
      { label: '👆 Biyometriyle açmayı etkinleştir', fn: function () { pinSheet('Biyometri için PIN', 'Devam', function (p) { N.bio(3, p); }); } },
      { label: '🗑 Cüzdanı bu telefondan sil', cls: 'dangerBtn', fn: function () { Z.prompt2('Cüzdanı sil', 'Onay için SİL yazın', '', 'Sil', function (v) { var r = J(N.wipe(v || ''), {}); toast(r.ok ? 'Cüzdan silindi.' : r.error); render(); }, false, 'dangerBtn'); } }
    ]);
  }
  document.addEventListener('click', function (e) {
    var t = e.target.closest('[data-cz]'); if (!t) return; e.preventDefault();
    var a = t.dataset.cz, c = t.dataset.c, cid = +(t.dataset.cid || 0);
    if (a === 'refresh') { toast('Tor üzerinden yenileniyor…'); N.refresh(c); }
    else if (a === 'recv') recv(c); else if (a === 'send') send(c); else if (a === 'hist') hist(c);
    else if (a === 'settings') settings(); else if (a === 'lock') { N.lock(); render(); }
    else if (a === 'accept') { if (confirm('Kişinin YENİ adresi kabul edilsin mi? Önce kişiyle ayrı bir kanaldan doğrulayın.')) { var r = J(N.acceptChange(cid), {}); toast(r.ok ? 'Yeni adres kabul edildi.' : r.error); } }
    else if (a === 'payreq') { var u = J(N.status(), {}); if (!u.unlocked) { toast('Önce cüzdanı açın.'); open(); return; } Z.prompt2('Ödeme isteğini öde', 'Tutar (' + unitOf(c)[2] + ')', t.dataset.amt || '', 'Ücreti hesapla', function (v) { if (v) N.prepare(c, t.dataset.to, v); }); }
  });
  // sohbet kartı
  function card(m) {
    var w = m.wc || {}, h;
    if (!w.ok) return '<div class="czCard bad">⚠ Reddedilen cüzdan mesajı<div class="small">' + esc(w.error || '') + '</div></div>';
    if (w.t === 'addr') h = '<div class="b">💰 İmzalı alma adresleri</div><div class="small">' + (m.dir === 1 ? 'Bu kişiye özel adresleriniz gönderildi.' : 'Doğrulandı: ' + esc(w.coins || '')) + '</div>' + (w.changed ? '<div class="czWarn">⚠ ' + esc(w.changed) + ' adresi DEĞİŞTİ — onaylayana kadar eski adres kullanılır.</div><button data-cz="accept" data-cid="' + (Z.S.cur || 0) + '">Yeni adresi kabul et</button>' : '');
    else if (w.t === 'pay') h = '<div class="b">💰 Ödeme kanıtı · ' + esc(w.amount) + ' ' + esc(w.unit) + '</div><div class="mono small">' + esc(String(w.txid).slice(0, 18)) + '…</div><div class="small">' + (w.conf > 0 ? '✅ ' + w.conf + ' onay' : w.conf === 0 ? '⏳ onay bekliyor' : 'Onay sayısı: cüzdanda Yenile') + (w.txkey ? ' · Monero işlem anahtarı ekli' : '') + '</div>';
    else if (w.t === 'req') h = '<div class="b">💰 Ödeme isteği · ' + esc(w.amount) + ' ' + esc(w.unit) + '</div>' + (w.memo ? '<div class="small">' + esc(w.memo) + '</div>' : '') + (m.dir === 1 ? '' : '<button data-cz="payreq" data-c="' + esc(w.coin) + '" data-to="' + esc(w.to) + '" data-amt="' + esc(String(w.amount).replace(/\s.*$/, '')) + '">Öde</button>');
    else h = '💰';
    var cu = w.coin ? unitOf(w.coin) : null;
    return '<div class="czCard">' + h + '<div class="small muted">' + (cu ? esc(cu[4]) : 'Ana ağlar') + ' · gerçek para</div></div>';
  }
  function chatItems(cid) {
    return [
      { label: '💰 Gönder (doğrulanmış adrese)', fn: function () { var u = J(N.status(), {}); if (!u.unlocked) { toast('Önce cüzdanı açın.'); open(); return; } var p = J(N.peer(cid), {}); var a = p.addr || {}; var items = COINS.filter(function (c) { return a[c[0].toLowerCase()]; }).map(function (c) { return { label: c[1] + ' (' + c[2] + ') · ' + c[4], fn: function () { send(c[0], cid); } }; }); if (!items.length) return toast('Bu kişinin doğrulanmış adresi yok. Önce “Adreslerimi gönder / iste”.', 5000); Z.sheet('Hangi coin?', items); } },
      { label: '💰 Ödeme iste', fn: function () { var u = J(N.status(), {}); if (!u.unlocked) { toast('Önce cüzdanı açın.'); open(); return; } Z.sheet('Ödeme iste — coin', COINS.map(function (c) { return { label: c[1] + ' (' + c[2] + ') · ' + c[4], fn: function () { Z.prompt2('Ödeme iste', 'Tutar (' + c[2] + ')', '', 'Devam', function (a) { if (!a) return; Z.prompt2('Not (isteğe bağlı)', 'Örn. yakıt', '', 'İste', function (memo) { var r = J(N.requestPay(cid, c[0], a, memo || ''), {}); toast(r.ok ? 'İmzalı ödeme isteği gönderildi.' : r.error, 4500); Z.loadChat(true); }); }); } }; })); } },
      { label: '💰 Adreslerimi gönder (imzalı, bu kişiye özel)', fn: function () { var u = J(N.status(), {}); if (!u.unlocked) { toast('Önce cüzdanı açın.'); open(); return; } var r = J(N.sendAddrs(cid), {}); toast(r.ok ? 'İmzalı adresler gönderildi.' + (r.xmr ? '' : ' (Monero alt adresi üretilemedi)') : r.error, 4500); Z.loadChat(true); } }
    ];
  }
  window.__cz = function (type, d) {
    d = d || {};
    if (type === 'bal') { if (Z.S.view === 'vWallet') render(); toast('Bakiyeler güncellendi.'); }
    else if (type === 'err') toast(d.text, 5000);
    else if (type === 'prep') preview(d);
    else if (type === 'sent') { if (!d.ok) return toast('Gönderilemedi: ' + d.error, 6000); toast('Gönderildi. İşlem: ' + String(d.txid).slice(0, 12) + '…' + (d.cid ? ' İmzalı kanıt sohbete eklendi.' : ''), 6000); if (Z.S.view === 'vWallet') render(); else if (Z.S.view === 'vChat') Z.loadChat(false); }
    else if (type === 'bioUnlock') { if (!d.ok) toast(d.error); render(); }
    else if (type === 'bioSet') toast(d.ok ? 'Biyometri etkin.' : d.error);
  };
  window.Cz = { open: open, back: back, card: card, chatItems: chatItems, render: render };
})();
