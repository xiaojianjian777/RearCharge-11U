package com.tgwgroup.MiRearScreenSwitcher;

import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 副屏歌词服务：监听系统媒体会话，在 126×294 的副屏上显示「歌名 / 三行歌词 / 进度」。
 *
 * <p>与充电页共用同一块副屏，优先级约定：充电页在时让位给充电页（充电视觉信息更关键），
 * 拔电后若仍在放歌再回到歌词页。副屏常亮复用 {@link RearWakeController} 的背屏唤醒租约。</p>
 */
public class RearLyricService extends Service {
    private static final String TAG = "RearLyricService";
    private static final int NOTIFICATION_ID = 1001;
    private static final long TICK_MS = 100;
    /** 逐字高亮提前量：把进度往唱的方向推一点，抵掉取样与绘制延迟，看起来才跟得上。 */
    private static final long LIT_LEAD_MS = 180;

    private static volatile RearLyricService instance;

    private final Handler handler = new Handler(android.os.Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private RearLyricOverlay overlay;
    private RearLyricStore store;

    private MediaSessionManager sessions;
    private ComponentName listener;
    private RearLyricTimeline timeline;
    private String resolvedKey = "";
    private boolean resolving;
    private boolean permissionMissing;
    private volatile boolean destroyed;
    /** 最近一次拿到可用媒体会话的时间，用来跨过切歌瞬间的空窗。 */
    private long lastShowableAt;

    /** 用户从充电页主动下滑要的歌词页；上滑交还或停播即撤销。 */
    private volatile boolean manual;
    private String lastLoggedNote = "";
    private String lastLoggedTitle = "", lastLoggedArtist = "";
    /** 歌词行反查出来的真歌名：元数据标题还停在那句歌词上时用它替换显示。 */
    private String fixedLine = "", fixedTitle = "", fixedArtist = "";
    private Bitmap artwork;
    private String artworkKey = "";
    private static volatile boolean pendingManual;
    private String lastLoggedLine = "";

    /** 歌词解析放在工作线程，主线程只做取值与绘制。 */
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (destroyed) return;
            try { refresh(); } catch (RuntimeException error) { Log.w(TAG, "Lyric refresh failed", error); }
            // 副屏上正在显示歌词就按 100ms 刷（逐字点亮要跟得上），没显示时慢一点省电。
            boolean showing = overlay != null && overlay.showing();
            handler.postDelayed(this, showing ? TICK_MS : TICK_MS * 6);
        }
    };

    static boolean enabled(Context context) {
        return context.getSharedPreferences("mrss_settings", Context.MODE_PRIVATE)
                .getBoolean("lyric_rear_enabled", true);
    }

    static boolean notificationAccessGranted(Context context) {
        try {
            String flat = android.provider.Settings.Secure.getString(context.getContentResolver(),
                    "enabled_notification_listeners");
            if (flat == null) return false;
            return flat.contains(context.getPackageName() + "/" + RearLyricListener.class.getName())
                    || flat.contains(context.getPackageName() + "/.RearLyricListener");
        } catch (Exception error) {
            return false;
        }
    }

    static boolean running() {
        RearLyricService owner = instance;
        return owner != null && !owner.destroyed;
    }

    static void requestRefresh() {
        RearLyricService owner = instance;
        if (owner == null || owner.destroyed) return;
        owner.handler.removeCallbacks(owner.tick);
        owner.handler.post(owner.tick);
    }

    /** 歌词页左滑：上一首。 */
    static void skipPrevious() {
        RearLyricService owner = instance;
        if (owner == null || owner.destroyed) return;
        owner.mediaSkip(false);
    }

    /** 歌词页右滑：下一首。 */
    static void skipNext() {
        RearLyricService owner = instance;
        if (owner == null || owner.destroyed) return;
        owner.mediaSkip(true);
    }

    /** 歌词页双击：播放/暂停。 */
    static void togglePlayPause() {
        RearLyricService owner = instance;
        if (owner == null || owner.destroyed) return;
        owner.mediaToggle();
    }

    private void mediaSkip(boolean next) {
        MediaController controller = activeController();
        if (controller == null) {
            Log.w(TAG, "Skip ignored: no active media session");
            return;
        }
        try {
            if (next) controller.getTransportControls().skipToNext();
            else controller.getTransportControls().skipToPrevious();
            Log.i(TAG, next ? "Skip to next track" : "Skip to previous track");
        } catch (Exception error) {
            Log.w(TAG, "Skip failed", error);
        }
    }

    private void mediaToggle() {
        MediaController controller = activeController();
        if (controller == null) {
            Log.w(TAG, "Toggle ignored: no active media session");
            return;
        }
        try {
            PlaybackState state = controller.getPlaybackState();
            boolean playing = state != null && (state.getState() == PlaybackState.STATE_PLAYING
                    || state.getState() == PlaybackState.STATE_BUFFERING
                    || state.getState() == PlaybackState.STATE_CONNECTING);
            if (playing) controller.getTransportControls().pause();
            else controller.getTransportControls().play();
            Log.i(TAG, playing ? "Media paused from rear page" : "Media resumed from rear page");
        } catch (Exception error) {
            Log.w(TAG, "Toggle failed", error);
        }
    }

    /** 充电页下滑：把歌词页提到副屏最前面（服务没起就顺手拉起来）。 */
    static void showPage(android.content.Context context) {
        if (!enabled(context)) {
            Log.i(TAG, "Lyric page switch is off; ignore swipe down");
            return;
        }
        pendingManual = true;
        RearLyricService owner = instance;
        if (owner == null || owner.destroyed) {
            try {
                context.startForegroundService(new Intent(context, RearLyricService.class));
            } catch (Exception error) {
                Log.w(TAG, "Cannot start lyric service for swipe down", error);
            }
            return;
        }
        owner.manual = true;
        owner.requestRefresh();
    }

    /** 歌词页上滑：交还充电页。没插电时忽略，否则下一拍又会被拉回来。 */
    static void hidePage() {
        RearLyricService owner = instance;
        if (owner == null || owner.destroyed) return;
        if (ChargingService.chargeSnapshot() == null) return;
        owner.manual = false;
        owner.stopShowing();
        Log.i(TAG, "Lyric page handed back to charging panel");
    }

    /** 充电窗重新加进 WindowManager 会盖住歌词窗，此时把歌词页再提一层。 */
    static void onChargingOverlayShown() {
        RearLyricService owner = instance;
        if (owner == null || owner.destroyed || !owner.manual) return;
        if (owner.overlay != null) owner.overlay.hide();
        owner.overlay = null;
        owner.requestRefresh();
    }

    static void onListenerChanged() {
        RearLyricService owner = instance;
        if (owner == null) return;
        owner.permissionMissing = false;
        owner.requestRefresh();
    }

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        prefs = getSharedPreferences("mrss_settings", Context.MODE_PRIVATE);
        store = new RearLyricStore(this);
        sessions = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
        listener = new ComponentName(this, RearLyricListener.class);
        startForeground(NOTIFICATION_ID, RearScreenKeeperService.createServiceNotification(this));
        handler.post(tick);
        Log.d(TAG, "RearLyricService created");
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        handler.removeCallbacks(tick);
        handler.post(tick);
        return START_STICKY;
    }

    private void refresh() {
        if (pendingManual) {
            pendingManual = false;
            manual = true;
        }
        if (!prefs.getBoolean("lyric_rear_enabled", true)) {
            stopShowing();
            return;
        }
        // 充电页优先占屏，但不再是「直接不显示」：充电时歌词页先挂起，
        // 用户在充电页再往下滑一次就把它提到前面，再往上滑交还充电页。
        MediaController controller = activeController();
        // 暂停后仍留在副屏上（否则双击就没法再继续播放），只把真停播的收掉。
        // 切歌瞬间播放器会短暂没有可读会话，给 2.5s 宽限，别让页面闪回充电页。
        if (controller == null || !isShowable(controller)) {
            if (manual && SystemClock.elapsedRealtime() - lastShowableAt < 2500) return;
            stopShowing();
            return;
        }
        lastShowableAt = SystemClock.elapsedRealtime();
        MediaMetadata metadata = controller.getMetadata();
        String title = metadata == null ? "" : text(metadata.getString(MediaMetadata.METADATA_KEY_TITLE));
        String artist = metadata == null ? "" : text(metadata.getString(MediaMetadata.METADATA_KEY_ARTIST));
        if (title.isEmpty() && metadata != null && metadata.getDescription() != null
                && metadata.getDescription().getTitle() != null) {
            // 有些播放器把歌名塞在 description 里。
            title = text(metadata.getDescription().getTitle());
        }
        long duration = metadata == null ? 0 : metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
        String album = metadata == null ? "" : text(metadata.getString(MediaMetadata.METADATA_KEY_ALBUM));
        long position = position(controller);
        String packageName = String.valueOf(controller.getPackageName());
        // 上一轮用歌词行反查出了真歌名，但播放器的标题还停在那句歌词上时，直接换回真歌名。
        if (!fixedLine.isEmpty() && title.equals(fixedLine)) {
            title = fixedTitle;
            artist = fixedArtist;
        } else if (!fixedLine.isEmpty() && !title.contains(fixedLine)) {
            fixedLine = "";
            fixedTitle = "";
            fixedArtist = "";
        }

        // 小米音乐开了「桌面歌词」后，元数据里的 TITLE 是当前歌词行、ALBUM 是专辑名，
        // 真歌名只在它的媒体通知里：通知标题是歌名（可能被括号包住），正文是「歌手-专辑」。
        // 以前只认正文的「歌名-歌手-专辑」，遇到「歌手-专辑」两段式就会把专辑名（如 Star）
        // 当歌名，歌名错、歌词也查不到。
        String[] mediaNote = RearLyricListener.media(packageName);
        String noteTitle = stripDecorations(mediaNote[0]);
        String noteText = mediaNote[1];
        if (!mediaNote[0].equals(lastLoggedNote)) {
            lastLoggedNote = mediaNote[0];
            Log.i(TAG, "Media note: " + mediaNote[0] + " | " + mediaNote[1]
                    + " | unstable=" + isUnstable(packageName) + " metaTitle=" + title);
        }
        String noteSong = "", noteArtist = "";
        boolean songFromText = false;
        if (!noteText.isEmpty()) {
            String[] parts = noteText.split("-", 3);
            if (parts.length >= 3) {
                noteSong = stripDecorations(parts[0]);
                noteArtist = parts[1].trim();
                songFromText = !noteSong.isEmpty();
            } else if (parts.length == 2) {
                // 两段大概率是「歌手-专辑」，也可能是「歌名-歌手」，歌手能对上就用上。
                noteArtist = parts[0].trim();
            }
        }
        // 只有正文里没有歌名时才退回通知标题。桌面歌词开着时通知标题也会变成歌词行
        // （「要怎么附和 舍不得 又无可奈何」），拿它当歌名就全错了。
        String appLabel = packageName;
        boolean noteLooksLikeApp = noteTitle.equals(appLabel) || noteTitle.equals("正在播放")
                || (noteTitle.contains("音乐") && noteTitle.length() <= 6);
        if (!songFromText && !noteTitle.isEmpty() && noteTitle.length() <= 40 && !noteLooksLikeApp) {
            noteSong = noteTitle;
        }
        boolean artistMatches = artist.isEmpty() || noteArtist.isEmpty()
                || noteArtist.contains(artist) || artist.contains(noteArtist);
        if (!noteSong.isEmpty() && artistMatches && !noteSong.equals(title)) {
            if (!noteSong.equals(lastLoggedTitle) || !noteArtist.equals(lastLoggedArtist)) {
                Log.i(TAG, "Song from media notification = " + noteSong + " / " + noteArtist);
                lastLoggedTitle = noteSong;
                lastLoggedArtist = noteArtist;
            }
            title = noteSong;
            if (!noteArtist.isEmpty()) artist = noteArtist;
        } else if (isUnstable(packageName) && !album.isEmpty() && album.contains(" - ")) {
            // 老版本会从这里取歌名，但专辑字段常写成「专辑 - 歌手」，取出来的还是错的；
            // 现在交给歌词行反查（RearLyricStore.identifyByLine），这里只记日志不采用。
            Log.i(TAG, "Unstable session; album = " + album + " (ignored)");
        }

        String key = RearLyricStore.key(title, artist);
        if (!key.equals(artworkKey)) {
            artworkKey = key;
            artwork = coverOf(metadata);
            if (artwork != null) Log.i(TAG, "Artwork " + artwork.getWidth() + "x" + artwork.getHeight());
            else Log.i(TAG, "No artwork in metadata");
        }
        if (!key.equals(resolvedKey)) {
            resolvedKey = key;
            if (metadata != null) Log.i(TAG, "Metadata keys " + controller.getPackageName() + " -> " + metadata.keySet() + " | album=" + metadata.getString(MediaMetadata.METADATA_KEY_ALBUM));
            timeline = null;
            resolving = true;
            final String workerTitle = title, workerArtist = artist;
            final long workerDuration = duration;
            worker.execute(() -> {
                String songTitle = workerTitle, songArtist = workerArtist;
                boolean identified = false;
                RearLyricTimeline result = store.resolve(songTitle, songArtist, workerDuration);
                if (result.isEmpty()) {
                    // 播放器只给了歌词行（桌面歌词开着）又读不到通知时，用这句歌词反查歌名。
                    String[] guess = RearLyricStore.identifyByLine(songTitle);
                    if (guess != null) {
                        songTitle = guess[0];
                        songArtist = guess[1];
                        identified = true;
                        result = store.resolve(songTitle, songArtist, workerDuration);
                        if (!result.isEmpty()) {
                            Log.i(TAG, "Song identified by lyric line = " + songTitle + " / " + songArtist);
                        }
                    }
                }
                final String finalTitle = songTitle, finalArtist = songArtist;
                final String identifiedFrom = identified ? workerTitle : null;
                final RearLyricTimeline finalResult = result;
                handler.post(() -> {
                    if (destroyed || !key.equals(resolvedKey)) return;
                    if (identifiedFrom != null) {
                        fixedLine = identifiedFrom;
                        fixedTitle = finalTitle;
                        fixedArtist = finalArtist;
                    }
                    timeline = finalResult;
                    resolving = false;
                    if (finalResult.isEmpty()) Log.i(TAG, "No lyrics for " + finalTitle);
                });
            });
        }

        RearLyricTimeline active = timeline;
        String previous = "", current = "", next = "";
        float lineProgress = -1f;
        long[] charTimes = null;
        if (active != null && !active.isEmpty()) {
            int index = active.indexAt(position);
            RearLyricTimeline.Line line = active.line(index);
            current = line == null ? "" : line.text;
            RearLyricTimeline.Line before = active.line(index - 1);
            previous = before == null ? "" : before.text;
            RearLyricTimeline.Line after = active.line(index + 1);
            next = after == null ? "" : after.text;
            // 句内进度：本行开始 → 下一行开始（最后一行退到歌曲总时长）。
            if (line != null) {
                charTimes = line.charTimes;
                long start = line.startMs + active.offsetMs();
                long end = after != null ? after.startMs + active.offsetMs() : (duration > start ? duration : start + 3000);
                if (end > start) {
                    long sung = position + LIT_LEAD_MS - start;
                    lineProgress = Math.min(1f, Math.max(0f, sung * 1f / (end - start)));
                }
            }
        }
        String hint = "";
        if (active != null && active.isEmpty()) hint = "暂无歌词";
        else if (active == null) hint = "正在查找歌词…";

        // 查不到曲库时，把这类播放器自己滚动上报的标题当成歌词流来用，别只显示「暂无歌词」。
        if (current.isEmpty() && isUnstable(packageName)) {
            java.util.ArrayDeque<String> history = streamHistory.get(packageName);
            if (history != null && !history.isEmpty()) {
                current = stripSingerPrefix(history.peekFirst());
                previous = history.size() > 1 ? stripSingerPrefix(history.toArray(new String[0])[1]) : "";
                hint = "";
                charTimes = null; // 滚动上报的句子没有逐字时间
                lineProgress = -1f;
            }
        }

        float progress = duration > 0 ? Math.min(1f, Math.max(0f, position * 1f / duration)) : -1f;

        // 没插电时副屏没有充电页，歌词页可以直接用；插电时默认让充电页露脸，
        // 只有用户明确下滑要歌词才盖上去。
        boolean charging = ChargingService.chargeSnapshot() != null;
        if (!charging) manual = false;
        if (charging && !manual) {
            if (overlay != null) {
                overlay.hide();
                overlay = null;
            }
            Log.d(TAG, "Charging page in front; lyric page parked until swipe down");
            return;
        }
        ensureOverlay();
        if (overlay == null) return;
        overlay.setArtwork(artwork);
        overlay.setContent(title, artist, previous, current, next, progress, lineProgress,
                position + LIT_LEAD_MS, charTimes,
                format(position), duration > 0 ? format(duration) : "", hint);
        // 只在换行时记一条，便于现场排查「歌词不跟着走」。
        if (!current.equals(lastLoggedLine)) {
            lastLoggedLine = current;
            Log.i(TAG, "Lyric line [" + title + "] @" + format(position) + " -> " + current
                    + " (chars=" + (charTimes == null ? 0 : charTimes.length)
                    + ", frac=" + String.format(Locale.US, "%.2f", lineProgress) + ")");
        }

        // 只在真的在放歌时保持副屏常亮，暂停/停止就交还给系统超时逻辑。
        RearWakeController.acquireKeepingBright(this, this, () -> !destroyed
                && prefs.getBoolean("lyric_rear_enabled", true)
                && (ChargingService.chargeSnapshot() == null || manual));
    }

    private void ensureOverlay() {
        if (overlay != null && overlay.showing()) return;
        if (!RearLyricOverlay.permitted(this)) {
            Log.w(TAG, "Overlay permission missing");
            return;
        }
        overlay = new RearLyricOverlay(this);
        if (!overlay.show()) overlay = null;
    }

    private void stopShowing() {
        // 注意：这里不重置 manual。切歌的一瞬间播放器会短暂报 STOPPED/NONE，
        // 若把“用户主动要的歌词页”标记清掉，副屏就会退回充电页、再也回不来。
        // 真正要交还充电页由 hidePage() 负责（它自己清 manual）。
        if (overlay != null) {
            overlay.hide();
            overlay = null;
        }
        RearWakeController.release(this);
    }

    private MediaController activeController() {
        if (sessions == null) return null;
        try {
            List<MediaController> controllers = sessions.getActiveSessions(listener);
            if (controllers == null || controllers.isEmpty()) {
                permissionMissing = false;
                return null;
            }
            permissionMissing = false;
            MediaController stable = null, unstable = null, paused = null;
            for (MediaController candidate : controllers) {
                PlaybackState state = candidate.getPlaybackState();
                if (state == null) continue;
                int status = state.getState();
                String pkg = String.valueOf(candidate.getPackageName());
                String title = titleOf(candidate);
                trackStability(pkg, title, status);
                boolean shaky = isUnstable(pkg);
                if (status == PlaybackState.STATE_PLAYING || status == PlaybackState.STATE_BUFFERING
                        || status == PlaybackState.STATE_CONNECTING) {
                    if (shaky) { if (unstable == null) unstable = candidate; }
                    else if (stable == null) stable = candidate;
                } else if (status == PlaybackState.STATE_PAUSED && paused == null) {
                    paused = candidate;
                }
            }
            // 有的播放器（例如小米音乐开了桌面歌词）会把「当前歌词」当歌名滚动上报，
            // 这类会话歌名每秒都变，按歌名查歌词必然查不到，有稳定会话时优先稳定那个。
            return stable != null ? stable : (unstable != null ? unstable : paused);
        } catch (SecurityException error) {
            if (!permissionMissing) {
                Log.w(TAG, "Notification access missing; enable it to read media sessions");
                permissionMissing = true;
            }
            return null;
        } catch (Exception error) {
            Log.w(TAG, "Active session query failed", error);
            return null;
        }
    }

    private static String titleOf(MediaController controller) {
        MediaMetadata metadata = controller.getMetadata();
        if (metadata == null) return "";
        CharSequence title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
        return title == null ? "" : title.toString();
    }

    private final java.util.Map<String, long[]> stability = new java.util.HashMap<>();
    private final java.util.Map<String, String> stabilityTitle = new java.util.HashMap<>();
    private final java.util.Map<String, java.util.ArrayDeque<String>> streamHistory = new java.util.HashMap<>();

    /** 记录某包名下歌名的变化次数：窗口内变 3 次以上视为「歌词直通」类会话。 */
    private void trackStability(String pkg, String title, int status) {
        String previous = stabilityTitle.get(pkg);
        if (!title.equals(previous)) {
            stabilityTitle.put(pkg, title);
            long[] record = stability.get(pkg);
            long now = SystemClock.elapsedRealtime();
            if (record == null || now - record[1] > 120000L) {
                record = new long[]{1L, now};
            } else {
                record[0]++;
            }
            stability.put(pkg, record);
            if (!title.isEmpty() && !isCreditLine(title)) {
                java.util.ArrayDeque<String> history = streamHistory.get(pkg);
                if (history == null) { history = new java.util.ArrayDeque<>(); streamHistory.put(pkg, history); }
                if (!title.equals(history.peekFirst())) {
                    history.addFirst(title);
                    while (history.size() > 4) history.removeLast();
                }
            }
        }
    }

    private static final java.util.regex.Pattern CREDIT_LINE = java.util.regex.Pattern.compile(
            "^(作词|作曲|编曲|词|曲|制作人|制作|监制|出品|混音|录音|吉他|贝斯|鼓|和声|母带|统筹|发行|策划|OP|SP)\\s*[：:]");

    /** 播放器会把「曲：xxx」「编曲：xxx」这类制作信息也当歌词行发出来，滤掉免得抢屏。 */
    private static boolean isCreditLine(String line) {
        return CREDIT_LINE.matcher(line.trim()).find();
    }

    /** 通知标题常把歌名整句用括号括起来（小米音乐就是「(如果你也听说)」），去掉外层括号。 */
    private static String stripDecorations(String value) {
        String text = value == null ? "" : value.trim();
        while (text.length() >= 2) {
            char first = text.charAt(0), last = text.charAt(text.length() - 1);
            boolean wrapped = (first == '(' && last == ')') || (first == '（' && last == '）')
                    || (first == '[' && last == ']') || (first == '【' && last == '】')
                    || (first == '《' && last == '》');
            if (!wrapped) break;
            text = text.substring(1, text.length() - 1).trim();
        }
        return text;
    }

    private boolean isUnstable(String pkg) {
        long[] record = stability.get(pkg);
        return record != null && record[0] >= 3 && SystemClock.elapsedRealtime() - record[1] < 120000L;
    }

    /** 暂停也算“页面上该留着”，这样副屏双击还能继续播放。 */
    private static boolean isShowable(MediaController controller) {
        PlaybackState state = controller.getPlaybackState();
        if (state == null) return false;
        int status = state.getState();
        return status == PlaybackState.STATE_PLAYING || status == PlaybackState.STATE_BUFFERING
                || status == PlaybackState.STATE_CONNECTING || status == PlaybackState.STATE_PAUSED;
    }

    private static long position(MediaController controller) {
        PlaybackState state = controller.getPlaybackState();
        if (state == null) return 0;
        long base = state.getPosition();
        if (state.getState() != PlaybackState.STATE_PLAYING) return Math.max(0, base);
        long elapsed = SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime();
        float speed = state.getPlaybackSpeed();
        if (speed <= 0f) speed = 1f;
        return Math.max(0, base + (long) (elapsed * speed));
    }

    /** 播放器给的专辑封面：优先大图 ART，退而取 ALBUM_ART，过大就缩到 256 省内存。 */
    private static Bitmap coverOf(MediaMetadata metadata) {
        if (metadata == null) return null;
        Bitmap cover = metadata.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (cover == null) cover = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (cover == null) return null;
        try {
            if (cover.getWidth() > 256 || cover.getHeight() > 256) {
                float scale = 256f / Math.max(cover.getWidth(), cover.getHeight());
                cover = Bitmap.createScaledBitmap(cover,
                        Math.max(1, Math.round(cover.getWidth() * scale)),
                        Math.max(1, Math.round(cover.getHeight() * scale)), true);
            }
        } catch (Exception ignored) {
            // 缩图失败就用原图。
        }
        return cover;
    }

    /** 「Yumi：倔强 说不痛」这种带演唱者前缀的行，前缀是拉丁字母时去掉，中文冒号内容保留。 */
    private static String stripSingerPrefix(String line) {
        int colon = line.indexOf("：");
        if (colon <= 0 || colon > 8) return line;
        for (int i = 0; i < colon; i++) {
            if (line.charAt(i) > 127) return line;
        }
        return line.substring(colon + 1).trim();
    }

    private static String text(CharSequence value) {
        return value == null ? "" : value.toString().trim();
    }

    private static String format(long millis) {
        if (millis <= 0) return "00:00";
        long seconds = millis / 1000;
        long hours = seconds / 3600;
        return hours > 0
                ? String.format(Locale.getDefault(), "%d:%02d:%02d", hours, seconds / 60 % 60, seconds % 60)
                : String.format(Locale.getDefault(), "%02d:%02d", seconds / 60, seconds % 60);
    }

    @Override public void onDestroy() {
        destroyed = true;
        instance = null;
        handler.removeCallbacks(tick);
        worker.shutdownNow();
        stopShowing();
        stopForeground(true);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
