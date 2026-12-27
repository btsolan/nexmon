# Ghidra

Ghidra is used to find the firmware addresses needed for `definitions.mk` and `wrapper.c`. Claude works with it through GhidraMCP. These paths describe the local setup; `ghidra/` is not part of the repository, so don't commit it.

| What | Where |
|---|---|
| Ghidra 12.2 (needs Java 25) | `/opt/ghidra/ghidra_12.2_PUBLIC/`, start with `ghidraRun` |
| Ghidra project | `ghidra/projects/Broadcom.gpr`, one folder per chip |
| GhidraMCP 7.2.0 downloads and full README | `ghidra/GhidraMcp/` (note the case) |
| MCP bridge | `ghidra/GhidraMcp/venv/bin/bridge-mcp-ghidra` |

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

## Importing a firmware

The images are raw binaries, so Ghidra can't detect the language or base address.

1. `import_file` with an absolute `file_path`, `project_folder` set to the chip's folder, `language="ARM:LE:32:Cortex"` and `auto_analyze=false`.
2. `set_image_base` to `RAMSTART` from the firmware's `definitions.mk` (`0x200000` for bcm4366c0). `import_file` can't set the base, and analyzing before it is set gives wrong references.
3. `reanalyze`, wait for `analysis_status` to report it is finished, then `save_program`.

`ARM:LE:32:Cortex` makes Thumb the default, which suits Thumb-only firmware. It also assumes a Cortex-M vector table, so ignore the vector names it creates at address 0 on `armv7-r` chips. Calls to addresses in the ROM stay unresolved unless a ROM dump is loaded as well.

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
