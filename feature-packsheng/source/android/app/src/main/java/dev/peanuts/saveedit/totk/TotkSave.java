package dev.peanuts.saveedit.totk;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure Java parser, in-memory model, and writer for Zelda: Tears of the Kingdom
 * progress.sav files (v1.0, v1.1.x/v1.2.x, v1.4.x, and compatible extended saves).
 * Ported from marcrobledo/savegame-editors/zelda-totk (MIT).
 */
public final class TotkSave {

    public static final int MAGIC = 0x01020304;
    private static final int HASH_TABLE_END_MARKER = 0xa3db7114; // MetaData.SaveTypeHash
    private static final int HASH_PLAYTIME = 0xe573f564;

    public static final int INFINITE_STAMINA_BITS = 1342177279; // 0x4fffffff
    public static final int INFINITE_DURABILITY_VALUE = 2100000000;

    public static final int[] STAMINA_BITS = {
            1148846080, // 1.0 wheel (1000)
            1150681088, // 1 + 1/5 (1200)
            1152319488, // 1 + 2/5 (1400)
            1153957888, // 1 + 3/5 (1600)
            1155596288, // 1 + 4/5 (1800)
            1157234688, // 2.0 wheels (2000)
            1158250496, // 2 + 1/5 (2200)
            1159069696, // 2 + 2/5 (2400)
            1159888896, // 2 + 3/5 (2600)
            1160708096, // 2 + 4/5 (2800)
            1161527296, // 3.0 wheels (3000)
            INFINITE_STAMINA_BITS
    };

    public static final String[] STAMINA_LABELS = {
            "1 圈", "1 圈 + 1/5", "1 圈 + 2/5", "1 圈 + 3/5", "1 圈 + 4/5",
            "2 圈", "2 圈 + 1/5", "2 圈 + 2/5", "2 圈 + 3/5", "2 圈 + 4/5",
            "3 圈 (满)", "无限精力"
    };

    public static final class EquipmentEntry {
        public final String category; // weapons, bows, shields
        public String id;
        public int durability;
        public int modifierHash;
        public int modifierValue;
        // Fusable (weapons & shields)
        public String fuseId = "";
        public int fuseDurability;
        public int extraDurability;
        public int recordExtraDurability;

        public EquipmentEntry(String category, String id, int durability, int modifierHash, int modifierValue) {
            this.category = category;
            this.id = id;
            this.durability = durability;
            this.modifierHash = modifierHash;
            this.modifierValue = modifierValue;
        }
    }

    public static final class ArmorEntry {
        public String id;
        public int dyeColorHash;

        public ArmorEntry(String id, int dyeColorHash) {
            this.id = id;
            this.dyeColorHash = dyeColorHash;
        }
    }

    public static final class ItemEntry {
        public final String category; // arrows, materials, food, devices, key
        public String id;
        public int quantity;
        // materials & devices
        public int getOrder;
        public int useOrder;
        // food
        public int heartsHeal = 4;
        public int effectHash;
        public int effectMultiplier;
        public int effectTime;
        public int price = 1;
        public String[] recipe = {"", "", "", "", ""};

        public ItemEntry(String category, String id, int quantity) {
            this.category = category;
            this.id = id;
            this.quantity = quantity;
        }
    }

    private final byte[] buf;
    private final Map<Integer, Integer> hashValueOffsets = new HashMap<>(4096);
    private int hashTableEnd = 0x03c800;

    public final String versionLabel;
    public int playtimeSeconds;
    public int rupees;
    public boolean hasLife;
    public int lifeQuarter;      // PlayerStatus.Life (4 = 1 heart)
    public int maxLifeQuarter;   // PlayerStatus.MaxLife (4 = 1 heart)
    public int maxStaminaBits;   // PlayerStatus.MaxStamina raw float bits
    public float maxEnergy;      // PlayerStatus.MaxEnergy (3000..48000)
    public int ponyPoints;       // HorseInnMemberPoint
    public int parasailPatternHash;

