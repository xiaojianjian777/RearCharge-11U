package com.tgwgroup.MiRearScreenSwitcher;

import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 歌词来源：先用本地 LRC 文件，再退回 lrclib.net 的同步歌词，结果按歌名+歌手缓存到应用私有目录。
 *
 * <p>本地 LRC 放在 <code>Android/data/包名/files/lyrics/</code>，按
 * 「歌名.lrc」「歌手 - 歌名.lrc」「歌名 - 歌手.lrc」命名即可，不需要存储权限。</p>
 */
final class RearLyricStore {
    private static final String TAG = "RearLyricStore";
    private static final String ENDPOINT = "https://lrclib.net/api/get";
    private static final String NETEASE_SEARCH = "https://music.163.com/api/search/get?type=1&limit=10&s=";
    private static final String NETEASE_LYRIC = "https://music.163.com/api/song/lyric?lv=-1&kv=-1&tv=-1&yv=1&id=";
    private static final String UA = "Mozilla/5.0 (Linux; Android 14) RearCharge-11U/1.4 (rear screen lyrics)";
    private static final int TIMEOUT_MS = 8000;

    private final Context context;
    /** 同一首歌的解析结果在进程内缓存，避免每 500ms 的刷新都读盘。 */
    private final ConcurrentHashMap<String, RearLyricTimeline> memory = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> failures = new ConcurrentHashMap<>();

    RearLyricStore(Context context) {
        this.context = context.getApplicationContext();
    }

    static String key(String title, String artist) {
        return (title == null ? "" : title.trim()) + "|" + (artist == null ? "" : artist.trim());
    }

