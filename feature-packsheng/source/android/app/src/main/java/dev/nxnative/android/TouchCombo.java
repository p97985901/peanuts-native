package dev.nxnative.android;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The on-screen shortcut buttons' simultaneous Switch-button combinations. Kept independent of Android so the codec and its safety checks can run on the JVM alone.
 */
final class TouchCombo {
    private TouchCombo() {}

    static final int MAX = 8;
    static final long BUTTON_MASK = 0xffffL;
    static final String[] BUTTONS = {"A", "B", "X", "Y", "L3", "R3", "L", "R", "ZL", "ZR", "+", "−", "←", "↑", "→", "↓"};
    private static final String VERSION = "v1";
    private static final int MAX_NAME_CODEPOINTS = 6;

    static final class Combo {
        final int slot;
        final long buttons;
        final String name;

        Combo(int slot, long buttons, String name) {
            this.slot = slot;
            this.buttons = buttons;
            this.name = normalizeName(name, buttons);
        }
    }

    static boolean validMask(long buttons) {
        return buttons != 0 && (buttons & ~BUTTON_MASK) == 0 && Long.bitCount(buttons) >= 2;
    }

    static long mask(boolean[] selected) {
        long buttons = 0;
        if (selected == null) return buttons;
        int n = Math.min(selected.length, BUTTONS.length);
        for (int i = 0; i < n; i++) if (selected[i]) buttons |= 1L << i;
        return buttons;
    }

    static int firstFreeSlot(List<Combo> combos) {
        boolean[] used = new boolean[MAX];
        if (combos != null) for (Combo c : combos) if (c != null && c.slot >= 0 && c.slot < MAX) used[c.slot] = true;
        for (int i = 0; i < MAX; i++) if (!used[i]) return i;
        return -1;
    }

    static List<Combo> parse(String encoded) {
        List<Combo> out = new ArrayList<>();
        if (encoded == null || encoded.isEmpty()) return out;
        String[] rows = encoded.split(";", -1);
        if (rows.length == 0 || !VERSION.equals(rows[0])) return out;
        Set<Integer> slots = new HashSet<>();
        for (int i = 1; i < rows.length && out.size() < MAX; i++) {
            String[] fields = rows[i].split(",", 3);
            if (fields.length != 3) continue;
            try {
                int slot = Integer.parseInt(fields[0]);
                long buttons = Long.parseLong(fields[1], 16);
                if (slot < 0 || slot >= MAX || slots.contains(slot) || !validMask(buttons)) continue;
                String name = new String(Base64.getUrlDecoder().decode(fields[2]), StandardCharsets.UTF_8);
                slots.add(slot);
                out.add(new Combo(slot, buttons, name));
            } catch (IllegalArgumentException ignored) {
                // A damaged preference row is skipped; other shortcuts remain usable.
            }
        }
        out.sort(Comparator.comparingInt(c -> c.slot));
        return out;
    }

    static String encode(List<Combo> combos) {
        StringBuilder out = new StringBuilder(VERSION);
        if (combos == null) return out.toString();
        List<Combo> sorted = new ArrayList<>();
        for (Combo c : combos) if (c != null && c.slot >= 0 && c.slot < MAX && validMask(c.buttons)) sorted.add(c);
        sorted.sort(Comparator.comparingInt(c -> c.slot));
        Set<Integer> slots = new HashSet<>();
        int count = 0;
        for (Combo c : sorted) {
            if (count >= MAX || !slots.add(c.slot)) continue;
            String name = normalizeName(c.name, c.buttons);
            String label = Base64.getUrlEncoder().withoutPadding().encodeToString(name.getBytes(StandardCharsets.UTF_8));
            out.append(';').append(c.slot).append(',').append(Long.toHexString(c.buttons)).append(',').append(label);
            count++;
        }
        return out.toString();
    }

    static String buttonNames(long buttons) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < BUTTONS.length; i++) {
            if ((buttons & (1L << i)) == 0) continue;
            if (out.length() > 0) out.append('+');
            out.append(BUTTONS[i]);
        }
        return out.toString();
    }

    private static String normalizeName(String raw, long buttons) {
        String name = raw == null ? "" : raw.replace('\r', ' ').replace('\n', ' ').trim();
        if (name.isEmpty()) name = buttonNames(buttons);
        int count = name.codePointCount(0, name.length());
        if (count > MAX_NAME_CODEPOINTS) name = name.substring(0, name.offsetByCodePoints(0, MAX_NAME_CODEPOINTS));
        return name;
    }
}
