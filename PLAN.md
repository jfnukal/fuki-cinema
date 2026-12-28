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

## Rozpracované (čeká na kontrolu a schválení)

- 🟡 **TV: ČT sport a ČT2.** Návrh v issue #24, vzhled v #25 (Fuki vybral variantu C: lístek TV pustí rovnou poslední stanici, OK vysune seznam přes obraz).
  - ✅ Etapa 0: **Zkouška TV** v Nastavení → Televize. Na projektoru 18. 12.: obě stanice 1920 × 1080, 50 snímků, český zvuk, žádný zahozený snímek. Plátno umí jen 60 Hz, takže rychlý pohyb kamery může lehce cukat. ČT2 místo jednoho pořadu vysílala ceduli „pořad nelze přehrát“: některé pořady pouští ČT jen chráněně a Kino je nepřehraje.
  - ✅ Etapa 1: **lístek Televize.** Pustí rovnou naposledy sledovanou stanici. Šipky nahoru a dolů přepínají, OK vysune seznam stanic přes obraz, Zpět vrací na plochu. Když to nejde, řekne proč a nabídne zkusit znovu nebo jinou stanici. Lístek se na plochu přidá sám, jednou. Fuki 18. 12.: hraje, seznam vlevo funguje.
  - ✅ **Ostrý obraz hned po spuštění** (Fuki 18. 12.: začínalo to velmi hrubě). Přehrávač začíná nejlepší kvalitou a ubírá, jen když připojení nestačí. Fuki 20. 12.: na projektoru v pořádku.
  - ✅ **Další stanice ČT:** za ČT sport a ČT2 jsou v seznamu ČT1, ČT24, ČT :D a ČT art. Která teď nevysílá (ČT :D v noci, ČT art přes den), je v seznamu šedě a šipky ji při přepínání přeskočí. Fuki 20. 12.: na projektoru v pořádku.
  - 🟡 Etapa 2: **program a ČT sport Plus.** V pruhu dole a v seznamu je, co stanice právě vysílá, do kdy a co bude potom. Běžící přenosy ČT sport Plus jsou v seznamu pod stanicemi, dokud běží. U pořadu, který ČT na internetu nevysílá, pruh nezmizí a řekne to. Bez programu se hraje dál, jen bez popisků. Na projektoru nevyzkoušeno.
  - 🟡 **Chráněné pořady ČT v Televizi** (Fuki 20. 12.: „ano, udělej“). Stanice ČT se hrají chráněnou cestou (Widevine), takže je vidět i pořad, místo kterého byla cedule „použijte prohlížeč s podporou DRM“. Chráněně se hraje pořád: cedule není nijak označená a aplikace by ji nepoznala. Když to chráněně nejde, hraje se obyčejné vysílání jako dřív a v seznamu stanic stojí proč. Za web ČT se Televize nevydává. Jde vypnout v Nastavení → Televize. Na projektoru zatím jen ve Zkoušce TV. **Prima sport:** viz níž a issue #33.
  - ✅ **Zkouška Prima sport** bez účtu: pátý pokus ve Zkoušce TV pouští vysílání, které Prima sport posílá chytrým televizím („červené tlačítko“). Střední kvalita, nikdo ho pro jiné přehrávače neslíbil. Do lístku Televize půjde, až Fuki uvidí, jak vypadá na plátně, a řekne ano (issue #33). Na projektoru 20. 12.: hraje, 768 × 432, 25 snímků, český zvuk, žádný zahozený snímek. Zkouška má přes obraz tabulku s měřením; celý obraz je až v Televizi (řádek níž).
  - 🟡 **Prima sport na porovnání** (Fuki 19. 12.): na konci seznamu stanic v Televizi jsou dva řádky. „Vlastní přehrávání“ hraje totéž vysílání pro chytré televize jako zkouška (bez účtu, 768 × 432). „Aplikace prima+“ otevře oficiální aplikaci (jen podle označení `cz.prima.tvapp`, případně `cz.iprima.app`), když v projektoru je; nainstalovat ji musí Fuki, projektor nemá Obchod Play. Jde vypnout v Nastavení → Televize. Přihlášení účtem prima+ přímo z Kina se nestaví, podmínky Primy to zakazují (issue #33).
  - ✅ **Zkouška chráněného vysílání** (koupené filmy a část sportu, kde je jinak na plátně cedule o DRM). Zkouška TV má ke každé stanici druhý pokus „chráněně“: napíše, jestli projektor dostal licenci, v jaké kvalitě hraje a jestli k tomu musel tvářit se jako web ČT. Lístek Televize chráněnou cestu nepoužívá, dokud Fuki neuvidí výsledek a nerozhodne (issue #33). Na projektoru 20. 12.: ČT2 chráněně hraje v plné kvalitě 1920 × 1080, 50 snímků, licenci projektor dostal i bez hlaviček webu, zahozeno 11 ze 495 snímků.
- 🟡 **Kino jako hlavní plocha Androidu** (Fuki 28. 12.: „abychom jej opravdu mohli nastavit jako výchozí a nabíhal opravdu výhradně zatím jen ten“). Nastavení → Projektor → Hlavní plocha, výchozí vypnuto. Zapnutí přihlásí Kino k Androidu jako plochu (`.Hlavni` v manifestu) a stránka sama říká, co ještě zbývá: vybrat Kino v okně Androidu („Vždy“), zapnout službu Kina, vypnout službu Projectivy. Kdyby měla plocha Xiaomi v Androidu přednost, Kino se přes ni otevře samo, nejvýš třikrát za půl minuty. Totéž dvě minuty po startu, kdyby Kino překryla úvodní obrazovka Xiaomi (na starších televizích vyskočí asi po 20 vteřinách a službě usnadnění o sobě neřekne). Aby Projectivy nebyla potřeba, jde z Kina přepnout na HDMI jinou cestou (přehrávač Xiaomi, HDMI 1 = 23) a otevřít nastavení projektoru i servisní menu. Nouzový návrat vypíná i tohle. Na projektoru nevyzkoušeno: jestli Android nabídne okno s výběrem, nebo má plocha Xiaomi přednost, a která cesta na HDMI funguje.
  - **První zkouška na projektoru** (Fuki 28. 12., verze 0.222): místo plochy naskočilo nastavení, ještě bez internetu. Příčina není potvrzená: ikona „Fuki Kino“ vedla do nastavení, nebo zasáhla pojistka. Ošetřené je obojí a `Zaznam.kt` píše deník, ze kterého to příště bude vidět.
  - **Kdyby měla Xiaomi přednost** a problikávala, jde odebrat přes ladění ADB bez rootu, vratně: `pm uninstall --user 0 com.mitv.tvhome`, zpátky `pm install -r <cesta z hlášení>`. `pm disable-user` na Androidu 6 nejde, shell k tomu nemá právo (ověřeno ve zdrojovém kódu 6.0.1). Bez zapnutého `.Hlavni` by zůstala černá obrazovka. Zatím se nedělá.
  - **Co může přestat** (hlášeno u MiTV4 s Androidem 6, u nás neověřeno): promítání z telefonu přes Xiaomi a jejich hlasové ovládání se probudí, až když se jednou ukáže plocha Xiaomi. Zdroj: `docs/devices/xiaomi-android6.md` v projektu Aerial (pengchujin/aerial-tv).
- 🟡 **Kino samo po zapnutí projektoru** (Nastavení → Projektor, výchozí vypnuto). Po startu i po probuzení ze spánku, každé zapnutí jednou. Když je Kino hlavní plochou, je to jen záloha. Když se plocha dvakrát za sebou nerozběhne, volba se sama vypne. Nouzový návrat ji vypíná taky. Po probuzení se neotevře přes to, co sis z plochy pustil (film, Xbox); co sis pustil z Projectivy, poznat neumí. Na projektoru nevyzkoušeno: nevíme, jestli Xiaomi zprávu o startu aplikaci pošle a jestli se při spánku plátno opravdu „zhasíná“. Stejně tak nevíme, jestli projektor vydá značku běhu, podle které se pozná restart (jinak se odhaduje z hodin).
- ✅ **Zvuk videí na pozadí** (verze 0.56, Nastavení → Pozadí). V klidu a u filmů je ticho. Na projektoru nepotvrzeno.
- ✅ **Zhasnutí obrazu** po 10 až 120 minutách bez ovladače (verze 0.56): černo, tlumené hodiny, video stojí. Na projektoru nepotvrzeno.
- ✅ **Opakování videí bez zaseknutí** (verze 0.56). Nový přehrávač, ten z Androidu zůstává jako záloha. Na projektoru nepotvrzeno.
- ✅ **Nastavení přímo v aplikaci, ovladačem** (verze 0.47). Telefon zůstává na odkazy, město a vlastní jména lístků.
- ✅ **Vzhled plochy s náhledem** (Nastavení → Vzhled plochy, návrh v #38). Vybraný lístek je natržený se slabou září místo silného rámečku, ostatní ztmavnou. Jde změnit způsob výběru, sílu záře, ztlumení, odstín pruhu pod lístky a velikost lístků. Zmenšený kus plochy vlevo ukáže změnu hned. Fuki 20. 12.: na projektoru v pořádku.
- ✅ **Velké lístky a útržky** (návrh B z #38). Když se lístky nevejdou vedle sebe, zůstane velkých jen tolik, aby byly vidět všechny, a ostatní se zmenší na útržek s ikonou a drobným jménem. Dojedeš-li na útržek, zvětší se a velký na opačném konci se zmenší. Jde vypnout v Nastavení → Vzhled plochy. Fuki 20. 12.: na projektoru v pořádku.
- ✅ **Správa videí na pozadí** (Nastavení → Pozadí → Videa, návrh v #38). Mřížka všech videí v projektoru se snímky a čísly pořadí, vlevo větší snímek toho, na kterém stojíš. Snímek se z videa vytáhne jednou a uloží. Každé video jde pustit na ploše, vypnout (zůstává v projektoru), posunout dřív nebo později a to z GitHubu i smazat: kontrola ho pak znovu nestáhne, dokud ho nevrátíš. Pořadí popořadě nebo náhodně. Fuki 20. 12.: na projektoru v pořádku.
- ✅ **Vstup HDMI jde změnit u lístku** (podržené OK na lístku na ploše, Nastavení → Plocha → Lístky na ploše → lístek → Vstup, nebo v telefonu). Xbox měl HDMI 3 napevno. Projektor má HDMI 1 až 3, čtvrtý se už nenabízí (starý lístek s ním jde opravit). Jeden vstup má nejvýš jeden lístek: ovladač obsazený vstup přeskočí, telefon ho nenabídne a projektor takové uložení odmítne. Fuki 20. 12.: Xbox přepnul, ale nejdřív nenašel kde. Proto je teď vstup u lístku první řádek a vede k němu podržené OK (řádek níž).
- 🟡 **Nastavení po oblastech a podržené OK na lístku** (Fuki 20. 12., návrh v #49). Hlavní stránka má pět oblastí místo dvanácti řádků: Plocha, Televize, Filmy z Plexu, Projektor, Aktualizace a telefon. Pod každou je napsáno, co v ní je. Nic se nezrušilo, jen přestěhovalo. Podržené OK na lístku na ploše otevře nastavení právě toho lístku, ale jen kde je co nastavit: lístek pro HDMI (vstup je první řádek), Televize, Plex. Zpět odtud vede rovnou na plochu. Jinde je podržení obyčejné OK. Přesouvání lístků podržením Fuki nechce. Na projektoru nevyzkoušeno, hlavně jestli ovladač podržené OK pozná.
- 🟡 **Novinky po každé verzi** (Fuki 20. 12.). Po aktualizaci se na ploše jednou ukáže karta „Co je nového“, jakékoli tlačítko ji zavře a nic dalšího nespustí. Celý seznam je v Nastavení → Aktualizace a telefon → Novinky. Záznamy jsou v `assets/novinky.json` a píšou se s každou změnou, kterou Fuki uvidí (pravidlo v `AGENTS.md`). Na projektoru nevyzkoušeno.
- 🟡 **Značky u hodin** (Fuki 20. 12.: „příprava na notifikaci, jen malinkatá ikonka“). Vlevo od hodin svítí šipka (vyšla nová verze), obálka (nový vzkaz) a vozík (přibylo v nákupu). Vzkaz a nákup zhasnou po otevření lístku Doma, verze po instalaci. Panelu se plocha ptá po otevření a pak po 15 minutách, číslo verze zapisuje hodinová kontrola. Další druh značky se přidá v `Znamky.kt`. U nákupu delšího než 12 položek rozhoduje jen růst počtu (panel posílá jen začátek seznamu). Na projektoru neviděno.
- 🟡 **Naše aplikace o sobě vědí** (Fuki 21. 12.: „naše apky by mohly o sobě vědět“). Kino zná naše další aplikace v projektoru (`Nase.kt`, zatím TitulkyCZ_Fuki). Při hodinové kontrole a při kontrole z nastavení zjistí jejich poslední vydání: ne přes API GitHubu, ale ze stránky `releases/latest`, která jen pošle dál na adresu se značkou verze. Novější verze rozsvítí u hodin bublinu se šipkou a přidá řádek do Nastavení (hlavní stránka a Aktualizace a telefon), kterým ji Kino stáhne (otisk z GitHubu, kontrola názvu balíčku) a předá instalátoru Androidu, stejně jako vlastní aktualizaci. Důvod: TitulkyCZ do fuki55 si na Androidu 6 novou verzi nestáhnou (chybějící kořenové certifikáty), Kino ano. Stažený soubor se po instalaci uklidí. Opačný směr (TitulkyCZ ví o Kinu) není. Na projektoru neviděno.
- 🟡 **Druhé Domů a panel přes hru** (Fuki 21. 12.: „z Xboxu na Kino a zpět zas ověřuje HDMI… neumíme přepínač obrazovek?“). Hledání signálu při návratu na HDMI dělá systém projektoru a obejít nejde. Proto: (1) Domů na otevřené ploše Kino pustí znovu to, z čeho se naposledy odešlo (vstup HDMI, televize, aplikace; `Spousteni.posledni`, jen v paměti). Rozhoduje plocha (`Plocha.poDomu`), ne služba: v klidu a ve tmě první Domů jen probudí, úvod a novinky jen zavře, a pouští se stejnou cestou jako OK na lístku (Televize nejdřív zastaví video na pozadí). (2) Podržené Domů (0,6 s) ukáže přes obraz `Panel`: hodiny, nové verze, vzkazy, nákup, myčka. Kreslí ho služba usnadnění jako titulky, ze vstupu se neodchází. Zavírá ho Zpět (služba ho spolkne), podržené Domů, nebo sám po 30 s. Pak dostal i lístky s obrázky z plochy, po třech nebo po čtyřech (Fuki po zkoušce: „čekal jsem, že tam budou i lístky“), a přijíždí zprava. Hraný čas na panel ne, ten Fukimu říká Xbox. Lístky: šipky a OK bere služba, dokud panel svítí, a OK pustí lístek přímo; lístek, který pod panelem běží, se nenabízí (Fuki: „snad vím, kde jsem“). **Fuki 21. 12. viděl na projektoru:** panel přes Xbox svítí, Domů tam a zpět funguje (signál se po návratu hledá dál). Kvůli podržení platí krátké Domů až po puštění tlačítka; s vypnutým panelem hned, jako dřív. Obojí se vypíná v Nastavení → Projektor (výchozí zapnuto). **Neověřeno:** jestli projektor službě pošle i puštění tlačítka Domů (bez něj by krátké Domů nezabralo, pak panel vypnout), a panel přes HDMI.
- 🟡 **Paměť aplikace** (Fuki 20. 12.: „zjistit, kolik žere paměti“). Řádek v Nastavení → Aktualizace a telefon ukáže, kolik si Kino právě bere. V emulátoru: holá plocha 19 až 25 MB; s videem viz PR #52. Číslo z projektoru chybí.
- 🟡 **Český překlad her z telefonu, zkouška** (Fuki 20. 12.: „dostat PlayCaption do projektoru“). Aplikace sama chce Android 8, projektor má 6. Kino se proto telefonu ohlásí jako televize (režim „telefon čte, televize ukazuje“) a text kreslí služba usnadnění přes obraz. Nastavení → Projektor, výchozí vypnuto, řádek Zkusit titulek. **Neověřeno to hlavní:** jestli se okno služby na projektoru kreslí přes HDMI, a nic se skutečným telefonem. Chybí volby odpovědí, nápovědy, tipy, barvy jmen a čtení nahlas. Po kontrole GPT (0.170): opožděná kopie starého titulku se nevrátí, po odmlce jde začít nová řada, Kino se telefonu hlásí, jen když opravdu přijímá (obsazený port zkouší znovu), a cizí provoz neoddálí schování.
- 🟡 **Nouzový návrat k Projectivy** v nastavení.
- 🟡 **Stihnu do…:** zvolíš čas a uvidíš filmy, které do té doby stihneš. Co se mezitím nestihne, zešedne.
- 🟡 **Značky CZ zvuk a HDR** na plakátech. 3D ne, má v Plexu vlastní sekci.
- 🟡 **Další díl filmové série** mezi rozkoukanými.
- 🟡 **Řádek s počasím** čitelný i přes světlé video.
- ✅ **Obrazovka Doma:** vzkazy, nákupní seznam a myčka z domácího panelu, jen ke čtení. Lístek Doma se na plochu přidá sám, až panel poprvé odpoví. Dlouhým sloupcem se listuje šipkami. Funkce `domaProjektor` v domácím panelu je nasazená (IoTuyApp#4). Fuki viděl na projektoru vzkazy (18. 12.) i nákup a myčku (20. 12.).

## Později

- ⬜ **Kino jako skutečná hlavní plocha Androidu** místo Projectivy. Zatím ne: plocha se po zapnutí umí otevřít sama (viz výš) a Projectivy zůstává jako cesta zpátky.

## Nápady bez rozhodnutí

- 💭 Z issue #20, zatím nevybrané: Večer naslepo, Na později, video přiřazené k filmu, filmový rok v číslech, intro před filmem.
- 💭 Dětský režim. Fuki ho zatím nechtěl.
- 💭 Scény na další roční období. Část roku se umí zapnout v `nastaveni.json` (`obdobi`).

## Na co narážíme

- **TV stojí na neoficiální cestě.** ČT nemá veřejný návod, jak si o živé vysílání říct. Postup je převzatý z doplňku iVysílání pro Kodi a ze Streamlinku a může kdykoli přestat platit. Chráněné přenosy (DRM) se neobcházejí. Záloha je anténa a set-top box do HDMI.
- Android 6, bez rootu a bez služeb Googlu. H.264 ve 4K jen do 30 snímků za vteřinu, VP9 a AV1 projektor hardwarově neumí.
- Repozitář je veřejný: žádné klíče, osobní údaje ani cizí filmová videa.
- Scény z filmů se nekopírují, děláme vlastní v podobné náladě.
