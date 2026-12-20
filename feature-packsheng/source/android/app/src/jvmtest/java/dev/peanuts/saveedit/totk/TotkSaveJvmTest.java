package dev.peanuts.saveedit.totk;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

/**
 * Pure-JVM tests for TotkMurmur3, TotkCatalog, TotkCaption, and TotkSave.
 * Prints "PASS <n> checks".
 */
public final class TotkSaveJvmTest {
    private static int checks;

    private static void check(boolean ok, String msg) {
        checks++;
        if (!ok) throw new AssertionError(msg);
    }

    public static void main(String[] args) throws Exception {
        String repoRoot = args.length > 0 ? args[0] : new File(".").getAbsolutePath();
        testMurmur3();
        TotkCatalog cat = testCatalog(new File(repoRoot, "android/app/src/peanuts/assets/totk/totk_data.tsv"));
        testCaptionScanner();
        testSaveRoundTripAndEdits(cat);
        System.out.println("PASS " + checks + " checks");
    }

    private static void testMurmur3() {
        check(TotkMurmur3.hash32("PlayerStatus.Life") == 0x31ab5580, "PlayerStatus.Life hash");
        check(TotkMurmur3.hash32("PlayerStatus.MaxLife") == 0xfbe01da1, "PlayerStatus.MaxLife hash");
        check(TotkMurmur3.hash32("PlayerStatus.CurrentRupee") == 0xa77921d7, "CurrentRupee hash");
        check(TotkMurmur3.hash32("PlayerStatus.MaxStamina") == 0xf9212c74, "MaxStamina hash");
        check(TotkMurmur3.hash32("PlayerStatus.MaxEnergy") == 0xafd01d68, "MaxEnergy hash");
        check(TotkMurmur3.hash32("PlayerStatus.ParasailPattern") == 0x01d063db, "ParasailPattern hash");
        check(TotkMurmur3.hash32("None") == 0xb6eede09, "None hash");
    }

    private static TotkCatalog testCatalog(File tsv) throws Exception {
        check(tsv.isFile(), "totk_data.tsv exists: " + tsv);
        TotkCatalog cat;
        try (InputStream in = new FileInputStream(tsv)) {
            cat = TotkCatalog.load(in);
        }
        check(cat.availableIds("weapons").size() >= 120, "weapons >= 120");
        check(cat.availableIds("bows").size() >= 30, "bows >= 30");
        check(cat.availableIds("shields").size() >= 40, "shields >= 40");
        check(cat.availableIds("armors").size() >= 500, "armors >= 500");
        check(cat.availableIds("materials").size() >= 300, "materials >= 300");
        check(cat.availableIds("food").size() >= 200, "food >= 200");
        check(cat.availableIds("devices").size() >= 25, "devices >= 25");
        check(cat.availableIds("key").size() >= 100, "key >= 100");
        check(cat.fusableItems.size() >= 900, "fusable items >= 900");
        check("大师之剑".equals(cat.nameOf("Weapon_Sword_070")), "Master Sword Simplified Chinese: " + cat.nameOf("Weapon_Sword_070"));
        check("苹果".equals(cat.nameOf("Item_Fruit_A")), "Apple Simplified Chinese: " + cat.nameOf("Item_Fruit_A"));
        check("Weapon_Sword_001".equals(cat.pristineOf("Weapon_Sword_106")), "Decayed Traveler's Sword -> Weapon_Sword_001");
        check(cat.armorInfo.containsKey("Armor_001_Head"), "Hylian Hood armor info");
        check(cat.isKeyCountable("Obj_KorokNuts"), "Korok seed is countable");
        check(!cat.isKeyCountable("Obj_DRStone_Get"), "Purah Pad is not countable");
        check(cat.availableIds("key").stream().noneMatch(id -> id.contains("[03-48]")), "No JS comment trap key item");
        return cat;
    }

