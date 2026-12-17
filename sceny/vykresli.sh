#!/bin/bash
# Vykreslí scény ve 4K do složky hotovo/. Po přerušení naváže. Video patří do vydání, ne do gitu.
# Použití: bash sceny/vykresli.sh [kinosal more dest tunel zima krb]
set -e
cd "$(dirname "$0")"
mkdir -p hotovo casti
for s in ${@:-kinosal more dest tunel zima krb}; do
  [ -f "hotovo/$s.mp4" ] && continue
  gcc -Ofast -march=native -w -o "casti/$s" "$s.c" -lm -lpthread
  : > "casti/$s.txt"
  for k in 0 1 2 3 4 5 6 7 8 9; do
    o="casti/$s-$k.mp4"
    echo "file '$s-$k.mp4'" >> "casti/$s.txt"
    [ -f "$o" ] && continue
    # tune grain: bez zrna vznikají v tmavých přechodech na plátně viditelné pruhy.
    "casti/$s" 3840 2160 480 $((k*48)) 1 $((k*48+48)) | ffmpeg -v error -y -f rawvideo -pix_fmt rgb24 -s 3840x2160 -r 24 -i - \
      -vf "scale=out_color_matrix=bt709:out_range=tv,format=yuv420p" -c:v libx265 -preset fast -tune grain -crf 19.5 -profile:v main -tag:v hvc1 \
      -color_primaries bt709 -color_trc bt709 -colorspace bt709 \
      -x265-params "log-level=error:vbv-maxrate=26000:vbv-bufsize=26000:keyint=48:open-gop=0:aq-mode=3" casti/rozdelane.mp4
    mv casti/rozdelane.mp4 "$o"
  done
  ffmpeg -v error -y -f concat -i "casti/$s.txt" -c copy -tag:v hvc1 -movflags +faststart "casti/$s-cele.mp4"
  mv "casti/$s-cele.mp4" "hotovo/$s.mp4"
done
