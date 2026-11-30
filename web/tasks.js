/* v1.5.1 görev mantığı (DOM'suz, test edilebilir; Tasks.java ile aynı kurallar — ortak test vektörleri: tests/vectors/tasks.json)
 * - Son tarih sıralaması: süresi geçen → bugün → yaklaşan (2 gün) → acil → diğerleri
 * - Tekrarlayan görevler (günlük/haftalık/aylık): kapatılınca ya da dönem gelince sıradaki örnek oluşturulur */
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
      if (it.detail) n.detail = it.detail;
      if (it.remindAt) { var t = Date.parse(it.remindAt); if (!isNaN(t)) { n.remindAt = new Date(t + daysBetween(it.due, next) * 86400000).toISOString(); n.remindFired = false; } }
      items.push(n); out.push(n);
    });
    return out;
  }
  return { RECS: RECS, SOON_DAYS: SOON_DAYS, nextDue: nextDue, rank: rank, compare: compare, sortOpen: sortOpen, dueSoon: dueSoon, roll: roll, ymdOfIso: ymdOfIso, addDays: addDays };
});
