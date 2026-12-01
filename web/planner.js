/* v1.5.7 planlama katmanı (DOM'suz, test edilebilir).
 * Görevlerin mevcut önceliği, son tarihi ve Acil/Önemli matrisi (TuranTasks) kullanılır. Sıralama ve öneriler KURALLA hesaplanır
 * (model uydurmasın diye); isteğe bağlı çevrimdışı sohbet modeli yalnızca askerî üslupla kısa özet yazar ve “hedefi adımlara böl”de adım üretir.
 * Görevlerde değişiklik ÖNERİLİR; kullanıcı onaylamadan hiçbir şey kaydedilmez (onay app.js'de). */
(function (root, factory) {
  if (typeof module === 'object' && module.exports) module.exports = factory(require('./tasks.js'));
  else root.TuranPlanner = factory(root.TuranTasks);
})(typeof self !== 'undefined' ? self : this, function (TT) {
  var DAYS = ['pazar', 'pazartesi', 'salı', 'çarşamba', 'perşembe', 'cuma', 'cumartesi'];
  function fold(s) {
    return String(s || '').toLocaleLowerCase('tr-TR').replace(/[âä]/g, 'a').replace(/[îı]/g, 'i').replace(/ö/g, 'o').replace(/[ûü]/g, 'u').replace(/ç/g, 'c').replace(/ş/g, 's').replace(/ğ/g, 'g')
      .replace(/[^a-z0-9?\s:,'’-]/g, ' ').replace(/\s+/g, ' ').trim();
  }
  function wd(ymd) { return DAYS[new Date(ymd + 'T12:00:00Z').getUTCDay()]; }
  function dm(ymd) { var a = ymd.split('-'); return (+a[2]) + '.' + (+a[1]); }
  function label(ymd, today) {
    var n = TT.addDays(today, 0) === ymd ? 'bugün' : TT.addDays(today, 1) === ymd ? 'yarın' : wd(ymd);
    return n + ' (' + dm(ymd) + ')';
  }
  function days(a, b) { return Math.round((Date.UTC.apply(null, [+b.slice(0, 4), +b.slice(5, 7) - 1, +b.slice(8, 10)]) - Date.UTC(+a.slice(0, 4), +a.slice(5, 7) - 1, +a.slice(8, 10))) / 86400000); }

  /** Cümleden planlama niyeti: first | plan_day | plan_week | breakdown (goal ile) | null */
  function detect(raw) {
    var n = fold(raw), m;
    if (!n) return null;
    if ((m = n.match(/^(?:turan\s*,?\s*)?(.{2,80})\s+(?:adimlara|asamalara|parcalara)\s+(?:bol|ayir)/))) return { mode: 'breakdown', goal: cleanGoal(raw, m[1]) };
    if ((m = n.match(/^(?:turan\s*,?\s*)?(?:su\s+)?(?:hedefi|isi|gorevi)?\s*planla\s*[:,]\s*(.{3,100})$/))) return { mode: 'breakdown', goal: cleanGoal(raw, m[1]) };
    if ((m = n.match(/^(?:turan\s*,?\s*)?(.{3,80}?)\s+icin\s+(?:bir\s+)?(?:plan|yol haritasi|adim listesi)\s+(?:yap|cikar|hazirla|ver)/)) && !/\b(bugun|yarin|hafta|haftalik|gunluk)\b/.test(m[1])) return { mode: 'breakdown', goal: cleanGoal(raw, m[1]) };
    if (/\b(haftalik plan|bu hafta(yi)? (icin )?plan|haftayi planla|hafta plani|haftalik is plani)\b/.test(n)) return { mode: 'plan_week' };
    if (/\b(gunluk plan|bugunku plan|bugun icin plan|bugunu planla|gunumu planla|gun plani|planimi (hazirla|cikar|yap|ver|arz)|plan (hazirla|cikar|yap)$|bugun ne yapayim|bugun neler yapmaliyim)\b/.test(n)) return { mode: 'plan_day' };
    if (/\b(once hangi\w*|hangi gorev\w* basla\w*|hangisinden basla\w*|hangisiyle basla\w*|neyle basla\w*|ilk(?:\s+olarak)? hangi|onceligim ne|oncelik sirasi|ne yapmaliyim once|simdi ne yapayim)\b/.test(n)) return { mode: 'first' };
    return null;
  }
  function cleanGoal(raw, g) {
    // özgün yazımdan (büyük/küçük, Türkçe harf) hedefi geri al
    var s = String(raw || '').trim(), i = fold(s).indexOf(g);
    var out = i >= 0 && s.length === fold(s).length ? s.substr(i, g.length) : g;
    out = out.replace(/^(?:turan\s*,?\s*)/i, '').replace(/\s*(?:hedefini|hedefi|işini|işi|görevini|projesini)\s*$/i, '').replace(/[.?!]+$/, '').trim();
    if (/^(bu|şu|o|bunu|şunu|onu)$/i.test(out)) return '';
    return out.charAt(0).toLocaleUpperCase('tr-TR') + out.slice(1);
  }

  /** Sohbet: serbest, kısa soru/konuşma mı? (görev/not cümlesi değil) */
  function looksLikeChat(raw) {
    var n = fold(raw);
    if (!n) return false;
    if (/^(sohbet|sor|turan sor)\s*[:,]\s*\S/.test(n)) return true;
    var words = n.split(' ').length;
    if (words > 25 || words < 2) return false;
    if (/\b(ekle|kaydet|not al|not et|hatirlat|ara|mesaj|kapat|sil|gorev|araştır|arastir|ac|calistir|dur)\b/.test(n)) return false;
    if (/\?$/.test(n)) return true;
    if (/\b(ne|nasil|neden|niye|kim|kimdir|nerede|hangi|kac|ne zaman|anlat|acikla|oner|tavsiye|sence|yorumla|soyle|motive|moral|konusalim|sohbet)\b/.test(n)) return true;
    if (/\b(mi|mu|mı|mü)(\s|$)/.test(n)) return true;
    return false;
  }

  function reasons(it, today, q) {
    var r = [];
    if (it.due && /^\d{4}-\d{2}-\d{2}$/.test(it.due)) {
      var d = days(today, it.due);
      if (d < 0) r.push('süresi ' + (-d) + ' gün geçti'); else if (d === 0) r.push('son tarih bugün'); else if (d <= 2) r.push(d === 1 ? 'son tarih yarın' : 'son tarih ' + d + ' gün sonra'); else r.push('son tarih ' + dm(it.due));
    }
    if (it.prio === 'acil') r.push('acil işaretli');
    if (q === 1) r.push('acil ve önemli'); else if (q === 2) r.push('önemli');
    return r.join(', ');
  }
  /** Açık görevleri öncelik sırasına dizer (mevcut sıralama + matris kadranı). */
  function rank(items, today) {
    var open = TT.sortOpen(items, today).map(function (it, idx) {
      var q = TT.quadrant(it, today);
      return { it: it, q: q, rk: TT.rank(it, today), idx: idx, why: reasons(it, today, q) };
    });
    open.sort(function (a, b) { return (a.rk <= 2 || b.rk <= 2 ? a.rk - b.rk : 0) || (a.q - b.q) || (a.rk - b.rk) || (a.idx - b.idx); });
    return open;
  }
  function brief(r) { return { id: r.it.id, text: r.it.text, due: r.it.due || '', prio: r.it.prio || '', quad: r.q, why: r.why }; }

  /** Bugün için plan: en çok 5 görev + bugüne almayı öneren değişiklikler */
  function planDay(items, today) {
    var all = rank(items, today), picks = all.filter(function (r) { return r.rk <= 3; });
    if (picks.length < 3) all.forEach(function (r) { if (picks.length < 3 && picks.indexOf(r) < 0 && r.q <= 2) picks.push(r); });
    picks = picks.slice(0, 5);
    var props = [];
    picks.forEach(function (r) {
      var it = r.it;
      if (it.rec) return;   // tekrarlayan görevlerin tarihi planla değiştirilmez
      if (it.due && it.due < today) props.push({ op: 'due', id: it.id, text: it.text, from: it.due, due: today, note: 'süresi geçmiş → bugüne al' });
      else if (!it.due && r.q <= 2) props.push({ op: 'due', id: it.id, text: it.text, from: '', due: today, note: 'tarihsiz → bugüne planla' });
    });
    return { mode: 'plan_day', today: today, total: all.length, picks: picks.map(brief), proposals: props, later: all.length - picks.length };
  }

  /** Haftalık plan: bugün..+6 gün; günde en çok 3 görev; Acil+Önemli ve geciken önce, “ne acil ne önemli” ertelenir */
  function planWeek(items, today, cap) {
    cap = cap || 3;
    var all = rank(items, today), load = {}, plan = [], i, d;
    for (i = 0; i < 7; i++) { d = TT.addDays(today, i); load[d] = []; }
    var props = [], later = [];
    function put(r, day) { load[day].push(brief(r)); if (r.it.due !== day && !r.it.rec) props.push({ op: 'due', id: r.it.id, text: r.it.text, from: r.it.due || '', due: day, note: r.it.due && r.it.due < today ? 'süresi geçmiş → ' + label(day, today) : 'tarihsiz → ' + label(day, today) }); }
    var spread = 0;
    all.forEach(function (r) {
      var it = r.it, due = it.due;
      if (due && /^\d{4}-\d{2}-\d{2}$/.test(due)) {
        if (due < today) put(r, today);
        else if (load[due]) load[due].push(brief(r));     // tarihi bu hafta: yerinde kalır
        else later.push(brief(r));                          // tarihi hafta dışı
        return;
      }
      if (r.q === 4) { later.push(brief(r)); return; }
      if (r.q === 1 || r.q === 3) { // acil: erkenden
        for (i = 0; i < 7; i++) { d = TT.addDays(today, i); if (load[d].length < cap) { put(r, d); return; } }
        later.push(brief(r)); return;
      }
      // önemli, tarihsiz: yarından başlayarak dengeli dağıt
      for (var k = 0; k < 7; k++) { d = TT.addDays(today, 1 + ((spread + k) % 6)); if (load[d].length < cap) { put(r, d); spread++; return; } }
      later.push(brief(r));
    });
    for (i = 0; i < 7; i++) { d = TT.addDays(today, i); plan.push({ ymd: d, label: label(d, today), tasks: load[d] }); }
    return { mode: 'plan_week', today: today, total: all.length, days: plan, later: later, proposals: props };
  }

  /** “Önce hangisi?”: tek görev + gerekçe */
  function first(items, today) {
    var all = rank(items, today);
    return { mode: 'first', today: today, total: all.length, pick: all.length ? brief(all[0]) : null, next: all.slice(1, 3).map(brief) };
  }

  var QL = { 1: 'acil ve önemli', 2: 'önemli', 3: 'acil', 4: 'ertelenebilir' };
  function line(t, today) { return '• ' + t.text + (t.why ? ' — ' + t.why : ''); }

  /** Modelsiz (kural tabanlı) düz metin; modelle birlikte listenin kendisi olarak da kullanılır */
  function render(plan, today) {
    var out = [];
    if (plan.mode === 'first') {
      if (!plan.pick) return 'Komutanım, açık görev yok; emrinizdeyim. Arz ederim.';
      out.push('Komutanım, önce “' + plan.pick.text + '” görevine başlanmasını öneriyorum' + (plan.pick.why ? ' (' + plan.pick.why + ')' : '') + '.');
      if (plan.next.length) out.push('Sırada: ' + plan.next.map(function (t) { return '“' + t.text + '”'; }).join(', ') + '.');
      return out.join(' ') + ' Arz ederim.';
    }
    if (plan.mode === 'plan_day') {
      if (!plan.picks.length) return 'Komutanım, bugün için bekleyen görev yok; emrinizdeyim. Arz ederim.';
      out.push('Komutanım, planınızı arz ediyorum. Bugün ' + plan.picks.length + ' görev:');
      plan.picks.forEach(function (t, i) { out.push((i + 1) + '. ' + t.text + (t.why ? ' — ' + t.why : '')); });
      if (plan.later > 0) out.push('Diğer ' + plan.later + ' görev sonraya kalıyor.');
      return out.join('\n');
    }
    if (plan.mode === 'plan_week') {
      if (!plan.total) return 'Komutanım, açık görev yok; hafta boş. Arz ederim.';
      out.push('Komutanım, haftalık planınızı arz ediyorum:');
      plan.days.forEach(function (d) { if (d.tasks.length) out.push(d.label + ': ' + d.tasks.map(function (t) { return t.text; }).join('; ')); });
      if (plan.later.length) out.push('Sonraya: ' + plan.later.length + ' görev.');
      return out.join('\n');
    }
    return '';
  }

  /** Sesli okunacak kısa metin (liste okunmaz) */
  function speak(plan) {
    if (plan.mode === 'first') return render(plan);
    if (plan.mode === 'plan_day') {
      if (!plan.picks.length) return render(plan);
      return 'Komutanım, planınızı arz ediyorum. Bugün ' + plan.picks.length + ' görev var. Önce: ' + plan.picks[0].text + '. Ayrıntılar ekranda. Arz ederim.';
    }
    if (!plan.total) return render(plan);
    var n = 0; plan.days.forEach(function (d) { n += d.tasks.length; });
    var f = null; plan.days.forEach(function (d) { if (!f && d.tasks.length) f = d.tasks[0]; });
    return 'Komutanım, haftalık planınızı arz ediyorum. Haftaya ' + n + ' görev dağıtıldı' + (f ? '; önce: ' + f.text : '') + '. Ayrıntılar ekranda. Arz ederim.';
  }

  /** Planın sıralı görev adları (modele yalnız bunlar verilir) */
  function planNames(plan) {
    if (plan.mode === 'first') return plan.pick ? [plan.pick.text].concat(plan.next.map(function (t) { return t.text; })) : [];
    if (plan.mode === 'plan_day') return plan.picks.map(function (t) { return t.text; });
    var a = []; plan.days.forEach(function (d) { d.tasks.forEach(function (t) { a.push(t.text); }); }); return a.slice(0, 8);
  }
  /** Model istemi (az örnekli): yalnız verilen görev adlarıyla TEK cümle. Özgür özet 1B modelde uydurma üretiyordu. */
  function buildPrompt(plan) {
    var first = plan.mode === 'first';
    var sys = 'Sen "Turan" adında, askerî düzende çalışan bir Türk emir eri asistanısın. Görev adlarını AYNEN kullanarak komutana TEK kısa cümle yaz. '
      + 'Verilen görevler dışında hiçbir şey ekleme, açıklama yapma, sayı yazma.\n'
      + (first
        ? 'Örnek: Görevler: Rapor yaz; Depo sayımı\nYanıt: Komutanım, önce rapor yaz görevine başlamanızı öneriyorum, ardından depo sayımı.\n'
          + 'Örnek: Görevler: Nöbet listesi\nYanıt: Komutanım, önce nöbet listesi görevine başlamanızı öneriyorum.'
        : 'Örnek: Görevler: Rapor yaz; Depo sayımı; Araç bakımı\nYanıt: Komutanım, planınızı arz ediyorum: önce rapor yaz, ardından depo sayımı, sonra araç bakımı.\n'
          + 'Örnek: Görevler: Nöbet listesi\nYanıt: Komutanım, planınızı arz ediyorum: yalnızca nöbet listesi var.');
    return { system: sys, user: 'Görevler: ' + planNames(plan).join('; ') + '\nYanıt:', maxTokens: 70, temp: 0.1 };
  }
  // Doğrulama: model çıktısındaki her içerik sözcüğü ya görev adlarından ya da bu kalıp sözlüğünden gelmeli; sayılar yalnız girdide varsa.
  var FRAME = ('komutanım komutanımız planınızı planınız plan arz ediyorum öncelikle önce ardından sonra sonrasında daha yalnızca sadece var bugün yarın hafta haftalık '
    + 'görev görevi görevine görevler görevleri görevlerini başlamanızı başlayın başlamak öneriyorum öneririm yapılacak yapılması edilecek tamamlayın tamamlanacak bitirin '
    + 'olarak ilk son şimdi devam ediniz edin etmenizi gerekiyor emredersiniz emrinizdeyim arz ederim ilgili işi işini '
    + 'hazırlayın hazırlayınız hazırlamanızı hazırlanacak yapmanızı yapın yapınız yapılmalı kontrol tamamlamanızı').split(' ');
  function stems(text) {
    return fold(text).replace(/[^a-z0-9\s]/g, ' ').split(/\s+/).filter(function (w) { return w.length >= 4 && !/^\d+$/.test(w); }).map(function (w) { return w.slice(0, 5); });
  }
  /** Çıktı yalnız verilen adları mı kullanıyor? { ok, unknown:[...] } */
  function grounded(text, names) {
    var allow = {}; stems(FRAME.join(' ') + ' ' + names.join(' ')).forEach(function (s) { allow[s] = 1; });
    var nums = {}; (names.join(' ').match(/\d+/g) || []).forEach(function (n) { nums[n] = 1; });
    var unk = stems(text).filter(function (s) { return !allow[s]; });
    (String(text).match(/\d+/g) || []).forEach(function (n) { if (!nums[n]) unk.push(n); });
    var t = fold(text), hit = names.some(function (n) { return t.indexOf(fold(n).slice(0, 5)) >= 0; });
    if (names.length && !hit) unk.push('(görev adı yok)');
    return { ok: unk.length === 0, unknown: unk };
  }

  // ---- Sohbet ön denetimi (model çağrılmadan, kural tabanlı) ----
  var LIVE = /\b(hava( durumu)?|yagmur|kar yag|sicaklik|derece olacak|dolar|euro|avro|sterlin|doviz|kur(u|lar)?|altin|borsa|bitcoin|kripto|faiz|enflasyon|haber|gundem|son dakika|mac|skor|kim kazandi|puan durumu|trafik|secim|fiyat|kac lira|kac tl|bugun gunlerden|bugunun tarihi|tarih ne|ayin kaci|deprem)\b/;
  var FACT = /\b(kimdir|kim|nedir|ne demek|nerede|neresi|nereye|hangisi|hangi|kac|ne zaman|nasil calisir|kac derece|kac yil|tarihte|kimin|baskent)\b/;
  var SELF = /\b(ben|bana|beni|benim|bende|kendimi|yoruldum|moralim|uykum|canim|sen|seni|senin|sana)\b|(im|ım|um|üm)\b/;
  var LIVE_REPLY = 'Komutanım, internet olmadan bu bilgiye erişemiyorum. Arz ederim.';
  var FACT_REPLY = 'Komutanım, genel bilgi sorularında çevrimdışı modelim yanılabilir; doğrulanmış bilgi için “araştır: …” diyebilirsiniz. Arz ederim.';
  /** 'live' | 'fact' | 'chat' — model yalnız 'chat' (sohbet, öğüt, moral) için çağrılır */
  function chatKind(raw) {
    var n = fold(raw);
    if (LIVE.test(n)) return 'live';
    if (FACT.test(n) && !SELF.test(n)) return 'fact';
    return 'chat';
  }
  var CHAT_SYS = 'Sen "Turan" adında, askerî düzende çalışan bir Türk emir eri asistanısın. Kullanıcıya "komutanım" diye hitap et. En çok iki kısa cümle, düzgün Türkçe yaz. Kısa, doğru ve yardımsever ol; sayı ve isim uydurma.\n'
    + 'Soru: Bugün çok yoruldum.\nYanıt: Anlıyorum komutanım; kısa bir mola verip su içmenizi öneririm.\n'
    + 'Soru: Sen kimsin?\nYanıt: Ben Turan, emir eri asistanınızım komutanım; görev ve not işlerinizde emrinizdeyim.\n'
    + 'Soru: Bana moral ver.\nYanıt: Komutanım, zorlukları adım adım aşarsınız; bugün tek bir görevi bitirmek bile büyük ilerlemedir.';
  function buildChatPrompt(raw) { return { system: CHAT_SYS, user: 'Soru: ' + String(raw).trim() + '\nYanıt:', maxTokens: 80, temp: 0.1 }; }
  /** Sohbet çıktısını temizler; sayı içeriyorsa ya da boşsa null (kural tabanlı yanıta düşülür) */
  function tidyChat(text, raw) {
    var t = tidyNarrative(String(text || '').replace(/^\s*Yanıt:\s*/i, '').split(/\n\s*Soru:/)[0]);
    var parts = t.match(/[^.!?]+[.!?]+/g) || (t ? [t] : []);
    // sorunun yankısını at ("Komutanım, Python nedir?")
    if (parts.length > 1 && /\?$/.test(parts[0].trim())) parts.shift();
    t = parts.slice(0, 2).join(' ').replace(/\s+/g, ' ').trim();
    if (!t || /\d/.test(t) && !/\d/.test(raw)) return null;
    if (!/komutan/i.test(t)) t = 'Komutanım, ' + t.charAt(0).toLocaleLowerCase('tr-TR') + t.slice(1);
    return t;
  }

  function buildBreakdownPrompt(goal) {
    return { system: 'Sen "Turan" adında, askerî düzende çalışan bir Türk emir eri asistanısın. Komutanın hedefini 3 ile 5 arasında kısa, somut, sırayla yapılacak adıma böl. '
      + 'YALNIZCA numaralı liste yaz ("1. ...", "2. ..."); her adım en çok 8 kelime, düzgün Türkçe. Başka açıklama yazma.', user: 'Hedef: ' + goal, maxTokens: 140, temp: 0.1 };
  }
  /** Model çıktısından adımları ayıklar */
  function parseSteps(text, max) {
    var out = [], seen = {};
    String(text || '').split(/\n+/).forEach(function (l) {
      var m = l.match(/^\s*(?:\d{1,2}\s*[.)]|[-*•])\s*(.+?)\s*$/); if (!m) return;
      var s = m[1].replace(/\*\*/g, '').replace(/[`_]/g, '').replace(/\s+/g, ' ').replace(/[.;:]+$/, '').trim();
      if (s.length < 4 || s.length > 90) return;
      var k = fold(s); if (seen[k]) return; seen[k] = 1;
      out.push(s.charAt(0).toLocaleUpperCase('tr-TR') + s.slice(1));
    });
    return out.slice(0, max || 5);
  }
  /** Adımlardan eklenecek görev önerileri (kullanıcı onaylayınca eklenir) */
  function breakdownProposals(goal, steps, today) {
    return steps.map(function (s, i) { return { op: 'add', text: s, detail: 'Hedef: ' + goal, due: TT.addDays(today, i), note: label(TT.addDays(today, i), today) }; });
  }
  /** Modelin 3 cümlelik özetini güvenli biçimde kısaltır (liste/markdown/uzun çıktıyı ayıkla) */
  function tidyNarrative(text) {
    var t = String(text || '').replace(/\*\*|[`#]/g, '').replace(/\s*\n+\s*/g, ' ').trim();
    var parts = t.match(/[^.!?]+[.!?]+/g) || (t ? [t] : []);
    t = parts.slice(0, 3).join(' ').replace(/\s+/g, ' ').trim();
    if (t.length > 360) t = t.slice(0, 360).replace(/\s+\S*$/, '') + '…';
    return t;
  }
  function describeProposals(props) {
    return props.map(function (p) { return p.op === 'add' ? '➕ ' + p.text + ' — ' + p.note : '📅 ' + p.text + ' — ' + p.note; }).join('\n');
  }
  return { detect: detect, looksLikeChat: looksLikeChat, rank: rank, planDay: planDay, planWeek: planWeek, first: first, render: render, speak: speak, planNames: planNames, grounded: grounded, chatKind: chatKind, buildChatPrompt: buildChatPrompt, tidyChat: tidyChat, LIVE_REPLY: LIVE_REPLY, FACT_REPLY: FACT_REPLY, buildPrompt: buildPrompt,
    buildBreakdownPrompt: buildBreakdownPrompt, parseSteps: parseSteps, breakdownProposals: breakdownProposals, tidyNarrative: tidyNarrative, describeProposals: describeProposals, fold: fold, label: label };
});
