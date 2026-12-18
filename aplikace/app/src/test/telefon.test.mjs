// Stránka pro telefon (assets/telefon.html) bez prohlížeče: její skript běží s náhradními prvky formuláře.
import test from 'node:test'
import assert from 'node:assert/strict'
import vm from 'node:vm'
import { readFileSync } from 'node:fs'

const html = readFileSync(new URL('../main/assets/telefon.html', import.meta.url), 'utf8')
const skript = html.match(/<script>([\s\S]*?)<\/script>/)[1]

function stranka(stav) {
  const prvky = {}
  const prvek = () => {
    const p = { deti: [], style: {}, value: '', replaceChildren(...d) { p.deti = d }, append(...d) { p.deti.push(...d) }, add(o) { p.deti.push(o) }, setAttribute() {}, click() {} }
    Object.defineProperty(p, 'options', { get: () => p.deti })
    return p
  }
  const svet = vm.createContext({
    location: { hash: '#klic' }, console,
    document: { getElementById: (i) => (prvky[i] ??= prvek()), createElement: prvek },
    Option: function (text, value) { this.text = text; this.value = value },
    // Projektor: odpověď na první dotaz je stav, ostatní dotazy stránky zkoušku nezajímají.
    Sifra: { klic: () => 0, zavri: (_k, _co, d) => d, otevri: (_k, _co, d) => d },
    fetch: async (_u, { body }) => ({ ok: true, text: async () => JSON.stringify(JSON.parse(body).co === 'stav' ? stav : JSON.parse(body).co === 'uloz' ? { ...stav, listky: JSON.parse(body).data.listky } : { knihovny: [], slozky: [], prihlasen: false, povoleno: false, vybrano: '' }) }),
  })
  vm.runInContext(skript, svet)
  const el = (i) => prvky[i]
  return { el, js: (k) => vm.runInContext(k, svet), nabidka: () => el('pridej').deti.map((o) => o.value), vyber: (v) => el('pridej').onchange({ target: { value: v } }) }
}

const listek = (n) => ({ druh: 'app', cil: 'cz.priklad.a' + n, jmeno: 'A' + n, obrazek: '' })
const stav = (kolik, doma = true) => ({ listky: Array.from({ length: kolik }, (_, i) => listek(i + 1)), aplikace: [], rady: [], doma, mesto: '', kalendar: true, cidlo: false, stridani: 300, klid: 5, podleKarty: true, vanoce: false })
const pockej = () => new Promise((r) => setTimeout(r, 20))

test('plná plocha: přidávání je vypnuté a nic se nepřidá ani násilím', async () => {
  const s = stranka(stav(12))
  await pockej()
  assert.equal(s.js('L.length'), 12)
  assert.equal(s.el('pridej').disabled, true)
  assert.match(s.el('pridej').deti[0].text, /plná/)
  s.vyber('doma||Doma')
  assert.equal(s.js('L.length'), 12, 'třináctý lístek se nepřidal')
})

test('12 → odebrat jeden → přidat Doma: odejde 12 lístků a žádný se neztratí', async () => {
  const s = stranka(stav(12))
  await pockej()
  s.js('L.splice(0,1);kresli()')
  assert.equal(s.el('pridej').disabled, false)
  assert.ok(s.nabidka().includes('doma||Doma'), 'Doma se nabízí')
  s.vyber('doma||Doma')
  assert.deepEqual(JSON.parse(s.js('JSON.stringify(L.map(l=>l.jmeno))')), [...Array.from({ length: 11 }, (_, i) => 'A' + (i + 2)), 'Doma'])
  assert.equal(s.el('pridej').disabled, true, 'a plocha je zase plná')
  assert.ok(!s.nabidka().includes('doma||Doma'), 'podruhé se Doma nenabízí')
  assert.equal(s.js("co(L[11])"), 'Vzkazy, nákup a myčka z domácího panelu')
})

test('bez domácího panelu se Doma nenabízí', async () => {
  const s = stranka(stav(3, false))
  await pockej()
  assert.ok(!s.nabidka().includes('doma||Doma'))
  assert.equal(s.el('pridej').disabled, false)
})

