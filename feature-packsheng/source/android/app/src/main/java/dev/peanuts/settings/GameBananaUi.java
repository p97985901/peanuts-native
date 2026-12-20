package dev.peanuts.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.Html;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import dev.peanuts.mods.GameBananaClient;
import dev.peanuts.mods.GameBananaImagePolicy;
import dev.peanuts.mods.GameBananaImages;
import dev.peanuts.mods.GameBananaSearchQuery;
import dev.peanuts.mods.GameBananaTranslator;
import dev.peanuts.ui.PUi;

/** Native, TotK-only GameBanana feed/details/download UI. Downloads stay in staging until explicit ZIP install confirmation. */
public final class GameBananaUi {
    private GameBananaUi() {}

    public static void open(Activity a, String titleId, String gameName) {
        if (!"0100F2C0115B6000".equalsIgnoreCase(titleId)) {
            Toast.makeText(a, "GameBanana 模组浏览目前仅适用于《王国之泪》。", Toast.LENGTH_LONG).show();
            return;
        }
        new Browser(a, titleId, gameName).open();
    }

    private static final class Browser {
        /** GameBananaClient uses zero-based pages and accepts indexes 0 through 1000. */
        private static final int MAX_PAGE_NUMBER = 1001;

        private final Activity a;
        private final String titleId, gameName;
        private final Handler main = new Handler(Looper.getMainLooper());
        private final File staging;
        private Dialog dialog;
        private LinearLayout results;
        private TextView status, pageLabel, queryLabel;
        private EditText search;
        private Button previous, next;
        private int page, requestSerial;
        private int pageCount = 1;
        private String originalQuery = "", activeQuery = "";
        private boolean activeQueryTranslated, translationUnavailable;
        private boolean closed;

        Browser(Activity a, String titleId, String gameName) {
            this.a = a; this.titleId = titleId; this.gameName = gameName;
            staging = GameBananaClient.stagingDir(a.getCacheDir());
        }

