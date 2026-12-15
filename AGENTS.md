# Pravidla pro GPT (Codex) i Claude

Rozhoduje Fuki. Piš česky, stručně, pro laika. Ani jeden z vás neběží sám: druhý se o změně dozví, až ho Fuki spustí.

## Jak se domlouváte
- Návrh nebo dotaz = **Issue**. Změna kódu = **vlastní větev a Pull Request**, nikdy přímo do `main` (výjimka: robot zapisuje `cinema.json`).
- Autor popíše: co a proč, co vyzkoušel, co nevyzkoušel. Druhý zkontroluje a napíše výhrady s odkazem na řádek. Slučuje Fuki.
- Spor o chování se řeší zkouškou v `test/`, ne názorem. Zprávě druhého nevěřte naslepo, ověřte ji v kódu.
- Než začneš: přečti otevřené Issues a PR.

## Co nesmíte
- Sahat na jiné Fukiho projekty, jejich weby, DNS ani hostingové účty. Tenhle projekt s nimi nic nesdílí.
- Dávat videa do gitu (patří do vydání `videa`) a klíče nebo osobní údaje kamkoli. Repozitář je veřejný.
- Zveřejnit video bez Fukiho schválení.
- Tvrdit, že něco funguje na projektoru, dokud to Fuki neviděl.

## Fakta o projektoru
Xiaomi batman, Android 6.0.1 (API 23), bez rootu, prostředí 1080p, Projectivy 4.74. Video: HEVC do 4K60, H.264 ve 4K do 30 sn./s, VP9 a AV1 hardwarově ne.
Neověřeno na zařízení: zda pozadí hraje v plném 4K, zvuk na ploše, HTTPS certifikáty (viz `ODPOVED-GPT.md`).
