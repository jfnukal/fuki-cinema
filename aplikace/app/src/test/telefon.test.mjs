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
