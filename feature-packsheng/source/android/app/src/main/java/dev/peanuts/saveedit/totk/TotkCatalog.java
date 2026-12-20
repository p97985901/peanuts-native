package dev.peanuts.saveedit.totk;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Metadata catalog and Simplified Chinese translations for Zelda: Tears of the Kingdom,
 * extracted from marcrobledo/savegame-editors/zelda-totk (MIT). Pure Java, Android-free.
 */
public final class TotkCatalog {

    public static final class Option {
        public final int hash;
        public final String enumName;
        public final String label;

        Option(String enumName, String label) {
            this.enumName = enumName;
            this.hash = TotkMurmur3.hash32(enumName);
            this.label = label;
        }
    }

    public static final class ArmorInfo {
        public final String id;
        public final String baseId;
        public final String upgradeId;
        public final boolean dyeable;

        ArmorInfo(String id, String baseId, String upgradeId, boolean dyeable) {
            this.id = id;
            this.baseId = baseId;
            this.upgradeId = upgradeId == null || upgradeId.isEmpty() ? null : upgradeId;
            this.dyeable = dyeable;
        }
    }

    public final Map<String, String> zhNames = new HashMap<>();
    public final Map<String, String> enNames = new HashMap<>();

    public final List<String> weapons = new ArrayList<>();
    public final List<String> bows = new ArrayList<>();
    public final List<String> shields = new ArrayList<>();
    public final List<String> armors = new ArrayList<>();
    public final List<String> arrows = new ArrayList<>();
    public final List<String> materials = new ArrayList<>();
    public final List<String> food = new ArrayList<>();
    public final List<String> devices = new ArrayList<>();
    public final List<String> keyItems = new ArrayList<>();
    public final List<String> fusableItems = new ArrayList<>();

    public final Map<String, Integer> defaultDurability = new HashMap<>();
    public final Map<String, Integer> fuseDurability = new HashMap<>();
    public final Map<String, String> decayedToPristine = new HashMap<>();
    public final Map<String, ArmorInfo> armorInfo = new HashMap<>();
    public final Map<String, Integer> maxQuantity = new HashMap<>();
    public final Set<String> keyCountable = new HashSet<>();
    public final Map<String, String> zonaiCapsuleMap = new HashMap<>();
    public final Map<String, String> zonaiDeviceToCapsule = new HashMap<>();

    public final Map<String, List<Option>> modifiers = new LinkedHashMap<>();
    public final List<Option> dyeColors = new ArrayList<>();
    public final List<Option> foodEffects = new ArrayList<>();
    public final Set<String> validElixirEffects = new HashSet<>();

    private TotkCatalog() {
        TotkMurmur3.registerEnum("None");
        TotkMurmur3.registerEnum("Default");
        for (int i = 0; i <= 61; i++) {
            TotkMurmur3.registerEnum(String.format(Locale.ROOT, "Pattern%02d", i));
        }
    }