    File localDirectory() {
        File dir = context.getExternalFilesDir("lyrics");
        if (dir == null) dir = new File(context.getFilesDir(), "lyrics");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private File cacheDirectory() {
        File dir = new File(context.getFilesDir(), "lyrics-cache");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    /** 同步解析（调用方需放在工作线程）。durationMs 用来在网易云里认准同一首歌。 */
    RearLyricTimeline resolve(String title, String artist, long durationMs) {
        if (title == null || title.trim().isEmpty()) return RearLyricTimeline.empty();
        String key = key(title, artist);
        RearLyricTimeline cached = memory.get(key);
        if (cached != null) return cached;
        if (failures.containsKey(key)) return RearLyricTimeline.empty();

        RearLyricTimeline timeline = fromLocal(title, artist);
        if (timeline.isEmpty()) timeline = fromKaraokeCache(key);
        if (timeline.isEmpty()) timeline = fromNeteaseKaraoke(title, artist, durationMs, key);
        if (timeline.isEmpty()) timeline = fromKugou(title, artist, durationMs, key);
        if (timeline.isEmpty()) timeline = fromCache(key);
        if (timeline.isEmpty()) timeline = fromNetwork(title, artist, key);
        if (timeline.isEmpty()) {
            failures.put(key, "");
            return RearLyricTimeline.empty();
        }
        memory.put(key, timeline);
        return timeline;
    }

    private RearLyricTimeline fromLocal(String title, String artist) {
        try {
            File dir = localDirectory();
            List<String> names = new ArrayList<>();
            String cleanTitle = title.trim(), cleanArtist = artist == null ? "" : artist.trim();
            names.add(cleanTitle + ".lrc");
            if (!cleanArtist.isEmpty()) {
                names.add(cleanArtist + " - " + cleanTitle + ".lrc");
                names.add(cleanTitle + " - " + cleanArtist + ".lrc");
                names.add(cleanArtist + " - " + cleanTitle + ".LRC");
            }
            File[] files = dir.listFiles();
            if (files == null) return RearLyricTimeline.empty();
            for (File file : files) {
                String name = file.getName().toLowerCase(Locale.ROOT);
                for (String candidate : names) {
                    if (name.equals(candidate.toLowerCase(Locale.ROOT))) {
                        RearLyricTimeline parsed = RearLyricTimeline.parse(read(file));
                        if (!parsed.isEmpty()) {
                            Log.i(TAG, "Lyrics from local file " + file.getName());
                            return parsed;
                        }
                    }
                }
            }
            // 模糊匹配：文件名里包含歌名（例如「周杰伦-晴天.llrc」这种手写命名）。
            for (File file : files) {
                if (!file.getName().toLowerCase(Locale.ROOT).endsWith(".lrc")) continue;
                if (file.getName().toLowerCase(Locale.ROOT).contains(title.trim().toLowerCase(Locale.ROOT))) {
                    RearLyricTimeline parsed = RearLyricTimeline.parse(read(file));
                    if (!parsed.isEmpty()) {
                        Log.i(TAG, "Lyrics from fuzzy local file " + file.getName());
                        return parsed;
                    }
                }
            }
        } catch (Exception error) {
            Log.w(TAG, "Local lyric lookup failed", error);
        }
        return RearLyricTimeline.empty();
    }

    private RearLyricTimeline fromCache(String key) {
        try {
            File file = new File(cacheDirectory(), hash(key) + ".lrc");
            if (!file.exists()) return RearLyricTimeline.empty();
            return RearLyricTimeline.parse(read(file));
        } catch (Exception error) {
            return RearLyricTimeline.empty();
        }
    }

    private RearLyricTimeline fromNetwork(String title, String artist, String key) {
        try {
            String query = ENDPOINT + "?track_name=" + URLEncoder.encode(title, "UTF-8")
                    + "&artist_name=" + URLEncoder.encode(artist == null ? "" : artist, "UTF-8");
            HttpURLConnection connection = (HttpURLConnection) new URL(query).openConnection();
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestProperty("User-Agent", "RearCharge-11U/1.3.5 (Android rear screen lyrics)");
            connection.setRequestProperty("Accept", "application/json");
            int code = connection.getResponseCode();
            if (code != 200) {
                connection.disconnect();
                Log.i(TAG, "Lyrics not found on lrclib: HTTP " + code);
                return RearLyricTimeline.empty();
            }
            String body = read(connection.getInputStream());
            connection.disconnect();
            JSONObject json = new JSONObject(body);
            String synced = json.optString("syncedLyrics", "");
            if (synced == null || synced.trim().isEmpty()) {
                Log.i(TAG, "lrclib returned no synced lyrics for " + title);
                return RearLyricTimeline.empty();
            }
            RearLyricTimeline parsed = RearLyricTimeline.parse(synced);
            if (!parsed.isEmpty()) {
                File target = new File(cacheDirectory(), hash(key) + ".lrc");
                try (FileOutputStream out = new FileOutputStream(target)) {
                    out.write(synced.getBytes(StandardCharsets.UTF_8));
                }
                Log.i(TAG, "Lyrics from lrclib, " + parsed.size() + " lines");
            }
            return parsed;
        } catch (Exception error) {
            Log.w(TAG, "Remote lyric fetch failed: " + error.getMessage());
            return RearLyricTimeline.empty();
        }
    }

    private RearLyricTimeline fromKaraokeCache(String key) {
        try {
            File file = new File(cacheDirectory(), hash(key) + ".yrc");
            if (!file.exists()) return RearLyricTimeline.empty();
            RearLyricTimeline parsed = RearLyricTimeline.parseYrc(read(file));
            if (!parsed.isEmpty()) Log.i(TAG, "Karaoke lyrics from cache, " + parsed.size() + " lines");
            return parsed;
        } catch (Exception error) {
            return RearLyricTimeline.empty();
        }
    }

    /**
     * 网易云的 yrc 是逐字歌词（每个词有独立毫秒时间），这是能“按真人演唱逐字对齐”的来源。
     * 先按歌名+歌手搜，再用歌曲时长认准同一条，最后取 yrc；取不到就交回 lrclib 的整句歌词。
     */
    private RearLyricTimeline fromNeteaseKaraoke(String title, String artist, long durationMs, String key) {
        String id = null;
        try {
            String query = NETEASE_SEARCH + URLEncoder.encode((title + " " + (artist == null ? "" : artist)).trim(), "UTF-8");
            String body = httpGet(query, "https://music.163.com/");
            if (body == null) return RearLyricTimeline.empty();
            JSONObject json = new JSONObject(body);
            JSONObject result = json.optJSONObject("result");
            if (result == null) return RearLyricTimeline.empty();
            JSONArray songs = result.optJSONArray("songs");
            if (songs == null) return RearLyricTimeline.empty();
            String wanted = normalize(title), wantedArtist = normalize(artist == null ? "" : artist);
            long bestDelta = Long.MAX_VALUE;
            for (int i = 0; i < songs.length(); i++) {
                JSONObject song = songs.optJSONObject(i);
                if (song == null) continue;
                String name = normalize(song.optString("name"));
                String singer = "";
                JSONArray artists = song.optJSONArray("artists");
                if (artists != null && artists.length() > 0) {
                    JSONObject first = artists.optJSONObject(0);
                    if (first != null) singer = normalize(first.optString("name"));
                }
                boolean nameOk = name.equals(wanted) || name.contains(wanted) || wanted.contains(name);
                boolean artistOk = wantedArtist.isEmpty() || singer.contains(wantedArtist) || wantedArtist.contains(singer);
                if (!nameOk || !artistOk) continue;
                long songDuration = song.optLong("duration", 0);
                long delta = durationMs > 0 && songDuration > 0 ? Math.abs(songDuration - durationMs) : 0;
                // 时长差超过 10 秒基本是另一个版本（Live、翻唱），宁可不取。
                if (durationMs > 0 && songDuration > 0 && delta > 10000) continue;
                if (delta >= bestDelta) continue;
                bestDelta = delta;
                id = String.valueOf(song.optLong("id", 0));
            }
        } catch (Exception error) {
            Log.w(TAG, "NetEase search failed: " + error.getMessage());
            return RearLyricTimeline.empty();
        }
        if (id == null || id.equals("0")) {
            Log.i(TAG, "No karaoke candidate on NetEase for " + title);
            return RearLyricTimeline.empty();
        }
        try {
            String body = httpGet(NETEASE_LYRIC + id, "https://music.163.com/");
            if (body == null) return RearLyricTimeline.empty();
            JSONObject json = new JSONObject(body);
            JSONObject yrc = json.optJSONObject("yrc");
            String raw = yrc == null ? "" : yrc.optString("lyric", "");
            if (raw.trim().isEmpty()) {
                // 有些歌网易云只有整句歌词（没有逐字 yrc），有就先用，总比一无所获强。
                JSONObject lrc = json.optJSONObject("lrc");
                String plain = lrc == null ? "" : lrc.optString("lyric", "");
                if (!plain.trim().isEmpty()) {
                    RearLyricTimeline parsed = RearLyricTimeline.parse(plain);
                    if (!parsed.isEmpty()) {
                        File target = new File(cacheDirectory(), hash(key) + ".lrc");
                        try (FileOutputStream out = new FileOutputStream(target)) {
                            out.write(plain.getBytes(StandardCharsets.UTF_8));
                        }
                        Log.i(TAG, "Line lyrics from NetEase, " + parsed.size() + " lines (id " + id + ")");
                        return parsed;
                    }
                }
                Log.i(TAG, "NetEase has no yrc for " + title);
                return RearLyricTimeline.empty();
            }
            RearLyricTimeline parsed = RearLyricTimeline.parseYrc(raw);
            if (parsed.isEmpty()) return RearLyricTimeline.empty();
            File target = new File(cacheDirectory(), hash(key) + ".yrc");
            try (FileOutputStream out = new FileOutputStream(target)) {
                out.write(raw.getBytes(StandardCharsets.UTF_8));
            }
            Log.i(TAG, "Karaoke lyrics from NetEase, " + parsed.size() + " lines (id " + id + ")");
            return parsed;
        } catch (Exception error) {
            Log.w(TAG, "NetEase lyric fetch failed: " + error.getMessage());
            return RearLyricTimeline.empty();
        }
    }

    /**
     * 酷狗歌词：国内歌的覆盖率比 lrclib 高很多。它的 lrc 是 base64 过的整句时间轴，
     * 没有逐字时间，但至少能按句高亮、跟着唱；网易云有 yrc 时仍然优先 yrc。
     */
    private RearLyricTimeline fromKugou(String title, String artist, long durationMs, String key) {
        try {
            String keyword = (title + " " + (artist == null ? "" : artist)).trim();
            String search = "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword="
                    + URLEncoder.encode(keyword, "UTF-8") + "&duration=" + Math.max(0, durationMs) + "&hash=";
            String body = httpGet(search, "https://www.kugou.com/");
            if (body == null) return RearLyricTimeline.empty();
            JSONObject json = new JSONObject(body);
            JSONArray candidates = json.optJSONArray("candidates");
            if (candidates == null) {
                Log.i(TAG, "No Kugou candidate for " + title);
                return RearLyricTimeline.empty();
            }
            String wanted = normalize(title), wantedArtist = normalize(artist == null ? "" : artist);
            long bestDelta = Long.MAX_VALUE;
            long bestLength = -1;
            String id = null, accessKey = null;
            for (int i = 0; i < candidates.length(); i++) {
                JSONObject candidate = candidates.optJSONObject(i);
                if (candidate == null) continue;
                String name = normalize(candidate.optString("song"));
                String singer = normalize(candidate.optString("singer"));
                boolean nameOk = name.equals(wanted) || name.contains(wanted) || wanted.contains(name);
                boolean artistOk = wantedArtist.isEmpty() || singer.contains(wantedArtist) || wantedArtist.contains(singer);
                if (!nameOk || !artistOk) continue;
                long length = candidate.optLong("duration", 0);
                if (durationMs > 0) {
                    // 有真实时长就按时长挑，和播放器对不上 20 秒以上的候选（铃声、片段）直接丢。
                    long delta = length > 0 ? Math.abs(length - durationMs) : Long.MAX_VALUE / 2;
                    if (length > 0 && delta > 20000) continue;
                    if (delta >= bestDelta) continue;
                    bestDelta = delta;
                } else {
                    // 播放器没报时长时挑最长的那份，片段版歌词往往只有前奏几句。
                    if (length <= bestLength) continue;
                    bestLength = length;
                }
                id = candidate.optString("id", "");
                accessKey = candidate.optString("accesskey", "");
            }
            if (id == null || id.isEmpty() || accessKey == null || accessKey.isEmpty()) {
                Log.i(TAG, "No Kugou candidate for " + title);
                return RearLyricTimeline.empty();
            }
            String download = "https://lyrics.kugou.com/download?ver=1&client=pc&id=" + id
                    + "&accesskey=" + accessKey + "&fmt=lrc&charset=utf8";
            String payload = httpGet(download, "https://www.kugou.com/");
            if (payload == null) return RearLyricTimeline.empty();
            JSONObject downloadJson = new JSONObject(payload);
            String content = downloadJson.optString("content", "");
            if (content.isEmpty()) return RearLyricTimeline.empty();
            String lrc = new String(Base64.decode(content, Base64.DEFAULT), StandardCharsets.UTF_8);
            RearLyricTimeline parsed = RearLyricTimeline.parse(lrc);
            if (parsed.isEmpty() || parsed.size() < 4) return RearLyricTimeline.empty();
            File target = new File(cacheDirectory(), hash(key) + ".lrc");
            try (FileOutputStream out = new FileOutputStream(target)) {
                out.write(lrc.getBytes(StandardCharsets.UTF_8));
            }
            Log.i(TAG, "Line lyrics from Kugou, " + parsed.size() + " lines (id " + id + ")");
            return parsed;
        } catch (Exception error) {
            Log.w(TAG, "Kugou lyric fetch failed: " + error.getMessage());
            return RearLyricTimeline.empty();
        }
    }

    /**
     * 反查：拿一句歌词去搜歌。桌面歌词开着时播放器只把当前歌词行塞在元数据标题里，
     * 通知又可能读不到（通知使用权没连上），这时靠这句歌词把歌名/歌手找回来。
     *
     * @return {歌名, 歌手}；找不到返回 null。
     */
    static String[] identifyByLine(String line) {
        String clean = normalize(line == null ? "" : line);
        if (clean.length() < 5) return null;
        try {
            String search = "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword="
                    + URLEncoder.encode(line.trim(), "UTF-8") + "&duration=0&hash=";
            String body = httpGet(search, "https://www.kugou.com/");
            if (body == null) return null;
            JSONObject json = new JSONObject(body);
            JSONArray candidates = json.optJSONArray("candidates");
            if (candidates == null) return null;
            for (int i = 0; i < Math.min(candidates.length(), 6); i++) {
                JSONObject candidate = candidates.optJSONObject(i);
                if (candidate == null) continue;
                String id = candidate.optString("id", "");
                String accessKey = candidate.optString("accesskey", "");
                if (id.isEmpty() || accessKey.isEmpty()) continue;
                String lrc = kugouLrc(id, accessKey);
                if (lrc == null) continue;
                if (!normalize(lrc).contains(clean)) continue;
                String song = candidate.optString("song", "").trim();
                String singer = candidate.optString("singer", "").trim();
                if (song.isEmpty()) continue;
                Log.i(TAG, "Identified song by lyric line: " + song + " / " + singer);
                return new String[]{song, singer};
            }
        } catch (Exception error) {
            Log.w(TAG, "Identify by line failed: " + error.getMessage());
        }
        return null;
    }

    private static String kugouLrc(String id, String accessKey) throws IOException, JSONException {
        String download = "https://lyrics.kugou.com/download?ver=1&client=pc&id=" + id
                + "&accesskey=" + accessKey + "&fmt=lrc&charset=utf8";
        String payload = httpGet(download, "https://www.kugou.com/");
        if (payload == null) return null;
        JSONObject json = new JSONObject(payload);
        String content = json.optString("content", "");
        if (content.isEmpty()) return null;
        return new String(Base64.decode(content, Base64.DEFAULT), StandardCharsets.UTF_8);
    }

    private static String normalize(String value) {
        if (value == null) return "";
        StringBuilder builder = new StringBuilder();
        for (char c : value.toLowerCase(Locale.ROOT).toCharArray()) {
            if (Character.isLetterOrDigit(c)) builder.append(c);
        }
        return builder.toString();
    }

    private static String httpGet(String url, String referer) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(TIMEOUT_MS);
        connection.setReadTimeout(TIMEOUT_MS);
        connection.setRequestProperty("User-Agent", UA);
        connection.setRequestProperty("Referer", referer);
        connection.setRequestProperty("Accept", "application/json");
        int code = connection.getResponseCode();
        if (code != 200) {
            connection.disconnect();
            Log.i(TAG, "HTTP " + code + " for " + url);
            return null;
        }
        String body = read(connection.getInputStream());
        connection.disconnect();
        return body;
    }

    private static String read(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            return read(in);
        }
    }

    private static String read(InputStream in) throws IOException {
        StringBuilder builder = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) builder.append(line).append('\n');
        }
        return builder.toString();
    }

    private static String hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder();
            for (byte b : bytes) builder.append(String.format(Locale.ROOT, "%02x", b));
            return builder.toString();
        } catch (Exception error) {
            return Uri.encode(value);
        }
    }
}
