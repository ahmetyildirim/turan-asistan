// v1.6.0 "geri çek" sesli komutu ve yanıtları (intent.js): node tests/ctl160.test.js
const path = require('path');
const SRC = process.env.WEB_SRC || path.join(__dirname, '..', 'web');
const T = require(path.join(SRC, 'intent.js'));
let fail = 0, n = 0;
function eq(name, got, exp) { n++; const g = JSON.stringify(got), e = JSON.stringify(exp); if (g !== e) { fail++; console.log('✗', name, '\n   got', g, '\n   exp', e); } else console.log('✓', name); }
const P = s => { const r = T.parse(s, {}); return { i: r.intent, lo: r.localOnly }; };
eq('geri çek', P('geri çek'), { i: 'geri_cek', lo: true });
eq('Geri çek.', P('Geri çek.'), { i: 'geri_cek', lo: true });
eq('Turan, geri çek', P('Turan, geri çek'), { i: 'geri_cek', lo: true });
eq('mesajı geri çek', P('mesajı geri çek'), { i: 'geri_cek', lo: true });
eq('son mesajı geri çek', P('son mesajı geri çek'), { i: 'geri_cek', lo: true });
eq('geri çek son mesajı', P('geri çek son mesajı'), { i: 'geri_cek', lo: true });
eq('askerleri geri çek → komut değil', P('askerleri geri çek').i !== 'geri_cek', true);
eq('geri çekil → komut değil', P('geri çekil').i !== 'geri_cek', true);
eq('hat aç bozulmadı', P('hat aç').i, 'hat_ac');
eq('karartma siyah bozulmadı', P('karartma siyah').i, 'karartma');
eq('SAY ok', /geri çekildi/.test(T.SAY.geriCek({ ok: true, exists: true })), true);
eq('SAY zaten gönderildi → İPTAL önerir', /zaten gönderildi.*İPTAL/.test(T.SAY.geriCek({ ok: false, code: 1, exists: true })), true);
eq('SAY kuyruk boş', /bekleyen gönderilmemiş mesaj yok/.test(T.SAY.geriCek({ ok: false, none: true, exists: true })), true);
eq('SAY kurulu değil', /kurulu değil/.test(T.SAY.geriCek({ exists: false })), true);
eq('SAY içerik söylemez', /gizli metin/.test(T.SAY.geriCek({ ok: true, exists: true, text: 'gizli metin' })), false);
console.log(`\n${n - fail}/${n} geçti`); process.exit(fail ? 1 : 0);