    public int weaponPouchSize;
    public int bowPouchSize;
    public int shieldPouchSize;

    public int weaponArrayCap;
    public int bowArrayCap;
    public int shieldArrayCap;
    public int armorArrayCap;
    public int arrowArrayCap;
    public int materialArrayCap;
    public int foodArrayCap;
    public int deviceArrayCap;
    public int keyArrayCap;

    public int weaponEquipIndex = -1;
    public int bowEquipIndex = -1;
    public int shieldEquipIndex = -1;
    public int armorHeadEquipIndex = -1;
    public int armorUpperEquipIndex = -1;
    public int armorBottomEquipIndex = -1;

    public final List<EquipmentEntry> weapons = new ArrayList<>();
    public final List<EquipmentEntry> bows = new ArrayList<>();
    public final List<EquipmentEntry> shields = new ArrayList<>();
    public final List<ArmorEntry> armors = new ArrayList<>();
    public final List<ItemEntry> arrows = new ArrayList<>();
    public final List<ItemEntry> materials = new ArrayList<>();
    public final List<ItemEntry> food = new ArrayList<>();
    public final List<ItemEntry> devices = new ArrayList<>();
    public final List<ItemEntry> keyItems = new ArrayList<>();

    private TotkSave(byte[] raw, String versionLabel) {
        this.buf = raw;
        this.versionLabel = versionLabel;
    }

    public static TotkSave load(File file) throws IOException {
        return parse(Files.readAllBytes(file.toPath()));
    }

    public static TotkSave parse(byte[] raw) throws IOException {
        if (raw == null || raw.length < 2_307_552 || raw.length >= 4_194_304) {
            throw new IOException("存档文件大小不符合《王国之泪》progress.sav 格式");
        }
        if (readI32(raw, 0) != MAGIC) {
            throw new IOException("无效的《王国之泪》存档文件头");
        }
        int header = readI32(raw, 4);
        int metaStart = readI32(raw, 8);
        String ver = detectVersion(raw.length, header, metaStart);

        TotkSave s = new TotkSave(Arrays.copyOf(raw, raw.length), ver);
        s.indexHashTable();
        s.readAll();
        return s;
    }

    private static String detectVersion(int size, int header, int metaStart) {
        if (size == 2307552 && header == 0x0046c3c8 && metaStart == 0x0003c050) return "v1.0";
        if (size == 2307656 && header == 0x0047e0f4 && metaStart == 0x0003c088) return "v1.1/1.2";
        if (size == 2307856 && header == 0x0049e946 && metaStart == 0x0003c138) return "v1.4.x";
        return "Mod/扩展版";
    }

    private void indexHashTable() throws IOException {
        boolean foundEnd = false;
        for (int i = 0x28; i + 8 <= buf.length; i += 8) {
            int h = readI32(buf, i);
            hashValueOffsets.put(h, i + 4);
            if (h == HASH_TABLE_END_MARKER) {
                hashTableEnd = i + 4;
                foundEnd = true;
                break;
            }
        }
        if (!foundEnd) throw new IOException("未找到存档哈希表结束标记");
        // Verify core player & pouch hashes exist
        String[] req = {
                "PlayerStatus.MaxLife", "PlayerStatus.CurrentRupee", "PlayerStatus.MaxStamina",
                "Pouch.Weapon.ValidNum", "Pouch.Bow.ValidNum", "Pouch.Shield.ValidNum",
                "Pouch.Weapon.Content.Name", "Pouch.Bow.Content.Name", "Pouch.Shield.Content.Name",
                "Pouch.Armor.Content.Name", "Pouch.Arrow.Content.Name", "Pouch.Material.Content.Name",
                "Pouch.Food.Content.Name", "Pouch.SpecialParts.Content.Name", "Pouch.KeyItem.Content.Name"
        };
        for (String r : req) {
            if (!hasHash(TotkMurmur3.hash32(r))) {
                throw new IOException("存档缺少必要字段：" + r);
            }
        }
    }

