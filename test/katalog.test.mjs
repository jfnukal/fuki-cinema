import test from 'node:test'
import assert from 'node:assert/strict'
import http from 'node:http'
import { mkdtempSync, readFileSync, writeFileSync, cpSync, statSync, createReadStream, rmSync } from 'node:fs'
import { execFile, execFileSync, spawnSync } from 'node:child_process'
import { promisify } from 'node:util'
import { createHash } from 'node:crypto'
import { tmpdir } from 'node:os'
import { join, resolve } from 'node:path'
import { sestav, posud } from '../katalog.mjs'
import { coUkazeOverflight } from './overflight.mjs'

const s = (name, obsah = name, dalsi = {}) => ({ id: 1, name, state: 'uploaded', digest: 'sha256:' + createHash('sha256').update(obsah).digest('hex'), browser_download_url: `https://example.test/videa/${name}`, ...dalsi })
const adresy = (k) => k.map((p) => p.url_4k)

test('přidání videa nezmění adresy ostatních', () => {
  const a = sestav([s('Storm.mp4')]).katalog, b = sestav([s('Storm.mp4'), s('Beacon.mp4')]).katalog
  assert.deepEqual(b.map((p) => p.title), ['Beacon', 'Storm'])
  assert.ok(adresy(b).includes(adresy(a)[0]))
})
test('jiný obsah pod stejným názvem = jiná adresa, stejný obsah = stejná', () => {
  const [a, b, c] = ['1', '2', '1'].map((o) => adresy(sestav([s('Storm.mp4', o)]).katalog)[0])
  assert.notEqual(a, b); assert.equal(a, c)
})
test('bez otisku rozhoduje ID souboru', () => {
  const [a, b] = [7, 8].map((id) => adresy(sestav([s('Storm.mp4', '', { digest: null, id })]).katalog)[0])
  assert.notEqual(a, b)
})
test('odebrání a prázdný katalog', () => {
  assert.equal(sestav([s('Storm.mp4')]).katalog.length, 1)
  const { katalog, varovani } = sestav([])
  assert.deepEqual(katalog, []); assert.match(varovani.join(), /prázdný/)
})
test('jedna zvolená tapeta, vypnuté video, překlep v nastavení', () => {
  const v = [s('Storm.mp4'), s('Beacon.mp4')]
  assert.deepEqual(sestav(v, { jen: 'Storm' }).katalog.map((p) => p.title), ['Storm'])
  assert.deepEqual(sestav(v, { vypnute: ['Storm'] }).katalog.map((p) => p.title), ['Beacon'])
  assert.deepEqual(sestav(v, { obdobi: { Storm: '12-01/01-06' } }).katalog.map((p) => p.title), ['Beacon'])
  assert.deepEqual(sestav(v, { jen: 'Storm', obdobi: { Storm: '12-01/01-06' } }).katalog.map((p) => p.title), ['Storm'])
  assert.throws(() => sestav(v, { jen: 'Strom' }), /Strom.*Beacon|Strom.*Storm/)
})
test('nevhodná jména a nedokončené nahrávání se přeskočí s varováním', () => {
  const { katalog, varovani } = sestav([s('Maják.mp4'), s('a.mov'), s('Storm.mp4', '', { state: 'starter' })])
  assert.equal(katalog.length, 0); assert.ok(varovani.length >= 3)
})
test('Overflight ukáže video se zapnutou i vypnutou volbou 4K a bez náhrad', () => {
  const j = JSON.stringify(sestav([s('Storm.mp4')]).katalog)
  for (const video4k of [true, false]) for (const nahrada of [true, false]) assert.equal(coUkazeOverflight(j, { video4k, nahrada }).length, 1)
})
test('původní tvar jen s url_4k při vypnuté volbě 4K neukáže nic (důvod změny)', () => {
  const j = JSON.stringify([{ title: 'Storm', url_4k: 'https://example.test/Storm.mp4' }])
  assert.equal(coUkazeOverflight(j, { video4k: false }).length, 0)
  assert.equal(coUkazeOverflight(j, { video4k: true }).length, 1)
})
test('menší verze -1080p se použije při vypnutém 4K', () => {
  const j = JSON.stringify(sestav([s('Storm.mp4'), s('Storm-1080p.mp4')]).katalog)
  assert.match(coUkazeOverflight(j, { video4k: false })[0], /-1080p/)
  assert.doesNotMatch(coUkazeOverflight(j, { video4k: true })[0], /-1080p/)
})
function priprav(t) {
  const d = mkdtempSync(join(tmpdir(), 'fc-'))
  t.after(() => rmSync(d, { recursive: true, force: true }))
  cpSync(resolve('katalog.mjs'), join(d, 'katalog.mjs'))
  writeFileSync(join(d, 'nastaveni.json'), '{}')
  writeFileSync(join(d, 'cinema.json'), 'původní')
  return d
}

