/* v1.5.1 görev mantığı (DOM'suz, test edilebilir; Tasks.java ile aynı kurallar — ortak test vektörleri: tests/vectors/tasks.json)
 * - Son tarih sıralaması: süresi geçen → bugün → yaklaşan (2 gün) → acil → diğerleri
 * - Tekrarlayan görevler (günlük/haftalık/aylık): kapatılınca ya da dönem gelince sıradaki örnek oluşturulur
 * v1.5.2 Acil/Önemli (Eisenhower) matrisi — yalnız cihazda hesaplanır, buluta gitmez:
 * - ACİL  = Acil öncelik YA DA son tarihi geçmiş / bugün / 2 gün içinde (listedeki "Yaklaşıyor" kuralıyla aynı)
 * - ÖNEMLİ = görevdeki isteğe bağlı "imp" işareti (true/false). İşaret yoksa türetilir: Acil öncelikli ya da son tarih
 *   verilmiş görev önemli sayılır (tarih koymak işin önemli olduğunu gösterir). Eski kayıtlar değiştirilmez (göç gerekmez);
 *   alan yalnızca kullanıcı düzenleyince ya da matriste taşıyınca yazılır. */
(function (root, factory) {
  if (typeof module === 'object' && module.exports) module.exports = factory();
  else root.TuranTasks = factory();
})(typeof self !== 'undefined' ? self : this, function () {
  var SOON_DAYS = 2, RECS = { daily: 'Günlük', weekly: 'Haftalık', monthly: 'Aylık' };
  var reD = /^\d{4}-\d{2}-\d{2}$/;
  function pd(s) { var a = s.split('-'); return Date.UTC(+a[0], +a[1] - 1, +a[2]); }
  function fmt(ms) { var d = new Date(ms); return d.getUTCFullYear() + '-' + String(d.getUTCMonth() + 1).padStart(2, '0') + '-' + String(d.getUTCDate()).padStart(2, '0'); }
  function addDays(s, n) { return fmt(pd(s) + n * 86400000); }
  function daysBetween(a, b) { return Math.round((pd(b) - pd(a)) / 86400000); }
  function dim(y, m) { return new Date(Date.UTC(y, m, 0)).getUTCDate(); } // m: 1..12
  /** ISO zaman damgasının İstanbul (UTC+3) tarihi */
  function ymdOfIso(iso) { var t = Date.parse(iso); return isNaN(t) ? '' : fmt(t + 180 * 60000); }

  function nextDue(due, rec, recDay) {
    if (!reD.test(due || '')) return '';
    if (rec === 'daily') return addDays(due, 1);
    if (rec === 'weekly') return addDays(due, 7);
    if (rec === 'monthly') {
      var a = due.split('-'), y = +a[0], m = +a[1] + 1, d = recDay || +a[2];
      if (m > 12) { m = 1; y++; }
      return y + '-' + String(m).padStart(2, '0') + '-' + String(Math.min(d, dim(y, m))).padStart(2, '0');
    }
    return '';
  }
  /** 0 süresi geçti · 1 bugün · 2 yaklaşan · 3 acil · 4 diğer */
  function rank(it, today) {
    if (it.due && reD.test(it.due)) {
      if (it.due < today) return 0;
      if (it.due === today) return 1;
      if (it.due <= addDays(today, SOON_DAYS)) return 2;
    }
    return it.prio === 'acil' ? 3 : 4;
  }
  function compare(today) {
    return function (a, b) {
      return (rank(a, today) - rank(b, today)) || ((a.due || '9999') < (b.due || '9999') ? -1 : (a.due || '9999') > (b.due || '9999') ? 1 : 0) ||
        ((b.prio === 'acil') - (a.prio === 'acil')) || (a.created < b.created ? -1 : a.created > b.created ? 1 : 0);
    };
  }
  var QUADS = {
    1: { label: 'Acil ve Önemli', cmd: 'Derhal', hint: 'Bizzat ve hemen icra edin' },
    2: { label: 'Önemli', cmd: 'Planla', hint: 'Zamanını belirleyin' },
    3: { label: 'Acil', cmd: 'Devret / Hızlı bitir', hint: 'Devredin ya da çabuk kapatın' },
    4: { label: 'Ne acil ne önemli', cmd: 'Sonraya', hint: 'Ertelenebilir' }
  };
  function isUrgent(it, today) { return it.prio === 'acil' || (reD.test(it.due || '') && it.due <= addDays(today, SOON_DAYS)); }
  function isImportant(it) { if (it.imp === true || it.imp === false) return it.imp; return it.prio === 'acil' || reD.test(it.due || ''); }
  /** 1 Acil+Önemli · 2 Önemli · 3 Acil · 4 ikisi de değil */
  function quadrant(it, today) { var u = isUrgent(it, today), i = isImportant(it); return u && i ? 1 : i ? 2 : u ? 3 : 4; }
  /** Açık görevler kadranlara (her kadran listedeki sırayla) */
  function matrix(items, today) {
    var q = { 1: [], 2: [], 3: [], 4: [] };
    sortOpen(items, today).forEach(function (it) { q[quadrant(it, today)].push(it); });
    return q;
  }
  /**
   * Görevi kadrana taşır: önemlilik açıkça yazılır (imp), aciliyet Acil önceliğiyle ayarlanır.
   * Son tarihi yakın/geçmiş görev acil sayılmaya devam eder (tarih sessizce değiştirilmez) → dueLock=true, ok=false.
   */
  function moveTo(it, q, today) {
    q = +q; if (!QUADS[q]) return { ok: false, quad: quadrant(it, today), dueLock: false };
    it.imp = q === 1 || q === 2;
    var wantU = q === 1 || q === 3;
    if (wantU) { if (!isUrgent(it, today)) it.prio = 'acil'; }
    else if (it.prio === 'acil') it.prio = '';
    var got = quadrant(it, today);
    return { ok: got === q, quad: got, dueLock: !wantU && isUrgent(it, today) };
  }
  function sortOpen(items, today) { return items.filter(function (i) { return i.status === 'open'; }).sort(compare(today)); }
  /** Süresi geçen / bugün / yaklaşan açık görevler (sabah arzının başı) */
  function dueSoon(items, today) { return sortOpen(items, today).filter(function (i) { return rank(i, today) <= 2; }); }

  /** Tekrarlayan görevleri ileri sarar; yeni örnekleri döndürür (eski örnek recSpawned=true olur). */
  function roll(items, today, newId, nowIso) {
    var out = [];
    items.slice().forEach(function (it) {
      if (!RECS[it.rec] || it.recSpawned || !reD.test(it.due || '')) return;
      var next = '';
      if (it.status === 'done') {
        next = nextDue(it.due, it.rec, it.recDay);
        while (next < today) next = nextDue(next, it.rec, it.recDay);
      } else if (it.status === 'open') {
        var n1 = nextDue(it.due, it.rec, it.recDay);
        if (n1 > today) return;
        next = n1; var nn;
        while ((nn = nextDue(next, it.rec, it.recDay)) <= today) next = nn;
      } else return; // "takibe gerek yok" tekrarı durdurur
      it.recSpawned = true;
      var n = { id: newId(), text: it.text, created: nowIso, status: 'open', closed: null, due: next, rec: it.rec, series: it.series || it.id };
      if (it.recDay) n.recDay = it.recDay;
      if (it.prio) n.prio = it.prio;
      if (it.imp === true || it.imp === false) n.imp = it.imp;
      if (it.detail) n.detail = it.detail;
      if (it.remindAt) { var t = Date.parse(it.remindAt); if (!isNaN(t)) { n.remindAt = new Date(t + daysBetween(it.due, next) * 86400000).toISOString(); n.remindFired = false; } }
      items.push(n); out.push(n);
    });
    return out;
  }
  return { RECS: RECS, SOON_DAYS: SOON_DAYS, nextDue: nextDue, rank: rank, compare: compare, sortOpen: sortOpen, dueSoon: dueSoon, roll: roll, ymdOfIso: ymdOfIso, addDays: addDays,
    QUADS: QUADS, isUrgent: isUrgent, isImportant: isImportant, quadrant: quadrant, matrix: matrix, moveTo: moveTo };
});
