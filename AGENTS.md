# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Nexmon is a C-based patching framework for Broadcom/Cypress Wi-Fi firmware. Patches written in C are compiled for ARM and spliced into an original vendor firmware binary at fixed addresses. Main features: monitor mode, radiotap headers, frame injection, custom ioctls. The README has the per-chip feature table and device-specific install steps.

## Documentation

Read the relevant file before starting work in that area:

- [docs/build.md](docs/build.md): dependencies, environment setup, building and installing a patch, logs, build statistics. Read before running any `make`.
- [docs/architecture.md](docs/architecture.md): how patches are placed into the firmware, hook macros, `wrapper.c`, chip differences, ioctls. Read before writing or changing patch code.
- [docs/adding-firmware.md](docs/adding-firmware.md): steps for supporting a new chip or firmware version.
- [docs/ghidra.md](docs/ghidra.md): where Ghidra is installed, using it through GhidraMCP, importing firmware images. Read before analyzing a firmware binary.

## Generated files

`obj/`, `log/`, `gen/` and the files extracted in `firmwares/` are gitignored. In patch projects, the built firmware binary, `BUILD_NUMBER` and generated `src/*_compressed.c`/`src/templateram*.c` mostly are **not** ignored: don't edit them, and don't commit them by accident.