    private boolean hasHash(int hash) {
        return hashValueOffsets.containsKey(hash);
    }

    private boolean hasName(String name) {
        return hasHash(TotkMurmur3.hash32(name));
    }

    private int inlineOffset(String name) {
        Integer off = hashValueOffsets.get(TotkMurmur3.hash32(name));
        if (off == null) throw new IllegalStateException("Missing hash: " + name);
        return off;
    }

    private int ptrOffset(String name) {
        return readI32(buf, inlineOffset(name));
    }

    private void readAll() {
        playtimeSeconds = hasHash(HASH_PLAYTIME) ? readI32(buf, hashValueOffsets.get(HASH_PLAYTIME)) : 0;
        rupees = readI32(buf, inlineOffset("PlayerStatus.CurrentRupee"));
        maxLifeQuarter = readI32(buf, inlineOffset("PlayerStatus.MaxLife"));
        hasLife = hasName("PlayerStatus.Life");
        lifeQuarter = hasLife ? readI32(buf, inlineOffset("PlayerStatus.Life")) : maxLifeQuarter;
        maxStaminaBits = readI32(buf, inlineOffset("PlayerStatus.MaxStamina"));
        maxEnergy = hasName("PlayerStatus.MaxEnergy") ? Float.intBitsToFloat(readI32(buf, inlineOffset("PlayerStatus.MaxEnergy"))) : 3000f;
        ponyPoints = hasName("HorseInnMemberPoint") ? readI32(buf, inlineOffset("HorseInnMemberPoint")) : 0;
        parasailPatternHash = hasName("PlayerStatus.ParasailPattern")
                ? readI32(buf, inlineOffset("PlayerStatus.ParasailPattern"))
                : TotkMurmur3.hash32("Default");

        weaponPouchSize = readArrayInt("Pouch.Weapon.ValidNum", 0);
        bowPouchSize = readArrayInt("Pouch.Bow.ValidNum", 0);
        shieldPouchSize = readArrayInt("Pouch.Shield.ValidNum", 0);

        weaponEquipIndex = hasName("Pouch.Weapon.EquipIndex") ? readArrayInt("Pouch.Weapon.EquipIndex", 0) : -1;
        bowEquipIndex = hasName("Pouch.Bow.EquipIndex") ? readArrayInt("Pouch.Bow.EquipIndex", 0) : -1;
        shieldEquipIndex = hasName("Pouch.Shield.EquipIndex") ? readArrayInt("Pouch.Shield.EquipIndex", 0) : -1;
        armorHeadEquipIndex = hasName("Pouch.Armor.EquipIndexes.Head") ? readArrayInt("Pouch.Armor.EquipIndexes.Head", 0) : -1;
        armorUpperEquipIndex = hasName("Pouch.Armor.EquipIndexes.Upper") ? readArrayInt("Pouch.Armor.EquipIndexes.Upper", 0) : -1;
        armorBottomEquipIndex = hasName("Pouch.Armor.EquipIndexes.Bottom") ? readArrayInt("Pouch.Armor.EquipIndexes.Bottom", 0) : -1;

        weaponArrayCap = readEquipment("weapons", "Pouch.Weapon.Content.", true, true, weapons);
        bowArrayCap = readEquipment("bows", "Pouch.Bow.Content.", false, false, bows);
        shieldArrayCap = readEquipment("shields", "Pouch.Shield.Content.", true, false, shields);
        armorArrayCap = readArmors();
        arrowArrayCap = readSimpleItems("arrows", "Pouch.Arrow.Content.", false, false, arrows);
        materialArrayCap = readSimpleItems("materials", "Pouch.Material.Content.", true, true, materials);
        deviceArrayCap = readSimpleItems("devices", "Pouch.SpecialParts.Content.", false, true, devices);
        keyArrayCap = readSimpleItems("key", "Pouch.KeyItem.Content.", false, false, keyItems);
        foodArrayCap = readFood();
    }

