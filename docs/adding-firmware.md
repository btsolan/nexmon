# Adding a firmware version

Existing commits do this in steps, with messages prefixed by the chip (`bcm4390b1: adding ...`):
1. Add `FW_VER_*` (and `CHIP_VER_*` if new) to `patches/include/firmware_version.h`, and create `firmwares/<chip>/<version>/` with the binary, `definitions.mk`, `structs.h` and `Makefile`.
2. Create `patches/<chip>/<version>/version.mk`.
3. Add the `nexmon` project, starting from the closest existing chip/version, and add the needed `AT` lines to `wrapper.c`.
4. Update the supported devices table in `README.md`.
