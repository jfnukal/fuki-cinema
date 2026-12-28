# Pravidla pro GPT (Codex) i Claude

Rozhoduje Fuki. Piš česky, stručně, pro laika. Ani jeden z vás neběží sám: druhý se o změně dozví, až ho Fuki spustí.

## Jak se domlouváte
- Návrh nebo dotaz = **Issue**. Změna kódu = **vlastní větev a Pull Request**, nikdy přímo do `main` (výjimka: robot zapisuje `cinema.json`).
- Autor popíše: co a proč, co vyzkoušel, co nevyzkoušel. Druhý zkontroluje a napíše výhrady s odkazem na řádek. Slučuje Fuki.
- Změna, kterou Fuki na projektoru uvidí, přidá nahoru do `aplikace/app/src/main/assets/novinky.json` nový záznam (číslo o jedna vyšší, datum, 1 až 5 vět pro laika). Po aktualizaci se mu ukáže na ploše.
- Spor o chování se řeší zkouškou v `test/`, ne názorem. Zprávě druhého nevěřte naslepo, ověřte ji v kódu.
- Než začneš: přečti otevřené Issues a PR.

## Co nesmíte
- Sahat na jiné Fukiho projekty, jejich weby, DNS ani hostingové účty. Tenhle projekt s nimi nic nesdílí.
- Dávat videa do gitu (patří do vydání `videa`) a klíče nebo osobní údaje kamkoli. Repozitář je veřejný.
- Zveřejnit video bez Fukiho schválení.
- Tvrdit, že něco funguje na projektoru, dokud to Fuki neviděl.

## Fakta o projektoru
Xiaomi batman, Android 6.0.1 (API 23), bez rootu, prostředí 1080p, Projectivy 4.74. Video: HEVC do 4K60, H.264 ve 4K do 30 sn./s, VP9 a AV1 hardwarově ne.
Teploty: `/sys/class/projector/laser-projector/projector-{0..3}-temp/temp` (okolí, barevné kolo, laser 1, laser 2) a `fan_level` jdou číst bez rootu a sedí se servisním menu (průzkum na projektoru 28. 12.). `dmd_temp` je pořád 0. Zapisovat do souborů ovladače aplikace nemůže.
Past ve zkouškách na emulátoru Androidu 6: `listOf("…", …)` se šesti a více texty přímo v těle dlouhé zkoušky s `try` umí přijít jako null („Attempt to get length of null array“). Překladač z něj dělá `filled-new-array/range` a emulátor ho v takové metodě pokazí; stejný seznam uvnitř `cekej { }` nebo před `try` funguje (28. 12., dvakrát: `nastaveniZTelefonu`, `teplotyProjektoru`). V aplikaci takové místo 28. 12. není: všech osm dlouhých seznamů textů je v metodách bez `try`. Nový dlouhý seznam textů v aplikaci dej do konstanty, ne do metody s `try`.
Neověřeno na zařízení: zda pozadí hraje v plném 4K, zvuk na ploše, HTTPS certifikáty (viz `ODPOVED-GPT.md`).
