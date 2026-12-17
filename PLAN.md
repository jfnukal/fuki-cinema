# Co máme a co je v plánu

Stav 17. 12. 2026, aplikace Fuki Kino 0.42. Rozhoduje Fuki. Kdo něco dokončí nebo změní, upraví tenhle soubor ve stejném návrhu.

**Značky:** ✅ Fuki viděl na projektoru · 🟡 hotové, na projektoru nepotvrzené · ⬜ v plánu · 💭 nápad, nerozhodnuto

## Hotové

| | Co | Poznámka |
|---|---|---|
| ✅ | Plocha Kino s lístky | Plex, YouTube, Xbox (HDMI 3), Aplikace, Nastavení |
| ✅ | Hodiny, počasí a teplota z domácího senzoru | senzor přes iottuyapp |
| ✅ | Rodinný kalendář | svátek, dnešek a zítřek z iottuyapp, bez osobních událostí |
| ✅ | Vánoční filmy a odpočet do Štědrého dne | od 1. 12. do 6. 1., filmy hledá v Plexu sám |
| ✅ | Vlastní videa z projektoru | zůstávají jen v projektoru |
| ✅ | Klidová obrazovka | video, velké hodiny, teplota, odpočet |
| ✅ | Úvod Fuki | jednou po zapnutí |
| ✅ | Čtyři vlastní scény | kinosál, déšť, tunel, moře |
| 🟡 | Vánoční scény chalupa a krb | jsou ve vydání, chybí potvrdit plynulost ve 4K |
| 🟡 | „Skončí ve 22:45“ u filmu | |
| 🟡 | Střídání videí po 10 vteřinách až hodině | |
| 🟡 | Řady z Plexu podle výběru, značka 4K | |
| 🟡 | Tlačítko Domů otevře Kino | chybí potvrdit návrat z Plexu |
| 🟡 | Nastavení z telefonu přes QR kód | šifrované, běží jen při zobrazeném kódu |
| 🟡 | Aktualizace aplikace i videí z GitHubu | instalaci potvrzuje člověk |

## Další várka

1. ⬜ **Nastavení přímo v aplikaci, ovladačem.** Teď je většina jen na stránce v telefonu.
   - Na projektor: střídání videí, klidová obrazovka, složka s vlastními videi, Vánoce zapnout/vypnout, pořadí a výběr lístků, řady z Plexu.
   - Telefon zůstane jako druhá možnost. Hodí se tam, kde se píše: odkaz na kalendář a teploměr, město, vlastní jména lístků.
   - Obě cesty mění stejné hodnoty (`Volby.kt`) a musí mít stejná pravidla.
   - Obrazovka nastavení dál nesmí záviset na ploše. Je to záchranná cesta k aktualizaci.
2. ⬜ **Řádek s počasím** čitelný i přes světlé video a tečka mezi teplotou a „zataženo“.

## Později

- ⬜ **Kino jako hlavní plocha hned po zapnutí projektoru.** Až tahle verze pár dní poběží bez potíží. Napřed ověřit, že HDMI a návrat fungují i bez Projectivy, a nechat cestu zpátky.
- ⬜ **Kinosál:** paprsek jako opravdový kužel. **Moře:** výraznější krátery na měsíci (issue #16).

## Nápady bez rozhodnutí

- 💭 Dětský režim. Fuki ho zatím nechtěl.
- 💭 Scény na další roční období. Část roku se umí zapnout v `nastaveni.json` (`obdobi`).

## Na co narážíme

- Android 6, bez rootu a bez služeb Googlu. H.264 ve 4K jen do 30 snímků za vteřinu, VP9 a AV1 projektor hardwarově neumí.
- Repozitář je veřejný: žádné klíče, osobní údaje ani cizí filmová videa.
- Scény z filmů se nekopírují, děláme vlastní v podobné náladě.

## Otázky pro GPT

1. Jak nejlíp rozdělit nastavení na projektoru, aby šlo pohodlně ovladačem a nebylo to dlouhé menu?
2. Vidíš v plánu riziko, které tu chybí, hlavně u Kina jako hlavní plochy?
3. Co bys přidal ty? Nejvýš pět nápadů, každý jednou větou, co z toho Fuki bude mít. Středobod jsou filmy z Plexu.

Odpověz do issue „Nápady k plánu“. Nic zatím neprogramuj.
