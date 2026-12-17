// Sestaví cinema.json pro plugin Overflight ze souborů ve vydání (Release) na GitHubu.
// Použití: node katalog.mjs            (v GitHub Actions)
//          node katalog.mjs vydani.json (nasucho nad uloženou odpovědí API)
import { readFileSync, writeFileSync, renameSync, rmSync } from 'node:fs'
import { execFileSync } from 'node:child_process'
import { pathToFileURL } from 'node:url'

export const JMENO = /^([A-Za-z0-9][A-Za-z0-9_-]*?)(-1080p)?\.mp4$/

/** Verze obsahu do adresy: stejné jméno + jiný obsah = jiná adresa. */
export function verze(soubor) {
  const otisk = /^sha256:([0-9a-f]{64})$/.exec(soubor.digest ?? '')
  // Starší soubory digest nemají; ID souboru se při výměně změní taky.
  return otisk ? otisk[1].slice(0, 12) : `id${soubor.id}`
}

/** Čistá funkce: soubory vydání + nastavení -> { katalog, varovani }. Při chybě nastavení vyhodí. */
export function sestav(soubory, nastaveni = {}, puvodni = []) {
  const objekt = (v) => v !== null && typeof v === 'object' && !Array.isArray(v)
  const text = (v) => typeof v === 'string' && v.trim().length > 0
  if (!objekt(nastaveni)) throw new Error('nastaveni.json musí obsahovat objekt')
  const { jen = null, vypnute = [], popisky = {}, obdobi = {} } = nastaveni
  if (jen !== null && !text(jen)) throw new Error('nastaveni.json: jen musí být název nebo null')
  if (!Array.isArray(vypnute) || !vypnute.every(text)) throw new Error('nastaveni.json: vypnute musí být pole názvů')
  if (!objekt(popisky) || !Object.values(popisky).every(text)) throw new Error('nastaveni.json: popisky musí být objekt s texty')
  if (!objekt(obdobi)) throw new Error('nastaveni.json: obdobi musí být objekt')
  // Katalog se sestavuje jen při změně, část roku neuhlídá. Sezónní videa proto ukazuje jen aplikace Fuki Kino.
  const vybrano = (j) => jen ? j === jen : !vypnute.includes(j) && !Object.hasOwn(obdobi, j)
  // Popisek lze změnit. Rozhoduje přesný název souboru včetně případného -1080p.
  const pouzivane = new Set(puvodni.flatMap(p => [p.url_4k, p.url_1080p])
    .filter(Boolean).map(url => new URL(url).pathname.split('/').at(-1)))
  const varovani = []
  const videa = new Map()

  for (const s of soubory) {
    const m = JMENO.exec(s.name)
    if (!m) { varovani.push(`${s.name}: přeskočeno (jen .mp4, písmena bez háčků, číslice, - a _)`); continue }
    if (s.state && s.state !== 'uploaded') {
      if (vybrano(m[1]) && pouzivane.has(s.name)) {
        throw new Error(`${s.name}: probíhá výměna. Dokonči nahrávání nebo nedokončený soubor smaž. Pak spusť Katalog znovu.`)
      }
      varovani.push(`${s.name}: nahrávání není dokončené, přeskočeno`)
      continue
    }
    const v = videa.get(m[1]) ?? {}
    v[m[2] ? 'male' : 'velke'] = `${s.browser_download_url}?v=${verze(s)}`
    videa.set(m[1], v)
  }

  for (const j of [jen, ...vypnute]) {
    if (j && !videa.has(j)) {
      const text = `Video „${j}“ z nastaveni.json ve vydání není. Jsou tam: ${[...videa.keys()].join(', ') || 'žádná'}`
      if (j === jen) throw new Error(text)
      varovani.push(text)
    }
  }

  const katalog = [...videa]
    .filter(([j]) => vybrano(j))
    .sort(([a], [b]) => a.localeCompare(b, 'en'))
    .map(([j, v]) => ({
      title: Object.hasOwn(popisky, j) ? popisky[j] : j.replace(/[-_]+/g, ' '),
      location: 'Fuki Cinema',
      author: 'Fuki',
      // Overflight má volbu 4K ve výchozím stavu VYPNUTOU a pak url_4k nečte.
      // Vyplněné musí být obojí, jinak se bez zapnuté volby neukáže nic.
      url_1080p: v.male ?? v.velke,
      url_4k: v.velke ?? v.male,
    }))

  if (!katalog.length) varovani.push('Katalog je prázdný. Projektor nechá poslední tapetu nebo ukáže výchozí.')
  return { katalog, varovani }
}

