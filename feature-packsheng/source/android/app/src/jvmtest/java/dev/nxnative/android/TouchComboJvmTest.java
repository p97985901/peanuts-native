package dev.nxnative.android;

import java.util.ArrayList;
import java.util.List;

/** TouchCombo's stored simultaneous button chords, slot reuse and malformed-input handling. */
public final class TouchComboJvmTest {
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    public static void main(String[] args) {
        long zlX = (1L << 2) | (1L << 8);
        check(TouchCombo.validMask(zlX), "ZL + X is a valid chord");
        check(!TouchCombo.validMask(1L) && !TouchCombo.validMask(0) && !TouchCombo.validMask(1L << 20), "one key, empty, and non-pad bits are rejected");
        check(TouchCombo.buttonNames(zlX).equals("X+ZL"), TouchCombo.buttonNames(zlX));
        check(TouchCombo.mask(new boolean[] {true, false, true}) == 5, "selected checkboxes become a button bit mask");

        List<TouchCombo.Combo> combos = new ArrayList<>();
        combos.add(new TouchCombo.Combo(5, zlX, "火龙头"));
        combos.add(new TouchCombo.Combo(1, (1L << 13) | (1L << 1), "上+B"));
        check(TouchCombo.firstFreeSlot(combos) == 0, "lowest available stable slot");
        String encoded = TouchCombo.encode(combos);
        List<TouchCombo.Combo> decoded = TouchCombo.parse(encoded);
        check(decoded.size() == 2 && decoded.get(0).slot == 1 && decoded.get(1).slot == 5, "slots sort deterministically");
        check(decoded.get(1).buttons == zlX && decoded.get(1).name.equals("火龙头"), "Unicode names and masks round-trip");
        check(TouchCombo.encode(decoded).equals(encoded), "canonical round-trip");

        List<TouchCombo.Combo> damaged = TouchCombo.parse("v1;0,1,A;0,100000,QQ;9,3,QQ;2,102,%%%;3,102,5LiA6bq7;3,102,WA");
        check(damaged.size() == 1 && damaged.get(0).slot == 3, "bad mask, out-of-range slot, bad encoding and duplicate slot are skipped");
        List<TouchCombo.Combo> full = new ArrayList<>();
        for (int i = 0; i < TouchCombo.MAX; i++) full.add(new TouchCombo.Combo(i, 3, "C" + i));
        check(TouchCombo.firstFreeSlot(full) == -1, "eight shortcuts fill all slots");
        check(TouchCombo.parse(null).isEmpty() && TouchCombo.parse("future;0,3,QQ").isEmpty(), "unknown and absent versions fail closed");
        check(new TouchCombo.Combo(0, 3, "名字太长的一串").name.codePointCount(0, new TouchCombo.Combo(0, 3, "名字太长的一串").name.length()) == 6,
                "on-screen labels are bounded");
        System.out.println("ok");
    }
}
