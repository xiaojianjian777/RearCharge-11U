package com.tgwgroup.MiRearScreenSwitcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * LRC 歌词的时间轴：解析 [mm:ss.xx] 时间标签，并按播放进度定位当前行。
 *
 * <p>纯 Java、不依赖 Android，便于用 javac + 断言离线校验（见 docs/11u 的验证说明）。</p>
 */
public final class RearLyricTimeline {

    /** 制作信息行（作词/作曲/编曲…），有些逐字歌词会把它当成普通句子带时间。 */
    private static final java.util.regex.Pattern CREDIT = java.util.regex.Pattern.compile(
            "^(作词|作曲|编曲|词|曲|制作人|制作|监制|出品|混音|录音|吉他|贝斯|鼓|和声|母带|统筹|发行|策划|OP|SP)\\s*[：:]");

    public static final class Line {
        public final long startMs;
        public final String text;
        /** 逐字时间（绝对毫秒，长度与 text 一致）；null 表示这句只有整句时间。 */
        public final long[] charTimes;

        Line(long startMs, String text) { this(startMs, text, null); }

        Line(long startMs, String text, long[] charTimes) {
            this.startMs = startMs;
            this.text = text;
            this.charTimes = charTimes;
        }
    }

    private final List<Line> lines;
    private final long offsetMs;

    private RearLyricTimeline(List<Line> lines, long offsetMs) {
        this.lines = lines;
        this.offsetMs = offsetMs;
    }

    public static RearLyricTimeline empty() {
        return new RearLyricTimeline(Collections.emptyList(), 0);
    }

    public int size() { return lines.size(); }

    public boolean isEmpty() { return lines.isEmpty(); }

    public Line line(int index) {
        return index < 0 || index >= lines.size() ? null : lines.get(index);
    }

    /** 歌词整体偏移（[offset:+120] 表示歌词需要提前 120ms 显示）。 */
    public long offsetMs() { return offsetMs; }

    /** 返回 positionMs 时应显示的歌词行号；还没到第一行返回 -1。 */
    public int indexAt(long positionMs) {
        if (lines.isEmpty()) return -1;
        long position = positionMs - offsetMs;
        int low = 0, high = lines.size() - 1, found = -1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            if (lines.get(mid).startMs <= position) {
                found = mid;
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return found;
    }

    /**
     * 解析 LRC 文本。容错处理：BOM、CRLF、[ar:]/[ti:] 等元信息、
     * 一行多个时间标签（[00:10.00][00:20.00]同一句）、[offset:±毫秒]、二分秒。
     */
    public static RearLyricTimeline parse(String raw) {
        if (raw == null) return empty();
        String text = raw.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n');
        List<Line> out = new ArrayList<>();
        long offset = 0;
        for (String sourceLine : text.split("\n")) {
            String line = sourceLine.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("[offset:")) {
                String value = line.substring(8).replace("]", "").trim();
                try { offset = Long.parseLong(value); } catch (NumberFormatException ignored) { }
                continue;
            }
            List<Long> stamps = new ArrayList<>();
            int cursor = 0;
            while (cursor < line.length() && line.charAt(cursor) == '[') {
                int end = line.indexOf(']', cursor);
                if (end < 0) break;
                Long time = parseStamp(line.substring(cursor + 1, end));
                if (time == null) break; // [ti:] [ar:] 这类标签不是时间，直接当整行跳过
                stamps.add(time);
                cursor = end + 1;
            }
            if (stamps.isEmpty()) continue;
            String content = line.substring(cursor).trim();
            if (content.isEmpty()) continue;
            for (Long stamp : stamps) out.add(new Line(stamp, content));
        }
        out.sort((a, b) -> Long.compare(a.startMs, b.startMs));
        // 连续重复的同一句（多标签写法偶尔会造成）只保留一条。
        List<Line> deduped = new ArrayList<>(out.size());
        for (Line candidate : out) {
            Line last = deduped.isEmpty() ? null : deduped.get(deduped.size() - 1);
            if (last != null && last.startMs == candidate.startMs && last.text.equals(candidate.text)) continue;
            deduped.add(candidate);
        }
        return new RearLyricTimeline(deduped, offset);
    }

