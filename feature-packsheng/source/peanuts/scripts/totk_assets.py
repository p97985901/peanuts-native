#!/usr/bin/env python3
"""totk_assets.py: extract ONLY The Legend of Zelda: Tears of the Kingdom (zelda-totk)
data tables, Simplified Chinese translations, and WebP icon pack from a local checkout
of marcrobledo/savegame-editors into android/app/src/peanuts/assets/totk/.

Usage:
    python3 peanuts/scripts/totk_assets.py --src /path/to/savegame-editors/zelda-totk
    python3 peanuts/scripts/totk_assets.py --check
"""
import argparse
import concurrent.futures
import pathlib
import re
import struct
import subprocess
import sys
import tempfile

REPO = pathlib.Path(__file__).resolve().parents[2]
OUT_DIR = REPO / 'android/app/src/peanuts/assets/totk'
DATA_TSV = OUT_DIR / 'totk_data.tsv'
ICONS_BIN = OUT_DIR / 'totk_icons.bin'
MAGIC = b'TKPK'


def strip_js_comments(txt: str) -> str:
    # Remove single-line // comments (not inside single-quoted strings) and /* ... */ block comments.
    out = []
    i, n = 0, len(txt)
    in_sq = False
    while i < n:
        ch = txt[i]
        if in_sq:
            out.append(ch)
            if ch == '\\' and i + 1 < n:
                out.append(txt[i + 1])
                i += 2
                continue
            if ch == "'":
                in_sq = False
            i += 1
        else:
            if ch == "'":
                in_sq = True
                out.append(ch)
                i += 1
            elif ch == '/' and i + 1 < n and txt[i + 1] == '/':
                nl = txt.find('\n', i)
                if nl == -1:
                    break
                i = nl
            elif ch == '/' and i + 1 < n and txt[i + 1] == '*':
                end = txt.find('*/', i + 2)
                if end == -1:
                    break
                i = end + 2
            else:
                out.append(ch)
                i += 1
    return ''.join(out)


def extract_bracket_block(txt: str, start_marker: str, open_ch='[', close_ch=']') -> str:
    idx = txt.index(start_marker) + len(start_marker)
    depth = 1
    in_sq = False
    i = idx
    while i < len(txt):
        c = txt[i]
        if in_sq:
            if c == '\\':
                i += 2
                continue
            if c == "'":
                in_sq = False
        else:
            if c == "'":
                in_sq = True
            elif c == open_ch:
                depth += 1
            elif c == close_ch:
                depth -= 1
                if depth == 0:
                    return txt[idx:i]
        i += 1
    raise ValueError(f'Unclosed block after {start_marker}')


def extract_strings(block: str) -> list[str]:
    return [m.replace("\\'", "'") for m in re.findall(r"'((?:\\'|[^'])*)'", block)]


def extract_kv(block: str) -> dict[str, str]:
    out = {}
    for m in re.finditer(r"(?:'([^']+)'|([A-Za-z0-9_]+))\s*:\s*(?:'([^']+)'|(-?\d+))", block):
        k = m.group(1) or m.group(2)
        v = m.group(3) if m.group(3) is not None else m.group(4)
        out[k] = v
    return out


def parse_zh_locale(path: pathlib.Path) -> dict[str, str]:
    txt = path.read_text('utf-8')
    # Note: upstream zelda-totk.locale.zh.js contains Simplified Chinese first (~lines 1-1650)
    # and a later Traditional Chinese block (~lines 1650+) with duplicate keys.
    # Keep the FIRST occurrence so Simplified Chinese always wins!
    zh = {}
    for m in re.finditer(
        r"^\s*(?:'((?:\\'|[^'])*)'|([A-Za-z0-9_]+))\s*:\s*'((?:\\'|[^'])*)'\s*,?\s*(?://.*)?$",
        txt,
        re.M,
    ):
        k = (m.group(1) or m.group(2)).replace("\\'", "'")
        v = m.group(3).replace("\\'", "'").replace('\t', ' ').replace('\n', ' ')
        if k not in zh:
            zh[k] = v
    return zh


