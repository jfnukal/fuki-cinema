# Fuki Cinema

Videa na pozadí projektoru (Projectivy + plugin Overflight). Ikony, tlačítka a písmo řeší téma `.pltheme`, sem nepatří.

## Jak přidat, vyměnit nebo odebrat video

1. GitHub → **Releases** → vydání **videa** → tužka (Edit).
2. Přetáhni `.mp4`, starý soubor případně smaž. Jméno bez háčků a mezer, třeba `Storm.mp4`.
3. **Update release**. Seznam `cinema.json` se přepíše sám, výsledek je v záložce **Actions**.
   Když se tam do minuty nic nespustí: Actions → Katalog → **Run workflow**.

Při výměně nejdřív nahraj nový klip pod jiným jménem a teprve potom smaž starý.
Pokud používáš `jen`, přepni ho před smazáním na nový název.
Prázdné vydání mezi smazáním a nahráním může dočasně vyprázdnit katalog.
Nedokončený nový soubor se přeskočí. Při výměně používaného souboru pod stejným
jménem se zachová starý seznam, dokud nahrávání nedokončíš nebo soubor neodebereš.
Chybějící vydání před prvním klipem nevadí. Pokud už katalog obsahuje videa, ohlásí se chyba.

Samostatná **Záloha katalogu** kontroluje seznam každých šest hodin bez stahování videí z vydání.
Po 60 dnech bez aktivity ve veřejném repozitáři GitHub plán vypne.
Znovu ho zapneš v **Actions → Záloha katalogu → Enable workflow**.
Ruční spuštění a události vydání zůstávají v samostatném workflow **Katalog**.

Pro vyprázdnění seznamu odeber všechny klipy a ponech vydání `videa`.

Jen jedna tapeta: v `nastaveni.json` napiš `"jen": "Storm"`. Zpět na všechny: `"jen": null`.
Menší verze pro vypnuté 4K (nepovinná): `Storm-1080p.mp4`.

## Projektor (jen jednou)

Overflight → adresa zdroje:
`https://raw.githubusercontent.com/jfnukal/fuki-cinema/main/cinema.json`
Zapnout **4K**. Projectivy si seznam bere znovu zhruba po hodině.

## Vývoj

`node --test` (Node 22, pro zkoušku s klipy i ffmpeg). Žádné závislosti. Pravidla spolupráce: `AGENTS.md`.
