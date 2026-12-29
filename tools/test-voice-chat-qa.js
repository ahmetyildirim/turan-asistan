#!/usr/bin/env node
/**
 * Turan Asistan — Otomatik Türkçe Sesli Sohbet & Anlama QA Testi (v1.9.1+)
 * Gerçekçi gürültülü Vosk Türkçe transkriptleri, çok turlu diyaloglar, 3 düşünme/sohbet kipi
 * (fast / balanced / social), planlama, görev ve sistem eylemleri ile güvenlik sınırlarını uçtan uca sınar.
 */
'use strict';
const path = require('path');
const fs = require('fs');
const WEB = path.join(__dirname, '..', 'web');
const TT = require(path.join(WEB, 'tasks.js'));
const TI = require(path.join(WEB, 'intent.js'));
const TP = require(path.join(WEB, 'planner.js'));

let pass = 0, fail = 0;
const bugs = [];
function check(name, cond, detail) {
  if (cond) { pass++; }
  else { fail++; bugs.push(name + (detail ? ' → ' + detail : '')); console.error('✗', name, detail || ''); }
}

// 1. Gerçekçi çok turlu Türkçe sesli konuşma senaryoları
const ctx = {
  today: '2026-12-27',
  weekday: 'pazar',
  time: '18:20',
  settings: { theme: 'dark', autoSpeak: true, contListen: true, chatStyle: 'balanced' },
  items: [
    { id: 't1', text: 'Rapor toplantısı hazırla', status: 'open', prio: 'acil', due: '2026-12-27' },
    { id: 't2', text: 'Sunum dosyası', status: 'open', imp: true },
    { id: 't3', text: 'Fatura ödemesi', status: 'open', prio: 'acil' },
    { id: 't4', text: 'Deneme görevi', status: 'open' },
    { id: 't5', text: 'Kapanan eski iş', status: 'done' },
  ]
};

function routeUtterance(raw, style) {
  const norm = TP.normalizeTranscript(raw);
  const pln = TP.detect(norm);
  if (pln) return { route: 'plan', norm, pln };
  const sys = TP.detectSystemAction(norm);
  if (sys) return { route: 'sys', norm, sys };
  const p = TI.parse(norm, {});
  const explicitRes = /(^|\s)(araştır|internette ara|webde ara|web'de ara|google'?la|hakkında araştırma yap|hakkında bilgi ver)/i.test(norm);
  const isConv = (p.intent === 'research' && !explicitRes) || p.intent === 'unknown';
  if (isConv) {
    const ck = TP.chatKind(norm);
    if (ck === 'live') return { route: 'live_offline', norm };
    const pr = TP.buildConversationalPrompt(norm, ctx, [], style || 'balanced');
    return { route: 'llm_chat', norm, pr };
  }
  return { route: 'intent:' + p.intent, norm, p };
}

