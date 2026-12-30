#!/bin/bash
# Builds the armhf libraries needed by the bundled 32-bit GCC 5.4 (cc1) on
# aarch64 hosts, into this directory. No root required.
#
# The page size depends on the running kernel (see `getconf PAGESIZE`): on
# Raspberry Pi OS the -rpi-v8 kernel uses 4K pages and -rpi-2712 (Pi 5/CM5) 16K.
# Debian's armhf libisl, libgmp and libmpc are linked with 4K alignment and fail
# to load on 16K ("ELF load command address/offset not page-aligned"). We link
# with 64K alignment, the arm64 maximum. It also satisfies 4K and 16K, so the
# result works on every kernel and must not be tied to the build host's page size.
# isl 0.12.2 is the release whose soname is libisl.so.10; the isl-0.10 in
# buildtools lacks API that cc1 imports.
#
# Requires: gcc-arm-linux-gnueabihf:armhf libc6:armhf curl m4 make xz-utils bzip2
set -euo pipefail

HERE=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
JOBS=$(nproc)

fetch() { # url sha256 dir
    local f=$WORK/${1##*/}
    curl -fsSL -o "$f" "$1"
    echo "$2  $f" | sha256sum -c --quiet -
    mkdir "$WORK/$3"
    tar -xf "$f" -C "$WORK/$3" --strip-components=1
}

build() { # name subdir [configure args]; subdir is where to run make
    local name=$1 sub=$2; shift 2
    echo "  BUILDING $name"
    (
        mkdir "$WORK/build-$name"
        cd "$WORK/build-$name"
        "$WORK/$name/configure" --build=aarch64-linux-gnu --host=arm-linux-gnueabihf \
            --prefix="$HERE" --enable-shared --disable-static "$@"
        make -C "$sub" -j"$JOBS" "${NOREGEN[@]}"
        make -C "$sub" "${NOREGEN[@]}" install
    ) > "$WORK/$name.log" 2>&1 || { tail -30 "$WORK/$name.log"; echo "$name failed" >&2; exit 1; }
}

# Do not let make regenerate the shipped autotools files
NOREGEN=(ACLOCAL=: AUTOMAKE=: AUTOCONF=: AUTOHEADER=: MAKEINFO=:)
unset CC CXX CPPFLAGS LD_LIBRARY_PATH ARCH SUBARCH Q
export CFLAGS="-O2 -std=gnu11"
export LDFLAGS="-Wl,-z,max-page-size=0x10000"

INFRA=https://gcc.gnu.org/pub/gcc/infrastructure
fetch https://ftp.gnu.org/gnu/gmp/gmp-6.3.0.tar.xz a3c2b80201b89e68616f4ad30bc66aee4927c3ce50e33929ca819d5c43538898 gmp
fetch $INFRA/isl-0.12.2.tar.bz2 f4b3dbee9712850006e44f0db2103441ab3d13b406f77996d1df19ee89d11fb4 isl
fetch $INFRA/mpc-1.0.3.tar.gz 617decc6ea09889fb08ede330917a00b16809b8db88c29c31bfbb49cbf88ecc3 mpc
cp -a "$HERE/../mpfr-3.1.4" "$WORK/mpfr"

build gmp .
build isl . --with-gmp-prefix="$HERE"
build mpfr src --with-gmp="$HERE"
build mpc src --with-gmp="$HERE" --with-mpfr="$HERE"

echo "  Installed to $HERE/lib"
