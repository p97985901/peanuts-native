package dev.peanuts.saveedit.totk;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import dev.nxnative.android.R;
import dev.nxnative.android.TotkSaveBridge;
import dev.peanuts.ui.Feel;
import dev.peanuts.ui.PUi;

/**
 * Native Peanuts UI for editing Zelda: Tears of the Kingdom (0100F2C0115B6000) saves
 * directly inside the game's Saves area above Back up saves.
 */
public final class TotkSaveEditorUi {
    private TotkSaveEditorUi() {}

    public static Runnable attach(Activity a, LinearLayout parent, Object gameObj) {
        PUi.add(parent, PUi.section(a, "王国之泪 存档修改"), 16);
        LinearLayout host = PUi.add(parent, PUi.card(a), 6);
        Controller ctrl = new Controller(a, host, gameObj);
        ctrl.reloadSlots(false);
        return () -> ctrl.reloadSlots(true);
    }

    private static final class Controller {
        final Activity a;
        final LinearLayout host;
        final Object gameObj;

        TotkCatalog catalog;
        List<TotkCaption> slots = new ArrayList<>();
        TotkCaption currentSlot;
        TotkSave save;
        boolean dirty;
        boolean moreOpen;
        boolean binding;

        EditText edRupees, edLife, edMaxLife, edArrows, edBattery, edPony, edCapW, edCapB, edCapS;
        TextView staminaBtnText;
        LinearLayout moreBox;
        Button btnSave, btnDiscard;

        Controller(Activity a, LinearLayout host, Object gameObj) {
            this.a = a;
            this.host = host;
            this.gameObj = gameObj;
        }

        void reloadSlots(boolean preserveSlotIfSame) {
            if (a.isFinishing() || !host.isAttachedToWindow()) {
                // host may not be attached yet during initial build; allow first load
                if (preserveSlotIfSame) return;
            }
            String wantedSlot = preserveSlotIfSame && currentSlot != null ? currentSlot.slotName : null;
            showLoading("正在扫描《王国之泪》存档槽位…");
            File saveDir = TotkSaveBridge.activeSaveDir(a, gameObj);
            new Thread(() -> {
                TotkCatalog cat = null;
                String catErr = null;
                try {
                    cat = TotkIcons.catalog(a);
                } catch (RuntimeException e) {
                    catErr = e.getMessage();
                }
                List<TotkCaption> found = saveDir != null ? TotkCaption.scanSlots(saveDir) : new ArrayList<>();
                TotkCaption pick = null;
                if (!found.isEmpty()) {
                    if (wantedSlot != null) {
                        for (TotkCaption c : found) if (c.slotName.equals(wantedSlot)) { pick = c; break; }
                    }
                    if (pick == null) pick = found.get(0);
                }
                TotkSave parsed = null;
                String parseErr = null;
                if (pick != null && catErr == null) {
                    try {
                        parsed = TotkSave.parse(java.nio.file.Files.readAllBytes(pick.progressFile.toPath()));
                    } catch (IOException | RuntimeException e) {
                        parseErr = e.getMessage();
                    }
                }
                TotkCatalog fCat = cat;
                String fErr = catErr != null ? catErr : parseErr;
                TotkCaption fPick = pick;
                TotkSave fSave = parsed;
                a.runOnUiThread(() -> {
                    if (a.isFinishing()) return;
                    this.catalog = fCat;
                    this.slots = found;
                    this.currentSlot = fPick;
                    this.save = fSave;
                    this.dirty = false;
                    render(saveDir, fErr);
                });
            }, "totk-scan").start();
        }

        void loadSlot(TotkCaption slot) {
            if (dirty && currentSlot != null && !slot.slotName.equals(currentSlot.slotName)) {
                new AlertDialog.Builder(a)
                        .setTitle("放弃未保存的修改？")
                        .setMessage("当前在 " + currentSlot.slotName + " 中有尚未保存的修改，切换到 " + slot.slotName + " 将丢失这些修改。")
                        .setPositiveButton("切换并放弃", (d, w) -> loadSlotConfirmed(slot))
                        .setNegativeButton("取消", null)
                        .show();
                return;
            }
            loadSlotConfirmed(slot);
        }

        void loadSlotConfirmed(TotkCaption slot) {
            showLoading("正在读取 " + slot.slotName + "…");
            new Thread(() -> {
                TotkSave parsed = null;
                String err = null;
                try {
                    parsed = TotkSave.load(slot.progressFile);
                } catch (IOException | RuntimeException e) {
                    err = e.getMessage();
                }
                TotkSave fSave = parsed;
                String fErr = err;
                a.runOnUiThread(() -> {
                    if (a.isFinishing()) return;
                    this.currentSlot = slot;
                    this.save = fSave;
                    this.dirty = false;
                    render(TotkSaveBridge.activeSaveDir(a, gameObj), fErr);
                });
            }, "totk-load").start();
        }

        void showLoading(String msg) {
            host.removeAllViews();
            TextView tv = PUi.small(a, msg);
            tv.setPadding(PUi.dp(a, 4), PUi.dp(a, 6), PUi.dp(a, 4), PUi.dp(a, 6));
            host.addView(tv);
        }

        void render(File saveDir, String error) {
            host.removeAllViews();

            String userDesc = TotkSaveBridge.activeUserDesc(a, gameObj);
            if (userDesc != null) {
                TextView u = PUi.small(a, "当前操作：" + userDesc + (TotkSaveBridge.isRemovedUser(a, gameObj) ? "（已移除用户）" : ""));
                u.setTextColor(PUi.col(a, R.color.bn_accent));
                PUi.add(host, u, 0);
            }

            if (slots.isEmpty()) {
                TextView empty = PUi.body(a, saveDir == null ? "尚未设置存档目录。" : "当前用户下尚未发现《王国之泪》存档槽位（slot_00 ~ slot_05）。");
                PUi.add(host, empty, 6);
                TextView tip = PUi.small(a, "请先进入游戏保存一次，或使用下方“还原存档 / 导入存档”后再点击刷新。");
                PUi.add(host, tip, 4);
                Button ref = PUi.button(a, "刷新槽位", PUi.Kind.TONAL, v -> reloadSlots(false));
                PUi.add(host, ref, 10);
                return;
            }

            // 1. Slot chips strip
            HorizontalScrollView stripScroll = new HorizontalScrollView(a);
            stripScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout strip = new LinearLayout(a);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            stripScroll.addView(strip);
            for (int i = 0; i < slots.size(); i++) {
                TotkCaption c = slots.get(i);
                boolean sel = currentSlot != null && c.slotName.equals(currentSlot.slotName);
                String label = c.slotName + (i == 0 ? " (最新)" : "");
                TextView chip = PUi.text(a, label, 13, sel ? R.color.bn_on_banana : R.color.bn_text, sel ? 700 : 600);
                chip.setSingleLine(true);
                chip.setPadding(PUi.dp(a, 12), PUi.dp(a, 7), PUi.dp(a, 12), PUi.dp(a, 7));
                chip.setBackground(PUi.ripple(a, PUi.round(
                        PUi.col(a, sel ? R.color.bn_banana : R.color.bn_tint),
                        PUi.dp(a, 12),
                        PUi.col(a, sel ? R.color.bn_banana_deep : R.color.bn_card_stroke),
                        PUi.dp(a, 1))));
                chip.setClickable(true);
                chip.setFocusable(true);
                chip.setOnClickListener(Feel.row(v -> loadSlot(c)));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMarginEnd(PUi.dp(a, 8));
                strip.addView(chip, lp);
            }
            PUi.add(host, stripScroll, 6);

            // 2. Current slot summary card
            if (currentSlot != null) {
                LinearLayout summary = PUi.inner(a, R.color.bn_tint);
                summary.setOrientation(LinearLayout.HORIZONTAL);
                summary.setGravity(Gravity.CENTER_VERTICAL);
                ImageView thumb = new ImageView(a);
                thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                thumb.setBackground(PUi.round(PUi.col(a, R.color.bn_card), PUi.dp(a, 10), PUi.col(a, R.color.bn_card_stroke), PUi.dp(a, 1)));
                thumb.setOutlineProvider(new ViewOutlineProvider() {
                    @Override public void getOutline(View v, Outline o) {
                        o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), PUi.dp(a, 10));
                    }
                });
                thumb.setClipToOutline(true);
                Bitmap bmp = TotkIcons.decodeJpeg(currentSlot.jpegBytes);
                if (bmp != null) thumb.setImageBitmap(bmp);
                else TotkIcons.loadInto(a, thumb, "unknown");
                summary.addView(thumb, new LinearLayout.LayoutParams(PUi.dp(a, 92), PUi.dp(a, 54)));

