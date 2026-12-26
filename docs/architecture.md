# Architecture

## `firmwares/` and `patches/` mirror each other
`firmwares/<chip>/<version>/` holds the original binary, `definitions.mk` (all firmware-specific addresses and sizes, the architecture, and the chip/version macro names) and `structs.h`. `patches/<chip>/<version>/version.mk` just points `FW_PATH` at it. Project directories next to `version.mk` (`nexmon`, `rom_extraction`, ...) each contain an independent, largely copy-pasted Makefile, so a build system fix generally has to be repeated per project.

## How a patch gets into the binary
1. Source code places things with `__attribute__((at(ADDR, "", CHIP_VER_x, FW_VER_y)))`. The GCC plugin (`buildtools/gcc-nexmon-plugin/nexmon.c`) appends each match to `gen/nexmon.pre`. The second argument selects the kind: `""` overwrites RAM, `"flashpatch"` patches ROM through the chip's flash patch unit, `"dummy"` only declares an existing firmware function's address (nothing is written).
2. Entries whose chip/firmware version doesn't match the current build are silently dropped; `CHIP_VER_ALL`/`FW_VER_ALL` match everything.
3. `#pragma NEXMON targetregion "patch"` at the top of a source file puts all of its remaining code and data into that memory region.
4. awk scripts in `buildtools/scripts/` turn `nexmon.pre` into linker scripts and makefiles (`gen/*.ld`, `gen/*.mk`). `patch.elf` is linked, then its sections are written into a copy of the original firmware.

Hooks use the `patcher.h` macros: `BPatch`/`BLPatch` (replace a branch), `HookPatch4`, `GenericPatch1/2/4` (replace a value or pointer). Function pointers stored with `GenericPatch4` need the Thumb bit: `func + 1`.

## Where the space for patch code comes from
The original ucode is extracted, zlib-compressed and embedded in the firmware again; a hook at `WLC_UCODE_WRITE_BL_HOOK_ADDR` decompresses it at load time (`patches/common/ucode_compression_code.c`). The freed space holds the patch code. `PATCHSTART`/`PATCHSIZE` in `definitions.mk` define the patch region, and `patch.c` changes the firmware's reclaim end pointer so that region isn't handed to the heap. Newer chips have several ucode and template RAM images (`ucode0..2`, `templateram0..3`).

## Calling existing firmware functions
`patches/common/wrapper.c` is the shared table of known firmware function addresses, with one `AT(chip, fw, addr)` line per supported version above each prototype. It is compiled as dummy functions and also `#include`d by `wrapper.h` to generate the prototypes. To call a firmware function on a new version, add an `AT` line there. An `AT` line is needed for each target: without one, the call resolves to the empty dummy instead of the firmware function.

## Chip differences to watch for
- Flash patch size and alignment vary: 8 bytes on bcm43436b0/bcm43596a0/bcm4375b1; 16 bytes on bcm4389c1/bcm4398d0/bcm4390b1. The patch Makefile must use the matching `flashpatches.*.mk.awk`, and the firmware Makefile the matching `fpext` flag (e.g. `-y` on bcm4390b1).
- Newer chips need the MMU/execute-never protection disabled in `patch.c` or patch code faults.
- `buildtools/b43*` are variants of the ucode (dis)assembler; the project Makefile picks one. A `src/ucode.asm`, where the project supports it, replaces the stock ucode.

## Host-side counterparts
Custom ioctl numbers live in `patches/include/nexioctls.h` and are handled in a project's `src/ioctl.c`, which falls through to the original `wlc_doioctl`. `nexutil` sends them from user space via `libnexio`. `patches/driver/` holds patched brcmfmac drivers for RPi, one per kernel version, selected by `uname -r`.