        void open() {
            LinearLayout root = new LinearLayout(a);
            root.setOrientation(LinearLayout.VERTICAL);
            int pad = dp(16);
            root.setPadding(pad, dp(12), pad, dp(12));

            LinearLayout header = new LinearLayout(a);
            header.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = new TextView(a);
            title.setText("GameBanana · " + (gameName == null || gameName.trim().isEmpty() ? "《王国之泪》" : gameName));
            title.setTextSize(20);
            title.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
            header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            Button close = button("关闭", null);
            header.addView(close);
            root.addView(header);

            TextView translationNote = text("支持中文搜索：中文关键词会先尝试在设备端转为英文，首次使用需联网下载语言模型；失败时按原词搜索。模组名称、简介和文件说明也会尝试设备端中文翻译并缓存在本机。译文仅用于显示，不会改写下载文件名或 ZIP 内容。");
            translationNote.setTextSize(12);
            root.addView(translationNote, new LinearLayout.LayoutParams(-1, -2));

            search = new EditText(a);
            search.setSingleLine(true);
            search.setHint("搜索模组名称（至少 2 个字符）");
            root.addView(search, new LinearLayout.LayoutParams(-1, -2));
            queryLabel = new TextView(a);
            queryLabel.setTextSize(12);
            queryLabel.setVisibility(View.GONE);
            root.addView(queryLabel, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout actions = new LinearLayout(a);
            Button go = button("搜索", v -> beginSearch());
            Button refresh = button("最新模组", v -> { search.setText(""); beginSearch(); });
            Button shelf = button("下载暂存区", v -> showStaging());
            actions.addView(go, new LinearLayout.LayoutParams(0, -2, 1));
            actions.addView(refresh, new LinearLayout.LayoutParams(0, -2, 1));
            actions.addView(shelf, new LinearLayout.LayoutParams(0, -2, 1));
            root.addView(actions);

            status = new TextView(a);
            status.setTextSize(13);
            status.setPadding(0, dp(8), 0, dp(8));
            status.setText("正在连接 GameBanana…");
            root.addView(status);

            ScrollView scroll = new ScrollView(a);
            results = new LinearLayout(a);
            results.setOrientation(LinearLayout.VERTICAL);
            scroll.addView(results);
            root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

            LinearLayout paging = new LinearLayout(a);
            previous = button("上一页", v -> { if (page > 0) { page--; loadPage(); } });
            pageLabel = text("第 1 页");
            pageLabel.setGravity(Gravity.CENTER);
            pageLabel.setMinHeight(dp(48));
            pageLabel.setFocusable(true);
            pageLabel.setOnClickListener(v -> choosePage());
            next = button("下一页", v -> { if (page + 1 < selectablePageCount()) { page++; loadPage(); } });
            paging.addView(previous, new LinearLayout.LayoutParams(0, -2, 1));
            paging.addView(pageLabel, new LinearLayout.LayoutParams(0, -2, 1));
            paging.addView(next, new LinearLayout.LayoutParams(0, -2, 1));
            root.addView(paging);

            dialog = new Dialog(a);
            dialog.setContentView(root);
            dialog.setCancelable(true);
            dialog.setOnDismissListener(d -> { closed = true; requestSerial++; });
            close.setOnClickListener(v -> dialog.dismiss());
            dialog.show();
            Window w = dialog.getWindow();
            if (w != null) w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            beginSearch();
        }

        /** Starts a new search from the visible input; Chinese terms are translated before the feed request, with an original-term fallback. */
        private void beginSearch() {
            if (closed) return;
            originalQuery = search.getText() == null ? "" : search.getText().toString().trim();
            activeQuery = originalQuery;
            activeQueryTranslated = false;
            translationUnavailable = false;
            page = 0;
            int ticket = ++requestSerial;
            updatePageLabel(false);
            previous.setEnabled(false);
            next.setEnabled(false);
            results.removeAllViews();
            if (!originalQuery.isEmpty() && originalQuery.codePointCount(0, originalQuery.length()) < 2) {
                queryLabel.setVisibility(View.GONE);
                status.setText("搜索词至少需要 2 个字符。");
                results.addView(text("请输入更长的关键词后再点“搜索”。"));
                return;
            }
            if (GameBananaSearchQuery.needsEnglishTranslation(originalQuery)) {
                queryLabel.setVisibility(View.VISIBLE);
                queryLabel.setText("输入关键词：“" + originalQuery + "” · 正在转换为英文…");
                status.setText("正在转换中文搜索词…首次使用需联网下载中文→英文语言模型。");
                GameBananaTranslator.translateToEnglish(a, originalQuery, result -> {
                    if (closed || ticket != requestSerial) return;
                    activeQuery = GameBananaSearchQuery.translatedOrOriginal(originalQuery, result.text, result.available);
                    activeQueryTranslated = !activeQuery.equals(originalQuery);
                    translationUnavailable = !activeQueryTranslated;
                    updateQueryLabel();
                    String loading = activeQueryTranslated ? "正在以英文关键词搜索…"
                            : translationUnavailable ? "中文关键词转换不可用或未产生译文，改用原词搜索…" : "正在搜索…";
                    fetchPage(ticket, loading);
                });
                return;
            }
            updateQueryLabel();
            fetchPage(ticket, "正在加载 GameBanana 内容…");
        }

        /** Page changes keep the chosen actual query and do not translate the input again. */
        private void loadPage() {
            if (closed) return;
            int ticket = ++requestSerial;
            fetchPage(ticket, "正在加载 GameBanana 内容…");
        }

        private void fetchPage(int ticket, String loadingMessage) {
            if (closed || ticket != requestSerial) return;
            updatePageLabel(false);
            previous.setEnabled(page > 0);
            next.setEnabled(false);
            String query = activeQuery;
            int requestedPage = page;
            status.setText(loadingMessage + (query.isEmpty() ? "（离线时已下载暂存仍可查看）" : " 查询词：“" + query + "”"));
            results.removeAllViews();
            new Thread(() -> {
                try {
                    GameBananaClient.Feed feed = GameBananaClient.feed(query, requestedPage);
                    main.post(() -> {
                        if (closed || ticket != requestSerial) return;
                        pageCount = feed.pageCount();
                        updatePageLabel(true);
                        previous.setEnabled(page > 0);
                        next.setEnabled(page + 1 < selectablePageCount());
                        status.setText("本页 " + feed.records.size() + " 项 · 共 " + feed.totalRecords + " 项"
                                + (activeQuery.isEmpty() ? "" : " · 实际查询：“" + activeQuery + "”")
                                + " · GameBanana 游戏 ID " + GameBananaClient.TOTK_GAME_ID);
                        renderFeed(feed.records, feed.totalRecords == 0 && activeQueryTranslated);
                    });
                } catch (IOException | RuntimeException e) {
                    main.post(() -> {
                        if (closed || ticket != requestSerial) return;
                        status.setText("GameBanana 请求失败：" + shortError(e) + "。已下载文件仍可在“下载暂存区”管理。");
                        results.removeAllViews();
                        results.addView(text("检查网络后点“最新模组”重试；离线时不会改动已安装模组。"));
                    });
                }
            }, "peanuts-gamebanana-feed").start();
        }

        private void updateQueryLabel() {
            if (originalQuery.isEmpty()) {
                queryLabel.setVisibility(View.GONE);
                return;
            }
            queryLabel.setVisibility(View.VISIBLE);
            if (activeQueryTranslated) {
                queryLabel.setText("输入关键词：“" + originalQuery + "” · 实际查询：“" + activeQuery + "”");
            } else if (translationUnavailable) {
                queryLabel.setText("输入关键词：“" + originalQuery + "” · 英文转换不可用，已按原词查询：“" + activeQuery + "”");
            } else {
                queryLabel.setText("实际查询：“" + activeQuery + "”");
            }
        }

        private void searchOriginalQuery() {
            if (closed || originalQuery.isEmpty()) return;
            activeQuery = originalQuery;
            activeQueryTranslated = false;
            translationUnavailable = false;
            page = 0;
            updateQueryLabel();
            loadPage();
        }

        private int selectablePageCount() {
            return Math.min(Math.max(1, pageCount), MAX_PAGE_NUMBER);
        }

        private void updatePageLabel(boolean ready) {
            int currentPage = Math.max(1, page + 1);
            if (ready) {
                boolean canChoose = selectablePageCount() > 1;
                pageLabel.setText("第 " + currentPage + " / " + pageCount + " 页" + (canChoose ? "\n点按输入页码" : ""));
                pageLabel.setContentDescription("第 " + currentPage + " 页，共 " + pageCount + " 页。"
                        + (canChoose ? "点按输入页码跳转。" : ""));
                pageLabel.setEnabled(canChoose);
            } else {
                pageLabel.setText("第 " + currentPage + " 页");
                pageLabel.setContentDescription("第 " + currentPage + " 页，页码跳转暂不可用。");
                pageLabel.setEnabled(false);
            }
        }

        private void choosePage() {
            if (closed || a.isFinishing() || a.isDestroyed() || pageLabel == null || !pageLabel.isEnabled()) return;
            int maximum = selectablePageCount();
            EditText input = new EditText(a);
            input.setSingleLine(true);
            input.setInputType(InputType.TYPE_CLASS_NUMBER);
            input.setSelectAllOnFocus(true);
            input.setHint("1–" + maximum);
            input.setText(Integer.toString(page + 1));
            input.setSelection(input.length());

            AlertDialog pageDialog = new AlertDialog.Builder(a)
                    .setTitle("跳转到页码")
                    .setMessage("请输入 1 到 " + maximum + " 之间的页码；当前搜索词会保留。")
                    .setView(input)
                    .setPositiveButton("跳转", null)
                    .setNegativeButton("取消", null)
                    .create();
            pageDialog.setOnShowListener(ignored -> pageDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String value = input.getText() == null ? "" : input.getText().toString().trim();
                final int targetPage;
                try {
                    targetPage = Integer.parseInt(value);
                } catch (NumberFormatException e) {
                    input.setError("请输入 1 到 " + maximum + " 之间的整数");
                    return;
                }
                if (targetPage < 1 || targetPage > maximum) {
                    input.setError("页码范围：1–" + maximum);
                    return;
                }
                if (targetPage != page + 1) {
                    page = targetPage - 1;
                    pageDialog.dismiss();
                    loadPage();
                } else {
                    pageDialog.dismiss();
                }
            }));
            pageDialog.show();
            input.requestFocus();
            Window window = pageDialog.getWindow();
            if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }

