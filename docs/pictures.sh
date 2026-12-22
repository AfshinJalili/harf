#!/usr/bin/env bash
# Draws every picture of the app in docs/images from its made-up scenes: docs/pictures.sh [harf binary]
# Needs ImageMagick.
set -euo pipefail
cd "$(dirname "$0")/.."
bin=${1:-target/release/harf}
out=docs/images
work=$(mktemp -d)
trap 'rm -rf -- "${work:?}"' EXIT
mkdir -p "$out"
page() { HARF_HOME=$work "$bin" --scene "$1" --snap "$work/$1.png" --settle --scale 2 2>/dev/null; }
part() { HARF_HOME=$work "$bin" --window "$1" --snap "$work/${1/:/-}.png" --settle --scale 2 2>/dev/null; }
round() { # corners like the window's on a desktop
  magick "$work/$1.png" \( +clone -alpha extract -draw "fill black polygon 0,0 0,28 28,0 fill white circle 28,28 28,0" \
    \( +clone -flip \) -compose Multiply -composite \( +clone -flop \) -compose Multiply -composite \) -alpha off -compose CopyOpacity -composite "$work/$1-r.png"
}
for s in home history words speech text keys general home-light home-fa history-fa speech-fa setup-2; do
  page "$s"
  round "$s"
  magick "$work/$s-r.png" +dither -colors 250 -define png:compression-level=9 -strip "PNG8:$out/$s.png"
done