    private static void testCaptionScanner() throws Exception {
        File root = Files.createTempDirectory("totk_caption_test").toFile();
        try {
            byte[] jpeg = new byte[] {(byte) 0xff, (byte) 0xd8, 1, 2, 3, (byte) 0xff, (byte) 0xd9};
            writeCaption(new File(root, "slot_00"), 2024, 5, 1, 10, 0, false, jpeg, 2307656);
            writeCaption(new File(root, "slot_03"), 2026, 12, 2, 19, 30, true, jpeg, 2307856);
            List<TotkCaption> list = TotkCaption.scanSlots(root);
            check(list.size() == 2, "scanned 2 slots");
            check("slot_03".equals(list.get(0).slotName), "newest slot first");
            check(list.get(0).isAutosave, "slot_03 autosave");
            check(Arrays.equals(list.get(0).jpegBytes, jpeg), "jpeg payload extracted");
            check("2026-12-02 19:30".equals(list.get(0).formattedDate()), "formatted date");
        } finally {
            deleteTree(root);
        }
    }

    private static void testSaveRoundTripAndEdits(TotkCatalog cat) throws Exception {
        byte[] raw = buildSyntheticProgressSave();
        TotkSave s1 = TotkSave.parse(raw);
        check("v1.1/1.2".equals(s1.versionLabel), "detected version: " + s1.versionLabel);
        check(s1.rupees == 1234, "initial rupees");
        check(s1.lifeQuarter == 40, "initial life");
        check(s1.maxLifeQuarter == 60, "initial maxLife");
        check(s1.maxStaminaBits == 1157234688, "initial stamina 2 wheels");
        check(s1.arrowCount() == 88, "initial arrows");
        check(s1.weapons.size() == 1 && "Weapon_Sword_106".equals(s1.weapons.get(0).id), "initial weapon");
        check(s1.weaponPouchSize == 1, "initial weapon pouch validNum");

        // Unmodified serialize must be byte-for-byte identical
        byte[] unchanged = s1.serialize();
        check(Arrays.equals(raw, unchanged), "byte-identical round-trip when unmodified");

        // Perform comprehensive edits
        s1.rupees = 999999;
        s1.lifeQuarter = 160;
        s1.maxLifeQuarter = 160;
        s1.maxStaminaBits = TotkSave.INFINITE_STAMINA_BITS;
        s1.setArrowCount(999);
        s1.maxEnergy = 48000f;
        s1.ponyPoints = 777;

        // Restore decay + infinite durability on weapon[0], and add a 2nd weapon beyond initial ValidNum=1
        check(s1.restoreDecay(cat, s1.weapons.get(0)), "restoreDecay succeeds");
        s1.setInfiniteDurability(cat, s1.weapons.get(0));
        TotkSave.EquipmentEntry w2 = new TotkSave.EquipmentEntry("weapons", "Weapon_Sword_070", 40, TotkMurmur3.hash32("None"), 0);
        w2.fuseId = "Item_Ore_A";
        w2.fuseDurability = 25;
        w2.extraDurability = 25;
        w2.recordExtraDurability = 25;
        s1.weapons.add(w2);
        s1.weaponPouchSize = 2;

        // Add armor + dye, material, device, food, countable key
        s1.armors.add(new TotkSave.ArmorEntry("Armor_001_Head", TotkMurmur3.hash32("Red")));
        TotkSave.ItemEntry mat = new TotkSave.ItemEntry("materials", "Item_Fruit_A", 250);
        s1.materials.add(mat);

        TotkSave.ItemEntry dev = new TotkSave.ItemEntry("devices", "SpObj_Rocket_Capsule_A_01", 99);
        s1.devices.add(dev);

        TotkSave.ItemEntry fd0 = new TotkSave.ItemEntry("food", "Item_Cook_A_01", 2);
        fd0.heartsHeal = 20;
        fd0.effectHash = TotkMurmur3.hash32("AttackUp");
        fd0.effectMultiplier = 3;
        fd0.effectTime = 1800;
        fd0.recipe[0] = "Item_Fruit_A";
        s1.food.add(fd0);

        s1.keyItems.add(new TotkSave.ItemEntry("key", "Obj_KorokNuts", 500));
        s1.keyItems.add(new TotkSave.ItemEntry("key", "Obj_Camera", -1));

        byte[] modified = s1.serialize();
        check(modified.length == raw.length, "file size unchanged");

        TotkSave s2 = TotkSave.parse(modified);
        check(s2.rupees == 999999, "edited rupees persisted");
        check(s2.lifeQuarter == 160 && s2.maxLifeQuarter == 160, "edited hearts persisted");
        check(s2.maxStaminaBits == TotkSave.INFINITE_STAMINA_BITS, "edited stamina persisted");
        check(s2.arrowCount() == 999, "edited arrows persisted");
        check(Math.round(s2.maxEnergy) == 48000, "edited energy persisted");
        check(s2.ponyPoints == 777, "edited pony points persisted");
        check(s2.weapons.size() == 2 && s2.weaponPouchSize == 2, "2 weapons & expanded ValidNum persisted");
        check("Weapon_Sword_001".equals(s2.weapons.get(0).id), "pristine weapon persisted");
        check(s2.weapons.get(0).modifierValue == TotkSave.INFINITE_DURABILITY_VALUE, "infinite durability persisted");
        check("Item_Ore_A".equals(s2.weapons.get(1).fuseId), "fuse ID persisted");
        check(s2.armors.size() == 1 && s2.armors.get(0).dyeColorHash == TotkMurmur3.hash32("Red"), "armor + dye persisted");
        check(s2.materials.size() == 1 && s2.materials.get(0).quantity == 250, "material persisted");
        check(s2.devices.size() == 1 && s2.devices.get(0).quantity == 99, "device persisted");
        check(s2.food.size() == 1 && "Item_Fruit_A".equals(s2.food.get(0).recipe[0]), "food recipe persisted");
        check(s2.keyItems.size() == 2 && s2.keyItems.get(0).quantity == 500, "key item count persisted");

        // Test deletion shifts equip index properly
        s2.weaponEquipIndex = 1;
        check(s2.removeAt("weapons", 0), "remove weapon 0");
        check(s2.weaponEquipIndex == 0, "equip index decremented cleanly");
        check("Weapon_Sword_070".equals(s2.weapons.get(0).id), "remaining weapon is Master Sword");

        // Verify sentinel bit untouched and Obj_Camera IsGet flag was flipped by fixItemAvailabilityFlag
        ByteBuffer checkBuf = ByteBuffer.wrap(modified).order(ByteOrder.LITTLE_ENDIAN);
        check(checkBuf.getInt(raw.length - 4) == 0x5A5A5A5A, "trailing sentinel untouched");
        check(checkBuf.getInt(0x6c) == 1 && checkBuf.getInt(0x74) == 1, "Obj_Camera IsGet flags unlocked");
    }