test('spuštění ze souboru: chyba nastavení nechá starý cinema.json', (t) => {
  const d = priprav(t)
  writeFileSync(join(d, 'v.json'), JSON.stringify({ assets: [s('Storm.mp4')] }))
  writeFileSync(join(d, 'nastaveni.json'), '{}')
  execFileSync('node', ['katalog.mjs', 'v.json'], { cwd: d })
  const stary = readFileSync(join(d, 'cinema.json'), 'utf8')
  writeFileSync(join(d, 'nastaveni.json'), '{"jen":"Neni"}')
  assert.equal(spawnSync('node', ['katalog.mjs', 'v.json'], { cwd: d }).status, 1)
  assert.equal(readFileSync(join(d, 'cinema.json'), 'utf8'), stary)
})

function api(t, puvodni = [], nastaveni = {}) {
  const d = priprav(t)
  const cesta = join(d, 'cinema.json')
  // Záměrně jiné formátování, ať odhalíme i přepsání stejným obsahem.
  const stary = JSON.stringify(puvodni)
  writeFileSync(cesta, stary)
  writeFileSync(join(d, 'nastaveni.json'), JSON.stringify(nastaveni))
  function spust(...odpovedi) {
    writeFileSync(join(d, 'api.mjs'), `const data = ${JSON.stringify(odpovedi)}
      globalThis.fetch = async () => {
        const [status, body] = data.shift()
        return Response.json(body, { status })
      }`)
    return spawnSync(process.execPath, ['--import', './api.mjs', 'katalog.mjs'], {
      cwd: d, env: { GITHUB_REPOSITORY: 'test/test' }, encoding: 'utf8'
    })
  }
  return { spust, stary, obsah: () => readFileSync(cesta, 'utf8') }
}

const vydani = [200, { id: 8 }]
const rozpracovany = (jmeno) => s(jmeno, '', { state: 'starter' })
const puvodniKlip = sestav([s('Storm.mp4')], { popisky: { Storm: 'Bouřka' } }).katalog

test('404 před prvním vydáním uspěje bez zápisu, 404 příloh zůstane chybou', (t) => {
  const { spust, obsah, stary } = api(t)
  const r = spust([404, {}])
  assert.equal(r.status, 0, r.stderr)
  assert.match(r.stdout, /Vydání videa zatím neexistuje/)
  assert.equal(obsah(), stary)
  assert.equal(spust(vydani, [404, {}]).status, 1)
  assert.equal(obsah(), stary)
})

test('404 a 500 chrání neprázdný katalog, skutečně prázdné vydání ho vymaže', (t) => {
  const { spust, obsah, stary } = api(t, puvodniKlip)
  for (const data of [[[404, {}]], [vydani, [500, {}]]]) {
    const r = spust(...data)
    assert.equal(r.status, 1)
    assert.match(r.stderr, /404|500/)
    assert.equal(obsah(), stary)
  }
  assert.equal(spust(vydani, [200, []]).status, 0)
  assert.deepEqual(JSON.parse(obsah()), [])
})

