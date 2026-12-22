#!/bin/sh
# Installs Harf for this user, under ~/.local:
#   curl -fsSL https://github.com/AfshinJalili/harf/releases/latest/download/install.sh | sh
# To take it away again:
#   curl -fsSL https://github.com/AfshinJalili/harf/releases/latest/download/install.sh | sh -s uninstall
set -eu
prefix=${HARF_PREFIX:-${HOME:?}/.local}
from=${HARF_FROM:-https://github.com/AfshinJalili/harf/releases/latest/download}
say() { printf '%s\n' "$*"; }
stop() { say "$*" >&2; exit 1; }

case $prefix in
  /?*) ;;
  *) stop "HARF_PREFIX must be a full path, like /home/you/.local" ;;
esac

# Everything Harf installs, and so everything that uninstalling removes.
files='bin/harf
share/applications/harf.desktop
share/metainfo/io.github.afshinjalili.harf.metainfo.xml
share/bash-completion/completions/harf
share/fish/vendor_completions.d/harf.fish
share/zsh/site-functions/_harf
share/man/man1/harf.1.gz
share/licenses/harf/LICENSE
share/licenses/harf/THIRD_PARTY.md
share/icons/hicolor/scalable/apps/harf.svg'
for px in 16 22 24 32 48 64 128 256 512; do
  files="$files
share/icons/hicolor/${px}x$px/apps/harf.png"
done

if [ "${1:-}" = uninstall ]; then
  "$prefix/bin/harf" quit >/dev/null 2>&1 || true
  for f in $files; do
    rm -f -- "${prefix:?}/${f:?}"
  done
  rmdir "${prefix:?}/share/licenses/harf" 2>/dev/null || true
  rm -f -- "${XDG_CONFIG_HOME:-${HOME:?}/.config}/autostart/harf.desktop"
  say "Harf is gone. Your settings, history and speech models are still in"
  say "  ~/.config/harf  ~/.local/state/harf  ~/.local/share/harf"
  exit 0
fi

[ "$(uname -s)" = Linux ] || stop "Harf runs on Linux only."
arch=$(uname -m)
tmp=$(mktemp -d)
trap 'rm -rf -- "${tmp:?}"' EXIT
get() { curl -fsSL "$from/$1" -o "$tmp/$1" || stop "Couldn't download $from/$1"; }

get SHA256SUMS
tarball=$(sed -n "s/.*  \(harf-.*-linux-$arch\.tar\.gz\)\$/\1/p" "$tmp/SHA256SUMS" | head -1)
[ -n "$tarball" ] || stop "There's no ready-made Harf for $arch yet. It builds from source: https://github.com/AfshinJalili/harf"
say "Downloading $tarball"
get "$tarball"
(cd "$tmp" && grep -F "  $tarball" SHA256SUMS | sha256sum -c - >/dev/null) || stop "The download is damaged. Nothing was installed."
tar -xzf "$tmp/$tarball" -C "$tmp"
for f in $files; do
  mkdir -p "$(dirname "$prefix/$f")"
  # --remove-destination: a running Harf keeps its old program until it's started again.
  cp --remove-destination "$tmp/${tarball%.tar.gz}/$f" "$prefix/$f"
done
# In a launcher entry the program's path is quoted, and sed has characters of its own.
path=$(printf '%s' "$prefix/bin/harf" | sed 's/[\\&|]/\\&/g')
sed -i "s|^Exec=harf|Exec=\"$path\"|" "$prefix/share/applications/harf.desktop"
if command -v update-desktop-database >/dev/null 2>&1; then update-desktop-database -q "$prefix/share/applications" 2>/dev/null || true; fi
if command -v gtk-update-icon-cache >/dev/null 2>&1; then gtk-update-icon-cache -qtf "$prefix/share/icons/hicolor" 2>/dev/null || true; fi

missing=
libs=$( (/sbin/ldconfig -p || ldconfig -p) 2>/dev/null || true)
for lib in libpulse-simple.so.0 libxkbcommon.so.0 libwayland-client.so.0 libvulkan.so.1; do
  case $libs in *"$lib"*) ;; *) missing="$missing $lib" ;; esac
done
[ -z "$missing" ] || say "Harf also needs:$missing
  Arch:            sudo pacman -S --needed libpulse libxkbcommon wayland vulkan-icd-loader
  Debian, Ubuntu:  sudo apt install libpulse0 libxkbcommon0 libwayland-client0 libvulkan1 mesa-vulkan-drivers
  Fedora:          sudo dnf install pulseaudio-libs libxkbcommon libwayland-client vulkan-loader mesa-vulkan-drivers"
say "Installed $("$prefix/bin/harf" version 2>/dev/null || echo harf). Open Harf from your launcher, or run: harf"
case ":$PATH:" in *":$prefix/bin:"*) ;; *) say "Note: $prefix/bin isn't on your PATH." ;; esac
