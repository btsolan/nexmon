/* ###
 * IP: GHIDRA
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
// Apply the symbol map that Broadcom sometimes ships with its Wi-Fi firmware
// (e.g. fw_bcmdhd.map_4398_d0). Based on Ghidra's LinuxSystemMapImportScript.
//
// The map is nm output, "[address] [type] [name]", but Broadcom uses it like this:
//   W                       RAM function
//   A, X__bcmromfn          ROM function X. If RAM replaces X, plain X is the RAM copy
//   A, any other name       ROM function if __bcmromfn exists at that address, else ROM data
//   T, __X__tcpatched_N     ROM function X, patched at runtime
//   T, other                assembly function or section marker (text_start, ...)
//   t                       label inside an assembly function, except for compiler
//                           clones of C functions (name.isra.N, name.part.N, ...)
//   a                       assembler constant, not an address: ignored
//   everything else         data
//   file$name               static symbol "name" from file.c
//   __ramfnptr_X            32-bit pointer to RAM function X
//
// Function addresses in the map don't have the Thumb bit set. The instruction set of a
// function is therefore decided by, in this order:
//   1. bit 0 of the address, if set: Thumb, and the function starts at address - 1
//   2. bit 0 of the __ramfnptr_ pointer to the function
//   3. a name starting with $: ThreadX stub, entered in Thumb
//   4. the first four words: ARM if all of them look like ARM instructions, else Thumb
//
// Run it before auto-analysis. Symbols without a memory block are skipped, so run it again
// after adding the ROM. Names set by the user stay primary.
//
//@category Broadcom

import java.io.*;
import java.util.*;
import java.util.regex.Pattern;

import ghidra.app.cmd.disassemble.ArmDisassembleCommand;
import ghidra.app.cmd.function.CreateFunctionCmd;
import ghidra.app.script.GhidraScript;
import ghidra.program.model.address.Address;
import ghidra.program.model.lang.Register;
import ghidra.program.model.listing.Instruction;
import ghidra.program.model.mem.MemoryAccessException;
import ghidra.program.model.symbol.*;
import ghidra.util.exception.InvalidInputException;

public class BroadcomSystemMapImport extends GhidraScript {

	private static final String ROM_SUFFIX = "__bcmromfn";
	private static final String RAM_POINTER_PREFIX = "__ramfnptr_";
	private static final Pattern ROM_PATCHED = Pattern.compile("__.+__tcpatched_\\d+");
	private static final Pattern COMPILER_CLONE =
		Pattern.compile(".+\\.(isra|part|constprop|cold)(\\.\\d+)*");

	// T symbols that aren't function entry points: section boundaries, vector tables and
	// return points inside the interrupt handlers
	private static final Pattern NOT_A_FUNCTION = Pattern.compile(
		".*_(start|end)|_[fe]text|_r(start|end)\\d+|startup|startup_flops_dup_ram|" +
			"excvtbl_reloc|__tx_(irq|fiq)_processing_return");

	private static final int MAX_REPORTED = 20;

	private enum Kind {
		FUNCTION, LABEL
	}

	private static class MapSymbol {
		final String type;
		final String name;

		MapSymbol(String type, String name) {
			this.type = type;
			this.name = name;
		}
	}

	/** Everything the map says about one address. */
	private static class Entry {
		final List<MapSymbol> symbols = new ArrayList<>();
		Kind kind = Kind.LABEL;
		boolean thumbBit;
	}

	private final TreeMap<Long, Entry> entries = new TreeMap<>();
	private final Map<String, Long> functionsByName = new HashMap<>();
	private final Map<Long, Boolean> thumbByPointer = new HashMap<>();
	private final Map<String, List<String>> problems = new LinkedHashMap<>();
	private Register tmode;

	@Override
	public void run() throws Exception {
		tmode = currentProgram.getProgramContext().getRegister("TMode");
		if (tmode == null) {
			printerr("This script needs an ARM program with Thumb support.");
			return;
		}

		File file = askFile("Please specify the Broadcom map file to apply", "Apply");
		readMap(file);
		classify();
		if (!checkMapMatchesFirmware()) {
			return;
		}
		apply();

		for (Map.Entry<String, List<String>> problem : problems.entrySet()) {
			List<String> items = problem.getValue();
			println(problem.getKey() + ": " + items.size());
			for (String item : items.subList(0, Math.min(MAX_REPORTED, items.size()))) {
				println("    " + item);
			}
			if (items.size() > MAX_REPORTED) {
				println("    ...");
			}
		}
	}

	private void readMap(File file) throws IOException {
		int constants = 0;
		int lineno = 0;
		try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
			String line;
			while ((line = reader.readLine()) != null) {
				lineno++;
				if (line.isBlank()) {
					continue;
				}
				String[] tokens = line.trim().split("\\s+");
				if (tokens.length != 3 || tokens[1].length() != 1) {
					problem("Skipped malformed lines", "line " + lineno + ": \"" + line + "\"");
					continue;
				}
				if (tokens[1].equals("a")) {
					constants++;
					continue;
				}
				try {
					long offset = Long.parseUnsignedLong(tokens[0], 16);
					entries.computeIfAbsent(offset, k -> new Entry()).symbols
							.add(new MapSymbol(tokens[1], tokens[2]));
				}
				catch (NumberFormatException e) {
					problem("Skipped malformed lines", "line " + lineno + ": \"" + line + "\"");
				}
			}
		}
		println("Read " + lineno + " lines: " + entries.size() + " addresses, ignored " +
			constants + " assembler constants");
	}

	private boolean isFunction(MapSymbol symbol) {
		switch (symbol.type) {
			case "W":
				return true;
			case "A":
				return symbol.name.endsWith(ROM_SUFFIX);
			case "T":
				return !NOT_A_FUNCTION.matcher(symbol.name).matches();
			case "t":
				return COMPILER_CLONE.matcher(symbol.name).matches();
			default:
				return false;
		}
	}

	/** Lower is better. Decides which name is primary if an address has several. */
	private int rank(MapSymbol symbol) {
		if (symbol.name.endsWith(ROM_SUFFIX)) {
			return 2;
		}
		if (ROM_PATCHED.matcher(symbol.name).matches()) {
			return 3;
		}
		if (symbol.type.equals("A")) {
			return 1; // plain name of a ROM function or ROM data
		}
		if (isFunction(symbol)) {
			return 0;
		}
		return NOT_A_FUNCTION.matcher(symbol.name).matches() ? 5 : 4;
	}

	private void classify() {
		// Function symbols with the Thumb bit set belong to the address below
		for (Long offset : new ArrayList<>(entries.keySet())) {
			Entry entry = entries.get(offset);
			if ((offset & 1) == 0 || entry.symbols.stream().noneMatch(this::isFunction)) {
				continue;
			}
			entries.remove(offset);
			Entry target = entries.computeIfAbsent(offset - 1, k -> new Entry());
			target.symbols.addAll(entry.symbols);
			target.thumbBit = true;
		}

		for (Map.Entry<Long, Entry> e : entries.entrySet()) {
			Entry entry = e.getValue();
			entry.symbols.sort(Comparator.comparingInt(this::rank)); // stable
			if (entry.symbols.stream().anyMatch(this::isFunction)) {
				entry.kind = Kind.FUNCTION;
				for (MapSymbol symbol : entry.symbols) {
					functionsByName.putIfAbsent(symbol.name, e.getKey());
				}
			}
		}
	}

	/**
	 * Compares the __ramfnptr_ pointers in the firmware with the function addresses in the
	 * map, and records the instruction set they give for each function.
	 */
	private boolean checkMapMatchesFirmware() throws Exception {
		int matching = 0;
		int checked = 0;
		for (Map.Entry<Long, Entry> e : entries.entrySet()) {
			for (MapSymbol symbol : e.getValue().symbols) {
				if (!symbol.name.startsWith(RAM_POINTER_PREFIX)) {
					continue;
				}
				Long function =
					functionsByName.get(symbol.name.substring(RAM_POINTER_PREFIX.length()));
				Address addr = toAddr(e.getKey());
				if (function == null || !isLoaded(addr)) {
					continue; // no such function in this build, or nothing to compare
				}
				checked++;
				long pointer = getInt(addr) & 0xffffffffL;
				if ((pointer & ~1L) == function) {
					matching++;
					thumbByPointer.put(function, (pointer & 1) != 0);
				}
			}
		}
		println("Map check: " + matching + " of " + checked + " " + RAM_POINTER_PREFIX +
			" pointers match the map");
		if (checked == 0) {
			println("WARNING: could not check that the map belongs to this firmware");
			return true;
		}
		if (matching < checked * 0.9) {
			printerr("The map doesn't match this firmware or its base address. Nothing changed.");
			return false;
		}
		return true;
	}

	private void apply() throws Exception {
		int labels = 0;
		int data = 0;
		int skipped = 0;
		TreeMap<Address, Boolean> functions = new TreeMap<>(); // entry point -> is Thumb

		monitor.initialize(entries.size(), "Creating labels");
		for (Map.Entry<Long, Entry> e : entries.entrySet()) {
			monitor.increment();
			Address addr = toAddr(e.getKey());
			Entry entry = e.getValue();
			if (!isLoaded(addr)) {
				skipped += entry.symbols.size();
				continue;
			}
			labels += createLabels(addr, entry);
			if (entry.kind == Kind.FUNCTION) {
				functions.put(addr, isThumb(addr, entry));
			}
			else {
				data++;
			}
		}

		// Disassemble everything first, so function bodies are computed from complete code
		monitor.initialize(functions.size(), "Disassembling");
		int arm = 0;
		for (Map.Entry<Address, Boolean> e : functions.entrySet()) {
			monitor.increment();
			if (!e.getValue()) {
				arm++;
			}
			disassembleFunction(e.getKey(), e.getValue());
		}

		monitor.initialize(functions.size(), "Creating functions");
		int created = 0;
		int existing = 0;
		for (Address addr : functions.keySet()) {
			monitor.increment();
			if (getFunctionAt(addr) != null) {
				existing++;
			}
			else if (getInstructionAt(addr) != null &&
				new CreateFunctionCmd(addr).applyTo(currentProgram, monitor)) {
				created++;
			}
			else {
				problem("Functions that could not be created", describe(addr));
			}
		}

		println("Labels: " + labels + " applied");
		println("Functions: " + created + " created, " + existing + " already existed (" +
			(functions.size() - arm) + " Thumb, " + arm + " ARM)");
		println("Addresses with only labels: " + data);
		println("Skipped " + skipped + " symbols outside the loaded memory blocks");
	}

	private int createLabels(Address addr, Entry entry) {
		SymbolTable table = currentProgram.getSymbolTable();
		Symbol current = table.getPrimarySymbol(addr);
		boolean keepPrimary = current != null && current.getSource() == SourceType.USER_DEFINED;

		int count = 0;
		Symbol best = null;
		for (MapSymbol symbol : entry.symbols) {
			try {
				Symbol label = null;
				// Also finds the name of an existing function, which createLabel would not
				for (Symbol s : table.getSymbols(addr)) {
					if (s.getName().equals(symbol.name)) {
						label = s;
					}
				}
				if (label == null) {
					label = table.createLabel(addr, symbol.name, SourceType.IMPORTED);
				}
				count++;
				if (best == null) {
					best = label;
				}
			}
			catch (InvalidInputException e) {
				problem("Labels that could not be created", addr + " " + symbol.name);
			}
		}
		if (best != null && !keepPrimary && !best.isPrimary()) {
			best.setPrimary();
		}
		return count;
	}

	private boolean isThumb(Address addr, Entry entry) {
		if (entry.thumbBit || (addr.getOffset() & 3) != 0) {
			return true; // ARM instructions are always 4-byte aligned
		}
		Boolean pointer = thumbByPointer.get(addr.getOffset());
		if (pointer != null) {
			return pointer;
		}
		if (entry.symbols.get(0).name.startsWith("$")) {
			return true;
		}
		try {
			for (int i = 0; i < 4; i++) {
				int word = getInt(addr.add(4 * i));
				boolean always = (word >>> 28) == 0xe;   // condition "always"
				boolean cps = (word >>> 20) == 0xf10;    // cpsid/cpsie
				if (!always && !cps) {
					return true;
				}
			}
			return false;
		}
		catch (MemoryAccessException e) {
			return true;
		}
	}

	private void disassembleFunction(Address addr, boolean thumb) {
		Instruction instruction = getInstructionAt(addr);
		if (instruction != null) {
			boolean isThumb = instruction.getValue(tmode, false).testBit(0);
			if (isThumb != thumb) {
				problem("Existing code in the other instruction set, left unchanged",
					describe(addr) + ", expected " + (thumb ? "Thumb" : "ARM"));
			}
			return;
		}
		ArmDisassembleCommand cmd = new ArmDisassembleCommand(addr, null, thumb);
		cmd.enableCodeAnalysis(false);
		cmd.applyTo(currentProgram, monitor);
	}

	private boolean isLoaded(Address addr) {
		return currentProgram.getMemory().getLoadedAndInitializedAddressSet().contains(addr);
	}

	private String describe(Address addr) {
		Symbol symbol = currentProgram.getSymbolTable().getPrimarySymbol(addr);
		return addr + " " + (symbol == null ? "" : symbol.getName());
	}

	private void problem(String category, String detail) {
		problems.computeIfAbsent(category, k -> new ArrayList<>()).add(detail);
	}
}
