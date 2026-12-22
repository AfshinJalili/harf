#!/usr/bin/env bash
# Lays out an installed Harf: stage.sh <harf binary> <destination> [prefix]
# Every package is made from this one layout.
set -euo pipefail
bin=$1 dest=$2 prefix=${3:-/usr}
here=$(cd "$(dirname "$0")" && pwd) root=$dest$prefix
install -Dm755 "$bin" "$root/bin/harf"
install -Dm644 "$here/linux/harf.desktop" -t "$root/share/applications"
install -Dm644 "$here/linux/io.github.afshinjalili.harf.metainfo.xml" -t "$root/share/metainfo"
install -Dm644 "$here/../brand/icon.svg" "$root/share/icons/hicolor/scalable/apps/harf.svg"
for px in 16 22 24 32 48 64 128 256 512; do
  install -Dm644 "$here/../brand/png/$px.png" "$root/share/icons/hicolor/${px}x$px/apps/harf.png"
done
install -Dm644 "$here/linux/completions/harf.bash" "$root/share/bash-completion/completions/harf"
install -Dm644 "$here/linux/completions/harf.fish" -t "$root/share/fish/vendor_completions.d"
install -Dm644 "$here/linux/completions/_harf" -t "$root/share/zsh/site-functions"
install -Dm644 "$here/linux/harf.1" -t "$root/share/man/man1"
gzip -9nf "$root/share/man/man1/harf.1"
install -Dm644 "$here/../LICENSE" "$here/../THIRD_PARTY.md" -t "$root/share/licenses/harf"
