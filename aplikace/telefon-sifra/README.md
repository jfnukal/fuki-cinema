`app/src/main/assets/sifra.js` je sestavený z `vstup.js` a knihovny @noble/ciphers 2.5.0 (MIT):

```
npm i @noble/ciphers@2.5.0 esbuild
npx esbuild vstup.js --bundle --minify --format=iife --global-name=Sifra --target=es2020 --outfile=sifra.js
```
