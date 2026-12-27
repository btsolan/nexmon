# Ghidra

Ghidra is used to find the firmware addresses needed for `definitions.mk` and `wrapper.c`. Claude works with it through GhidraMCP. These paths describe the local setup; `ghidra/` is not part of the repository, so don't commit it.

| What | Where |
|---|---|
| Ghidra 12.2 (needs Java 25) | `/opt/ghidra/ghidra_12.2_PUBLIC/`, start with `ghidraRun` |
| Ghidra project | `ghidra/projects/Broadcom.gpr`, one folder per chip |
| GhidraMCP 7.2.0 downloads and full README | `ghidra/GhidraMcp/` (note the case) |
| MCP bridge | `ghidra/GhidraMcp/venv/bin/bridge-mcp-ghidra` |
| Ghidra 12.2 API docs | `/opt/ghidra/ghidra_12.2_PUBLIC/docs/api/index.html |
| Ghidra project scripts | `ghidra/scripts`, All scripts are written in java |

## How GhidraMCP connects

Claude Code -> bridge (stdio, started by Claude Code) -> GhidraMCPPlugin inside the running Ghidra GUI -> open project.

Ghidra must be running with the `Broadcom` project open. Check the plugin with:

```bash
curl http://127.0.0.1:8089/check_connection    # {"status":"ok","server_kind":"gui","version":"7.2.0"}
```

- No answer: start Ghidra, then check **File > Configure > Utility > Configure > GhidraMCPPlugin** in the project window.
- Plugin answers but the tools are missing: reconnect `ghidra-mcp` from `/mcp`.
- The server is registered per user, not in `.claude/settings.json` (Claude Code ignores `mcpServers` there). To register it again, from the repo root:

```bash
claude mcp add ghidra-mcp -- "$PWD/ghidra/GhidraMcp/venv/bin/bridge-mcp-ghidra"
```

## Step 1: dump the ROM

Do this before any analysis. Much of the firmware's code lives in the chip's ROM, and without it calls into the ROM lead nowhere in Ghidra.

A clean ROM is the same for every firmware version that runs on a given chip revision (e.g. bcm43455c0), so it is dumped once per chip and kept at `firmwares/<chip>/rom.bin`. If that file already exists, go to step 2.

Dumping uses a `rom_extraction` patch, a patched firmware whose only purpose is to read out the ROM. Usually only one exists per chip, for one firmware version. That is enough, because the device can normally be made to load that version just for the dump, whichever firmware you plan to analyze.

1. Look for an existing patch: `ls -d patches/<chip>/*/rom_extraction`.
2. Check that it can run on the target device. For `brcmfmac` devices, `patches/driver/` needs a `brcmfmac_<x.y>.y-nexmon` driver matching the target's `uname -r`. Phone projects use `adb` and tools on the phone instead.
3. If both are there, build it (see [build.md](build.md)). Back up the device's original firmware, then follow the project's `README.md` and `Makefile`: `make install-firmware` if it has that target, then `make dump-rom`. `nexutil` must be on the device if `dump-rom` uses it. Restore the original firmware afterwards.
4. If there is no patch for the chip, or no driver for the target's kernel, that has to be added first. bcm4366c0 currently has no `rom_extraction` patch.
5. Save the dump as `firmwares/<chip>/rom.bin`, exactly `ROMSIZE` bytes long. Some `dump-rom` targets leave it in the patch directory and read slightly too much (bcm43455c0 reads 1 KiB extra), so trim it with `truncate -s $((ROMSIZE))`.

The dump must be clean, meaning without the running firmware's flash patches; the `rom_extraction` projects are designed to provide this. `make rom.bin` in a firmware version directory, where that target exists, creates a copy with that version's flash patches applied. That copy is specific to one firmware version, so never save it as `firmwares/<chip>/rom.bin`.

## Step 2: load the ROM and firmware into Ghidra

Each firmware version gets one Ghidra program with two memory blocks. The values come from its `firmwares/<chip>/<version>/definitions.mk`; for a new version without one, use another version of the same chip and verify them.

| Block | Contents | Start | Length |
|---|---|---|---|
| `rom` | clean ROM dump | `ROMSTART` | `ROMSIZE` |
| `ram` | firmware, padded with zeros | `RAMSTART` | `RAMSIZE` |

The firmware file is smaller than the RAM, but its code refers to RAM addresses past the end of the file (variables, heap, stack). The `ram` block therefore has to cover all of `RAMSIZE`, or those references point to nothing.

1. Make the input files. This example uses the bcm4366c0 10.10.122.20 values:

   ```bash
   mkdir -p ghidra/images
   cp firmwares/bcm4366c0/rom.bin ghidra/images/bcm4366c0_10_10_122_20.bin    # the file name becomes the program name
   cp firmwares/bcm4366c0/10_10_122_20/dlarray_4366c0.bin ghidra/images/ram.bin
   truncate -s $((0x240000)) ghidra/images/ram.bin                            # RAMSIZE; must not be smaller than the firmware
   ```

2. Import the ROM as the first block: `import_file` with the absolute path, `project_folder` set to the chip's folder, `language="ARM:LE:32:Cortex"` and `auto_analyze=false`. If `ROMSTART` isn't 0, call `set_image_base` with it now. Don't call it after step 3, because it moves every block.
3. Add the firmware as the second block. GhidraMCP can't add a file to an existing program, so ask the user to do this in the CodeBrowser: **File > Add To Program**, choose `ram.bin`, open **Options**, and set the block name to `ram` and the base address to `RAMSTART`.
4. In **Window > Memory Map**, check both blocks against the table and rename the first to `rom`. Make `rom` read-only (`set_memory_block` with `write=false`), so the decompiler treats its contents as constants.
5. Only now analyze: `reanalyze`, wait for `analysis_status` to report it is finished, then `save_program`.

`ARM:LE:32:Cortex` makes Thumb the default, which suits Thumb-only firmware. It also assumes a Cortex-M vector table, so ignore the vector names it creates at address 0 on `armv7-r` chips.

## Using the tools

Only the `listing`, `function` and `program` groups load at startup. `search_tools("<keyword>")` searches all tools and says which group to load with `load_tool_group`.

| Task | Tool | Group |
|---|---|---|
| Decompile, disassemble, callers and callees | `get_functions` (use `fields=` to limit output) | function |
| Find strings | `search_strings` | listing |
| Read bytes or pointers | `read_memory` | program |
| References to or from an address | `get_xrefs_to`, `get_xrefs_from` | xref |
| Search for bytes or instructions | `search_byte_patterns`, `search_instructions` | analysis |
| Match functions between two firmware versions | `find_similar_functions_fuzzy`, `bulk_fuzzy_match`, `diff_functions` | documentation |

- **Always pass `program=`** when more than one program is open. Without it, a call uses whichever program is current and can read or edit the wrong firmware.
- Many tools change the project (rename, retype, delete). Changes are kept only after `save_program`.
- `run_ghidra_script` and `run_script_inline` are disabled unless Ghidra is started with `GHIDRA_MCP_ALLOW_SCRIPTS=1`.
- `exit_ghidra` closes the user's Ghidra session. Don't call it unless asked.
- Confirm an address against the raw firmware bytes before putting it in `definitions.mk` or `wrapper.c`.