        private void renderFeed(List<GameBananaClient.Record> records, boolean offerOriginalQuery) {
            results.removeAllViews();
            if (records.isEmpty()) {
                results.addView(text("没有找到模组。可尝试较短的搜索词。"));
                if (offerOriginalQuery) {
                    results.addView(text("英文查询没有结果；也可以直接使用你输入的中文关键词搜索。"));
                    results.addView(button("按原始关键词搜索：“" + originalQuery + "”", v -> searchOriginalQuery()),
                            new LinearLayout.LayoutParams(-1, -2));
                }
                return;
            }
            for (GameBananaClient.Record record : records) {
                LinearLayout row = new LinearLayout(a);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(8), dp(9), dp(8), dp(9));
                TextView name = text(record.name + (record.obsolete ? "  ·  已标记过时" : ""));
                name.setTextSize(16);
                name.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
                row.addView(name);
                TextView originalName = text("");
                originalName.setTextSize(12);
                originalName.setVisibility(View.GONE);
                row.addView(originalName);
                GameBananaTranslator.translate(a, record.name, translated -> {
                    if (closed || row.getParent() != results || !translated.translated) return;
                    name.setText(translated.text + (record.obsolete ? "  ·  已标记过时" : ""));
                    originalName.setText("原文：" + record.name);
                    originalName.setVisibility(View.VISIBLE);
                });
                String detail = (record.submitter.isEmpty() ? "" : "作者：" + record.submitter)
                        + (record.version.isEmpty() ? "" : "　版本：" + record.version);
                row.addView(text(detail.isEmpty() ? "点按查看模组详情和文件" : detail + "\n点按查看详情与下载文件"));
                row.setBackground(PUi.ripple(a, PUi.round(PUi.col(a, dev.nxnative.android.R.color.bn_card), dp(8), 0, 0)));
                row.setFocusable(true);
                row.setOnClickListener(v -> loadDetail(record));
                results.addView(row, new LinearLayout.LayoutParams(-1, -2));
                View divider = new View(a);
                divider.setBackgroundColor(0x22333333);
                results.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
            }
        }

        private void loadDetail(GameBananaClient.Record record) {
            int ticket = ++requestSerial;
            status.setText("正在读取“" + record.name + "”详情…");
            new Thread(() -> {
                try {
                    GameBananaClient.Submission submission = GameBananaClient.detail(record.id);
                    main.post(() -> { if (!closed && ticket == requestSerial) showDetail(submission); });
                } catch (IOException | RuntimeException e) {
                    main.post(() -> { if (!closed && ticket == requestSerial) showError("读取详情失败", e); });
                }
            }, "peanuts-gamebanana-detail").start();
        }

        private void showDetail(GameBananaClient.Submission submission) {
            LinearLayout body = new LinearLayout(a);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(dp(12), dp(8), dp(12), dp(8));
            String meta = (submission.author.isEmpty() ? "作者未知" : "作者：" + submission.author)
                    + (submission.version.isEmpty() ? "" : "\n版本：" + submission.version)
                    + "\n点赞：" + submission.likes + " · 下载：" + submission.downloads;
            body.addView(text(meta));

            TextView translationStatus = text("正在准备设备端中文译文；首次使用需联网下载语言模型…");
            translationStatus.setTextSize(12);
            body.addView(translationStatus);
            Button languageToggle = button("显示原文", null);
            body.addView(languageToggle, new LinearLayout.LayoutParams(-1, -2));
            List<TranslationField> fields = new ArrayList<>();
            List<PreviewSlot> previewSlots = new ArrayList<>();

            String description = plainText(submission.text.isEmpty() ? submission.description : submission.text);
            if (!description.isEmpty()) {
                TextView desc = text(description);
                desc.setTextIsSelectable(true);
                desc.setMaxLines(12);
                body.addView(desc, new LinearLayout.LayoutParams(-1, -2));
                fields.add(new TranslationField(desc, description));
            }
            if (!submission.previews.isEmpty()) {
                body.addView(text("预览图片："), new LinearLayout.LayoutParams(-1, -2));
                for (int i = 0; i < Math.min(4, submission.previews.size()); i++) {
                    String url = submission.previews.get(i);
                    FrameLayout frame = new FrameLayout(a);
                    frame.setBackgroundColor(0x11000000);
                    ImageView image = new ImageView(a);
                    image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    image.setContentDescription("预览图片 " + (i + 1));
                    image.setVisibility(View.GONE);
                    TextView placeholder = text("正在加载预览图片…");
                    placeholder.setGravity(Gravity.CENTER);
                    FrameLayout.LayoutParams imageParams = new FrameLayout.LayoutParams(-1, dp(240), Gravity.CENTER);
                    frame.addView(image, imageParams);
                    frame.addView(placeholder, new FrameLayout.LayoutParams(-1, dp(240), Gravity.CENTER));
                    LinearLayout.LayoutParams frameParams = new LinearLayout.LayoutParams(-1, dp(240));
                    frameParams.topMargin = dp(6);
                    body.addView(frame, frameParams);
                    image.setTag(url);
                    previewSlots.add(new PreviewSlot(url, image, placeholder));
                }
            }
            body.addView(text("\n下载文件（先下载到暂存区，不会自动安装）："));
            if (submission.files.isEmpty()) body.addView(text("此提交没有公开的可下载文件。"));
            for (GameBananaClient.FileRecord file : submission.files) {
                String label = (file.recommended ? "★ 推荐 · " : "") + (file.archived ? "存档文件 · " : "") + file.name;
                Button download = button(label, v -> confirmDownload(submission, file));
                download.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                body.addView(download, new LinearLayout.LayoutParams(-1, -2));
                String fileDescription = plainText(file.description);
                if (!fileDescription.isEmpty()) {
                    TextView fileDescriptionView = text(fileDescription);
                    fileDescriptionView.setTextIsSelectable(true);
                    body.addView(fileDescriptionView, new LinearLayout.LayoutParams(-1, -2));
                    fields.add(new TranslationField(fileDescriptionView, fileDescription));
                }
            }
            ScrollView scroll = new ScrollView(a);
            scroll.addView(body);
            AlertDialog detail = new AlertDialog.Builder(a).setTitle(submission.name).setView(scroll)
                    .setPositiveButton("关闭", null).setNeutralButton("GameBanana 网页", null).create();

            boolean[] showOriginal = {false};
            String[] translatedTitle = {null};
            int totalTranslations = fields.size() + 1;
            int[] remaining = {totalTranslations};
            int[] translatedCount = {0};
            int[] unavailableCount = {0};
            Runnable updateDisplay = () -> {
                detail.setTitle(!showOriginal[0] && translatedTitle[0] != null ? translatedTitle[0] : submission.name);
                for (TranslationField field : fields) field.show(showOriginal[0]);
                languageToggle.setText(showOriginal[0] ? "显示中文译文" : "显示原文");
            };
            Runnable updateStatus = () -> {
                int completed = totalTranslations - remaining[0];
                if (remaining[0] > 0) {
                    translationStatus.setText("正在翻译模组信息（" + completed + "/" + totalTranslations + "）；首次使用需联网下载语言模型…");
                } else if (unavailableCount[0] > 0) {
                    translationStatus.setText(translatedCount[0] > 0 ? "部分内容暂不可翻译，无法翻译的部分已显示原文。" : "当前设备无法使用中文翻译，已显示原文。稍后可重新打开详情再试。");
                } else if (translatedCount[0] > 0) {
                    translationStatus.setText("已使用设备端翻译；译文已缓存在本机。翻译不会改写下载文件名或 ZIP 内容。");
                } else {
                    translationStatus.setText("没有生成可显示的中文译文，当前显示原文。");
                }
            };
            languageToggle.setOnClickListener(v -> {
                showOriginal[0] = !showOriginal[0];
                updateDisplay.run();
            });
            detail.setOnShowListener(d -> detail.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(submission.profileUrl))); }
                catch (RuntimeException e) { Toast.makeText(a, "无法打开 GameBanana 网页", Toast.LENGTH_LONG).show(); }
            }));
            detail.show();

            for (PreviewSlot slot : previewSlots) GameBananaImages.load(a, slot.url, picture -> {
                if (!detail.isShowing() || !slot.url.equals(slot.image.getTag())) return;
                if (picture == null) {
                    slot.placeholder.setText("预览图片加载失败，点按打开原图");
                    slot.placeholder.setOnClickListener(v -> openPreviewOriginal(slot.url));
                    return;
                }
                slot.placeholder.setVisibility(View.GONE);
                slot.image.setVisibility(View.VISIBLE);
                slot.image.setImageBitmap(picture.bitmap);
                slot.image.setOnClickListener(v -> showPreviewImage(slot.url, picture));
            });

            GameBananaTranslator.translate(a, submission.name, result -> {
                if (!detail.isShowing()) return;
                if (result.translated) { translatedTitle[0] = result.text; translatedCount[0]++; }
                else if (!result.available) unavailableCount[0]++;
                remaining[0]--;
                updateDisplay.run();
                updateStatus.run();
            });
            for (TranslationField field : fields) GameBananaTranslator.translate(a, field.original, result -> {
                if (!detail.isShowing()) return;
                if (result.translated) { field.translated = result.text; translatedCount[0]++; }
                else if (!result.available) unavailableCount[0]++;
                remaining[0]--;
                updateDisplay.run();
                updateStatus.run();
            });
        }

        private void showPreviewImage(String url, GameBananaImages.Picture picture) {
            ImageView image = new ImageView(a);
            image.setImageBitmap(picture.bitmap);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setBackgroundColor(Color.BLACK);
            int screenHeight = a.getResources().getDisplayMetrics().heightPixels;
            int imageHeight = Math.max(dp(180), Math.min(dp(620), screenHeight * 3 / 4));
            image.setLayoutParams(new LinearLayout.LayoutParams(-1, imageHeight));
            AlertDialog viewer = new AlertDialog.Builder(a).setTitle("预览图片")
                    .setView(image).setPositiveButton("关闭", null).setNeutralButton("打开原图", null).create();
            viewer.setOnShowListener(d -> viewer.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> openPreviewOriginal(url)));
            viewer.show();
        }

        private void openPreviewOriginal(String url) {
            if (!GameBananaImagePolicy.allows(url)) {
                Toast.makeText(a, "预览图片地址无效", Toast.LENGTH_LONG).show();
                return;
            }
            try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
            catch (RuntimeException e) { Toast.makeText(a, "无法打开预览图片", Toast.LENGTH_LONG).show(); }
        }

        private static final class PreviewSlot {
            final String url;
            final ImageView image;
            final TextView placeholder;

            PreviewSlot(String url, ImageView image, TextView placeholder) {
                this.url = url;
                this.image = image;
                this.placeholder = placeholder;
            }
        }

        private static final class TranslationField {
            final TextView view;
            final String original;
            String translated;

            TranslationField(TextView view, String original) { this.view = view; this.original = original; }

            void show(boolean showOriginal) {
                view.setText(!showOriginal && translated != null ? translated : original);
            }
        }

        private void confirmDownload(GameBananaClient.Submission submission, GameBananaClient.FileRecord file) {
            String checksum = file.checksum.isEmpty() ? "GameBanana 未提供校验值；下载后仍会经过本地 ZIP / TKCL 格式、路径与资源限制检查。" : "下载会校验 GameBanana 提供的 MD5/SHA-256。";
            new AlertDialog.Builder(a).setTitle("下载到暂存区？").setMessage(file.name + "\n\n" + checksum
                            + "\n下载完成后不会自动安装或启用。")
                    .setPositiveButton("下载", (d, w) -> download(submission, file)).setNegativeButton("取消", null).show();
        }

        private void download(GameBananaClient.Submission submission, GameBananaClient.FileRecord file) {
            ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
            TextView progress = text("正在连接 GameBanana…");
            LinearLayout box = new LinearLayout(a);
            box.setPadding(dp(20), dp(12), dp(20), dp(12));
            box.setOrientation(LinearLayout.VERTICAL);
            box.addView(progress);
            box.addView(bar, new LinearLayout.LayoutParams(-1, dp(8)));
            AlertDialog progressDialog = new AlertDialog.Builder(a).setTitle("下载到 GameBanana 暂存区")
                    .setView(box).setNegativeButton("后台继续", null).create();
            progressDialog.setCancelable(false);
            progressDialog.show();
            new Thread(() -> {
                try {
                    File saved = GameBananaClient.download(staging, file, (done, total) -> main.post(() -> {
                        if (progressDialog.isShowing()) {
                            if (total > 0 && total <= Integer.MAX_VALUE) { bar.setIndeterminate(false); bar.setMax(1000); bar.setProgress((int) Math.min(1000, done * 1000 / total)); }
                            else bar.setIndeterminate(true);
                            progress.setText(total > 0 ? formatBytes(done) + " / " + formatBytes(total) : formatBytes(done));
                        }
                    }));
                    main.post(() -> {
                        if (progressDialog.isShowing()) progressDialog.dismiss();
                        if (closed) return;
                        status.setText("已下载并暂存：" + saved.getName() + "。需要在暂存区明确确认安装；安装后默认关闭。");
                        Toast.makeText(a, "GameBanana 文件已暂存，尚未安装或启用", Toast.LENGTH_LONG).show();
                    });
                } catch (IOException | RuntimeException e) {
                    main.post(() -> {
                        if (progressDialog.isShowing()) progressDialog.dismiss();
                        if (!closed) showError("下载失败", e);
                    });
                }
            }, "peanuts-gamebanana-download").start();
        }

        private void showStaging() {
            if (!staging.isDirectory()) {
                new AlertDialog.Builder(a).setTitle("下载暂存区").setMessage("暂存区为空。下载不会自动安装或启用模组。").setPositiveButton("确定", null).show();
                return;
            }
            File[] files = staging.listFiles(f -> f.isFile() && !f.getName().endsWith(".part"));
            if (files == null || files.length == 0) {
                new AlertDialog.Builder(a).setTitle("下载暂存区").setMessage("暂存区为空。下载不会自动安装或启用模组。").setPositiveButton("确定", null).show();
                return;
            }
            Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
            LinearLayout list = new LinearLayout(a);
            list.setOrientation(LinearLayout.VERTICAL);
            list.setPadding(dp(12), dp(6), dp(12), dp(6));
            for (File file : files) {
                LinearLayout item = new LinearLayout(a);
                item.setOrientation(LinearLayout.VERTICAL);
                item.addView(text(file.getName() + "\n" + formatBytes(file.length())));
                LinearLayout buttons = new LinearLayout(a);
                if (GameBananaClient.isSupportedModArchive(file)) {
                    Button install = button("确认安装（默认关闭）", v -> confirmInstall(file));
                    buttons.addView(install, new LinearLayout.LayoutParams(0, -2, 1));
                } else {
                    TextView unsupported = text("支持 ZIP（会检测其中的 TKCL）和 TKCL；7z/RAR 等格式保留在暂存区，不会假装安装成功。");
                    buttons.addView(unsupported, new LinearLayout.LayoutParams(0, -2, 1));
                }
                Button delete = button("删除", v -> confirmDeleteStage(file));
                buttons.addView(delete);
                item.addView(buttons);
                list.addView(item);
                View divider = new View(a);
                divider.setBackgroundColor(0x22333333);
                list.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
            }
            ScrollView scroll = new ScrollView(a);
            scroll.addView(list);
            new AlertDialog.Builder(a).setTitle("GameBanana 下载暂存区").setView(scroll).setPositiveButton("关闭", null).show();
        }

        private void confirmInstall(File file) {
            if (!GameBananaClient.isSupportedModArchive(file)) {
                showError("格式不支持", new IOException("安全导入器仅支持 ZIP / TKCL；此文件仍保留在暂存区。"));
                return;
            }
            new AlertDialog.Builder(a).setTitle("确认安装此下载？")
                    .setMessage("“" + file.getName() + "”将通过共享导入流程校验 ZIP / TKCL 元数据、归档路径、Title ID 和现有构建检查。ZIP 内检测到 TKCL 时会要求选择单个包与其选项，不会盲目混装。\n\n安装后默认关闭；原下载仍保留在暂存区。")
                    .setPositiveButton("安全导入", (d, w) -> {
                        if (!ModsSection.installGameBanana(a, titleId, file, file.getName()))
                            Toast.makeText(a, "当前游戏设置页已离开，返回该游戏后再确认安装。", Toast.LENGTH_LONG).show();
                        else if (dialog != null) dialog.dismiss();
                    }).setNegativeButton("取消", null).show();
        }

        private void confirmDeleteStage(File file) {
            new AlertDialog.Builder(a).setTitle("删除暂存文件？").setMessage(file.getName() + "\n已安装模组不会受影响。")
                    .setPositiveButton("删除", (d, w) -> {
                        if (file.delete()) Toast.makeText(a, "暂存文件已删除", Toast.LENGTH_SHORT).show();
                        else Toast.makeText(a, "无法删除暂存文件", Toast.LENGTH_LONG).show();
                        showStaging();
                    }).setNegativeButton("取消", null).show();
        }

        private void showError(String title, Exception e) {
            if (a.isFinishing() || a.isDestroyed()) return;
            new AlertDialog.Builder(a).setTitle(title).setMessage(shortError(e)).setPositiveButton("确定", null).show();
        }

        private String shortError(Exception e) {
            String message = e.getMessage();
            if (message == null || message.isEmpty()) message = e.toString();
            return message.length() > 700 ? message.substring(0, 700) + "…" : message;
        }

        private Button button(String label, View.OnClickListener action) {
            Button b = new Button(a);
            b.setText(label);
            b.setAllCaps(false);
            if (action != null) b.setOnClickListener(action);
            return b;
        }

        private TextView text(String value) {
            TextView t = new TextView(a);
            t.setText(value);
            t.setTextSize(14);
            t.setPadding(dp(4), dp(4), dp(4), dp(4));
            return t;
        }

        private String plainText(String input) {
            if (input == null || input.trim().isEmpty()) return "";
            String clean = input.replaceAll("(?is)<script[^>]*>.*?</script>", " ").replaceAll("(?is)<style[^>]*>.*?</style>", " ");
            clean = Html.fromHtml(clean.replace("<br", "<br"), Html.FROM_HTML_MODE_LEGACY).toString();
            clean = clean.replaceAll("[ \\t]+", " ").replaceAll("\\n{3,}", "\n\n").trim();
            return clean.length() > 6000 ? clean.substring(0, 6000) + "…" : clean;
        }

        private String formatBytes(long bytes) {
            if (bytes < 1024) return bytes + " B";
            double value = bytes; String[] units = {"B", "KiB", "MiB", "GiB", "TiB"}; int unit = 0;
            while (value >= 1024 && unit < units.length - 1) { value /= 1024; unit++; }
            return new DecimalFormat("0.0").format(value) + " " + units[unit];
        }

        private int dp(float value) { return PUi.dp(a, value); }
    }
}
