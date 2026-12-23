# Builds the packages against an old enough glibc for Debian 12, Ubuntu 22.04, Fedora 36
# and everything newer.
FROM debian:12-slim
RUN apt-get update && apt-get install -y --no-install-recommends \
      ca-certificates curl git build-essential cmake clang pkg-config libpulse-dev file rpm dpkg-dev \
      desktop-file-utils appstream libvulkan-dev glslc && rm -rf /var/lib/apt/lists/*
ENV RUSTUP_HOME=/opt/rust CARGO_HOME=/opt/cargo PATH=/opt/cargo/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
ARG RUST=1.100.1
RUN curl -fsSL https://sh.rustup.rs | sh -s -- -y --profile minimal -c clippy -c rustfmt --default-toolchain $RUST && chmod -R a+rwX /opt/rust /opt/cargo
ARG APPIMAGETOOL=1.9.0
RUN curl -fsSL -o /opt/appimagetool "https://github.com/AppImage/appimagetool/releases/download/$APPIMAGETOOL/appimagetool-$(uname -m).AppImage" \
 && chmod +x /opt/appimagetool
# Debian 12's are older than what ggml is written for.
ARG KHRONOS=vulkan-sdk-1.4.341.0
RUN for r in Vulkan-Headers SPIRV-Headers; do git clone -q --depth 1 -b $KHRONOS https://github.com/KhronosGroup/$r /tmp/$r \
 && cmake -S /tmp/$r -B /tmp/$r/build -DCMAKE_INSTALL_PREFIX=/usr >/dev/null && cmake --install /tmp/$r/build >/dev/null && rm -rf /tmp/$r; done
WORKDIR /src