    private int readEquipment(String cat, String prefix, boolean fusable, boolean hasExtraRecord, List<EquipmentEntry> out) {
        out.clear();
        int cap = arrayLen(prefix + "Name");
        for (int i = 0; i < cap; i++) {
            String id = readArrayString64(prefix + "Name", i);
            if (id.isEmpty()) break;
            int dur = readArrayInt(prefix + "Life", i);
            int mod = readArrayInt(prefix + "Effect.Type", i);
            int modVal = readArrayInt(prefix + "Effect.Value", i);
            EquipmentEntry e = new EquipmentEntry(cat, id, dur, mod, modVal);
            if (fusable) {
                e.fuseId = readArrayString64(prefix + "Combined.Name", i);
                e.fuseDurability = readArrayInt(prefix + "Combined.Life", i);
                e.extraDurability = readArrayInt(prefix + "ExtraLife", i);
                if (hasExtraRecord) {
                    e.recordExtraDurability = readArrayInt(prefix + "RecordExtraLife", i);
                }
            }
            out.add(e);
        }
        return cap;
    }

    private int readArmors() {
        armors.clear();
        int cap = arrayLen("Pouch.Armor.Content.Name");
        for (int i = 0; i < cap; i++) {
            String id = readArrayString64("Pouch.Armor.Content.Name", i);
            if (id.isEmpty()) break;
            int dye = readArrayInt("Pouch.Armor.Content.ColorVariation", i);
            armors.add(new ArmorEntry(id, dye));
        }
        return cap;
    }

    private int readSimpleItems(String cat, String prefix, boolean hasGetOrder, boolean hasUseOrder, List<ItemEntry> out) {
        out.clear();
        int cap = arrayLen(prefix + "Name");
        for (int i = 0; i < cap; i++) {
            String id = readArrayString64(prefix + "Name", i);
            if (id.isEmpty()) break;
            int qty = readArrayInt(prefix + "StockNum", i);
            ItemEntry it = new ItemEntry(cat, id, qty);
            if (hasGetOrder) it.getOrder = readArrayInt(prefix + "GetOrder", i);
            if (hasUseOrder) it.useOrder = readArrayInt(prefix + "UseOrder", i);
            out.add(it);
        }
        return cap;
    }

    private int readFood() {
        food.clear();
        int cap = arrayLen("Pouch.Food.Content.Name");
        for (int i = 0; i < cap; i++) {
            String id = readArrayString64("Pouch.Food.Content.Name", i);
            if (id.isEmpty()) break;
            ItemEntry it = new ItemEntry("food", id, readArrayInt("Pouch.Food.Content.StockNum", i));
            it.heartsHeal = readArrayInt("Pouch.Food.Content.LifeRecover", i);
            it.effectHash = readArrayInt("Pouch.Food.Content.Effect.Type", i);
            it.effectMultiplier = readArrayInt("Pouch.Food.Content.Effect.Level", i);
            it.effectTime = readArrayInt("Pouch.Food.Content.Effect.Time", i);
            it.price = readArrayInt("Pouch.Food.Content.Price", i);
            for (int r = 0; r < 5; r++) {
                it.recipe[r] = readArrayString64("Pouch.Food.Content.MaterialName", i * 5 + r);
            }
            food.add(it);
        }
        return cap;
    }

    // ---- Helper actions matching zelda-totk ----

    public int arrowCount() {
        int sum = 0;
        for (ItemEntry e : arrows) if ("NormalArrow".equals(e.id) || arrows.size() == 1) sum += Math.max(0, e.quantity);
        return sum;
    }

    public void setArrowCount(int qty) {
        int q = Math.max(0, Math.min(999, qty));
        ItemEntry normal = null;
        for (ItemEntry e : arrows) {
            if ("NormalArrow".equals(e.id)) { normal = e; break; }
        }
        if (normal == null) {
            if (q > 0 && arrows.size() < arrowArrayCap) {
                arrows.add(new ItemEntry("arrows", "NormalArrow", q));
            }
        } else {
            normal.quantity = q;
        }
    }

