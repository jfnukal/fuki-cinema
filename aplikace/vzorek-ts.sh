#!/bin/sh
# Krátký zkušební proud pro ZkouskaTvTest.nepretrzityProudTsPoHttp: zkušební obrazec a tón, 15 vteřin,
# H.264 a AAC v MPEG-TS. Vyrábí se před zkouškami a do gitu nepatří (videa v repu nejsou, ani zkušební).
set -e
kam="$(dirname "$0")/app/src/androidTest/assets"
mkdir -p "$kam"
ffmpeg -hide_banner -loglevel error -y \
  -f lavfi -i "testsrc=size=320x240:rate=25" -f lavfi -i "sine=frequency=440:sample_rate=48000" -t 15 \
  -c:v libx264 -profile:v baseline -level 3.0 -pix_fmt yuv420p -g 25 -bf 0 -b:v 45k -maxrate 60k -bufsize 60k \
  -c:a aac -ac 2 -b:a 32k -f mpegts "$kam/vzorek.ts"
ls -l "$kam/vzorek.ts"