                LinearLayout info = new LinearLayout(a);
                info.setOrientation(LinearLayout.VERTICAL);
                info.setPadding(PUi.dp(a, 12), 0, 0, 0);
                String ver = save != null ? ("  " + save.versionLabel) : "";
                TextView t1 = PUi.text(a, currentSlot.slotName + ver, 15, R.color.bn_text, 700);
                t1.setSingleLine(true);
                info.addView(t1);
                String typeTag = currentSlot.isAutosave ? "自动存档" : "手动存档";
                if (!slots.isEmpty() && slots.get(0) == currentSlot) typeTag += " | 最新";
                TextView t2 = PUi.small(a, currentSlot.formattedDate() + "  " + typeTag);
                t2.setSingleLine(true);
                t2.setEllipsize(TextUtils.TruncateAt.END);
                info.addView(t2);
                String meta3 = currentSlot.formattedSize();
                if (save != null && save.playtimeSeconds > 0) {
                    int h = save.playtimeSeconds / 3600;
                    int m = (save.playtimeSeconds % 3600) / 60;
                    meta3 += (meta3.isEmpty() ? "" : " | ") + String.format(Locale.ROOT, "游玩 %d:%02d", h, m);
                }
                TextView t3 = PUi.small(a, meta3);
                info.addView(t3);
                summary.addView(info, PUi.weight());
                PUi.add(host, summary, 10);
            }

            if (error != null || save == null || catalog == null) {
                TextView errView = PUi.text(a, "解析存档失败：" + (error != null ? error : "未知错误"), 14, R.color.bn_danger, 600);
                PUi.add(host, errView, 10);
                Button retry = PUi.button(a, "重新加载", PUi.Kind.TONAL, v -> reloadSlots(true));
                PUi.add(host, retry, 8);
                return;
            }

            // 3. Basic attributes card
            PUi.add(host, PUi.section(a, "基础属性"), 14);
            LinearLayout statsBox = PUi.inner(a, R.color.bn_tint);
            edRupees = addIntField(statsBox, "卢比", save.rupees, 0, 999999, "999999", () -> {
                if (edRupees != null) edRupees.setText("999999");
            });
            addRowDivider(statsBox);
            edLife = addQuarterHeartField(statsBox, "当前心心", save.lifeQuarter, "回满", () -> {
                commitInputs();
                save.lifeQuarter = save.maxLifeQuarter;
                if (edLife != null) edLife.setText(formatQuarterHearts(save.lifeQuarter));
                markDirty();
            });
            addRowDivider(statsBox);
            edMaxLife = addQuarterHeartField(statsBox, "心心上限 (1~40)", save.maxLifeQuarter, "40", () -> {
                if (edMaxLife != null) edMaxLife.setText("40");
            });
            addRowDivider(statsBox);
            staminaBtnText = addPickerRow(statsBox, "精力上限", staminaLabelFor(save.maxStaminaBits), v -> pickStamina());
            addRowDivider(statsBox);
            edArrows = addIntField(statsBox, "箭矢数量", save.arrowCount(), 0, 999, "999", () -> {
                if (edArrows != null) edArrows.setText("999");
            });

            // Collapsible more stats
            addRowDivider(statsBox);
            TextView moreToggle = PUi.text(a, moreOpen ? "▲ 收起更多属性（电量 / 驿站 / 袋子格数）" : "▼ 展开更多属性（电量 / 驿站 / 袋子格数）", 13, R.color.bn_accent, 600);
            moreToggle.setPadding(0, PUi.dp(a, 10), 0, PUi.dp(a, 4));
            moreToggle.setClickable(true);
            moreToggle.setFocusable(true);
            statsBox.addView(moreToggle);

            moreBox = new LinearLayout(a);
            moreBox.setOrientation(LinearLayout.VERTICAL);
            moreBox.setVisibility(moreOpen ? View.VISIBLE : View.GONE);
            edBattery = addIntField(moreBox, "电池容量 (3000~48000)", Math.round(save.maxEnergy), 3000, 48000, "满电", () -> {
                if (edBattery != null) edBattery.setText("48000");
            });
            addRowDivider(moreBox);
            edPony = addIntField(moreBox, "驿站点数", save.ponyPoints, 0, 999999, null, null);
            addRowDivider(moreBox);
            edCapW = addIntField(moreBox, "武器格上限 (1~20)", save.weaponPouchSize, 1, Math.min(20, save.weaponArrayCap), "20", () -> {
                if (edCapW != null) edCapW.setText(String.valueOf(Math.min(20, save.weaponArrayCap)));
            });
            addRowDivider(moreBox);
            edCapB = addIntField(moreBox, "弓箭格上限 (1~14)", save.bowPouchSize, 1, Math.min(14, save.bowArrayCap), "14", () -> {
                if (edCapB != null) edCapB.setText(String.valueOf(Math.min(14, save.bowArrayCap)));
            });
            addRowDivider(moreBox);
            edCapS = addIntField(moreBox, "盾牌格上限 (1~20)", save.shieldPouchSize, 1, Math.min(20, save.shieldArrayCap), "20", () -> {
                if (edCapS != null) edCapS.setText(String.valueOf(Math.min(20, save.shieldArrayCap)));
            });
            statsBox.addView(moreBox);

            moreToggle.setOnClickListener(Feel.row(v -> {
                moreOpen = !moreOpen;
                moreBox.setVisibility(moreOpen ? View.VISIBLE : View.GONE);
                moreToggle.setText(moreOpen ? "▲ 收起更多属性（电量 / 驿站 / 袋子格数）" : "▼ 展开更多属性（电量 / 驿站 / 袋子格数）");
            }));

            PUi.add(host, statsBox, 6);

            // 4. Pouch categories
            PUi.add(host, PUi.section(a, "背包与装备"), 14);
            LinearLayout pouchList = PUi.inner(a, R.color.bn_tint);
            pouchList.setPadding(PUi.dp(a, 6), PUi.dp(a, 4), PUi.dp(a, 6), PUi.dp(a, 4));
            addPouchRow(pouchList, "⚔️", "武器", save.weapons.size() + "/" + save.weaponPouchSize, "点击查看、换装备、改耐久词条或新增", v -> openCategoryDialog("weapons", "武器"));
            addPouchRow(pouchList, "🏹", "弓箭", save.bows.size() + "/" + save.bowPouchSize, "点击查看、修改耐久词条或新增", v -> openCategoryDialog("bows", "弓箭"));
            addPouchRow(pouchList, "🛡️", "盾牌", save.shields.size() + "/" + save.shieldPouchSize, "点击查看、修改余料融合或新增", v -> openCategoryDialog("shields", "盾牌"));
            addPouchRow(pouchList, "👕", "服装", String.valueOf(save.armors.size()), "点击升级星级、染色或新增防具", v -> openCategoryDialog("armors", "服装"));
            addPouchRow(pouchList, "🌿", "材料", String.valueOf(save.materials.size()), "点击修改数量、全999或新增素材", v -> openCategoryDialog("materials", "材料"));
            addPouchRow(pouchList, "⚙️", "左纳乌装置", String.valueOf(save.devices.size()), "点击修改胶囊数量或新增装置", v -> openCategoryDialog("devices", "左纳乌装置"));
            addPouchRow(pouchList, "🍲", "料理", String.valueOf(save.food.size()), "点击编辑料理效果、数量或新增", v -> openCategoryDialog("food", "料理"));
            addPouchRow(pouchList, "🔑", "重要物品", String.valueOf(save.keyItems.size()), "滑翔伞布料、电池、传送标记器与贤者盟约", v -> openCategoryDialog("key", "重要物品"));
            PUi.add(host, pouchList, 6);

            // 5. Save / Discard buttons
            btnSave = PUi.button(a, dirty ? "保存修改 *" : "保存修改", PUi.Kind.PRIMARY, v -> onSaveClicked());
            btnDiscard = PUi.button(a, "放弃", PUi.Kind.TONAL, v -> onDiscardClicked());
            PUi.add(host, PUi.pair(a, btnSave, btnDiscard), 14);