test('lístek TV jde přidat jednou a telefon ví, co otevírá', async () => {
  const s = stranka(stav(3, false))
  await pockej()
  assert.ok(s.nabidka().includes('tv||Televize'))
  s.vyber('tv||Televize')
  assert.equal(s.js('JSON.stringify(L[3])'), JSON.stringify({ druh: 'tv', cil: '', jmeno: 'Televize', obrazek: 'televize' }))
  assert.equal(s.js('co(L[3])'), 'Živě ČT sport a ČT2')
  assert.ok(!s.nabidka().includes('tv||Televize'), 'podruhé se nenabízí')
})

test('lístku pro HDMI jde v telefonu změnit vstup a zůstane mu jméno i obrázek', async () => {
  const s = stranka({ ...stav(1), listky: [{ druh: 'hdmi', cil: '3', jmeno: 'Xbox', obrazek: 'xbox' }, { druh: 'hdmi', cil: '2', jmeno: 'HDMI 2', obrazek: 'hdmi2' }, listek(1)] })
  await pockej()
  const vyber = (i) => s.el('listky').deti[i].deti.at(-1)
  assert.deepEqual(vyber(0).deti.map((o) => o.value), ['1', '2', '3'], 'projektor má jen tři vstupy')
  assert.equal(vyber(0).value, '3', 'ukazuje vstup, na který lístek přepíná teď')
  vyber(0).value = '1'; vyber(0).onchange()
  assert.deepEqual(JSON.parse(s.js('JSON.stringify(L[0])')), { druh: 'hdmi', cil: '1', jmeno: 'Xbox', obrazek: 'xbox' })
  assert.equal(vyber(0).value, '1', 'po překreslení ukazuje nový vstup')
  // Lístek pojmenovaný podle vstupu se přejmenuje s ním a vezme si jeho obrázek.
  vyber(1).value = '3'; vyber(1).onchange()
  assert.deepEqual(JSON.parse(s.js('JSON.stringify(L[1])')), { druh: 'hdmi', cil: '3', jmeno: 'HDMI 3', obrazek: 'hdmi3' })
  // Lístek aplikace výběr vstupu nemá, zůstal mu popis.
  assert.equal(vyber(2).onchange, undefined)
  assert.equal(s.js('L.length'), 3)
})

// Kontrola GPT u #39: Xbox na HDMI 3 šel v telefonu přepnout na jedničku, kterou už měl jiný lístek, a uložily se oba.
test('vstup HDMI, který už má jiný lístek, v telefonu vybrat ani přidat nejde', async () => {
  const s = stranka({ ...stav(1), listky: [{ druh: 'hdmi', cil: '3', jmeno: 'Xbox', obrazek: 'xbox' }, { druh: 'hdmi', cil: '1', jmeno: 'HDMI 1', obrazek: 'hdmi1' }] })
  await pockej()
  const vyber = (i) => s.el('listky').deti[i].deti.at(-1)
  const vypnute = (i) => vyber(i).deti.filter((o) => o.disabled).map((o) => o.value)
  const L = () => JSON.parse(s.js('JSON.stringify(L)'))
  assert.deepEqual(vypnute(0), ['1'], 'Xbox jedničku nenabízí')
  assert.deepEqual(vypnute(1), ['3'], 'a lístek HDMI 1 nenabízí trojku')
  assert.match(vyber(0).deti[0].text, /má jiný lístek/)
  // Ani násilím: výběr se vrátí a nic se nezmění.
  vyber(0).value = '1'; vyber(0).onchange()
  assert.deepEqual(L().map((l) => l.cil), ['3', '1'])
  assert.equal(vyber(0).value, '3')
  assert.match(s.el('zprava').textContent, /HDMI 1 už má jiný lístek/)
  // Přidat jde jen volný vstup.
  assert.deepEqual(s.nabidka().filter((v) => v.startsWith('hdmi|')), ['hdmi|2|HDMI 2'])
  s.vyber('hdmi|1|HDMI 1')
  assert.equal(L().length, 2, 'druhý lístek pro jedničku se nepřidal')
  // Po uvolnění jedničky na ni Xbox smí a zůstane mu jméno i obrázek.
  s.js('L.splice(1,1);kresli()')
  assert.deepEqual(vypnute(0), [])
  vyber(0).value = '1'; vyber(0).onchange()
  assert.deepEqual(L(), [{ druh: 'hdmi', cil: '1', jmeno: 'Xbox', obrazek: 'xbox' }])
  assert.equal(s.el('zprava').textContent, '')
  assert.deepEqual(s.nabidka().filter((v) => v.startsWith('hdmi|')), ['hdmi|2|HDMI 2', 'hdmi|3|HDMI 3'])
})

