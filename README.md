# Fuki Cinema

Videa na pozadí projektoru (Projectivy + plugin Overflight). Ikony, tlačítka a písmo řeší téma `.pltheme`, sem nepatří.

## Jak přidat, vyměnit nebo odebrat video

1. GitHub → **Releases** → vydání **videa** → tužka (Edit).
2. Přetáhni `.mp4`, starý soubor případně smaž. Jméno bez háčků a mezer, třeba `Storm.mp4`.
3. **Update release**. Seznam `cinema.json` se přepíše sám, výsledek je v záložce **Actions**.
   Když se tam do minuty nic nespustí: Actions → Katalog → **Run workflow**.

Každých šest hodin je naplánovaná záložní kontrola seznamu bez stahování videí z vydání.
Když vydání chybí nebo se některý klip ještě nahrává, zůstane starý katalog.
Pro vyprázdnění seznamu odeber všechny klipy a ponech vydání `videa`.

Jen jedna tapeta: v `nastaveni.json` napiš `"jen": "Storm"`. Zpět na všechny: `"jen": null`.
Menší verze pro vypnuté 4K (nepovinná): `Storm-1080p.mp4`.

## Projektor (jen jednou)

Overflight → adresa zdroje:
`https://raw.githubusercontent.com/jfnukal/fuki-cinema/main/cinema.json`
Zapnout **4K**. Projectivy si seznam bere znovu zhruba po hodině.

## Vývoj

`node --test` (Node 22, pro zkoušku s klipy i ffmpeg). Žádné závislosti. Pravidla spolupráce: `AGENTS.md`.