            TextView safeTip = PUi.small(a, "安全机制：保存修改前会自动校验游戏未运行，并强制创建一次完整备份到“还原存档”。");
            PUi.add(host, safeTip, 8);
        }

        private void markDirty() {
            dirty = true;
            if (btnSave != null) btnSave.setText("保存修改 *");
        }

        private void addRowDivider(LinearLayout box) {
            View d = PUi.divider(a);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, PUi.dp(a, 1));
            lp.topMargin = PUi.dp(a, 6);
            lp.bottomMargin = PUi.dp(a, 6);
            box.addView(d, lp);
        }

        private EditText addIntField(LinearLayout box, String label, int val, int min, int max, String quickLabel, Runnable quickAction) {
            LinearLayout row = PUi.row(a);
            TextView tv = PUi.text(a, label, 15, R.color.bn_text, 600);
            row.addView(tv, PUi.weight());

            if (quickLabel != null && quickAction != null) {
                TextView qb = PUi.text(a, quickLabel, 12, R.color.bn_on_banana, 700);
                qb.setBackground(PUi.ripple(a, PUi.round(PUi.col(a, R.color.bn_banana), PUi.dp(a, 8), 0, 0)));
                qb.setPadding(PUi.dp(a, 8), PUi.dp(a, 4), PUi.dp(a, 8), PUi.dp(a, 4));
                qb.setClickable(true);
                qb.setFocusable(true);
                qb.setOnClickListener(Feel.row(v -> quickAction.run()));
                LinearLayout.LayoutParams qlp = PUi.wrap();
                qlp.setMarginEnd(PUi.dp(a, 8));
                row.addView(qb, qlp);
            }

            EditText ed = createNumberInput(String.valueOf(val), false);
            row.addView(ed, new LinearLayout.LayoutParams(PUi.dp(a, 96), ViewGroup.LayoutParams.WRAP_CONTENT));
            box.addView(row);
            return ed;
        }

        private EditText addQuarterHeartField(LinearLayout box, String label, int quarterHearts, String quickLabel, Runnable quickAction) {
            LinearLayout row = PUi.row(a);
            TextView tv = PUi.text(a, label, 15, R.color.bn_text, 600);
            row.addView(tv, PUi.weight());

            if (quickLabel != null && quickAction != null) {
                TextView qb = PUi.text(a, quickLabel, 12, R.color.bn_on_banana, 700);
                qb.setBackground(PUi.ripple(a, PUi.round(PUi.col(a, R.color.bn_banana), PUi.dp(a, 8), 0, 0)));
                qb.setPadding(PUi.dp(a, 8), PUi.dp(a, 4), PUi.dp(a, 8), PUi.dp(a, 4));
                qb.setClickable(true);
                qb.setFocusable(true);
                qb.setOnClickListener(Feel.row(v -> quickAction.run()));
                LinearLayout.LayoutParams qlp = PUi.wrap();
                qlp.setMarginEnd(PUi.dp(a, 8));
                row.addView(qb, qlp);
            }

            EditText ed = createNumberInput(formatQuarterHearts(quarterHearts), true);
            row.addView(ed, new LinearLayout.LayoutParams(PUi.dp(a, 96), ViewGroup.LayoutParams.WRAP_CONTENT));
            box.addView(row);
            return ed;
        }

        private TextView addPickerRow(LinearLayout box, String label, String currentText, View.OnClickListener l) {
            LinearLayout row = PUi.row(a);
            row.setClickable(true);
            row.setFocusable(true);
            row.setBackground(PUi.ripple(a, PUi.round(Color.TRANSPARENT, PUi.dp(a, 10), 0, 0)));
            row.setPadding(0, PUi.dp(a, 4), 0, PUi.dp(a, 4));
            row.setOnClickListener(Feel.row(l));
            TextView tv = PUi.text(a, label, 15, R.color.bn_text, 600);
            row.addView(tv, PUi.weight());
            TextView val = PUi.text(a, currentText + " ▾", 14, R.color.bn_accent, 700);
            val.setBackground(PUi.round(PUi.col(a, R.color.bn_card), PUi.dp(a, 10), PUi.col(a, R.color.bn_card_stroke), PUi.dp(a, 1)));
            val.setPadding(PUi.dp(a, 12), PUi.dp(a, 6), PUi.dp(a, 12), PUi.dp(a, 6));
            row.addView(val);
            box.addView(row);
            return val;
        }

        private void addPouchRow(LinearLayout box, String emoji, String title, String countBadge, String sub, View.OnClickListener l) {
            PUi.Setting s = new PUi.Setting(a, emoji, title + " (" + countBadge + ")", Feel.row(l))
                    .value(sub)
                    .chevron(a);
            box.addView(s.view);
        }

        private EditText createNumberInput(String initial, boolean allowDecimal) {
            EditText ed = new EditText(a);
            binding = true;
            ed.setText(initial);
            binding = false;
            ed.setSingleLine(true);
            ed.setGravity(Gravity.END);
            ed.setTextSize(15);
            ed.setTextColor(PUi.col(a, R.color.bn_text));
            ed.setTypeface(PUi.face(600));
            ed.setInputType(allowDecimal
                    ? (InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL)
                    : InputType.TYPE_CLASS_NUMBER);
            ed.setPadding(PUi.dp(a, 10), PUi.dp(a, 6), PUi.dp(a, 10), PUi.dp(a, 6));
            ed.setBackground(PUi.round(PUi.col(a, R.color.bn_card), PUi.dp(a, 10), PUi.col(a, R.color.bn_card_stroke), PUi.dp(a, 1)));
            ed.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable s) {
                    if (!binding) markDirty();
                }
            });
            return ed;
        }

        private static String formatQuarterHearts(int q) {
            if (q % 4 == 0) return String.valueOf(q / 4);
            double d = q / 4.0;
            if (Math.abs(d * 2 - Math.round(d * 2)) < 0.01) return String.format(Locale.ROOT, "%.1f", d);
            return String.format(Locale.ROOT, "%.2f", d);
        }

        private static String staminaLabelFor(int bits) {
            for (int i = 0; i < TotkSave.STAMINA_BITS.length; i++) {
                if (TotkSave.STAMINA_BITS[i] == bits) return TotkSave.STAMINA_LABELS[i];
            }
            float f = Float.intBitsToFloat(bits);
            return String.format(Locale.ROOT, "自定义 (%.0f)", f);
        }

        private void pickStamina() {
            if (save == null) return;
            commitInputs();
            new AlertDialog.Builder(a)
                    .setTitle("选择精力上限")
                    .setItems(TotkSave.STAMINA_LABELS, (d, which) -> {
                        save.maxStaminaBits = TotkSave.STAMINA_BITS[which];
                        if (staminaBtnText != null) staminaBtnText.setText(TotkSave.STAMINA_LABELS[which] + " ▾");
                        markDirty();
                    })
                    .setNegativeButton("取消", null)
                    .show();
        }

        private void commitInputs() {
            if (save == null) return;
            save.rupees = parseIntRange(edRupees, save.rupees, 0, 999999);
            int maxQ = parseQuarterHearts(edMaxLife, save.maxLifeQuarter, 4, 160);
            int curQ = parseQuarterHearts(edLife, save.lifeQuarter, 1, maxQ);
            save.maxLifeQuarter = maxQ;
            save.lifeQuarter = Math.min(curQ, maxQ);
            save.setArrowCount(parseIntRange(edArrows, save.arrowCount(), 0, 999));
            save.maxEnergy = parseIntRange(edBattery, Math.round(save.maxEnergy), 3000, 48000);
            save.ponyPoints = parseIntRange(edPony, save.ponyPoints, 0, 999999);
            save.weaponPouchSize = parseIntRange(edCapW, save.weaponPouchSize, 1, Math.min(20, save.weaponArrayCap));
            save.bowPouchSize = parseIntRange(edCapB, save.bowPouchSize, 1, Math.min(14, save.bowArrayCap));
            save.shieldPouchSize = parseIntRange(edCapS, save.shieldPouchSize, 1, Math.min(20, save.shieldArrayCap));
        }

        private static int parseIntRange(EditText ed, int fallback, int min, int max) {
            if (ed == null) return fallback;
            String s = ed.getText().toString().trim();
            if (s.isEmpty()) return fallback;
            try {
                long v = Long.parseLong(s);
                if (v < min) return min;
                if (v > max) return max;
                return (int) v;
            } catch (NumberFormatException e) {
                return fallback;
            }
        }

        private static int parseQuarterHearts(EditText ed, int fallback, int minQ, int maxQ) {
            if (ed == null) return fallback;
            String s = ed.getText().toString().trim();
            if (s.isEmpty()) return fallback;
            try {
                double hearts = Double.parseDouble(s);
                int q = (int) Math.round(hearts * 4.0);
                if (q < minQ) return minQ;
                if (q > maxQ) return maxQ;
                return q;
            } catch (NumberFormatException e) {
                return fallback;
            }
        }

        private void onSaveClicked() {
            if (save == null || currentSlot == null) return;
            commitInputs();
            byte[] serialized = save.serialize();
            TotkSaveBridge.saveProgress(a, gameObj, currentSlot.slotDir, serialized, (backupPath, err) -> {
                if (err != null) return;
                dirty = false;
                Toast.makeText(a, "修改已保存，原存档已自动备份至“还原存档”", Toast.LENGTH_LONG).show();
                reloadSlots(true);
            });
        }

        private void onDiscardClicked() {
            if (currentSlot == null) return;
            if (!dirty) {
                loadSlotConfirmed(currentSlot);
                return;
            }
            new AlertDialog.Builder(a)
                    .setTitle("放弃所有未保存的修改？")
                    .setMessage("将重新从磁盘读取 " + currentSlot.slotName + "。")
                    .setPositiveButton("确定放弃", (d, w) -> loadSlotConfirmed(currentSlot))
                    .setNegativeButton("取消", null)
                    .show();
        }

        // ---- Category Grid Dialog (Screenshot 4) ----

        private void openCategoryDialog(String cat, String title) {
            if (save == null || catalog == null) return;
            commitInputs();

            LinearLayout root = new LinearLayout(a);
            root.setOrientation(LinearLayout.VERTICAL);

            // Search box
            EditText search = new EditText(a);
            search.setHint("搜索" + title + "（中文名或 ID）…");
            search.setSingleLine(true);
            search.setTextSize(14);
            search.setTextColor(PUi.col(a, R.color.bn_text));
            search.setHintTextColor(PUi.col(a, R.color.bn_text_2));
            search.setPadding(PUi.dp(a, 12), PUi.dp(a, 8), PUi.dp(a, 12), PUi.dp(a, 8));
            search.setBackground(PUi.round(PUi.col(a, R.color.bn_tint), PUi.dp(a, 12), PUi.col(a, R.color.bn_card_stroke), PUi.dp(a, 1)));
            root.addView(search, PUi.fill());

            // Quick batch action bar
            HorizontalScrollView actionsScroll = new HorizontalScrollView(a);
            actionsScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout actionsRow = new LinearLayout(a);
            actionsRow.setOrientation(LinearLayout.HORIZONTAL);
            actionsScroll.addView(actionsRow);
            PUi.add(root, actionsScroll, 8);

            // Grid container inside ScrollView
            ScrollView gridScroll = new ScrollView(a);
            LinearLayout gridHost = new LinearLayout(a);
            gridHost.setOrientation(LinearLayout.VERTICAL);
            gridScroll.addView(gridHost);
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, PUi.dp(a, 380));
            glp.topMargin = PUi.dp(a, 8);
            root.addView(gridScroll, glp);

            AlertDialog dlg = PUi.sheet(a, title, root)
                    .setPositiveButton("完成", (d, w) -> render(TotkSaveBridge.activeSaveDir(a, gameObj), null))
                    .create();

            Runnable[] rebuildHolder = new Runnable[1];
            rebuildHolder[0] = () -> {
                String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
                rebuildCategoryActions(actionsRow, cat, rebuildHolder[0]);
                rebuildCategoryGrid(gridHost, cat, q, dlg, rebuildHolder[0]);
                dlg.setTitle(title + " (" + categoryCountBadge(cat) + ")");
            };

            search.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable s) { rebuildHolder[0].run(); }
            });

            rebuildHolder[0].run();
            dlg.setOnDismissListener(d -> render(TotkSaveBridge.activeSaveDir(a, gameObj), null));
            dlg.show();
        }

        private String categoryCountBadge(String cat) {
            switch (cat) {
                case "weapons": return save.weapons.size() + "/" + save.weaponPouchSize;
                case "bows": return save.bows.size() + "/" + save.bowPouchSize;
                case "shields": return save.shields.size() + "/" + save.shieldPouchSize;
                case "armors": return String.valueOf(save.armors.size());
                case "materials": return String.valueOf(save.materials.size());
                case "devices": return String.valueOf(save.devices.size());
                case "food": return String.valueOf(save.food.size());
                case "key": return String.valueOf(save.keyItems.size());
                default: return "0";
            }
        }

        private int categoryArrayCap(String cat) {
            switch (cat) {
                case "weapons": return save.weaponArrayCap;
                case "bows": return save.bowArrayCap;
                case "shields": return save.shieldArrayCap;
                case "armors": return save.armorArrayCap;
                case "materials": return save.materialArrayCap;
                case "devices": return save.deviceArrayCap;
                case "food": return save.foodArrayCap;
                case "key": return save.keyArrayCap;
                default: return 0;
            }
        }

        private int categorySize(String cat) {
            switch (cat) {
                case "weapons": return save.weapons.size();
                case "bows": return save.bows.size();
                case "shields": return save.shields.size();
                case "armors": return save.armors.size();
                case "materials": return save.materials.size();
                case "devices": return save.devices.size();
                case "food": return save.food.size();
                case "key": return save.keyItems.size();
                default: return 0;
            }
        }

        private void addQuickPill(LinearLayout row, String label, Runnable r) {
            TextView pill = PUi.text(a, label, 12, R.color.bn_text, 600);
            pill.setBackground(PUi.ripple(a, PUi.round(PUi.col(a, R.color.bn_tint), PUi.dp(a, 10), PUi.col(a, R.color.bn_card_stroke), PUi.dp(a, 1))));
            pill.setPadding(PUi.dp(a, 10), PUi.dp(a, 6), PUi.dp(a, 10), PUi.dp(a, 6));
            pill.setClickable(true);
            pill.setFocusable(true);
            pill.setOnClickListener(Feel.row(v -> r.run()));
            LinearLayout.LayoutParams lp = PUi.wrap();
            lp.setMarginEnd(PUi.dp(a, 6));
            row.addView(pill, lp);
        }

        private void rebuildCategoryActions(LinearLayout row, String cat, Runnable refresh) {
            row.removeAllViews();
            if ("weapons".equals(cat) || "bows".equals(cat) || "shields".equals(cat)) {
                List<TotkSave.EquipmentEntry> list = "weapons".equals(cat) ? save.weapons : "bows".equals(cat) ? save.bows : save.shields;
                addQuickPill(row, "全部满耐久", () -> {
                    for (TotkSave.EquipmentEntry e : list) save.restoreDurability(catalog, e);
                    markDirty();
                    refresh.run();
                    Toast.makeText(a, "已恢复全部耐久", Toast.LENGTH_SHORT).show();
                });
                if ("weapons".equals(cat)) {
                    addQuickPill(row, "全部解除腐蚀", () -> {
                        int n = 0;
                        for (TotkSave.EquipmentEntry e : list) if (save.restoreDecay(catalog, e)) n++;
                        if (n > 0) markDirty();
                        refresh.run();
                        Toast.makeText(a, n > 0 ? "已解除 " + n + " 件武器腐蚀" : "当前无待解除腐蚀武器", Toast.LENGTH_SHORT).show();
                    });
                }
                addQuickPill(row, "全部无限耐久", () -> {
                    for (TotkSave.EquipmentEntry e : list) save.setInfiniteDurability(catalog, e);
                    markDirty();
                    refresh.run();
                    Toast.makeText(a, "已全部设为无限耐久", Toast.LENGTH_SHORT).show();
                });
            } else if ("armors".equals(cat)) {
                addQuickPill(row, "全部升至满星 (4★)", () -> {
                    int n = 0;
                    for (TotkSave.ArmorEntry ar : save.armors) {
                        while (true) {
                            TotkCatalog.ArmorInfo info = catalog.armorInfo.get(ar.id);
                            if (info == null || info.upgradeId == null) break;
                            ar.id = info.upgradeId;
                            n++;
                        }
                    }
                    if (n > 0) markDirty();
                    refresh.run();
                    Toast.makeText(a, n > 0 ? "已升级 " + n + " 阶防具至满星" : "所有可升级防具均已满星", Toast.LENGTH_SHORT).show();
                });
            } else if ("materials".equals(cat) || "devices".equals(cat)) {
                List<TotkSave.ItemEntry> list = "materials".equals(cat) ? save.materials : save.devices;
                addQuickPill(row, "全部数量设为 999", () -> {
                    for (TotkSave.ItemEntry it : list) {
                        it.quantity = Math.min(catalog.maxQuantityOf(it.id), 999);
                    }
                    markDirty();
                    refresh.run();
                    Toast.makeText(a, "已将当前持有项数量全部设为 999", Toast.LENGTH_SHORT).show();
                });
            }
        }

        private void rebuildCategoryGrid(LinearLayout gridHost, String cat, String query, AlertDialog parentDlg, Runnable refresh) {
            gridHost.removeAllViews();
            int cols = a.getResources().getConfiguration().screenWidthDp >= 600 ? 6 : 4;
            int total = categorySize(cat);

            List<Integer> matchedIndexes = new ArrayList<>();
            for (int i = 0; i < total; i++) {
                String id = itemIdAt(cat, i);
                String name = catalog.nameOf(id);
                if (query.isEmpty() || name.toLowerCase(Locale.ROOT).contains(query) || id.toLowerCase(Locale.ROOT).contains(query)) {
                    matchedIndexes.add(i);
                }
            }

            List<View> tiles = new ArrayList<>();
            for (int idx : matchedIndexes) {
                tiles.add(buildItemTile(cat, idx, refresh));
            }
            if (total < categoryArrayCap(cat)) {
                tiles.add(buildAddTile(cat, refresh));
            }

            if (tiles.isEmpty()) {
                TextView none = PUi.small(a, "没有匹配的物品");
                none.setPadding(PUi.dp(a, 6), PUi.dp(a, 12), PUi.dp(a, 6), PUi.dp(a, 12));
                gridHost.addView(none);
                return;
            }

            LinearLayout currentRow = null;
            for (int i = 0; i < tiles.size(); i++) {
                if (i % cols == 0) {
                    currentRow = new LinearLayout(a);
                    currentRow.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.bottomMargin = PUi.dp(a, 6);
                    gridHost.addView(currentRow, rlp);
                }
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
                tlp.setMargins(PUi.dp(a, 3), 0, PUi.dp(a, 3), 0);
                currentRow.addView(tiles.get(i), tlp);
            }
            int rem = tiles.size() % cols;
            if (rem != 0 && currentRow != null) {
                for (int k = rem; k < cols; k++) {
                    View sp = new View(a);
                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, 1, 1);
                    slp.setMargins(PUi.dp(a, 3), 0, PUi.dp(a, 3), 0);
                    currentRow.addView(sp, slp);
                }
            }
        }

        private View buildItemTile(String cat, int index, Runnable refresh) {
            LinearLayout card = new LinearLayout(a);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setPadding(PUi.dp(a, 4), PUi.dp(a, 4), PUi.dp(a, 4), PUi.dp(a, 6));
            card.setBackground(PUi.ripple(a, PUi.round(PUi.col(a, R.color.bn_tint), PUi.dp(a, 12), PUi.col(a, R.color.bn_card_stroke), PUi.dp(a, 1))));
            card.setClickable(true);
            card.setFocusable(true);

            FrameLayout top = new FrameLayout(a);
            ImageView icon = new ImageView(a);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(PUi.dp(a, 48), PUi.dp(a, 48), Gravity.CENTER);
            ilp.topMargin = PUi.dp(a, 6);
            top.addView(icon, ilp);

            String id = itemIdAt(cat, index);
            String iconKey = iconKeyAt(cat, index);
            TotkIcons.loadInto(a, icon, iconKey);

            // Top-left stat badge
            String badge = badgeAt(cat, index);
            if (!badge.isEmpty()) {
                TextView bv = PUi.text(a, badge, 10, R.color.bn_text, 700);
                bv.setBackground(PUi.round(PUi.col(a, R.color.bn_card), PUi.dp(a, 6), 0, 0));
                bv.setPadding(PUi.dp(a, 4), PUi.dp(a, 1), PUi.dp(a, 4), PUi.dp(a, 1));
                top.addView(bv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START));
            }

            // Top-right × delete badge
            TextView del = new TextView(a);
            del.setText("×");
            del.setTextSize(12);
            del.setTextColor(Color.WHITE);
            del.setTypeface(PUi.face(800));
            del.setGravity(Gravity.CENTER);
            GradientDrawable delBg = new GradientDrawable();
            delBg.setShape(GradientDrawable.OVAL);
            delBg.setColor(PUi.col(a, R.color.bn_danger));
            del.setBackground(delBg);
            del.setOnClickListener(v -> {
                if (save.removeAt(cat, index)) {
                    markDirty();
                    refresh.run();
                }
            });
            top.addView(del, new FrameLayout.LayoutParams(PUi.dp(a, 18), PUi.dp(a, 18), Gravity.TOP | Gravity.END));
            card.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, PUi.dp(a, 58)));

            TextView nameTv = PUi.text(a, catalog.nameOf(id), 11, R.color.bn_text, 600);
            nameTv.setGravity(Gravity.CENTER);
            nameTv.setMaxLines(2);
            nameTv.setMinLines(2);
            nameTv.setEllipsize(TextUtils.TruncateAt.END);
            nameTv.setPadding(PUi.dp(a, 2), PUi.dp(a, 2), PUi.dp(a, 2), 0);
            card.addView(nameTv);

            card.setOnClickListener(Feel.row(v -> openItemDetailDialog(cat, index, refresh)));
            card.setOnLongClickListener(v -> {
                openQuickContextMenu(cat, index, refresh);
                return true;
            });
            return card;
        }

        private View buildAddTile(String cat, Runnable refresh) {
            LinearLayout card = new LinearLayout(a);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER);
            card.setMinimumHeight(PUi.dp(a, 94));
            card.setBackground(PUi.ripple(a, PUi.round(PUi.col(a, R.color.bn_card), PUi.dp(a, 12), PUi.col(a, R.color.bn_banana_deep), PUi.dp(a, 1.5f))));
            card.setClickable(true);
            card.setFocusable(true);
            TextView plus = PUi.text(a, "+", 24, R.color.bn_accent, 700);
            plus.setGravity(Gravity.CENTER);
            card.addView(plus);
            TextView addLabel = PUi.text(a, "新增", 11, R.color.bn_accent, 700);
            addLabel.setGravity(Gravity.CENTER);
            card.addView(addLabel);
            card.setOnClickListener(Feel.row(v -> onAddItem(cat, refresh)));
            return card;
        }

        private void onAddItem(String cat, Runnable refresh) {
            openCatalogPicker(cat, "选择要添加的物品", false, chosenId -> {
                if (chosenId == null || chosenId.isEmpty()) return;
                if ("weapons".equals(cat) || "bows".equals(cat) || "shields".equals(cat)) {
                    List<TotkSave.EquipmentEntry> list = "weapons".equals(cat) ? save.weapons : "bows".equals(cat) ? save.bows : save.shields;
                    int cap = categoryArrayCap(cat);
                    if (list.size() >= cap) {
                        Toast.makeText(a, "存档底层栏位已达绝对上限", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    int defDur = catalog.defaultDurabilityOf(cat, chosenId);
                    list.add(new TotkSave.EquipmentEntry(cat, chosenId, defDur, TotkMurmur3.hash32("None"), 0));
                    // Auto expand ValidNum up to game max if added past current pouch size
                    if ("weapons".equals(cat) && save.weapons.size() > save.weaponPouchSize) {
                        save.weaponPouchSize = Math.min(20, save.weapons.size());
                    } else if ("bows".equals(cat) && save.bows.size() > save.bowPouchSize) {
                        save.bowPouchSize = Math.min(14, save.bows.size());
                    } else if ("shields".equals(cat) && save.shields.size() > save.shieldPouchSize) {
                        save.shieldPouchSize = Math.min(20, save.shields.size());
                    }
                } else if ("armors".equals(cat)) {
                    if (save.armors.size() >= save.armorArrayCap) return;
                    save.armors.add(new TotkSave.ArmorEntry(chosenId, TotkMurmur3.hash32("None")));
                } else {
                    List<TotkSave.ItemEntry> list = itemList(cat);
                    if (list == null || list.size() >= categoryArrayCap(cat)) return;
                    int qty = ("key".equals(cat) && !catalog.isKeyCountable(chosenId)) ? -1 : 1;
                    TotkSave.ItemEntry ni = new TotkSave.ItemEntry(cat, chosenId, qty);
                    if ("food".equals(cat)) ni.effectHash = TotkMurmur3.hash32("None");
                    list.add(ni);
                    save.fixItemAvailabilityFlag(cat, chosenId);
                }
                markDirty();
                refresh.run();
            });
        }

        private void openQuickContextMenu(String cat, int index, Runnable refresh) {
            List<String> labels = new ArrayList<>();
            List<Runnable> actions = new ArrayList<>();
            labels.add("更换物品");
            actions.add(() -> replaceItemId(cat, index, refresh));

            if ("weapons".equals(cat) || "bows".equals(cat) || "shields".equals(cat)) {
                TotkSave.EquipmentEntry e = equipAt(cat, index);
                labels.add("恢复满耐久");
                actions.add(() -> { save.restoreDurability(catalog, e); markDirty(); refresh.run(); });
                labels.add("设为无限耐久");
                actions.add(() -> { save.setInfiniteDurability(catalog, e); markDirty(); refresh.run(); });
                if ("weapons".equals(cat) && catalog.pristineOf(e.id) != null) {
                    labels.add("解除武器腐蚀");
                    actions.add(() -> { save.restoreDecay(catalog, e); markDirty(); refresh.run(); });
                }
                if (categorySize(cat) < categoryArrayCap(cat)) {
                    labels.add("复制一份");
                    actions.add(() -> duplicateAt(cat, index, refresh));
                }
            } else if ("armors".equals(cat)) {
                TotkSave.ArmorEntry ar = save.armors.get(index);
                TotkCatalog.ArmorInfo info = catalog.armorInfo.get(ar.id);
                if (info != null && info.upgradeId != null) {
                    labels.add("升级到下一星级");
                    actions.add(() -> { ar.id = info.upgradeId; markDirty(); refresh.run(); });
                }
            } else if ("food".equals(cat) && save.food.size() < save.foodArrayCap) {
                labels.add("复制一份");
                actions.add(() -> duplicateAt(cat, index, refresh));
            }
            labels.add("删除");
            actions.add(() -> { if (save.removeAt(cat, index)) { markDirty(); refresh.run(); } });

            new AlertDialog.Builder(a)
                    .setTitle(catalog.nameOf(itemIdAt(cat, index)))
                    .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                    .setNegativeButton("取消", null)
                    .show();
        }

        private void duplicateAt(String cat, int index, Runnable refresh) {
            if ("weapons".equals(cat) || "bows".equals(cat) || "shields".equals(cat)) {
                List<TotkSave.EquipmentEntry> list = "weapons".equals(cat) ? save.weapons : "bows".equals(cat) ? save.bows : save.shields;
                if (list.size() >= categoryArrayCap(cat)) return;
                TotkSave.EquipmentEntry src = list.get(index);
                TotkSave.EquipmentEntry copy = new TotkSave.EquipmentEntry(cat, src.id, src.durability, src.modifierHash, src.modifierValue);
                copy.fuseId = src.fuseId;
                copy.fuseDurability = src.fuseDurability;
                copy.extraDurability = src.extraDurability;
                copy.recordExtraDurability = src.recordExtraDurability;
                list.add(copy);
                if ("weapons".equals(cat) && save.weapons.size() > save.weaponPouchSize) save.weaponPouchSize = Math.min(20, save.weapons.size());
                if ("bows".equals(cat) && save.bows.size() > save.bowPouchSize) save.bowPouchSize = Math.min(14, save.bows.size());
                if ("shields".equals(cat) && save.shields.size() > save.shieldPouchSize) save.shieldPouchSize = Math.min(20, save.shields.size());
            } else if ("food".equals(cat) && save.food.size() < save.foodArrayCap) {
                TotkSave.ItemEntry src = save.food.get(index);
                TotkSave.ItemEntry copy = new TotkSave.ItemEntry("food", src.id, src.quantity);
                copy.heartsHeal = src.heartsHeal;
                copy.effectHash = src.effectHash;
                copy.effectMultiplier = src.effectMultiplier;
                copy.effectTime = src.effectTime;
                copy.price = src.price;
                System.arraycopy(src.recipe, 0, copy.recipe, 0, 5);
                save.food.add(copy);
            }
            markDirty();
            refresh.run();
        }

        private void replaceItemId(String cat, int index, Runnable refresh) {
            openCatalogPicker(cat, "更换为…", false, newId -> {
                if (newId == null || newId.isEmpty()) return;
                if ("weapons".equals(cat) || "bows".equals(cat) || "shields".equals(cat)) {
                    TotkSave.EquipmentEntry e = equipAt(cat, index);
                    e.id = newId;
                    e.durability = save.maxEquipmentDurability(catalog, e);
                } else if ("armors".equals(cat)) {
                    save.armors.get(index).id = newId;
                } else {
                    List<TotkSave.ItemEntry> list = itemList(cat);
                    if (list != null) {
                        TotkSave.ItemEntry it = list.get(index);
                        it.id = newId;
                        if ("key".equals(cat)) {
                            if (!catalog.isKeyCountable(newId)) it.quantity = -1;
                            else if (it.quantity < 1) it.quantity = 1;
                            save.fixItemAvailabilityFlag(cat, newId);
                        }
                    }
                }
                markDirty();
                refresh.run();
            });
        }

        private void openItemDetailDialog(String cat, int index, Runnable refresh) {
            String curId = itemIdAt(cat, index);
            LinearLayout box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);

            // Header with icon + name + replace button
            LinearLayout head = PUi.row(a);
            ImageView icon = new ImageView(a);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            TotkIcons.loadInto(a, icon, iconKeyAt(cat, index));
            head.addView(icon, new LinearLayout.LayoutParams(PUi.dp(a, 52), PUi.dp(a, 52)));
            LinearLayout titleCol = new LinearLayout(a);
            titleCol.setOrientation(LinearLayout.VERTICAL);
            titleCol.setPadding(PUi.dp(a, 12), 0, PUi.dp(a, 8), 0);
            TextView nameTv = PUi.text(a, catalog.nameOf(curId), 16, R.color.bn_text, 700);
            titleCol.addView(nameTv);
            TextView idTv = PUi.small(a, curId);
            titleCol.addView(idTv);
            head.addView(titleCol, PUi.weight());
            Button btnReplace = PUi.button(a, "更换", PUi.Kind.TONAL, null);
            head.addView(btnReplace);
            box.addView(head);

            AlertDialog[] dlgRef = new AlertDialog[1];
            btnReplace.setOnClickListener(Feel.row(v -> replaceItemId(cat, index, () -> {
                if (dlgRef[0] != null) dlgRef[0].dismiss();
                refresh.run();
            })));

            Runnable[] applyAction = new Runnable[1];

            if ("weapons".equals(cat) || "bows".equals(cat) || "shields".equals(cat)) {
                TotkSave.EquipmentEntry e = equipAt(cat, index);
                PUi.add(box, PUi.divider(a), 10);
                final String[] itemIdHolder = {e.id};
                final int[] modHash = {e.modifierHash};
                final String[] fuseId = {e.fuseId != null ? e.fuseId : ""};
                final EditText[] durRef = new EditText[1];
                final EditText[] modValRef = new EditText[1];
                EditText edDur = addIntField(box, "当前耐久", e.durability, 1, Integer.MAX_VALUE, "回满", () -> {
                    int maxD = catalog.defaultDurabilityOf(cat, itemIdHolder[0]);
                    if (modHash[0] == TotkMurmur3.hash32("DurabilityUp") || modHash[0] == TotkMurmur3.hash32("DurabilityUpPlus")) {
                        maxD += parseIntRange(modValRef[0], 0, 0, 2100000000);
                    }
                    if (("weapons".equals(cat) || "shields".equals(cat)) && !fuseId[0].isEmpty()) {
                        maxD += catalog.fuseDurabilityOf(itemIdHolder[0]);
                    }
                    if (durRef[0] != null) durRef[0].setText(String.valueOf(Math.max(1, maxD)));
                });
                durRef[0] = edDur;
                EditText edModVal = addIntField(box, "词条数值", e.modifierValue, 0, 2100000000, null, null);
                modValRef[0] = edModVal;
                TextView modTv = addPickerRow(box, "附加词条", findOptionLabel(catalog.modifiersFor(cat), e.modifierHash), null);

                modTv.setOnClickListener(Feel.row(v -> {
                    List<TotkCatalog.Option> opts = catalog.modifiersFor(cat);
                    String[] labels = new String[opts.size()];
                    for (int i = 0; i < opts.size(); i++) labels[i] = opts.get(i).label;
                    new AlertDialog.Builder(a).setTitle("选择词条").setItems(labels, (d, w) -> {
                        modHash[0] = opts.get(w).hash;
                        modTv.setText(opts.get(w).label + " ▾");
                        if ("None".equals(opts.get(w).enumName)) edModVal.setText("0");
                    }).show();
                }));

                TextView fuseTv = null;
                if ("weapons".equals(cat) || "shields".equals(cat)) {
                    String fLabel = fuseId[0].isEmpty() ? "无余料融合" : catalog.nameOf(fuseId[0]);
                    fuseTv = addPickerRow(box, "余料建造融合", fLabel, null);
                    TextView finalFuseTv = fuseTv;
                    fuseTv.setOnClickListener(Feel.row(v -> openCatalogPicker("fusable", "选择融合素材/武器", true, picked -> {
                        fuseId[0] = picked == null ? "" : picked;
                        finalFuseTv.setText((fuseId[0].isEmpty() ? "无余料融合" : catalog.nameOf(fuseId[0])) + " ▾");
                    })));
                }

                // Quick buttons row
                LinearLayout qRow = new LinearLayout(a);
                qRow.setOrientation(LinearLayout.HORIZONTAL);
                Button bFull = PUi.button(a, "满耐久", PUi.Kind.TONAL, v -> {
                    int maxD = catalog.defaultDurabilityOf(cat, itemIdHolder[0]);
                    if (modHash[0] == TotkMurmur3.hash32("DurabilityUp") || modHash[0] == TotkMurmur3.hash32("DurabilityUpPlus")) {
                        maxD += parseIntRange(edModVal, 0, 0, 2100000000);
                    }
                    if (("weapons".equals(cat) || "shields".equals(cat)) && !fuseId[0].isEmpty()) {
                        maxD += catalog.fuseDurabilityOf(itemIdHolder[0]);
                    }
                    edDur.setText(String.valueOf(Math.max(1, maxD)));
                });
                Button bInf = PUi.button(a, "无限耐久", PUi.Kind.TONAL, v -> {
                    modHash[0] = TotkMurmur3.hash32("DurabilityUpPlus");
                    modTv.setText(findOptionLabel(catalog.modifiersFor(cat), modHash[0]) + " ▾");
                    edModVal.setText(String.valueOf(TotkSave.INFINITE_DURABILITY_VALUE));
                    int maxD = catalog.defaultDurabilityOf(cat, itemIdHolder[0]) + TotkSave.INFINITE_DURABILITY_VALUE;
                    if (("weapons".equals(cat) || "shields".equals(cat)) && !fuseId[0].isEmpty()) {
                        maxD += catalog.fuseDurabilityOf(itemIdHolder[0]);
                    }
                    edDur.setText(String.valueOf(Math.max(1, maxD)));
                });
                qRow.addView(bFull, PUi.weight());
                LinearLayout.LayoutParams ilp2 = PUi.weight();
                ilp2.leftMargin = PUi.dp(a, 8);
                qRow.addView(bInf, ilp2);
                if ("weapons".equals(cat) && catalog.pristineOf(e.id) != null) {
                    Button bPris = PUi.button(a, "解除腐蚀", PUi.Kind.TONAL, v -> {
                        String p = catalog.pristineOf(itemIdHolder[0]);
                        if (p != null) {
                            itemIdHolder[0] = p;
                            nameTv.setText(catalog.nameOf(p));
                            idTv.setText(p);
                            TotkIcons.loadInto(a, icon, "weapons/" + p);
                            v.setEnabled(false);
                        }
                    });
                    LinearLayout.LayoutParams plp = PUi.weight();
                    plp.leftMargin = PUi.dp(a, 8);
                    qRow.addView(bPris, plp);
                }
                PUi.add(box, qRow, 10);

                applyAction[0] = () -> {
                    e.id = itemIdHolder[0];
                    e.modifierHash = modHash[0];
                    e.modifierValue = parseIntRange(edModVal, 0, 0, 2100000000);
                    e.durability = parseIntRange(edDur, e.durability, 1, Integer.MAX_VALUE);
                    if ("weapons".equals(cat) || "shields".equals(cat)) {
                        e.fuseId = fuseId[0];
                        if (e.fuseId.isEmpty()) {
                            e.fuseDurability = 0;
                            e.extraDurability = 0;
                            if ("weapons".equals(cat)) e.recordExtraDurability = -1;
                        } else {
                            Integer fd = catalog.defaultDurability.get(e.fuseId);
                            if (fd != null) e.fuseDurability = fd;
                            if ("weapons".equals(cat)) {
                                int ex = catalog.fuseDurabilityOf(e.id);
                                e.extraDurability = ex;
                                e.recordExtraDurability = ex;
                            }
                        }
                    }
                    markDirty();
                    refresh.run();
                };
            } else if ("armors".equals(cat)) {
                TotkSave.ArmorEntry ar = save.armors.get(index);
                final String[] arIdHolder = {ar.id};
                final int[] dyeHash = {ar.dyeColorHash};
                PUi.add(box, PUi.divider(a), 10);
                TotkCatalog.ArmorInfo info = catalog.armorInfo.get(ar.id);
                if (info != null && info.upgradeId != null) {
                    Button bUp = PUi.button(a, "升级到下一星级", PUi.Kind.TONAL, v -> {
                        TotkCatalog.ArmorInfo curInfo = catalog.armorInfo.get(arIdHolder[0]);
                        if (curInfo != null && curInfo.upgradeId != null) {
                            arIdHolder[0] = curInfo.upgradeId;
                            nameTv.setText(catalog.nameOf(arIdHolder[0]));
                            idTv.setText(arIdHolder[0]);
                            TotkIcons.loadInto(a, icon, catalog.iconKey("armors", arIdHolder[0], dyeHash[0], 0, save.parasailPatternHash));
                            if (catalog.armorInfo.get(arIdHolder[0]) == null || catalog.armorInfo.get(arIdHolder[0]).upgradeId == null) {
                                v.setEnabled(false);
                                ((Button) v).setText("已满星 (4★)");
                            }
                        }
                    });
                    PUi.add(box, bUp, 4);
                }
                if (info == null || info.dyeable) {
                    TextView dyeTv = addPickerRow(box, "染色颜色", findOptionLabel(catalog.dyeColors, dyeHash[0]), null);
                    dyeTv.setOnClickListener(Feel.row(v -> {
                        String[] labels = new String[catalog.dyeColors.size()];
                        for (int i = 0; i < catalog.dyeColors.size(); i++) labels[i] = catalog.dyeColors.get(i).label;
                        new AlertDialog.Builder(a).setTitle("选择染色").setItems(labels, (d, w) -> {
                            dyeHash[0] = catalog.dyeColors.get(w).hash;
                            dyeTv.setText(catalog.dyeColors.get(w).label + " ▾");
                            TotkIcons.loadInto(a, icon, catalog.iconKey("armors", arIdHolder[0], dyeHash[0], 0, save.parasailPatternHash));
                        }).show();
                    }));
                } else {
                    PUi.add(box, PUi.small(a, "此防具不可染色"), 4);
                }
                applyAction[0] = () -> {
                    ar.id = arIdHolder[0];
                    ar.dyeColorHash = dyeHash[0];
                    markDirty();
                    refresh.run();
                };
            } else if ("food".equals(cat)) {
                TotkSave.ItemEntry it = save.food.get(index);
                PUi.add(box, PUi.divider(a), 10);
                final EditText[] foodQtyRef = new EditText[1];
                EditText edQty = addIntField(box, "数量 (1~999)", it.quantity, 1, 999, "999", () -> {
                    if (foodQtyRef[0] != null) foodQtyRef[0].setText("999");
                });
                foodQtyRef[0] = edQty;
                EditText edHeal = addIntField(box, "回复四分之一心 (-1~160)", it.heartsHeal, -1, 160, null, null);
                final int[] fxHash = {it.effectHash};
                TextView fxTv = addPickerRow(box, "料理效果", findOptionLabel(catalog.foodEffects, fxHash[0]), null);
                EditText edLvl = addIntField(box, "效果倍率", it.effectMultiplier, 0, 250, null, null);
                EditText edTime = addIntField(box, "持续秒数", it.effectTime, 0, 59999, null, null);
                fxTv.setOnClickListener(Feel.row(v -> {
                    String[] labels = new String[catalog.foodEffects.size()];
                    for (int i = 0; i < catalog.foodEffects.size(); i++) labels[i] = catalog.foodEffects.get(i).label;
                    new AlertDialog.Builder(a).setTitle("选择料理效果").setItems(labels, (d, w) -> {
                        fxHash[0] = catalog.foodEffects.get(w).hash;
                        fxTv.setText(catalog.foodEffects.get(w).label + " ▾");
                    }).show();
                }));
                applyAction[0] = () -> {
                    it.quantity = parseIntRange(edQty, it.quantity, 1, 999);
                    it.heartsHeal = parseIntRange(edHeal, it.heartsHeal, -1, 160);
                    it.effectHash = fxHash[0];
                    it.effectMultiplier = parseIntRange(edLvl, it.effectMultiplier, 0, 250);
                    it.effectTime = parseIntRange(edTime, it.effectTime, 0, 59999);
                    markDirty();
                    refresh.run();
                };
            } else {
                TotkSave.ItemEntry it = itemAt(cat, index);
                boolean countable = !"key".equals(cat) || catalog.isKeyCountable(it.id);
                if (countable) {
                    int maxQ = catalog.maxQuantityOf(it.id);
                    PUi.add(box, PUi.divider(a), 10);
                    final EditText[] qtyRef = new EditText[1];
                    EditText edQty = addIntField(box, "数量 (1~" + maxQ + ")", Math.max(1, it.quantity), 1, maxQ, String.valueOf(Math.min(maxQ, 999)), () -> {
                        if (qtyRef[0] != null) qtyRef[0].setText(String.valueOf(Math.min(maxQ, 999)));
                    });
                    qtyRef[0] = edQty;
                    applyAction[0] = () -> {
                        it.quantity = parseIntRange(edQty, it.quantity, 1, maxQ);
                        markDirty();
                        refresh.run();
                    };
                } else {
                    PUi.add(box, PUi.small(a, "此重要物品无堆叠数量属性。"), 8);
                    applyAction[0] = refresh;
                }
            }

            AlertDialog dlg = PUi.sheet(a, "编辑物品", box)
                    .setPositiveButton("确定", (d, w) -> { if (applyAction[0] != null) applyAction[0].run(); })
                    .setNegativeButton("取消", null)
                    .setNeutralButton("删除", (d, w) -> {
                        if (save.removeAt(cat, index)) {
                            markDirty();
                            refresh.run();
                        }
                    })
                    .create();
            dlgRef[0] = dlg;
            dlg.show();
        }

        private void openCatalogPicker(String cat, String title, boolean allowClear, Consumer<String> onPick) {
            List<String> source = "fusable".equals(cat) ? catalog.fusableItems : catalog.availableIds(cat);
            LinearLayout box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);

            EditText search = new EditText(a);
            search.setHint("输入中文名或英文 ID 筛选…");
            search.setSingleLine(true);
            search.setTextSize(14);
            search.setTextColor(PUi.col(a, R.color.bn_text));
            search.setHintTextColor(PUi.col(a, R.color.bn_text_2));
            search.setPadding(PUi.dp(a, 12), PUi.dp(a, 8), PUi.dp(a, 12), PUi.dp(a, 8));
            search.setBackground(PUi.round(PUi.col(a, R.color.bn_tint), PUi.dp(a, 12), PUi.col(a, R.color.bn_card_stroke), PUi.dp(a, 1)));
            box.addView(search, PUi.fill());

            ScrollView sv = new ScrollView(a);
            LinearLayout list = new LinearLayout(a);
            list.setOrientation(LinearLayout.VERTICAL);
            sv.addView(list);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, PUi.dp(a, 360));
            slp.topMargin = PUi.dp(a, 8);
            box.addView(sv, slp);

            AlertDialog dlg = PUi.sheet(a, title, box).setNegativeButton("取消", null).create();
            final int[] limit = {60};

            Runnable[] renderList = new Runnable[1];
            renderList[0] = () -> {
                list.removeAllViews();
                if (allowClear) {
                    PUi.Setting clr = new PUi.Setting(a, "✖", "无余料融合（清除融合）", Feel.row(v -> {
                        dlg.dismiss();
                        onPick.accept("");
                    }));
                    list.addView(clr.view);
                }
                String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
                List<String> matched = new ArrayList<>();
                for (String id : source) {
                    String name = catalog.nameOf(id);
                    if (q.isEmpty() || name.toLowerCase(Locale.ROOT).contains(q) || id.toLowerCase(Locale.ROOT).contains(q)) {
                        matched.add(id);
                    }
                }
                int shown = Math.min(limit[0], matched.size());
                for (int i = 0; i < shown; i++) {
                    String id = matched.get(i);
                    LinearLayout row = PUi.row(a);
                    row.setPadding(PUi.dp(a, 8), PUi.dp(a, 6), PUi.dp(a, 8), PUi.dp(a, 6));
                    row.setBackground(PUi.ripple(a, PUi.round(Color.TRANSPARENT, PUi.dp(a, 10), 0, 0)));
                    row.setClickable(true);
                    row.setFocusable(true);
                    row.setOnClickListener(Feel.row(v -> {
                        dlg.dismiss();
                        onPick.accept(id);
                    }));
                    ImageView iv = new ImageView(a);
                    iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    String ik = "fusable".equals(cat) ? catalog.fusableIconKey(id) : catalog.iconKey(cat, id, 0, 0, save.parasailPatternHash);
                    TotkIcons.loadInto(a, iv, ik);
                    row.addView(iv, new LinearLayout.LayoutParams(PUi.dp(a, 36), PUi.dp(a, 36)));
                    LinearLayout col = new LinearLayout(a);
                    col.setOrientation(LinearLayout.VERTICAL);
                    col.setPadding(PUi.dp(a, 10), 0, 0, 0);
                    TextView n = PUi.text(a, catalog.nameOf(id), 14, R.color.bn_text, 600);
                    n.setSingleLine(true);
                    n.setEllipsize(TextUtils.TruncateAt.END);
                    col.addView(n);
                    TextView sub = PUi.small(a, id);
                    sub.setTextSize(11);
                    sub.setSingleLine(true);
                    col.addView(sub);
                    row.addView(col, PUi.weight());
                    list.addView(row);
                }
                if (matched.size() > shown) {
                    Button more = PUi.button(a, "显示更多（还有 " + (matched.size() - shown) + " 项）", PUi.Kind.TONAL, v -> {
                        limit[0] += 80;
                        renderList[0].run();
                    });
                    PUi.add(list, more, 8);
                }
            };

            search.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable s) {
                    limit[0] = 60;
                    renderList[0].run();
                }
            });

            renderList[0].run();
            dlg.show();
        }

        private String findOptionLabel(List<TotkCatalog.Option> opts, int hash) {
            for (TotkCatalog.Option o : opts) if (o.hash == hash) return o.label;
            return TotkMurmur3.hex(hash);
        }

        private TotkSave.EquipmentEntry equipAt(String cat, int idx) {
            if ("weapons".equals(cat)) return save.weapons.get(idx);
            if ("bows".equals(cat)) return save.bows.get(idx);
            return save.shields.get(idx);
        }

        private List<TotkSave.ItemEntry> itemList(String cat) {
            switch (cat) {
                case "arrows": return save.arrows;
                case "materials": return save.materials;
                case "food": return save.food;
                case "devices": return save.devices;
                case "key": return save.keyItems;
                default: return null;
            }
        }

        private TotkSave.ItemEntry itemAt(String cat, int idx) {
            List<TotkSave.ItemEntry> l = itemList(cat);
            return l.get(idx);
        }

        private String itemIdAt(String cat, int idx) {
            if ("weapons".equals(cat) || "bows".equals(cat) || "shields".equals(cat)) return equipAt(cat, idx).id;
            if ("armors".equals(cat)) return save.armors.get(idx).id;
            return itemAt(cat, idx).id;
        }

        private String iconKeyAt(String cat, int idx) {
            if ("weapons".equals(cat) || "bows".equals(cat) || "shields".equals(cat)) {
                return catalog.iconKey(cat, equipAt(cat, idx).id, 0, 0, save.parasailPatternHash);
            }
            if ("armors".equals(cat)) {
                TotkSave.ArmorEntry aEntry = save.armors.get(idx);
                return catalog.iconKey("armors", aEntry.id, aEntry.dyeColorHash, 0, save.parasailPatternHash);
            }
            TotkSave.ItemEntry it = itemAt(cat, idx);
            return catalog.iconKey(cat, it.id, 0, it.effectHash, save.parasailPatternHash);
        }

        private String badgeAt(String cat, int idx) {
            if ("weapons".equals(cat) || "bows".equals(cat) || "shields".equals(cat)) {
                TotkSave.EquipmentEntry e = equipAt(cat, idx);
                if (e.modifierHash == TotkMurmur3.hash32("DurabilityUpPlus") && e.modifierValue >= TotkSave.INFINITE_DURABILITY_VALUE) {
                    return "∞";
                }
                return String.valueOf(e.durability);
            }
            if ("armors".equals(cat)) return "";
            TotkSave.ItemEntry it = itemAt(cat, idx);
            if ("key".equals(cat) && !catalog.isKeyCountable(it.id)) return "";
            return it.quantity >= 0 ? ("×" + it.quantity) : "";
        }
    }
}