def extract_comment_names(raw_txt: str) -> dict[str, str]:
    out = {}
    for m in re.finditer(r"^\s*'([A-Za-z0-9_]+)'\s*,?\s*//\s*(.+?)\s*$", raw_txt, re.M):
        k, v = m.group(1), m.group(2).strip()
        if k not in out and v:
            out[k] = v.replace('\t', ' ')
    return out


def build_data_tsv(src: pathlib.Path) -> str:
    zh = parse_zh_locale(src / 'locale/zelda-totk.locale.zh.js')
    eq_raw = (src / 'zelda-totk.class.equipment.js').read_text('utf-8')
    ar_raw = (src / 'zelda-totk.class.armor.js').read_text('utf-8')
    it_raw = (src / 'zelda-totk.class.item.js').read_text('utf-8')
    en_fallback = {}
    for raw in (eq_raw, ar_raw, it_raw):
        en_fallback.update(extract_comment_names(raw))
    eq_clean = strip_js_comments(eq_raw)
    ar_clean = strip_js_comments(ar_raw)
    it_clean = strip_js_comments(it_raw)

    def_dur = {k: int(v) for k, v in extract_kv(extract_bracket_block(eq_clean, 'Equipment.DEFAULT_DURABILITY={', '{', '}')).items()}
    fuse_dur = {k: int(v) for k, v in extract_kv(extract_bracket_block(eq_clean, 'Equipment.FUSE_DURABILITY={', '{', '}')).items()}
    pristine = extract_kv(extract_bracket_block(eq_clean, 'Equipment.WEAPONS_DECAYED_TO_PRISTINE={', '{', '}'))

    eq_avail_block = extract_bracket_block(eq_clean, 'Equipment.AVAILABILITY={', '{', '}')
    weapons = extract_strings(extract_bracket_block(eq_avail_block, "'weapons':["))
    bows = extract_strings(extract_bracket_block(eq_avail_block, "'bows':["))
    shields = extract_strings(extract_bracket_block(eq_avail_block, "'shields':["))

    known_fusable_m = extract_strings(extract_bracket_block(eq_clean, 'Equipment.KNOWN_FUSABLE_MATERIALS=['))
    known_fusable_o = extract_strings(extract_bracket_block(eq_clean, 'Equipment.KNOWN_FUSABLE_OBJECTS=['))

    it_avail_block = extract_bracket_block(it_clean, 'Item.AVAILABILITY={', '{', '}')
    arrows = extract_strings(extract_bracket_block(it_avail_block, "'arrows':["))
    materials = extract_strings(extract_bracket_block(it_avail_block, "'materials':["))
    food = extract_strings(extract_bracket_block(it_avail_block, "'food':["))
    devices = extract_strings(extract_bracket_block(it_avail_block, "'devices':["))
    key_items = extract_strings(extract_bracket_block(it_avail_block, "'key':["))

    max_qty = {k: int(v) for k, v in extract_kv(extract_bracket_block(it_clean, 'Item.MAXIMUM_QUANTITY={', '{', '}')).items()}
    key_countable = set(extract_strings(extract_bracket_block(it_clean, 'Item.KEY_COUNTABLE=[')))
    valid_elixir = extract_strings(extract_bracket_block(it_clean, 'Item.VALID_ELIXIR_EFFECTS=['))

    zonai_capsule = {
        'SpObj_LiftableWaterPump_Capsule_A_01': 'SpObj_WaterPump_A_01',
        'SpObj_FastWheel_Capsule_B_01': 'SpObj_SwitchWheel_B_01',
        'SpObj_CookSet_Capsule_A_01': 'SpObj_CookSetOnFire_A_01',
    }
    for d in devices:
        zonai_capsule.setdefault(d, d.replace('_Capsule', ''))

    fusable_items = []
    seen_fusable = set()
    def add_fusable(fid: str):
        if fid and fid not in seen_fusable:
            seen_fusable.add(fid)
            fusable_items.append(fid)

    for x in known_fusable_m + known_fusable_o + weapons + bows + shields + materials:
        add_fusable(x)
    for x in food:
        if '_Chilled' in x or '_Roast' in x:
            add_fusable(x)
    for d in devices:
        add_fusable(zonai_capsule[d])

    # Armors: AVAILABILITY + upgrades + dyeables
    armors = extract_strings(extract_bracket_block(ar_clean, 'Armor.AVAILABILITY=['))
    armor_info_tail = ar_clean[ar_clean.index('Armor.INFO=(function'):]
    upgrades_block = extract_bracket_block(armor_info_tail, '/* upgrades */' if '/* upgrades */' in armor_info_tail else '}([')
    # Since comments were stripped, parse the two array literals inside }( [...], [...] )
    call_args = extract_bracket_block(armor_info_tail, 'return info;\n}(', '(', ')')
    upgrades_str = extract_bracket_block(call_args, '[')
    rest_args = call_args[call_args.index(upgrades_str) + len(upgrades_str) + 1:]
    dyeables_str = extract_bracket_block(rest_args, '[')
    upgrades = [extract_strings(row) for row in re.findall(r'\[([^\]]+)\]', upgrades_str)]
    dyeables = set(extract_strings(dyeables_str))

    armor_meta = {}
    for aid in armors:
        num = re.sub(r'[^\d]', '', aid)
        base = aid
        upg = ''
        for chain in upgrades:
            if num in chain:
                idx = chain.index(num)
                base = re.sub(r'\d+', chain[0], aid, count=1)
                if idx < len(chain) - 1:
                    upg = re.sub(r'\d+', chain[idx + 1], aid, count=1)
                break
        base_num = re.sub(r'[^\d]', '', base)
        armor_meta[aid] = (base, upg, '1' if base_num in dyeables else '0')

    # Check modifier and food effect lists
    eq_mod_block = extract_bracket_block(eq_clean, 'Equipment.OPTIONS_MODIFIERS={', '{', '}')
    modifiers = {}
    for cat in ('weapons', 'bows', 'shields'):
        cb = extract_bracket_block(eq_mod_block, f"'{cat}':[")
        pairs = re.findall(r"originalName\s*:\s*'((?:\\'|[^'])*)'.*?hash\(\s*'([^']+)'\s*\)", cb, re.S)
        modifiers[cat] = [(enum_name, orig.replace("\\'", "'")) for orig, enum_name in pairs]

    fx_block = extract_bracket_block(it_clean, 'Item.FOOD_EFFECTS=[')
    food_effects = [(enum_name, orig.replace("\\'", "'")) for orig, enum_name in re.findall(
        r"originalName\s*:\s*'((?:\\'|[^'])*)'.*?hash\(\s*'([^']+)'\s*\)", fx_block, re.S)]

    dye_block = extract_bracket_block(ar_clean, 'Armor.OPTIONS_DYE_COLORS=[')
    dye_colors = [(enum_name, orig.replace("\\'", "'")) for orig, enum_name in re.findall(
        r"originalName\s*:\s*'((?:\\'|[^'])*)'.*?hash\(\s*'([^']+)'\s*\)", dye_block, re.S)]

    # Build TSV lines
    lines = ['# Peanuts Native TOTK data table (extracted from marcrobledo/savegame-editors/zelda-totk, MIT)']

    # Curated Simplified Chinese UI terms + all item translations
    all_ids = set(weapons) | set(bows) | set(shields) | set(fusable_items) | set(armors) | set(arrows) | set(materials) | set(food) | set(devices) | set(key_items) | set(def_dur) | set(pristine) | set(pristine.values()) | set(zonai_capsule.values())
    extra_keys = {
        'None', 'No bonus', 'Durability ↑', 'Durability ↑↑', 'Attack ↑', 'Attack ↑↑', 'Critical Hit ↑', 'Throw ↑↑',
        'Quick Shot', 'Five-Shot Burst', 'Shield Guard Up ↑', 'Shield Guard Up ↑↑', 'No fusion',
        'Default color', 'Blue', 'Red', 'Yellow', 'White', 'Black', 'Purple', 'Green', 'Light blue',
        'Navy', 'Orange', 'Pink', 'Crimson', 'Light yellow', 'Brown', 'Gray',
        '*Material', 'Environment', 'Weapon', 'Bow', 'Shield', 'Material', 'Food', 'Zonai device',
    }
    for _, orig in food_effects:
        extra_keys.add(orig)
    for k in sorted(zh):
        if k in all_ids or k in extra_keys or k.startswith('Obj_SubstituteCloth_') or k.startswith('Armor_') or k.startswith('Weapon_') or k.startswith('Item_') or k.startswith('SpObj_') or k.startswith('Animal_') or k.startswith('FldObj_') or k.startswith('AsbObj_') or k.startswith('MinusObj_') or k.startswith('TwnObj_'):
            lines.append(f'T\t{k}\t{zh[k]}')
    for k in sorted(all_ids):
        if k not in zh and k in en_fallback:
            lines.append(f'E\t{k}\t{en_fallback[k]}')

    for wid in weapons:
        lines.append(f'W\t{wid}\t{def_dur.get(wid, 70)}\t{fuse_dur.get(wid, 25)}\t{pristine.get(wid, "")}')
    for wid in sorted(set(def_dur) | set(fuse_dur) | set(pristine)):
        if wid not in weapons:
            lines.append(f'WD\t{wid}\t{def_dur.get(wid, 70)}\t{fuse_dur.get(wid, 25)}\t{pristine.get(wid, "")}')
    for bid in bows:
        lines.append(f'B\t{bid}\t{def_dur.get(bid, 30)}')
    for sid in shields:
        lines.append(f'S\t{sid}\t{def_dur.get(sid, 20)}')
    for fid in fusable_items:
        lines.append(f'F\t{fid}')
    for aid in armors:
        base, upg, dyeable = armor_meta[aid]
        lines.append(f'A\t{aid}\t{base}\t{upg}\t{dyeable}')
    for rid in arrows:
        lines.append(f'R\t{rid}')
    for mid in materials:
        lines.append(f'M\t{mid}')
    for cid in food:
        lines.append(f'C\t{cid}')
    for did in devices:
        lines.append(f'D\t{did}')
    for kid in key_items:
        lines.append(f'K\t{kid}\t{"1" if kid in key_countable else "0"}\t{max_qty.get(kid, 999)}')
    for qid, qval in sorted(max_qty.items()):
        lines.append(f'Q\t{qid}\t{qval}')
    for cap, dev in sorted(zonai_capsule.items()):
        lines.append(f'Z\t{cap}\t{dev}')
    for cat, lst in modifiers.items():
        for enum_name, orig in lst:
            lines.append(f'MOD\t{cat}\t{enum_name}\t{zh.get(orig, orig)}')
    for enum_name, orig in dye_colors:
        lines.append(f'DYE\t{enum_name}\t{zh.get(orig, orig)}')
    for enum_name, orig in food_effects:
        lines.append(f'FX\t{enum_name}\t{zh.get(orig, orig)}')
    for e in valid_elixir:
        lines.append(f'VELX\t{e}')

    return '\n'.join(lines) + '\n'