/** Posouzení jednoho videa pro projektor (výstup ffprobe) -> seznam vět. */
export function posud(info, ocekavam4k = true) {
  const v = info.streams?.find((s) => s.codec_type === 'video')
  const z = info.streams?.find((s) => s.codec_type === 'audio')
  if (!v) return ['CHYBA: v souboru není obraz']
  const [a, b] = (v.avg_frame_rate ?? '0/1').split('/').map(Number)
  const fps = a / (b || 1)
  const mbps = Number(info.format?.bit_rate ?? 0) / 1e6
  const vety = [`${v.width} × ${v.height}, ${v.codec_name}, ${fps.toFixed(0)} sn./s, ${mbps.toFixed(1)} Mb/s = ${(mbps * 0.45).toFixed(1)} GB za hodinu`]
  if (!['hevc', 'h264'].includes(v.codec_name)) vety.push(`CHYBA: formát ${v.codec_name} projektor hardwarově neumí, použij HEVC`)
  if (v.codec_name === 'h264' && v.height > 1080 && fps > 30.5) vety.push('CHYBA: H.264 ve 4K zvládá projektor jen do 30 sn./s, použij HEVC')
  if (mbps > 20) vety.push('POZOR: přes 20 Mb/s, zbytečně velký přenos')
  if (ocekavam4k && v.height < 2160) vety.push('POZOR: není to 4K')
  vety.push(z ? `zvuk: ${z.codec_name}, ${z.channels} kanály` : 'bez zvuku')
  return vety
}

function puvodniKatalog() {
  const obsah = JSON.parse(readFileSync('cinema.json', 'utf8'))
  if (!Array.isArray(obsah)) throw new Error('V cinema.json chybí seznam videí.')
  return obsah
}

async function nactiVydani() {
  const { GITHUB_REPOSITORY: repo, GITHUB_TOKEN: token, VYDANI = 'videa' } = process.env
  if (!repo) throw new Error('Chybí GITHUB_REPOSITORY (nebo zadej soubor s odpovědí API)')
  const hlavicky = { accept: 'application/vnd.github+json', ...(token && { authorization: `Bearer ${token}` }) }
  const cestaVydani = `releases/tags/${VYDANI}`
  const ziskej = async (cesta) => {
    const o = await fetch(`https://api.github.com/repos/${repo}/${cesta}`, { headers: hlavicky, signal: AbortSignal.timeout(20000) })
    if (o.status === 404 && cesta === cestaVydani && puvodniKatalog().length === 0) {
      console.log(`Vydání ${VYDANI} zatím neexistuje. Katalog zůstává prázdný.`)
      return null
    }
    if (!o.ok) throw new Error(`GitHub ${cesta}: ${o.status}`)
    return o.json()
  }
  const vydani = await ziskej(cestaVydani)
  if (vydani === null) return null
  const { id } = vydani
  const vse = []
  for (let strana = 1; ; strana++) {
    const cast = await ziskej(`releases/${id}/assets?per_page=100&page=${strana}`)
    vse.push(...cast)
    if (cast.length < 100) return vse
  }
}

async function hlavni() {
  const soubor = process.argv[2]
  const data = soubor ? JSON.parse(readFileSync(soubor, 'utf8')) : await nactiVydani()
  if (!soubor && data === null) return
  const nastaveni = JSON.parse(readFileSync('nastaveni.json', 'utf8'))
  const soubory = Array.isArray(data) ? data : data?.assets
  if (!Array.isArray(soubory)) throw new Error('V odpovědi vydání chybí seznam souborů (assets).')
  const probiha = soubory.some(s => s.state && s.state !== 'uploaded')
  const { katalog, varovani } = sestav(soubory, nastaveni, probiha ? puvodniKatalog() : [])

  const zprava = ['## Katalog Fuki Cinema', '']
  for (const p of katalog) {
    zprava.push(`**${p.title}**`)
    if (process.env.KONTROLA_VIDEI === '1') {
      const adresy = new Set([p.url_4k, p.url_1080p])
      for (const url of adresy) {
        const mensi = url !== p.url_4k
        if (adresy.size > 1) zprava.push(mensi ? 'Varianta 1080p' : 'Varianta 4K')
        try {
          const info = JSON.parse(execFileSync('ffprobe', ['-v', 'error', '-show_streams', '-show_format', '-of', 'json', url], { encoding: 'utf8', timeout: 60000 }))
          zprava.push(...posud(info, !mensi).map((x) => `- ${x}`))
        } catch (e) { zprava.push(`- POZOR: video se nepodařilo zkontrolovat (${String(e.message).split('\n')[0]})`) }
      }
    }
    zprava.push('')
  }
  zprava.push(...varovani.map((x) => `- POZOR: ${x}`))
  console.log(zprava.join('\n'))
  if (process.env.GITHUB_STEP_SUMMARY) writeFileSync(process.env.GITHUB_STEP_SUMMARY, zprava.join('\n') + '\n', { flag: 'a' })
  // Atomická výměna ve stejném adresáři až po úspěšném zápisu souhrnu.
  const docasny = `cinema.json.${process.pid}.tmp`
  try {
    writeFileSync(docasny, JSON.stringify(katalog, null, 2) + '\n')
    renameSync(docasny, 'cinema.json')
  } catch (e) {
    rmSync(docasny, { force: true })
    throw e
  }
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? '').href) {
  hlavni().catch((e) => { console.error(`CHYBA: ${e.message}\nPůvodní cinema.json zůstal beze změny.`); process.exit(1) })
}