test('rozpracovaný nový klip neblokuje změny filtru ani ostatní videa', (t) => {
  for (const nastaveni of [{}, { jen: 'Storm' }, { vypnute: ['Novy'] }]) {
    const { spust, obsah } = api(t, puvodniKlip, nastaveni)
    const r = spust(vydani, [200, [s('Storm.mp4'), s('Beacon.mp4'), rozpracovany('Novy.mp4')]])
    assert.equal(r.status, 0, r.stderr)
    assert.match(r.stdout, /Novy.mp4.*přeskočeno/)
    assert.deepEqual(JSON.parse(obsah()).map(p => p.title), nastaveni.jen ? ['Storm'] : ['Beacon', 'Storm'])
  }
})

test('výměnu chrání přesné jméno z obou adres i s jiným popiskem', (t) => {
  const nazvy = ['Storm.mp4', 'Storm-1080p.mp4']
  const klipy = sestav(nazvy.map(j => s(j)), { popisky: { Storm: 'Bouřka' } }).katalog
  for (const jmeno of nazvy) {
    const { spust, obsah, stary } = api(t, klipy)
    const r = spust(vydani, [200, nazvy.map(j => j === jmeno ? rozpracovany(j) : s(j))])
    assert.equal(r.status, 1)
    assert.match(r.stderr, /nedokončený soubor smaž/)
    assert.equal(obsah(), stary)
  }
})

test('přidání nové varianty 1080p neblokuje výměnu hotové 4K', (t) => {
  const { spust, obsah } = api(t, puvodniKlip)
  const nove = s('Storm.mp4', 'nový obsah')
  const r = spust(vydani, [200, [nove, rozpracovany('Storm-1080p.mp4')]])
  assert.equal(r.status, 0, r.stderr)
  assert.deepEqual(JSON.parse(obsah()), sestav([nove]).katalog)
})

test('výměna dříve zobrazeného klipu nebrání jeho vypnutí', (t) => {
  for (const nastaveni of [{ jen: 'Beacon' }, { vypnute: ['Storm'] }]) {
    const { spust, obsah } = api(t, puvodniKlip, nastaveni)
    const r = spust(vydani, [200, [rozpracovany('Storm.mp4'), s('Beacon.mp4')]])
    assert.equal(r.status, 0, r.stderr)
    assert.deepEqual(JSON.parse(obsah()).map(p => p.title), ['Beacon'])
  }
})

