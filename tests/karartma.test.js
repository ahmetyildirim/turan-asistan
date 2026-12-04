// v1.5.9 Karartma sesli komutları (intent.js): node tests/karartma.test.js
const path = require('path');
const SRC = process.env.WEB_SRC || path.join(__dirname, '..', 'web');
const T = require(path.join(SRC, 'intent.js'));
let fail = 0, n = 0;
function eq(name, got, exp) { n++; const g = JSON.stringify(got), e = JSON.stringify(exp); if (g !== e) { fail++; console.log('✗', name, '\n   got', g, '\n   exp', e); } else console.log('✓', name); }
const P = s => { const r = T.parse(s, {}); return { i: r.intent, l: r.slots && r.slots.level, lo: r.localOnly }; };

eq('karartma normal', P('karartma normal'), { i: 'karartma', l: 0, lo: true });
eq('karartma sarı', P('karartma sarı'), { i: 'karartma', l: 1, lo: true });
eq('Karartma Sarı.', P('Karartma Sarı.'), { i: 'karartma', l: 1, lo: true });
eq('karartma kırmızı', P('karartma kırmızı'), { i: 'karartma', l: 2, lo: true });
eq('karartma kirmizi (ASCII)', P('karartma kirmizi'), { i: 'karartma', l: 2, lo: true });
eq('karartma siyah', P('karartma siyah'), { i: 'karartma', l: 3, lo: true });
eq('karartmayı siyaha al', P('karartmayı siyaha al'), { i: 'karartma', l: 3, lo: true });
eq('karartmayı kırmızıya geç', P('karartmayı kırmızıya geç'), { i: 'karartma', l: 2, lo: true });
eq('kırmızı karartma', P('kırmızı karartma'), { i: 'karartma', l: 2, lo: true });
eq('karartma seviyesi 2', P('karartma seviyesi 2'), { i: 'karartma', l: 2, lo: true });
eq('karartma durumu → sorgu', P('karartma durumu'), { i: 'karartma', l: -1, lo: true });
eq('hat aç', P('hat aç'), { i: 'hat_ac', l: undefined, lo: true });
eq('Hattı aç', P('Hattı aç'), { i: 'hat_ac', l: undefined, lo: true });
eq('Turan hat aç', P('Turan hat aç'), { i: 'hat_ac', l: undefined, lo: true });
eq('gizli hattı aç hâlâ ekranı açar', P('gizli hattı aç'), { i: 'gizli_open', l: undefined, lo: true });
eq('gizli hat hâlâ ekranı açar', P('gizli hat'), { i: 'gizli_open', l: undefined, lo: true });
eq('kapıyı aç karartma değil', P('kapıyı aç').i, 'unknown');
eq('hatırlat karartma değil', P('yarın 10’da raporu hatırlat').i, 'remind');
eq('SAY.karartma siyah anlatır', /hat aç/.test(T.SAY.karartma(3, true)) && /SİYAH/.test(T.SAY.karartma(3, true)), true);
eq('SAY.karartma reddedilince hat aç ister', /önce “hat aç”/.test(T.SAY.karartma(0, false)), true);
eq('SAY.hatAc siyahtan', /KIRMIZI seviyede/.test(T.SAY.hatAc(true, 'KIRMIZI')), true);

console.log(`\n${n - fail}/${n} geçti`);
process.exit(fail ? 1 : 0);
