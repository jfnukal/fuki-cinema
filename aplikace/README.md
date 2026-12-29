# Aplikace Fuki Kino

Doplněk pro Projectivy Launcher a vlastní plocha Kino. Každou hodinu se podívá do tohoto repozitáře, stáhne nová videa
do projektoru a řekne Projectivy, že se tapeta změnila. Android 6 a novější.

## Co kde je
| Soubor | K čemu |
|---|---|
| `Tapety.kt` | služba, kterou volá Projectivy; vrací jen už stažená videa |
| `Synchronizace.kt` | srovná projektor s vydáním `videa` a s `nastaveni.json` |
| `Vyber.kt` | která videa mají hrát (stejná pravidla jako `katalog.mjs`) |
| `Sit.kt` | stahování, navázání po přerušení, kontrola otisku, vlastní kořenové certifikáty |
| `VyberListku.kt`, `res/xml/`, `res/drawable-nodpi/` | lístky jako sada ikon; nový lístek = obrázek, `appfilter.xml`, `drawable.xml` a `LISTKY` |
| `Aktualizace.kt` | nová verze aplikace z vydání `aplikace`, instalaci potvrzuje člověk |
| `Obsah.kt` | **všechno, co jde nastavit:** 8 sekcí a jejich stránky. Nová volba patří sem a ukáže se ve velkém nastavení i v bočním menu |
| `Prochazeni.kt` | chůze po stránkách nastavení: cesta, Zpět, přesouvání, otázka před odchodem od obrazu |
| `Obrazovka.kt` | velké nastavení (vlevo sekce, vpravo obsah), na ploše nezávislé |
| `BocniMenu.kt` | totéž nastavení jako panel zprava: v Televizi jako vrstva, jinde ho kreslí služba `Domu` |
| `SeznamRadku.kt` | kreslení řádků a dlaždic, výběr ovladačem, fronta snímků videí |
| `Platno.kt` | základ všech obrazovek; bez něj nevyužité ☰ otevře prázdnou nabídku Androidu a ta bere klávesy |
| `Plakat.kt`, `Stihnu.kt` | karty v řadách filmů a výběr času „Stihnu do…“ |
| `Plocha.kt` | plocha Kino: lístky, hodiny, počasí, dnešní události, filmy z Plexu; `Pojistka` po opakovaném pádu otevře nastavení |
| `Vzhled.kt` | barvy, písmo, míry a kreslení lístku podle návrhu 4b |
| `VideoPozadi.kt` | přehrávání za plochou, střídání, video k lístku |
| `Spousteni.kt` | otevření aplikace, filmu v Plexu a vstupu HDMI |
| `HlavniPlocha.kt`, `MenuProjektoru.kt` | Kino jako hlavní plocha Androidu, nastavení samotného projektoru |
| `Mereni.kt`, `Merak.kt` | záznam teplot každou minutu, graf jednotlivých zapnutí, tabulka CSV do telefonu |
| `Zaznam.kt` | deník startu a pádů (jen druhy chyb, bez textů), čekání na internet |
| `Plex.kt` | přihlášení kódem na plex.tv/link, nalezení serveru, rozkoukané a nové |
| `Kalendar.kt` | události z odkazu iCal včetně opakování |
| `Vanoce.kt` | odpočet, vánoční filmy a část roku, kdy se video smí ukázat |
| `Uvod.kt` | podpis Fuki, jednou po zapnutí projektoru |
| `Pocasi.kt` | Open-Meteo.com, bez přihlášení |
| `Telefon.kt`, `assets/telefon.html`, `assets/sifra.js`, `Pripojeni.kt` | nastavení z telefonu přes QR kód |
| `Volby.kt` | co je nastavené; zůstává jen v projektoru |
| `assets/pismo/` | Antonio, licence OFL |
| `res/drawable/ic_*.xml`, `kresba_*.xml` | ikony ze sady Lucide (licence ISC v `IKONY-LICENCE.txt`) a vlastní kresby k sekcím |
| `tv/projectivy/...` | rozhraní převzaté beze změny z [oficiálního vzoru](https://github.com/spocky/projectivy-plugin-wallpaper-provider) (Apache 2.0) |

## Pravidla, která nerozbít
- Při jakékoli chybě hraje dál to, co hrálo. Nový seznam platí, až když jsou všechna videa celá a sedí otisk. Video bez otisku se nepoužije.
- Chybějící nebo neplatné `nastaveni.json` je chyba, ne prázdné nastavení. Jinak by se zapnula vypnutá videa.
- Opuštěná stahování se mažou před kontrolou místa.
- Soubor, který Projectivy dostala, se smaže, až když si převezme jiný seznam a zeptá se znovu. Rozhodují dotazy, ne hodiny projektoru.
- Nečitelný `stav.json` nebo `vydano.json` je chyba, ne prázdný seznam. Nic se nemaže, dokud se evidence neobnoví.
- Jiný obsah = jiné jméno souboru, jinak Projectivy přehrává starou verzi z paměti.
- Služba pro Projectivy nikdy nečeká na internet.
- Projectivy zužitkuje upozornění, jen když je na obrazovce. Proto se opakuje každou minutu, dokud si nový seznam nevezme.
- GitHub dovolí bez přihlášení 60 dotazů na API za hodinu pro celou domácnost. Jedna kontrola = jeden dotaz, po chybě další pokus až za 15 minut.
- Soubory jsou ve vnitřní složce aplikace a pro ostatní jen ke čtení. Do sdíleného úložiště projektor aplikaci nepustí (`EACCES`), i když emulátor ano.
- Kontrola certifikátů se nevypíná. Android 6 nezná novější kořeny, proto jsou v `res/raw/koreny.pem`.

- Klíč k Plexu jde jen šifrovaně a jen v hlavičce, nikdy v adrese, v záznamech ani na stránku pro telefon. Odkaz na kalendář je tajný stejně.
- Stránka pro telefon běží, jen když je QR kód opravdu vidět; tlačítko Domů ji vypne hned. Obsah je zašifrovaný (AES-GCM) klíčem za `#`, který po síti nejde, každý dotaz platí jednou. Nechrání před útočníkem, který v domácí síti podvrhne samotnou stránku: na to by byl potřeba certifikát, a ten domácí adresa mít nemůže.
- Výpadek se neukazuje jako prázdno: kalendář řekne, že neodpovídá, nebo ukáže poslední stažený s časem.
- Plocha musí fungovat bez internetu, bez Plexu i bez jediného videa.
- Nastavení (`Obrazovka`) nezávisí na ploše. Je to záchranná cesta k aktualizaci.
- I video předané podle karty musí být v evidenci (`predejKarte`). Chrání se poslední dvě, seznam je neuvolní.
- Na ploše Kino se střídají všechna videa. `karty` jen určují, které se pustí hned po vybrání lístku, střídání pak jde dál. V Projectivy se videa z `karty` při běžném střídání vynechávají. Neznámý název videa se ignoruje, špatný tvar `karty` je chyba.
- První stisk ovladače v klidu jen probudí plochu, nic nespustí.

## Sestavení
Dělá ho GitHub (Actions → Aplikace): zkoušky na počítači, zkoušky na Androidu 6 v emulátoru, pak APK.
Podpisový klíč je jen v tajemstvích repozitáře `FUKI_KINO_KLIC` (soubor PKCS12 v base64) a `FUKI_KINO_HESLO`.
Dostane je jen kód sloučený do `main`, z návrhu vznikne vždy zkušební APK, které nejde aktualizovat. Po sloučení do `main` se podepsaná verze přidá do vydání `aplikace`.

## Tlačítko Domů, řady z Plexu, teploměr
- `Domu.kt` je služba usnadnění, zapíná ji jen člověk v nastavení projektoru. Nečte obsah obrazovky a kromě Domů pouští všechny klávesy dál. Android 6 dá klávesu jen jedné takové službě a Projectivy má taky svou, proto je tam i návrat podle toho, že se Projectivy ukázala. **Se skutečnou Projectivy to zatím vyzkoušené není.**
- Řady filmů (`Volby.rady`) se vybírají v telefonu: rozkoukané, novinky ze všeho, novinky z jedné knihovny. Řada, která se nenačte, zůstane jaká byla.
- Teploměr (`Cidlo`) čte `{"teplota": 3.4, "kdy": ms}`. Klíč se píše do odkazu za `#` a odchází v hlavičce `Authorization`. Údaj starší než 6 hodin se nepoužije.

## Kalendář, Vánoce, konec filmu
- Kalendář (`Dnes`) bere iCal, nebo domácí panel: `{"dny":[{"datum":"2026-12-17","svatek":["Daniel"],"udalosti":[{"cas":"17:00","nazev":"Trénink"}]}]}`. Klíč se píše za `#` a odchází jen v hlavičce. Den, který v odpovědi chybí, není prázdný den.
- Vánoce (1. 12. až 6. 1.) jdou vypnout v telefonu. Filmy hledá `Plex.obnovVanocni` podle názvů nejvýš jednou za půl dne a až po ostatních řadách, výsledek zůstává v projektoru.
- „Skončí v“ se počítá z toho, co z filmu zbývá, a s časem na hodinách.
- Kalendář se před uložením ověří celý a vymění naráz. Vadná odpověď nikdy nepřepíše poslední dobrou.
- Řady filmů se nemění, dokud je vybraný plakát. Nové se ukážou po návratu k lístkům. Plakáty patří serveru, ze kterého přišly.

## Nastavení ovladačem a nové věci z Plexu
- Telefon a ovladač mění stejné `Volby`. Naráz to nejde: stránka v telefonu žije, jen dokud je na plátně QR kód. Ovladač ukládá každou změnu hned a jen ji.
- Přesun položky se uloží až po OK. Nebezpečné volby mají potvrzení a předvybrané „Nechat být“.
- Hodnotu mění jen OK: řádek otevře nabídku možností, další OK ji uloží. Vypínač přepne rovnou. Šipkou se nezmění nic.
- **Boční menu nesmí být další obrazovka.** `TvObrazovka.onPause()` zavírá přehrávač, takže by televize přestala hrát. Řádek, který jinam odejít musí (QR kód, graf, nastavení projektoru), se přes obraz napřed zeptá (`Radek.odchod`).
- Pod průhledným místem pro video kreslí Android 6 jen tam, kde při rozložení něco leželo. Vrstva, která na místo teprve přijede, proto potřebuje okolí, které kreslí hned (`BocniMenu.okno`). Zkouška to hlídá na skutečném snímku plátna, ne na tom, co si myslí aplikace.
- Které tlačítko menu otevírá, je v `Volby.menuKod`. Co ovladač opravdu posílá, ukáže Nastavení → Start a ovladač → Zkouška tlačítek.
- **Nouzový návrat** vypne přebírání Domů a otevře Projectivy. Musí fungovat i bez plochy.
- **Stihnu do…** (`Plex.stihnu`): neviděné a rozkoukané filmy, které skončí do zvoleného času. Čas platí, než uplyne. Řada se ukáže sama, dokud si Fuki řady neuloží.
- **CZ a HDR** (`Plex.zjistiZnacky`) jsou jen v podrobnostech filmu, proto se doplní po plakátech, po dvaceti najednou. Seriály značky nemají.
- **Další díl série** (`Plex.obnovDalsi`): první neviděný film za nedávno dokoukaným v kolekci do 20 filmů, seřazené podle data vydání. Ukazuje se mezi rozkoukanými.