    public boolean removeAt(String category, int index) {
        switch (category) {
            case "weapons":
                if (index < 0 || index >= weapons.size()) return false;
                weapons.remove(index);
                weaponEquipIndex = adjustEquipIndex(weaponEquipIndex, index);
                return true;
            case "bows":
                if (index < 0 || index >= bows.size()) return false;
                bows.remove(index);
                bowEquipIndex = adjustEquipIndex(bowEquipIndex, index);
                return true;
            case "shields":
                if (index < 0 || index >= shields.size()) return false;
                shields.remove(index);
                shieldEquipIndex = adjustEquipIndex(shieldEquipIndex, index);
                return true;
            case "armors":
                if (index < 0 || index >= armors.size()) return false;
                armors.remove(index);
                armorHeadEquipIndex = adjustEquipIndex(armorHeadEquipIndex, index);
                armorUpperEquipIndex = adjustEquipIndex(armorUpperEquipIndex, index);
                armorBottomEquipIndex = adjustEquipIndex(armorBottomEquipIndex, index);
                return true;
            case "materials":
                if (index < 0 || index >= materials.size()) return false;
                materials.remove(index);
                return true;
            case "devices":
                if (index < 0 || index >= devices.size()) return false;
                devices.remove(index);
                return true;
            case "food":
                if (index < 0 || index >= food.size()) return false;
                food.remove(index);
                return true;
            case "key":
                if (index < 0 || index >= keyItems.size()) return false;
                keyItems.remove(index);
                return true;
            default:
                return false;
        }
    }

    private static int adjustEquipIndex(int eq, int removed) {
        if (eq == removed) return -1;
        if (eq > removed) return eq - 1;
        return eq;
    }

