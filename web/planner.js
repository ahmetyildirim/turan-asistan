/* v1.9.0 doğal sohbet ve planlama katmanı (DOM'suz, test edilebilir).
 * - Doğal, insan gibi Türkçe sohbet (çok turlu bağlam, genel bilgi kilidi kaldırıldı).
 * - Canlı görev/ayar özeti ve güvenli yapılandırılmış eylem ([[EYLEM:{...}]]) ayrıştırıcısı.
 * - Planlama sıralaması ve önerileri kural tabanlı hesaplanır; değişiklikler onay/geri alma korumalıdır. */
(function (root, factory) {
  if (typeof module === 'object' && module.exports) module.exports = factory(require('./tasks.js'));
  else root.TuranPlanner = factory(root.TuranTasks);
})(typeof self !== 'undefined' ? self : this, function (TT) {
  var DAYS = ['pazar', 'pazartesi', 'salı', 'çarşamba', 'perşembe', 'cuma', 'cumartesi'];
  function fold(s) {
    return String(s || '').toLocaleLowerCase('tr-TR').replace(/[âä]/g, 'a').replace(/[îı]/g, 'i').replace(/ö/g, 'o').replace(/[ûü]/g, 'u').replace(/ç/g, 'c').replace(/ş/g, 's').replace(/ğ/g, 'g')
      .replace(/[^a-z0-9?\s:,'’-]/g, ' ').replace(/\s+/g, ' ').trim();
  }
  /** v1.9.1: Vosk/klavye kaynaklı sık Turan alan yanlış duymalarını muhafazakâr biçimde düzeltir */
  function normalizeTranscript(raw) {
    var s = String(raw || '').replace(/\s+/g, ' ').trim();
    if (!s) return '';
    s = s.replace(/(^|\s)(?:çoran|coran|toran|turhan)(?=\s|$|[.,!?])/gi, '$1Turan');
    s = s.replace(/(^|\s)(?:komutanim|komtanım|komtanim|komutan\s+im)(?=\s|$|[.,!?])/gi, '$1komutanım');
    s = s.replace(/(^|\s)(?:eyzenhaver|ayzenhaver|ayzınhaver|eisenhaver)(?=\s|$|[.,!?])/gi, '$1Eisenhower');
    s = s.replace(/(^|\s)(?:cemma|gema)(?=\s+(?:3|üç|model))/gi, '$1Gemma');
    s = s.replace(/^(?:(?:ı{2,}|e{2,}|hmm+|hm+)[\s,]+)+(?=\S)/i, '');
    s = s.replace(/(^|\s)siber\s+guvenlik(?=\s|$|[.,!?])/gi, '$1siber güvenlik');
    return s.trim();
  }
  /** Kullanıcı cümlesi görev/plan/ayar değişikliği içeriyor mu? (1B modelin dikkatini korumak için JSON şeması yalnız gerektiğinde verilir) */
  function needsActionHint(raw) {
    var n = fold(raw);
    return /\b(ekle|kaydet|tamamla|kapat|bitir|sil|acil|onemli|hatirlat|tema|ayar|sekme|planla|bol|ayir|gec|degistir|gorev|not al|sesli|surekli dinle)\b/.test(n);
  }
  function wd(ymd) { return DAYS[new Date(ymd + 'T12:00:00Z').getUTCDay()]; }
  function dm(ymd) { var a = ymd.split('-'); return (+a[2]) + '.' + (+a[1]); }
  function label(ymd, today) {
    var n = TT.addDays(today, 0) === ymd ? 'bugün' : TT.addDays(today, 1) === ymd ? 'yarın' : wd(ymd);
    return n + ' (' + dm(ymd) + ')';
  }
  function days(a, b) { return Math.round((Date.UTC.apply(null, [+b.slice(0, 4), +b.slice(5, 7) - 1, +b.slice(8, 10)]) - Date.UTC(+a.slice(0, 4), +a.slice(5, 7) - 1, +a.slice(8, 10))) / 86400000); }

  /** Açıkça dikte edilen not/görev içeriği emir olarak uygulanmaz */
  function isDictatedContent(n) {
    var x = n.replace(/^(?:(?:hey|ey|alo)\s+)?(?:(?:emir\s+eri\s+)?turan(?:\s*[:,]\s*|\s+))?/, '');
    x = x.replace(/^(?:(?:lutfen|hemen|simdi)\s*,?\s*)+/, '');
    return /^(?:(?:su|sunu)\s+)?(?:not\s+(?:al|et|dus|yaz)|nota\s+(?:al|ekle))(?:\s|$|[:,])/.test(x)
      || /^(?:(?:su|bu|yeni|bir)\s+)?(?:gorev|is)\s+(?:kaydet|ekle|olustur|gir)(?:\s|$|[:,])/.test(x)
      || /^(?:kaydet|listeye\s+ekle|gorevlere\s+ekle|yapilacaklara\s+ekle)(?:\s|$|[:,])/.test(x)
      || /\bdiye\s+(?:not\s+(?:al|et|dus)|gorev\w*\s+(?:ekle|kaydet)|kaydet|ekle)$/.test(x)
      || /\s(?:gorev|gorevi|gorevini|is|isi)\s+(?:ekle|kaydet|olustur)$/.test(x)
      || /\s(?:listeye|gorevlere)\s+ekle$/.test(x);
  }
  var NEG_SETTING = /\b(?:ac|kapat|gec|yap|degistir|kullan|baslat|durdur|etkinlestir|cevir)(?:ma|me|mayin|meyin|mayalim|meyelim)\b|\b(?:istemiyorum|istemem|tercih etmiyorum)\b/;
  var QUESTION_SETTING = /\b(?:nedir|ne demek|ne demektir|ne ise yarar|neden|niye|nicin|nasil|hangi|anlat\w*|acikla\w*)\b|\b(?:acik|kapali|aktif|etkin|devrede)\s+(?:mi|mu)\b/;

  /** Cümleden planlama niyeti: first | plan_day | plan_week | breakdown (goal ile) | null */
  function detect(raw) {
    var n = fold(raw), m;
    if (!n) return null;
    if (isDictatedContent(n)) return null;
    if (/\b(?:planlamayin|yapma|yapmayin|hazirlamayin|cikarmayin|bolme|bolmeyin|ayirma|ayirmayin|duzenlemeyin|istemiyorum|istemem)\b/.test(n)
      || /\b(?:plan\w*|bunu)\s+(?:iptal et|hazirlama|cikarma|duzenleme)\b/.test(n)
      || /\b(?:bugunu|gunumu|haftayi|haftami)\s+(?:benim icin\s+)?planlama\b(?!\s*(?:yap|hazirla|cikar))/.test(n)
      || /\bplan(?:i|imi|lar)?\s+(?:nedir|ne demek|ne demektir|ne ise yarar)\b/.test(n)) return null;
    if ((m = n.match(/^(?:turan\s*,?\s*)?(?:(?:lutfen)\s*,?\s*)*(.{2,80})\s+(?:adimlara|asamalara|parcalara)\s+(?:bol|ayir)/))) return { mode: 'breakdown', goal: cleanGoal(raw, m[1]) };
    if ((m = n.match(/^(?:turan\s*,?\s*)?(?:(?:lutfen)\s*,?\s*)*(?:su\s+)?(?:hedefi|isi|gorevi)?\s*planla\s*[:,]\s*(.{3,100})$/))) return { mode: 'breakdown', goal: cleanGoal(raw, m[1]) };
    if ((m = n.match(/^(?:turan\s*,?\s*)?(?:(?:lutfen)\s*,?\s*)*(.{3,80}?)\s+icin\s+(?:bir\s+)?(?:calisma\s+)?(?:plan|yol haritasi|adim listesi)\w*\s+(?:yap|cikar|hazirla|ver)/)) && !/\b(bugun|yarin|hafta|haftalik|gunluk|benim)\b/.test(m[1])) return { mode: 'breakdown', goal: cleanGoal(raw, m[1]) };
    if (/\b(haftalik (?:calisma |is )?plan\w*|haftalik program\w*|bu hafta(?:yi)? (?:benim )?(?:icin )?plan\w*|haftayi (?:benim icin )?plan\w*|haftami plan\w*|hafta plani)\b/.test(n)) return { mode: 'plan_week' };
    if (/\b(gunluk (?:calisma |is )?plan\w*|bugunku plan\w*|bugun (?:benim )?icin (?:bir )?plan\w*|bugunu (?:benim icin )?(?:planla\w*|duzenle\w*)|gunumu (?:planla\w*|duzenle\w*)|gun plani|planimi (?:hazirla|cikar|yap|ver|arz)|plan (?:hazirla|cikar|yap)$|bugun (?:ne|neler) yap(?:ayim|maliyim))\b/.test(n)) return { mode: 'plan_day' };
    if (/\b(once hangi\w*|hangi gorev\w* basla\w*|hangisinden basla\w*|hangisiyle basla\w*|neyle basla\w*|ilk(?:\s+olarak)? hangi|onceligim ne|oncelik sirasi|ne yapmaliyim once|simdi ne yapayim)\b/.test(n)) return { mode: 'first' };
    return null;
  }
  function cleanGoal(raw, g) {
    var s = String(raw || '').trim(), i = fold(s).indexOf(g);
    var out = i >= 0 && s.length === fold(s).length ? s.substr(i, g.length) : g;
    out = out.replace(/^(?:turan\s*,?\s*)/i, '').replace(/^(?:(?:lütfen|lutfen)\s*,?\s*)+/i, '').replace(/\s*(?:hedefini|hedefi|işini|işi|görevini|projesini|çalışmasını|calismasini)\s*$/i, '').replace(/[.?!]+$/, '').trim();
    if (/^(bu|şu|o|bunu|şunu|onu)$/i.test(out)) return '';
    return out.charAt(0).toLocaleUpperCase('tr-TR') + out.slice(1);
  }
  function cleanTarget(raw, g) {
    var s = String(raw || '').trim(), i = fold(s).indexOf(g);
    var out = i >= 0 && s.length === fold(s).length ? s.substr(i, g.length) : g;
    return out.replace(/^(?:turan\s*,?\s*)/i, '').replace(/^(?:(?:lütfen|lutfen|şimdi|simdi|hemen)\s*,?\s*)+/i, '').replace(/^(?:su|şu|bu)\s+/i, '').replace(/[.?!]+$/, '').trim();
  }

  /** Doğal Türkçe sistem düzenleme ve görev öncelik/silme niyeti (yerel model yokken de güvenilir çalışır) */
  function detectSystemAction(raw) {
    var n = fold(raw), m;
    if (!n) return null;
    if (isDictatedContent(n)) return null;
    if (NEG_SETTING.test(n)) return null;
    if (/\b(?:tema\w*|mod\w*|sesli|surekli dinle\w*)\b/.test(n) && QUESTION_SETTING.test(n) && !/\bsekme\w*\b/.test(n)) return null;
    // Düşünme / sohbet kipi (Hızlı / Orta Düşünme / Sosyal-Sohbet)
    if (/\b(hizli\s+(?:dusunme|mod|kip|sohbet|yanit)\w*)(?:\s+(?:mod|kip)\w*)?\s+(?:gec|ac|yap|olsun|kullan)\b/.test(n)) return { type: 'chatStyle', value: 'fast' };
    if (/\b(orta\s+(?:dusunme|mod|kip|sohbet)\w*|dengeli\s+(?:mod|kip|sohbet)\w*)(?:\s+(?:mod|kip)\w*)?\s+(?:gec|ac|yap|olsun|kullan)\b/.test(n)) return { type: 'chatStyle', value: 'balanced' };
    if (/\b(sosyal[\s-]+(?:sohbet|mod|kip)\w*|samimi\s+(?:sohbet|mod)\w*)(?:\s+(?:mod|kip)\w*)?\s+(?:gec|ac|yap|olsun|kullan)\b/.test(n)) return { type: 'chatStyle', value: 'social' };
    // Tema değiştirme
    var themeInstead = n.match(/\b(?:karanlik|koyu|gece|acik|aydinlik|gunduz|otomatik)\s+tema\w*\s+yerine\s+(.+)$/);
    var themeN = themeInstead ? themeInstead[1] : n.replace(/\b(?:karanlik|koyu|gece|acik|aydinlik|gunduz|otomatik)\s+tema(?:dan|den|tan|ten)\b/g, ' ');
    if (/\b(karanlik|koyu|gece)\s+tema\w*/.test(themeN) && /\b(gec|ac|yap|olsun|kullan|degistir|cevir)\b/.test(themeN)) return { type: 'theme', value: 'dark' };
    if (/\b(acik|aydinlik|gunduz)\s+tema\w*/.test(themeN) && /\b(gec|ac|yap|olsun|kullan|degistir|cevir)\b/.test(themeN)) return { type: 'theme', value: 'light' };
    if (/\botomatik\s+tema\w*/.test(themeN) && /\b(gec|ac|yap|olsun|kullan|degistir|cevir)\b/.test(themeN)) return { type: 'theme', value: 'auto' };
    // Sesli yanıt / sürekli dinleme ayarları
    if (/\b(sesli\s+(?:yanit|cevap|okuma)\w*)\s+(?:ac|etkinlestir|aktif\s+et|baslat)\b/.test(n)) return { type: 'setting', key: 'autoSpeak', value: true };
    if (/\b(sesli\s+(?:yanit|cevap|okuma)\w*)\s+(?:kapat|durdur|devre\s+disi)\b/.test(n) || /\bsessiz\s+mod\w*\s+(?:ac|gec)\b/.test(n)) return { type: 'setting', key: 'autoSpeak', value: false };
    if (/\b(surekli\s+dinle\w*|eller\s+serbest\w*)\s+(?:ac|etkinlestir|aktif\s+et|baslat)\b/.test(n)) return { type: 'setting', key: 'contListen', value: true };
    if (/\b(surekli\s+dinle\w*|eller\s+serbest\w*)\s+(?:kapat|durdur|devre\s+disi)\b/.test(n)) return { type: 'setting', key: 'contListen', value: false };
    // Hatırlatma / tekmil / model ayar ekranı
    if (/\b(hatirlatma|tekmil|bildirim\s+saat\w*|arz\s+saat\w*)\s+(?:ayar\w*|bolum\w*|ekran\w*)\s+(?:ac|goster|gec)\b/.test(n)) return { type: 'tab', view: 'settings', section: 'schedule' };
    if (/\b(sohbet\s+model\w*|yapay\s+zeka\s+model\w*|yerel\s+model\w*)\s+(?:ayar\w*|ekran\w*|indir\w*)\b/.test(n)) return { type: 'tab', view: 'settings', section: 'chatCard' };
    // Sekme geçişleri
    if (/\b(arsiv|pdf\s+arsiv\w*)\s+(?:sekme\w*|ekran\w*|sayfa\w*)?\s*(?:gec|ac|goster)\b/.test(n) && !/\bsor\b/.test(n)) return { type: 'tab', view: 'arsiv' };
    if (/\b(kapananlar|tamamlanan\s+isler|biten\s+isler)\s+(?:sekme\w*|ekran\w*)?\s*(?:gec|ac|goster)\b/.test(n)) return { type: 'tab', view: 'archive' };
    if (/\b(arastirma|arastir)\s+(?:sekme\w*|ekran\w*)\s*(?:gec|ac|goster)\b/.test(n)) return { type: 'tab', view: 'research' };
    if (/\b(ayarlar\w*)\s+(?:sekme\w*|ekran\w*|sayfa\w*)?\s*(?:gec|ac|goster)\b/.test(n)) return { type: 'tab', view: 'settings' };
    if (/\b(acik\s+isler|ana\s+ekran\w*|gorev\s+listesi)\s+(?:sekme\w*|ekran\w*)?\s*(?:gec|ac|don|goster)\b/.test(n)) return { type: 'tab', view: 'open' };
    if (/\b(yardim)\s+(?:sekme\w*|ekran\w*)\s*(?:gec|ac|goster)\b/.test(n)) return { type: 'tab', view: 'help' };
    // Görev öncelik değiştirme
    if ((m = n.match(/^(?:turan\s*,?\s*)?(?:(?:lutfen|simdi|hemen)\s*,?\s*)*(.{2,70}?)\s+(?:isini|gorevini|isi|gorevi)\s+acil\s+(?:yap(?:ar|abilir)?|isaretle\w*|olarak\s+isaretle\w*|olsun)\b/))) return { type: 'reprioritize', target: cleanTarget(raw, m[1]), acil: true };
    if ((m = n.match(/^(?:turan\s*,?\s*)?(?:(?:lutfen|simdi|hemen)\s*,?\s*)*(.{2,70}?)\s+(?:isini|gorevini|isi|gorevi)\s+onemli\s+(?:yap(?:ar|abilir)?|isaretle\w*|olarak\s+isaretle\w*|olsun)\b/))) return { type: 'reprioritize', target: cleanTarget(raw, m[1]), imp: true };
    if ((m = n.match(/^(?:turan\s*,?\s*)?(?:(?:lutfen|simdi|hemen)\s*,?\s*)*(.{2,70}?)\s+(?:isinin|gorevinin|isini|gorevini)\s+aciliyet\w*\s+(?:kaldir\w*|cikar\w*|al\w*)\b/))) return { type: 'reprioritize', target: cleanTarget(raw, m[1]), acil: false };
    if ((m = n.match(/^(?:turan\s*,?\s*)?(?:(?:lutfen|simdi|hemen)\s*,?\s*)*(.{2,70}?)\s+(?:isini|gorevini|isi|gorevi)\s+(?:acil\s+degil\s+yap\w*|acilden\s+cikar\w*|normal\s+yap\w*)\b/))) return { type: 'reprioritize', target: cleanTarget(raw, m[1]), acil: false };
    // Tekil görev silme (toplu silmeye asla izin verilmez)
    if ((m = n.match(/^(?:turan\s*,?\s*)?(?:(?:lutfen|simdi|hemen)\s*,?\s*)*(.{2,70}?)\s+(?:isini|gorevini|notunu|hatirlatmasini)\s+sil(?:er|ebilir)?\b/))) {
      var tg = cleanTarget(raw, m[1]);
      if (tg && !/\b(tum\w*|hepsi\w*|butun\w*|her\s+sey\w*|tamam\w*)\b/.test(fold(tg))) return { type: 'task_delete', target: tg };
    }
    return null;
  }

  /** Sohbet: serbest soru/konuşma mı? (v1.9.0: doğal konuşma destekli, uzunluk sınırı esnek) */
  function looksLikeChat(raw) {
    var n = fold(raw);
    if (!n) return false;
    if (/^(sohbet|sor|turan sor)\s*[:,]\s*\S/.test(n)) return true;
    var words = n.split(' ').length;
    if (words < 2 || words > 60) return false;
    if (/^(not al|not et|ekle|kaydet|hatirlat|araştır|arastir)\b/.test(n)) return false;
    if (/\?$/.test(n)) return true;
    if (/\b(ne|nedir|nasil|neden|niye|kim|kimdir|nerede|hangi|kac|ne zaman|anlat|acikla|oner|tavsiye|sence|yorumla|soyle|motive|moral|konusalim|sohbet|merhaba|selam|nasilsin|gunaydin|iyi aksamlar|tesekkur|sag ol)\b/.test(n)) return true;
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
      if (it.rec) return;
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
        else if (load[due]) load[due].push(brief(r));
        else later.push(brief(r));
        return;
      }
      if (r.q === 4) { later.push(brief(r)); return; }
      if (r.q === 1 || r.q === 3) {
        for (i = 0; i < 7; i++) { d = TT.addDays(today, i); if (load[d].length < cap) { put(r, d); return; } }
        later.push(brief(r)); return;
      }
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
  /** Plan özeti istemi */
  function buildPrompt(plan) {
    var first = plan.mode === 'first';
    var sys = 'Sen "Turan" adında saygılı ve doğal konuşan Türk yapay zeka asistanısın. Görev adlarını AYNEN kullanarak komutana TEK kısa cümle yaz. '
      + 'Verilen görevler dışında hiçbir şey ekleme, açıklama yapma, sayı yazma.\n'
      + (first
        ? 'Örnek: Görevler: Rapor yaz; Depo sayımı\nYanıt: Komutanım, önce rapor yaz görevine başlamanızı öneriyorum, ardından depo sayımı.\n'
          + 'Örnek: Görevler: Nöbet listesi\nYanıt: Komutanım, önce nöbet listesi görevine başlamanızı öneriyorum.'
        : 'Örnek: Görevler: Rapor yaz; Depo sayımı; Araç bakımı\nYanıt: Komutanım, planınızı arz ediyorum: önce rapor yaz, ardından depo sayımı, sonra araç bakımı.\n'
          + 'Örnek: Görevler: Nöbet listesi\nYanıt: Komutanım, planınızı arz ediyorum: yalnızca nöbet listesi var.');
    return { system: sys, user: 'Görevler: ' + planNames(plan).join('; ') + '\nYanıt:', maxTokens: 70, temp: 0.1 };
  }
  var FRAME = ('komutanım komutanımız planınızı planınız plan arz ediyorum öncelikle önce ardından sonra sonrasında daha yalnızca sadece var bugün yarın hafta haftalık '
    + 'görev görevi görevine görevler görevleri görevlerini başlamanızı başlayın başlamak öneriyorum öneririm yapılacak yapılması edilecek tamamlayın tamamlanacak bitirin '
    + 'olarak ilk son şimdi devam ediniz edin etmenizi gerekiyor emredersiniz emrinizdeyim arz ederim ilgili işi işini '
    + 'hazırlayın hazırlayınız hazırlamanızı hazırlanacak yapmanızı yapın yapınız yapılmalı kontrol tamamlamanızı').split(' ');
  function stems(text) {
    return fold(text).replace(/[^a-z0-9\s]/g, ' ').split(/\s+/).filter(function (w) { return w.length >= 4 && !/^\d+$/.test(w); }).map(function (w) { return w.slice(0, 5); });
  }
  function grounded(text, names) {
    var allow = {}; stems(FRAME.join(' ') + ' ' + names.join(' ')).forEach(function (s) { allow[s] = 1; });
    var nums = {}; (names.join(' ').match(/\d+/g) || []).forEach(function (n) { nums[n] = 1; });
    var unk = stems(text).filter(function (s) { return !allow[s]; });
    (String(text).match(/\d+/g) || []).forEach(function (n) { if (!nums[n]) unk.push(n); });
    var t = fold(text), hit = names.some(function (n) { return t.indexOf(fold(n).slice(0, 5)) >= 0; });
    if (names.length && !hit) unk.push('(görev adı yok)');
    return { ok: unk.length === 0, unknown: unk };
  }

  // ---- v1.9.0 Sohbet ön denetimi: genel bilgi kilidi (FACT_REPLY) KALDIRILDI ----
  // Yalnızca anlık canlı internet verisi gerektiren sorular 'live' döner; diğer tüm sorular doğrudan yerel yapay zekaya ('chat') gider.
  var LIVE = /\b(hava( durumu)?|yagmur|kar yag|sicaklik|derece olacak|dolar|euro|avro|sterlin|doviz|kur(u|lar)?|altin|borsa|bitcoin|kripto|faiz|enflasyon|haber|gundem|son dakika|mac(?:i|in|ta|lar\w*)?|skor|kim kazandi|puan durumu|trafik|secim|fiyat|kac lira|kac tl|deprem)\b/;
  var LIVE_STRICT = /\b(hava durumu|derece olacak|kac derece|kac lira|kac tl|son dakika|puan durumu|kim kazandi|mac skoru|kac kac|skor|trafik durumu|doviz kuru|dolar kuru|euro kuru|altin fiyat\w*|oldu mu)\b/;
  var LIVE_NOW = /\b(bugun|yarin|su an|simdi|anlik|guncel|ne kadar|fiyat\w*|kuru|kac dolar|kac euro|kac tl|kac lira|oldu mu|son dakika|kacta)\b/;
  var CONCEPTUAL = /\b(nedir|ne demek|nasil\s+(?:olusur|calisir|yagar|yapilir|hesaplanir|islenir|kurulur|gerceklesir)|neden\s+(?:olur|olusur|yagar)|hangi\s+ulke\w*|tarihce\w*|mantigi|farki|acikla\w*|anlat\w*|tanim\w*|kavram\w*|atom\w*|element\w*|kimya\w*|fizik\w*|ozellig\w*|ozellik\w*|sembol\w*)\b/;
  var LIVE_REPLY = 'Komutanım, çevrimdışı olduğum için anlık canlı verilere erişemiyorum; internet bağlantısıyla “araştır: …” diyebilirsiniz. Arz ederim.';
  var FACT_REPLY = '';
  /** 'live' | 'chat' — v1.9.2: kavramsal genel bilgi soruları ('Bitcoin nedir?', 'Deprem nasıl oluşur?') yerel modele gider; yalnız anlık canlı veri 'live' döner */
  function chatKind(raw) {
    var n = fold(raw);
    if (LIVE_STRICT.test(n)) return 'live';
    if (LIVE.test(n)) {
      if (CONCEPTUAL.test(n) && !LIVE_NOW.test(n)) return 'chat';
      return 'live';
    }
    return 'chat';
  }

  /** Canlı sistem/görev özeti (yalnızca açık görevler ve temel arayüz ayarları; Gizli Hat verisi ASLA dahil edilmez) */
  function buildContextSummary(ctx) {
    ctx = ctx || {};
    var lines = [];
    if (ctx.today) {
      var dt = 'Tarih: ' + ctx.today + (ctx.weekday ? ' (' + ctx.weekday + ')' : '') + (ctx.time ? ', Saat: ' + ctx.time + ' (TSİ)' : '');
      lines.push(dt);
    }
    var st = ctx.settings || {};
    var thMap = { dark: 'koyu', light: 'açık', auto: 'otomatik' };
    lines.push('Ayarlar: tema=' + (thMap[st.theme] || 'otomatik') + ', sesli yanıt=' + (st.autoSpeak ? 'açık' : 'kapalı') + ', sürekli dinleme=' + (st.contListen ? 'açık' : 'kapalı'));
    var items = Array.isArray(ctx.items) ? ctx.items.filter(function (i) { return i && i.status === 'open'; }) : [];
    var ranked = ctx.today ? rank(items, ctx.today) : items.map(function (it) { return { it: it, q: 2, why: '' }; });
    var urg = items.filter(function (i) { return i.prio === 'acil'; }).length;
    if (!ranked.length) {
      lines.push('Açık görevler: yok (liste boş).');
    } else {
      lines.push('Açık görevler (' + ranked.length + ' toplam, ' + urg + ' acil):');
      ranked.slice(0, 5).forEach(function (r, idx) {
        var it = r.it;
        var tags = [];
        if (it.prio === 'acil') tags.push('acil');
        if (it.imp) tags.push('önemli');
        if (it.due) tags.push('son:' + it.due);
        var txt = String(it.text || '').replace(/\s+/g, ' ').slice(0, 60);
        lines.push((idx + 1) + '. ' + txt + (tags.length ? ' [' + tags.join(', ') + ']' : ''));
      });
    }
    var out = lines.join('\n');
    return out.length > 500 ? out.slice(0, 497) + '…' : out;
  }

  /** Çok turlu konuşma geçmişini bağlam penceresine (2048 token) sığacak şekilde kırpar */
  function trimHistory(history, maxTurns, maxChars) {
    maxTurns = maxTurns || 5;
    maxChars = maxChars || 1100;
    if (!Array.isArray(history) || !history.length) return [];
    var clean = history.filter(function (m) {
      return m && (m.role === 'user' || m.role === 'assistant') && String(m.text || '').trim();
    }).map(function (m) {
      var t = String(m.text).replace(/\s+/g, ' ').trim();
      if (t.length > 260) t = t.slice(0, 257) + '…';
      return { role: m.role, text: t };
    });
    var slice = clean.slice(-(maxTurns * 2));
    var total = slice.reduce(function (acc, m) { return acc + m.text.length + 12; }, 0);
    while (slice.length > 2 && total > maxChars) {
      var drop = slice.shift();
      total -= (drop.text.length + 12);
    }
    return slice;
  }

  var CHAT_STYLES = {
    fast: {
      label: 'Hızlı',
      maxTokens: 140,
      temp: 0.25,
      prompt: 'Sen "Turan" adında net ve saygılı Türk yapay zeka asistanısın. Kullanıcıya "komutanım" diye hitap et. Söyleneni dikkatle anla; en fazla 1-2 kısa, net cümleyle doğrudan yanıt ver. Uydurma yapma.'
    },
    balanced: {
      label: 'Orta Düşünme',
      maxTokens: 280,
      temp: 0.35,
      prompt: 'Sen "Turan" adında doğal, ölçülü ve saygılı Türk yapay zeka asistanısın. Kullanıcıya "komutanım" diye hitap et. Söyleneni dikkatle ve adım adım düşünerek anla; açık, doğru, dengeli ve akıcı Türkçe ile doğrudan yanıt ver. Bilmediğin bir şeyi uydurma, dürüstçe söyle.'
    },
    social: {
      label: 'Sosyal / Sohbet',
      maxTokens: 340,
      temp: 0.52,
      prompt: 'Sen "Turan" adında sıcak, samimi ama her zaman saygılı Türk yapay zeka asistanısın. Kullanıcıya "komutanım" diye hitap et. Normal bir insan gibi içten, akıcı ve keyifli sohbet et; gerektiğinde kısa öneri ve yorumlarla konuşmayı doğal biçimde sürdür. Bilmediğin bir şeyi uydurma.'
    }
  };
  var CONV_SYS_CORE = "Sen \"Turan\" adında doğal, sıcak ve saygılı konuşan Türk yapay zeka asistanısın. Kullanıcıya \"komutanım\" diye hitap et. Söyleneni dikkatle anla; normal bir insan gibi açık, doğru ve akıcı Türkçe ile doğrudan yanıt ver. Bilmediğin bir şeyi uydurma, dürüstçe söyle.";
  var CONV_SYS_ACTION = "Eğer kullanıcı bir görev/plan/ayar değişikliği istiyorsa yanıtının EN SONUNA tek satır eylem etiketi ekle (sadece sohbet/bilgi sorusuysa etiket EKLEME):\n[[EYLEM:{\"tur\":\"gorev_ekle\",\"metin\":\"...\",\"acil\":false,\"tarih\":\"YYYY-AA-GG\"}]] | [[EYLEM:{\"tur\":\"gorev_tamamla\",\"hedef\":\"...\"}]] | [[EYLEM:{\"tur\":\"gorev_oncelik\",\"hedef\":\"...\",\"acil\":true}]]\n[[EYLEM:{\"tur\":\"plan_gun\"}]] | [[EYLEM:{\"tur\":\"plan_hafta\"}]] | [[EYLEM:{\"tur\":\"hedef_bol\",\"hedef\":\"...\"}]] | [[EYLEM:{\"tur\":\"tema\",\"deger\":\"dark|light|auto\"}]] | [[EYLEM:{\"tur\":\"ayar\",\"anahtar\":\"autoSpeak|contListen\",\"deger\":true}]] | [[EYLEM:{\"tur\":\"sekme\",\"hedef\":\"open|research|arsiv|archive|settings|help|gizli\"}]]";

  /** v1.9.1 Yalın, yüksek anlamalı çok turlu sohbet istemi (1B/3B/4B modellerde şişkinlik yok; 2048 token güvenli) */
  function buildConversationalPrompt(raw, ctx, history, style) {
    var stKey = CHAT_STYLES[style] ? style : 'balanced';
    var stCfg = CHAT_STYLES[stKey];
    var q = normalizeTranscript(raw);
    if (q.length > 500) q = q.slice(0, 500);
    var summary = buildContextSummary(ctx);
    var sysParts = [stCfg.prompt];
    if (summary) sysParts.push('Güncel durum:\n' + summary);
    if (needsActionHint(q)) sysParts.push(CONV_SYS_ACTION);
    var system = sysParts.join('\n\n');
    var histBudget = Math.max(200, 2600 - system.length - q.length - 80);
    var hist = trimHistory(history, stKey === 'fast' ? 3 : 4, Math.min(750, histBudget));
    var userParts = [];
    if (hist.length) {
      userParts.push('Önceki konuşma:');
      hist.forEach(function (m) { userParts.push((m.role === 'user' ? 'Komutan: ' : 'Turan: ') + m.text); });
      userParts.push('');
    }
    userParts.push('Komutan: ' + q);
    userParts.push('Turan:');
    return { system: system, user: userParts.join('\n'), maxTokens: stCfg.maxTokens, temp: stCfg.temp, style: stKey };
  }

  /** Geriye dönük uyumlu tek turlu sohbet istemi */
  function buildChatPrompt(raw, ctx, history, style) {
    return buildConversationalPrompt(raw, ctx, history, style);
  }

  var ALLOWED_ACTIONS = {
    gorev_ekle: 1, gorev_tamamla: 1, gorev_oncelik: 1, gorev_sil: 1,
    hatirlat: 1, plan_gun: 1, plan_hafta: 1, hedef_bol: 1,
    tema: 1, ayar: 1, sekme: 1
  };
  var ALLOWED_VIEWS = { open: 1, research: 1, arsiv: 1, archive: 1, settings: 1, help: 1, gizli: 1 };
  var ALLOWED_THEMES = { dark: 1, light: 1, auto: 1 };
  var ALLOWED_SETTINGS = { autoSpeak: 1, contListen: 1, wakeWord: 1 };

  function actionFlag(v) {
    if (typeof v === 'string') {
      var f = fold(v);
      return f === 'true' || f === 'evet' || f === '1';
    }
    return !!v;
  }

  function sanitizeAction(obj) {
    if (!obj || typeof obj !== 'object') return null;
    var tur = String(obj.tur || '').trim().toLowerCase();
    if (!ALLOWED_ACTIONS[tur]) return null;
    if (tur === 'gorev_ekle') {
      var metin = String(obj.metin || '').trim().slice(0, 140);
      if (!metin) return null;
      var tarih = typeof obj.tarih === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(obj.tarih.trim()) ? obj.tarih.trim() : '';
      return { tur: tur, metin: metin, acil: actionFlag(obj.acil), onemli: actionFlag(obj.onemli), tarih: tarih };
    }
    if (tur === 'gorev_tamamla' || tur === 'gorev_sil') {
      var h = String(obj.hedef || '').trim().slice(0, 100);
      if (!h || (tur === 'gorev_sil' && /\b(tum\w*|hepsi\w*|butun\w*|her\s+sey\w*|tamam\w*)\b/.test(fold(h)))) return null;
      return { tur: tur, hedef: h };
    }
    if (tur === 'gorev_oncelik') {
      var hp = String(obj.hedef || '').trim().slice(0, 100);
      if (!hp) return null;
      var act = { tur: tur, hedef: hp };
      if (typeof obj.acil === 'boolean') act.acil = obj.acil;
      if (typeof obj.onemli === 'boolean') act.onemli = obj.onemli;
      if (act.acil == null && act.onemli == null) act.acil = true;
      return act;
    }
    if (tur === 'hatirlat') {
      var hm = String(obj.metin || '').trim().slice(0, 140);
      var hz = String(obj.zaman || '').trim().slice(0, 80);
      if (!hm) return null;
      return { tur: tur, metin: hm, zaman: hz };
    }
    if (tur === 'plan_gun' || tur === 'plan_hafta') return { tur: tur };
    if (tur === 'hedef_bol') {
      var hb = String(obj.hedef || '').trim().slice(0, 100);
      if (!hb) return null;
      return { tur: tur, hedef: hb };
    }
    if (tur === 'tema') {
      var d = String(obj.deger || '').trim().toLowerCase();
      if (d === 'koyu' || d === 'karanlik') d = 'dark';
      if (d === 'acik' || d === 'aydinlik') d = 'light';
      if (d === 'otomatik') d = 'auto';
      return ALLOWED_THEMES[d] ? { tur: tur, deger: d } : null;
    }
    if (tur === 'ayar') {
      var k = String(obj.anahtar || '').trim();
      if (!ALLOWED_SETTINGS[k] || typeof obj.deger !== 'boolean') return null;
      return { tur: tur, anahtar: k, deger: obj.deger };
    }
    if (tur === 'sekme') {
      var v = String(obj.hedef || '').trim().toLowerCase();
      return ALLOWED_VIEWS[v] ? { tur: tur, hedef: v } : null;
    }
    return null;
  }

  /** Model çıktısından [[EYLEM:{...}]] etiketlerini güvenli biçimde ayıklar ve konuşma/ekran metninden temizler */
  function parseActionTags(rawText) {
    var s = String(rawText || '');
    var actions = [];
    var clean = s.replace(/\[\[\s*EYLEM\s*:\s*(\{[\s\S]*?\})\s*\]\]/gi, function (_, jsonStr) {
      try {
        var parsed = JSON.parse(jsonStr);
        var safe = sanitizeAction(parsed);
        if (safe) actions.push(safe);
      } catch (e) { /* bozuk JSON sessizce atlanır */ }
      return '';
    });
    // Kapanmamış veya bozuk [[EYLEM:... kalıntılarını da kullanıcıdan temizle
    clean = clean.replace(/\[\[\s*EYLEM[\s\S]*$/gi, '');
    return { text: clean.trim(), actions: actions.slice(0, 3) };
  }

  /** Doğal sohbet çıktısını temizler: eylem etiketlerini ayırır, markdown gürültüsünü temizler, sayıları korur */
  function tidyConversational(rawText) {
    // Modelin uydurduğu sonraki kullanıcı turundaki eylemler de atılır.
    var body = String(rawText || '').split(/\n\s*(?:Komutan|Soru|Kullanıcı)\s*:/i)[0];
    var parsed = parseActionTags(body);
    var t = parsed.text
      .replace(/^\s*(?:Turan|Yanıt|Asistan)\s*:\s*/i, '')
      .split(/\n\s*(?:Komutan|Soru|Kullanıcı)\s*:/i)[0]
      .replace(/\*\*|[\`#]/g, '')
      .replace(/[ \t]+/g, ' ')
      .replace(/\n{3,}/g, '\n\n')
      .trim();
    if (t.length > 720) t = t.slice(0, 720).replace(/\s+\S*$/, '') + '…';
    return { text: t, actions: parsed.actions };
  }

  /** Geriye dönük uyumlu sohbet temizleyici */
  function tidyChat(text, raw) {
    var res = tidyConversational(text);
    var t = res.text.replace(/\s*\n+\s*/g, ' ').trim();
    if (!t) return null;
    var parts = t.match(/[^.!?]+[.!?]+/g) || [t];
    if (parts.length > 1 && /\?$/.test(parts[0].trim())) parts.shift();
    t = parts.join(' ').replace(/\s+/g, ' ').trim();
    if (!t) return null;
    if (!/komutan/i.test(t)) t = 'Komutanım, ' + t.charAt(0).toLocaleLowerCase('tr-TR') + t.slice(1);
    void raw;
    return t;
  }

  function buildBreakdownPrompt(goal) {
    return { system: 'Sen "Turan" adında saygılı Türk yapay zeka asistanısın. Komutanın hedefini 3 ile 5 arasında kısa, somut, sırayla yapılacak adıma böl. '
      + 'YALNIZCA numaralı liste yaz ("1. ...", "2. ..."); her adım en çok 8 kelime, düzgün Türkçe. Başka açıklama yazma.', user: 'Hedef: ' + goal, maxTokens: 140, temp: 0.1 };
  }
  function parseSteps(text, max) {
    var out = [], seen = {};
    String(text || '').split(/\n+/).forEach(function (l) {
      var m = l.match(/^\s*(?:\d{1,2}\s*[.)]|[-*•])\s*(.+?)\s*$/); if (!m) return;
      var s = m[1].replace(/\*\*/g, '').replace(/[\`_]/g, '').replace(/\s+/g, ' ').replace(/[.;:]+$/, '').trim();
      if (s.length < 4 || s.length > 90) return;
      var k = fold(s); if (seen[k]) return; seen[k] = 1;
      out.push(s.charAt(0).toLocaleUpperCase('tr-TR') + s.slice(1));
    });
    return out.slice(0, max || 5);
  }
  function breakdownProposals(goal, steps, today) {
    return steps.map(function (s, i) { return { op: 'add', text: s, detail: 'Hedef: ' + goal, due: TT.addDays(today, i), note: label(TT.addDays(today, i), today) }; });
  }
  function tidyNarrative(text) {
    var t = String(text || '').replace(/\*\*|[\`#]/g, '').replace(/\s*\n+\s*/g, ' ').trim();
    var parts = t.match(/[^.!?]+[.!?]+/g) || (t ? [t] : []);
    t = parts.slice(0, 3).join(' ').replace(/\s+/g, ' ').trim();
    if (t.length > 360) t = t.slice(0, 360).replace(/\s+\S*$/, '') + '…';
    return t;
  }
  function describeProposals(props) {
    return props.map(function (p) { return p.op === 'add' ? '➕ ' + p.text + ' — ' + p.note : '📅 ' + p.text + ' — ' + p.note; }).join('\n');
  }
  return {
    detect: detect, detectSystemAction: detectSystemAction, normalizeTranscript: normalizeTranscript, needsActionHint: needsActionHint, looksLikeChat: looksLikeChat,
    rank: rank, planDay: planDay, planWeek: planWeek, first: first, render: render, speak: speak,
    planNames: planNames, grounded: grounded, chatKind: chatKind,
    CHAT_STYLES: CHAT_STYLES, buildContextSummary: buildContextSummary, trimHistory: trimHistory,
    buildConversationalPrompt: buildConversationalPrompt, parseActionTags: parseActionTags,
    tidyConversational: tidyConversational, buildChatPrompt: buildChatPrompt, tidyChat: tidyChat,
    LIVE_REPLY: LIVE_REPLY, FACT_REPLY: FACT_REPLY, buildPrompt: buildPrompt,
    buildBreakdownPrompt: buildBreakdownPrompt, parseSteps: parseSteps,
    breakdownProposals: breakdownProposals, tidyNarrative: tidyNarrative,
    describeProposals: describeProposals, fold: fold, label: label
  };
});
