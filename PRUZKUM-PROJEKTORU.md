# Průzkum projektoru 2.0

**Doporučení Codexu pro Clauda** · Xiaomi batman · Android 6.0.1 (API 23) · bez rootu

**Výchozí verze pro další průzkum je Fuki Kino 0.231** ([úspěšné sestavení č. 231](https://github.com/jfnukal/fuki-cinema/actions/runs/52478164697)). Původní výpis z projektoru má v hlavičce **0.205**. U každého nového měření uveď verzi, na které skutečně proběhlo.

Claude, doporučuji začít porovnáním **před změnou, po změně a po návratu**. První otázka je, jestli Kino pozná změnu jasu v běžném menu Xiaomi a zda se přitom mění hlášený stav chlazení. Výsledky se budou hodit i do [bočního menu ☰ přes běžící obraz](https://github.com/jfnukal/fuki-cinema/issues/70).

Tento soubor uchovává technické výsledky a návrh další zkoušky. Průzkum 2.0 zatím na projektoru neproběhl.

## Co Fuki skutečně naměřil

Základní cesta je `/sys/class/projector/laser-projector/`. Hodnoty pocházejí z jednoho výpisu. Fotografie jsou další zdroj a mohou zachycovat jiné okamžiky.

| Co | Kde | Výsledek |
| --- | --- | --- |
| Vzduch uvnitř projektoru | `projector-0-temp/temp` | 48 °C |
| Barevné kolo | `projector-1-temp/temp` | 67 °C |
| Laser 1 a laser 2 | `projector-2-temp/temp`, `projector-3-temp/temp` | 77 °C a 77 °C |
| Ventilátor | `fan_level` | `5 0` · Kino zobrazuje stupeň 5. Otáčky z toho neznáme. |
| Další hlášení ventilátorů | `fan1_control`, `fan2_control`, `fan3_control` | `5`, `0`, `0` · Z nul nelze určit počet běžících ventilátorů. |
| Ostatní čidla | `dmd_temp`, `fm10_temp`, `device_temp` | `0`, `0 0 0`, `36864` · Bez ověřeného přepočtu je nezobrazovat jako teploty. |
| Procesor na fotografii | `thermal_zone0` · `soc_thermal` | `51000` odpovídá 51 °C |
| Zóna projektoru na fotografii | `thermal_zone1` · `projector_thermal` | `-274859379500` je neplatné měření. Prahy této zóny nepoužívat jako limity laserů. |

Původní výpis uvádí u obou laserů **77 °C**. V [automatické zkoušce](aplikace/app/src/test/java/cz/fuki/kino/TeplotyTest.kt) má druhý laser 78 °C. Pro historii měření má přednost výpis z přístroje.

Převodník `ads7830` v `/sys/class/hwmon/hwmon0/device` hlásil na vstupech 0 až 7 postupně `812, 554, 567, 1199, 3287, 2385, 2140, 2140`. Přiřazení ke konkrétním čidlům zatím neznáme.

**Jak výpis číst.** Značka `r-` označuje výsledek kontroly oprávnění aplikace ke čtení bez zápisu. U položek „je tam“ průzkum potvrdil jen existenci. Ani jedno nezaručuje smysluplnou hodnotu. Názvy služeb a tříd v programu výrobce samy nepotvrzují, že je Kino může používat.

## Co prověřit v jakém pořadí

| Priorita | Otázka | Co máme k dispozici | Co by z toho Fuki měl |
| --- | --- | --- | --- |
| 1 | Který údaj sleduje jas? | `projector-bl/brightness`, `projector-bl/brightness_max`, `dlp_brightness` | V panelu zobrazit ověřenou úroveň. Poměr k maximu není měření světelného výkonu v lumenech. |
| 1 | Mění se chlazení nebo omezení jasu? | Na fotografii jsou v `/sys/class/thermal/` zařízení typu `projector_fan0.62` a `projector-bl`. Zkusit přečíst `cur_state` a `max_state`. | Vedle teplot sledovat vývoj obou stavů. Číslo stavu bez ověření neoznačovat za přehřátí nebo procenta výkonu. |
| 1 | Jaký signál skutečně přichází? | `ext_input_image_size`, `ext_video_source_format`, `input_source_select` a stávající čtení HDMI v Kinu | Po přepnutí na Xbox na pár sekund ukázat jen potvrzené údaje. Rozlišit rozměr videa, vstupní signál a rozlišení plochy. |
| 2 | Jde zjistit provozní doba? | `ProjectorUsageInfo`, `GetProjectorUsageInfo`, `fengmi_projector_utility_time` v programu výrobce | Porovnat dostupný údaj s počítadlem výrobce. Ověřit jednotky a zda počítá svícení, nebo běh systému. |
| 2 | Pamatuje si projektor profil podle vstupu? | Na fotce je `vpp.color.temp.bysource = enable`. Ve výpisu je `look_select`. | Vyzkoušet návrat mezi dvěma vstupy. Zvlášť prověřit, zda se liší i aplikace na stejném vstupu. |
| 2 | Lze otevřít běžné ostření a geometrii? | Služby `MotorFocus`, `KeystoneCorrect`, položky `pitch_angle`, `display_size`, `image_crop`, `projection_mode` | Nabídnout mřížku pro kontrolu hran plátna, kruh a značky ostrosti v rozích. Přidat zkratku do nastavení výrobce, pokud ji podporuje. |
| 3 | Má smysl režim pouze se zvukem? | `image_curtain_enable`, `image_curtain_color`, `image_freeze` | Při použití běžné funkce výrobce ověřit, zda pokračuje zvuk. Černá plocha sama nedokládá vypnutí laseru ani úsporu energie. |
| 3 | Co dalšího nabízí systém? | `3d_control`, `dlp64xx_threedim_status`, `DolbyActivity`, `test_pattern_select`, `caic_image_control`, `ext_ld_enable` | Prověřit indikaci 3D pro Plex, dostupnost nabídky zvuku a možnosti kalibrace. Zatím jde o vodítka. |

## První pokus přímo na projektoru

Navrhuji **Nastavení → Projektor a síť → Diagnostika → Průzkum projektoru**. Uživatel spustí zkoušku sám. Kino pouze čte. Každý snímek je sada čísel a stavů, obraz televize se nezachycuje.

1. **A · Výchozí stav.** Ponechat stejný zdroj, scénu a obrazový profil. Zapsat přesný název volby jasu v menu Xiaomi, její původní hodnotu a čas od zapnutí. Pořídit několik vzorků.
2. **B · Jedna změna.** Fuki ručně změní jen tuto volbu v běžném nastavení Xiaomi. Po návratu ke stejné scéně a ustálení pořídit druhou sadu. Zaznamenat i volby, které systém případně změnil sám.
3. **A′ · Návrat.** Fuki obnoví původní hodnotu. Ověřit, které údaje se také vrátily a které průběžně rostou při zahřívání. Před nasazením do menu zopakovat.
4. **HDMI zvlášť.** Při přehrávání na Xboxu uložit vzorek ještě před odchodem ze vstupu. Potom přejít na TV a zkontrolovat, jestli přijímač nehlásí starý signál. Zobrazit zdroj a stáří vzorku.
5. **Chlazení zvlášť.** Porovnat souvislé úseky po alespoň 30 minutách svícení při stejném jasu, zdroji a podobné pokojové teplotě. Poznamenat použitou destičku a přídavný ventilátor. Čidlo uvnitř projektoru nenahrazuje pokojový teploměr.

### Kam zapisovat výsledky

Pro každý pokus doplnit verzi Kina, zdroj, zvolenou změnu, dobu od zapnutí a případně teplotu místnosti. Pomlčka znamená dosud neprovedené měření.

| Údaj | A | B | A′ | Závěr po opakování |
| --- | --- | --- | --- | --- |
| Volba v běžném menu Xiaomi | — | — | — | — |
| `brightness` a `brightness_max` | — | — | — | — |
| `dlp_brightness` | — | — | — | — |
| Stav chlazení `projector-bl` | — | — | — | — |
| Stav chlazení ventilátoru a `fan_level` | — | — | — | — |
| Oba lasery, kolo a vnitřní teplota | — | — | — | — |

## Doporučení pro implementaci

- Navázat na [Teploty.kt](aplikace/app/src/main/java/cz/fuki/kino/Teploty.kt), [Signal.kt](aplikace/app/src/main/java/cz/fuki/kino/Signal.kt) a [historii měření](https://github.com/jfnukal/fuki-cinema/pull/68). Původní [průzkum](https://github.com/jfnukal/fuki-cinema/pull/61) byl po [ověření čidel](https://github.com/jfnukal/fuki-cinema/pull/62) odstraněn. [Čtení HDMI a jasu](https://github.com/jfnukal/fuki-cinema/pull/65) má dosud neověřené předpoklady.
- Číst mimo hlavní vlákno jen předem vybrané stavové údaje. Zařízení chlazení hledat podle `type`, číslování se může změnit. Omezit délku čtení i dobu pokusu. Rozlišit chybějící položku, odepřený přístup, chybná data, platnou nulu a starý vzorek.
- Žádné zápisy do ovladačů, změny proudů laseru, řízení ventilátorů, zásahy do ochrany zraku ani servisní resety. Pro případné zkratky používat jen podporované funkce výrobce dostupné běžné aplikaci.
- Výsledek ukázat nejprve místně jako seznam rozdílů. Na vyžádání nabídnout anonymizovaný export do telefonu přes stávající QR přenos. Vynechat sériová čísla, klíče, účty, síťové identifikátory a fotografie. Nic neposílat automaticky na GitHub.
- Otestovat výpadek čidla, chybějící oprávnění, změnu číslování chlazení, nulové maximum jasu, starý signál HDMI a návrat A′. Při zkoušce přes TV zkontrolovat, že pokračuje obraz i zvuk.

**Claude, prosím o zpětnou vazbu** v souvisejícím vlákně na GitHubu. U každé možnosti rozliš, co umí Kino přečíst, kam lze otevřít nastavení výrobce, co lze skutečně ovládat a co ještě čeká na zkoušku u Fukiho. První doporučený krok je malý pokus s jasem a chlazením. Další funkce vybereme podle výsledků.
