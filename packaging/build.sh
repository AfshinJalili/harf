#!/usr/bin/env bash
# Makes dist/: a tarball, a .deb, an .rpm, an AppImage and their checksums.
#   packaging/build.sh            in Docker, as releases are made
#   packaging/build.sh --here     with this machine's own toolchain
set -euo pipefail
cd "$(dirname "$0")/.."
version=$(sed -n 's/^version = "\(.*\)"/\1/p' Cargo.toml | head -1)
if [[ ${1:-} != --inside && ${1:-} != --here ]]; then
  docker build -t harf-build packaging
  cache=${HARF_BUILD_CACHE:-$PWD/target/docker}
  mkdir -p dist "$cache"/{target,registry,git}
  exec docker run --rm -u "$(id -u):$(id -g)" -e HOME=/tmp -e CARGO_TARGET_DIR=/cache/target \
    -v "$PWD":/src -v "$cache":/cache -v "$cache/registry":/opt/cargo/registry -v "$cache/git":/opt/cargo/git \
    harf-build packaging/build.sh --inside
fi

cargo build --release --locked -p harf
bin=${CARGO_TARGET_DIR:-target}/release/harf
arch=$(uname -m)
out=$PWD/dist
work=$(mktemp -d)
trap 'rm -rf -- "${work:?}"' EXIT
mkdir -p "$out"
find "$out" -mindepth 1 -maxdepth 1 -type f -delete

# Everything under usr/, as it's installed.
packaging/stage.sh "$bin" "$work/root"
desktop-file-validate "$work/root/usr/share/applications/harf.desktop"
appstreamcli validate --no-net "$work/root/usr/share/metainfo/"*.xml

name=harf-$version-linux-$arch
cp -r "$work/root/usr" "$work/$name"
tar -C "$work" --owner=0 --group=0 --sort=name -czf "$out/$name.tar.gz" "$name"
cp install.sh "$out/"

# Debian and Ubuntu
case $arch in
  x86_64) deb=amd64 ;;
  aarch64) deb=arm64 ;;
  *) deb=$arch ;;
esac
cp -r "$work/root" "$work/deb"
mkdir -p "$work/deb/DEBIAN"
cat > "$work/deb/DEBIAN/control" <<C
Package: harf
Version: $version
Architecture: $deb
Maintainer: Afshin Jalili <AfshinJalili@users.noreply.github.com>
Installed-Size: $(du -sk "$work/root" | cut -f1)
Depends: libc6 (>= 2.35), libgcc-s1, libstdc++6 (>= 12), libpulse0, libwayland-client0, libxkbcommon0, libvulkan1
Recommends: mesa-vulkan-drivers
Section: sound
Priority: optional
Homepage: https://github.com/AfshinJalili/harf
Description: voice dictation in any app
 Hold a key, talk, and let go: Harf writes what you said where the cursor is.
 Speech is recognized on this computer, without the internet, or by Google
 Gemini with your own API key.
C
dpkg-deb --root-owner-group -Zxz --build "$work/deb" "$out/harf_${version}_$deb.deb" >/dev/null

# Fedora and openSUSE
mkdir -p "$work/rpm"
cat > "$work/harf.spec" <<C
Name: harf
Version: $version
Release: 1
Summary: Voice dictation in any app
License: GPL-3.0-or-later
URL: https://github.com/AfshinJalili/harf
AutoReqProv: no
# By library, not by package: Fedora and openSUSE name their packages differently.
Requires: libc.so.6(GLIBC_2.35)(64bit), libgcc_s.so.1()(64bit), libpulse.so.0()(64bit), libpulse-simple.so.0()(64bit)
Requires: libstdc++.so.6()(64bit), libwayland-client.so.0()(64bit), libxkbcommon.so.0()(64bit), libvulkan.so.1()(64bit)
Recommends: mesa-vulkan-drivers
%global __os_install_post %{nil}
%global debug_package %{nil}
%description
Hold a key, talk, and let go: Harf writes what you said where the cursor is. Speech is recognized
on this computer, without the internet, or by Google Gemini with your own API key.
%install
mkdir -p %{buildroot}
cp -a $work/root/. %{buildroot}/
%files
/usr/bin/harf
/usr/share/applications/harf.desktop
/usr/share/metainfo/*
/usr/share/icons/hicolor/*/apps/harf.*
/usr/share/bash-completion/completions/harf
/usr/share/fish/vendor_completions.d/harf.fish
/usr/share/zsh/site-functions/_harf
/usr/share/man/man1/harf.1.gz
%license /usr/share/licenses/harf
C
rpmbuild -bb --quiet --define "_topdir $work/rpm" --target "$arch" "$work/harf.spec"
cp "$work"/rpm/RPMS/"$arch"/*.rpm "$out/harf-$version-1.$arch.rpm"

# AppImage
app=$work/Harf.AppDir
cp -r "$work/root" "$app"
ln -s usr/bin/harf "$app/AppRun"
cp "$app/usr/share/applications/harf.desktop" "$app/usr/share/icons/hicolor/256x256/apps/harf.png" "$app/"
ln -s harf.png "$app/.DirIcon"
ARCH=$arch APPIMAGE_EXTRACT_AND_RUN=1 "${APPIMAGETOOL:-/opt/appimagetool}" --no-appstream "$app" "$out/Harf-$version-$arch.AppImage" >/dev/null

(cd "$out" && sha256sum -- * > SHA256SUMS)
ls -lh "$out"