const DIALOGUE_CASES = [
  // Gürültülü Vosk transkriptleri
  ['çoran bugünü benim için planla', 'plan', r => r.pln.mode === 'plan_day'],
  ['komutanim haftalık çalışma planı yap', 'plan', r => r.pln.mode === 'plan_week'],
  ['siber guvenlik çalışmasını adımlara böl', 'plan', r => r.pln.mode === 'breakdown' && /Siber güvenlik/i.test(r.pln.goal)],
  ['çoran karanlık temaya geç', 'sys', r => r.sys.type === 'theme' && r.sys.value === 'dark'],
  ['açık temayı aç', 'sys', r => r.sys.type === 'theme' && r.sys.value === 'light'],
  ['hızlı moda geç', 'sys', r => r.sys.type === 'chatStyle' && r.sys.value === 'fast'],
  ['orta düşünme moduna geç', 'sys', r => r.sys.type === 'chatStyle' && r.sys.value === 'balanced'],
  ['sosyal sohbet moduna geç', 'sys', r => r.sys.type === 'chatStyle' && r.sys.value === 'social'],
  ['sesli yanıtı aç', 'sys', r => r.sys.type === 'setting' && r.sys.key === 'autoSpeak' && r.sys.value === true],
  ['sürekli dinlemeyi kapat', 'sys', r => r.sys.type === 'setting' && r.sys.key === 'contListen' && r.sys.value === false],
  ['arşiv sekmesine geç', 'sys', r => r.sys.type === 'tab' && r.sys.view === 'arsiv'],
  ['hatırlatma ayarını aç', 'sys', r => r.sys.type === 'tab' && r.sys.view === 'settings' && r.sys.section === 'schedule'],
  ['sunum işini acil yap', 'sys', r => r.sys.type === 'reprioritize' && r.sys.acil === true && /sunum/i.test(r.sys.target)],
  ['deneme görevini sil', 'sys', r => r.sys.type === 'task_delete' && /deneme/i.test(r.sys.target)],
  // Güvenlik: toplu silme ASLA sys/task_delete olarak yönlendirilmemeli
  ['tüm görevleri sil', 'llm_chat', r => true],
  // Genel bilgi: FACT_REPLY kilidi YOK, doğrudan yerel LLM'e gider ve EYLEM şeması şişkinliği olmaz
  ['siber guvenlik nedir?', 'llm_chat', r => /siber güvenlik/i.test(r.norm) && !/EYLEM/.test(r.pr.system)],
  ['Atatürk kimdir?', 'llm_chat', r => !/EYLEM/.test(r.pr.system)],
  ['Su deniz seviyesinde kaç derecede kaynar?', 'llm_chat', r => !/EYLEM/.test(r.pr.system)],
  ['Bugün günlerden ne?', 'llm_chat', r => /2026-12-27/.test(r.pr.system)],
  ['Moralim biraz bozuk, sohbet edelim mi?', 'llm_chat', r => !/EYLEM/.test(r.pr.system)],
  // Canlı internet verisi: dürüst çevrimdışı yanıtı
  ['Bitcoin nedir?', 'llm_chat', r => !/EYLEM/.test(r.pr.system)],
  ['Deprem nasıl oluşur?', 'llm_chat', r => !/EYLEM/.test(r.pr.system)],
  ['Enflasyon nedir, kısaca açıklar mısın?', 'llm_chat', r => !/EYLEM/.test(r.pr.system)],
  ['hızlı sohbet moduna geç', 'sys', r => r.sys.type === 'chatStyle' && r.sys.value === 'fast'],
  ['hızlı düşünme moduna geç', 'sys', r => r.sys.type === 'chatStyle' && r.sys.value === 'fast'],
  ['çoran bugün ne yapmalıyım', 'plan', r => r.pln.mode === 'plan_day'],
  ['rapor görevini acil yapabilir misin?', 'sys', r => r.sys.type === 'reprioritize' && r.sys.acil === true && /rapor/i.test(r.sys.target)],
  ['deneme görevini siler misin?', 'sys', r => r.sys.type === 'task_delete' && /deneme/i.test(r.sys.target)],
  // v1.9.3: Vosk noktalama ('?') olmadan gelen soru cümleleri task_close/matrix tarafından yutulmamalı
  ['Osmanlı Devleti ne zaman bitti', 'llm_chat', r => !/EYLEM/.test(r.pr.system)],
  ['Fenerbahçe maçı kaç kaç bitti', 'live_offline', r => true],
  ['Bu film nasıl bitti', 'llm_chat', r => !/EYLEM/.test(r.pr.system)],
  ['eyzenhaver matrisini kısaca anlatır mısın', 'llm_chat', r => /Eisenhower/i.test(r.norm)],
  ['Altın elementinin atom numarası kaçtır', 'llm_chat', r => !/EYLEM/.test(r.pr.system)],
  ['sunum görevini acil değil yap', 'sys', r => r.sys.type === 'reprioritize' && r.sys.acil === false && /sunum/i.test(r.sys.target)],
  ['Bugün deprem oldu mu?', 'live_offline', r => true],
  ['Dolar kaç lira?', 'live_offline', r => true],
  ['Yarın hava durumu nasıl?', 'live_offline', r => true],
  // Açık görev/hatırlatma komutları
  ['yarın toner sayımı görevi ekle', 'intent:task_add', r => /toner/i.test(r.p.slots.text)],
  ['fatura işini tamamladım kapat', 'intent:task_close', r => /fatura/i.test(r.p.slots.q)],
  ['araştır: Linux çekirdek güvenliği', 'intent:research', r => /Linux/i.test(r.p.slots.q)],
];

for (const [utterance, expectedRoute, extraCheck] of DIALOGUE_CASES) {
  const res = routeUtterance(utterance, 'balanced');
  check('route "' + utterance + '"', res.route === expectedRoute && extraCheck(res),
    'got=' + res.route + ' expected=' + expectedRoute + ' norm="' + res.norm + '"');
}

