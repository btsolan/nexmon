# Build

Dependencies: `git gawk qpdf adb flex bison` (`qpdf` supplies `zlib-flate`), plus i386 libs on x86_64 because the bundled GCC 5.4 toolchain is 32-bit (see README; ARM/RPi hosts need extra steps there too).

```bash
touch DISABLE_STATISTICS         # optional: opt out of the build statistics (see below)
source setup_env.sh              # bash only; required in every new shell (sets NEXMON_ROOT, CC prefix, CCPLUGIN, Q, ...)
make                             # from root: builds buildtools, then extracts ucode/flashpatches for ALL firmwares

# Build one patch
cd patches/<chip>/<fw version>/nexmon && make
make clean-firmware              # remove build output (clean also removes BUILD_NUMBER)
make backup-firmware             # back up the original firmware
make install-firmware            # deploys to hardware: adb/Magisk for phones, local /lib/firmware on RPi
```

- To prepare only one firmware rather than all, after buildtools are built: `make -C firmwares/<chip>/<fw version>`. This must run before building the matching patch.
- For the RPi chips on an x86 host, the default target only warns that the brcmfmac driver can't be built; the firmware is still produced. The firmware alone can be built with `make <RAM_FILE>` (e.g. `make brcmfmac43455-sdio.bin`).
- There is no test suite or linter. Verification is a clean build (`-Wall -Werror`) plus running on hardware.
- Compiler, linker and patching output is redirected to `log/` in the patch directory. Look there when a build fails, or when it "succeeds" but the patch has no effect.
- **Every patch build sends statistics to nexmon.org** (UUID, uname, project path, git version, git remote URL) unless `DISABLE_STATISTICS` exists in the repo root. See STATISTICS.md.
- Android utilities (`utilities/`) need NDK r11c with `NDK_ROOT` exported. On an RPi, `cd utilities/nexutil && make && make install` builds natively.
- `make rom.bin` in a firmware version directory applies that version's flash patches to a clean `../rom.bin`. Dump the ROM with a `rom_extraction` project (`make dump-rom`) where one exists.