def convert_one(args):
    src_file, rel_key, out_file = args
    subprocess.run(
        ['convert', str(src_file), '-resize', '96x96', '-quality', '82', str(out_file)],
        check=True,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    return rel_key, out_file.read_bytes()


def build_icons_bin(src: pathlib.Path, out_path: pathlib.Path) -> tuple[int, int]:
    icons_dir = src / 'assets/item_icons'
    pngs = sorted(icons_dir.rglob('*.png'))
    if not pngs:
        raise RuntimeError(f'No PNGs found in {icons_dir}')

    with tempfile.TemporaryDirectory(prefix='totk_webp_') as tmpdir:
        tmp = pathlib.Path(tmpdir)
        jobs = []
        for i, p in enumerate(pngs):
            rel = p.relative_to(icons_dir).with_suffix('').as_posix()
            jobs.append((p, rel, tmp / f'{i}.webp'))

        results = []
        with concurrent.futures.ThreadPoolExecutor(max_workers=8) as ex:
            for res in ex.map(convert_one, jobs):
                results.append(res)

    results.sort(key=lambda x: x[0].encode('utf-8'))
    # Compute header & TOC size
    # Header: 4B magic + 4B count
    # Entry: 2B keyLen + keyBytes + 4B offset + 4B len
    toc_size = 8 + sum(2 + len(k.encode('utf-8')) + 8 for k, _ in results)
    cursor = toc_size
    toc = bytearray()
    payload = bytearray()
    toc += MAGIC
    toc += struct.pack('<I', len(results))
    for k, data in results:
        kb = k.encode('utf-8')
        toc += struct.pack('<H', len(kb))
        toc += kb
        toc += struct.pack('<II', cursor, len(data))
        payload += data
        cursor += len(data)

    out_path.write_bytes(bytes(toc) + bytes(payload))
    return len(results), out_path.stat().st_size


def check_outputs() -> int:
    if not DATA_TSV.is_file():
        print(f'MISSING: {DATA_TSV}', file=sys.stderr)
        return 1
    if not ICONS_BIN.is_file():
        print(f'MISSING: {ICONS_BIN}', file=sys.stderr)
        return 1

    tsv = DATA_TSV.read_text('utf-8')
    tags = {}
    for line in tsv.splitlines():
        if not line or line.startswith('#'):
            continue
        t = line.split('\t', 1)[0]
        tags[t] = tags.get(t, 0) + 1
    for req in ('T', 'W', 'B', 'S', 'F', 'A', 'R', 'M', 'C', 'D', 'K', 'MOD', 'DYE', 'FX'):
        if tags.get(req, 0) == 0:
            print(f'EMPTY tag {req} in {DATA_TSV}', file=sys.stderr)
            return 1

    raw = ICONS_BIN.read_bytes()
    if raw[:4] != MAGIC:
        print(f'Bad magic in {ICONS_BIN}', file=sys.stderr)
        return 1
    count = struct.unpack_from('<I', raw, 4)[0]
    pos = 8
    keys = set()
    for _ in range(count):
        klen = struct.unpack_from('<H', raw, pos)[0]
        pos += 2
        key = raw[pos:pos + klen].decode('utf-8')
        pos += klen
        off, length = struct.unpack_from('<II', raw, pos)
        pos += 8
        if off + length > len(raw) or length == 0:
            print(f'Corrupt entry {key}: off={off}, len={length}, total={len(raw)}', file=sys.stderr)
            return 1
        if raw[off:off + 4] != b'RIFF' or raw[off + 8:off + 12] != b'WEBP':
            print(f'Entry {key} is not WebP', file=sys.stderr)
            return 1
        keys.add(key)
    if 'unknown' not in keys:
        print('Missing unknown icon', file=sys.stderr)
        return 1
    print(f'totk_assets OK: {len(tags)} tags ({sum(tags.values())} rows), {count} WebP icons, {len(raw)/1048576:.2f} MiB')
    return 0


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument('--src', help='Path to marcrobledo/savegame-editors/zelda-totk')
    ap.add_argument('--check', action='store_true', help='Verify generated totk_data.tsv and totk_icons.bin')
    ap.add_argument('--data-only', action='store_true', help='Only regenerate totk_data.tsv')
    args = ap.parse_args()

    if args.check:
        return check_outputs()

    if not args.src:
        ap.error('Provide --src <zelda-totk dir> or --check')

    src = pathlib.Path(args.src)
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    tsv_text = build_data_tsv(src)
    DATA_TSV.write_text(tsv_text, encoding='utf-8')
    if not args.data_only:
        count, size = build_icons_bin(src, ICONS_BIN)
        print(f'Generated {DATA_TSV} ({len(tsv_text)} bytes) and {ICONS_BIN} ({count} icons, {size/1048576:.2f} MiB)')
    else:
        print(f'Generated {DATA_TSV} ({len(tsv_text)} bytes)')
    return check_outputs()


if __name__ == '__main__':
    raise SystemExit(main())