    public static TotkCatalog load(InputStream in) throws IOException {
        TotkCatalog cat = new TotkCatalog();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.isEmpty() || line.charAt(0) == '#') continue;
                String[] c = line.split("\t", -1);
                switch (c[0]) {
                    case "T":
                        if (c.length >= 3) cat.zhNames.put(c[1], c[2]);
                        break;
                    case "E":
                        if (c.length >= 3) cat.enNames.put(c[1], c[2]);
                        break;
                    case "W":
                        if (c.length >= 5) {
                            cat.weapons.add(c[1]);
                            cat.defaultDurability.put(c[1], parseInt(c[2], 70));
                            cat.fuseDurability.put(c[1], parseInt(c[3], 25));
                            if (!c[4].isEmpty()) cat.decayedToPristine.put(c[1], c[4]);
                        }
                        break;
                    case "WD":
                        if (c.length >= 5) {
                            cat.defaultDurability.putIfAbsent(c[1], parseInt(c[2], 70));
                            cat.fuseDurability.putIfAbsent(c[1], parseInt(c[3], 25));
                            if (!c[4].isEmpty()) cat.decayedToPristine.putIfAbsent(c[1], c[4]);
                        }
                        break;
                    case "B":
                        if (c.length >= 3) {
                            cat.bows.add(c[1]);
                            cat.defaultDurability.put(c[1], parseInt(c[2], 30));
                        }
                        break;
                    case "S":
                        if (c.length >= 3) {
                            cat.shields.add(c[1]);
                            cat.defaultDurability.put(c[1], parseInt(c[2], 20));
                        }
                        break;
                    case "F":
                        if (c.length >= 2) cat.fusableItems.add(c[1]);
                        break;
                    case "A":
                        if (c.length >= 5) {
                            cat.armors.add(c[1]);
                            cat.armorInfo.put(c[1], new ArmorInfo(c[1], c[2], c[3], "1".equals(c[4])));
                        }
                        break;
                    case "R":
                        if (c.length >= 2) cat.arrows.add(c[1]);
                        break;
                    case "M":
                        if (c.length >= 2) cat.materials.add(c[1]);
                        break;
                    case "C":
                        if (c.length >= 2) cat.food.add(c[1]);
                        break;
                    case "D":
                        if (c.length >= 2) cat.devices.add(c[1]);
                        break;
                    case "K":
                        if (c.length >= 4) {
                            cat.keyItems.add(c[1]);
                            if ("1".equals(c[2])) cat.keyCountable.add(c[1]);
                            cat.maxQuantity.put(c[1], parseInt(c[3], 999));
                        }
                        break;
                    case "Q":
                        if (c.length >= 3) cat.maxQuantity.put(c[1], parseInt(c[2], 999));
                        break;
                    case "Z":
                        if (c.length >= 3) {
                            cat.zonaiCapsuleMap.put(c[1], c[2]);
                            cat.zonaiDeviceToCapsule.put(c[2], c[1]);
                        }
                        break;
                    case "MOD":
                        if (c.length >= 4) {
                            cat.modifiers.computeIfAbsent(c[1], k -> new ArrayList<>())
                                    .add(new Option(c[2], c[3]));
                        }
                        break;
                    case "DYE":
                        if (c.length >= 3) cat.dyeColors.add(new Option(c[1], c[2]));
                        break;
                    case "FX":
                        if (c.length >= 3) cat.foodEffects.add(new Option(c[1], c[2]));
                        break;
                    case "VELX":
                        if (c.length >= 2) {
                            cat.validElixirEffects.add(c[1]);
                            TotkMurmur3.registerEnum(c[1]);
                        }
                        break;
                    default:
                        break;
                }
            }
        }
        return cat;
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return def; }
    }

    public String nameOf(String id) {
        if (id == null || id.isEmpty()) return "";
        String z = zhNames.get(id);
        if (z != null && !z.isEmpty()) return z;
        // Try zonai device -> capsule name
        String cap = zonaiDeviceToCapsule.get(id);
        if (cap != null) {
            String cz = zhNames.get(cap);
            if (cz != null && !cz.isEmpty()) return cz;
        }
        String en = enNames.get(id);
        if (en != null && !en.isEmpty()) return en;
        return id;
    }

    public int defaultDurabilityOf(String category, String id) {
        Integer v = defaultDurability.get(id);
        if (v != null) return v;
        if ("bows".equals(category)) return 30;
        if ("shields".equals(category)) return 20;
        return 70;
    }

    public int fuseDurabilityOf(String weaponId) {
        Integer v = fuseDurability.get(weaponId);
        return v != null ? v : 25;
    }

    public int maxQuantityOf(String id) {
        Integer v = maxQuantity.get(id);
        return v != null ? v : 999;
    }

    public boolean isKeyCountable(String id) {
        return keyCountable.contains(id);
    }

    public String pristineOf(String id) {
        return decayedToPristine.get(id);
    }

    public List<String> availableIds(String category) {
        switch (category) {
            case "weapons": return weapons;
            case "bows": return bows;
            case "shields": return shields;
            case "armors": return armors;
            case "arrows": return arrows;
            case "materials": return materials;
            case "food": return food;
            case "devices": return devices;
            case "key": return keyItems;
            default: return Collections.emptyList();
        }
    }

    public List<Option> modifiersFor(String category) {
        List<Option> l = modifiers.get(category);
        return l != null ? l : Collections.emptyList();
    }

    public String iconKey(String category, String id, int dyeHash, int foodFxHash, int parasailPatternHash) {
        if (id == null || id.isEmpty()) return "unknown";
        if ("key".equals(category) && "Parasail".equals(id)) {
            String p = TotkMurmur3.reverse(parasailPatternHash);
            if (p != null && !"Default".equals(p)) return "key/Parasail_" + p;
            return "key/Parasail";
        }
        if ("armors".equals(category)) {
            ArmorInfo info = armorInfo.get(id);
            String base = info != null ? info.baseId : id;
            int noneHash = TotkMurmur3.hash32("None");
            String dye = dyeHash != 0 && dyeHash != noneHash ? TotkMurmur3.reverse(dyeHash) : null;
            if (dye != null && !"None".equals(dye)) {
                return "armors/dye/" + base + "_" + dye;
            }
            return "armors/" + base;
        }
        if ("food".equals(category) && "Item_Cook_C_17".equals(id)) {
            String fx = TotkMurmur3.reverse(foodFxHash);
            if (fx != null && validElixirEffects.contains(fx)) {
                return "food/Item_Cook_C_17_" + fx;
            }
        }
        return category + "/" + id;
    }

    /** Icon key lookup for fusable items (which may come from materials, weapons, bows, shields, devices, food). */
    public String fusableIconKey(String fuseId) {
        if (fuseId == null || fuseId.isEmpty()) return null;
        if (materials.contains(fuseId)) return "materials/" + fuseId;
        if (weapons.contains(fuseId)) return "weapons/" + fuseId;
        if (bows.contains(fuseId)) return "bows/" + fuseId;
        if (shields.contains(fuseId)) return "shields/" + fuseId;
        String cap = zonaiDeviceToCapsule.get(fuseId);
        if (cap != null) return "devices/" + cap;
        if (devices.contains(fuseId)) return "devices/" + fuseId;
        if (food.contains(fuseId)) return "food/" + fuseId;
        return "materials/" + fuseId;
    }
}
