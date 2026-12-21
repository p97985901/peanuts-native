#!/usr/bin/env python3
"""Regenerate the checked-in AArch64 word template. Requires keystone-engine==0.9.2."""
from pathlib import Path
from keystone import Ks, KS_ARCH_ARM64, KS_MODE_LITTLE_ENDIAN

root = Path(__file__).resolve().parents[1]
src = root / "coop_probe_stub.S"
dst = root / "coop_probe_stub_words.h"
lines, adr = [], []
index = 0
for raw in src.read_text().splitlines():
    line = raw.split("//", 1)[0].strip()
    if not line or line in (".text",) or line.startswith(".global"):
        continue
    if line.endswith(":"):
        lines.append(line)
        continue
    if line.startswith("adr "):
        adr.append(index)
    lines.append(line)
    index += 1
blob, count = Ks(KS_ARCH_ARM64, KS_MODE_LITTLE_ENDIAN).asm("\n".join(lines), addr=0)
words = [int.from_bytes(blob[i:i+4], "little") for i in range(0, len(blob), 4)]
if words[-1] != 0xD503201F:
    raise SystemExit("template terminal instruction must be NOP placeholder")
text = "#pragma once\n#include <array>\n#include <cstddef>\n#include <cstdint>\nnamespace PeanutsHelper {\n"
text += f"inline constexpr std::array<uint32_t, {len(words)}> CoopProbeStubWords{{{{\n"
for i in range(0, len(words), 6):
    text += "    " + ", ".join(f"0x{x:08x}u" for x in words[i:i+6]) + ",\n"
text += "}};\n"
text += f"inline constexpr std::array<size_t, {len(adr)}> CoopProbeAdrWords{{{{" + ", ".join(map(str, adr)) + "}};\n"
text += f"inline constexpr size_t CoopProbeFinalBranchWord = {len(words)-1};\n}} // namespace PeanutsHelper\n"
dst.write_text(text)
print(f"wrote {dst}: {len(words)} words, mailbox ADR words {adr}")