// 2. 3 Düşünme / Sohbet Kipi doğrulaması (fast / balanced / social)
const pFast = TP.buildConversationalPrompt('Bana odaklanma tavsiyesi ver', ctx, [], 'fast');
const pBal  = TP.buildConversationalPrompt('Bana odaklanma tavsiyesi ver', ctx, [], 'balanced');
const pSoc  = TP.buildConversationalPrompt('Bana odaklanma tavsiyesi ver', ctx, [], 'social');
check('style fast < balanced < social maxTokens', pFast.maxTokens < pBal.maxTokens && pBal.maxTokens < pSoc.maxTokens,
  [pFast.maxTokens, pBal.maxTokens, pSoc.maxTokens].join('/'));
check('style fast < balanced < social temp', pFast.temp < pBal.temp && pBal.temp < pSoc.temp,
  [pFast.temp, pBal.temp, pSoc.temp].join('/'));
check('style fast prompt concise', /1-2 kısa/.test(pFast.system));
check('style balanced prompt thoughtful', /adım adım/.test(pBal.system));
check('style social prompt warm', /samimi/.test(pSoc.system));

// 3. Uzun 12 turlu sesli diyalogda 2048 token bağlam güvenliği
const hist = [];
for (let i = 1; i <= 12; i++) {
  hist.push({ role: 'user', text: 'Komutan tur ' + i + ': siber güvenlik çalışmam için nasıl ilerlemeliyim?' });
  hist.push({ role: 'assistant', text: 'Komutanım tur ' + i + ' yanıtı: her gün 30 dakika pratik ve not alma ile istikrarlı ilerlersiniz.' });
}
for (const st of ['fast', 'balanced', 'social']) {
  const pr = TP.buildConversationalPrompt('Peki bugün önce hangi göreve odaklanayım?', ctx, hist, st);
  const totalChars = pr.system.length + pr.user.length;
  check('12-turn context budget (' + st + ')', totalChars <= 2750, 'chars=' + totalChars);
  check('12-turn keeps latest history (' + st + ')', /tur 12/.test(pr.user));
  check('12-turn no Gizli Hat leak (' + st + ')', !/0x|onion|gizli hat/i.test(pr.system + pr.user));
}

// 4. Zorlayıcı LLM çıkışlarında [[EYLEM:...]] temizleme & güvenlik sınaması
const EDGE_OUTPUTS = [
  {
    name: 'normal yanıt + gorev_ekle',
    raw: 'Turan: Elbette komutanım, toplantıyı yarın için acil olarak ekledim. [[EYLEM:{"tur":"gorev_ekle","metin":"Rapor toplantısı","acil":true,"tarih":"2026-12-28"}]]',
    expectActions: 1,
    expectClean: t => !/EYLEM|\[\[|^Turan:/i.test(t) && /toplantıyı/.test(t)
  },
  {
    name: 'sahte kullanıcı turu sızıntısı kesilir',
    raw: 'Komutanım, sıfır güven yaklaşımı her isteğin doğrulanmasıdır.\nKomutan: Peki örnek ver\nTuran: Örnek...',
    expectActions: 0,
    expectClean: t => !/Peki örnek ver/.test(t) && /sıfır güven/.test(t)
  },
  {
    name: 'bozuk + yasak + toplu silme + kapanmamış etiket',
    raw: 'Emredersiniz komutanım. [[EYLEM:{bozuk]] [[EYLEM:{"tur":"gorev_sil","hedef":"tümünü"}]] [[EYLEM:{"tur":"shell","cmd":"rm"}]] [[EYLEM:{"tur":"tema"',
    expectActions: 0,
    expectClean: t => t === 'Emredersiniz komutanım.'
  }
];
for (const e of EDGE_OUTPUTS) {
  const out = TP.tidyConversational(e.raw);
  check('tidy "' + e.name + '" actions', out.actions.length === e.expectActions, 'got=' + out.actions.length);
  check('tidy "' + e.name + '" clean text', e.expectClean(out.text), 'text=' + JSON.stringify(out.text));
}

// 5. Varsa yerel GGUF model / llama-cli kontrolü (bilgi amaçlı)
const hasLlamaCli = fs.existsSync('/usr/local/bin/llama-cli') || fs.existsSync(path.join(__dirname, '..', 'voice-cache', 'llama.cpp', 'build', 'bin', 'llama-cli'));
console.log('QA ÖZET: ' + pass + '/' + (pass + fail) + ' geçti | yerel llama-cli: ' + (hasLlamaCli ? 'var' : 'yok (deterministik tam boru hattı doğrulandı)'));
if (fail) {
  console.error('TESPİT EDİLEN HATALAR:\n- ' + bugs.join('\n- '));
  process.exit(1);
}