    /**
     * 解析网易云 yrc（逐字歌词）：<code>[1000,2000](1000,150,0)你(1150,300,0)好</code>。
     * 外层是整句起点与时长，括号里是该词的起点、时长、固定为 0。
     * 词按字数均分，落到每个字上，得到逐字时间。
     */
    public static RearLyricTimeline parseYrc(String raw) {
        if (raw == null) return empty();
        String text = raw.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n');
        List<Line> out = new ArrayList<>();
        for (String sourceLine : text.split("\n")) {
            String line = sourceLine.trim();
            if (line.isEmpty() || line.charAt(0) != '[') continue;
            int close = line.indexOf(']');
            if (close < 0) continue;
            String[] head = line.substring(1, close).split(",");
            long start;
            try {
                start = Long.parseLong(head[0].trim());
            } catch (NumberFormatException error) {
                continue;
            }
            StringBuilder content = new StringBuilder();
            List<Long> times = new ArrayList<>();
            int cursor = close + 1;
            while (cursor < line.length()) {
                if (line.charAt(cursor) != '(') {
                    cursor++;
                    continue;
                }
                int wordClose = line.indexOf(')', cursor);
                if (wordClose < 0) break;
                String[] nums = line.substring(cursor + 1, wordClose).split(",");
                long wordStart = 0, wordDuration = 0;
                try {
                    wordStart = Long.parseLong(nums[0].trim());
                    if (nums.length > 1) wordDuration = Long.parseLong(nums[1].trim());
                } catch (NumberFormatException error) {
                    cursor = wordClose + 1;
                    continue;
                }
                cursor = wordClose + 1;
                int next = line.indexOf('(', cursor);
                if (next < 0) next = line.length();
                String word = line.substring(cursor, next);
                int length = word.length();
                for (int i = 0; i < length; i++) {
                    content.append(word.charAt(i));
                    times.add(wordStart + (length <= 1 ? 0L : wordDuration * i / length));
                }
                cursor = next;
            }
            // 去掉首尾空白，逐字时间要跟着一起裁，否则会和显示的文字错位。
            while (content.length() > 0 && Character.isWhitespace(content.charAt(0))) {
                content.deleteCharAt(0);
                times.remove(0);
            }
            while (content.length() > 0 && Character.isWhitespace(content.charAt(content.length() - 1))) {
                content.deleteCharAt(content.length() - 1);
                times.remove(times.size() - 1);
            }
            if (content.length() == 0) continue;
            // yrc 里通常把「作词：」「作曲：」也当成一行带时间，别让它顶到副屏上。
            if (CREDIT.matcher(content.toString().trim()).find()) continue;
            long[] charTimes = new long[times.size()];
            for (int i = 0; i < charTimes.length; i++) charTimes[i] = times.get(i);
            out.add(new Line(start, content.toString(), charTimes));
        }
        out.sort((a, b) -> Long.compare(a.startMs, b.startMs));
        List<Line> deduped = new ArrayList<>(out.size());
        for (Line candidate : out) {
            Line last = deduped.isEmpty() ? null : deduped.get(deduped.size() - 1);
            if (last != null && last.startMs == candidate.startMs && last.text.equals(candidate.text)) continue;
            deduped.add(candidate);
        }
        return new RearLyricTimeline(deduped, 0);
    }

    /** [mm:ss.xx] / [mm:ss:xx] / [hh:mm:ss.xx] / [mm:ss] → 毫秒，失败返回 null。 */    private static Long parseStamp(String stamp) {
        String[] parts = stamp.split(":");
        if (parts.length < 2 || parts.length > 3) return null;
        try {
            long hours = 0;
            int index = 0;
            if (parts.length == 3) hours = Long.parseLong(parts[index++].trim());
            long minutes = Long.parseLong(parts[index++].trim());
            String secondsText = parts[index].trim();
            double seconds;
            if (secondsText.contains(".")) {
                String[] sec = secondsText.split("\\.");
                long whole = Long.parseLong(sec[0]);
                String fraction = sec[1];
                while (fraction.length() < 3) fraction = fraction + "0";
                seconds = whole + Long.parseLong(fraction.substring(0, 3)) / 1000.0;
            } else {
                seconds = Long.parseLong(secondsText);
            }
            if (minutes < 0 || seconds < 0) return null;
            return ((hours * 60 + minutes) * 60 + (long) seconds) * 1000L
                    + Math.round((seconds - (long) seconds) * 1000);
        } catch (NumberFormatException error) {
            return null;
        }
    }
}
