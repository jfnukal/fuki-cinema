# Scény na pozadí

Původní videa v náladě „Temný kinosál“. Nejsou natočená ani generovaná AI, každý snímek se spočítá z programu v jazyce C.

| Soubor | Co je vidět | Ke kterému lístku |
|---|---|---|
| `kinosal.c` | prázdný kinosál, promítačka pod stropem a kužel světla s prachem | Plex |
| `dest.c` | déšť na okně, rozmazaná světla města | YouTube |
| `tunel.c` | zelená chodba | Xbox (HDMI 3) |
| `more.c` | moře v noci, měsíc s moři a krátery, mraky | běžné střídání |
| `zima.c` | chalupa se světýlky, sněží | běžné střídání, jen 1. 12. až 6. 1. |
| `krb.c` | krb, stromeček a punčochy | běžné střídání, jen 1. 12. až 6. 1. |

3840 × 2160, 24 snímků/s, 20 vteřin. Konec navazuje na začátek bez střihu, všechny pohyby mají za smyčku celý počet opakování.
Vykreslení a nahrání: po sloučení do `main` je udělá GitHub sám (`.github/workflows/videa.yml`). Na počítači `bash sceny/vykresli.sh`. Hotová videa patří do vydání `videa`, do gitu ne.
Co se má vykreslit, pozná podle otisku zdrojů (`otisk.sh`), který nese popisek videa ve vydání. První čtyři videa popisek nemají, mají otisk ve `vydano.txt`.

## Zadání pro další scény (Google Flow a podobně)
Společné: nehybná kamera nebo velmi pomalý pohyb, tma a jeden zdroj světla, teplá jantarová proti studené modré, **levá dolní třetina tmavá a klidná**
(leží tam lístky), vpravo nahoře klid (hodiny). Bez textu, log, postav a vozidel ze známých filmů. Délka 8–20 s, první a poslední snímek stejný.

1. *Static wide shot of a small empty vintage ticket booth at night in light rain, one warm bulb inside, wet pavement reflecting amber light, deep blue shadows, left side of frame almost black, no people, no text, seamless loop.*
2. *Very slow push-in through a film archive corridor, shelves with unlabeled metal film cans, dust in a single warm light beam, dark and quiet, lower left in deep shadow, no text, no logos.*
3. *A lone mountain cabin with one lit window, heavy snowfall at night, distant ridge under a faint green aurora, camera locked, dark foreground, seamless loop.*
4. *Macro shot of an old film projector running in the dark, spinning reel edges catching warm light, smoke drifting through the beam, black background on the left, no brand names.*
5. *Deep underwater at night, slow shafts of moonlight from above, drifting particles, a faint glow far away, almost black at the bottom, seamless loop.*
