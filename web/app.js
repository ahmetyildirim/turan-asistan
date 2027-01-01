/* Turan Asistan – uygulama */
(function () {
  'use strict';
  var KEY = 'eet-state-v1';
  var pending = []; // henüz bir işe bağlanmamış ekler (state.pending ile kalıcı)
  var N = window.TuranNative || null; // Android uygulaması içindeyse yerel köprü
  if (N) document.documentElement.classList.add('native');
  // Linux masaüstü (Electron) sürümü: preload yalnız {platform, version} verir; Android köprüsü yoktur
  var D = (!N && window.TuranDesktop) || null;
  if (D) document.documentElement.classList.add('desktop');
  var NA = D ? 'Linux sürümünde desteklenmiyor' : 'Android uygulamasında çalışır';
  var $ = function (id) { return document.getElementById(id); };

  function uid() { return Date.now().toString(36) + Math.random().toString(36).slice(2, 7); }
  function clone(o) { return JSON.parse(JSON.stringify(o)); }

  // ---------- Durum ----------
  var state;
  function load() {
    var raw = null;
    if (N) { try { raw = N.getState() || null; } catch (e) {} }
    if (!raw) { try { raw = localStorage.getItem(KEY); } catch (e) {} }
    if (raw) { try { state = JSON.parse(raw); } catch (e) { state = null; } }
    if (!state) {
      // v1.8.2: ilk açılış TAMAMEN BOŞ — örnek/hazır iş yok (yalnız kayıtlı durum yoksa; yükseltmede kayıtlı durum aynen kullanılır)
      state = { version: 1, items: [], settings: { schedule: clone(Sched.DEFAULT_SCHEDULE), autoSpeak: false, speechRate: 1, wakeWord: false }, lastShown: {} };
      save();
    }
    state.settings = state.settings || {};
    state.settings.schedule = state.settings.schedule || clone(Sched.DEFAULT_SCHEDULE);
    if (state.settings.speechRate == null || state.settings.speechRate === '') state.settings.speechRate = 1;
    if (state.settings.wakeWord == null) state.settings.wakeWord = false;
    if (state.settings.naturalChat == null) state.settings.naturalChat = true;
    if (!state.settings.chatStyle || !{ fast: 1, balanced: 1, social: 1 }[state.settings.chatStyle]) state.settings.chatStyle = 'balanced';
    if (typeof syncChatStyleBars === 'function') syncChatStyleBars();
    state.lastShown = state.lastShown || {};
    state.attachments = state.attachments || {};
    pending = (state.pending || []).slice();
  }
  // Hiçbir işe bağlı olmayan ekleri sil (yalnızca açılışta; geri alma güvenli kalsın)
  function cleanupOrphans() {
    if (!N) return;
    var used = {};
    state.items.forEach(function (i) { (i.att || []).forEach(function (a) { used[a] = 1; }); });
    (state.pending || []).forEach(function (a) { used[a] = 1; });
    var changed = false;
    Object.keys(state.attachments).forEach(function (id) {
      if (!used[id]) { try { N.deleteAtt(id); } catch (e) {} delete state.attachments[id]; changed = true; }
    });
    if (changed) save();
  }
  // v1.5.1: tekrarlayan görevler — kapatılan ya da dönemi gelen görevin sıradaki örneği
  function rollRec() {
    if (!window.TuranTasks) return [];
    return TuranTasks.roll(state.items, Sched.ymd(Sched.istParts()), uid, new Date().toISOString());
  }
  function save() {
    rollRec();
    if (typeof pending !== 'undefined') state.pending = pending.slice();
    var json = JSON.stringify(state);
    if (N) { try { N.setState(json); } catch (e) { alert('Kayıt yapılamadı: ' + e.message); } }
    try { localStorage.setItem(KEY, json); } catch (e) { if (!N) alert('Kayıt yapılamadı: ' + e.message); }
    if (!N) mirror();
  }
  // Yerel taraf (bildirimden not alma, alarm kaydı) durumu değiştirmiş olabilir: her işlemden önce tazele
  function refresh() {
    if (!N) return;
    try { var raw = N.getState(); if (raw) { var s2 = JSON.parse(raw); if (s2 && Array.isArray(s2.items)) { state = s2; state.lastShown = state.lastShown || {}; state.attachments = state.attachments || {}; pending = (state.pending || []).slice(); } } } catch (e) {}
  }
  // Service worker'ın okuyabilmesi için Cache Storage'a kopya
  function mirror() {
    if (!('caches' in window)) return;
    caches.open('eet-data').then(function (c) {
      return c.put('./__state.json', new Response(JSON.stringify(state), { headers: { 'Content-Type': 'application/json' } }));
    }).catch(function () {});
    scheduleTriggers();
  }

  // ---------- Yardımcılar ----------
  function esc(s) { return String(s).replace(/[&<>"']/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]; }); }
  var toastTimer, undoFn;
  function toast(msg, undo) {
    $('toastText').textContent = msg;
    undoFn = undo || null;
    $('toastUndo').classList.toggle('hidden', !undo);
    $('toast').classList.remove('hidden');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { $('toast').classList.add('hidden'); undoFn = null; }, undo ? 6000 : 2500);
  }
  $('toastUndo').onclick = function () { if (undoFn) undoFn(); $('toast').classList.add('hidden'); undoFn = null; };

  // ---------- Görünümler ----------
  function show(view) {
    document.querySelectorAll('.view').forEach(function (v) { v.classList.toggle('active', v.id === 'view-' + view); });
    document.querySelectorAll('.tabs button').forEach(function (b) { b.classList.toggle('active', b.dataset.view === view); });
    window.scrollTo(0, 0);
  }
  document.querySelectorAll('.tabs button').forEach(function (b) { b.onclick = function () { show(b.dataset.view); }; });

  // ---------- Arama / filtre ----------
  var filt = 'all';
  function norm(t) { return String(t || '').toLocaleLowerCase('tr-TR').replace(/ı/g, 'i').replace(/\u0307/g, '').replace(/ş/g, 's').replace(/ğ/g, 'g').replace(/ü/g, 'u').replace(/ö/g, 'o').replace(/ç/g, 'c'); }
  function matches(it, q) {
    if (!q) return true;
    var hay = norm(it.text + ' ' + (it.att || []).map(function (a) { return state.attachments[a] ? state.attachments[a].name : ''; }).join(' '));
    return norm(q).split(/\s+/).every(function (w) { return !w || hay.indexOf(w) >= 0; });
  }
  function passFilter(it) {
    if (filt === 'acil') return it.prio === 'acil';
    if (filt === 'due') return !!it.due;
    if (filt === 'rem') return !!it.remindAt && !it.remindFired;
    if (filt === 'att') return (it.att || []).length > 0;
    if (filt === 'rec') return !!it.rec;
    return true;
  }
  $('filters').onclick = function (e) {
    var b = e.target.closest('button[data-f]'); if (!b) return;
    filt = b.dataset.f;
    [].forEach.call(this.querySelectorAll('button'), function (x) { x.classList.toggle('on', x === b); });
    render();
  };
  $('q').oninput = render; $('qa').oninput = render;
  function fmtDT(iso) {
    return new Intl.DateTimeFormat('tr-TR', { timeZone: Sched.TZ, day: 'numeric', month: 'short', weekday: 'short', hour: '2-digit', minute: '2-digit' }).format(new Date(iso));
  }
  function badges(i) {
    var h = '';
    if (i.prio === 'acil') h += '<span class="tag acil">ACİL</span>';
    if (i.imp === true) h += '<span class="tag imp">⭐ Önemli</span>';
    var d = Sched.dueInfo(i);
    var rk = d && window.TuranTasks ? TuranTasks.rank(i, Sched.ymd(Sched.istParts())) : 9;
    if (d) h += '<span class="tag ' + (d.over ? 'over' : d.today ? 'today' : rk === 2 ? 'soon' : 'due') + '">📅 ' + (d.over ? 'Süresi geçti: ' : d.today ? 'Bugün: ' : rk === 2 ? 'Yaklaşıyor: ' : 'Son: ') + esc(d.text) + '</span>';
    if (i.rec && window.TuranTasks && TuranTasks.RECS[i.rec]) h += '<span class="tag rec">🔁 ' + TuranTasks.RECS[i.rec] + '</span>';
    if (i.remindAt && !i.remindFired && i.status === 'open') h += '<span class="tag rem">⏰ ' + esc(fmtDT(i.remindAt)) + '</span>';
    return h ? '<div class="badges">' + h + '</div>' : '';
  }

  function render() {
    var allOpen = state.items.filter(function (i) { return i.status === 'open'; });
    var urg = allOpen.filter(function (i) { return i.prio === 'acil'; }).length;
    var q = $('q').value.trim(), qa = $('qa').value.trim();
    var open = allOpen.filter(function (i) { return matches(i, q) && passFilter(i); })
      .sort(window.TuranTasks ? TuranTasks.compare(Sched.ymd(Sched.istParts())) : function (a, b) { return ((b.prio === 'acil') - (a.prio === 'acil')) || (a.created < b.created ? -1 : 1); });
    var allArch = state.items.filter(function (i) { return i.status !== 'open'; });
    var arch = allArch.filter(function (i) { return matches(i, qa); }).sort(function (a, b) { return (b.closed || '') < (a.closed || '') ? -1 : 1; });
    $('openCount').textContent = allOpen.length;
    $('urgCount').textContent = urg + ' acil'; $('urgCount').classList.toggle('hidden', !urg);
    $('archCount').textContent = allArch.length;
    $('openEmpty').classList.toggle('hidden', allOpen.length > 0);
    $('openNoMatch').classList.toggle('hidden', !allOpen.length || open.length > 0);
    $('archEmpty').classList.toggle('hidden', arch.length > 0);
    $('openList').innerHTML = open.map(function (i) {
      return '<li class="item' + (i.prio === 'acil' ? ' acil' : '') + '" data-id="' + i.id + '"><div class="t">' + esc(i.text) + '</div>' + (i.detail ? '<div class="d det">' + esc(i.detail) + '</div>' : '') + badges(i) +
        '<div class="d">' + Sched.fmtDate(i.created) + ' tarihinde eklendi</div>' + chipsHTML(i.att, i.id) +
        '<div class="b"><button class="ok" data-act="done">✔ Tamamlandı</button>' +
        '<button data-act="dropped">Takibe gerek yok</button>' +
        '<button class="edit" data-act="more" aria-label="Diğer işlemler">⋯</button></div></li>';
    }).join('');
    $('archList').innerHTML = arch.map(function (i) {
      return '<li class="item" data-id="' + i.id + '"><div class="t">' + esc(i.text) +
        (i.status === 'done' ? '<span class="tag done">Tamamlandı</span>' : '<span class="tag dropped">Takibe gerek yok</span>') + '</div>' +
        '<div class="d">Eklendi: ' + Sched.fmtDate(i.created) + (i.closed ? ' · Kapandı: ' + Sched.fmtDate(i.closed) : '') + '</div>' + chipsHTML(i.att, i.id) +
        '<div class="b"><button data-act="restore">↩ Geri yükle</button><button class="edit" data-act="delete" aria-label="Kalıcı sil">🗑</button></div></li>';
    }).join('');
    renderMatrix(open);
    renderPending();
    renderNext();
  }
  // ---------- v1.5.2 Acil/Önemli (Eisenhower) matrisi — yalnız cihazda; buluta gönderilmez ----------
  function taskView() { return (state.settings && state.settings.taskView) === 'matrix' && window.TuranTasks ? 'matrix' : 'list'; }
  function todayYmd() { return Sched.ymd(Sched.istParts()); }
  function renderMatrix(open) {
    var mx = taskView() === 'matrix';
    $('openList').classList.toggle('hidden', mx); $('matrix').classList.toggle('hidden', !mx); $('matrixNote').classList.toggle('hidden', !mx);
    [].forEach.call($('viewSeg').querySelectorAll('button'), function (b) { b.classList.toggle('on', b.dataset.v === (mx ? 'matrix' : 'list')); b.setAttribute('aria-selected', b.dataset.v === (mx ? 'matrix' : 'list')); });
    if (!mx) { $('matrix').innerHTML = ''; return; }
    var today = todayYmd(), M = TuranTasks.matrix(open, today);
    $('matrix').innerHTML = [1, 2, 3, 4].map(function (q) {
      var Q = TuranTasks.QUADS[q];
      return '<div class="quad q' + q + '" data-q="' + q + '"><div class="qh"><b>' + q + ') ' + esc(Q.label) + ' — ' + esc(Q.cmd) + '</b><span class="pill">' + M[q].length + '</span></div>' +
        '<div class="qs">' + esc(Q.hint) + '</div><ul>' + (M[q].length ? M[q].map(function (i) {
          var d = Sched.dueInfo(i), sub = [];
          if (i.prio === 'acil') sub.push('Acil'); if (d) sub.push((d.over ? 'Süresi geçti ' : d.today ? 'Bugün ' : '') + d.text); if (i.imp === true) sub.push('⭐');
          return '<li class="mi" draggable="true" data-id="' + esc(i.id) + '"><button type="button" class="mt" data-act="open">' + esc(i.text) + (sub.length ? '<small>' + esc(sub.join(' · ')) + '</small>' : '') + '</button>' +
            '<button type="button" class="mv" data-act="move" aria-label="Kadran değiştir">⇄</button></li>';
        }).join('') : '<li class="qe">Boş</li>') + '</ul></div>';
    }).join('');
  }
  function setTaskView(v) { state.settings.taskView = v === 'matrix' ? 'matrix' : 'list'; save(); render(); }
  $('viewSeg').onclick = function (e) { var b = e.target.closest('button[data-v]'); if (b) { refresh(); setTaskView(b.dataset.v); } };
  function moveTask(id, q) {
    refresh(); var x = find(id); if (!x || x.status !== 'open') { render(); return; }
    var before = clone(x), Q = TuranTasks.QUADS[q], r = TuranTasks.moveTo(x, q, todayYmd());
    if (JSON.stringify(before) === JSON.stringify(x)) { toast('Komutanım, görev zaten bu kadranda.'); return; }
    save(); render();
    toast(r.ok ? 'Emredersiniz komutanım: “' + x.text + '” → ' + q + ') ' + Q.label + ' — ' + Q.cmd + '.'
      : 'Komutanım, son tarihi ' + (x.due < todayYmd() ? 'geçmiş' : 'yakın') + ' olduğu için acil sayılıyor (' + TuranTasks.QUADS[r.quad].label + '). Son tarihi değiştirmek için göreve dokunun.',
      function () { revert(before); });
  }
  $('matrix').onclick = function (e) {
    var b = e.target.closest('button[data-act]'); if (!b) return;
    refresh(); var li = b.closest('.mi'), it = li && find(li.dataset.id); if (!it) { render(); return; }
    if (b.dataset.act === 'open') { startEdit(it); return; }
    var cur = TuranTasks.quadrant(it, todayYmd());
    sheet('Kadran değiştir: ' + it.text, [1, 2, 3, 4].map(function (q) {
      var Q = TuranTasks.QUADS[q];
      return { label: (q === cur ? '✓ ' : '') + q + ') ' + Q.label + ' — ' + Q.cmd, fn: function () { moveTask(it.id, q); } };
    }));
  };
  // Masaüstü (fare): sürükle-bırak ile kadran değiştir
  $('matrix').addEventListener('dragstart', function (e) { var li = e.target.closest && e.target.closest('.mi'); if (li) { e.dataTransfer.setData('text/plain', li.dataset.id); e.dataTransfer.effectAllowed = 'move'; } });
  $('matrix').addEventListener('dragover', function (e) { var q = e.target.closest && e.target.closest('.quad'); if (q) { e.preventDefault(); [].forEach.call(this.querySelectorAll('.quad'), function (x) { x.classList.toggle('over', x === q); }); } });
  $('matrix').addEventListener('dragleave', function (e) { if (!this.contains(e.relatedTarget)) [].forEach.call(this.querySelectorAll('.quad'), function (x) { x.classList.remove('over'); }); });
  $('matrix').addEventListener('drop', function (e) {
    var q = e.target.closest && e.target.closest('.quad'); [].forEach.call(this.querySelectorAll('.quad'), function (x) { x.classList.remove('over'); });
    if (!q) return; e.preventDefault(); var id = e.dataTransfer.getData('text/plain'); if (id) moveTask(id, +q.dataset.q);
  });
  function matrixSummary() {
    var M = TuranTasks.matrix(state.items, todayYmd());
    return [1, 2, 3, 4].map(function (q) { return TuranTasks.QUADS[q].cmd.split(' / ')[0] + ' ' + M[q].length; }).join(', ');
  }
  function attIcon(m) { return /^image\//.test(m) ? '🖼️' : /pdf/.test(m) ? '📕' : /word|docx/.test(m) ? '📘' : /^text\//.test(m) ? '📄' : '📎'; }
  function chipsHTML(ids, owner) {
    ids = (ids || []).filter(function (a) { return state.attachments[a]; });
    if (!ids.length) return '';
    return '<div class="atts">' + ids.map(function (a) {
      var m = state.attachments[a];
      return '<button type="button" class="chip" data-att="' + esc(a) + '" data-owner="' + esc(owner) + '">' + attIcon(m.mime) + '<span>' + esc(m.name) + '</span></button>';
    }).join('') + '</div>';
  }
  function renderPending() {
    var el = $('pendingAtts'); if (!el) return;
    pending = pending.filter(function (a) { return state.attachments[a]; });
    el.innerHTML = pending.length ? chipsHTML(pending, 'pending').replace(/^<div class="atts">|<\/div>$/g, '') : '';
  }
  function renderNext() {
    var n = Sched.upcoming(state.settings.schedule, 8)[0];
    if (!n) { $('nextInfo').textContent = 'Program kapalı'; return; }
    var d = new Intl.DateTimeFormat('tr-TR', { timeZone: Sched.TZ, weekday: 'short', hour: '2-digit', minute: '2-digit' }).format(new Date(n.at));
    $('nextInfo').textContent = 'Sıradaki: ' + d + ' · ' + (n.type === 'arz' ? 'arz' : 'not alma');
  }

  function find(id) { return state.items.filter(function (i) { return i.id === id; })[0]; }
  // Geri al: görevi anlık görüntüsüne birebir döndürür (sonradan eklenen alanlar — ör. prio, imp — da silinir)
  function revert(before) {
    refresh(); var cur = find(before.id);
    if (cur) { Object.keys(cur).forEach(function (k) { if (!(k in before)) delete cur[k]; }); Object.assign(cur, before); } else state.items.push(before);
    save(); render();
  }
  function onListClick(e) {
    var chip = e.target.closest('.chip'); if (chip) { chipMenu(chip.dataset.att, chip.dataset.owner); return; }
    var btn = e.target.closest('button[data-act]'); if (!btn) return;
    refresh();
    var li = btn.closest('.item'), it = find(li.dataset.id); if (!it) { render(); return; }
    var act = btn.dataset.act, before = clone(it);
    if (act === 'done' || act === 'dropped') {
      it.status = act; it.closed = new Date().toISOString(); save(); render();
      toast(act === 'done' ? 'Emredersiniz komutanım, tamamlandı olarak kapatıldı.' : 'Emredersiniz komutanım, takipten çıkarıldı.',
        function () { revert(before); });
    } else if (act === 'restore') {
      it.status = 'open'; it.closed = null; save(); render();
      toast('Emredersiniz komutanım, konu yeniden takipte.', function () { revert(before); });
    } else if (act === 'delete') {
      if (!confirm('"' + it.text + '" kalıcı olarak silinsin mi?')) return;
      state.items = state.items.filter(function (x) { return x !== it; }); save(); render();
      toast('Kalıcı olarak silindi.', function () { revert(before); });
    } else if (act === 'more') {
      var opts = [{ label: '✎ Düzenle · öncelik · son tarih · hatırlatma', fn: function () { startEdit(it); } },
        { label: it.prio === 'acil' ? '⬇ Normal önceliğe al' : '🔺 Acil olarak işaretle', fn: function () { refresh(); var x = find(it.id); if (x) { x.prio = x.prio === 'acil' ? '' : 'acil'; save(); render(); toast('Emredersiniz komutanım.'); } } },
        { label: '⏰ 1 saat sonra hatırlat', fn: function () { refresh(); var x = find(it.id); if (x) { x.remindAt = new Date(Date.now() + 3600000).toISOString(); x.remindFired = false; save(); render(); toast('Emredersiniz komutanım, ' + fmtDT(x.remindAt) + ' hatırlatacağım.'); } } }];
      if (N) opts.push(
        { label: '📷 Fotoğraf çek ve ekle', fn: function () { N.takePhoto(it.id); } },
        { label: '🖼️ Galeriden ekle', fn: function () { N.pickFiles(it.id, 'gallery'); } },
        { label: '📎 Dosya ekle (PDF, Word, TXT…)', fn: function () { N.pickFiles(it.id, 'file'); } },
        { label: '↗ Paylaş (konu ve ekleri)', fn: function () { shareItem(it); } });
      sheet(it.text, opts);
    } else if (act === 'edit') {
      editing = it.id; $('editInput').value = it.text; $('editModal').classList.remove('hidden'); $('editInput').focus();
    }
  }
  $('openList').onclick = onListClick;
  $('archList').onclick = onListClick;

  // İstanbul yerel saat <-> ISO
  function istLocal(iso) {
    if (!iso) return '';
    var p = Sched.istParts(new Date(iso));
    return Sched.ymd(p) + 'T' + String(p.h).padStart(2, '0') + ':' + String(p.min).padStart(2, '0');
  }
  function fromIstLocal(v) { return v ? new Date(v + ':00+03:00').toISOString() : ''; }
  function startEdit(it) {
    editing = it.id; $('editInput').value = it.text;
    $('editPrio').value = it.prio || ''; $('editDue').value = it.due || '';
    $('editRec').value = it.rec || ''; $('editDetail').value = it.detail || '';
    $('editImp').value = it.imp === true ? '1' : it.imp === false ? '0' : '';
    $('editRem').value = it.remindAt && !it.remindFired ? istLocal(it.remindAt) : '';
    $('editModal').classList.remove('hidden'); $('editInput').focus();
  }
  $('remQuick').onclick = function (e) {
    var b = e.target.closest('button[data-q]'); if (!b) return;
    if (b.dataset.q === 'clear') $('editRem').value = '';
    else if (b.dataset.q === '60') $('editRem').value = istLocal(new Date(Date.now() + 3600000).toISOString());
    else { var p = Sched.istParts(new Date(Date.now() + 86400000)); $('editRem').value = Sched.ymd(p) + 'T09:00'; }
  };
  var editing = null;
  $('editForm').onsubmit = function (e) {
    e.preventDefault();
    var v = $('editInput').value.trim();
    refresh(); var it = editing && find(editing);
    var r = fromIstLocal($('editRem').value);
    if (it && v) {
      it.text = v; it.prio = $('editPrio').value; it.due = $('editDue').value || '';
      it.detail = $('editDetail').value.trim();
      var iv = $('editImp').value; if (iv === '1') it.imp = true; else if (iv === '0') it.imp = false; else delete it.imp;
      var rec = $('editRec').value;
      if (rec) { if (!it.due) it.due = Sched.ymd(Sched.istParts()); it.rec = rec; it.recDay = +it.due.slice(8, 10); it.recSpawned = false; }
      else { delete it.rec; delete it.recDay; }
      var prev = it.remindAt && !it.remindFired ? istLocal(it.remindAt) : '';
      if ($('editRem').value !== prev) { it.remindAt = r; it.remindFired = false; }
      save(); render();
      toast('Emredersiniz komutanım.' + ($('editRem').value !== prev && r ? ' ' + fmtDT(r) + ' hatırlatacağım.' : ''));
    }
    editing = null; $('editModal').classList.add('hidden');
  };
  $('btnEditCancel').onclick = function () { editing = null; $('editModal').classList.add('hidden'); };

  // ---------- Not alma ----------
  $('addForm').onsubmit = function (e) {
    e.preventDefault();
    var v = $('addInput').value.trim();
    refresh(); renderPending();
    if (!v && pending.length) v = pending.map(function (a) { return state.attachments[a].name.replace(/\.[^.]+$/, ''); }).join(', ');
    if (!v) { $('addInput').focus(); return; }
    var it = { id: uid(), text: v, created: new Date().toISOString(), status: 'open', closed: null };
    if (pending.length) { it.att = pending.slice(); pending = []; }
    state.items.push(it); save(); render();
    $('addInput').value = '';
    $('banner').classList.add('hidden');
    toast('Emredersiniz komutanım.', function () { refresh(); state.items = state.items.filter(function (x) { return x.id !== it.id; }); save(); render(); });
  };
  function openNotAlma() {
    show('open');
    $('banner').textContent = Sched.NOT_TEXT;
    $('banner').classList.remove('hidden');
    setTimeout(function () { $('addInput').focus(); }, 50);
  }

  // Sesle not alma: yalnız uygulama içi çevrimdışı STT (Google / Web Speech yok)
  window.__turanHeard = function (t) {
    if (!t) return; t = t.charAt(0).toLocaleUpperCase('tr-TR') + t.slice(1);
    $('addInput').value = ($('addInput').value ? $('addInput').value + ' ' : '') + t; $('addInput').focus();
  };
  window.__turanVoice = function (t) { window.__turanHeard(t); };
  if (N) {
    $('micBtn').classList.remove('hidden');
    $('micBtn').onclick = function () { N.listen(); };
  } else if (window.TuranVoice && window.TuranVoice.listen) {
    $('micBtn').classList.remove('hidden');
    $('micBtn').onclick = function () { window.TuranVoice.listen('note'); };
  }

  // ---------- Arz ----------
  function arzHTML() {
    var g = Sched.arzGroups(state.items);
    if (!g.length) return '<p>Emir eri Turan, tekmil veriyorum. Komutanım, takipte açık iş bulunmuyor. Arz ederim.</p>';
    return '<p>' + Sched.ARZ_HEAD + '</p>' + g.map(function (x) {
      return '<p><b>' + (x.soon ? x.date + ':' : x.date + ' tarihli:') + '</b></p><ul>' + x.items.map(function (t) { return '<li>' + esc(t) + '</li>'; }).join('') + '</ul>';
    }).join('') + '<p>' + Sched.ARZ_TAIL + '</p>';
  }
  function openArz(auto) {
    $('arzText').innerHTML = arzHTML();
    $('arzModal').classList.remove('hidden');
    if (auto && state.settings.autoSpeak) speak();
  }
  $('btnArz').onclick = function () { openArz(false); };
  $('btnArzOk').onclick = function () { $('arzModal').classList.add('hidden'); if (N) N.stopSpeak(); else if (window.TuranVoice && window.TuranVoice.stop) window.TuranVoice.stop(); };
  function speak() {
    say(Sched.arzPlain(state.items).replace(/•/g, '') || 'Emir eri Turan, tekmil veriyorum. Komutanım, takipte açık iş bulunmuyor. Arz ederim.');
  }
  $('btnSpeak').onclick = speak;

  // ---------- Bildirimler ----------
  function notify(type) {
    if (!('Notification' in window) || Notification.permission !== 'granted') return;
    var title = type === 'arz' ? 'Turan Asistan – Arz' : 'Turan Asistan – Not alma';
    var body = type === 'arz' ? Sched.arzPlain(state.items) : Sched.NOT_TEXT;
    var opts = { body: body, tag: type, icon: 'icons/icon-192.png', badge: 'icons/icon-192.png', data: { url: './index.html?view=' + type } };
    if (navigator.serviceWorker && navigator.serviceWorker.controller) {
      navigator.serviceWorker.ready.then(function (r) { r.showNotification(title, opts); });
    } else { try { new Notification(title, opts); } catch (e) {} }
  }
  // Saati gelmiş ve bugün gösterilmemiş slotları gösterir (açıkken + açılışta telafi)
  function checkDue(isOpening) {
    refresh();
    if (rollRec().length) { save(); render(); }
    var now = Date.now(), p = Sched.istParts(new Date(now)), changed = false;
    Sched.slotsForDay(state.settings.schedule, p).forEach(function (s) {
      if (now < s.at || state.lastShown[s.type] === s.day) return;
      state.lastShown[s.type] = s.day; changed = true;
      if (s.type === 'arz') {
        if (!Sched.arzGroups(state.items).length) return; // açık iş yoksa rahatsız etme
        if (document.visibilityState !== 'visible') notify('arz');
        openArz(true);
      } else {
        if (document.visibilityState !== 'visible') notify('not');
        openNotAlma();
      }
    });
    // Web sürümünde tek seferlik hatırlatmalar (Android'de yerel alarm gösterir)
    if (!N) state.items.forEach(function (it) {
      if (it.status !== 'open' || !it.remindAt || it.remindFired || Date.parse(it.remindAt) > now) return;
      it.remindFired = true; changed = true;
      if ('Notification' in window && Notification.permission === 'granted') { try { new Notification('Turan Asistan – Hatırlatma', { body: Sched.itemLine(it), icon: 'icons/icon-192.png' }); } catch (e) {} }
      toast('⏰ Hatırlatma: ' + it.text);
    });
    if (changed) { save(); render(); }
  }

  // Notification Triggers (yalnızca destekleyen tarayıcılarda; çoğu desteklemez)
  function scheduleTriggers() {
    if (N || !('Notification' in window) || !('showTrigger' in Notification.prototype) || typeof TimestampTrigger === 'undefined') return;
    if (Notification.permission !== 'granted' || !navigator.serviceWorker) return;
    navigator.serviceWorker.ready.then(function (reg) {
      return reg.getNotifications({ includeTriggered: true }).then(function (list) {
        list.forEach(function (n) { if (/^sched-/.test(n.tag)) n.close(); });
        Sched.upcoming(state.settings.schedule, 7).forEach(function (s) {
          var body = s.type === 'arz' ? Sched.arzPlain(state.items) : Sched.NOT_TEXT;
          if (!body) return;
          reg.showNotification(s.type === 'arz' ? 'Turan Asistan – Arz' : 'Turan Asistan – Not alma', {
            body: body, tag: 'sched-' + s.type + '-' + s.day, icon: 'icons/icon-192.png',
            showTrigger: new TimestampTrigger(s.at), data: { url: './index.html?view=' + s.type } });
        });
      });
    }).catch(function () {});
  }
  function registerPeriodic() {
    if (!navigator.serviceWorker) return;
    navigator.serviceWorker.ready.then(function (reg) {
      if (!reg.periodicSync) return;
      return navigator.permissions.query({ name: 'periodic-background-sync' }).then(function (st) {
        if (st.state === 'granted') return reg.periodicSync.register('turan-check', { minInterval: 60 * 60 * 1000 });
      });
    }).catch(function () {});
  }
  function notifStatus() {
    if (N) {
      var st = {}; try { st = JSON.parse(N.status()); } catch (e) {}
      $('nNotif').textContent = st.notif ? 'verildi ✔' : 'verilmedi ✖';
      $('nExact').textContent = st.exact ? 'verildi ✔' : 'verilmedi ✖';
      $('nBattery').textContent = st.battery ? 'kapalı ✔' : 'açık (önerilmez)';
      $('nNext').textContent = st.next || '—';
      $('btnNPerm').classList.toggle('hidden', !!st.notif);
      $('btnNExact').classList.toggle('hidden', !!st.exact);
      $('btnNBattery').classList.toggle('hidden', !!st.battery);
      try { var asst = N.isAssistant(); $('nAssist').textContent = asst ? 'Turan Asistan ✔' : 'başka uygulama'; $('btnAssist').textContent = asst ? '🎙 Asistan ayarlarını aç' : '🎙 Turan Asistan\'ı varsayılan asistan yap'; } catch (e) {}
      try { $('persistOn').checked = N.getPersistent(); } catch (e) {}
      return;
    }
    var lines = [];
    if (!('Notification' in window)) lines.push('Bu tarayıcı bildirim desteklemiyor. (iPhone\'da uygulamayı önce Ana Ekrana ekleyip oradan açın.)');
    else lines.push('Bildirim izni: ' + ({ granted: 'verildi ✔', denied: 'reddedildi ✖ (tarayıcı ayarlarından açın)', default: 'henüz verilmedi' })[Notification.permission]);
    lines.push('Uygulama kapalıyken saatli bildirim: ' + (('showTrigger' in (window.Notification ? Notification.prototype : {})) ? 'zamanlı bildirim destekleniyor' :
      'bu cihazda garanti değil → “Takvime ekle”yi kullanın'));
    $('notifStatus').innerHTML = lines.map(esc).join('<br>');
    $('btnPerm').classList.toggle('hidden', !('Notification' in window) || Notification.permission === 'granted');
  }
  window.__turanStatus = notifStatus;
  if (N) {
    $('btnNPerm').onclick = function () { N.requestNotif(); };
    $('btnNExact').onclick = function () { N.requestExact(); };
    $('btnNBattery').onclick = function () { N.requestBattery(); };
    $('btnNTest').onclick = function () { N.test(); toast('Deneme bildirimi gönderildi.'); };
  }
  $('btnPerm').onclick = function () {
    Notification.requestPermission().then(function () { notifStatus(); scheduleTriggers(); registerPeriodic(); });
  };
  $('btnTest').onclick = function () {
    if (!('Notification' in window) || Notification.permission !== 'granted') { toast('Önce bildirim izni verin.'); return; }
    notify(Sched.arzGroups(state.items).length ? 'arz' : 'not'); toast('Deneme bildirimi gönderildi.');
  };

  // ---------- Takvime ekle (.ics) ----------
  function icsEsc(s) { return String(s).replace(/\\/g, '\\\\').replace(/\n/g, '\\n').replace(/,/g, '\\,').replace(/;/g, '\\;'); }
  function fold(line) {
    var out = [], bytes = new TextEncoder().encode(line);
    if (bytes.length <= 74) return line;
    var cur = '', len = 0;
    for (var ch of line) {
      var l = new TextEncoder().encode(ch).length;
      if (len + l > 73) { out.push(cur); cur = ' '; len = 1; }
      cur += ch; len += l;
    }
    out.push(cur); return out.join('\r\n');
  }
  function buildICS() {
    var appUrl = location.href.split('?')[0].split('#')[0];
    var groups = { wd: ['MO', 'TU', 'WE', 'TH', 'FR'], sa: ['SA'], su: ['SU'] };
    var codes = ['SU', 'MO', 'TU', 'WE', 'TH', 'FR', 'SA'];
    var stamp = new Date().toISOString().replace(/[-:]/g, '').replace(/\.\d+/, '');
    var L = ['BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//Turan Asistan//TR', 'CALSCALE:GREGORIAN', 'METHOD:PUBLISH',
      'X-WR-CALNAME:Turan Asistan', 'X-WR-TIMEZONE:Europe/Istanbul',
      'BEGIN:VTIMEZONE', 'TZID:Europe/Istanbul', 'BEGIN:STANDARD', 'DTSTART:19700101T000000',
      'TZOFFSETFROM:+0300', 'TZOFFSETTO:+0300', 'TZNAME:+03', 'END:STANDARD', 'END:VTIMEZONE'];
    var sch = state.settings.schedule, count = 0;
    Object.keys(groups).forEach(function (k) {
      if (!sch[k] || !sch[k].on) return;
      // İlk uygun günü bul
      var first = null;
      for (var i = 0; i < 8 && !first; i++) {
        var p = Sched.istParts(new Date(Date.now() + i * 86400000));
        if (groups[k].indexOf(codes[p.wd]) >= 0) first = p;
      }
      ['arz', 'not'].forEach(function (t) {
        if (!sch[k][t] || !/^\d{1,2}:\d{2}$/.test(sch[k][t])) return; // denetim: HTML/URL’ye yalnız SS:DD girer
        var hm = sch[k][t].replace(':', '') + '00';
        var dt = first.y + String(first.m).padStart(2, '0') + String(first.d).padStart(2, '0') + 'T' + hm;
        var title = t === 'arz' ? 'Turan: Arz saati' : 'Turan: Not alma saati';
        var desc = (t === 'arz' ? 'Emir eri Turan, tekmil veriyorum. Komutanım, müsaadenizle açık işleri arz etmek istiyorum. Arz ederim.'
          : Sched.NOT_TEXT) + '\n' + appUrl + '?view=' + t;
        L.push('BEGIN:VEVENT', 'UID:eet-' + t + '-' + k + '@emir-eri-turan', 'DTSTAMP:' + stamp,
          'DTSTART;TZID=Europe/Istanbul:' + dt, 'DURATION:PT10M',
          'RRULE:FREQ=WEEKLY;BYDAY=' + groups[k].join(','),
          'SUMMARY:' + icsEsc(title), 'DESCRIPTION:' + icsEsc(desc), 'URL:' + appUrl + '?view=' + t,
          'TRANSP:TRANSPARENT',
          'BEGIN:VALARM', 'ACTION:DISPLAY', 'DESCRIPTION:' + icsEsc(title), 'TRIGGER:PT0M', 'END:VALARM',
          'END:VEVENT');
        count++;
      });
    });
    L.push('END:VCALENDAR');
    return { text: L.map(fold).join('\r\n') + '\r\n', count: count };
  }
  $('btnIcs').onclick = function () {
    var ics = buildICS();
    if (!ics.count) { toast('Program kapalı, eklenecek etkinlik yok.'); return; }
    var isIOS = /iPad|iPhone|iPod/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
    if (isIOS) {
      // iOS Safari .ics'i doğrudan "Takvime ekle" ekranında açar
      location.href = 'data:text/calendar;charset=utf-8,' + encodeURIComponent(ics.text);
    } else {
      var a = document.createElement('a');
      a.href = URL.createObjectURL(new Blob([ics.text], { type: 'text/calendar;charset=utf-8' }));
      a.download = 'turan-hatirlatmalar.ics'; document.body.appendChild(a); a.click(); a.remove();
      toast('Takvim dosyası indirildi; açıp takviminize ekleyin.');
    }
  };
  window.__buildICS = buildICS; // test için
  // Google Takvim şablon bağlantıları (Android'de .ics içe aktarma yoksa)
  function renderGLinks() {
    var appUrl = location.href.split('?')[0].split('#')[0];
    var groups = { wd: ['MO', 'TU', 'WE', 'TH', 'FR'], sa: ['SA'], su: ['SU'] }, names = { wd: 'Hafta içi', sa: 'Cumartesi', su: 'Pazar' };
    var codes = ['SU', 'MO', 'TU', 'WE', 'TH', 'FR', 'SA'], sch = state.settings.schedule, html = '';
    Object.keys(groups).forEach(function (k) {
      if (!sch[k] || !sch[k].on) return;
      var first = null;
      for (var i = 0; i < 8 && !first; i++) { var p = Sched.istParts(new Date(Date.now() + i * 86400000)); if (groups[k].indexOf(codes[p.wd]) >= 0) first = p; }
      ['arz', 'not'].forEach(function (t) {
        if (!sch[k][t] || !/^\d{1,2}:\d{2}$/.test(sch[k][t])) return; // denetim: HTML/URL’ye yalnız SS:DD girer
        var d = first.y + String(first.m).padStart(2, '0') + String(first.d).padStart(2, '0');
        var hm = sch[k][t].split(':'), end = new Date(Date.UTC(2000, 0, 1, +hm[0], +hm[1] + 10));
        var e = String(end.getUTCHours()).padStart(2, '0') + String(end.getUTCMinutes()).padStart(2, '0');
        var title = t === 'arz' ? 'Turan: Arz saati' : 'Turan: Not alma saati';
        var url = 'https://calendar.google.com/calendar/render?action=TEMPLATE&text=' + encodeURIComponent(title) +
          '&details=' + encodeURIComponent((t === 'arz' ? 'Emir eri Turan, tekmil veriyorum. Komutanım, açık işleri arz etmek istiyorum. Arz ederim.' : Sched.NOT_TEXT) + '\n' + appUrl + '?view=' + t) +
          '&dates=' + d + 'T' + hm.join('') + '00/' + d + 'T' + e + '00&ctz=Europe/Istanbul&recur=' + encodeURIComponent('RRULE:FREQ=WEEKLY;BYDAY=' + groups[k].join(','));
        html += '<a target="_blank" rel="noopener" href="' + url + '">+ ' + names[k] + ' ' + sch[k][t] + ' – ' + (t === 'arz' ? 'Arz' : 'Not alma') + '</a>';
      });
    });
    $('glinks').innerHTML = html || '<span class="muted">Program kapalı.</span>';
  }

  // ---------- Ekler, paylaşım, analiz ----------
  function sheet(title, opts) {
    $('sheetTitle').textContent = title;
    var body = $('sheetBody'); body.innerHTML = '';
    opts.forEach(function (o) {
      if (o.html) { var d = document.createElement('div'); d.innerHTML = o.html; body.appendChild(d); return; }
      var b = document.createElement('button'); b.textContent = o.label; if (o.primary) b.className = 'primary';
      b.onclick = function () { if (!o.keep) closeSheet(); o.fn(); }; body.appendChild(b);
    });
    $('sheetModal').classList.remove('hidden');
  }
  function closeSheet() { $('sheetModal').classList.add('hidden'); }
  $('sheetClose').onclick = closeSheet;

  if (N) $('attBtn').onclick = function () {
    sheet('Fotoğraf / dosya ekle', [
      { label: '📷 Fotoğraf çek', fn: function () { N.takePhoto('new'); } },
      { label: '🖼️ Galeriden seç', fn: function () { N.pickFiles('new', 'gallery'); } },
      { label: '📎 Dosya seç (PDF, Word, TXT…)', fn: function () { N.pickFiles('new', 'file'); } }]);
  };
  $('pendingAtts').onclick = function (e) { var c = e.target.closest('.chip'); if (c) chipMenu(c.dataset.att, 'pending'); };

  function registerFiles(files) {
    files.forEach(function (m) { state.attachments[m.id] = m; });
    return files.map(function (m) { return m.id; });
  }
  // Yerel taraftan gelen dosyalar (kamera, galeri, dosya seçici)
  window.__turanFiles = function (target, files, err) {
    refresh();
    if (err && !files.length) { toast('Dosya alınamadı: ' + err); return; }
    var ids = registerFiles(files);
    if (target === 'new') {
      pending = pending.concat(ids); save(); show('open'); render();
      toast('Emredersiniz komutanım, ' + ids.length + ' dosya alındı. Konuyu yazıp “Not al”a basın ya da dosyaya dokunup analiz ettirin.');
      if (ids.length === 1 && /^image\//.test(files[0].mime)) setTimeout(function () { chipMenu(ids[0], 'pending'); }, 400);
    } else {
      var it = find(target);
      if (!it) { pending = pending.concat(ids); save(); render(); return; }
      it.att = (it.att || []).concat(ids); save(); render();
      toast('Emredersiniz komutanım, ' + ids.length + ' dosya “' + it.text + '” konusuna eklendi.');
    }
  };

  function chipMenu(attId, owner) {
    var m = state.attachments[attId]; if (!m) return;
    var size = m.size > 1048576 ? (m.size / 1048576).toFixed(1) + ' MB' : Math.max(1, Math.round(m.size / 1024)) + ' KB';
    var opts = [
      { label: '👁 Aç', fn: function () { N.openAtt(m.id, m.name, m.mime); } },
      { label: '🔍 Analiz et ve not çıkar', fn: function () { analyzeAtt(m.id); } },
      { label: '↗ Paylaş', fn: function () { N.share('', JSON.stringify([m])); } },
      { label: '✕ Kaldır', fn: function () {
        refresh();
        if (owner === 'pending') { pending = pending.filter(function (a) { return a !== attId; }); save(); render(); return; }
        var it = find(owner); if (!it) return;
        var before = clone(it);
        it.att = (it.att || []).filter(function (a) { return a !== attId; }); save(); render();
        toast('Ek kaldırıldı.', function () { revert(before); });
      } }];
    if (!N) opts = [];
    sheet(m.name + ' (' + size + ')', opts);
  }

  function shareItem(it) {
    var files = (it.att || []).map(function (a) { return state.attachments[a]; }).filter(Boolean);
    var text = 'Takip konusu: ' + it.text + ' (' + Sched.fmtDate(it.created) + ')';
    N.share(text, JSON.stringify(files));
  }

  // Paylaş > Turan Asistan
  window.__turanShared = function (d) {
    refresh();
    var ids = registerFiles(d.files || []); save();
    var text = (d.text || '').trim(), subject = (d.subject || '').trim();
    if (!ids.length && !text) { toast('Paylaşılan içerik alınamadı. ' + (d.error || '')); return; }
    var open = state.items.filter(function (i) { return i.status === 'open'; });
    var list = ids.map(function (a) { var m = state.attachments[a]; return attIcon(m.mime) + ' ' + esc(m.name); }).join('<br>');
    var preview = text ? '<p class="small muted">' + esc(text.slice(0, 300)) + (text.length > 300 ? '…' : '') + '</p>' : '';
    var opts = [{ html: '<p>Komutanım, paylaşılan içerik alındı:</p><p class="small">' + list + '</p>' + preview }];
    opts.push({ label: '➕ Yeni iş olarak ekle', primary: true, fn: function () {
      pending = pending.concat(ids); save(); show('open'); render();
      $('addInput').value = (subject || (ids.length ? '' : text)).slice(0, 200);
      if (!ids.length && text) $('addInput').value = text.slice(0, 200);
      $('addInput').focus(); toast('Konuyu kontrol edip “Not al”a basın komutanım.');
    } });
    if (open.length) opts.push({ label: '📌 Mevcut işe ekle', fn: function () {
      sheet('Hangi işe eklensin?', open.map(function (it) {
        return { label: it.text, fn: function () {
          refresh(); var cur = find(it.id); if (!cur) return;
          if (ids.length) { cur.att = (cur.att || []).concat(ids); save(); render(); toast('Emredersiniz komutanım, “' + cur.text + '” konusuna eklendi.'); }
          if (text) N.saveText(it.id, text, (subject || 'Paylasilan_metin').replace(/[^\wçğıöşüÇĞİÖŞÜ -]/g, '').slice(0, 40) + '.txt');
        } };
      }));
    } });
    var sharedFiles = ids.map(function (a) { return state.attachments[a]; });
    if (N && sharedFiles.some(function (m) { return /pdf/i.test(m.mime) || /\.pdf$/i.test(m.name); })) opts.push({ label: '📚 Arşive ekle (araştırma botu)', fn: function () { shareToArchive(sharedFiles); } });
    opts.push({ label: '🔍 Analiz et ve not çıkar', fn: function () {
      if (ids.length) { pending = pending.concat(ids); save(); render(); analyzeAtt(ids[0]); }
      else analyzeText(text, subject || 'Paylaşılan metin');
    } });
    sheet('Paylaş → Turan Asistan', opts);
  };

  // ----- Analiz -----
  var ana = null, anaSeq = 0;
  var KW = /(yapılacak|yapılması|yapılacaktır|gönderilecek|gönderilmesi|gönderilmiştir|iletilecek|iletilmesi|takip|hazırlanacak|hazırlanması|aranacak|aranması|teslim|kontrol|imzalanacak|imzalanması|onaylanacak|onaylanması|bildirilecek|bildirilmesi|düzenlenecek|düzenlenmesi|tamamlanacak|tamamlanması|gerekmektedir|gerekiyor|gereklidir|son tarih|en geç|toplantı|ödenecek|ödenmesi|alınacak|alınması|verilecek|verilmesi|yazılacak|getirilecek|unutma|sunulacak|sunulması|yetiştirilecek|planlanacak|sorulacak|bekleniyor)/;
  var FUT = /[a-zçğıöşü]{2,}(acak|ecek|acaktır|ecektir|ması|mesi)\b/;
  var DATE = /(\b\d{1,2}[.\/-]\d{1,2}([.\/-]\d{2,4})?\b|\b\d{1,2}\s+(ocak|şubat|mart|nisan|mayıs|haziran|temmuz|ağustos|eylül|ekim|kasım|aralık)|\b(pazartesi|salı|çarşamba|perşembe|cuma|cumartesi|pazar|yarın|bugün|hafta(ya|sonu)?)\b|\b\d{1,2}[:.]\d{2}\b)/;
  var NAME = /(\b[A-ZÇĞİÖŞÜ][a-zçğıöşü]+\s+[A-ZÇĞİÖŞÜ][a-zçğıöşü]+\b|\b(bey|hanım|komutan|müdür|başkan|amir|astsubay|yüzbaşı|binbaşı|albay|üsteğmen|teğmen|çavuş)\w*)/;
  function suggest(text, name) {
    // Satır sonunda bölünmüş cümleleri birleştir (PDF/OCR satır kaydırmaları)
    var joined = String(text || '').replace(/\r/g, '').replace(/([^.!?:;\n])[ \t]*\n(?=[ \t]*[a-zçğıöşü0-9(])/g, '$1 ');
    var parts = joined.split(/\n+|(?<=[.!?;])\s+/);
    var seen = {}, cands = [];
    parts.forEach(function (raw, idx) {
      var l = raw.replace(/\s+/g, ' ').replace(/^[-•*\d.)\s]+(?=\D)/, '').trim();
      if (l.length < 8) return;
      if (l.length > 160) l = l.slice(0, 157) + '…';
      var low = l.toLocaleLowerCase('tr-TR'), key = low.replace(/[^a-zçğıöşü0-9]/g, '');
      if (seen[key]) return; seen[key] = 1;
      if (/^(bilgilerinize|gereğini|saygılarımla|arz ederim)/.test(low)) return; // kapanış kalıpları
      var kw = KW.test(low), fut = FUT.test(low);
      if (!kw && !fut) return;                       // eylem ifadesi yoksa öneri değil
      if (!/[a-zçğıöşü]/.test(l) && !fut) return;    // tamamı büyük harf başlıklar
      var sc = (kw ? 3 : 0) + (fut ? 2 : 0) + (DATE.test(low) ? 2 : 0) + (NAME.test(l) ? 1 : 0);
      if (sc >= 2) cands.push({ t: l, s: sc, i: idx });
    });
    cands.sort(function (a, b) { return b.s - a.s || a.i - b.i; });
    var out = cands.slice(0, 8).sort(function (a, b) { return a.i - b.i; }).map(function (c) { return c.t; });
    if (!out.length) out = [(name || 'Belge').replace(/\.[^.]+$/, '') + ' incelenecek'];
    return out;
  }
  function aiCfg() { try { return JSON.parse(N.aiConfig()); } catch (e) { return {}; } }
  function openAna(name) {
    $('anaInfo').textContent = '“' + name + '” okunuyor…';
    $('anaSummary').classList.add('hidden'); $('anaList').innerHTML = ''; $('anaText').textContent = '';
    $('anaModal').classList.remove('hidden');
  }
  function renderSug(list, checked) {
    $('anaList').innerHTML = list.map(function (t) {
      return '<label class="sug"><input type="checkbox"' + (checked === false ? '' : ' checked') + '><input type="text" value="' + esc(t) + '"></label>';
    }).join('');
  }
  $('anaAddRow').onclick = function () {
    var d = document.createElement('div'); d.innerHTML = '<label class="sug"><input type="checkbox" checked><input type="text" placeholder="Yeni madde"></label>';
    $('anaList').appendChild(d.firstChild); $('anaList').lastChild.querySelector('input[type=text]').focus();
  };
  function analyzeAtt(id) {
    var m = state.attachments[id]; if (!m || !N) return;
    ana = { req: 'r' + (++anaSeq), attId: id, name: m.name, mime: m.mime };
    openAna(m.name);
    N.extract(ana.req, id, m.mime, m.name);
  }
  function analyzeText(text, name) {
    ana = { req: 'r' + (++anaSeq), attId: null, name: name, mime: 'text/plain' };
    openAna(name);
    window.__turanAnalysis(ana.req, { ok: true, text: text, method: 'Paylaşılan metin' });
  }
  window.__turanAnalysis = function (req, r) {
    if (!ana || ana.req !== req) return;
    ana.text = r.ok ? (r.text || '') : '';
    var info = r.ok ? (r.method + ' · ' + ana.text.length + ' karakter') : ('Metin çıkarılamadı: ' + r.error);
    if (r.ok && !ana.text) info = r.method + ' · metin bulunamadı';
    $('anaText').textContent = ana.text || '(boş)';
    renderSug(suggest(ana.text, ana.name));
    var cfg = N ? aiCfg() : {};
    if (cfg.hasKey && (ana.text || /^image\//.test(ana.mime))) {
      info += ' · 🤖 Yapay zekâ analiz ediyor…';
      N.ai(req, ana.text, ana.attId || '', ana.mime);
    }
    $('anaInfo').textContent = info;
  };
  window.__turanAI = function (req, r) {
    if (!ana || ana.req !== req) return;
    var info = $('anaInfo').textContent.replace(' · 🤖 Yapay zekâ analiz ediyor…', '');
    if (!r.ok) { $('anaInfo').textContent = info + ' · Yapay zekâ kullanılamadı: ' + r.error; return; }
    $('anaInfo').textContent = info + ' · 🤖 Yapay zekâ önerileri';
    if (r.summary) { $('anaSummary').textContent = 'Özet: ' + r.summary; $('anaSummary').classList.remove('hidden'); }
    var items = (r.items || []).map(function (x) { return typeof x === 'string' ? x : (x.text || x.madde || JSON.stringify(x)); }).filter(Boolean);
    if (items.length) renderSug(items);
  };
  $('anaCancel').onclick = function () { ana = null; $('anaModal').classList.add('hidden'); };
  $('anaOk').onclick = function () {
    if (!ana) return;
    refresh();
    var texts = [].slice.call($('anaList').querySelectorAll('.sug')).filter(function (l) { return l.querySelector('input[type=checkbox]').checked; })
      .map(function (l) { return l.querySelector('input[type=text]').value.trim(); }).filter(Boolean);
    if (!texts.length) { toast('Seçili madde yok komutanım.'); return; }
    var now = Date.now();
    texts.forEach(function (t, k) {
      var it = { id: uid(), text: t, created: new Date(now + k).toISOString(), status: 'open', closed: null };
      if (ana.attId && state.attachments[ana.attId]) it.att = [ana.attId];
      state.items.push(it);
    });
    if (ana.attId) pending = pending.filter(function (a) { return a !== ana.attId; });
    save(); render(); show('open');
    $('anaModal').classList.add('hidden'); ana = null;
    toast('Emredersiniz komutanım, ' + texts.length + ' konu takibe alındı.');
  };

  // Yapay zekâ ayarları
  function fillAi() {
    if (!N) return;
    var c = aiCfg();
    $('aiUrl').value = c.url || ''; $('aiModel').value = c.model || ''; $('aiKey').value = '';
    $('aiKey').placeholder = c.hasKey ? '•••••• (kayıtlı)' : 'sk-…';
    $('aiStatus').textContent = c.hasKey ? 'Anahtar kayıtlı (şifreli): analizlerde yapay zekâ kullanılacak.' : 'Anahtar yok: analiz tamamen telefonda yapılır.';
    fillCloud();
  }
  if (N) {
    $('btnAiSave').onclick = function () { N.setAiConfig($('aiUrl').value, $('aiModel').value, $('aiKey').value, false); fillAi(); toast('Emredersiniz komutanım, kaydedildi.'); };
    $('btnAiClear').onclick = function () { N.setAiConfig($('aiUrl').value, $('aiModel').value, '', true); if (N.setCloud) N.setCloud(false); fillAi(); toast('Anahtar silindi.'); };
  }

  // ---------- Ayarlar ----------
  var KEYS = ['wd', 'sa', 'su'];
  function fillSched() {
    var s = state.settings.schedule;
    KEYS.forEach(function (k) { $(k + '_arz').value = s[k].arz || ''; $(k + '_not').value = s[k].not || ''; $(k + '_on').checked = !!s[k].on; });
    $('autoSpeak').checked = !!state.settings.autoSpeak;
    if ($('contListen')) $('contListen').checked = !!state.settings.contListen;
    if ($('wakeWord')) $('wakeWord').checked = !!(N && N.wakeWord ? N.wakeWord() : state.settings.wakeWord);
    syncRateUi();
  }
  $('btnSaveSched').onclick = function () {
    refresh();
    KEYS.forEach(function (k) { state.settings.schedule[k] = { arz: $(k + '_arz').value, not: $(k + '_not').value, on: $(k + '_on').checked }; });
    save(); render(); renderGLinks(); toast('Emredersiniz komutanım, program kaydedildi.');
  };
  $('autoSpeak').onchange = function () { refresh(); state.settings.autoSpeak = this.checked; save(); };
  if ($('contListen')) $('contListen').onchange = function () { refresh(); state.settings.contListen = this.checked; save(); };
  if ($('wakeWord')) $('wakeWord').onchange = function () {
    refresh(); state.settings.wakeWord = this.checked; save();
    if (N && N.setWakeWord) N.setWakeWord(this.checked);
  };
  function bindRateUi() {
    function sessionOn() { return ($('srSession') && $('srSession').checked) || ($('vrSession') && $('vrSession').checked); }
    document.querySelectorAll('[data-sr]').forEach(function (b) {
      b.onclick = function () {
        var Sp = window.TuranIntent && window.TuranIntent.Speech;
        var v = Sp && Sp.PRESET[b.getAttribute('data-sr')];
        if (v != null) applySpeechRate({ value: v, session: sessionOn() });
      };
    });
    ['srRange','vrRange'].forEach(function (id) {
      var el = $(id); if (!el) return;
      el.oninput = function () { applySpeechRate({ value: (+el.value) / 100, session: sessionOn() }); };
    });
    ['srSession','vrSession'].forEach(function (id) {
      var el = $(id); if (!el) return;
      el.onchange = function () {
        var other = id === 'srSession' ? $('vrSession') : $('srSession');
        if (other) other.checked = el.checked;
        if (!el.checked) { speechRateSession = null; if (N && N.setSpeechRate) try { N.setSpeechRate(String(effectiveRate())); } catch (e) {} syncRateUi(); }
      };
    });
  }
  bindRateUi();
  if (N) $('voiceStatus').textContent = 'Ses tanıma ve sesli okuma uygulamanın kendi çevrimdışı Türkçe motorudur (Vosk + Piper Fettah). Google hizmeti kullanılmaz; ağ gerekmez. Hassas bölgede de çalışır.'; else $('voiceStatus').textContent = 'Ses tanıma ve sesli okuma uygulamanın kendi çevrimdışı motorunu kullanır (Google yok).';

  if (D) $('voiceStatus').textContent = 'Sesli okuma: uygulamanın kendi çevrimdışı Turan sesi (Piper) varsa çalışır. Google konuşma hizmeti kullanılmaz. Komutları yazarak da verebilirsiniz.';
  if (D) (function () {
    var na = /^(Hızlı erişim|Güncelleme|Arşiv tarama|Arama ve mesaj komutları|WhatsApp otomatik gönderme|Gizli Hat \(Tor\)|Kurulum)$/;
    Array.prototype.forEach.call(document.querySelectorAll('#view-help h2'), function (h) {
      var c = h.nextElementSibling;
      if (!na.test(h.textContent.trim()) || !c) return;
      var p = document.createElement('p'); p.className = 'desk-na'; p.textContent = '⚠️ Linux sürümünde desteklenmiyor.';
      c.insertBefore(p, c.firstChild);
    });
  })();

  window.__turanImport = function (text) { importText(text); };
  $('btnExport').onclick = function () {
    if (N) { N.exportBackup(JSON.stringify(state, null, 2), 'turan-yedek-' + Sched.ymd(Sched.istParts()) + '.json'); return; }
    var a = document.createElement('a');
    a.href = URL.createObjectURL(new Blob([JSON.stringify(state, null, 2)], { type: 'application/json' }));
    a.download = 'turan-yedek-' + Sched.ymd(Sched.istParts()) + '.json'; document.body.appendChild(a); a.click(); a.remove();
  };
  $('importFile').onchange = function () {
    var f = this.files[0]; if (!f) return;
    var r = new FileReader();
    r.onload = function () { importText(r.result); };
    r.readAsText(f); this.value = '';
  };
  if (N) document.querySelector('.filebtn').onclick = function (e) { e.preventDefault(); N.importBackup(); };
  function importText(text) {
      try {
        var d = JSON.parse(text);
        if (!d || !Array.isArray(d.items)) throw new Error('Geçersiz dosya');
        if (!confirm('Mevcut liste yedektekiyle (' + d.items.length + ' kayıt) değiştirilsin mi?')) return;
        state = d; state.settings = state.settings || { schedule: clone(Sched.DEFAULT_SCHEDULE) };
        state.settings.schedule = state.settings.schedule || clone(Sched.DEFAULT_SCHEDULE); state.lastShown = state.lastShown || {}; state.attachments = state.attachments || {};
        save(); fillSched(); render(); toast('Emredersiniz komutanım, yedek geri yüklendi.');
      } catch (e) { alert('Yedek okunamadı: ' + e.message); }
  }

  // ---------- Ses yardımcıları ----------
  var speechRateSession = null;
  function effectiveRate() {
    var Sp = window.TuranIntent && window.TuranIntent.Speech;
    var def = Sp ? Sp.DEFAULT : 1;
    var perm = (state.settings && state.settings.speechRate != null) ? state.settings.speechRate : def;
    var r = speechRateSession != null ? speechRateSession : perm;
    return Sp ? Sp.clamp(r) : Math.max(0.5, Math.min(2, Number(r) || 1));
  }
  function applySpeechRate(slots) {
    var Sp = window.TuranIntent && window.TuranIntent.Speech;
    if (!Sp) return effectiveRate();
    var out = Sp.apply(state.settings.speechRate, speechRateSession, slots || {});
    if (out.session == null) { speechRateSession = null; state.settings.speechRate = out.permanent; save(); }
    else speechRateSession = out.session;
    if (N && N.setSpeechRate) try { N.setSpeechRate(String(out.rate)); } catch (e) {}
    syncRateUi();
    return out;
  }
  function syncRateUi() {
    var r = effectiveRate();
    var Sp = window.TuranIntent && window.TuranIntent.Speech;
    var lab = Sp ? Sp.label(r) : (Math.round(r*100)/100 + "×");
    var shown = (lab.indexOf("×") >= 0) ? lab : (lab + " · " + r.toFixed(2).replace(".", ",") + "×");
    ["srVal", "vrVal"].forEach(function (id) { if ($(id)) $(id).textContent = shown; });
    ["srRange", "vrRange"].forEach(function (id) { if ($(id)) $(id).value = Math.round(r * 100); });
    document.querySelectorAll("[data-sr]").forEach(function (b) {
      var pre = Sp && Sp.PRESET[b.getAttribute("data-sr")];
      b.classList.toggle("on", pre && Math.abs(pre - r) < 0.03);
    });
    var sess = speechRateSession != null;
    if ($("srSession")) $("srSession").checked = sess;
    if ($("vrSession")) $("vrSession").checked = sess;
    if (N && N.setSpeechRate) try { N.setSpeechRate(String(r)); } catch (e) {}
  }
  function say(text) {
    var r = effectiveRate();
    if (N) { try { if (N.setSpeechRate) N.setSpeechRate(String(r)); N.speak(text); } catch (e) {} return; }
    if (window.TuranVoice && window.TuranVoice.speak) { window.TuranVoice.speak(text, r); return; }
    toast('Sesli okuma bu ortamda yok (çevrimdışı Turan sesi yüklenmedi).');
  }
  function cap(t) { t = String(t || '').trim(); return t.charAt(0).toLocaleUpperCase('tr-TR') + t.slice(1); }

  // ---------- Türkçe zaman ifadesi çözümleme ----------
  var NUMW = { bir: 1, iki: 2, 'üç': 3, 'dört': 4, 'beş': 5, 'altı': 6, yedi: 7, sekiz: 8, dokuz: 9, on: 10, 'onbeş': 15, 'on beş': 15, yirmi: 20, otuz: 30, 'kırk': 40, 'kırk beş': 45, elli: 50, 'yarım': 0.5 };
  var DAYS = { pazar: 0, pazartesi: 1, 'salı': 2, 'çarşamba': 3, 'perşembe': 4, cuma: 5, cumartesi: 6 };
  function numOf(w) { return /^\d+$/.test(w) ? +w : NUMW[w]; }
  function parseWhen(text) {
    var t = ' ' + text.toLocaleLowerCase('tr-TR') + ' ', now = Date.now(), cut = [];
    function take(m) { if (m) cut.push(m[0]); return m; }
    // N dakika/saat sonra
    var m = take(t.match(/\s(\d+|yarım|bir|iki|üç|dört|beş|altı|yedi|sekiz|dokuz|on beş|onbeş|on|yirmi|otuz|kırk beş|kırk|elli)\s*(dakika|dk|saat|gün)\s*(sonra|içinde)\s/));
    if (m) {
      var n = numOf(m[1]), unit = m[2] === 'saat' ? 3600000 : m[2] === 'gün' ? 86400000 : 60000;
      if (m[1] === 'yarım' && m[2] !== 'saat') n = 0.5;
      return { at: now + n * unit, rest: strip(text, cut) };
    }
    var p = Sched.istParts(new Date(now)), dayOff = null, h = null, mi = 0;
    if (take(t.match(/\s(öbür gün|ertesi gün|yarından sonra)\s/))) dayOff = 2;
    else if (take(t.match(/\syarın(ki)?\s/))) dayOff = 1;
    else if (take(t.match(/\sbugün(kü)?\s/))) dayOff = 0;
    else {
      var dm = take(t.match(/\s(haftaya\s)?(pazartesi|salı|çarşamba|perşembe|cumartesi|cuma|pazar)(\sgünü)?('?(ye|ya|e|a|de|da|te|ta))?\s/));
      if (dm) { var wd = DAYS[dm[2]]; dayOff = (wd - p.wd + 7) % 7; if (dayOff === 0 || dm[1]) dayOff += 7; }
    }
    var part = take(t.match(/\s(sabah|öğle(n|den sonra)?|akşam|gece)\s/));
    var tm = take(t.match(/\ssaat\s*(\d{1,2})(?:[:.\s](\d{2}))?('?(de|da|te|ta|e|a|ye|ya))?\s/)) ||
      take(t.match(/\s(\d{1,2})[:.](\d{2})('?(de|da|te|ta|e|a|ye|ya))?\s/)) ||
      take(t.match(/\s(\d{1,2})'?(de|da|te|ta)\s/));
    if (tm) { h = +tm[1]; mi = tm[2] && /^\d+$/.test(tm[2]) ? +tm[2] : 0; }
    if (part) {
      var pw = part[1];
      if (h === null) h = pw === 'sabah' ? 9 : /^öğle/.test(pw) ? (pw === 'öğleden sonra' ? 14 : 12) : pw === 'akşam' ? 18 : 21;
      else if ((pw === 'akşam' || pw === 'gece' || pw === 'öğleden sonra') && h < 12) h += 12;
    } else if (h !== null && h >= 1 && h <= 6 && dayOff === null) h += 12; // "saat 3" → 15:00
    if (h === null && dayOff === null) return null;
    if (h === null) { h = 9; mi = 0; }
    if (h > 23 || mi > 59) return null;
    var base = Date.UTC(p.y, p.m - 1, p.d, h, mi) - 180 * 60000;
    var at = base + (dayOff || 0) * 86400000;
    if (dayOff === null && at <= now) at += 86400000;
    return { at: at, rest: strip(text, cut) };
  }
  function strip(text, cut) {
    var t = ' ' + text + ' ';
    cut.forEach(function (c) { var i = t.toLocaleLowerCase('tr-TR').indexOf(c); if (i >= 0) t = t.slice(0, i) + ' ' + t.slice(i + c.length); });
    return t.replace(/\b(bana|lütfen)\b/gi, ' ').replace(/\s+/g, ' ').trim();
  }

  // ---------- Sesli komut (v1.5.1: uygulama içi, çevrimdışı tercihli tanıma + eller serbest kip) ----------
  var voiceAuto = false, listening = false, contMode = false, missCount = 0, wantRelisten = false;
  function nativeVoice() { return !!(N && N.voiceStart); }
  function naturalChatOn() { return state.settings.naturalChat !== false; }
  function chatStyleKey() { return (state && state.settings && { fast: 1, balanced: 1, social: 1 }[state.settings.chatStyle]) ? state.settings.chatStyle : 'balanced'; }
  function syncChatStyleBars() {
    var cur = chatStyleKey();
    ['chatStyleBar', 'chatStyleSettings'].forEach(function (id) {
      var el = $(id); if (!el) return;
      el.querySelectorAll('button[data-cstyle]').forEach(function (b) { b.classList.toggle('on', b.dataset.cstyle === cur); });
    });
  }
  function setChatStyle(k) {
    if (!{ fast: 1, balanced: 1, social: 1 }[k]) return;
    state.settings.chatStyle = k; save(); syncChatStyleBars();
  }
  function refreshChatUi() {
    syncChatStyleBars();
    if ($('naturalChatToggle')) $('naturalChatToggle').checked = naturalChatOn();
    if ($('contListenToggle')) $('contListenToggle').checked = !!contMode;
    if ($('chatClearBtn')) $('chatClearBtn').classList.toggle('hidden', !chatHistory.length);
    if ($('chatDownloadHint')) {
      var c = chatInfo();
      var showDl = !!(N && N.chatStatus && c.supported && !c.active && !(c.models || []).some(function (m) { return m.downloading; }));
      $('chatDownloadHint').classList.toggle('hidden', !showDl);
      if (showDl && $('chatDownloadText')) {
        var hasInst = (c.models || []).some(function (m) { return m.installed; });
        $('chatDownloadText').textContent = hasInst ? 'İndirilen yerel model hazır — tek dokunuşla etkinleştirin.' : 'Doğal yapay zeka sohbeti için Gemma 3 1B modelini indirebilirsiniz (çevrimdışı).';
        if ($('chatDownloadBtn')) $('chatDownloadBtn').textContent = hasInst ? 'Modeli Etkinleştir' : 'Gemma 3 1B İndir';
      }
    }
  }
  function openVoice(listen) {
    $('voiceInput').value = ''; $('voiceReply').classList.add('hidden'); showModelTag(false);
    $('voiceModal').classList.remove('hidden');
    if (!openVoice.keepMode) { askMode = naturalChatOn() ? 'chat' : ''; goalMode = false; $('askChips').classList.remove('hidden'); $('voiceInput').placeholder = 'Turan’la normal konuşun veya yazın…'; }
    contMode = !!state.settings.contListen; missCount = 0;
    refreshChatUi(); renderChatThread();
    setVoiceBadge();
    if (listen) startListen(); else setTimeout(function () { $('voiceInput').focus(); }, 50);
  }
  function setVoiceBadge(st) {
    var b = $('voiceMode'); if (!b) return;
    var txt = listening ? (st === 'speech' ? '🎙 Dinliyorum…' : '🎙 Emredin komutanım') : (contMode ? '🔁 Eller serbest kip açık' : '');
    b.textContent = txt; b.classList.toggle('hidden', !txt);
    $('voiceMic').classList.toggle('rec', listening);
  }
  function startListen() {
    voiceAuto = true;
    if (nativeVoice()) { listening = true; setVoiceBadge(); try { N.voiceStart(); } catch (e) { listening = false; setVoiceBadge(); $('voiceInput').focus(); } return; }
    if (N && N.listenCommand) { listening = true; setVoiceBadge(); try { N.listenCommand(); } catch (e) { listening = false; setVoiceBadge(); $('voiceInput').focus(); } return; }
    if (window.TuranVoice && window.TuranVoice.listen) { listening = true; setVoiceBadge(); window.TuranVoice.listen('command'); return; }
    $('voiceInput').focus();
  }
  function stopListen() { listening = false; contMode = false; wantRelisten = false; if (nativeVoice()) try { N.voiceStop(); } catch (e) {} setVoiceBadge(); }
  function voiceOpen() { return !$('voiceModal').classList.contains('hidden'); }
  // Yanıt sesli okunduktan sonra (TTS bitti) eller serbest kipte yeniden dinle
  function maybeRelisten() {
    if (!voiceOpen() || !nativeVoice()) { wantRelisten = false; return; }
    if (wantRelisten || contMode) { wantRelisten = false; setTimeout(function () { if (voiceOpen() && !listening) startListen(); }, 350); }
  }
  window.__turanSpoke = function () { maybeRelisten(); };
  window.__turanWake = function (st, detail) {
    var b = $('wakeBanner'); if (!b) return;
    var on = st && st !== 'off' && st !== 'idle';
    b.classList.toggle('hidden', !on);
    b.className = 'wake-banner' + (on ? '' : ' hidden') + (st ? ' ' + st : '');
    var lab = { spot: '🎙 Turan dinliyor', paused: '🎙 Uyanma duraklatıldı', capture: '🎙 Dinliyorum komutanım', prompt: '🎙 Turan yanıtlıyor', confirm: '🎙 Kaydedeyim mi?', talk: '🎙 Turan konuşuyor' };
    b.textContent = (lab[st] || '🎙 Turan dinliyor') + (detail && st === 'paused' ? ' · ' + detail : '') + (detail && st === 'capture' && detail ? ' — ' + detail : '');
  };
  window.__turanReload = window.__turanReload || function () { refresh(); render(); };

  window.__turanVoicePaused = function () { listening = false; setVoiceBadge(); };
  window.__turanVoiceState = function (st) { if (listening) setVoiceBadge(st); };
  window.__turanPartial = function (t) {
    if (!voiceOpen()) return;
    var nt = TP && TP.normalizeTranscript ? TP.normalizeTranscript(t) : t;
    $('voiceInput').value = nt;
    if ($('voiceMode') && nt) { $('voiceMode').textContent = '🎙 Duyulan: “' + nt + '”'; $('voiceMode').classList.remove('hidden'); }
  };
  window.__turanVoice = function (t, err, mode) {
    listening = false; setVoiceBadge();
    if (err === 'nosr') { try { N.listenCommand(); } catch (e) { reply('Komutanım, bu telefonda ses tanıma bulunamadı; komutu yazabilirsiniz.', true); } return; }
    if (err === 'secure') { /* v1.5.3: yerel motor hassas bölgede de çalışır; bu hata beklenmez */ contMode = false; reply('Komutanım, ses tanıma başlatılamadı; komutu yazabilirsiniz. Arz ederim.', true); $('voiceInput').focus(); return; }
    if (err === 'perm') { contMode = false; reply('Komutanım, mikrofon izni verilmedi; komutu yazabilirsiniz. Arz ederim.', true); $('voiceInput').focus(); return; }
    if (err) {
      // Sessizlik: eller serbest kipte birkaç kez yeniden dene, sonra dur
      if (contMode && voiceOpen() && ++missCount < 4) { setTimeout(function () { if (voiceOpen() && !listening) startListen(); }, 300); return; }
      if (err === 'net') reply('Komutanım, yerel ses motoru yüklenemedi; komutu yazabilirsiniz. Arz ederim.', true);
      else if (!contMode && (err === 'nomatch' || err === 'silence') && voiceOpen()) { wantRelisten = false; reply(TI.SAY.unclear); }
      contMode = false; setVoiceBadge(); $('voiceInput').focus(); return;
    }
    missCount = 0;
    $('voiceModal').classList.remove('hidden');
    $('voiceInput').value = t;
    // Doğal sohbet kipinde sesli konuşma akıcı sürer; yalnızca doğal sohbet kapalıysa her turda "Turan" beklenir
    if (contMode && !naturalChatOn() && !pendingQ && lastCmdAt && !/^\s*(emir eri\s+)?turan\b/i.test(t)) { setTimeout(function () { if (voiceOpen() && !listening) startListen(); }, 300); return; }
    runCommand(t, true);
  };
  window.__turanCommand = function (t, err) {
    if (err === 'nomic') { reply('Komutanım, bu telefonda ses tanıma bulunamadı; komutu yazabilirsiniz.', true); $('voiceInput').focus(); return; }
    if (!t) { $('voiceInput').focus(); return; }
    $('voiceModal').classList.remove('hidden');
    $('voiceInput').value = t; runCommand(t, true);
  };
  $('btnVoice').onclick = function () { openVoice(true); };
  $('voiceMic').onclick = function () { if (listening) stopListen(); else startListen(); };
  $('voiceClose').onclick = function () { stopListen(); pendingQ = null; askMode = ''; goalMode = false; showModelTag(false); hidePlanCard(); $('voiceModal').classList.add('hidden'); if (N) try { N.stopSpeak(); } catch (e) {} };
  $('voiceForm').onsubmit = function (e) {
    e.preventDefault(); var v = $('voiceInput').value;
    if (goalMode && v.trim()) { goalMode = false; $('voiceInput').placeholder = 'Komut söyleyin veya yazın…'; v = v.trim().replace(/[.?!]+$/, '') + ' hedefini adımlara böl'; }
    runCommand(v, false);
  };
  /** v1.5.8: görünür giriş noktası — mode: 'chat' (Turan'a sor) | 'plan' (Plan yap) */
  function openAsk(mode) {
    openVoice.keepMode = true; try { openVoice(false); } finally { openVoice.keepMode = false; }
    askMode = mode === 'chat' ? 'chat' : ''; goalMode = false;
    $('askChips').classList.remove('hidden');
    $('voiceInput').placeholder = mode === 'chat' ? 'Turan’a sorun… (ör. Bugün moralim bozuk)' : 'Plan isteyin… (ör. bugünkü planımı hazırla)';
    var st = chatState();
    if (mode === 'chat' && !st.on) reply('Komutanım, ' + st.text.replace(/^Sohbet modeli: /, 'sohbet modeli ').replace(/ — /, ': ') + ' Arz ederim.', true);
    else if (mode === 'chat') reply('Emredin komutanım, sorunuzu yazın ya da 🎤 ile söyleyin. (' + st.text.replace(/^Sohbet modeli: /, '') + ')', true);
    else reply('Emredin komutanım: aşağıdan bir plan seçin ya da yazın. ' + (st.on ? '(Sohbet modeli etkin: özet askerî üslupla yazılır.)' : '(Sohbet modeli kapalı: plan kural tabanlı hazırlanır.)'), true);
    setTimeout(function () { $('voiceInput').focus(); }, 80);
  }
  if ($('btnAsk')) $('btnAsk').onclick = function () { openAsk('chat'); };
  if ($('btnPlan')) $('btnPlan').onclick = function () { openAsk('plan'); };
  if ($('naturalChatToggle')) $('naturalChatToggle').onchange = function () {
    state.settings.naturalChat = !!this.checked; askMode = state.settings.naturalChat ? 'chat' : ''; save(); refreshChatUi();
  };
  if ($('contListenToggle')) $('contListenToggle').onchange = function () {
    contMode = !!this.checked; state.settings.contListen = contMode; save(); fillSched(); setVoiceBadge();
    if (contMode && voiceOpen() && !listening) startListen();
  };
  ['chatStyleBar', 'chatStyleSettings'].forEach(function (id) {
    if ($(id)) $(id).onclick = function (e) {
      var b = e.target.closest('button[data-cstyle]'); if (!b) return;
      setChatStyle(b.dataset.cstyle);
    };
  });
  if ($('chatClearBtn')) $('chatClearBtn').onclick = function () {
    chatHistory = []; renderChatThread(); $('voiceReply').classList.add('hidden'); showModelTag(false); refreshChatUi();
  };
  if ($('chatDownloadBtn')) $('chatDownloadBtn').onclick = function () {
    var c = chatInfo(), inst = (c.models || []).filter(function (m) { return m.installed; })[0];
    if (N && inst && N.chatSelect) { N.chatSelect(inst.id); toast('Yerel yapay zeka modeli etkinleştirildi komutanım.'); refreshAi(); refreshChatUi(); return; }
    if (N && N.chatDownload) {
      var err = N.chatDownload('gemma3-1b');
      if (err) { toast(err); } else { toast('Gemma 3 1B indiriliyor komutanım…'); fillChat(); refreshAi(); }
    }
    closeVoice(); show('settings');
    setTimeout(function () { if ($('chatCard') && $('chatCard').scrollIntoView) $('chatCard').scrollIntoView({ behavior: 'smooth', block: 'start' }); }, 120);
  };
  if ($('aiStatus')) $('aiStatus').onclick = function () { show('settings'); };
  if ($('askChips')) $('askChips').onclick = function (e) {
    var b = e.target.closest('button[data-q]'); if (!b) return; var q = b.dataset.q;
    if (q === '#goal') { goalMode = true; $('voiceInput').value = ''; $('voiceInput').placeholder = 'Hedefinizi yazın (ör. Yıllık bakım raporu), sonra Uygula'; $('voiceInput').focus(); return; }
    $('voiceInput').value = q; runCommand(q, false);
  };
  function reply(msg, silent) {
    $('voiceReply').textContent = msg; $('voiceReply').classList.remove('hidden');
    if (!silent) say(msg);
  }
  function addItem(text, extra) {
    refresh();
    var it = Object.assign({ id: uid(), text: cap(text), created: new Date().toISOString(), status: 'open', closed: null }, extra || {});
    state.items.push(it); save(); render();
    return it;
  }
  function undoAdd(it) { return function () { refresh(); state.items = state.items.filter(function (x) { return x.id !== it.id; }); save(); render(); }; }
  function stem(w) { return norm(w).replace(/[^a-z0-9]/g, '').slice(0, 5); }
  function bestOpen(q) {
    var qs = norm(q).split(/\s+/).map(stem).filter(function (w) { return w.length >= 3; });
    if (!qs.length) return null;
    var best = null, bs = 0;
    state.items.filter(function (i) { return i.status === 'open'; }).forEach(function (it) {
      var ws = norm(it.text).split(/\s+/).map(stem).filter(function (w) { return w.length >= 3; });
      var hit = qs.filter(function (w) { return ws.some(function (x) { return x.indexOf(w) === 0 || w.indexOf(x) === 0; }); }).length;
      var sc = hit / qs.length + hit / Math.max(ws.length, 1) * 0.5;
      if (hit && sc > bs) { bs = sc; best = it; }
    });
    return bs >= 0.6 ? best : null;
  }
  // Komut çözümleyici (test edilebilir olsun diye ayrı)
  // Türkçe klavyesiz yazımları (hatirlat, yarin, arastir…) düzelt
  var ASCII_FIX = [[/\bhatirlat/gi, 'hatırlat'], [/\barastir/gi, 'araştır'], [/\bhaftalik ozet/gi, 'haftalık özet'], [/\btamamlandi\b/gi, 'tamamlandı'],
    [/\byarin/gi, 'yarın'], [/\bbugun/gi, 'bugün'], [/\baksam/gi, 'akşam'], [/\bogle(n|den)?/gi, 'öğle$1'], [/\bcarsamba/gi, 'çarşamba'],
    [/\bpersembe/gi, 'perşembe'], [/\bsali\b/gi, 'salı'], [/\bobur gun/gi, 'öbür gün'], [/\bgun\b/gi, 'gün'], [/\bicinde\b/gi, 'içinde'], [/\bnasil\b/gi, 'nasıl'], [/\bhalledildi\b/gi, 'halledildi']];
  function parseCommand(raw) {
    var t = String(raw || '').trim().replace(/[.!]+$/, ''), m;
    ASCII_FIX.forEach(function (f) { t = t.replace(f[0], f[1]); });
    var l = t.toLocaleLowerCase('tr-TR');
    if (!t) return { type: 'none' };
    if (/^(arz et|arz ver|arz|tekmil ver|tekmil|listeyi oku|açık işler(i)?( oku)?|neler var|işleri oku)\b/.test(l)) return { type: 'arz' };
    if (/haftalık özet|haftayı özetle|haftanın özeti/.test(l)) return { type: 'weekly' };
    if ((m = t.match(/^(?:araştır|internette ara(?:ştır)?|webde ara|web'de ara|google'?la)\s*[:,]?\s+(.+)$/i))) return { type: 'research', q: m[1] };
    if ((m = t.match(/^(.+?)\s+(?:araştır|hakkında araştırma yap|hakkında bilgi ver)$/i))) return { type: 'research', q: m[1] };
    if (/\s(nedir|kimdir|ne demek|ne demektir|nerededir|nerede|nasıl yapılır|nasıl alınır|ne zaman)\??$/i.test(l) || /\?$/.test(l)) return { type: 'research', q: t.replace(/\?$/, '') };
    if ((m = t.match(/^(?:kapat|tamamla|bitir)\s*[:,]?\s+(.+)$/i)) || (m = t.match(/^(.+?)\s+(?:tamamlandı|bitti|kapat|kapatıldı|yapıldı|halledildi|tamam)$/i))) return { type: 'close', q: m[1] };
    var acil = false;
    if ((m = t.match(/^(?:acil(?:\s+olarak)?(?:\s+not(?:\s+al)?)?)\s*[:,]?\s+(.+)$/i))) { acil = true; t = m[1]; l = t.toLocaleLowerCase('tr-TR'); }
    if ((m = t.match(/^(?:not al|not et|not|ekle|kaydet|yaz|takibe al)\s*[:,]?\s+(.+)$/i))) { t = m[1]; l = t.toLocaleLowerCase('tr-TR'); }
    if (/hatırlat/.test(l)) {
      var body = t.replace(/\s*(bana\s+)?(?:hatırlat(?:ır mısın|ır mısınız|ma kur|ma ekle|ma)?|hatırlatın)\s*/i, ' ').trim();
      var w = parseWhen(body);
      if (!w) return { type: 'remind-notime', text: body, acil: acil };
      var txt = w.rest.replace(/^(?:için|de|da)\s+/i, '').replace(/\s+(?:için)$/i, '').trim();
      return { type: 'remind', text: txt || 'Hatırlatma', at: w.at, acil: acil };
    }
    return { type: 'add', text: t, acil: acil };
  }
  window.__turanParse = parseCommand; // test için
  // ---------- v1.5.1 komut katmanı: çevrimdışı niyet çözümleyici (intent.js) + isteğe bağlı bulut ----------
  var TI = window.TuranIntent, pendingQ = null, lastCmdAt = 0, cloudSeq = 0, cloudWait = {};
  function vreply(msg, fromVoice, expectAnswer) {
    reply(msg);
    if (fromVoice && (expectAnswer || contMode)) { wantRelisten = !!expectAnswer; if (!N) maybeRelisten(); }
  }
  function openItems() { refresh(); return state.items.filter(function (i) { return i.status === 'open'; }); }
  function dueText(d) { try { return new Intl.DateTimeFormat('tr-TR', { timeZone: Sched.TZ, day: 'numeric', month: 'long', weekday: 'long' }).format(new Date(d + 'T12:00:00+03:00')); } catch (e) { return d; } }
  function doClose(it, fromVoice) {
    refresh(); var cur = find(it.id); if (!cur || cur.status !== 'open') { vreply(TI.SAY.notFound(it.text), fromVoice); return; }
    var before = clone(cur); cur.status = 'done'; cur.closed = new Date().toISOString(); save(); render();
    vreply(TI.SAY.closed(cur), fromVoice);
    toast('Kapatıldı: ' + cur.text, function () { revert(before); });
  }
  function closeFlow(q, fromVoice) {
    if (!q) { pendingQ = { type: 'close_ask', at: Date.now() }; vreply('Emredin komutanım, hangi görevi kapatayım?', fromVoice, true); return; }
    var d = TI.decideMatch(TI.matchTasks(q, openItems()));
    if (d.none) { vreply(TI.SAY.notFound(q), fromVoice); return; }
    if (d.item && d.score >= 0.75) { doClose(d.item, fromVoice); return; }
    if (d.item) { pendingQ = { type: 'close_confirm', item: d.item, at: Date.now() }; vreply(TI.SAY.confirm(d.item), fromVoice, true); return; }
    pendingQ = { type: 'close_pick', options: d.options, at: Date.now() }; vreply(TI.SAY.ask(d.options), fromVoice, true);
  }
  function addTask(sl, fromVoice) {
    var extra = {}; if (sl.acil) extra.prio = 'acil'; if (sl.imp) extra.imp = true; if (sl.due) extra.due = sl.due; if (sl.detail) extra.detail = sl.detail;
    if (sl.rec) { extra.rec = sl.rec; if (!extra.due) extra.due = Sched.ymd(Sched.istParts()); extra.recDay = +extra.due.slice(8, 10); }
    var it = addItem(sl.text, extra);
    vreply(TI.SAY.added({ text: it.text, due: sl.due, dueText: sl.due ? dueText(sl.due) : '' }), fromVoice);
    toast('Görev kaydedildi.', undoAdd(it));
    return it;
  }
  function addNote(text, acil, fromVoice) {
    var it = addItem(text, acil ? { prio: 'acil' } : null);
    vreply(TI.SAY.noted(it), fromVoice); toast('Emredersiniz komutanım.', undoAdd(it));
  }
  function addRemind(text, at, acil, fromVoice) {
    var it = addItem(text, { remindAt: new Date(at).toISOString(), remindFired: false, prio: acil ? 'acil' : '' });
    vreply('Emredersiniz komutanım. “' + it.text + '” için ' + fmtDT(it.remindAt) + ' saatinde hatırlatacağım. Arz ederim.', fromVoice);
    toast('Hatırlatma kuruldu.', undoAdd(it));
  }
  var SET_NAME = { autoSpeak: 'Sesli okuma', contListen: 'Eller serbest dinleme', cloud: 'Bulut katmanı', speechRate: 'Konuşma hızı', wakeWord: 'Uyanma sözcüğü' };
  var DAY_NAME = { wd: 'hafta içi', sa: 'cumartesi', su: 'pazar' };
  function applySetting(st, fromVoice) {
    refresh();
    if (st.key === 'autoSpeak' || st.key === 'contListen' || st.key === 'wakeWord') {
      state.settings[st.key] = !!st.value; save(); fillSched();
      if (st.key === 'wakeWord' && N && N.setWakeWord) N.setWakeWord(!!st.value);
      if (st.key === 'contListen') { contMode = !!st.value; setVoiceBadge(); }
      vreply(TI.SAY.setting(SET_NAME[st.key] + (st.value ? ' açıldı' : ' kapatıldı')), fromVoice); return;
    }
    if (st.key === 'secureZone') {
      if (!N || !N.setSecureZone) { vreply('Komutanım, hassas bölge modu yalnızca Android uygulamasında var. Arz ederim.', fromVoice); return; }
      N.setSecureZone(!!st.value); renderSZ();
      vreply(TI.SAY.setting('Hassas bölge modu ' + (st.value ? 'açıldı; bulut, kamera ve ağ ses tanıma kapalı, yalnız çevrimdışı komutlar çalışıyor' : 'kapatıldı')), fromVoice); return;
    }
    if (st.key === 'cloud') {
      if (!N || !N.setCloud) { vreply('Komutanım, bulut katmanı yalnızca Android uygulamasında var. Arz ederim.', fromVoice); return; }
      var ci = cloudInfo();
      if (st.value && !ci.hasKey) { vreply('Komutanım, önce Ayarlar’da API anahtarı girmeniz gerekiyor. Arz ederim.', fromVoice); return; }
      N.setCloud(!!st.value); fillCloud();
      vreply(TI.SAY.setting('Bulut katmanı ' + (st.value ? 'açıldı; karmaşık istekler ' + (ci.host || 'servise') + ' adresine gidecek, Gizli Hat verisi asla gitmez' : 'kapatıldı; her şey telefonda işlenecek')), fromVoice); return;
    }
    if (st.key === 'speechRate') {
      var out = applySpeechRate(st);
      var Sp = window.TuranIntent && window.TuranIntent.Speech;
      var where = st.session ? 'yalnız bu oturum için' : 'kalıcı olarak';
      vreply(TI.SAY.setting('Konuşma hızı ' + where + ' ' + (Sp ? Sp.label(out.rate) : out.rate) + ' yapıldı'), fromVoice); return;
    }
    if (st.key === 'theme') {
      state.settings.theme = st.value; save(); applyTheme();
      vreply(TI.SAY.setting('Tema ' + ({ dark: 'koyu', light: 'açık', auto: 'otomatik' })[st.value] + ' yapıldı'), fromVoice); return;
    }
    if (st.key === 'schedule') {
      var d = state.settings.schedule[st.day] || (state.settings.schedule[st.day] = { arz: '', not: '', on: true });
      d[st.slot] = st.value; d.on = true; save(); fillSched(); render(); renderGLinks();
      vreply(TI.SAY.setting(cap(DAY_NAME[st.day]) + ' ' + (st.slot === 'arz' ? 'arz' : 'not hatırlatma') + ' saati ' + st.value + ' olarak ayarlandı'), fromVoice); return;
    }
    vreply('Komutanım, bu ayarı tanımadım. Arz ederim.', fromVoice);
  }
  function listFlow(which, fromVoice) {
    if (which === 'open') { closeVoice(); openArz(false); speak(); return; }
    refresh();
    var p = Sched.istParts(new Date()), today = TI.ymd(Date.now()), tom = TI.ymd(Date.now() + 86400000), its;
    if (which === 'closed') its = state.items.filter(function (i) { return i.status === 'done'; }).sort(function (a, b) { return (b.closed || '').localeCompare(a.closed || ''); }).slice(0, 8);
    else its = openItems().filter(function (i) {
      var rd = i.remindAt ? TI.ymd(Date.parse(i.remindAt)) : '';
      return which === 'urgent' ? i.prio === 'acil' : which === 'today' ? (i.due === today || rd === today || i.prio === 'acil') : (i.due === tom || rd === tom);
    });
    var title = { urgent: 'acil', today: 'bugünkü', tomorrow: 'yarınki', closed: 'son kapatılan' }[which];
    if (!its.length) { vreply('Komutanım, ' + title + ' görev yok. Arz ederim.', fromVoice); return; }
    vreply('Komutanım, ' + its.length + ' ' + title + ' görev var: ' + its.map(function (i, k) { return (k + 1) + ') ' + i.text; }).join('; ') + '. Arz ederim.', fromVoice);
    void p;
  }

  // ---------- v1.5.7 planlama + isteğe bağlı çevrimdışı sohbet modeli ----------
  var TP = window.TuranPlanner, chatSeq = 0, chatWait = {};
  window.__chatResult = function (id, r) { var f = chatWait[id]; delete chatWait[id]; if (f) f(r); };
  function chatInfo() { if (!N || !N.chatStatus) return {}; try { return JSON.parse(N.chatStatus()); } catch (e) { return {}; } }
  /** Etkin ve çalışabilir model var mı? (yoksa kural tabanlı yola düşülür) */
  function chatReady() { var c = chatInfo(); return !!(c.supported && c.active); }
  /** v1.5.8: tek yerden durum metni (Ayarlar + ana ekran): etkinse “Sohbet modeli: Gemma 3 1B — etkin”, değilse nedeni */
  function chatState(c) {
    c = c || chatInfo();
    var models = c.models || [], dl = models.filter(function (m) { return m.downloading; })[0], inst = models.filter(function (m) { return m.installed; });
    if (!N || !N.chatStatus) return { on: false, text: '' };
    if (!c.libOk) return { on: false, text: 'Sohbet modeli: kapalı — bu telefonda sohbet motoru yok (yalnız 64 bit ARM desteklenir).' };
    if (!c.cpuOk) return { on: false, text: 'Sohbet modeli: kapalı — işlemci ARMv8.2 dotprod desteklemiyor; Turan kural tabanlı sohbetle çalışır.' };
    if (dl) return { on: false, text: 'Sohbet modeli: ' + dl.name.replace(/ \(.*\)/, '') + ' indiriliyor… (bitince kendiliğinden etkinleşir)' };
    if (c.active) {
      var t = 'Sohbet modeli: ' + (c.activeName || c.active) + ' — etkin';
      if (c.busy) t += ' · şu an düşünüyor…'; else if (c.loaded) t += ' · bellekte hazır';
      if (c.cpuHow === 'belirsiz') t += ' · işlemci türü doğrulanamadı, deneniyor';
      if (c.lastErr) t += ' · son denemede yüklenemedi: ' + c.lastErr;
      return { on: true, text: t };
    }
    if (inst.length) return { on: false, text: 'Sohbet modeli: kapalı — indirilen model var; Ayarlar’da “Kullan”a dokunun.' };
    return { on: false, text: 'Sohbet modeli: kapalı — henüz model indirilmedi (Ayarlar → Sohbet ve planlama modeli). Plan komutları kural tabanlı çalışır.' };
  }
  var aiTimer = null;
  function refreshAi() {
    if (!$('aiStatus')) return;
    var c = chatInfo(), st = chatState(c);
    $('aiStatus').textContent = st.text; $('aiStatus').classList.toggle('on', st.on);
    $('aiBar').classList.toggle('hidden', !N || !N.chatStatus);
    clearTimeout(aiTimer);
    if ((c.models || []).some(function (m) { return m.downloading; })) aiTimer = setTimeout(refreshAi, 2000);
    return c;
  }
  var askMode = '', goalMode = false;
  function chatOffReply() { var st = chatState(); return 'Komutanım, ' + st.text.replace(/^Sohbet modeli: /, 'sohbet modeli ').replace(/ — /, ': ') + ' Arz ederim.'; }
  function showModelTag(on) {
    var t = $('modelTag'); if (!t) return;
    var c = chatInfo(); t.textContent = on ? '🤖 Bu cevabı çevrimdışı sohbet modeli yazdı (' + (c.activeName || 'model') + '); kurallar ve sıralama uygulamadan.' : '';
    t.classList.toggle('hidden', !on);
  }
  function chatRaw(system, user, maxTok, cb, temp) {
    var id = 'c' + (++chatSeq), done = false;
    var timer = setTimeout(function () { if (!done) { done = true; delete chatWait[id]; try { N.chatAbort(); } catch (e) {} cb({ ok: false, err: 'zaman aşımı' }); } }, 150000);
    chatWait[id] = function (r) { if (done) return; done = true; clearTimeout(timer); cb(r || { ok: false, err: 'boş yanıt' }); };
    try { N.chatAsk(id, system || '', user, maxTok || 100, temp == null ? 0.1 : temp); } catch (e) { done = true; clearTimeout(timer); delete chatWait[id]; cb({ ok: false, err: String(e) }); }
  }
  var chatHistory = [];
  var DAYS_TR = ['pazar', 'pazartesi', 'salı', 'çarşamba', 'perşembe', 'cuma', 'cumartesi'];
  function pad2(n) { return (n < 10 ? '0' : '') + n; }
  function renderChatThread() {
    var box = $('chatThread'); if (!box) return;
    box.textContent = '';
    box.classList.toggle('hidden', !chatHistory.length);
    if ($('chatClearBtn')) $('chatClearBtn').classList.toggle('hidden', !chatHistory.length);
    chatHistory.forEach(function (m) {
      var d = document.createElement('div');
      d.className = 'chat-bubble ' + (m.role === 'user' ? 'user' : 'bot');
      d.textContent = m.text;
      if (m.note) {
        var n = document.createElement('div');
        n.className = 'chat-action-note';
        n.textContent = m.note;
        d.appendChild(n);
      }
      box.appendChild(d);
    });
    box.scrollTop = box.scrollHeight;
  }
  function pushChat(role, text, note) {
    var t = String(text || '').trim(); if (!t) return;
    chatHistory.push({ role: role, text: t, note: note || '' });
    if (chatHistory.length > 24) chatHistory = chatHistory.slice(-24);
    renderChatThread();
  }
  function buildLiveContext() {
    refresh();
    var p = Sched.istParts(new Date());
    var today = todayYmd();
    var dow = new Date(today + 'T12:00:00Z').getUTCDay();
    return {
      today: today,
      weekday: DAYS_TR[dow] || '',
      time: pad2(p.h) + ':' + pad2(p.m),
      items: state.items || [],
      settings: state.settings || {}
    };
  }
  function findBestOpenTask(target) {
    if (!target) return null;
    var d = TI.decideMatch(TI.matchTasks(target, openItems()));
    if (d && d.item) return d.item;
    return bestOpen(target);
  }
  function execSystemAction(act, fromVoice, quiet) {
    if (!act) return '';
    refresh();
    var t = act.type || act.tur;
    if (t === 'chatStyle') {
      var sk = act.value;
      setChatStyle(sk);
      var slbl = ({ fast: 'Hızlı', balanced: 'Orta Düşünme', social: 'Sosyal / Sohbet' })[sk] || sk;
      if (!quiet) { var cmsg = 'Emredersiniz komutanım, sohbet biçimi ' + slbl + ' olarak ayarlandı.'; pushChat('assistant', cmsg, '✓ Biçim: ' + slbl); vreply(cmsg, fromVoice); }
      return '✓ Biçim: ' + slbl;
    }
    if (t === 'theme' || t === 'tema') {
      var v = act.value || act.deger;
      state.settings.theme = v; save(); applyTheme();
      var lbl = ({ dark: 'koyu', light: 'açık', auto: 'otomatik' })[v] || v;
      if (!quiet) { var msg = 'Emredersiniz komutanım, tema ' + lbl + ' olarak ayarlandı.'; pushChat('assistant', msg, '✓ Tema: ' + lbl); vreply(msg, fromVoice); }
      return '✓ Tema: ' + lbl;
    }
    if (t === 'setting' || t === 'ayar') {
      var k = act.key || act.anahtar, val = act.value != null ? !!act.value : !!act.deger;
      state.settings[k] = val; save(); fillSched();
      if (k === 'wakeWord' && N && N.setWakeWord) N.setWakeWord(val);
      if (k === 'contListen') { contMode = val; setVoiceBadge(); refreshChatUi(); }
      var sn = SET_NAME[k] || k;
      if (!quiet) { var smsg = 'Emredersiniz komutanım, ' + sn.toLocaleLowerCase('tr-TR') + (val ? ' açıldı.' : ' kapatıldı.'); pushChat('assistant', smsg, '✓ ' + sn + ': ' + (val ? 'Açık' : 'Kapalı')); vreply(smsg, fromVoice); }
      return '✓ ' + sn + ': ' + (val ? 'Açık' : 'Kapalı');
    }
    if (t === 'tab' || t === 'sekme') {
      var view = act.view || act.hedef;
      if (view === 'gizli') {
        if (N && N.openGizli) { stopListen(); closeVoice(); N.openGizli(); return '✓ Gizli Hat açıldı'; }
        if (!quiet) vreply('Komutanım, Gizli Hat yalnızca Android uygulamasında.', fromVoice);
        return '';
      }
      show(view);
      if (act.section) {
        setTimeout(function () {
          var el = $(act.section) || document.querySelector('[data-sec="' + act.section + '"]') || $('schedCard') || $('chatCard');
          if (el && el.scrollIntoView) el.scrollIntoView({ behavior: 'smooth', block: 'start' });
        }, 120);
      }
      var vnames = { open: 'Açık işler', research: 'Araştır', arsiv: 'Arşiv', archive: 'Kapananlar', settings: 'Ayarlar', help: 'Yardım' };
      var vn = vnames[view] || view;
      if (!quiet) { closeVoice(); toast(vn + ' sekmesine geçildi.'); say('Emredersiniz komutanım, ' + vn + ' sekmesi açıldı.'); }
      return '✓ Sekme: ' + vn;
    }
    if (t === 'reprioritize' || t === 'gorev_oncelik') {
      var it = findBestOpenTask(act.target || act.hedef);
      if (!it) { if (!quiet) { var nf = 'Komutanım, “' + (act.target || act.hedef) + '” adında açık bir görev bulamadım.'; pushChat('assistant', nf); vreply(nf, fromVoice); } return ''; }
      var before = clone(it);
      if (act.acil != null) it.prio = act.acil ? 'acil' : '';
      if (act.imp != null || act.onemli != null) it.imp = !!(act.imp != null ? act.imp : act.onemli);
      save(); render();
      var tag = act.acil === true ? 'acil' : act.acil === false ? 'normal öncelikli' : 'önemli';
      toast('Güncellendi: ' + it.text + ' (' + tag + ')', function () { revert(before); });
      if (!quiet) { var rm = 'Emredersiniz komutanım, “' + it.text + '” görevi ' + tag + ' olarak güncellendi.'; pushChat('assistant', rm, '✓ Öncelik: ' + it.text); vreply(rm, fromVoice); }
      return '✓ Öncelik: ' + it.text + ' (' + tag + ')';
    }
    if (t === 'task_delete' || t === 'gorev_sil') {
      var dit = findBestOpenTask(act.target || act.hedef);
      if (!dit) { if (!quiet) { var dnf = 'Komutanım, silinecek “' + (act.target || act.hedef) + '” görevi bulunamadı.'; pushChat('assistant', dnf); vreply(dnf, fromVoice); } return ''; }
      var dbefore = clone(dit);
      state.items = state.items.filter(function (x) { return x.id !== dit.id; });
      save(); render();
      toast('Silindi: ' + dit.text, function () { refresh(); state.items.push(dbefore); save(); render(); });
      if (!quiet) { var dm = 'Emredersiniz komutanım, “' + dit.text + '” görevi silindi (isterseniz geri alabilirsiniz).'; pushChat('assistant', dm, '✓ Silindi: ' + dit.text); vreply(dm, fromVoice); }
      return '✓ Silindi: ' + dit.text;
    }
    if (t === 'gorev_ekle') {
      var ex = {};
      if (act.acil) ex.prio = 'acil';
      if (act.onemli) ex.imp = true;
      if (act.tarih) ex.due = act.tarih;
      var nit = addItem(act.metin, ex);
      toast('Görev eklendi: ' + nit.text, undoAdd(nit));
      return '✓ Görev eklendi: ' + nit.text;
    }
    if (t === 'gorev_tamamla') {
      var cit = findBestOpenTask(act.hedef);
      if (!cit) return '';
      var cbefore = clone(cit); cit.status = 'done'; cit.closed = new Date().toISOString(); save(); render();
      toast('Tamamlandı: ' + cit.text, function () { revert(cbefore); });
      return '✓ Tamamlandı: ' + cit.text;
    }
    if (t === 'hatirlat') {
      var w = act.zaman ? parseWhen(act.zaman) : null;
      var at = w && w.at ? w.at : (Date.now() + 3600000);
      var rit = addItem(act.metin, { remindAt: new Date(at).toISOString(), remindFired: false });
      toast('Hatırlatma kuruldu: ' + rit.text, undoAdd(rit));
      return '✓ Hatırlatma: ' + rit.text;
    }
    if (t === 'plan_gun') { runPlanner({ mode: 'plan_day' }, fromVoice); return '✓ Günlük plan hazırlandı'; }
    if (t === 'plan_hafta') { runPlanner({ mode: 'plan_week' }, fromVoice); return '✓ Haftalık plan hazırlandı'; }
    if (t === 'hedef_bol') { runPlanner({ mode: 'breakdown', goal: act.hedef }, fromVoice); return '✓ Hedef planlanıyor: ' + act.hedef; }
    return '';
  }
  function executeLlmActions(actions, fromVoice) {
    if (!Array.isArray(actions) || !actions.length) return '';
    var notes = [];
    actions.forEach(function (a) {
      var n = execSystemAction(a, fromVoice, true);
      if (n) notes.push(n);
    });
    return notes.join(' · ');
  }
  function askChat(text, fromVoice, p) {
    var q = text.replace(/^\s*(sohbet|sor)\s*[:,]\s*/i, '').trim();
    var kind = TP.chatKind(q);
    if (kind === 'live') { pushChat('user', q); pushChat('assistant', TP.LIVE_REPLY); vreply(TP.LIVE_REPLY, fromVoice); return; }
    pushChat('user', q);
    reply('🤔 Turan düşünüyor…', true);
    var ctx = buildLiveContext();
    var pr = TP.buildConversationalPrompt(q, ctx, chatHistory.slice(0, -1), chatStyleKey());
    chatRaw(pr.system, pr.user, pr.maxTokens, function (r) {
      var parsed = r.ok ? TP.tidyConversational(r.text) : { text: '', actions: [] };
      var t = parsed.text;
      if (!t && !parsed.actions.length) {
        if (!r.ok) {
          var errMsg = 'Komutanım, yerel sohbet modeli yanıt veremedi (' + (r.err || 'boş') + ').';
          pushChat('assistant', errMsg); reply(errMsg, true);
          if (p && p.intent === 'unknown') addNote(p.slots.text, p.slots.acil, fromVoice);
          return;
        }
        t = 'Emredersiniz komutanım, sorunuzu biraz daha açık söyleyebilir misiniz?';
      }
      var actNote = executeLlmActions(parsed.actions, fromVoice);
      if (!t && actNote) t = 'Emredersiniz komutanım, isteğinizi uyguladım.';
      pushChat('assistant', t, actNote);
      reply('🤖 ' + t + (actNote ? '\n' + actNote : ''), true);
      showModelTag(true);
      say(t);
      refreshAi();
      if (fromVoice && contMode) { wantRelisten = true; if (!N) maybeRelisten(); }
    }, pr.temp);
  }
  // --- plan önerilerini onaylatma (değişiklik onaysız KAYDEDİLMEZ) ---
  function hidePlanCard() { if ($('planCard')) $('planCard').classList.add('hidden'); }
  function showPlanCard(props) {
    if (!$('planCard')) return;
    $('planProps').textContent = TP.describeProposals(props);
    $('planCard').classList.remove('hidden');
  }
  function applyPlan(props) {
    refresh(); var undo = [], n = 0, today = todayYmd();
    props.forEach(function (p) {
      if (p.op === 'due') {
        var it = find(p.id); if (!it || it.status !== 'open' || it.rec) return;
        undo.push({ before: clone(it) }); it.due = p.due; n++;
      } else if (p.op === 'add') {
        var x = Object.assign({ id: uid(), text: cap(p.text), created: new Date().toISOString(), status: 'open', closed: null }, p.due ? { due: p.due } : {}, p.detail ? { detail: p.detail } : {});
        state.items.push(x); undo.push({ added: x.id }); n++;
      }
    });
    save(); render(); void today;
    toast('Plan uygulandı komutanım (' + n + ' değişiklik).', function () {
      refresh(); undo.slice().reverse().forEach(function (u) {
        if (u.added) state.items = state.items.filter(function (z) { return z.id !== u.added; }); else revert(u.before);
      }); save(); render();
    });
    return n;
  }
  function askPlanConfirm(props, fromVoice, lead) {
    pendingQ = { type: 'plan_apply', props: props, at: Date.now() };
    showPlanCard(props);
    return lead;
  }
  function planFinish(full, spoken, props, fromVoice) {
    reply(full, true);
    var ask = props && props.length;
    if (ask) { askPlanConfirm(props, fromVoice); spoken += ' ' + props.length + ' değişiklik öneriyorum; onaylıyor musunuz komutanım?'; }
    else { hidePlanCard(); pendingQ = null; }
    say(spoken);
    if (fromVoice) { wantRelisten = !!ask; if (!N) maybeRelisten(); }
  }
  function runPlanner(pl, fromVoice) {
    var today = todayYmd(); refresh();
    hidePlanCard();
    if (pl.mode === 'breakdown') {
      if (!pl.goal) { pendingQ = { type: 'plan_goal', at: Date.now() }; vreply('Emredin komutanım, hangi hedefi adımlara bölelim?', fromVoice, true); return; }
      if (!chatReady()) { vreply('Komutanım, hedefi adımlara bölmek için sohbet modeli gerekli. Ayarlar → “Sohbet ve planlama modeli” bölümünden indirebilirsiniz. Arz ederim.', fromVoice); return; }
      reply('🤔 Turan planlıyor…', true);
      var bp = TP.buildBreakdownPrompt(pl.goal);
      chatRaw(bp.system, bp.user, bp.maxTokens, function (r) {
        var steps = r.ok ? TP.parseSteps(r.text, 5) : [];
        if (steps.length < 2) { reply('Komutanım, “' + pl.goal + '” için adımlar çıkarılamadı' + (r.ok ? '' : ' (' + (r.err || '') + ')') + '. Hedefi biraz daha açık yazarak tekrar deneyin. Arz ederim.', true); say('Komutanım, adımlar çıkarılamadı. Hedefi daha açık söyleyin.'); return; }
        var props = TP.breakdownProposals(pl.goal, steps, today);
        planFinish('Komutanım, “' + pl.goal + '” hedefini ' + steps.length + ' adıma böldüm:\n' + TP.describeProposals(props), 'Komutanım, ' + pl.goal + ' hedefini ' + steps.length + ' adıma böldüm. Birinci adım: ' + steps[0] + '.', props, fromVoice);
      }, bp.temp);
      return;
    }
    var plan = pl.mode === 'first' ? TP.first(state.items, today) : pl.mode === 'plan_week' ? TP.planWeek(state.items, today) : TP.planDay(state.items, today);
    var rule = TP.render(plan, today), props = plan.mode === 'first' ? [] : plan.proposals;
    var hasData = plan.mode === 'first' ? !!plan.pick : plan.mode === 'plan_day' ? plan.picks.length > 0 : plan.total > 0;
    if (!hasData || !chatReady()) { planFinish(rule, TP.speak(plan), props, fromVoice); return; }
    reply('🤔 Turan planı hazırlıyor…', true);
    var pr = TP.buildPrompt(plan);
    chatRaw(pr.system, pr.user, pr.maxTokens, function (r) {
      var nar = r.ok ? TP.tidyNarrative(String(r.text).split(/\n/)[0]) : '';
      // Doğrulama: görev adları dışında ad/sayı geçerse model metni gösterilmez, kural tabanlı metne düşülür
      var g = nar ? TP.grounded(nar, TP.planNames(plan)) : { ok: false };
      if (!nar || !g.ok) { if (nar) console.log('plan doğrulaması reddetti: ' + g.unknown.join(',')); planFinish(rule, TP.speak(plan), props, fromVoice); return; }
      var list = plan.mode === 'first' ? '▶ ' + plan.pick.text + (plan.pick.why ? ' — ' + plan.pick.why : '') : rule.split('\n').slice(1).join('\n');
      showModelTag(true); planFinish('🤖 ' + nar + '\n\n' + list, nar, props, fromVoice);
    }, pr.temp);
  }
  function planAnswer(raw, fromVoice) {
    var q = pendingQ, a = TI.parseAnswer(String(raw).replace(/\bkomutanım\b/ig, '').replace(/\buygula\b/ig, 'onayla').replace(/\s+/g, ' ').trim(), 1);
    if (q.type === 'plan_goal') {
      pendingQ = null; var g = TI.clean(raw);
      if (!g || /^(vazgeç|iptal|boş ver)$/i.test(g)) { vreply('Emredersiniz komutanım, vazgeçildi.', fromVoice); return true; }
      runPlanner({ mode: 'breakdown', goal: cap(g) }, fromVoice); return true;
    }
    if (a.yes) { pendingQ = null; hidePlanCard(); var n = applyPlan(q.props); vreply('Emredersiniz komutanım, plan uygulandı (' + n + ' değişiklik). Arz ederim.', fromVoice); return true; }
    if (a.no) { pendingQ = null; hidePlanCard(); vreply('Emredersiniz komutanım, değişiklik yapılmadı.', fromVoice); return true; }
    vreply('Komutanım, onaylıyor musunuz? “Evet” ya da “hayır” deyin.', fromVoice, true); return true;
  }
  if ($('planYes')) $('planYes').onclick = function () { if (pendingQ && pendingQ.type === 'plan_apply') { var q = pendingQ; pendingQ = null; hidePlanCard(); var n = applyPlan(q.props); reply('Emredersiniz komutanım, plan uygulandı (' + n + ' değişiklik). Arz ederim.'); } };
  if ($('planNo')) $('planNo').onclick = function () { pendingQ = null; hidePlanCard(); reply('Emredersiniz komutanım, değişiklik yapılmadı.', true); };
  window.__turanPlanner = { run: runPlanner, apply: applyPlan }; // test için

  var HELP = 'Komutanım, şunları çevrimdışı yapabilirim: “şu görevi kaydet”, “yarın toner sayımı görevi ekle”, “toner sayımını tamamladık kapat”, “not al: …”, ' +
    '“yarın 10’da raporu hatırlat”, “bugün ne var”, “acil işleri oku”, “karartma kırmızı” (sarı/siyah/normal), “hat aç”, “geri çek” (Gizli Hat’ta kuyruktaki son mesajı), “sesli okumayı aç”, “daha yavaş konuş”, “daha hızlı konuş”, “koyu temaya geç”, “hafta içi arz saatini 08:30 yap”, “her pazartesi nöbet çizelgesi görevi ekle”, “haftalık tekmil raporu çıkar”, “matrisi göster”, “önemli olarak bütçe planı görevini ekle”, “hassas bölge modunu aç”, “gizli hattı aç”, “bugünkü planımı hazırla”, “haftalık plan yap”, “önce hangisini yapayım”, “… hedefini adımlara böl” (plan için sohbet modeli gerekir), “Turan’a sor: bugün moralim bozuk” (indirilen sohbet modeli; ana ekrandaki 🤖 Turan’a sor ve 📅 Plan yap düğmeleri de aynı işi yapar). Arz ederim.';
  function handlePending(raw, fromVoice) {
    var q = pendingQ; if (!q) return false;
    if (Date.now() - q.at > (q.type === 'plan_apply' ? 600000 : 90000)) { pendingQ = null; hidePlanCard(); return false; }
    if (q.type === 'plan_apply' || q.type === 'plan_goal') {
      var npp = TI.parse(raw, {});
      var NEWP = { setting_keep: 1, note: 1, gizli_open: 1, geri_cek: 1, karartma: 1, hat_ac: 1, setting: 1, list: 1, weekly: 1, help: 1, remind: 1, remind_notime: 1, research: 1, report: 1, matrix: 1 };
      if (NEWP[npp.intent] || TP.detect(raw)) { pendingQ = null; hidePlanCard(); return false; }
      return planAnswer(raw, fromVoice);
    }
    // Bekleyen soruya cevap yerine açık bir yeni komut geldiyse soruyu bırak, komutu işle
    var np = TI.parse(raw, {});
    var NEWCMD = { setting_keep: 1, gizli_open: 1, geri_cek: 1, karartma: 1, hat_ac: 1, setting: 1, list: 1, weekly: 1, help: 1, remind: 1, remind_notime: 1, research: 1, report: 1, matrix: 1 };
    if (NEWCMD[np.intent] || (q.type !== 'ask_task' && (np.intent === 'task_add' || np.intent === 'note'))) { pendingQ = null; return false; }
    if (q.type === 'ask_task') {
      pendingQ = null;
      var t = TI.clean(raw); if (!t) return true;
      if (/^(vazgeç|iptal|boş ver)$/i.test(t)) { vreply('Emredersiniz komutanım, vazgeçildi.', fromVoice); return true; }
      if (q.kind === 'note') addNote(cap(t), false, fromVoice); else addTask(TI._taskSlots(t, false, {}), fromVoice);
      return true;
    }
    var a = TI.parseAnswer(raw, q.options ? q.options.length : 1);
    if (a.no) { pendingQ = null; vreply('Emredersiniz komutanım, kapatılmadı.', fromVoice); return true; }
    if (q.type === 'close_ask') { pendingQ = null; closeFlow(TI.clean(raw), fromVoice); return true; }
    if (q.type === 'close_confirm') { if (a.yes) { pendingQ = null; doClose(q.item, fromVoice); return true; } pendingQ = null; return false; }
    if (q.type === 'close_pick') {
      if (a.index != null && q.options[a.index]) { pendingQ = null; doClose(q.options[a.index], fromVoice); return true; }
      if (a.text) { var d = TI.decideMatch(TI.matchTasks(a.text, q.options)); if (d.item) { pendingQ = null; doClose(d.item, fromVoice); return true; } }
      vreply('Komutanım, birinci, ikinci ya da üçüncü diyebilirsiniz; vazgeçmek için “vazgeç” deyin.', fromVoice, true); return true;
    }
    pendingQ = null; return false;
  }
  function runCommand(raw, fromVoice) {
    var r0 = TP && TP.normalizeTranscript ? TP.normalizeTranscript(raw) : String(raw || '').trim();
    if (!r0) { $('voiceInput').focus(); return; }
    lastCmdAt = Date.now();
    if (/^\s*(turan\s*,?\s*)?(dur|dinlemeyi (bırak|kapat)|tamam turan|yeter|sus)\s*\.?$/i.test(r0)) { stopListen(); if (N) try { N.stopSpeak(); } catch (e) {} reply('Emredersiniz komutanım.', true); return; }
    if (pendingQ && handlePending(r0, fromVoice)) return;
    var forceCloud = /^\s*(turan\s*,?\s*)?(buluta sor|yapay zekâya sor|yapay zekaya sor)\s*[:,]?\s*/i.test(r0);
    var p = TI.parse(r0, {});
    // v1.6.0 "geri çek": yalnızca yerel; mesaj içeriği okunmaz, söylenmez
    if (p.intent === 'geri_cek') {
      if (!(N && N.gizliGeriCek)) { reply('Komutanım, geri çekme yalnızca Android uygulamasında. Arz ederim.'); return; }
      var gr = {}; try { gr = JSON.parse(N.gizliGeriCek()); } catch (e) {}
      reply(TI.SAY.geriCek(gr)); return;
    }
    // v1.5.9 Karartma / Hat aç: yalnızca yerel (Gizli Hat içeriğine dokunmaz)
    if (p.intent === 'karartma' || p.intent === 'hat_ac') {
      if (!(N && N.gizliKarartma)) { reply('Komutanım, Karartma yalnızca Android uygulamasında. Arz ederim.'); return; }
      var KN = ['NORMAL', 'SARI', 'KIRMIZI', 'SİYAH'], q0 = {}, r1 = {};
      try { q0 = JSON.parse(N.gizliKarartma('')); } catch (e) {}
      if (p.intent === 'hat_ac') {
        if (!q0.exists) { reply('Komutanım, Gizli Hat henüz kurulu değil. Önce Gizli Hat’ta kimlik oluşturun. Arz ederim.'); return; }
        try { r1 = JSON.parse(N.gizliKarartma('ac')); } catch (e) {}
        reply(TI.SAY.hatAc(q0.level === 3, KN[r1.level == null ? 2 : r1.level]));
      } else if (p.slots.level < 0) {
        reply('Komutanım, karartma seviyesi ' + KN[q0.level || 0] + '. Arz ederim.');
      } else {
        try { r1 = JSON.parse(N.gizliKarartma(String(p.slots.level))); } catch (e) {}
        reply(TI.SAY.karartma(r1.level == null ? p.slots.level : r1.level, r1.ok));
      }
      return;
    }
    // Gizli Hat: yalnızca yerel, bulut/çözümleme yok
    if (p.intent === 'cuzdan_open') {
      if (N && N.openGizliWallet) { reply(TI.SAY.cuzdan); stopListen(); closeVoice(); N.openGizliWallet(); }
      else reply('Komutanım, gizli cüzdan yalnızca Android uygulamasında. Arz ederim.');
      return;
    }
    if (p.intent === 'gizli_open') {
      if (N && N.openGizli) { reply(TI.SAY.gizli); stopListen(); closeVoice(); N.openGizli(); }
      else reply('Komutanım, Gizli Hat yalnızca Android uygulamasında. Arz ederim.');
      return;
    }
        if ($('voiceInput')) $('voiceInput').value = '';
    var pln = TP && TP.detect(r0);
    if (pln) { pushChat('user', r0); stopListen(); runPlanner(pln, fromVoice); return; }
    var sysAct = TP && TP.detectSystemAction && TP.detectSystemAction(r0);
    if (sysAct) { pushChat('user', r0); execSystemAction(sysAct, fromVoice, false); return; }
    // v1.9.0: açık "Turan'a sor: ..." / "sohbet: ..." öneki hâlâ çalışır ama artık ZORUNLU değil
    var asq = r0.match(/^\s*(?:turan\s*,?\s*)?(?:turan['’ ]?a\s+sor|sohbet|sor)\s*[:,]?\s+(\S.*)$/i);
    if (asq && TP && !forceCloud) {
      if (chatReady()) { stopListen(); askChat(asq[1], fromVoice, null); }
      else { refreshChatUi(); pushChat('user', asq[1]); vreply(chatOffReply(), fromVoice); }
      return;
    }
    if (forceCloud) { askCloud(r0.replace(/^\s*(turan\s*,?\s*)?(buluta sor|yapay zekâya sor|yapay zekaya sor)\s*[:,]?\s*/i, ''), fromVoice, p, true); return; }
    if (p.intent === 'setting_keep') {
      var keepMsg = 'Emredersiniz komutanım, bu ayarı değiştirmedim. Arz ederim.';
      pushChat('user', r0); pushChat('assistant', keepMsg); vreply(keepMsg, fromVoice); return;
    }
    if (p.intent === 'research' && p.localOnly) {
      var privateMsg = 'Komutanım, bu ayarı değiştirmedim. Ayarları Ayarlar ekranından görebilirsiniz. Arz ederim.';
      pushChat('user', r0); pushChat('assistant', privateMsg); vreply(privateMsg, fromVoice); return;
    }
    // İletişim komutları (ara / mesaj / arşive sor)
    if (window.TuranComm && (p.intent === 'unknown' || p.intent === 'research') && !/hat[ıi]rlat/i.test(r0)) {
      var cc = window.TuranComm.parse(r0);
      if (cc) { stopListen(); runComm(cc, r0); return; }
    }
    // Yerel model kapalıysa kısa kural tabanlı sohbet ("saat kaç", "teşekkürler", "nasılsın")
    if (!chatReady() && p.intent === 'unknown' && TI.SmallTalk) {
      var stk = TI.SmallTalk.reply(r0, { now: Date.now(), openCount: openItems().length, seed: Math.floor(Date.now() / 1000) });
      if (stk) { pushChat('user', r0); pushChat('assistant', stk); vreply(stk, fromVoice); return; }
    }
    // v1.9.0: Doğal Sohbet (Yapay Zeka) açıkken açıkça "araştır:" denmeyen tüm sorular ve serbest konuşmalar doğrudan yerel modele gider
    var explicitResearch = /(^|\s)(araştır|internette ara|webde ara|web'de ara|google'?la|hakkında araştırma yap|hakkında bilgi ver)/i.test(r0);
    var isConversational = (p.intent === 'research' && !explicitResearch) || p.intent === 'unknown';
    if (TP && isConversational && (naturalChatOn() || askMode === 'chat' || TP.looksLikeChat(r0))) {
      var ck = TP.chatKind(r0);
      if (ck === 'live') { pushChat('user', r0); pushChat('assistant', TP.LIVE_REPLY); vreply(TP.LIVE_REPLY, fromVoice); return; }
      if (chatReady()) { askChat(r0, fromVoice, p); return; }
      if (askMode === 'chat' || TP.looksLikeChat(r0)) {
        refreshChatUi();
        var offMsg = 'Komutanım, doğal sohbet için yerel yapay zeka modeli henüz etkin değil. Yukarıdaki düğmeden Gemma 3 1B modelini indirebilirsiniz; görev, planlama ve sistem düzenleme isteklerinizi şimdi de yerine getirebilirim.';
        pushChat('user', r0); pushChat('assistant', offMsg);
        vreply(offMsg, fromVoice); return;
      }
    }
    var sl = p.slots;
    switch (p.intent) {
      case 'none': $('voiceInput').focus(); return;
      case 'help': vreply(HELP, fromVoice); return;
      case 'setting': applySetting(sl, fromVoice); return;
      case 'weekly': stopListen(); closeVoice(); openWeekly(true); return;
      case 'list': if (sl.which === 'open') stopListen(); listFlow(sl.which, fromVoice); return;
      case 'research': stopListen(); closeVoice(); show('research'); $('resInput').value = sl.q; doResearch(sl.q, true); return;
      case 'remind_notime': vreply('Komutanım, ne zaman hatırlatayım? Örneğin “yarın saat 10’da ' + (sl.text || 'konuyu') + ' hatırlat”. Arz ederim.', fromVoice); $('voiceInput').value = ''; $('voiceInput').focus(); return;
      case 'remind': addRemind(sl.text, sl.at, sl.acil, fromVoice); return;
      case 'task_close': closeFlow(sl.q, fromVoice); return;
      case 'note': addNote(sl.text, sl.acil, fromVoice); return;
      case 'ask_task': pendingQ = { type: 'ask_task', kind: sl.kind, at: Date.now() }; vreply(TI.SAY.askTask(sl.kind), fromVoice, true); $('voiceInput').value = ''; return;
      case 'task_add': addTask(sl, fromVoice); return;
      case 'matrix':
        if (!window.TuranTasks) return;
        show('open'); setTaskView(sl.show ? 'matrix' : 'list');
        vreply(sl.show ? 'Emredersiniz komutanım. Acil/Önemli matrisi: ' + matrixSummary() + '. Arz ederim.' : 'Emredersiniz komutanım, liste görünümüne dönüldü.', fromVoice); return;
      case 'report':
        if (!N || !N.tekmil) { vreply('Komutanım, PDF tekmil raporu yalnızca Android uygulamasında var. Arz ederim.', fromVoice); return; }
        stopListen(); N.tekmil(sl.range, 'share'); vreply('Emredersiniz komutanım, ' + (sl.range === 'week' ? 'haftalık' : 'günlük') + ' tekmil raporu hazırlanıyor. Arz ederim.', fromVoice); return;
    }
    if (p.localOnly) { vreply('Komutanım, bu komut yalnız cihazda işlenir ve buluta gönderilmez. Arz ederim.', fromVoice); return; }
    // Tanınmayan / serbest istek: bulut açıksa ona sor, değilse (v1.4 davranışı) not al
    // v1.5.7: etkin çevrimdışı sohbet modeli varsa, serbest soru/sohbet ona gider (görev/not cümleleri değil)
    if (p.intent === 'unknown' && TP && TP.looksLikeChat(r0)) {
      if (TP.chatKind(r0) === 'live') { vreply(TP.LIVE_REPLY, fromVoice); return; }
      if (chatReady()) { askChat(r0, fromVoice, p); return; }
    }
    if (cloudReady()) { askCloud(r0, fromVoice, p); return; }
    addNote(sl.text, sl.acil, fromVoice);
  }
  window.__turanRun = runCommand; // test için
  window.__turanChat = { history: function () { return chatHistory.slice(); }, execAction: execSystemAction, context: buildLiveContext };

  // ---- Bulut katmanı (isteğe bağlı; yerel köprü yalnızca izinli verileri gönderir, Gizli Hat'a erişimi yoktur) ----
  function cloudInfo() { if (!N || !N.cloudStatus) return {}; try { return JSON.parse(N.cloudStatus()); } catch (e) { return {}; } }
  function cloudReady() { var c = cloudInfo(); return !!(c.enabled && c.hasKey && !c.secure) && navigator.onLine !== false; }
  function cloudCtx() {
    refresh();
    return {
      tasks: openItems().slice(-60).map(function (i) { return { id: i.id, text: i.text, due: i.due || '', prio: i.prio || '' }; }),
      settings: { autoSpeak: !!state.settings.autoSpeak, contListen: !!state.settings.contListen, theme: state.settings.theme || 'auto', schedule: state.settings.schedule },
      now: new Date().toISOString()
    };
  }
  window.__cloudResult = function (id, r) { var f = cloudWait[id]; delete cloudWait[id]; if (f) f(r); };
  function askCloud(text, fromVoice, p, forced) {
    var c = cloudInfo();
    if (!(c.enabled && c.hasKey) || c.secure || navigator.onLine === false) {
      var why = 'Komutanım, bulut katmanı ' + (!N || !N.cloudAsk ? 'bu sürümde yok' : c.secure ? 'hassas bölge modunda kapalı' : !c.hasKey ? 'için anahtar girilmemiş' : !c.enabled ? 'kapalı' : 'için internet yok');
      // Açıkça "buluta sor" denmişse not alınmaz, yalnız neden bildirilir
      if (forced) { vreply(why + '. Arz ederim.', fromVoice); return; }
      reply(why + '; komut telefonda işlendi.', true);
      if (p.intent === 'unknown') addNote(p.slots.text, p.slots.acil, fromVoice);
      return;
    }
    var id = 'q' + (++cloudSeq);
    reply('☁️ Buluta gönderiliyor (' + (c.host || '?') + ' · ' + (c.model || '') + ')…', true);
    var timer = setTimeout(function () { window.__cloudResult(id, { ok: false, err: 'zaman aşımı' }); }, 50000);
    cloudWait[id] = function (r) {
      clearTimeout(timer);
      if (!r.ok) {
        var why = r.policy ? 'Gizli Hat ile ilgili istekler buluta gönderilmez' : ('bulut kullanılamadı: ' + r.err);
        reply('Komutanım, ' + why + '; komut telefonda işlendi.', true);
        if (p.intent === 'unknown') addNote(p.slots.text, p.slots.acil, fromVoice);
        return;
      }
      var said = [];
      (r.actions || []).forEach(function (a) { var s = execCloud(a); if (s) said.push(s); });
      var msg = '☁️ ' + [r.text].concat(said).filter(Boolean).join(' ') + ((r.rejected || []).length ? ' (' + r.rejected.length + ' izinsiz işlem reddedildi)' : '');
      if (msg === '☁️ ') msg = '☁️ Komutanım, bulut bir işlem önermedi. Arz ederim.';
      reply(msg, true);
      say(msg.replace(/^☁️ /, ''));
      if (fromVoice && contMode) wantRelisten = false;
    };
    N.cloudAsk(id, text, JSON.stringify(cloudCtx()));
  }
  /** Bulutun doğrulanmış işlemlerini uygular (yerel köprü zaten izin listesiyle süzdü; burada da yalnızca bilinen işlemler). */
  function execCloud(a) {
    var g = a.args || {};
    switch (a.name) {
      case 'add_task': var it = addItem(g.text, Object.assign(g.due ? { due: g.due } : {}, g.detail ? { detail: g.detail } : {}, g.urgent ? { prio: 'acil' } : {})); toast('☁️ Görev kaydedildi.', undoAdd(it)); return '“' + it.text + '” kaydedildi.';
      case 'add_note': var nt = addItem(g.text); toast('☁️ Not alındı.', undoAdd(nt)); return 'Not alındı.';
      case 'set_reminder': var at = Date.parse(g.when.length <= 19 ? g.when + '+03:00' : g.when); if (isNaN(at)) return '';
        var rm = addItem(g.text, { remindAt: new Date(at).toISOString(), remindFired: false }); toast('☁️ Hatırlatma kuruldu.', undoAdd(rm)); return fmtDT(rm.remindAt) + ' için hatırlatma kuruldu.';
      case 'close_task':
        var t = g.task_id ? find(g.task_id) : null;
        if (!t && g.query) { var d = TI.decideMatch(TI.matchTasks(g.query, openItems())); t = d.item || null; }
        if (!t || t.status !== 'open') return 'Kapatılacak görev bulunamadı.';
        var before = clone(t); t.status = 'done'; t.closed = new Date().toISOString(); save(); render(); toast('☁️ Kapatıldı: ' + t.text, function () { revert(before); }); return '“' + t.text + '” kapatıldı.';
      case 'change_setting': if (g.key === 'theme' || g.key === 'autoSpeak' || g.key === 'contListen' || g.key === 'schedule') { applySettingQuiet(g); return 'Ayar güncellendi.'; } return '';
      case 'list_tasks': listFlow(g.filter || 'open', false); return '';
      case 'research': closeVoice(); show('research'); $('resInput').value = g.query; doResearch(g.query, false); return 'Araştırma açıldı.';
    }
    return '';
  }
  function applySettingQuiet(g) {
    refresh();
    if (g.key === 'theme') { state.settings.theme = g.value; save(); applyTheme(); }
    else if (g.key === 'schedule') { var d = state.settings.schedule[g.day]; if (d) { d[g.slot] = g.value; save(); fillSched(); render(); } }
    else { state.settings[g.key] = !!g.value; save(); fillSched(); }
  }
  function fillCloud() {
    if (!$('cloudCmd')) return;
    if (!N || !N.cloudStatus) { $('cloudCard').classList.add('hidden'); return; }
    var c = cloudInfo();
    $('cloudCmd').checked = !!c.enabled; $('cloudCmd').disabled = !c.hasKey && !c.enabled;
    $('cloudStatus').textContent = !c.hasKey ? 'Önce yukarıya API anahtarı girin. Anahtar telefonda Android Keystore ile şifreli saklanır.'
      : c.enabled ? '☁️ Açık: tanınmayan/serbest istekler ' + c.host + ' (' + c.model + ') adresine gider. Gizli Hat verisi asla gönderilmez.'
      : 'Kapalı: tüm komutlar telefonda (çevrimdışı) işlenir.';
  }
  if ($('cloudCmd')) $('cloudCmd').onchange = function () { if (N && N.setCloud) N.setCloud(this.checked); fillCloud(); };

  // ---------- Araştır ----------
  var fetchSeq = 0, fetchWait = {};
  window.__turanFetch = function (id, r) { var f = fetchWait[id]; delete fetchWait[id]; if (f) f(r); };
  window.__turanChat = function (id, r) { var f = fetchWait[id]; delete fetchWait[id]; if (f) f(r); };
  function getJSON(url) {
    if (N) return new Promise(function (res, rej) {
      var id = 'f' + (++fetchSeq); fetchWait[id] = function (r) { if (!r.ok) return rej(new Error(r.error || ('HTTP ' + r.status))); try { res(JSON.parse(r.body)); } catch (e) { rej(e); } };
      N.fetch(id, url);
    });
    return fetch(url).then(function (r) { if (!r.ok) throw new Error('HTTP ' + r.status); return r.json(); });
  }
  function aiAnswer(q, ctx) {
    return new Promise(function (res, rej) { var id = 'c' + (++fetchSeq); fetchWait[id] = function (r) { r.ok ? res(r.answer) : rej(new Error(r.error)); }; N.aiChat(id, q, ctx); });
  }
  function cleanQ(q) { return q.replace(/\b(nedir|kimdir|ne demek(tir)?|nerededir|nerede|hakkında|bilgi ver|nasıl)\b/gi, ' ').replace(/[?]/g, ' ').replace(/\s+/g, ' ').trim() || q; }
  var lastRes = null;
  function resCard(r, i) {
    return '<div class="card res" data-i="' + i + '"><div class="src">' + esc(r.src) + '</div>' + (r.title ? '<b>' + esc(r.title) + '</b>' : '') +
      '<p>' + esc(r.text) + '</p><div class="b">' + (r.url ? '<a class="btnlink" href="' + esc(r.url) + '" target="_blank" rel="noopener">↗ Kaynağı aç</a>' : '') +
      '<button data-r="speak">🔊 Oku</button><button data-r="note">📌 Not al</button></div></div>';
  }
  function doResearch(q, voice) {
    q = String(q || '').trim(); if (!q) { $('resInput').focus(); return; }
    addHist(q);
    var out = $('resOut'), cq = cleanQ(q), results = [], enc = encodeURIComponent;
    out.innerHTML = '<p class="muted">Araştırılıyor komutanım…</p>';
    var webLinks = '<div class="card"><b>Web\'de devam et</b><div class="b"><a class="btnlink" target="_blank" href="https://duckduckgo.com/?kl=tr-tr&q=' + enc(q) + '">DuckDuckGo</a>' +
      '<a class="btnlink" target="_blank" href="https://www.google.com/search?hl=tr&q=' + enc(q) + '">Google</a>' +
      '<a class="btnlink" target="_blank" href="https://tr.wikipedia.org/w/index.php?search=' + enc(cq) + '">Vikipedi</a></div></div>';
    var ddg = getJSON('https://api.duckduckgo.com/?q=' + enc(q) + '&format=json&no_html=1&skip_disambig=1&no_redirect=1').then(function (d) {
      if (d.Answer) results.push({ src: 'DuckDuckGo · Anlık cevap', text: String(d.Answer), url: d.AbstractURL || '' });
      if (d.AbstractText) results.push({ src: 'DuckDuckGo · ' + (d.AbstractSource || 'Özet') + ' (çoğunlukla İngilizce)', title: d.Heading || '', text: d.AbstractText, url: d.AbstractURL });
      if (d.Definition) results.push({ src: 'Tanım · ' + (d.DefinitionSource || ''), text: d.Definition, url: d.DefinitionURL });
      (d.RelatedTopics || []).filter(function (x) { return x.Text && x.Text.length > 30; }).slice(0, results.length ? 2 : 4).forEach(function (x) { results.push({ src: 'DuckDuckGo · İlgili', text: x.Text, url: x.FirstURL }); });
    }).catch(function () {});
    var wiki = getJSON('https://tr.wikipedia.org/w/api.php?action=query&list=search&format=json&utf8=1&srlimit=3&origin=*&srsearch=' + enc(cq)).then(function (d) {
      var hits = (d.query && d.query.search) || [];
      return Promise.all(hits.slice(0, 2).map(function (h, k) {
        return getJSON('https://tr.wikipedia.org/api/rest_v1/page/summary/' + enc(h.title.replace(/ /g, '_'))).then(function (s) {
          if (s.extract) results.push({ src: 'Vikipedi', title: s.title, text: s.extract, url: (s.content_urls && s.content_urls.mobile && s.content_urls.mobile.page) || ('https://tr.wikipedia.org/wiki/' + enc(h.title)), wiki: k });
        }).catch(function () {});
      }));
    }).catch(function () {});
    Promise.all([ddg, wiki]).then(function () {
      results.sort(function (a, b) { return (a.wiki === 0 ? -1 : 0) - (b.wiki === 0 ? -1 : 0); });
      lastRes = { q: q, results: results };
      var hasKey = N && !secureOn() && (function () { try { return aiCfg().hasKey; } catch (e) { return false; } })();
      if (!results.length) {
        out.innerHTML = '<div class="card"><p>Komutanım, “' + esc(q) + '” için hızlı kaynaklarda özet bulamadım.' + (hasKey ? '' : ' Aşağıdaki bağlantılarla web\'de arayabilirsiniz.') + ' Arz ederim.</p></div>' + (hasKey ? '<div id="aiBox" class="card"><p class="muted">Yapay zekâ cevabı hazırlanıyor…</p></div>' : '') + webLinks;
        if (voice) say('Komutanım, hızlı kaynaklarda özet bulamadım. Arz ederim.');
      } else {
        out.innerHTML = (hasKey ? '<div id="aiBox" class="card"><p class="muted">Yapay zekâ cevabı hazırlanıyor…</p></div>' : '') + results.map(resCard).join('') + webLinks;
        if (voice && !hasKey) say(firstSentences(results[0].text, 2));
      }
      if (hasKey) {
        var ctx = results.map(function (r) { return '- ' + r.src + (r.title ? ' (' + r.title + ')' : '') + ': ' + r.text.slice(0, 700); }).join('\n');
        aiAnswer(q, ctx).then(function (a) {
          lastRes.ai = a;
          $('aiBox').innerHTML = '<div class="src">Turan Asistan · yapay zekâ cevabı</div><p class="pw">' + esc(a) + '</p><div class="b"><button data-r="speak-ai">🔊 Oku</button><button data-r="note-ai">📌 Not al</button></div>';
          if (voice) say(a);
        }).catch(function (e) { $('aiBox').innerHTML = '<p class="muted small">Yapay zekâ cevabı alınamadı: ' + esc(e.message) + '</p>'; if (voice && results.length) say(firstSentences(results[0].text, 2)); });
      }
    });
  }
  function firstSentences(t, n) { var s = String(t).match(/[^.!?]+[.!?]+/g) || [t]; return s.slice(0, n).join(' ').trim(); }
  $('resForm').onsubmit = function (e) { e.preventDefault(); doResearch($('resInput').value); };
  $('resMic').onclick = function () { openVoice(true); };
  $('resOut').onclick = function (e) {
    var b = e.target.closest('button[data-r]'); if (!b || !lastRes) return;
    var act = b.dataset.r, card = b.closest('.res'), r = card ? lastRes.results[+card.dataset.i] : null;
    var text = act.indexOf('-ai') > 0 ? lastRes.ai : r.text;
    if (act.indexOf('speak') === 0) { say(text); return; }
    var it = addItem('Araştırma – ' + lastRes.q + ': ' + firstSentences(text, 2).slice(0, 300) + (r && r.url ? ' (' + r.url + ')' : ''));
    toast('Emredersiniz komutanım, not alındı.', undoAdd(it));
  };
  function getHist() { try { return JSON.parse(localStorage.getItem('turan-reshist') || '[]'); } catch (e) { return []; } }
  function addHist(q) { var h = getHist().filter(function (x) { return x !== q; }); h.unshift(q); try { localStorage.setItem('turan-reshist', JSON.stringify(h.slice(0, 8))); } catch (e) {} renderHist(); }
  function renderHist() {
    var h = getHist(); $('resHistWrap').classList.toggle('hidden', !h.length);
    $('resHist').innerHTML = h.map(function (q) { return '<button data-q="' + esc(q) + '">' + esc(q) + '</button>'; }).join('');
  }
  $('resHist').onclick = function (e) { var b = e.target.closest('button[data-q]'); if (b) { $('resInput').value = b.dataset.q; doResearch(b.dataset.q); } };

  // ---------- Haftalık özet ----------
  var weekPlain = '';
  function openWeekly(voice) {
    refresh();
    var now = Date.now(), since = now - 7 * 86400000, today = Sched.ymd(Sched.istParts()), in7 = Sched.ymd(Sched.istParts(new Date(now + 7 * 86400000)));
    var added = state.items.filter(function (i) { return Date.parse(i.created) >= since; });
    var done = state.items.filter(function (i) { return i.status === 'done' && i.closed && Date.parse(i.closed) >= since; });
    var dropped = state.items.filter(function (i) { return i.status === 'dropped' && i.closed && Date.parse(i.closed) >= since; });
    var open = state.items.filter(function (i) { return i.status === 'open'; });
    var acil = open.filter(function (i) { return i.prio === 'acil'; });
    var over = open.filter(function (i) { return i.due && i.due < today; });
    var soon = open.filter(function (i) { return i.due && i.due >= today && i.due <= in7; }).sort(function (a, b) { return a.due < b.due ? -1 : 1; });
    var oldest = open.slice().sort(function (a, b) { return a.created < b.created ? -1 : 1; })[0];
    var range = Sched.fmtDate(new Date(since).toISOString()) + ' – ' + Sched.fmtDate(new Date(now).toISOString());
    var L = [], H = [];
    function sec(title, arr) {
      if (!arr.length) return;
      L.push(title + ':'); arr.forEach(function (i) { L.push('• ' + Sched.itemLine(i)); });
      H.push('<p><b>' + esc(title) + ':</b></p><ul>' + arr.map(function (i) { return '<li>' + esc(Sched.itemLine(i)) + '</li>'; }).join('') + '</ul>');
    }
    var head = 'Emir eri Turan, tekmil veriyorum. Komutanım, müsaadenizle son 7 günün (' + range + ') özetini arz ediyorum:';
    var stats = 'Eklenen iş: ' + added.length + ' · Tamamlanan: ' + done.length + ' · Takipten çıkarılan: ' + dropped.length +
      ' · Açık: ' + open.length + (acil.length ? ' (acil ' + acil.length + ')' : '') + (over.length ? ' · Süresi geçen: ' + over.length : '');
    L.push(head, stats); H.push('<p>' + esc(head) + '</p><p class="stats">' + esc(stats) + '</p>');
    sec('Tamamlananlar', done); sec('Süresi geçenler', over); sec('Önümüzdeki 7 gün son tarihli', soon); sec('Acil açık işler', acil.filter(function (i) { return over.indexOf(i) < 0; }));
    if (oldest) { var d = Math.floor((now - Date.parse(oldest.created)) / 86400000); var o = 'En eski açık iş: ' + oldest.text + ' (' + (d ? d + ' gündür takipte' : 'bugün eklendi') + ')'; L.push(o); H.push('<p>' + esc(o) + '</p>'); }
    L.push(Sched.ARZ_TAIL); H.push('<p>' + Sched.ARZ_TAIL + '</p>');
    weekPlain = L.join('\n');
    $('weekText').innerHTML = H.join('');
    $('weekModal').classList.remove('hidden');
    if (voice) say(weekPlain.replace(/•/g, ''));
  }
  $('btnWeekly').onclick = function () { openWeekly(false); };
  $('weekSpeak').onclick = function () { say(weekPlain.replace(/•/g, '')); };
  $('weekShare').onclick = function () {
    if (N) { N.share(weekPlain, '[]'); return; }
    if (navigator.share) navigator.share({ title: 'Haftalık özet', text: weekPlain }).catch(function () {});
    else if (navigator.clipboard) navigator.clipboard.writeText(weekPlain).then(function () { toast('Panoya kopyalandı.'); });
  };
  $('weekOk').onclick = function () { $('weekModal').classList.add('hidden'); if (N) N.stopSpeak(); else if (window.TuranVoice && window.TuranVoice.stop) window.TuranVoice.stop(); };

  // ---------- Tema ----------
  var mq = window.matchMedia ? matchMedia('(prefers-color-scheme: dark)') : null;
  function applyTheme(night) {
    var t = state.settings.theme || 'auto';
    if (night === undefined) night = N ? (function () { try { return N.isNight(); } catch (e) { return false; } })() : !!(mq && mq.matches);
    var dark = t === 'dark' || (t === 'auto' && night);
    document.documentElement.classList.toggle('dark', dark);
    var meta = document.querySelector('meta[name=theme-color]'); if (meta) meta.content = dark ? '#151a10' : '#2e3a23';
    $('theme').value = t;
  }
  window.__turanTheme = function (n) { applyTheme(!!n); };
  if (mq && mq.addEventListener) mq.addEventListener('change', function () { if (!N) applyTheme(); });
  $('theme').onchange = function () { refresh(); state.settings.theme = this.value; save(); applyTheme(); };

  // ---------- Sürüm ve güncelleme ----------
  function fmtTime(ms) { return ms ? new Intl.DateTimeFormat('tr-TR', { timeZone: Sched.TZ, day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }).format(new Date(ms)) : 'henüz yapılmadı'; }
  function fillApp() {
    if (!N || !N.appInfo) return;
    var i = {}; try { i = JSON.parse(N.appInfo()); } catch (e) {}
    $('appVer').textContent = (i.versionName || '?') + ' (' + (i.versionCode || '?') + ')';
    $('updLast').textContent = fmtTime(i.lastCheck) + (i.lastResult ? ' · ' + i.lastResult : '');
  }
  window.__turanUpdate = function (r) {
    if (r.state === 'checking') $('updStatus').textContent = 'Kontrol ediliyor…';
    else if (r.state === 'none') $('updStatus').textContent = 'Komutanım, uygulama güncel.';
    else if (r.state === 'available') $('updStatus').textContent = 'Yeni sürüm var: ' + r.versionName;
    else if (r.state === 'error') $('updStatus').textContent = 'Kontrol edilemedi: ' + (r.error || '');
    fillApp();
  };
  if (N && N.checkUpdate) $('btnUpdate').onclick = function () { N.checkUpdate(); };
  fillApp();

  // ---------- Hızlı erişim ayarları ----------
  if (N) {
    $('persistOn').onchange = function () { N.setPersistent(this.checked); toast(this.checked ? 'Emredersiniz komutanım, kalıcı kısayol açıldı.' : 'Kalıcı kısayol kapatıldı.'); };
    $('btnWidget').onclick = function () { N.pinWidget(); };
    $('btnTile').onclick = function () { N.addTile(); };
    $('btnAssist').onclick = function () { N.openAssistantSettings(); };
  }

  // =====================================================================
  // ---------- v1.4: Arşiv tarama ----------
  var TC = window.TuranComm;
  var arch = { data: { colls: [], docs: [] }, cur: 0, seq: 0, wait: {}, last: null, timer: null };
  function archLoad() { if (!N) return; try { arch.data = JSON.parse(N.archiveList()); } catch (e) { arch.data = { colls: [], docs: [] }; } }
  function collOf(id) { return arch.data.colls.filter(function (c) { return c.id === id; })[0]; }
  function docsOf(id) { return arch.data.docs.filter(function (d) { return d.coll === id; }); }
  function fmtSize(b) { return b > 1048576 ? (b / 1048576).toFixed(1).replace('.', ',') + ' MB' : Math.max(1, Math.round(b / 1024)) + ' KB'; }
  function docLine(d) {
    var p = [fmtSize(d.size)];
    if (d.pages) p.push(d.pages + ' sayfa');
    if (d.ocr) p.push(d.ocr + ' sayfa OCR');
    return p.join(' · ');
  }
  function renderArsiv() {
    if (!N) return;
    archLoad();
    if (arch.cur && !collOf(arch.cur)) arch.cur = 0;
    $('arsivHome').classList.toggle('hidden', !!arch.cur);
    $('arsivBot').classList.toggle('hidden', !arch.cur);
    $('botCount').textContent = arch.data.colls.length;
    $('botEmpty').classList.toggle('hidden', arch.data.colls.length > 0);
    $('botList').innerHTML = arch.data.colls.map(function (c) {
      var busy = c.busy ? ' · <b>işleniyor</b>' : '';
      return '<li class="item" data-bot="' + c.id + '"><div class="t">📚 ' + esc(c.name) + '</div><div class="d">' + c.docs + ' belge · ' + c.pages + ' sayfa' + busy + '</div>' +
        (c.busy && c.pages ? '<div class="prog"><i style="width:' + Math.round(100 * c.done / Math.max(1, c.pages)) + '%"></i></div>' : '') + '</li>';
    }).join('');
    var any = arch.data.docs.some(function (d) { return d.status === 'queued' || d.status === 'running'; });
    if (arch.cur) {
      var c = collOf(arch.cur), ds = docsOf(arch.cur);
      $('botTitle').textContent = c.name;
      $('docCount').textContent = ds.length;
      $('docEmpty').classList.toggle('hidden', ds.length > 0);
      var ready = ds.filter(function (d) { return d.status === 'ok' || d.done > 0; }).length;
      $('askHint').textContent = !ds.length ? 'Önce PDF ekleyin komutanım.' : (ready < ds.length ? 'Belgeler okunuyor; işlenen sayfalar şimdiden aranabilir.' : (aiCfg().hasKey ? 'Cevaplar yapay zekâ ile, kaynak sayfa numaralarıyla hazırlanır.' : 'Yapay zekâ anahtarı yok: cevap, belgelerden kaynaklı alıntılarla verilir.'));
      $('docList').innerHTML = ds.map(function (d) {
        var st = '', pr = '';
        if (d.status === 'queued') st = '<div class="d">⏳ Sırada bekliyor</div>';
        if (d.status === 'running') { st = '<div class="d">⚙️ Okunuyor: ' + d.done + '/' + (d.pages || '?') + ' sayfa</div>'; pr = '<div class="prog"><i style="width:' + Math.round(100 * d.done / Math.max(1, d.pages)) + '%"></i></div>'; }
        if (d.status === 'error') st = '<div class="err">⚠ Okunamadı: ' + esc(d.error || '') + '</div>';
        return '<li class="item" data-doc="' + d.id + '"><div class="t">📕 ' + esc(d.name) + '</div><div class="d">' + docLine(d) + '</div>' + st + pr +
          '<div class="b"><button data-a="open">👁 Aç</button><button data-a="sum">📊 Analiz</button><button data-a="more" class="edit">⋯</button></div></li>';
      }).join('');
    }
    clearTimeout(arch.timer);
    if (any) arch.timer = setTimeout(function () { if ($('view-arsiv').classList.contains('active')) renderArsiv(); }, 2000);
  }
  var archThrottle = 0;
  window.__turanArchiveChanged = function () {
    var now = Date.now(); if (now - archThrottle < 800) return; archThrottle = now;
    if ($('view-arsiv').classList.contains('active')) renderArsiv();
  };
  window.__turanArchiveAdded = function (ok, err) {
    renderArsiv();
    if (ok) toast('Emredersiniz komutanım, ' + ok + ' PDF sıraya alındı; arka planda okunuyor.');
    if (err) alert('Bazı dosyalar eklenemedi:\n' + err);
  };
  function openBot(id) { arch.cur = id; try { localStorage.setItem('turan-lastbot', String(id)); } catch (e) {} if (arch.shown !== id) { $('askOut').innerHTML = ''; $('askInput').value = ''; arch.shown = id; } show('arsiv'); renderArsiv(); }
  function inputSheet(title, value, label, fn) {
    sheet(title, [{ html: '<input type="text" id="sheetInput" value="' + esc(value || '') + '" autocomplete="off">' },
      { label: label || 'Kaydet', primary: true, fn: function () { var v = $('sheetInput').value.trim(); if (v) fn(v); } }]);
    setTimeout(function () { var i = $('sheetInput'); if (i) { i.focus(); i.select(); } }, 80);
  }
  if (N) {
    $('botForm').onsubmit = function (e) {
      e.preventDefault(); var n = $('botName').value.trim(); if (!n) { $('botName').focus(); return; }
      var id = N.archiveCreate(n); $('botName').value = ''; openBot(id);
      toast('Emredersiniz komutanım, “' + n + '” botu kuruldu. Şimdi PDF ekleyin.');
    };
    $('botList').onclick = function (e) { var li = e.target.closest('[data-bot]'); if (li) openBot(+li.dataset.bot); };
    $('botBack').onclick = function () { arch.cur = 0; renderArsiv(); };
    $('docAdd').onclick = function () { N.archivePick(arch.cur); };
    $('botSum').onclick = function () { archSummary(arch.cur, 0); };
    $('botMore').onclick = function () {
      var c = collOf(arch.cur); if (!c) return;
      sheet(c.name, [
        { label: '✎ Yeniden adlandır', fn: function () { inputSheet('Bot adı', c.name, 'Kaydet', function (v) { N.archiveRename(c.id, v); renderArsiv(); }); } },
        { label: '🗑 Botu ve tüm belgelerini sil', fn: function () { setTimeout(function () { if (confirm(c.docs ? '“' + c.name + '” botu ve içindeki ' + c.docs + ' belge silinsin mi komutanım?' : '“' + c.name + '” botu silinsin mi komutanım?')) { N.archiveDelete(c.id); arch.cur = 0; setTimeout(renderArsiv, 300); toast('Bot silindi.'); } }, 80); } }]);
    };
    $('docList').onclick = function (e) {
      var b = e.target.closest('button[data-a]'), li = e.target.closest('[data-doc]'); if (!b || !li) return;
      var d = arch.data.docs.filter(function (x) { return x.id === +li.dataset.doc; })[0]; if (!d) return;
      if (b.dataset.a === 'open') N.archiveOpen(d.id);
      else if (b.dataset.a === 'sum') archSummary(d.coll, d.id);
      else sheet(d.name, [
        { label: '✎ Yeniden adlandır', fn: function () { inputSheet('Belge adı', d.name, 'Kaydet', function (v) { N.docRename(d.id, v); renderArsiv(); }); } },
        { label: '⟳ Yeniden oku', fn: function () { N.archiveRetry(d.id); renderArsiv(); } },
        { label: '🗑 Belgeyi sil', fn: function () { setTimeout(function () { if (confirm('“' + d.name + '” arşivden silinsin mi komutanım?')) { N.docDelete(d.id); setTimeout(renderArsiv, 300); } }, 80); } }]);
    };
    $('askForm').onsubmit = function (e) { e.preventDefault(); $('askInput').blur(); archAsk(arch.cur, $('askInput').value, false); };
    $('askMic').onclick = function () { N.listenTo('arsiv'); };
    document.querySelector('.tabs button[data-view=arsiv]').addEventListener('click', renderArsiv);
  }
  window.__turanHeard = function (tag, t) {
    if (tag === 'arsiv') { if (t) { $('askInput').value = t; archAsk(arch.cur, t, true); } return; }
    if (tag === 'comm') { var ta = $('commText'); if (ta && t) { ta.value = TC.convertBody(t); } }
  };
  window.__turanArchive = function (req, r) { var f = arch.wait[req]; delete arch.wait[req]; if (f) f(r); };
  function archCall(fn) { return new Promise(function (res) { var id = 'q' + (++arch.seq); arch.wait[id] = res; fn(id); }); }
  function archAsk(coll, q, voice) {
    q = String(q || '').trim(); if (!q) { $('askInput').focus(); return; }
    var out = $('askOut');
    out.innerHTML = '<p class="muted">Arşiv taranıyor komutanım…</p>';
    archCall(function (id) { N.archiveAsk(id, coll, q); }).then(function (r) {
      if (!r.ok) { out.innerHTML = '<p class="err">Hata: ' + esc(r.error || '') + '</p>'; return; }
      arch.last = { q: q, r: r };
      var label = r.mode === 'ai' ? 'Turan Asistan · yapay zekâ cevabı (kaynaklı)' : r.mode === 'extract' ? 'Arşivden kaynaklı alıntılar' : 'Sonuç';
      var srcs = (r.sources || []).map(function (s) { return '<li><b>📕 ' + esc(s.name) + ' · s. ' + s.page + '</b><span class="sn">' + esc(s.snippet) + '</span></li>'; }).join('');
      out.innerHTML = '<div class="ans"><div class="src">' + label + '</div><p class="pw">' + esc(r.answer) + '</p>' +
        (r.aiError ? '<p class="muted small">Yapay zekâya ulaşılamadı (' + esc(r.aiError) + '); alıntılar gösterildi.</p>' : '') +
        '<div class="b"><button id="ansSpeak">🔊 Oku</button><button id="ansNote">📌 Not al</button></div>' +
        (srcs ? '<details' + (r.mode === 'ai' ? '' : ' open') + '><summary class="small">Kaynak bölümler (' + r.sources.length + ')</summary><ul class="srcs">' + srcs + '</ul></details>' : '') + '</div>';
      $('ansSpeak').onclick = function () { say(speakable(r.answer)); };
      $('ansNote').onclick = function () { var it = addItem('Arşiv – ' + q + ': ' + r.answer.replace(/\s+/g, ' ').slice(0, 400)); toast('Emredersiniz komutanım, not alındı.', undoAdd(it)); };
      if (voice) say(speakable(r.answer));
    });
  }
  function speakable(t) { return String(t).replace(/\[[^\]]{1,80}\]/g, '').replace(/—\s*[^\n]*?, s\. \d+/g, '').replace(/[•“”]/g, '').slice(0, 900); }
  var sumPlain = '';
  function archSummary(coll, doc) {
    $('sumTitle').textContent = 'Analiz hazırlanıyor…'; $('sumText').textContent = 'Komutanım, belgeler inceleniyor…'; $('sumModal').classList.remove('hidden');
    archCall(function (id) { N.archiveSummary(id, coll, doc); }).then(function (r) {
      if (!r.ok) { $('sumTitle').textContent = 'Analiz'; $('sumText').textContent = 'Komutanım, analiz yapılamadı: ' + (r.error || ''); return; }
      $('sumTitle').textContent = (doc ? 'Belge analizi: ' : 'Bot analizi: ') + r.title;
      sumPlain = r.text + (r.mode === 'ai' ? '\n\n' + r.stats : '');
      $('sumText').textContent = sumPlain;
    });
  }
  $('sumOk').onclick = function () { $('sumModal').classList.add('hidden'); if (N) N.stopSpeak(); };
  $('sumSpeak').onclick = function () { say(speakable(sumPlain)); };
  $('sumNote').onclick = function () { if (!sumPlain) return; var it = addItem($('sumTitle').textContent + ' – ' + sumPlain.replace(/\s+/g, ' ').slice(0, 500)); toast('Emredersiniz komutanım, not alındı.', undoAdd(it)); };
  function findBot(name) {
    archLoad();
    var cs = arch.data.colls; if (!cs.length) return null;
    if (name) {
      var f = TC.fold(name), best = null, bs = 0;
      cs.forEach(function (c) { var s = TC.scoreName(f, c.name) || (TC.fold(c.name).indexOf(f) >= 0 ? 50 : 0); if (s > bs) { bs = s; best = c; } });
      if (best) return best;
    }
    var last = +(localStorage.getItem('turan-lastbot') || 0);
    return collOf(arch.cur) || collOf(last) || (cs.length === 1 ? cs[0] : cs[0]);
  }
  // Paylaş → Arşive ekle
  function shareToArchive(files) {
    if (!N) return;
    archLoad();
    var pdfs = files.filter(function (m) { return /pdf/i.test(m.mime) || /\.pdf$/i.test(m.name); });
    if (!pdfs.length) { toast('Arşive yalnızca PDF eklenebilir komutanım.'); return; }
    var opts = arch.data.colls.map(function (c) { return { label: '📚 ' + c.name + ' (' + c.docs + ' belge)', fn: function () { N.archiveAddAtts(c.id, JSON.stringify(pdfs)); openBot(c.id); } }; });
    opts.push({ label: '＋ Yeni araştırma botu', primary: true, fn: function () { inputSheet('Yeni bot adı', '', 'Oluştur ve ekle', function (v) { var id = N.archiveCreate(v); N.archiveAddAtts(id, JSON.stringify(pdfs)); openBot(id); }); } });
    sheet(pdfs.length + ' PDF hangi araştırma botuna eklensin?', opts);
  }

  // ---------- v1.4: Arama / SMS / WhatsApp ----------
  function commSet() { state.settings.comm = Object.assign({ confirmCalls: true, channel: 'sms', waAuto: false }, state.settings.comm || {}); return state.settings.comm; }
  function permState() { try { return JSON.parse(N.permState()); } catch (e) { return {}; } }
  var permWait = {};
  window.__turanPerm = function (name, ok) { var f = permWait[name]; delete permWait[name]; if (f) f(!!ok); try { fillComm(); } catch (e) {} };
  window.__turanPermRefresh = function () { fillComm(); };
  function needPerm(name) {
    return new Promise(function (res) { if (permState()[name]) return res(true); permWait[name] = res; N.requestPerm(name); });
  }
  var contactsCache = null, contactsAt = 0, ctWait = {}, ctSeq = 0;
  window.__turanContacts = function (id, list) { var f = ctWait[id]; delete ctWait[id]; if (f) f(list || []); };
  function loadContacts() {
    if (contactsCache && Date.now() - contactsAt < 120000) return Promise.resolve(contactsCache);
    return new Promise(function (res) { var id = 'k' + (++ctSeq); ctWait[id] = function (l) { contactsCache = l; contactsAt = Date.now(); res(l); }; N.contacts(id); });
  }
  var TYPE_TR = { mobile: 'Cep', home: 'Ev', work: 'İş', other: 'Diğer' };
  function fmtNum(n) { return String(n); }
  function closeVoice() { $('voiceModal').classList.add('hidden'); }
  function runComm(c, raw) {
    try { document.activeElement && document.activeElement.blur(); } catch (e) {}
    if (c.type === 'archive') {
      if (!N) { reply('Komutanım, arşiv tarama ' + NA + '.'); return; }
      var b = findBot(c.bot);
      if (!b) { reply('Komutanım, henüz araştırma botu yok. Arşiv bölümünden bir bot oluşturup PDF ekleyin. Arz ederim.'); return; }
      closeVoice(); openBot(b.id); $('askInput').value = c.q; archAsk(b.id, c.q, true);
      return;
    }
    if (!N) { reply('Komutanım, arama ve mesaj komutları ' + NA + '.'); return; }
    reply('Rehberde aranıyor komutanım…', true);
    needPerm('contacts').then(function (ok) {
      if (!ok) {
        if (c.type === 'msg' && !c.strong) return runBasic(raw);
        reply('Komutanım, rehber izni olmadan kişiyi bulamıyorum. Ayarlar → Arama, mesaj ve WhatsApp bölümünden izin verebilirsiniz. Arz ederim.');
        return;
      }
      loadContacts().then(function (list) {
        var best = null, opt = null;
        (c.options || [{ who: c.who, body: c.body }]).forEach(function (o) {
          var m = TC.matchContacts(list, o.who);
          if (m.length && (!best || m[0].score > best[0].score)) { best = m; opt = o; }
        });
        if (!best) {
          if (c.type === 'msg' && !c.strong) return runBasic(raw);
          var nm = TC.nameCandidates(c.who)[0] || c.who;
          reply('Komutanım, rehberde “' + cap(nm) + '” adında bir kişi bulamadım. Arz ederim.');
          return;
        }
        var job = { type: c.type, body: opt.body || '', channel: c.type === 'msg' ? (c.channel || commSet().channel) : null };
        if (best.length === 1) return chooseNumber(best[0].c, job);
        say('Komutanım, birden fazla kişi buldum. Hangisi?');
        sheet('Hangi kişi komutanım?', best.map(function (r) {
          var n = TC.pickNumbers(r.c, job.type)[0];
          return { label: '👤 ' + r.c.name + (n ? '  ·  ' + fmtNum(n.n) : ''), fn: function () { chooseNumber(r.c, job); } };
        }));
      });
    });
  }
  function chooseNumber(ct, job) {
    var nums = TC.pickNumbers(ct, job.type);
    if (!nums.length) { reply('Komutanım, ' + ct.name + ' için kayıtlı numara yok. Arz ederim.'); return; }
    job.name = ct.name;
    if (nums.length === 1) { job.num = nums[0].n; return confirmJob(job); }
    say('Komutanım, ' + ct.name + ' için birden fazla numara var. Hangisi?');
    sheet(ct.name + ' – hangi numara?', nums.map(function (n) { return { label: (TYPE_TR[n.t] || '') + ': ' + fmtNum(n.n), fn: function () { job.num = n.n; confirmJob(job); } }; }));
  }
  function chanName(ch) { return ch === 'wa' ? 'WhatsApp' : 'SMS'; }
  function confirmJob(job) {
    if (job.type === 'call') {
      if (!commSet().confirmCalls) return doCall(job);
      var q = job.name + ' aransın mı komutanım?';
      reply(q, true); say(q);
      sheet('Arama onayı', [{ html: '<p class="who">📞 <b>' + esc(job.name) + '</b><small>' + esc(job.num) + '</small></p><p>' + esc(job.name) + ' aransın mı?</p>' },
        { label: '📞 Evet, ara', primary: true, fn: function () { doCall(job); } },
        { label: 'Vazgeç', fn: function () { reply('İptal edildi komutanım, arama yapılmadı.', true); } }]);
      return;
    }
    var body = job.body;
    var q = body ? TC.dative(job.name) + ' “' + body + '” mesajı ' + (job.channel === 'wa' ? 'WhatsApp\'tan ' : '') + 'gönderilsin mi?' : TC.dative(job.name) + ' ne yazayım komutanım?';
    reply(q, true); say(q);
    sheet(chanName(job.channel) + ' mesajı – onay', [
      { html: '<p class="who">' + (job.channel === 'wa' ? '🟢' : '✉️') + ' <b>' + esc(job.name) + '</b><small>' + esc(job.num) + ' · ' + chanName(job.channel) + '</small></p>' +
        '<p>' + esc(body ? TC.dative(job.name) + ' bu mesaj gönderilsin mi?' : TC.dative(job.name) + ' ne yazayım komutanım?') + '</p><textarea id="commText" placeholder="Mesaj metni…">' + esc(body) + '</textarea><div class="row2"><button type="button" id="commMic">🎤 Sesle yaz</button></div>' },
      { label: (job.channel === 'wa' ? '🟢 WhatsApp\'ta gönder' : '✉️ SMS gönder'), primary: true, fn: function () { job.body = $('commText').value.trim(); if (!job.body) { toast('Mesaj boş komutanım.'); return; } doSend(job); } },
      { label: '⇄ ' + (job.channel === 'wa' ? 'SMS' : 'WhatsApp') + ' ile gönder', keep: true, fn: function () { job.body = $('commText').value.trim(); job.channel = job.channel === 'wa' ? 'sms' : 'wa'; confirmJob(job); } },
      { label: 'Vazgeç', fn: function () { reply('Emredersiniz komutanım, mesaj gönderilmedi.', true); } }]);
    $('commMic').onclick = function () { N.listenTo('comm'); };
    if (!body) setTimeout(function () { var t = $('commText'); if (t) t.focus(); }, 100);
  }
  function doCall(job) {
    closeVoice();
    needPerm('call').then(function () {
      N.call(job.num);
      say('Emredersiniz komutanım, ' + job.name + ' aranıyor.');
    });
  }
  var smsWait = {}, smsSeq = 0;
  window.__turanSmsResult = function (id, r) { var f = smsWait[id]; delete smsWait[id]; if (f) f(r); };
  function doSend(job) {
    if (job.channel === 'wa') {
      var mode = N.whatsapp(job.num, job.body, !!commSet().waAuto);
      var msg = mode === 'auto' ? 'Emredersiniz komutanım, WhatsApp\'ta ' + job.name + ' sohbetini açtım; mesaj otomatik gönderilecek.'
        : mode === 'app' ? 'Emredersiniz komutanım, mesaj WhatsApp\'ta hazır; Gönder\'e basmanız yeterli.'
        : 'Komutanım, telefonda WhatsApp bulunamadı; WhatsApp bağlantısını tarayıcıda açtım.';
      reply(msg, true); toast(msg); closeVoice();
      return;
    }
    needPerm('sms').then(function () {
      var id = 's' + (++smsSeq);
      smsWait[id] = function (r) {
        var m = r === 'ok' ? 'Emredersiniz komutanım, mesaj ' + TC.dative(job.name) + ' gönderildi.'
          : r === 'compose' ? 'Komutanım, mesajı mesaj uygulamasında hazırladım; göndermek için Gönder\'e basın.'
          : 'Komutanım, mesaj gönderilemedi. Şebeke veya SIM durumunu kontrol edin. Arz ederim.';
        reply(m, true); toast(m); say(m);
      };
      N.sms(id, job.num, job.body);
      closeVoice();
    });
  }
  function permTxt(ok) { return ok ? 'verildi ✔' : 'verilmedi ✖'; }
  function fillComm() {
    if (!N) return;
    var p = permState(), cs = commSet();
    $('pContacts').textContent = permTxt(p.contacts); $('pCall').textContent = permTxt(p.call); $('pSms').textContent = permTxt(p.sms);
    $('pWa').textContent = p.wa ? 'yüklü ✔' : 'yüklü değil';
    $('pWaSvc').textContent = p.waService ? 'açık ✔' : 'kapalı';
    $('btnPContacts').classList.toggle('hidden', !!p.contacts); $('btnPCall').classList.toggle('hidden', !!p.call); $('btnPSms').classList.toggle('hidden', !!p.sms || p.telephony === false);
    $('commChannel').value = cs.channel; $('commNoConfirm').checked = !cs.confirmCalls; $('commWaAuto').checked = !!cs.waAuto;
  }
  if (N) {
    $('btnPContacts').onclick = function () { N.requestPerm('contacts'); };
    $('btnPCall').onclick = function () { N.requestPerm('call'); };
    $('btnPSms').onclick = function () { N.requestPerm('sms'); };
    $('btnWaSvc').onclick = function () { N.openAccessibility(); };
    $('commChannel').onchange = function () { refresh(); commSet().channel = this.value; save(); };
    $('commNoConfirm').onchange = function () { refresh(); commSet().confirmCalls = !this.checked; save(); };
    $('commWaAuto').onchange = function () {
      refresh(); commSet().waAuto = this.checked; save();
      if (this.checked && !permState().waService) {
        sheet('Turan WhatsApp gönderici', [{ html: '<p>Komutanım, otomatik gönderme için erişilebilirlik hizmetini açmanız gerekiyor:</p><ol class="cmds small"><li>Açılacak ekranda <b>Yüklü uygulamalar</b> → <b>Turan WhatsApp gönderici</b> → Aç.</li><li>Seçenek gri / “Kısıtlanmış ayar” ise: Ayarlar → Uygulamalar → Turan Asistan → ⋮ → <b>Kısıtlanmış ayarlara izin ver</b>, sonra tekrar deneyin.</li></ol><p class="muted small">Hizmet yalnızca onayladığınız mesajda Gönder\'e basar; başka hiçbir şeyi okumaz.</p>' },
          { label: 'Erişilebilirlik ayarlarını aç', primary: true, fn: function () { N.openAccessibility(); } },
          { label: 'Uygulama bilgisi (kısıtlanmış ayarlar)', fn: function () { N.openAppDetails(); } }]);
      }
    };
  }

  if (N) {
    $('gizliOpen').onclick = function () { N.openGizli(); };
    document.querySelector('.tabs button[data-view=settings]').addEventListener('click', fillComm);
  }
  window.__turanComm = TC; // test için

  // ---------- v1.5.1 tekmil raporu, uygulama kilidi, hassas bölge modu ----------
  function secureOn() { try { return !!(N && N.secureZone && N.secureZone()); } catch (e) { return false; } }
  function renderSZ() {
    var on = secureOn();
    $('szBanner').classList.toggle('hidden', !on);
    document.documentElement.classList.toggle('secure', on);
    if ($('szOn')) $('szOn').checked = on;
    fillCloud();
  }
  window.__turanSecureZone = function () { renderSZ(); };
  function fillLock() {
    if (!N || !N.lockInfo) return;
    var l = {}; try { l = JSON.parse(N.lockInfo()); } catch (e) {}
    $('lockOn').checked = !!l.enabled; $('lockTimeout').value = String(l.timeout == null ? 1 : l.timeout);
    $('lockStatus').textContent = !l.deviceSecure ? 'Telefonda ekran kilidi tanımlı değil; uygulama kilidi için önce telefona PIN/desen/parmak izi tanımlayın.'
      : l.enabled ? 'Açık: uygulama açılışta ve arka plandan dönüşte doğrulama ister.' : 'Kapalı.';
  }
  if (N && N.lockInfo) {
    var setLock = function () { var err = N.setLock($('lockOn').checked, +$('lockTimeout').value); if (err) { toast(err); } fillLock(); };
    $('lockOn').onchange = setLock; $('lockTimeout').onchange = setLock;
    $('szOn').onchange = function () { N.setSecureZone(this.checked); renderSZ(); toast(this.checked ? '🛡 Hassas bölge modu açıldı komutanım.' : 'Hassas bölge modu kapatıldı komutanım.'); };
    $('szOff').onclick = function () { N.setSecureZone(false); renderSZ(); toast('Hassas bölge modu kapatıldı komutanım.'); };
    $('btnTekmil').onclick = function () { $('tekmilStatus').textContent = ''; $('tekmilModal').classList.remove('hidden'); };
    var tkRange = function () { var r = document.querySelector('input[name=tkRange]:checked'); return r ? r.value : 'today'; };
    $('tekmilShare').onclick = function () { $('tekmilStatus').textContent = 'Hazırlanıyor…'; N.tekmil(tkRange(), 'share'); };
    $('tekmilSave').onclick = function () { $('tekmilStatus').textContent = 'Hazırlanıyor…'; N.tekmil(tkRange(), 'save'); };
    $('tekmilCancel').onclick = function () { $('tekmilModal').classList.add('hidden'); };
    window.__turanTekmil = function (ok, name) { $('tekmilStatus').textContent = ok ? '📄 ' + name + ' hazır.' : 'Rapor hazırlanamadı: ' + name; if (ok) setTimeout(function () { $('tekmilModal').classList.add('hidden'); }, 1200); };
  } else { $('szBanner').classList.add('hidden'); }


  // ---- Ayarlar: sohbet modeli seçici ----
  var chatTimer = null;
  function fmtGb(mb) { return mb >= 1000 ? (mb / 1000).toFixed(2).replace(/0$/, '').replace('.', ',') + ' GB' : mb + ' MB'; }
  function fillChat() {
    if (!$('chatCard') || !N || !N.chatStatus) { if ($('chatCard')) $('chatCard').classList.add('hidden'); return; }
    var c = chatInfo(), busyDl = false, h = '';
    (c.models || []).forEach(function (m) {
      var on = c.active === m.id;
      h += '<div class="card" style="margin:8px 0" data-m="' + esc(m.id) + '"><b>' + esc(m.name) + '</b>' + (m.recommended ? ' <span class="tag">⭐ önerilen</span>' : '') + (on ? ' <span class="tag">✔ kullanılıyor</span>' : '') +
        '<div class="muted small">İndirme ' + fmtGb(m.sizeMb) + ' · çalışırken ≈' + fmtGb(m.ramMb) + ' bellek · ' + esc(m.note) + '</div>';
      if (!m.ramOk) h += '<div class="muted small">⚠ Bu telefonun belleği (' + fmtGb(c.totalRamMb || 0) + ') bu model için sınırda; yavaş çalışabilir ya da yüklenemeyebilir.</div>';
      if (m.downloading) {
        busyDl = true;
        h += '<progress max="' + m.total + '" value="' + m.done + '" style="width:100%"></progress><div class="muted small">' + fmtGb(Math.round(m.done / 1e6)) + ' / ' + fmtGb(m.sizeMb) + '</div><button class="wide" data-act="cancel">İndirmeyi durdur</button>';
      } else if (m.installed) {
        h += '<div class="actions">' + (on ? '' : '<button class="primary" data-act="use">Kullan</button>') + '<button data-act="del">Sil</button></div>';
      } else {
        if (m.error && m.error !== 'iptal') h += '<div class="small" style="color:#b00020">İndirme hatası: ' + esc(m.error) + '</div>';
        if (m.partMb) h += '<div class="muted small">Yarım indirme var (' + fmtGb(m.partMb) + '); kaldığı yerden devam eder.</div>';
        h += '<button class="primary wide" data-act="dl">' + (m.partMb ? 'İndirmeye devam et' : 'İndir (' + fmtGb(m.sizeMb) + ')') + '</button>';
      }
      h += '</div>';
    });
    $('chatModels').innerHTML = h;
    $('chatOff').classList.toggle('hidden', !c.active);
    var cst = chatState(c); $('chatStatus').textContent = cst.text; $('chatStatus').style.fontWeight = cst.on ? '600' : ''; refreshAi();
    if (fillChat.wasDl && !busyDl && c.active) toast('Model indirildi ve etkinleşti komutanım: ' + (c.activeName || c.active) + '. Ana ekrandaki “Turan’a sor” ile deneyin.');
    fillChat.wasDl = busyDl;
    clearTimeout(chatTimer);
    if (busyDl) chatTimer = setTimeout(fillChat, 1000);
  }
  if ($('chatModels')) $('chatModels').onclick = function (e) {
    var b = e.target.closest('button[data-act]'); if (!b) return;
    var id = b.closest('[data-m]').dataset.m, act = b.dataset.act;
    if (act === 'dl') { var err = N.chatDownload(id); if (err) toast(err); }
    else if (act === 'cancel') N.chatCancel();
    else if (act === 'use') { N.chatSelect(id); toast('Sohbet modeli açıldı komutanım.'); }
    else if (act === 'del') { if (!confirm('Model dosyası silinsin mi? İsterseniz yeniden indirebilirsiniz.')) return; N.chatDelete(id); toast('Model silindi.'); }
    setTimeout(fillChat, 400);
  };
  if ($('chatOff')) $('chatOff').onclick = function () { N.chatSelect(''); toast('Sohbet modeli kapatıldı komutanım.'); setTimeout(fillChat, 300); };
  if (N && N.chatStatus) document.querySelector('.tabs button[data-view=settings]').addEventListener('click', fillChat);

  // ---------- Başlat ----------
  function route(url) {
    var v = new URLSearchParams((url || location.search).split('?')[1] || '').get('view');
    if (v === 'arz') { state.lastShown.arz = Sched.ymd(Sched.istParts()); save(); openArz(true); }
    else if (v === 'not') { state.lastShown.not = Sched.ymd(Sched.istParts()); save(); openNotAlma(); }
    else if (v === 'voice') { show('open'); openVoice(true); }
    else if (v === 'weekly') { show('open'); openWeekly(); }
    else if (v === 'arsiv') { show('arsiv'); renderArsiv(); }
    else if (v) show(v);
    if (v && !url) history.replaceState(null, '', location.pathname);
    return !!v;
  }
  window.__turanRoute = function (v) { refresh(); render(); route('?view=' + v); };
  window.__turanReload = function () { refresh(); render(); if (N) { renderSZ(); fillLock(); } notifStatus(); checkDue(true); if (N) { if ($('view-arsiv').classList.contains('active')) renderArsiv(); } };
  load(); if (N) { cleanupOrphans(); save(); } render(); fillSched(); notifStatus(); renderGLinks(); fillAi(); applyTheme(); renderHist();
  if (N) { fillComm(); fillLock(); renderSZ(); fillChat(); refreshAi(); try { N.archiveKick(); } catch (e) {} }
  if (!route()) checkDue(true);
  setInterval(function () { checkDue(false); renderNext(); }, 20000);
  document.addEventListener('visibilitychange', function () { if (document.visibilityState === 'visible') { checkDue(true); renderNext(); } });

  if ('serviceWorker' in navigator && location.protocol !== 'file:') {
    navigator.serviceWorker.register('sw.js').then(function () { mirror(); registerPeriodic(); }).catch(function () {});
    navigator.serviceWorker.addEventListener('message', function (e) { if (e.data && e.data.open) route(e.data.open); });
  }
})();
