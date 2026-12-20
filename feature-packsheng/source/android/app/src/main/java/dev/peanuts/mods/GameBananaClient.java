package dev.peanuts.mods;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Small, TotK-only GameBanana v11 client. No third-party desktop runtime is used. */
public final class GameBananaClient {
    private GameBananaClient() {}

    public static final int TOTK_GAME_ID = 7617;
    private static final String API = "https://gamebanana.com/apiv11/";
    private static final int TIMEOUT_MS = 15_000;
    private static final int MAX_REDIRECTS = 5;
    private static final long MAX_DOWNLOAD_BYTES = 16L * 1024 * 1024 * 1024;
    private static final long DISK_RESERVE_BYTES = 8L * 1024 * 1024;
    private static final int BUFFER_SIZE = 256 * 1024;

    public static final class Record {
        public final long id;
        public final String name;
        public final String version;
        public final String submitter;
        public final String profileUrl;
        public final String previewUrl;
        public final boolean obsolete;
        Record(long id, String name, String version, String submitter, String profileUrl, String previewUrl, boolean obsolete) {
            this.id = id; this.name = name; this.version = version; this.submitter = submitter;
            this.profileUrl = profileUrl; this.previewUrl = previewUrl; this.obsolete = obsolete;
        }
    }

    public static final class Feed {
        public final List<Record> records;
        public final int page;
        public final int totalRecords;
        public final int perPage;
        public Feed(List<Record> records, int page, int totalRecords, int perPage) {
            this.records = records; this.page = page; this.totalRecords = totalRecords; this.perPage = perPage;
        }
        public int pageCount() { return perPage <= 0 ? 1 : Math.max(1, (totalRecords + perPage - 1) / perPage); }
    }

    public static final class FileRecord {
        public final long id;
        public final String name;
        public final String description;
        public final String downloadUrl;
        public final String checksum;
        public final boolean recommended;
        public final boolean archived;
        FileRecord(long id, String name, String description, String downloadUrl, String checksum, boolean recommended, boolean archived) {
            this.id = id; this.name = name; this.description = description; this.downloadUrl = downloadUrl;
            this.checksum = checksum; this.recommended = recommended; this.archived = archived;
        }
    }

    public static final class Submission {
        public final long id;
        public final String name;
        public final String version;
        public final String author;
        public final String text;
        public final String description;
        public final String profileUrl;
        public final int likes;
        public final int downloads;
        public final List<String> previews;
        public final List<FileRecord> files;
        public Submission(long id, String name, String version, String author, String text, String description,
                          String profileUrl, int likes, int downloads, List<String> previews, List<FileRecord> files) {
            this.id = id; this.name = name; this.version = version; this.author = author; this.text = text;
            this.description = description; this.profileUrl = profileUrl; this.likes = likes; this.downloads = downloads;
            this.previews = previews; this.files = files;
        }
    }

    public interface Progress { void onProgress(long done, long total); }

    public static Feed feed(String query, int page) throws IOException {
        if (page < 0 || page > 1000) throw new IOException("GameBanana 页码超出范围");
        String q = query == null ? "" : query.trim();
        if (!q.isEmpty() && q.codePointCount(0, q.length()) < 2) throw new IOException("搜索词至少需要 2 个字符");
        String path = GameBananaFeedUrl.path(TOTK_GAME_ID, q, page);
        JSONObject root = requestJson(API + path);
        JSONObject metadata = root.optJSONObject("_aMetadata");
        JSONArray records = root.optJSONArray("_aRecords");
        if (records == null) throw new IOException("GameBanana 列表响应缺少模组记录（_aRecords），请更新应用后重试");
        List<Record> items = new ArrayList<>();
        for (int i = 0; i < records.length(); i++) {
            JSONObject r = records.optJSONObject(i);
            if (r == null) continue;
            long id = r.optLong("_idRow", 0);
            String name = r.optString("_sName", "").trim();
            if (id <= 0 || name.isEmpty() || r.optBoolean("_bIsFlagged", false) || r.optBoolean("_bIsTrashed", false)) continue;
            String url = r.optString("_sProfileUrl", "");
            if (!isAllowedPageUrl(url)) url = "https://gamebanana.com/mods/" + id;
            items.add(new Record(id, name, r.optString("_sVersion", ""), nestedName(r.optJSONObject("_aSubmitter")),
                    url, firstPreview(r.optJSONObject("_aPreviewMedia")), r.optBoolean("_bIsObsolete", false)));
        }
        int totalRecords = metadata == null ? items.size() : metadata.optInt("_nRecordCount", items.size());
        if (records.length() > 0 && items.isEmpty()) throw new IOException("GameBanana 返回了模组记录，但应用无法识别其字段");
        return new Feed(items, page, totalRecords, metadata == null ? 30 : metadata.optInt("_nPerpage", 30));
    }

