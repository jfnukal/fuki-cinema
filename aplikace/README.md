# Aplikace Fuki Kino

Malý doplněk pro Projectivy Launcher. Každou hodinu se podívá do tohoto repozitáře, stáhne nová videa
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

## Sestavení
Dělá ho GitHub (Actions → Aplikace): zkoušky na počítači, zkoušky na Androidu 6 v emulátoru, pak APK.
Podpisový klíč je jen v tajemstvích repozitáře `FUKI_KINO_KLIC` (soubor PKCS12 v base64) a `FUKI_KINO_HESLO`.
Dostane je jen kód sloučený do `main`, z návrhu vznikne vždy zkušební APK, které nejde aktualizovat. Po sloučení do `main` se podepsaná verze přidá do vydání `aplikace`.