test('plán je oddělený a volá hlavní workflow se zápisem', () => {
  const hlavni = readFileSync('.github/workflows/katalog.yml', 'utf8')
  const zaloha = readFileSync('.github/workflows/zaloha.yml', 'utf8')
  assert.doesNotMatch(hlavni, /^  schedule:/m)
  for (const udalost of ['workflow_call', 'release', 'workflow_dispatch']) {
    assert.match(hlavni, new RegExp('^  ' + udalost + ':', 'm'))
  }
  assert.match(zaloha, /^  schedule:/m)
  assert.match(zaloha, /cron: ['"]17 [*]\/6 [*] [*] [*]['"]/)
  assert.match(zaloha, /^  contents: write/m)
  assert.match(zaloha, /^    uses: \.\/\.github\/workflows\/katalog\.yml$/m)
})

test('odpověď bez assets vysvětlí chybu a zachová katalog', (t) => {
  const d = priprav(t)
  writeFileSync(join(d, 'v.json'), '{}')
  const r = spawnSync(process.execPath, ['katalog.mjs', 'v.json'], { cwd: d, encoding: 'utf8' })
  assert.equal(r.status, 1)
  assert.match(r.stderr, /chybí seznam souborů/)
  assert.equal(readFileSync(join(d, 'cinema.json'), 'utf8'), 'původní')
})

test('chybná nastavení nezmění výběr potichu', () => {
  const v = [s('Storm.mp4'), s('Sto.mp4')]
  for (const nastaveni of [{ vypnute: 'Storm' }, { jen: false }, { popisky: { Sto: 5 } }, { obdobi: [] }, []]) {
    assert.throws(() => sestav(v, nastaveni), /nastaveni.json/)
  }
  assert.equal(sestav([s('constructor.mp4')]).katalog[0].title, 'constructor')
})

test('selhání zápisu souhrnu zachová starý katalog', (t) => {
  const d = priprav(t)
  writeFileSync(join(d, 'v.json'), '[]')
  const r = spawnSync(process.execPath, ['katalog.mjs', 'v.json'], { cwd: d, env: { GITHUB_STEP_SUMMARY: d } })
  assert.equal(r.status, 1)
  assert.equal(readFileSync(join(d, 'cinema.json'), 'utf8'), 'původní')
})

const maFfmpeg = spawnSync('ffprobe', ['-version']).status === 0 && spawnSync('ffmpeg', ['-version']).status === 0
test('skutečné klipy přes HTTP s přesměrováním a po částech (206)', { skip: !maFfmpeg && 'není ffmpeg' }, async (t) => {
  const d = priprav(t), f = join(d, 'Klip.mp4')
  execFileSync('ffmpeg', ['-v', 'error', '-f', 'lavfi', '-i', 'testsrc2=s=3840x2160:r=24:d=1', '-f', 'lavfi', '-i', 'sine=d=1', '-c:v', 'libx265', '-preset', 'ultrafast', '-x265-params', 'pools=none:log-level=error', '-pix_fmt', 'yuv420p', '-tag:v', 'hvc1', '-c:a', 'aac', '-ac', '2', '-movflags', '+faststart', f])
  const velikost = statSync(f).size
  const pozadavky = []
  const srv = http.createServer((q, o) => {
    if (q.url.startsWith('/stahnout')) { pozadavky.push(q.url); o.writeHead(302, { location: '/soubor' }); return o.end() }
    const m = /bytes=(\d+)-(\d*)/.exec(q.headers.range ?? ''), od = m ? +m[1] : 0, po = m?.[2] ? +m[2] : velikost - 1
    o.writeHead(m ? 206 : 200, { 'content-type': 'video/mp4', 'accept-ranges': 'bytes', 'content-length': po - od + 1, ...(m && { 'content-range': `bytes ${od}-${po}/${velikost}` }) })
    createReadStream(f, { start: od, end: po }).pipe(o)
  }).listen(0, '127.0.0.1')
  await new Promise((r) => srv.once('listening', r))
  try {
    const { katalog } = sestav([s('Klip.mp4', '', { browser_download_url: `http://127.0.0.1:${srv.address().port}/stahnout/Klip.mp4` })])
    const cast = await fetch(katalog[0].url_4k, { headers: { range: 'bytes=100-199' } })
    assert.equal(cast.status, 206); assert.equal((await cast.arrayBuffer()).byteLength, 100)
    const klip = (name) => s(name, '', { browser_download_url: `http://127.0.0.1:${srv.address().port}/stahnout/${name}` })
    for (const jmena of [['Klip.mp4'], ['Klip.mp4', 'Klip-1080p.mp4']]) {
      pozadavky.length = 0
      writeFileSync(join(d, 'v.json'), JSON.stringify(jmena.map(klip)))
      const { stdout } = await promisify(execFile)(process.execPath, ['katalog.mjs', 'v.json'], {
        cwd: d, env: { PATH: process.env.PATH, KONTROLA_VIDEI: '1' }, timeout: 20000
      })
      assert.match(stdout, /3840 × 2160, hevc, 24/)
      assert.doesNotMatch(stdout, /CHYBA|nepodařilo/)
      assert.match(stdout, /aac, 2/)
      assert.deepEqual(pozadavky.map((url) => url.split('?')[0]), jmena.map((j) => '/stahnout/' + j))
    }
  } finally { srv.close(); srv.closeAllConnections() }
})
test('posouzení zachytí, co projektor neumí', () => {
  const i = (codec_name, height, fps) => ({ streams: [{ codec_type: 'video', codec_name, width: 3840, height, avg_frame_rate: `${fps}/1` }], format: { bit_rate: '9000000' } })
  assert.match(posud(i('vp9', 2160, 24)).join(), /CHYBA/); assert.match(posud(i('h264', 2160, 60)).join(), /CHYBA/)
  assert.doesNotMatch(posud(i('hevc', 2160, 60)).join(), /CHYBA/); assert.match(posud({ streams: [] }).join(), /CHYBA/)
})
