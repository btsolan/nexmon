# AGENTS.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Nexmon is a C-based patching framework for Broadcom/Cypress Wi-Fi firmware. Patches written in C are compiled for ARM and spliced into an original vendor firmware binary at fixed addresses. Main features: monitor mode, radiotap headers, frame injection, custom ioctls. The README has the per-chip feature table and device-specific install steps.

## Goals

This project is being used to enable CSI information extraction from the bcm4366c0 chip used as a station device in a Mini-PCIe adapter. Extraction of CSI from broadcom wifi chips has been demonstrated in the nexmon_csi project: https://github.com/seemoo-lab/nexmon_csi. We plan to start with the bcm43455c0 chip which is used in the Raspberry PI 4B. But the nexmon_csi project is old and it does not provide kernel driver patches for the latest rpi 4b kernel.

This project will also be used for understanding support for Wifi Fine Time Management (FTM) in the bcm4398d0 chip used in the Pixel 8 phone.

## Documentation

Read the relevant file before starting work in that area:

- [docs/build.md](docs/build.md): dependencies, environment setup, building and installing a patch, logs, build statistics. Read before running any `make`.
- [docs/architecture.md](docs/architecture.md): how patches are placed into the firmware, hook macros, `wrapper.c`, chip differences, ioctls. Read before writing or changing patch code.
- [docs/adding-firmware.md](docs/adding-firmware.md): steps for supporting a new chip or firmware version.
- [docs/ghidra.md](docs/ghidra.md): where Ghidra is installed, using it through GhidraMCP, dumping the ROM first, loading ROM and firmware. Read before analyzing a firmware binary.

## Generated files

`obj/`, `log/`, `gen/` and the files extracted in `firmwares/` are gitignored. In patch projects, `patches/.gitignore` also covers the built firmware binary, `BUILD_NUMBER` and generated `src/*_compressed.c`/`src/templateram*.c`: don't edit them. If a new project generates files under other names, add them there.

# Configuration management
This project is stored in a git repo. No git commits or pushes are to be made. The user must manually perform all commit and pushes.