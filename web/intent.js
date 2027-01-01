/* Turan Asistan – çevrimdışı komut anlama katmanı (v1.5.1).
 * Kural + bulanık eşleştirme + küçük Naive Bayes sınıflandırıcı. İnternet/model indirmesi gerektirmez.
 * Tarayıcıda window.TuranIntent, Node'da module.exports (birim testleri: tests/intent.test.js).
 * GİZLİLİK: "gizli hat" geçen her ifade localOnly olarak işaretlenir; bulut katmanına asla gönderilmez. */
(function (root, factory) {
  var api = factory();
  if (typeof module === 'object' && module.exports) module.exports = api; else root.TuranIntent = api;
})(typeof self !== 'undefined' ? self : this, function () {
  'use strict';
  var TR = 'tr-TR';
  function lower(s) { return String(s || '').toLocaleLowerCase(TR); }
  function fold(s) { return lower(s).replace(/ı/g, 'i').replace(/\u0307/g, '').replace(/ş/g, 's').replace(/ğ/g, 'g').replace(/ü/g, 'u').replace(/ö/g, 'o').replace(/ç/g, 'c').replace(/â/g, 'a').replace(/î/g, 'i').replace(/û/g, 'u'); }
  function cap(s) { s = String(s || '').trim(); return s ? s.charAt(0).toLocaleUpperCase(TR) + s.slice(1) : s; }
  function squash(s) { return String(s || '').replace(/\s+/g, ' ').trim(); }

  // Türkçe klavyesiz yazımlar / ses tanıma çıktıları
  var ASCII_FIX = [[/\bbolge/gi, 'bölge'], [/\bhassas bolge/gi, 'hassas bölge'], [/(^|\s)su\s+(?=(görev|gorev|iş|is|konu|not)\w*)/gi, '$1şu '], [/\bhatirlat/gi, 'hatırlat'], [/\barastir/gi, 'araştır'], [/\bhaftalik ozet/gi, 'haftalık özet'], [/\btamamlandi\b/gi, 'tamamlandı'],
    [/\btamamladik\b/gi, 'tamamladık'], [/\bgorev/gi, 'görev'], [/\bkapatildi\b/gi, 'kapatıldı'], [/\bbitirdik\b/gi, 'bitirdik'], [/\bhallettik\b/gi, 'hallettik'],
    [/\byarin/gi, 'yarın'], [/\bbugun/gi, 'bugün'], [/\baksam/gi, 'akşam'], [/\bogle(n|den)?/gi, 'öğle$1'], [/\bcarsamba/gi, 'çarşamba'],
    [/\bpersembe/gi, 'perşembe'], [/\bsali\b/gi, 'salı'], [/\bobur gun/gi, 'öbür gün'], [/\bgun\b/gi, 'gün'], [/\bicinde\b/gi, 'içinde'], [/\bnasil\b/gi, 'nasıl'],
    [/\bhalledildi\b/gi, 'halledildi'], [/\bgizli hatti\b/gi, 'gizli hattı'], [/\bsayimini\b/gi, 'sayımını'], [/\bayar(i|ı)\b/gi, 'ayarı'], [/\bdinlemeyi\b/gi, 'dinlemeyi']];

  // ---------- tarih / saat (Europe/Istanbul) ----------
  var NUMW = { bir: 1, iki: 2, 'üç': 3, 'dört': 4, 'beş': 5, 'altı': 6, yedi: 7, sekiz: 8, dokuz: 9, on: 10, 'onbeş': 15, 'on beş': 15, yirmi: 20, otuz: 30, 'kırk': 40, 'kırk beş': 45, elli: 50, 'yarım': 0.5 };
  var DAYS = { pazar: 0, pazartesi: 1, 'salı': 2, 'çarşamba': 3, 'perşembe': 4, cuma: 5, cumartesi: 6 };
  var MONTHS = { ocak: 1, 'şubat': 2, mart: 3, nisan: 4, 'mayıs': 5, haziran: 6, temmuz: 7, 'ağustos': 8, 'eylül': 9, ekim: 10, 'kasım': 11, 'aralık': 12 };
  var WD = { Sun: 0, Mon: 1, Tue: 2, Wed: 3, Thu: 4, Fri: 5, Sat: 6 };
  function istParts(date) {
    var f = new Intl.DateTimeFormat('en-US', { timeZone: 'Europe/Istanbul', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', weekday: 'short', hourCycle: 'h23' });
    var o = {}; f.formatToParts(date || new Date()).forEach(function (p) { o[p.type] = p.value; });
    return { y: +o.year, m: +o.month, d: +o.day, h: +o.hour % 24, min: +o.minute, wd: WD[o.weekday] };
  }
  function numOf(w) { return /^\d+$/.test(w) ? +w : NUMW[w]; }
  function strip(text, cut) {
    var t = ' ' + text + ' ';
    cut.forEach(function (c) { var i = lower(t).indexOf(c); if (i >= 0) t = t.slice(0, i) + ' ' + t.slice(i + c.length); });
    return t.replace(/(^|\s)(bana|lütfen)(?=\s|$)/gi, ' ').replace(/\s+/g, ' ').trim();
  }
  /** Metinden zaman çıkarır → { at: ms, rest, dateOnly } ya da null. v1.4 app.js parseWhen'in aynısı + "15 aralık" biçimi. */
  function parseWhen(text, nowMs) {
    var t = ' ' + lower(text) + ' ', now = nowMs || Date.now(), cut = [];
    function take(m) { if (m) cut.push(m[0]); return m; }
    var m = take(t.match(/\s(\d+|yarım|bir|iki|üç|dört|beş|altı|yedi|sekiz|dokuz|on beş|onbeş|on|yirmi|otuz|kırk beş|kırk|elli)\s*(dakika|dk|saat|gün)\s*(sonra|içinde)\s/));
    if (m) {
      var n = numOf(m[1]), unit = m[2] === 'saat' ? 3600000 : m[2] === 'gün' ? 86400000 : 60000;
      if (m[1] === 'yarım' && m[2] !== 'saat') n = 0.5;
      return { at: now + n * unit, rest: strip(text, cut), dateOnly: m[2] === 'gün' };
    }
    var p = istParts(new Date(now)), dayOff = null, h = null, mi = 0, abs = null;
    if (take(t.match(/\s(öbür gün|ertesi gün|yarından sonra)\s/))) dayOff = 2;
    else if (take(t.match(/\syarın(ki|a|dan)?\s/))) dayOff = 1;
    else if (take(t.match(/\sbugün(kü|e|den)?\s/))) dayOff = 0;
    else if ((m = take(t.match(/\shaftaya\s(?!pazartesi|salı|çarşamba|perşembe|cuma|cumartesi|pazar)/)))) dayOff = 7;
    else {
      var dm = take(t.match(/\s(haftaya\s)?(pazartesi|salı|çarşamba|perşembe|cumartesi|cuma|pazar)(\sgünü)?('?(ye|ya|e|a|de|da|te|ta|ne|na))?\s/));
      if (dm) { var wd = DAYS[dm[2]]; dayOff = (wd - p.wd + 7) % 7; if (dayOff === 0 || dm[1]) dayOff += 7; }
      else {
        var am = take(t.match(/\s(\d{1,2})\s(ocak|şubat|mart|nisan|mayıs|haziran|temmuz|ağustos|eylül|ekim|kasım|aralık)('?(ta|te|da|de|a|e|ya|ye|ına|ine|una|üne))?\s/));
        if (am) { var mo = MONTHS[am[2]], dd = +am[1], yy = p.y; if (mo < p.m || (mo === p.m && dd < p.d)) yy++; abs = { y: yy, m: mo, d: dd }; }
      }
    }
    var part = take(t.match(/\s(sabah|öğle(n|den sonra)?|akşam|gece)\s/));
    var tm = take(t.match(/\ssaat\s*(\d{1,2})(?:[:.\s](\d{2}))?('?(de|da|te|ta|e|a|ye|ya))?\s/)) ||
      take(t.match(/\s(\d{1,2})[:.](\d{2})('?(de|da|te|ta|e|a|ye|ya))?\s/)) ||
      take(t.match(/\s(\d{1,2})'?(de|da|te|ta)\s/));
    if (tm) { h = +tm[1]; mi = tm[2] && /^\d+$/.test(tm[2]) ? +tm[2] : 0; }
    else { // "dokuzda", "saat on birde", "üçte" (ses tanıma sayıları yazıyla verebilir)
      var hw = take(t.match(/\s(?:saat\s+)?(on iki|on bir|bir|iki|üç|dört|beş|altı|yedi|sekiz|dokuz|on)('?(de|da|te|ta|e|a|ye|ya))\s/));
      if (hw) { var HW = { 'on iki': 12, 'on bir': 11, bir: 1, iki: 2, 'üç': 3, 'dört': 4, 'beş': 5, 'altı': 6, yedi: 7, sekiz: 8, dokuz: 9, on: 10 }; h = HW[hw[1]]; mi = 0; }
    }
    if (part) {
      var pw = part[1];
      if (h === null) h = pw === 'sabah' ? 9 : /^öğle/.test(pw) ? (pw === 'öğleden sonra' ? 14 : 12) : pw === 'akşam' ? 18 : 21;
      else if ((pw === 'akşam' || pw === 'gece' || pw === 'öğleden sonra') && h < 12) h += 12;
    } else if (h !== null && h >= 1 && h <= 6 && dayOff === null && !abs) h += 12;
    if (h === null && dayOff === null && !abs) return null;
    var dateOnly = h === null;
    if (h === null) { h = 9; mi = 0; }
    if (h > 23 || mi > 59) return null;
    var at;
    if (abs) at = Date.UTC(abs.y, abs.m - 1, abs.d, h, mi) - 180 * 60000;
    else {
      at = Date.UTC(p.y, p.m - 1, p.d, h, mi) - 180 * 60000 + (dayOff || 0) * 86400000;
      if (dayOff === null && at <= now) at += 86400000;
    }
    return { at: at, rest: strip(text, cut), dateOnly: dateOnly };
  }
  function ymd(ms) { var p = istParts(new Date(ms)); return p.y + '-' + String(p.m).padStart(2, '0') + '-' + String(p.d).padStart(2, '0'); }

  // ---------- temizleme ----------
  function clean(raw) {
    var t = String(raw || '').trim();
    ASCII_FIX.forEach(function (f) { t = t.replace(f[0], f[1]); });
    t = t.replace(/^(hey|ey|hu+|alo)\s+/i, '');
    t = t.replace(/^(emir\s+eri\s+)?turan('?(cığım|ım))?\s*[,!:.]?\s*/i, '');      // uyandırma sözcüğü
    for (var i = 0; i < 3; i++) t = t.replace(/^(lütfen|hemen|komutanım|şimdi)\s*[,]?\s+/i, '');
    t = t.replace(/\s*[,]?\s*(lütfen|komutanım)\s*$/i, '');
    return squash(t.replace(/[.!]+$/, ''));
  }

  // ---------- küçük sınıflandırıcı (multinomial Naive Bayes, gömülü eğitim cümleleri) ----------
  var TRAIN = {
    task_add: ['görev kaydet', 'şu görevi kaydet', 'yeni görev ekle', 'görev ekle rapor', 'bir iş ekle', 'takibe al', 'listeye ekle', 'görevlere ekle', 'iş kaydet', 'yapılacaklara ekle', 'görev oluştur', 'kaydet şunu', 'ajandaya ekle', 'görev gir'],
    task_close: ['görevi kapat', 'tamamlandı', 'tamamladık kapat', 'bitti kapat', 'işi bitirdik', 'hallettik', 'yapıldı işaretle', 'tamam kapat', 'kapatıldı', 'bitirdim', 'tamamlandı olarak işaretle', 'tik at', 'görev bitti', 'iş halledildi'],
    note: ['not al', 'not et', 'not düş', 'şunu not al', 'nota ekle', 'not yaz', 'aklında tut', 'kenara yaz', 'not alın'],
    list: ['listele', 'görevleri oku', 'açık işleri say', 'neler var', 'işleri listele', 'ne kaldı', 'yapılacaklar neler', 'acil işler neler', 'bugün ne var', 'listeyi oku', 'tekmil ver', 'arz et', 'kalan işler'],
    remind: ['hatırlat', 'bana hatırlat', 'hatırlatıcı kur', 'hatırlatma ekle', 'alarm kur', 'unutmayayım', 'uyar beni', 'saatinde hatırlat'],
    setting: ['ayarı değiştir', 'sesli okumayı aç', 'sesli okumayı kapat', 'temayı koyu yap', 'karanlık mod', 'arz saatini değiştir', 'sürekli dinlemeyi aç', 'bulut modunu kapat', 'ayarlar', 'gece modu aç'],
    research: ['araştır', 'nedir', 'kimdir', 'hakkında bilgi ver', 'internette ara', 'ne demek', 'nasıl yapılır', 'bilgi bul'],
    help: ['yardım', 'neler yapabilirsin', 'komutlar neler', 'nasıl kullanılır']
  };
  var STOP = { 've': 1, 'ile': 1, 'bir': 1, 'bu': 1, 'şu': 1, 'su': 1, 'de': 1, 'da': 1, 'mi': 1, 'mı': 1, 'için': 1, 'icin': 1, 'olarak': 1, 'diye': 1, 'ki': 1, 'ne': 0 };
  function stem(w) { return fold(w).replace(/[^a-z0-9]/g, '').slice(0, 5); }
  function toks(s) { return fold(s).split(/[^a-z0-9]+/).filter(function (w) { return w && !STOP[w]; }).map(stem).filter(function (w) { return w.length >= 2; }); }
  var NB = (function train() {
    var m = { cls: {}, vocab: {}, n: 0 };
    Object.keys(TRAIN).forEach(function (c) {
      var d = { docs: TRAIN[c].length, words: {}, total: 0 };
      TRAIN[c].forEach(function (s) { toks(s).forEach(function (w) { d.words[w] = (d.words[w] || 0) + 1; d.total++; m.vocab[w] = 1; }); });
      m.cls[c] = d; m.n += d.docs;
    });
    m.V = Object.keys(m.vocab).length; return m;
  })();
  /** → [{intent, p}] olasılığa göre sıralı; bilinen sözcük yoksa boş. */
  function classify(text) {
    var ws = toks(text).filter(function (w) { return NB.vocab[w]; });
    if (!ws.length) return [];
    var scores = Object.keys(NB.cls).map(function (c) {
      var d = NB.cls[c], s = Math.log(d.docs / NB.n);
      ws.forEach(function (w) { s += Math.log(((d.words[w] || 0) + 1) / (d.total + NB.V)); });
      return { intent: c, s: s };
    });
    var mx = Math.max.apply(null, scores.map(function (x) { return x.s; })), z = 0;
    scores.forEach(function (x) { x.p = Math.exp(x.s - mx); z += x.p; });
    scores.forEach(function (x) { x.p = x.p / z; delete x.s; });
    return scores.sort(function (a, b) { return b.p - a.p; });
  }

  // ---------- bulanık görev eşleştirme ----------
  var FILL = /^(gorev|gorevi|gorevini|is|isi|isini|konu|konuyu|konusunu|olan|tane|tum|hepsi|bunu|onu|sunu|kapat|tamam|tamamla|tamamladik|tamamlandi|bitti|bitirdik|hallettik)$/;
  function lev(a, b) {
    if (a === b) return 0; var m = a.length, n = b.length; if (!m) return n; if (!n) return m;
    var prev = [], cur = []; for (var j = 0; j <= n; j++) prev[j] = j;
    for (var i = 1; i <= m; i++) { cur = [i]; for (var k = 1; k <= n; k++) cur[k] = Math.min(prev[k] + 1, cur[k - 1] + 1, prev[k - 1] + (a[i - 1] === b[k - 1] ? 0 : 1)); prev = cur; }
    return prev[n];
  }
  function wsim(q, w) {
    if (q === w) return 1;
    var a = q.slice(0, 5), b = w.slice(0, 5);
    if (a.length >= 3 && b.length >= 3 && (w.indexOf(a) === 0 || q.indexOf(b) === 0)) return 0.92;   // Türkçe ek farkı (sayımını ~ sayım)
    var L = Math.max(q.length, w.length); var s = 1 - lev(q, w) / L;
    return s >= 0.6 ? s * 0.9 : 0;
  }
  function words(s) { return fold(s).split(/[^a-z0-9]+/).filter(function (w) { return w.length >= 2 && !STOP[w] && !FILL.test(w); }); }
  /** q ile açık görevleri karşılaştırır → [{item, score}] (0–1, azalan). */
  function matchTasks(q, items) {
    var qs = words(q); if (!qs.length) return [];
    return (items || []).filter(function (it) { return it && it.status !== 'done'; }).map(function (it) {
      var ws = words(it.text); if (!ws.length) return { item: it, score: 0 };
      var sum = 0, cov = {};
      qs.forEach(function (qw) { var best = 0, bi = -1; ws.forEach(function (w, i) { var s = wsim(qw, w); if (s > best) { best = s; bi = i; } }); sum += best; if (bi >= 0 && best > 0) cov[bi] = 1; });
      var score = 0.75 * (sum / qs.length) + 0.25 * (Object.keys(cov).length / ws.length);
      return { item: it, score: Math.round(score * 1000) / 1000 };
    }).filter(function (x) { return x.score > 0.2; }).sort(function (a, b) { return b.score - a.score; });
  }
  /** Eşleşme kararı: {item} kesin, {options} onay gerekli, ya da {none}. */
  function decideMatch(ranked) {
    if (!ranked.length || ranked[0].score < 0.4) return { none: true };
    var top = ranked[0], second = ranked[1];
    if (top.score >= 0.6 && (!second || top.score - second.score >= 0.15)) return { item: top.item, score: top.score };
    return { options: ranked.slice(0, 3).map(function (x) { return x.item; }), score: top.score };
  }
  /** Onay cevabı: evet/hayır/sıra ("birinci", "2", "ikincisi") ya da metinle seçim. */
  var ORD = { 'bir': 0, 'birinci': 0, 'birincisi': 0, 'ilk': 0, 'ilki': 0, 'iki': 1, 'ikinci': 1, 'ikincisi': 1, 'üç': 2, 'üçüncü': 2, 'üçüncüsü': 2, 'son': -1, 'sonuncu': -1, 'sonuncusu': -1 };
  function parseAnswer(raw, nOptions) {
    var l = lower(clean(raw)).replace(/[.!?]/g, '').trim();
    if (/^(evet|evet evet|onaylıyorum|onayla|tamam|doğru|aynen|olur|kapat|evet kapat)$/.test(l)) return { yes: true };
    if (/^(hayır|yok|vazgeç|iptal|boş ver|bırak|hiçbiri|değil)$/.test(l)) return { no: true };
    var d = l.match(/^(\d)\.?$/); if (d) { var k = +d[1] - 1; return k >= 0 && k < (nOptions || 9) ? { index: k } : {}; }
    var w = l.split(/\s+/)[0]; if (ORD.hasOwnProperty(w)) { var x = ORD[w]; if (x < 0) x = (nOptions || 1) - 1; return x < (nOptions || 9) ? { index: x } : {}; }
    return { text: l };
  }


  // ---------- v1.5.3 konuşma hızı (çevrimdışı; buluta gitmez) ----------
  var Speech = {
    MIN: 0.5, MAX: 2, DEFAULT: 1, STEP: 0.15,
    PRESET: { yavas: 0.75, normal: 1, hizli: 1.4 },
    clamp: function (r) {
      r = Math.round(Number(r) * 20) / 20;
      if (!(r >= this.MIN)) r = this.MIN;
      if (r > this.MAX) r = this.MAX;
      return r;
    },
    label: function (r) {
      r = this.clamp(r);
      if (Math.abs(r - this.PRESET.yavas) < 0.03) return 'Yavaş';
      if (Math.abs(r - this.PRESET.normal) < 0.03) return 'Normal';
      if (Math.abs(r - this.PRESET.hizli) < 0.03) return 'Hızlı';
      return r.toFixed(2).replace('.', ',') + '×';
    },
    parseNumber: function (s) {
      if (s == null) return null;
      var t = String(s).trim().toLocaleLowerCase('tr-TR').replace(/\s+/g, ' ');
      if (/^(bir\s*buçuk|birbuçuk)$/.test(t)) return 1.5;
      if (/^yarım$/.test(t)) return 0.5;
      if (/^iki$/.test(t)) return 2;
      var pct = /^(?:yüzde\s*)?(\d{2,3})\s*%?$/.exec(t) || /^%\s*(\d{2,3})$/.exec(t);
      if (pct) { var p = +pct[1]; if (p >= 50 && p <= 200) return this.clamp(p / 100); }
      var m = t.match(/^(\d+)([.,](\d+))?\s*(kat|x|×)?$/);
      if (!m) return null;
      var n = parseFloat(m[1] + '.' + (m[3] || '0'));
      if (n > this.MAX && n <= 200 && !m[4]) n = n / 100; // "80" → 0,80×
      if (n < this.MIN || n > this.MAX) return null;
      return this.clamp(n);
    },
    /** Kalıcı ayar + isteğe bağlı oturum sapması → yeni değerler. */
    apply: function (permanent, sessionRate, slots) {
      slots = slots || {};
      var base = sessionRate != null && sessionRate !== '' ? sessionRate : (permanent != null && permanent !== '' ? permanent : this.DEFAULT);
      var next = base;
      if (slots.adj === 'slower') next = Number(base) - this.STEP;
      else if (slots.adj === 'faster') next = Number(base) + this.STEP;
      else if (typeof slots.value === 'number' && isFinite(slots.value)) next = slots.value;
      next = this.clamp(next);
      if (slots.session) {
        var perm = permanent != null && permanent !== '' ? this.clamp(permanent) : this.DEFAULT;
        return { permanent: perm, session: next, rate: next };
      }
      return { permanent: next, session: null, rate: next };
    }
  };
  function sessionFlag(l) {
    return /şimdilik|gecici|geçici|bu oturum|bu seans|yalnız(?:ca)? (?:bu )?(?:oturum|seans)|sadece (?:bu )?(?:oturum|seans|şimdi)/.test(l);
  }
  function parseSpeechRate(l) {
    if (!/(konu[sş]ma h[iı]z|daha yava[sş]|daha h[iı]zl[iı]|yava[sş](?:ça)? konu[sş]|h[iı]zl[iı](?:ca)? konu[sş]|normal h[iı]z|normal(?:de)? konu[sş]|yava[sş]la(?:t)?|h[iı]zlan)/.test(l)) return null;
    var out = { key: 'speechRate', session: sessionFlag(l) };
    if (/(daha|biraz)\s+yava[sş]|yava[sş]lat|biraz yavaşla/.test(l)) { out.adj = 'slower'; return out; }
    if (/(daha|biraz)\s+h[iı]zl[iı]|h[iı]zlan|biraz hızlan/.test(l)) { out.adj = 'faster'; return out; }
    if (/normal h[iı]z|normal(?:de)? konu[sş]|h[iı]z[iı]n[iı] normale|normale al|normal yap/.test(l)) { out.value = Speech.PRESET.normal; return out; }
    if (/yava[sş]/.test(l)) { out.value = Speech.PRESET.yavas; return out; }
    if (/h[iı]zl[iı]/.test(l)) { out.value = Speech.PRESET.hizli; return out; }
    var m = l.match(/h[iı]z[iı]n[iı]\s+(?:yüzde\s*)?(%?\s*[\d.,]+|bir\s*buçuk|yarım|iki)\s*(?:kat|x|×|%|yap|ayarla|olarak)?/);
    if (!m) m = l.match(/(?:yüzde\s*)?(%?\s*[\d.,]+|bir\s*buçuk|yarım|iki)\s*(?:kat|x|×)?/);
    if (m) { var n = Speech.parseNumber(m[1]); if (n != null) { out.value = n; return out; } }
    return null;
  }

  // ---------- ayarlar ----------
  function onOff(l) { return /(kapat|kapa|devre dışı|durdur|iptal|sustur|kes)\b/.test(l) ? false : /(aç|etkinleştir|başlat|çalıştır|aktif)/.test(l) ? true : null; }
  function parseSetting(l) {
    var v;
    var themeInstead = l.match(/(?:karanlık|koyu|gece|açık|aydınlık|gündüz|beyaz|otomatik|siyah)\s+(?:tema\S*|mod\S*)\s+yerine\s+(.+)$/);
    if (themeInstead) {
      var replacement = parseSetting(themeInstead[1]);
      if (replacement && replacement.key === 'theme') return replacement;
    }
    var fromTheme = /(?:karanlık|koyu|gece|açık|aydınlık|gündüz|otomatik)\s+(?:tema|mod)(?:dan|den|tan|ten)/g;
    if (fromTheme.test(l)) {
      var remainingTheme = l.replace(fromTheme, ' ').trim();
      if (/tema|mod/.test(remainingTheme)) {
        var nextTheme = parseSetting(remainingTheme);
        if (nextTheme && nextTheme.key === 'theme') return nextTheme;
      }
    }
    var sr = parseSpeechRate(l); if (sr) return sr;
    if (/hassas b[öo]lge/.test(l) && (v = onOff(l)) !== null) return { key: 'secureZone', value: v };
    if (/sesli okuma|otomatik okuma|sesli oku|sesli yanıt|sesli cevap/.test(l) && (v = onOff(l)) !== null) return { key: 'autoSpeak', value: v };
    if (/sürekli dinleme|eller serbest|devamlı dinle|sürekli dinle/.test(l) && (v = onOff(l)) !== null) return { key: 'contListen', value: v };
    if (/(uyanma s[öo]zc[üu][ğg][üu]|s[üu]rekli (?:turan )?dinle|hey turan[' ]?i? ?(?:dinle|a[cç])|ekran a[cç][iı]kken dinle)/.test(l) && (v = onOff(l)) !== null) return { key: 'wakeWord', value: v, localOnly: true };
    if (/bulut|çevrimiçi yapay zek|yapay zek[aâ] modu/.test(l) && (v = onOff(l)) !== null) return { key: 'cloud', value: v };
    if (/karanlık|koyu|gece modu|siyah tema/.test(l) && /(tema|mod|yap|aç|geç|görünüm)/.test(l)) return { key: 'theme', value: /kapat/.test(l) ? 'light' : 'dark' };
    if (/(açık|aydınlık|beyaz) (tema|mod)/.test(l)) return { key: 'theme', value: 'light' };
    if (/(otomatik|telefona göre) (tema|görünüm)|temayı otomatik/.test(l)) return { key: 'theme', value: 'auto' };
    var m = l.match(/(arz|not alma|not)\s+saati?n?i?\s*(?:(hafta içi|cumartesi|pazar)\s+)?(?:saat\s*)?(\d{1,2})(?:[:.\s](\d{2}))?/);
    if (m) {
      var hh = +m[3], mm = m[4] ? +m[4] : 0; if (hh > 23 || mm > 59) return null;
      var day = m[2] === 'cumartesi' ? 'sa' : m[2] === 'pazar' ? 'su' : 'wd';
      return { key: 'schedule', day: day, slot: m[1] === 'arz' ? 'arz' : 'not', value: String(hh).padStart(2, '0') + ':' + String(mm).padStart(2, '0') };
    }
    return null;
  }

  // ---------- ana çözümleyici ----------
  var CLOSE_VERBS = '(?:kapat(?:ıldı|tık|tım|abilirsin|ın)?|tamamla(?:ndı|dık|dım|yın)?|bitir(?:dik|dim|ildi)?|bitti|hallet(?:tik|tim|ildi)?|halledildi|yapıldı|yaptık|yaptım|tik at|işaretle|sonuçlandı|tamam)';
  var reCloseTail = new RegExp('^(.+?)\\s+(?:' + CLOSE_VERBS + ')(?:\\s+(?:' + CLOSE_VERBS + '|olarak|işaretle|kapat))*$', 'i');
  var reCloseHead = new RegExp('^(?:' + CLOSE_VERBS + ')\\s*[:,]?\\s+(.+)$', 'i');
  function stripTaskWords(s) {
    return squash(String(s).replace(/(^|\s)(şu|bu|o)\s+(?=\S)/gi, ' ').replace(/(^|\s)(görev(?:i|ini|in)?|iş(?:i|ini)?|konu(?:yu|sunu)?)(?=\s|$)/gi, ' ').replace(/\s(olarak|diye)$/i, ''));
  }

  /**
   * raw → { intent, slots, confidence, localOnly, text }
   * intent: gizli_open | cuzdan_open | geri_cek | karartma | hat_ac | task_add | task_close | note | list | remind | remind_notime | setting | research | weekly | help | ask_task | report | matrix | unknown | none
   * v1.5.2 matrix ve v1.5.3 konuşma hızı ve uyanma sözcüğü yalnız cihazda (localOnly; buluta gönderilmez)
   */
  function parse(raw, opts) {
    opts = opts || {};
    var t = clean(raw), l = lower(t), m;
    var R = function (intent, slots, conf) { return { intent: intent, slots: slots || {}, confidence: conf == null ? 0.95 : conf, localOnly: intent === 'gizli_open' || intent === 'cuzdan_open' || intent === 'geri_cek' || intent === 'karartma' || intent === 'hat_ac' || intent === 'matrix' || (intent === 'setting' && slots && (slots.key === 'speechRate' || slots.key === 'wakeWord')), text: t }; };
    if (!t) return R('none', null, 1);
    // v1.5.9 Karartma (EMCON): "karartma kırmızı", "karartmayı siyaha al", "karartma durumu", "hat aç". Yalnızca cihazda; içerik yok.
    var KEND = '(?=$|[^a-zçğıöşü0-9])';
    if (/karartma/.test(l)) {
      var lm = new RegExp('(?:^|[^a-zçğıöşü])(normal|sar[ıi]|k[ıi]rm[ıi]z[ıi]|siyah|ye[sş]il)(?:ya|ye|a|e)?' + KEND).exec(l) || new RegExp('karartma[a-zçğıöşü]*\\s*(?:seviye[a-zçğıöşü]*\\s*)?([0-3])' + KEND).exec(l);
      if (lm) { var w = lm[1]; var lvl = /^[0-3]$/.test(w) ? +w : /^normal|^ye[sş]il/.test(w) ? 0 : /^sar/.test(w) ? 1 : /^k[ıi]rm/.test(w) ? 2 : 3; return R('karartma', { level: lvl }, 1); }
      return R('karartma', { level: -1 }, 1);
    }
    // v1.6.0 "geri çek": son kuyruktaki Gizli Hat mesajını geri çeker (içerik okunmaz)
    if (new RegExp('^(?:turan\\s*,?\\s*)?(?:son\\s+)?(?:mesaj[ıi]?\\s+)?geri\\s*çek(?:\\s+son\\s+mesaj[ıi]?)?' + KEND).test(l)) return R('geri_cek', null, 1);
    if (!/gizli/.test(l) && new RegExp('(?:^|[^a-zçğıöşü])hat(?:t?[ıi])?\\s+aç' + KEND).test(l)) return R('hat_ac', null, 1);
    // v1.7.0 gizli cüzdan (v1.8.1 ANA AĞLAR, gerçek para): yalnız yerel; bakiye asla sesle okunmaz, yalnız kilitli ekran açılır
    if (/c[üu]zdan|bakiye/.test(l)) return R('cuzdan_open', null, 1);
    // Gizli Hat: hiçbir zaman bulut/çözümleme yok; yalnızca ekranı aç (mesaj içeriği sesle alınmaz)
    if (/gizli\s*hat/.test(l) || /\bonion\b|\.onion|0x[0-9a-f]{20,}/.test(l)) return R('gizli_open', null, 1);
    if (/^(yardım|neler yapabilirsin|ne yapabilirsin|komutlar(ı söyle)?|komut listesi)\b/.test(l)) return R('help');
    var dictated = t.match(/^(?:şunu\s+)?(?:not al|not et|not düş|nota (?:al|ekle)|not yaz)\s*[:,]?\s+(.+)$/i)
      || t.match(/^(.+?)\s+diye\s+not\s+(?:al|et|düş)$/i);
    if (dictated) {
      var dictatedText = dictated[1].replace(/(^|\s)acil(\s+olarak)?(?=\s|$)/i, ' ').trim();
      if (dictatedText) return R('note', { text: cap(dictatedText), acil: /(^|\s)acil(en)?(\s|$)/.test(l) });
    }
    var st = parseSetting(l);
    // Açık görev kaydı, içeriğindeki ayar sözcüklerini çalıştırmamalı.
    var dictatedTask = /^(?:(?:şu|bu|yeni|bir)\s+)?(?:görev(?:i|ini)?|iş(?:i|ini)?|konu(?:yu)?)\s+(?:kaydet|ekle|oluştur|gir)\s*[:,]?\s+.+$/i.test(t)
      || /^(?:kaydet|listeye ekle|görevlere ekle|yapılacaklara ekle|yeni görev)\s*[:,]?\s+.+$/i.test(t)
      || /^.+?\s+(?:(?:diye\s+)?(?:görev(?:ini|i)?|iş(?:ini|i)?)\s+(?:kaydet|ekle|oluştur)|diye\s+(?:kaydet|ekle)|listeye ekle|görevlere ekle)$/i.test(t);
    if (st && dictatedTask) st = null;
    if (st) {
      var sf = fold(l);
      var settingNeg = /\b(?:ac|kapat|gec|yap|degistir|kullan|baslat|durdur|etkinlestir|cevir|artir|azalt)(?:ma|me|mayin|meyin|mayalim|meyelim)\b|\b(?:istemiyorum|istemem|tercih etmiyorum)\b/.test(sf);
      var settingQ = /\b(?:nedir|ne demek|ne demektir|ne ise yarar|neden|niye|nicin|nasil|hangi|anlat\w*|acikla\w*)\b/.test(sf)
        || /\b(?:acik|kapali|aktif|etkin|devrede)\s+(?:mi|mu)\b/.test(sf);
      if (settingNeg) {
        var keep = R('setting_keep', { key: st.key }, 0.95);
        keep.localOnly = true;
        return keep;
      }
      if (settingQ) {
        var question = R('research', { q: t.replace(/\?$/, '') });
        question.localOnly = st.key === 'speechRate' || st.key === 'wakeWord';
        return question;
      }
      return R('setting', st);
    }
    // v1.5.1 tekmil raporu (PDF)
    if (/(tekmil|durum|görev) raporu|raporu? (çıkar|hazırla|paylaş|oluştur)|pdf (rapor|tekmil)|tekmil (pdf|çıkar)/.test(l) && !/(kaydet|ekle|hatırlat)$/.test(l))
      return R('report', { range: /hafta/.test(l) ? 'week' : 'today' });
    if (/haftalık özet|haftayı özetle|haftanın özeti/.test(l)) return R('weekly');
    // v1.5.2 Acil/Önemli (Eisenhower) matrisi görünümü
    var fm = fold(l);
    if (/matris|eisenhower|aysenhover|acil\s*(ve\s*|\/\s*)?onemli\s*(tablo|gorunum|ekran|liste)/.test(fm) && !/(kaydet|ekle|hatirlat)$/.test(fm) && !/\b(nedir|ne demek|nasil|anlat\w*|acikla\w*|tanim\w*|carpim\w*|mantig\w*|ornek\w*)\b/.test(fm))
      return R('matrix', { show: !/(kapat|gizle|kaldir)/.test(fm) });
    if (/^(listeye don|liste gorunumu(ne)?( don| gec)?|listeye gec)\b/.test(fm)) return R('matrix', { show: false });
    // listele / oku
    if (/^(arz et|arz ver|arz|tekmil ver|tekmil|listeyi oku|neler var|ne var|ne kaldı|işleri oku|görevleri oku)\b/.test(l) ||
      /(görev|iş|konu)(ler)?(im)?(i|leri)?\s+(listele|oku|say|göster|neler)|^(listele|oku|say)\b|(listele|oku)$|(neler|ne) (var|kaldı)\??$/.test(l)) {
      var which = /acil/.test(l) ? 'urgent' : /bugün/.test(l) ? 'today' : /yarın/.test(l) ? 'tomorrow' : /(kapanan|tamamlanan|biten|kapatılan)/.test(l) ? 'closed' : 'open';
      if (!/(hatırlat|kaydet|ekle)/.test(l)) return R('list', { which: which });
    }
    // araştırma
    if ((m = t.match(/^(?:araştır|internette ara(?:ştır)?|webde ara|web'de ara|google'?la)\s*[:,]?\s+(.+)$/i))) return R('research', { q: m[1] });
    if ((m = t.match(/^(.+?)\s+(?:araştır|hakkında araştırma yap|hakkında bilgi ver)$/i))) return R('research', { q: m[1] });
    if (/\s(nedir|kimdir|ne demek|ne demektir|nerededir|nerede|nasıl yapılır|nasıl alınır|ne zaman)\??$/i.test(l) || /\?$/.test(l)) return R('research', { q: t.replace(/\?$/, '') });
    // hatırlatıcı
    var acil = /(^|\s)acil(en)?(\s|$)/.test(l);
    // v1.5.2: "önemli olarak …" / baştaki "(acil ve) önemli …" → Önemli işareti (metin ortasındaki "önemli" sözcüğü metinde kalır)
    var reImp = /^(?:acil\s+ve\s+)?önemli\s+(?:olarak\s+)?|(^|\s)önemli\s+olarak(?=\s|$)/i;
    var imp = reImp.test(t);
    if (imp) { if (/^acil\s+ve\s+/i.test(t)) acil = true; t = t.replace(reImp, ' ').trim(); l = lower(t); }
    if (/hatırlat|hatırlatıcı|alarm kur|uyar beni|unutmayayım/.test(l)) {
      var body = t.replace(/\s*(bana\s+)?(?:hatırlatıcı(?:\s+(?:kur|ekle))?|hatırlat(?:ır mısın|ır mısınız|ma kur|ma ekle|ma)?|hatırlatın|alarm kur|uyar beni|unutmayayım)\s*/i, ' ').replace(/(^|\s)acil(\s+olarak)?(?=\s|$)/i, ' ').trim();
      var w = parseWhen(body, opts.now);
      if (!w) return R('remind_notime', { text: cap(stripTaskWords(body)), acil: acil });
      var txt = w.rest.replace(/^(?:için|de|da)\s+/i, '').replace(/\s+(?:için)$/i, '').trim();
      return R('remind', { text: cap(stripTaskWords(txt)) || 'Hatırlatma', at: w.at, acil: acil });
    }
    // görev kapatma (v1.9.3: soru cümleleri — Vosk '?' üretmese bile — task_close olarak yutulmaz)
    var tc = t.replace(/^(?:şu|bu)\s+(?:işi|görevi|konuyu)\s+/i, '');
    var isCloseQ = /\?$/.test(t) || /\b(ne zaman|kac|kacta|kaca|kaci|kacinci|nasil|kim|kimdir|nerede|neden|nicin|niye|hangi)\b/.test(fm) || /\s(mi|mu)$/.test(fm);
    if (!isCloseQ && ((m = tc.match(reCloseHead)) || (m = tc.match(reCloseTail)))) {
      var q = stripTaskWords(m[1]).replace(/\s+(ı|i|u|ü|yı|yi|nı|ni)$/i, '');
      if (q && !/^(görev|iş|bunu|onu)$/i.test(q)) return R('task_close', { q: q });
      return R('task_close', { q: '' }, 0.6);
    }
    // not al
    if ((m = t.match(/^(?:şunu\s+)?(?:not al|not et|not düş|nota (?:al|ekle)|not yaz|not)\s*[:,]?\s*(.*)$/i)) || (m = t.match(/^(.+?)\s+(?:diye\s+)?not\s+(?:al|et|düş)$/i))) {
      var nt = m[1].replace(/(^|\s)acil(\s+olarak)?(?=\s|$)/i, ' ').trim();
      return nt ? R('note', { text: cap(nt), acil: acil }) : R('ask_task', { kind: 'note' }, 0.9);
    }
    // görev kaydet / ekle
    var addHead = /^(?:(?:şu|bu|yeni|bir)\s+)?(?:görev(?:i|ini)?|iş(?:i|ini)?|konu(?:yu)?)\s+(?:kaydet|ekle|oluştur|gir|yaz|aç)\s*[:,]?\s*(.*)$/i;
    var addHead2 = /^(?:kaydet|ekle|takibe al|listeye ekle|görevlere ekle|yapılacaklara ekle|yeni görev|görev)\s*[:,]?\s*(.*)$/i;
    var addTail = /^(.+?)\s+(?:diye\s+)?(?:(?:görev(?:ini|i)?|iş(?:ini|i)?|konu(?:sunu|yu)?)\s+)?(?:kaydet|ekle|oluştur|takibe al|listeye ekle|görevlere ekle)$/i;
    // sondaki "detay: …" kısmını ayır ("… görevi ekle, detay: B blok")
    var tA = t, dTail = '', dm2 = t.match(/^(.*?)\s*[,;]?\s+(?:detay|ayrıntı|açıklama)\s*[:\-]\s*(.+)$/i);
    if (dm2) { tA = dm2[1]; dTail = dm2[2]; }
    if ((m = tA.match(addHead)) || (m = tA.match(addHead2)) || (m = tA.match(addTail))) {
      var body2 = squash(m[1]).replace(/(^|\s)acil(\s+olarak)?(?=\s|$)/i, ' ').trim();
      if (!body2) return R('ask_task', { kind: 'task' }, 0.9);
      var ts = taskSlots(body2, acil, opts); if (dTail && !ts.detail) ts.detail = cap(dTail); if (imp) ts.imp = true;
      return R('task_add', ts);
    }
    // sınıflandırıcıya danış (kural tutmadıysa)
    var cls = classify(t);
    if (cls.length && cls[0].p >= 0.55) {
      var ci = cls[0].intent;
      if (ci === 'list') return R('list', { which: 'open' }, cls[0].p);
      if (ci === 'help') return R('help', null, cls[0].p);
      if (ci === 'task_close') return R('task_close', { q: stripTaskWords(t) }, cls[0].p * 0.8);
    }
    // varsayılan (v1.4 davranışı): konuyu not olarak al; bulut açıksa uygulama önce buluta sorabilir (düşük güven)
    var body3 = t.replace(/(^|\s)acil(\s+olarak)?(?=\s|$)/i, ' ').trim();
    return { intent: 'unknown', slots: { text: cap(body3), acil: acil, guess: cls[0] ? cls[0].intent : null }, confidence: 0.3, localOnly: false, text: t };
  }
  /** "yarın rapor hazırla, detay: 3 sayfa" → {text, due, detail, acil} */
  // v1.5.1 tekrarlayan görev: "her gün / her hafta / her pazartesi / her ay / her ayın 15'i / günlük olarak …"
  var DAYW = 'pazartesi|salı|çarşamba|perşembe|cuma|cumartesi|pazar';
  function recOf(body) {
    var m, rec = '', when = '';
    if ((m = body.match(new RegExp('(^|\\s)her\\s+(' + DAYW + ')(\\s+günü)?(?=\\s|$)', 'i')))) { rec = 'weekly'; when = m[2]; }
    else if ((m = body.match(/(^|\s)her\s+ayın\s+(\d{1,2})['’]?(sinde|sında|ünde|unde|inde|ında|si|sı|ü|u|i|ı|de|da|te|ta)?(?=\s|$)/i))) { rec = 'monthly'; when = m[2]; }
    else if ((m = body.match(/(^|\s)(her\s+gün|her\s+sabah|her\s+akşam|günlük\s+olarak|her\s+gün\s+tekrarla)(?=\s|$)/i))) rec = 'daily';
    else if ((m = body.match(/(^|\s)(her\s+hafta|haftalık\s+olarak|haftada\s+bir)(?=\s|$)/i))) rec = 'weekly';
    else if ((m = body.match(/(^|\s)(her\s+ay|aylık\s+olarak|ayda\s+bir)(?=\s|$)/i))) rec = 'monthly';
    if (!rec) return null;
    return { rec: rec, when: when, rest: squash(body.replace(m[0], ' ')) };
  }
  function nextDom(day, nowMs) {
    var p = istParts(new Date(nowMs || Date.now())), y = p.y, mo = p.m;
    if (day < p.d) { mo++; if (mo > 12) { mo = 1; y++; } }
    var dim = new Date(Date.UTC(y, mo, 0)).getUTCDate();
    return y + '-' + String(mo).padStart(2, '0') + '-' + String(Math.min(day, dim)).padStart(2, '0');
  }
  function taskSlots(body, acil, opts) {
    var rc = recOf(body), recDue = '';
    if (rc) {
      body = rc.rest;
      if (rc.rec === 'weekly' && rc.when) { var ww = parseWhen(rc.when, (opts || {}).now); if (ww) recDue = ymd(ww.at); }
      if (rc.rec === 'monthly' && rc.when) recDue = nextDom(+rc.when, (opts || {}).now);
    }
    var detail = '', m = body.match(/^(.*?)\s*[,;]?\s+(?:detay|ayrıntı|açıklama|not)\s*[:\-]?\s+(.+)$/i);
    if (m) { body = m[1]; detail = m[2]; }
    var w = parseWhen(body, (opts || {}).now), due = '';
    if (w) { due = ymd(w.at); body = w.rest.replace(/^(?:için|de|da)\s+/i, '').trim(); }
    body = body.replace(/\s+(?:son tarihli|son tarih|tarihli|teslimli)$/i, '').replace(/^(?:son tarihli|son tarih(?:i)?|tarihli|teslimli|tarih)\s+/i, '').trim();
    var out = { text: cap(stripTaskWords(body)) || cap(body), due: due || recDue, detail: cap(detail), acil: !!acil };
    if (rc) { out.rec = rc.rec; if (!out.due) out.due = ymd((opts || {}).now || Date.now()); }
    return out;
  }

  // ---------- askerî üslupta yanıtlar ----------
  var SAY = {
    added: function (x) { return 'Kaydediyorum komutanım. “' + x.text + '” görevi kaydedildi' + (x.due ? ', son tarih ' + x.dueText : '') + '. Arz ederim.'; },
    noted: function (x) { return 'Not alıyorum komutanım. Kaydedildi: ' + x.text + '. Arz ederim.'; },
    unclear: 'Anlaşılmadı komutanım, tekrar eder misiniz?',
    cancelled: 'İptal edildi komutanım.',
    closed: function (x) { return 'Emredersiniz komutanım. “' + x.text + '” tamamlandı olarak kapatıldı. Arz ederim.'; },
    ask: function (opts) { return 'Komutanım, birden fazla görev eşleşti: ' + opts.map(function (o, i) { return (i + 1) + ') ' + String(o.text).replace(/[.\s]+$/, ''); }).join('; ') + '. Hangisini kapatayım? Arz ederim.'; },
    confirm: function (x) { return 'Komutanım, “' + x.text + '” görevini kapatayım mı? Arz ederim.'; },
    notFound: function (q) { return 'Komutanım, “' + q + '” ile eşleşen açık görev bulamadım. Arz ederim.'; },
    askTask: function (kind) { return kind === 'note' ? 'Emredin komutanım, notu söyleyin.' : 'Emredin komutanım, görevi söyleyin.'; },
    setting: function (txt) { return 'Emredersiniz komutanım. ' + txt + '. Arz ederim.'; },
    karartma: function (lv, ok) {
      var T = ['NORMAL: okundu bilgisi ayara göre, yoklamalar sürüyor', 'SARI: okundu bilgisi ve çevrimiçi yayını kapalı', 'KIRMIZI: periyodik yoklama durdu, yalnız giden mesaj varken bağlanılır', 'SİYAH: hat tamamen kapandı, mesajlar kuyrukta bekler; yalnızca “hat aç” deyince ya da Hat aç düğmesiyle açılır'];
      if (ok === false) return 'Komutanım, hat SİYAH karartmada; seviyeyi değiştirmek için önce “hat aç” deyin. Arz ederim.';
      return 'Emredersiniz komutanım. Karartma ' + T[lv] + '. Arz ederim.';
    },
    geriCek: function (r) {
      if (!r || r.exists === false) return 'Komutanım, Gizli Hat henüz kurulu değil. Arz ederim.';
      if (r.none) return 'Komutanım, kuyrukta bekleyen gönderilmemiş mesaj yok. Gönderilmiş mesaj için Gizli Hat’ta İPTAL kullanın. Arz ederim.';
      if (r.ok) return 'Emredersiniz komutanım. Son kuyruktaki mesaj geri çekildi; telefondan hiç çıkmadı. Arz ederim.';
      if (r.code === 1) return 'Komutanım, mesaj zaten gönderildi; geri çekilemez. Gerekirse Gizli Hat’ta İPTAL kullanın. Arz ederim.';
      return 'Komutanım, geri çekilemedi. Arz ederim.';
    },
    hatAc: function (wasBlack, lvName) { return wasBlack ? 'Emredersiniz komutanım. Hat açılıyor, ' + lvName + ' seviyede. Normal için “karartma normal” deyin. Arz ederim.' : 'Emredersiniz komutanım. Hat açılıyor. Arz ederim.'; },
    gizli: 'Emredersiniz komutanım. Gizli Hat açılıyor; Gizli Hat yazışmaları sesle ya da bulutla işlenmez.',
    cuzdan: 'Emredersiniz komutanım. Gizli cüzdan açılıyor. Cüzdan ana ağlarda gerçek parayla çalışır; bakiye güvenlik gereği sesle okunmaz, kilidi açınca ekranda görünür. Arz ederim.'
  };

  // ---------- v1.5.6 küçük sohbet (kural tabanlı, sıfır boyut, çevrimdışı) ----------
  // Yalnızca kısa, açıkça sohbet olan cümlelere yanıt verir; görev/not cümlelerini asla kapmaz (parse "unknown" dediğinde çalışır).
  var SmallTalk = (function () {
    function norm(s) { return fold(String(s || '')).replace(/[^a-z0-9\s]/g, ' ').replace(/\s+/g, ' ').trim(); }
    function strip(n) { return n.replace(/^(emir eri turan|hey turan|hay turan|ey turan|turan)\s+/, '').replace(/\s+(turan|komutanim)$/, '').trim(); }
    function pick(a, seed) { return a[(seed || 0) % a.length]; }
    var DAYN = ['Pazar', 'Pazartesi', 'Salı', 'Çarşamba', 'Perşembe', 'Cuma', 'Cumartesi'];
    var MONN = ['Ocak', 'Şubat', 'Mart', 'Nisan', 'Mayıs', 'Haziran', 'Temmuz', 'Ağustos', 'Eylül', 'Ekim', 'Kasım', 'Aralık'];
    function reply(raw, ctx) {
      ctx = ctx || {};
      var n = strip(norm(raw)); if (!n || n.split(' ').length > 7) return null;
      var seed = (ctx.seed != null ? ctx.seed : (n.length));
      var ip = ctx.now ? istParts(new Date(ctx.now)) : null;
      if (/^(gunaydin|iyi sabahlar)$/.test(n)) return 'Günaydın komutanım. Emrinizdeyim.';
      if (/^(iyi aksamlar|tunaydin|iyi gunler)$/.test(n)) return 'Size de komutanım. Emrinizdeyim.';
      if (/^(iyi geceler|hayirli geceler)$/.test(n)) return 'İyi geceler komutanım. Nöbetteyim.';
      if (/^(merhaba|selam|selamun aleykum|selamlar|hey|alo)$/.test(n)) return pick(['Merhaba komutanım, emredin.', 'Selamlar komutanım, dinliyorum.'], seed);
      if (/^(nasilsin|naber|ne haber|nasil gidiyor|iyi misin|keyifler nasil|hal hatir)( bakalim| komutanim)?$/.test(n)) return pick(['İyiyim komutanım, emrinize amadeyim. Siz nasılsınız?', 'İyiyim komutanım, göreve hazırım. Emredin.'], seed);
      if (/^(ben iyiyim|iyiyim|idare eder|yorgunum|cok yorgunum|canim sikkin|moralim bozuk|moralim bozuk turan)$/.test(n)) return /(yorgun)/.test(n) ? 'Biraz dinlenin komutanım; görevler beklemeye alınabilir. Emrinizdeyim.' : /(moral|sikkin)/.test(n) ? 'Her zorluk geçer komutanım, ben yanınızdayım. Küçük bir adımla başlayalım.' : 'Sevindim komutanım. Emredin.';
      if (/^(tesekkurler|tesekkur ederim|sag ol|sagol|eyvallah|saol|cok sagol|eline saglik)$/.test(n)) return pick(['Görevimdir komutanım.', 'Rica ederim komutanım, her zaman.'], seed);
      if (/^(sen kimsin|kimsin|adin ne|sen nesin|kendini tanit|adin nedir)$/.test(n)) return 'Ben Emir Eri Turan komutanım; görev, not ve hatırlatmalarınızı takip eden çevrimdışı asistanınızım.';
      if (/^(beni duyuyor musun|duyuyor musun|orada misin|burada misin|var misin)$/.test(n)) return 'Sizi net duyuyorum komutanım. Emredin.';
      if (/^(ne yapabilirsin|neler yapabilirsin|yardim|ne ise yararsin|bana nasil yardimci olabilirsin)$/.test(n)) return 'Görev eklerim, notları kaydederim, hatırlatma kurarım, tekmil veririm komutanım. Örneğin “yarın saat 10’da toplantı hatırlat” diyebilirsiniz.';
      if (/^(saat kac|saati soyle|saat ne|saat kac oldu)$/.test(n) && ip) return 'Saat ' + String(ip.h).padStart(2, '0') + ':' + String(ip.min).padStart(2, '0') + ' komutanım.';
      if (/^(bugun gunlerden ne|gunlerden ne|bugun hangi gun|bugun ayin kaci|tarih ne|bugunun tarihi ne|bugun ne gunu)$/.test(n) && ip) return 'Bugün ' + ip.d + ' ' + MONN[ip.m - 1] + ' ' + ip.y + ', ' + DAYN[ip.wd] + ' komutanım.';
      if (/^(kac gorevim var|kac isim var|kac acik gorev var|bekleyen gorev var mi|gorevim var mi|isim var mi)$/.test(n) && ctx.openCount != null) return ctx.openCount ? 'Açık ' + ctx.openCount + ' göreviniz var komutanım.' : 'Açık göreviniz yok komutanım.';
      if (/^(bana moral ver|moral ver|beni motive et|motive et|bir sey soyle|bana bir sey soyle)$/.test(n)) return pick(['Disiplin motivasyondan güçlüdür komutanım; bugün tek bir görevi bitirmek yeter.', 'Zor işler küçük adımlarla biter komutanım. Başlayın, ben takipteyim.', 'Siz yeter ki emredin komutanım, gerisi bende.'], seed);
      if (/^(sus|sessiz ol|kapat sunu)$/.test(n)) return null;
      if (/^(hosca kal|gule gule|gorusuruz|iyi calismalar|kendine iyi bak)$/.test(n)) return 'Görüşmek üzere komutanım. Emrinize amadeyim.';
      if (/^(afiyet olsun)$/.test(n)) return 'Teşekkürler komutanım.';
      if (/^(harikasin|aferin|bravo|cok iyisin)$/.test(n)) return 'Teşekkür ederim komutanım, görevimin gereği.';
      return null;
    }
    return { reply: reply, norm: norm };
  })();

  return { parse: parse, clean: clean, parseWhen: parseWhen, ymd: ymd, istParts: istParts, classify: classify, matchTasks: matchTasks, decideMatch: decideMatch,
    parseAnswer: parseAnswer, parseSetting: parseSetting, fold: fold, SAY: SAY, Speech: Speech, SmallTalk: SmallTalk, _taskSlots: taskSlots };
});