    public int maxEquipmentDurability(TotkCatalog cat, EquipmentEntry e) {
        int base = cat.defaultDurabilityOf(e.category, e.id);
        int dup = TotkMurmur3.hash32("DurabilityUp");
        int dupPlus = TotkMurmur3.hash32("DurabilityUpPlus");
        if (e.modifierHash == dup || e.modifierHash == dupPlus) {
            long sum = (long) base + e.modifierValue;
            return sum > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) Math.max(1, sum);
        }
        return base;
    }

    public void restoreDurability(TotkCatalog cat, EquipmentEntry e) {
        e.durability = maxEquipmentDurability(cat, e);
        if ("weapons".equals(e.category)) {
            if (e.fuseId != null && !e.fuseId.isEmpty()) {
                int f = cat.fuseDurabilityOf(e.id);
                e.extraDurability = f;
                e.recordExtraDurability = f;
            } else {
                e.recordExtraDurability = -1;
                e.extraDurability = 0;
            }
        }
        if (("weapons".equals(e.category) || "shields".equals(e.category)) && e.fuseId != null && !e.fuseId.isEmpty()) {
            Integer fd = cat.defaultDurability.get(e.fuseId);
            if (fd != null) e.fuseDurability = fd;
        }
    }

    public void setInfiniteDurability(TotkCatalog cat, EquipmentEntry e) {
        e.modifierHash = TotkMurmur3.hash32("DurabilityUpPlus");
        e.modifierValue = INFINITE_DURABILITY_VALUE;
        restoreDurability(cat, e);
    }

    public boolean restoreDecay(TotkCatalog cat, EquipmentEntry e) {
        if (!"weapons".equals(e.category)) return false;
        boolean changed = false;
        String p = cat.pristineOf(e.id);
        if (p != null && !p.isEmpty()) { e.id = p; changed = true; }
        if (e.fuseId != null && !e.fuseId.isEmpty()) {
            String fp = cat.pristineOf(e.fuseId);
            if (fp != null && !fp.isEmpty()) { e.fuseId = fp; changed = true; }
        }
        return changed;
    }

    public void fixItemAvailabilityFlag(String category, String id) {
        if (!"key".equals(category) || id == null) return;
        if (id.startsWith("Obj_SubstituteCloth_")) {
            String pat = id.replace("Obj_SubstituteCloth_", "Pattern").replace("PatternDefault", "Default");
            setBoolIfExists("OwnedParasailPattern." + pat, true);
        } else if (id.startsWith("GameRomHorseReins_")) {
            setBoolIfExists("OwnedCustomizableHorseTack_Reins." + id, true);
        } else if (id.startsWith("GameRomHorseSaddle_")) {
            setBoolIfExists("OwnedCustomizableHorseTack_Saddle." + id, true);
        } else if ("Obj_Camera".equals(id)) {
            setBoolIfExists("IsGet.Obj_Camera", true);
            setBoolIfExists("IsGetAnyway.Obj_Camera", true);
        } else if ("Obj_WarpDLC".equals(id)) {
            setBoolIfExists("IsGet.Obj_WarpDLC", true);
            setBoolIfExists("IsGetAnyway.Obj_WarpDLC", true);
            setBoolIfExists("IsGet.Obj_Warp", true);
            setBoolIfExists("IsGetAnyway.Obj_Warp", true);
        }
    }

    private void setBoolIfExists(String name, boolean val) {
        int h = TotkMurmur3.hash32(name);
        Integer off = hashValueOffsets.get(h);
        if (off != null) writeI32(buf, off, val ? 1 : 0);
    }

    // ---- Serialization back to bytes ----

    public byte[] serialize() {
        int clampedRupees = Math.max(0, Math.min(999999, rupees));
        int clampedMaxLife = Math.max(4, Math.min(160, maxLifeQuarter));
        int clampedLife = Math.max(1, Math.min(clampedMaxLife, lifeQuarter));
        writeI32(buf, inlineOffset("PlayerStatus.CurrentRupee"), clampedRupees);
        writeI32(buf, inlineOffset("PlayerStatus.MaxLife"), clampedMaxLife);
        if (hasLife) writeI32(buf, inlineOffset("PlayerStatus.Life"), clampedLife);
        writeI32(buf, inlineOffset("PlayerStatus.MaxStamina"), maxStaminaBits);
        if (hasName("PlayerStatus.MaxEnergy")) {
            float e = Math.max(3000f, Math.min(48000f, maxEnergy));
            writeI32(buf, inlineOffset("PlayerStatus.MaxEnergy"), Float.floatToRawIntBits(e));
        }
        if (hasName("HorseInnMemberPoint")) {
            writeI32(buf, inlineOffset("HorseInnMemberPoint"), Math.max(0, Math.min(999999, ponyPoints)));
        }
        if (hasName("PlayerStatus.ParasailPattern")) {
            writeI32(buf, inlineOffset("PlayerStatus.ParasailPattern"), parasailPatternHash);
        }

        // Ensure ValidNum covers at least the equipped pouch size when items were added (up to normal cap or current size)
        int wValid = Math.max(weaponPouchSize, Math.min(weaponArrayCap, weapons.size()));
        int bValid = Math.max(bowPouchSize, Math.min(bowArrayCap, bows.size()));
        int sValid = Math.max(shieldPouchSize, Math.min(shieldArrayCap, shields.size()));
        writeArrayInt("Pouch.Weapon.ValidNum", 0, Math.max(1, Math.min(weaponArrayCap, wValid)));
        writeArrayInt("Pouch.Bow.ValidNum", 0, Math.max(1, Math.min(bowArrayCap, bValid)));
        writeArrayInt("Pouch.Shield.ValidNum", 0, Math.max(1, Math.min(shieldArrayCap, sValid)));

        if (hasName("Pouch.Weapon.EquipIndex")) writeArrayInt("Pouch.Weapon.EquipIndex", 0, weaponEquipIndex < weapons.size() ? weaponEquipIndex : -1);
        if (hasName("Pouch.Bow.EquipIndex")) writeArrayInt("Pouch.Bow.EquipIndex", 0, bowEquipIndex < bows.size() ? bowEquipIndex : -1);
        if (hasName("Pouch.Shield.EquipIndex")) writeArrayInt("Pouch.Shield.EquipIndex", 0, shieldEquipIndex < shields.size() ? shieldEquipIndex : -1);
        if (hasName("Pouch.Armor.EquipIndexes.Head")) writeArrayInt("Pouch.Armor.EquipIndexes.Head", 0, armorHeadEquipIndex < armors.size() ? armorHeadEquipIndex : -1);
        if (hasName("Pouch.Armor.EquipIndexes.Upper")) writeArrayInt("Pouch.Armor.EquipIndexes.Upper", 0, armorUpperEquipIndex < armors.size() ? armorUpperEquipIndex : -1);
        if (hasName("Pouch.Armor.EquipIndexes.Bottom")) writeArrayInt("Pouch.Armor.EquipIndexes.Bottom", 0, armorBottomEquipIndex < armors.size() ? armorBottomEquipIndex : -1);

        if (hasName("Pouch.Arrow.EquipIndex")) {
            int arrowEq = readArrayInt("Pouch.Arrow.EquipIndex", 0);
            if (!arrows.isEmpty() && arrowEq == -1 && arrows.get(0).quantity > 0) {
                writeArrayInt("Pouch.Arrow.EquipIndex", 0, 0);
            } else if (arrows.isEmpty()) {
                writeArrayInt("Pouch.Arrow.EquipIndex", 0, -1);
            }
        }

        writeEquipment("Pouch.Weapon.Content.", true, true, weapons, weaponArrayCap);
        writeEquipment("Pouch.Bow.Content.", false, false, bows, bowArrayCap);
        writeEquipment("Pouch.Shield.Content.", true, false, shields, shieldArrayCap);
        writeArmors();
        writeSimpleItems("Pouch.Arrow.Content.", false, false, arrows, arrowArrayCap);
        writeSimpleItems("Pouch.Material.Content.", true, true, materials, materialArrayCap);
        writeSimpleItems("Pouch.SpecialParts.Content.", false, true, devices, deviceArrayCap);
        writeSimpleItems("Pouch.KeyItem.Content.", false, false, keyItems, keyArrayCap);
        writeFood();

        for (ItemEntry k : keyItems) fixItemAvailabilityFlag("key", k.id);

        return Arrays.copyOf(buf, buf.length);
    }

    private void writeEquipment(String prefix, boolean fusable, boolean hasExtraRecord, List<EquipmentEntry> items, int cap) {
        int n = Math.min(items.size(), cap);
        for (int i = 0; i < n; i++) {
            EquipmentEntry e = items.get(i);
            writeArrayString64(prefix + "Name", i, e.id);
            writeArrayInt(prefix + "Life", i, e.durability);
            writeArrayInt(prefix + "Effect.Type", i, e.modifierHash);
            writeArrayInt(prefix + "Effect.Value", i, e.modifierValue);
            if (fusable) {
                writeArrayString64(prefix + "Combined.Name", i, e.fuseId);
                writeArrayInt(prefix + "Combined.Life", i, e.fuseDurability);
                writeArrayInt(prefix + "ExtraLife", i, e.extraDurability);
                if (hasExtraRecord) writeArrayInt(prefix + "RecordExtraLife", i, e.recordExtraDurability);
            }
        }
        for (int i = n; i < cap; i++) {
            writeArrayString64(prefix + "Name", i, "");
        }
    }

    private void writeArmors() {
        int n = Math.min(armors.size(), armorArrayCap);
        for (int i = 0; i < n; i++) {
            ArmorEntry a = armors.get(i);
            writeArrayString64("Pouch.Armor.Content.Name", i, a.id);
            writeArrayInt("Pouch.Armor.Content.ColorVariation", i, a.dyeColorHash);
        }
        for (int i = n; i < armorArrayCap; i++) {
            writeArrayString64("Pouch.Armor.Content.Name", i, "");
        }
    }

    private void writeSimpleItems(String prefix, boolean hasGetOrder, boolean hasUseOrder, List<ItemEntry> items, int cap) {
        int n = Math.min(items.size(), cap);
        for (int i = 0; i < n; i++) {
            ItemEntry it = items.get(i);
            writeArrayString64(prefix + "Name", i, it.id);
            writeArrayInt(prefix + "StockNum", i, it.quantity);
            if (hasGetOrder) writeArrayInt(prefix + "GetOrder", i, it.getOrder);
            if (hasUseOrder) writeArrayInt(prefix + "UseOrder", i, it.useOrder);
        }
        for (int i = n; i < cap; i++) {
            writeArrayString64(prefix + "Name", i, "");
        }
    }

    private void writeFood() {
        int n = Math.min(food.size(), foodArrayCap);
        for (int i = 0; i < n; i++) {
            ItemEntry it = food.get(i);
            writeArrayString64("Pouch.Food.Content.Name", i, it.id);
            writeArrayInt("Pouch.Food.Content.StockNum", i, it.quantity);
            writeArrayInt("Pouch.Food.Content.LifeRecover", i, it.heartsHeal);
            writeArrayInt("Pouch.Food.Content.Effect.Type", i, it.effectHash);
            writeArrayInt("Pouch.Food.Content.Effect.Level", i, it.effectMultiplier);
            writeArrayInt("Pouch.Food.Content.Effect.Time", i, it.effectTime);
            writeArrayInt("Pouch.Food.Content.Price", i, it.price);
            for (int r = 0; r < 5; r++) {
                writeArrayString64("Pouch.Food.Content.MaterialName", i * 5 + r, it.recipe[r]);
            }
        }
        for (int i = n; i < foodArrayCap; i++) {
            writeArrayString64("Pouch.Food.Content.Name", i, "");
        }
    }

    // ---- Low-level LE binary accessors ----

    private int arrayLen(String name) {
        int ptr = ptrOffset(name);
        if (ptr < 0 || ptr + 4 > buf.length) return 0;
        int len = readI32(buf, ptr);
        return Math.max(0, len);
    }

    private int readArrayInt(String name, int index) {
        int ptr = ptrOffset(name);
        int off = ptr + 4 + index * 4;
        if (ptr < 0 || off < 0 || off + 4 > buf.length) return 0;
        return readI32(buf, off);
    }

    private void writeArrayInt(String name, int index, int value) {
        int ptr = ptrOffset(name);
        int off = ptr + 4 + index * 4;
        if (ptr < 0 || off < 0 || off + 4 > buf.length) return;
        writeI32(buf, off, value);
    }

    private String readArrayString64(String name, int index) {
        int ptr = ptrOffset(name);
        int off = ptr + 4 + index * 0x40;
        if (ptr < 0 || off < 0 || off + 0x40 > buf.length) return "";
        int end = off;
        int max = off + 0x40;
        while (end < max && buf[end] != 0) end++;
        return new String(buf, off, end - off, StandardCharsets.UTF_8);
    }

    private void writeArrayString64(String name, int index, String value) {
        int ptr = ptrOffset(name);
        int off = ptr + 4 + index * 0x40;
        if (ptr < 0 || off < 0 || off + 0x40 > buf.length) return;
        Arrays.fill(buf, off, off + 0x40, (byte) 0);
        if (value == null || value.isEmpty()) return;
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        int n = Math.min(bytes.length, 0x3f);
        System.arraycopy(bytes, 0, buf, off, n);
    }

    private static int readI32(byte[] b, int off) {
        return (b[off] & 0xff)
                | ((b[off + 1] & 0xff) << 8)
                | ((b[off + 2] & 0xff) << 16)
                | ((b[off + 3] & 0xff) << 24);
    }

    private static void writeI32(byte[] b, int off, int val) {
        b[off] = (byte) (val & 0xff);
        b[off + 1] = (byte) ((val >>> 8) & 0xff);
        b[off + 2] = (byte) ((val >>> 16) & 0xff);
        b[off + 3] = (byte) ((val >>> 24) & 0xff);
    }
}