    public static Submission detail(long id) throws IOException {
        if (id <= 0) throw new IOException("GameBanana 模组 ID 无效");
        JSONObject root = requestJson(API + "Mod/" + id + "/ProfilePage");
        List<String> previews = previewUrls(root.optJSONObject("_aPreviewMedia"));
        List<FileRecord> files = new ArrayList<>();
        appendFiles(files, root.optJSONArray("_aFiles"), false);
        appendFiles(files, root.optJSONArray("_aArchivedFiles"), true);
        String url = root.optString("_sProfileUrl", "");
        if (!isAllowedPageUrl(url)) url = "https://gamebanana.com/mods/" + id;
        return new Submission(root.optLong("_idRow", id), root.optString("_sName", "GameBanana mod"),
                root.optString("_sVersion", ""), nestedName(root.optJSONObject("_aSubmitter")),
                root.optString("_sText", ""), root.optString("_sDescription", ""), url,
                root.optInt("_nLikeCount", 0), root.optInt("_nDownloadCount", 0), previews, files);
    }

    private static void appendFiles(List<FileRecord> out, JSONArray files, boolean archived) {
        if (files == null) return;
        for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.optJSONObject(i);
            if (f == null) continue;
            long id = f.optLong("_idRow", 0);
            String name = f.optString("_sFile", "").trim();
            String url = f.optString("_sDownloadUrl", "").trim();
            if (id <= 0 || name.isEmpty() || !isAllowedDownloadUrl(url)) continue;
            JSONArray integrations = f.optJSONArray("_aModManagerIntegrations");
            boolean recommended = false;
            if (integrations != null) for (int j = 0; j < integrations.length(); j++) {
                JSONObject x = integrations.optJSONObject(j);
                if (x != null && "TotkModManager".equals(x.optString("_sModManagerAlias", ""))) recommended = true;
            }
            out.add(new FileRecord(id, name, f.optString("_sDescription", ""), url,
                    f.optString("_sMd5Checksum", "").trim(), recommended, archived));
        }
    }

    public static File download(File staging, FileRecord file, Progress progress) throws IOException {
        if (staging == null || file == null || !isAllowedDownloadUrl(file.downloadUrl)) throw new IOException("GameBanana 下载地址无效");
        if (Files.isSymbolicLink(staging.toPath())) throw new IOException("下载暂存区不能是符号链接");
        if (!staging.isDirectory() && !staging.mkdirs()) throw new IOException("无法创建下载暂存区");
        if (Files.isSymbolicLink(staging.toPath())) throw new IOException("下载暂存区不能是符号链接");
        String name = safeFileName(file.name);
        File target = new File(staging, "gb-" + file.id + "-" + System.currentTimeMillis() + "-" + UUID.randomUUID() + "-" + name);
        if (!target.getCanonicalFile().getParentFile().equals(staging.getCanonicalFile())) throw new IOException("暂存文件路径越界");
        MessageDigest digest = checksum(file.checksum);
        File part = Files.createTempFile(staging.toPath(), ".gb-download-", ".part").toFile();
        HttpURLConnection connection = null;
        try {
            URL url = new URL(file.downloadUrl);
            connection = connect(url, 30_000, "application/octet-stream");
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) throw new IOException("GameBanana 下载失败：HTTP " + status);
            long total = connection.getContentLengthLong();
            if (total > MAX_DOWNLOAD_BYTES) throw new IOException("文件超过 16 GiB 下载上限");
            long available = staging.getUsableSpace();
            if (total >= 0 && available > 0 && total > available - DISK_RESERVE_BYTES)
                throw new IOException("设备可用空间不足；下载已停止以保留至少 8 MiB 空间");
            long done = 0;
            long lastReport = 0;
            byte[] buffer = new byte[BUFFER_SIZE];
            try (InputStream in = new BufferedInputStream(connection.getInputStream());
                 BufferedOutputStream out = new BufferedOutputStream(Files.newOutputStream(part.toPath()))) {
                int n;
                while ((n = in.read(buffer)) != -1) {
                    if (n == 0) continue;
                    done += n;
                    if (done > MAX_DOWNLOAD_BYTES) throw new IOException("文件超过 16 GiB 下载上限");
                    available = staging.getUsableSpace();
                    if (available > 0 && n > available - DISK_RESERVE_BYTES)
                        throw new IOException("设备可用空间不足；下载已停止以保留至少 8 MiB 空间");
                    out.write(buffer, 0, n);
                    if (digest != null) digest.update(buffer, 0, n);
                    long now = System.currentTimeMillis();
                    if (progress != null && (now - lastReport >= 180 || done == total)) { progress.onProgress(done, total); lastReport = now; }
                }
            }
            if (total >= 0 && done != total) throw new IOException("GameBanana 下载不完整：预期 " + total + " 字节，收到 " + done);
            if (progress != null) progress.onProgress(done, total > 0 ? total : done);
            if (digest != null) {
                String actual = hex(digest.digest());
                if (!actual.equalsIgnoreCase(file.checksum.trim())) throw new IOException("GameBanana 文件校验失败（MD5/SHA-256 不匹配）");
            }
            try { Files.move(part.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException e) { Files.move(part.toPath(), target.toPath()); }
            return target;
        } catch (IOException | RuntimeException e) {
            try { Files.deleteIfExists(part.toPath()); } catch (IOException ignored) {}
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException("GameBanana 下载中断：" + e.getMessage(), e);
        } finally {
            if (connection != null) connection.disconnect();
            try { Files.deleteIfExists(part.toPath()); } catch (IOException ignored) {}
        }
    }

    public static File stagingDir(File cacheDir) { return new File(cacheDir, "gamebanana/staging"); }

    public static boolean isZip(File file) { return file != null && file.getName().toLowerCase(Locale.ROOT).endsWith(".zip"); }

    /** Formats that the native mod importer can read directly from the staging area. ZIPs may also contain TKCL packages. */
    public static boolean isSupportedModArchive(File file) {
        if (file == null) return false;
        String name = file.getName().toLowerCase(Locale.ROOT);
        return name.endsWith(".zip") || name.endsWith(".tkcl");
    }

    private static JSONObject requestJson(String address) throws IOException {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(address);
            if (!"https".equalsIgnoreCase(url.getProtocol()) || !"gamebanana.com".equalsIgnoreCase(url.getHost())
                    || (url.getPort() != -1 && url.getPort() != 443))
                throw new IOException("GameBanana API 地址无效");
            connection = connect(url, TIMEOUT_MS, "application/json");
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) throw new IOException("GameBanana API 返回 HTTP " + status);
            if (!allowedHost(connection.getURL().getHost())) throw new IOException("API 重定向到了不受信任的域名");
            long length = connection.getContentLengthLong();
            if (length > 12L * 1024 * 1024) throw new IOException("GameBanana API 响应过大");
            try (InputStream in = connection.getInputStream()) {
                byte[] data = readBounded(in, 12 * 1024 * 1024);
                String json = new String(data, StandardCharsets.UTF_8);
                return new JSONObject(json);
            }
        } catch (JSONException e) { throw new IOException("GameBanana 返回了无法读取的数据", e); }
        finally { if (connection != null) connection.disconnect(); }
    }

    /** Follow redirects manually and validate every hop before making a request to it (never auto-follow an untrusted host). */
    private static HttpURLConnection connect(URL initial, int readTimeout, String accept) throws IOException {
        URL current = initial;
        for (int redirects = 0; redirects <= MAX_REDIRECTS; redirects++) {
            if (!"https".equalsIgnoreCase(current.getProtocol()) || !allowedHost(current.getHost())
                    || (current.getPort() != -1 && current.getPort() != 443))
                throw new IOException("GameBanana HTTPS 域名或端口不受信任");
            HttpURLConnection connection = (HttpURLConnection) current.openConnection();
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(readTimeout);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", "PeanutsNative/0.1 GameBanana client");
            connection.setRequestProperty("Accept", accept);
            int status;
            try { status = connection.getResponseCode(); }
            catch (IOException e) { connection.disconnect(); throw e; }
            if (!isRedirect(status)) return connection;
            String location = connection.getHeaderField("Location");
            connection.disconnect();
            if (location == null || location.trim().isEmpty()) throw new IOException("GameBanana 重定向缺少目标地址");
            if (redirects == MAX_REDIRECTS) throw new IOException("GameBanana 重定向次数超过安全上限");
            try { current = new URL(current, location); }
            catch (IOException e) { throw new IOException("GameBanana 重定向地址无效", e); }
        }
        throw new IOException("GameBanana 重定向失败");
    }

    private static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    private static byte[] readBounded(InputStream in, int max) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[32 * 1024]; int n;
        while ((n = in.read(buffer)) != -1) {
            if (n == 0) continue;
            if (out.size() + n > max) throw new IOException("GameBanana API 响应过大");
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private static String nestedName(JSONObject object) {
        return object == null ? "" : object.optString("_sName", "");
    }

    private static String firstPreview(JSONObject media) {
        List<String> all = previewUrls(media);
        return all.isEmpty() ? "" : all.get(0);
    }

    private static List<String> previewUrls(JSONObject media) {
        List<String> out = new ArrayList<>();
        JSONArray images = media == null ? null : media.optJSONArray("_aImages");
        if (images != null) for (int i = 0; i < images.length(); i++) {
            JSONObject image = images.optJSONObject(i);
            if (image == null) continue;
            String base = image.optString("_sBaseUrl", "").trim();
            String full = image.optString("_sFile", "").trim();
            if (!base.isEmpty() && !full.isEmpty()) {
                String url = base + "/" + full;
                if (isAllowedPageUrl(url)) out.add(url);
            }
        }
        return out;
    }

    private static boolean isAllowedPageUrl(String value) {
        try {
            URL u = new URL(value);
            return "https".equalsIgnoreCase(u.getProtocol()) && allowedHost(u.getHost()) && (u.getPort() == -1 || u.getPort() == 443);
        } catch (Exception e) { return false; }
    }

    private static boolean isAllowedDownloadUrl(String value) {
        try {
            URL u = new URL(value);
            return "https".equalsIgnoreCase(u.getProtocol()) && allowedHost(u.getHost()) && (u.getPort() == -1 || u.getPort() == 443);
        } catch (Exception e) { return false; }
    }

    private static boolean allowedHost(String host) {
        String h = host == null ? "" : host.toLowerCase(Locale.ROOT);
        return h.equals("gamebanana.com") || h.endsWith(".gamebanana.com");
    }

    private static String safeFileName(String value) {
        String s = value == null ? "" : value.replace('\\', '/');
        int slash = s.lastIndexOf('/');
        if (slash >= 0) s = s.substring(slash + 1);
        s = s.replaceAll("[^A-Za-z0-9._() -]", "_").trim();
        while (s.startsWith(".")) s = s.substring(1);
        if (s.isEmpty()) s = "download.zip";
        if (s.length() > 120) s = s.substring(s.length() - 120);
        return s;
    }

    private static MessageDigest checksum(String value) throws IOException {
        String v = value == null ? "" : value.trim();
        if (v.isEmpty()) return null;
        String algorithm;
        if (v.matches("(?i)[0-9a-f]{32}")) algorithm = "MD5";
        else if (v.matches("(?i)[0-9a-f]{64}")) algorithm = "SHA-256";
        else throw new IOException("GameBanana 提供了无法识别的校验值格式；为安全起见，已拒绝下载");
        try { return MessageDigest.getInstance(algorithm); }
        catch (NoSuchAlgorithmException e) { throw new IOException("设备不支持文件校验", e); }
    }

    private static String hex(byte[] bytes) {
        StringBuilder b = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) b.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return b.toString();
    }
}