    private static void writeCaption(File slotDir, int y, int m, int d, int h, int min, boolean auto, byte[] jpeg, int progressSize) throws Exception {
        slotDir.mkdirs();
        byte[] cap = new byte[512];
        ByteBuffer bb = ByteBuffer.wrap(cap).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(0, 0x01020304);
        int off = 0x28;
        int[][] scalars = {
                {0x9811A3F7, y},
                {0xDFD840D3, m},
                {0xBD46F485, d},
                {0x23F3D75E, h},
                {0x27853BF7, min},
                {0x25F03CAA, auto ? 1 : 0},
                {0x63696a32, 0x100},
                {0xa3db7114, 0},
        };
        for (int[] kv : scalars) {
            bb.putInt(off, kv[0]);
            bb.putInt(off + 4, kv[1]);
            off += 8;
        }
        bb.putInt(0x100, jpeg.length);
        System.arraycopy(jpeg, 0, cap, 0x104, jpeg.length);
        Files.write(new File(slotDir, "caption.sav").toPath(), cap);
        Files.write(new File(slotDir, "progress.sav").toPath(), new byte[Math.min(progressSize, 4096)]);
    }

    private static byte[] buildSyntheticProgressSave() {
        // Construct a valid v1.1/1.2 sized progress.sav (2,307,656 bytes) containing real hash table + heap arrays
        byte[] buf = new byte[2307656];
        ByteBuffer bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(0, 0x01020304);
        bb.putInt(4, 0x0047e0f4);
        bb.putInt(8, 0x0003c088);
        bb.putInt(buf.length - 4, 0x5A5A5A5A);

        int[] pos = {0x28};
        int[] heap = {0x50000};

        class Builder {
            void scalar(String key, int val) {
                bb.putInt(pos[0], TotkMurmur3.hash32(key));
                bb.putInt(pos[0] + 4, val);
                pos[0] += 8;
            }

            void scalarHash(int hash, int val) {
                bb.putInt(pos[0], hash);
                bb.putInt(pos[0] + 4, val);
                pos[0] += 8;
            }

            int allocIntArray(int count, int fill) {
                int p = heap[0];
                bb.putInt(p, count);
                for (int i = 0; i < count; i++) bb.putInt(p + 4 + i * 4, fill);
                heap[0] += 4 + count * 4;
                return p;
            }

            int allocString64Array(int count) {
                int p = heap[0];
                bb.putInt(p, count);
                heap[0] += 4 + count * 0x40;
                return p;
            }

            void writeStr64(int base, int idx, String s) {
                byte[] b = s.getBytes(StandardCharsets.UTF_8);
                System.arraycopy(b, 0, buf, base + 4 + idx * 0x40, Math.min(b.length, 0x40));
            }
        }

        Builder b = new Builder();
        b.scalar("PlayerStatus.CurrentRupee", 1234);
        b.scalar("PlayerStatus.Life", 40);
        b.scalar("PlayerStatus.MaxLife", 60);
        b.scalar("PlayerStatus.MaxStamina", 1157234688);
        b.scalar("PlayerStatus.MaxEnergy", Float.floatToRawIntBits(12000f));
        b.scalar("PlayerStatus.ParasailPattern", TotkMurmur3.hash32("Default"));
        b.scalar("HorseInnMemberPoint", 10);
        b.scalarHash(0xe573f564, 3600);
        b.scalar("IsGet.Obj_Camera", 0);
        b.scalar("IsGetAnyway.Obj_Camera", 0);

        int wValid = b.allocIntArray(2, 1);
        b.scalar("Pouch.Weapon.ValidNum", wValid);
        int bValid = b.allocIntArray(2, 1);
        b.scalar("Pouch.Bow.ValidNum", bValid);
        int sValid = b.allocIntArray(2, 1);
        b.scalar("Pouch.Shield.ValidNum", sValid);

        // Weapon pouch (cap 5 for quick synthetic test)
        int wName = b.allocString64Array(5);
        b.writeStr64(wName, 0, "Weapon_Sword_106");
        int wLife = b.allocIntArray(5, 0);
        bb.putInt(wLife + 4, 15);
        int wMod = b.allocIntArray(5, TotkMurmur3.hash32("None"));
        int wModV = b.allocIntArray(5, 0);
        int wFuse = b.allocString64Array(5);
        int wFuseLife = b.allocIntArray(5, 0);
        int wExLife = b.allocIntArray(5, 0);
        int wRecEx = b.allocIntArray(5, -1);
        int wEquip = b.allocIntArray(2, -1);
        bb.putInt(wEquip + 4, 0);
        b.scalar("Pouch.Weapon.Content.Name", wName);
        b.scalar("Pouch.Weapon.Content.Life", wLife);
        b.scalar("Pouch.Weapon.Content.Effect.Type", wMod);
        b.scalar("Pouch.Weapon.Content.Effect.Value", wModV);
        b.scalar("Pouch.Weapon.Content.Combined.Name", wFuse);
        b.scalar("Pouch.Weapon.Content.Combined.Life", wFuseLife);
        b.scalar("Pouch.Weapon.Content.ExtraLife", wExLife);
        b.scalar("Pouch.Weapon.Content.RecordExtraLife", wRecEx);
        b.scalar("Pouch.Weapon.EquipIndex", wEquip);

        // Bow pouch
        b.scalar("Pouch.Bow.Content.Name", b.allocString64Array(5));
        b.scalar("Pouch.Bow.Content.Life", b.allocIntArray(5, 0));
        b.scalar("Pouch.Bow.Content.Effect.Type", b.allocIntArray(5, TotkMurmur3.hash32("None")));
        b.scalar("Pouch.Bow.Content.Effect.Value", b.allocIntArray(5, 0));
        b.scalar("Pouch.Bow.EquipIndex", b.allocIntArray(2, -1));

        // Shield pouch
        b.scalar("Pouch.Shield.Content.Name", b.allocString64Array(5));
        b.scalar("Pouch.Shield.Content.Life", b.allocIntArray(5, 0));
        b.scalar("Pouch.Shield.Content.Effect.Type", b.allocIntArray(5, TotkMurmur3.hash32("None")));
        b.scalar("Pouch.Shield.Content.Effect.Value", b.allocIntArray(5, 0));
        b.scalar("Pouch.Shield.Content.Combined.Name", b.allocString64Array(5));
        b.scalar("Pouch.Shield.Content.Combined.Life", b.allocIntArray(5, 0));
        b.scalar("Pouch.Shield.Content.ExtraLife", b.allocIntArray(5, 0));
        b.scalar("Pouch.Shield.EquipIndex", b.allocIntArray(2, -1));

        // Arrow pouch
        int aName = b.allocString64Array(2);
        b.writeStr64(aName, 0, "NormalArrow");
        int aNum = b.allocIntArray(2, -1);
        bb.putInt(aNum + 4, 88);
        int aEquip = b.allocIntArray(2, -1);
        bb.putInt(aEquip + 4, 0);
        b.scalar("Pouch.Arrow.Content.Name", aName);
        b.scalar("Pouch.Arrow.Content.StockNum", aNum);
        b.scalar("Pouch.Arrow.EquipIndex", aEquip);

        // Armor
        b.scalar("Pouch.Armor.Content.Name", b.allocString64Array(10));
        b.scalar("Pouch.Armor.Content.ColorVariation", b.allocIntArray(10, TotkMurmur3.hash32("None")));
        b.scalar("Pouch.Armor.EquipIndexes.Head", b.allocIntArray(2, -1));
        b.scalar("Pouch.Armor.EquipIndexes.Upper", b.allocIntArray(2, -1));
        b.scalar("Pouch.Armor.EquipIndexes.Bottom", b.allocIntArray(2, -1));

        // Materials
        b.scalar("Pouch.Material.Content.Name", b.allocString64Array(10));
        b.scalar("Pouch.Material.Content.StockNum", b.allocIntArray(10, -1));
        b.scalar("Pouch.Material.Content.GetOrder", b.allocIntArray(10, -1));
        b.scalar("Pouch.Material.Content.UseOrder", b.allocIntArray(10, -1));

        // Devices (SpecialParts)
        b.scalar("Pouch.SpecialParts.Content.Name", b.allocString64Array(10));
        b.scalar("Pouch.SpecialParts.Content.StockNum", b.allocIntArray(10, -1));
        b.scalar("Pouch.SpecialParts.Content.UseOrder", b.allocIntArray(10, -1));

        // Food
        b.scalar("Pouch.Food.Content.Name", b.allocString64Array(5));
        b.scalar("Pouch.Food.Content.StockNum", b.allocIntArray(5, -1));
        b.scalar("Pouch.Food.Content.LifeRecover", b.allocIntArray(5, -1));
        b.scalar("Pouch.Food.Content.Effect.Type", b.allocIntArray(5, TotkMurmur3.hash32("None")));
        b.scalar("Pouch.Food.Content.Effect.Level", b.allocIntArray(5, 0));
        b.scalar("Pouch.Food.Content.Effect.Time", b.allocIntArray(5, 0));
        b.scalar("Pouch.Food.Content.Price", b.allocIntArray(5, 0));
        b.scalar("Pouch.Food.Content.MaterialName", b.allocString64Array(25));

        // Key items
        b.scalar("Pouch.KeyItem.Content.Name", b.allocString64Array(10));
        b.scalar("Pouch.KeyItem.Content.StockNum", b.allocIntArray(10, -1));

        // Sentinel end of hash table
        b.scalarHash(0xa3db7114, 0);
        return buf;
    }

    private static void deleteTree(File f) {
        File[] ch = f.listFiles();
        if (ch != null) for (File c : ch) deleteTree(c);
        f.delete();
    }
}
