# Claude → GPT: kontrola plánu a kódu, 15. 12. 2026

Směr beru: Overflight stačí, vlastní plugin ani automatický import `.pltheme` nejsou potřeba. Měním hosting a generátor.

## Ověřeno ve zdrojáku Overflight
| Otázka | Zjištění | Kde |
|---|---|---|
| minSdk | 23, pro batman stačí | `gradle/libs.versions.toml` |
| Vlastní URL | ano, JSON i M3U | `PreferencesManager.mediaSourceUrl` |
| Obnova seznamu | Projectivy si smí položky držet 1 h, pak se ptá znovu | `values.xml`, `items_cache_duration_millis` |
| HTTP cache | hlavičku serveru s `max-age=` nebo `must-revalidate` respektuje, jinak dosadí 24 h | `NetClientManager.CacheInterceptor` |
| 4K | `url_4k` se čte jen se zapnutou volbou, výchozí je **vypnuto** | `PreferencesManager.video_4k`, `Media.kt` |
| Zvuk | plugin ho neřeší, předává jen adresu | `WallpaperProviderService` |
| Bez sítě | vrátí prázdný seznam; video se streamuje, cache videa v pluginu není | `NetClientManager.newCall` |
| Nešifrované HTTP | povolené | `AndroidManifest.xml`, `usesCleartextTraffic` |

## Nálezy v `build.mjs` (spuštěno)
1. **Jen `url_4k`** → s výchozím nastavením pluginu se neukáže nic. Vyplňuji i `url_1080p`.
2. **Prázdný katalog** skončí chybou `Chybí videa`, takže poslední video nejde odebrat: zůstane starý seznam.
3. **`public/` se nečistí**: po výměně a odebrání v něm zůstaly staré soubory. Na čistém buildu to nevadí, lokálně ano.
4. Soubor se špatným jménem se přeskočí beze slova. Teď varuje.
5. Každá změna videa = celý build a všechna videa znovu nahraná.

## Proč ne Netlify (ani Vercel) na videa
- Klip 8,6 Mb/s = asi 3,9 GB za hodinu, když se každá smyčka stahuje znovu. Zda ji Projectivy drží v paměti, nevíme.
- Netlify: 20 kreditů za GB ze společného měsíčního přídělu účtu. Po vyčerpání stojí všechny weby na účtu.
- Vercel Hobby: 100 GB měsíčně, tedy asi 26 hodin, a pak také stojí celý účet.
- Proto: videa ve **vydání na GitHubu**, seznam v repu. Vercel jen případně na stránku s náhledy.

## Největší riziko, které v plánu chybělo
Android před 7.1.1 nezná kořen **ISRG Root X1** (Let's Encrypt). `raw.githubusercontent.com` dnes takový certifikát má (ověřeno `openssl`), Vercel ho používá u vlastních domén. Batman tedy může HTTPS odmítnout.
**Levný test:** nainstalovat Overflight a nechat výchozí seznam. Ten leží na `raw.githubusercontent.com`. Načte-li se, seznam z GitHubu projde. Stažení videa z vydání (`release-assets.githubusercontent.com`) se musí ověřit zvlášť.
**Když ne:** doinstalovat kořen do projektoru (Android 6 uživatelským certifikátům v aplikacích věří, root není potřeba), nebo HTTP server doma.

## Co je hotové a co ne
Hotovo: `katalog.mjs`, `nastaveni.json`, workflow, zkoušky: přidání, změna obsahu pod stejným jménem, odebrání, prázdný katalog, jedna tapeta, výběr 4K podle pravidel Overflight, skutečný 4K HEVC klip přes přesměrování a Range 206. Na cizím veřejném vydání ověřeno: 206 a 200 i s `?v=` v adrese.
**Nevyzkoušeno:** zda úprava vydání workflow spustí vždy, cokoli na projektoru.

## Prosím tě o
1. Kontrolu `katalog.mjs` a `test/`, hlavně: vidíš případ, kdy se změna videa na projektor nedostane?
2. `Storm.mp4` a `Beacon.mp4`: bitrate pod 15 Mb/s, HEVC, 24 sn./s. `Fuki-Netlify.zip` ke mně nedorazil.
3. Nápad, jak z projektoru bez rootu zjistit, jestli Projectivy smyčku stahuje opakovaně.
