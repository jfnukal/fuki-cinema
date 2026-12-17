#!/bin/bash
# Otisk všeho, z čeho scéna vzniká. Podle něj GitHub pozná, jestli je ve vydání aktuální video.
# Použití: bash sceny/otisk.sh kinosal
set -e
cd "$(dirname "$0")"
v="$1.c spol.h vykresli.sh"
if grep -q '"vrstvy.h"' "$1.c"; then v="$v vrstvy.h"; fi
cat $v | sha256sum | cut -c1-16