// Kontrola GPT u #39, druhé kolo: projektor má jen HDMI 1 až 3. S obsazenou jedničkou i dvojkou šel Xbox přepnout na čtyřku.
test('čtvrtý vstup HDMI telefon nenabízí a starý lístek se čtyřkou jde opravit', async () => {
  const xbox = { druh: 'hdmi', cil: '3', jmeno: 'Xbox', obrazek: 'xbox' }
  const s = stranka({ ...stav(1), listky: [xbox, { druh: 'hdmi', cil: '1', jmeno: 'HDMI 1', obrazek: 'hdmi1' }, { druh: 'hdmi', cil: '2', jmeno: 'HDMI 2', obrazek: 'hdmi2' }] })
  await pockej()
  const vyber = (i) => s.el('listky').deti[i].deti.at(-1)
  const L = () => JSON.parse(s.js('JSON.stringify(L)'))
  // Všechny tři vstupy mají lístek: Xbox zůstává na trojce, jinam nemůže.
  assert.deepEqual(vyber(0).deti.map((o) => [o.value, !!o.disabled]), [['1', true], ['2', true], ['3', false]])
  vyber(0).value = '4'; vyber(0).onchange()
  assert.deepEqual(L()[0], xbox, 'čtyřka neprojde ani násilím')
  assert.equal(vyber(0).value, '3')
  assert.match(s.el('zprava').textContent, /jen HDMI 1 až 3/)
  assert.deepEqual(s.nabidka().filter((v) => v.startsWith('hdmi|')), [], 'není co přidat')
  s.vyber('hdmi|4|HDMI 4')
  assert.equal(L().length, 3, 'lístek pro čtyřku se nepřidal')
  // Po uvolnění jedničky jde Xbox z trojky na jedničku, se stejným jménem a obrázkem.
  s.js('L.splice(1,1);kresli()')
  vyber(0).value = '1'; vyber(0).onchange()
  assert.deepEqual(L()[0], { ...xbox, cil: '1' })

  // Starý lístek se čtyřkou nezmizí: ukáže ji, jiný vstup jde vybrat a zpátky na čtyřku už ne.
  const stary = stranka({ ...stav(1), listky: [{ druh: 'hdmi', cil: '4', jmeno: 'HDMI 4', obrazek: '' }, { druh: 'hdmi', cil: '1', jmeno: 'Xbox', obrazek: 'xbox' }] })
  await pockej()
  const v = () => stary.el('listky').deti[0].deti.at(-1)
  const SL = () => JSON.parse(stary.js('JSON.stringify(L)'))
  assert.deepEqual(v().deti.map((o) => [o.value, !!o.disabled]), [['4', false], ['1', true], ['2', false], ['3', false]])
  assert.equal(v().value, '4')
  assert.match(v().deti[0].text, /projektor nemá/)
  assert.equal(SL().length, 2, 'lístek se čtyřkou zůstal')
  v().value = '2'; v().onchange()
  assert.deepEqual(SL()[0], { druh: 'hdmi', cil: '2', jmeno: 'HDMI 2', obrazek: 'hdmi2' })
  assert.deepEqual(v().deti.map((o) => o.value), ['1', '2', '3'], 'čtyřka z výběru zmizela')
})
