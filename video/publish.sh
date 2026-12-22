#!/usr/bin/env bash
# Takes the finished films from out/ to docs/video/: smaller, with posters, and the loop on top of the README.
set -euo pipefail
cd "$(dirname "$0")"
to=../docs/video
mkdir -p "$to"
poster() { ffmpeg -v error -y -ss "$2" -i "out/$1.mp4" -frames:v 1 -vf scale=1280:-2 -q:v 4 "$to/$1-poster.jpg"; }
for f in ${*:-demo switch setup promo promo-vertical}; do
  ffmpeg -v error -y -i "out/$f.mp4" -c:v libx264 -preset slow -crf 25 -pix_fmt yuv420p -c:a aac -b:a 128k -movflags +faststart "$to/$f.mp4"
  case $f in
    demo) poster demo 24.6
      ffmpeg -v error -y -i "out/demo.mp4" -t 25.2 -an -vf "fps=15,scale=960:-2:flags=lanczos" -c:v libwebp_anim -quality 62 -compression_level 6 -loop 0 "$to/demo.webp" ;;
    switch) poster switch 7.4 ;;
    setup) poster setup 12.8 ;;
    promo) poster promo 13.9 ;;
  esac
done
ls -la "$to"
