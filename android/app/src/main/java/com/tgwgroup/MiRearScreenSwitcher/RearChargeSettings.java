package com.tgwgroup.MiRearScreenSwitcher;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class RearChargeSettings {
    static java.util.List<String> visibleMetrics(Map<String, Object> profile) {
        Set<Object> selected = new java.util.HashSet<>();
        if (Boolean.TRUE.equals(profile.get("showPower"))) selected.add("power");
        selected.add(profile.get("slot1")); selected.add(profile.get("slot2"));
        if ("ring".equals(profile.get("layout")) && Boolean.TRUE.equals(profile.get("showRing"))) selected.add("level");
        for (String name : new String[]{"Current", "Voltage", "Peak", "Average", "Elapsed", "Eta"})
            if (Boolean.TRUE.equals(profile.get("show" + name))) selected.add(name.toLowerCase(Locale.ROOT));
        if (Boolean.TRUE.equals(profile.get("showPower")) && "3s".equals(profile.get("smoothing"))) selected.remove("average");
        java.util.List<String> result = new java.util.ArrayList<>();
        for (String name : new String[]{"power", "level", "temperature", "current", "voltage", "peak", "average", "elapsed", "eta"})
            if (selected.contains(name)) result.add(name);
        return result;
    }
    static final String PREFERENCES = "rear_charge_panel";
    static final String[] LAYOUTS = {"classic", "trend", "ring"};
    private static final Pattern RGB = Pattern.compile("#[0-9A-Fa-f]{6}");
    private static final Set<String> METRICS = Set.of("none", "level", "temperature", "elapsed", "peak", "current", "voltage");

    static Map<String, Object> fromStored(Map<String, ?> stored) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("layout", isLayout(stored.get("layout")) ? stored.get("layout") : stored.isEmpty() ? "trend" : "classic");
        result.put("detailsEnabled", false);
        result.put("powerMultiplier", validMultiplier(stored.get("powerMultiplier")) ? stored.get("powerMultiplier") : "1.00");
        result.put("cellCount", validCells(stored.get("cellCount")) ? stored.get("cellCount") : "unknown");
        for (String layout : LAYOUTS) {
            Map<String, Object> profile = defaults(layout);
            for (Map.Entry<String, Object> entry : profile.entrySet()) {
                String key = entry.getKey();
                Object value = stored.get(layout + "." + key);
                if (value == null) value = legacyValue(stored, key);
                Object normalized = normalize(key, entry.getValue(), value);
                if (normalized != null) entry.setValue(normalized);
            }
            if (!hasData(layout, profile)) profile.put("showPower", true);
            for (Map.Entry<String, Object> entry : profile.entrySet()) result.put(layout + "." + entry.getKey(), entry.getValue());
        }
        return result;
    }

    static Map<String, Object> validate(Object values) {
        if (!(values instanceof Map)) throw new IllegalArgumentException("Expected charge page settings");
        Map<?, ?> input = (Map<?, ?>) values;
        if (!isLayout(input.get("layout"))) throw new IllegalArgumentException("Invalid layout");
        if (!(input.get("detailsEnabled") instanceof Boolean) || !validMultiplier(input.get("powerMultiplier")) || !validCells(input.get("cellCount")))
            throw new IllegalArgumentException("Invalid calibration or detail settings");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("layout", input.get("layout"));
        result.put("detailsEnabled", false);
        result.put("powerMultiplier", input.get("powerMultiplier"));
        result.put("cellCount", input.get("cellCount"));
        for (String layout : LAYOUTS) {
            Map<String, Object> profile = defaults(layout);
            for (Map.Entry<String, Object> entry : profile.entrySet()) {
                Object value = normalize(entry.getKey(), entry.getValue(), input.get(layout + "." + entry.getKey()));
                if (value == null) throw new IllegalArgumentException("Invalid " + layout + "." + entry.getKey());
                entry.setValue(value);
                result.put(layout + "." + entry.getKey(), value);
            }
            if (!hasData(layout, profile)) throw new IllegalArgumentException("Show at least one metric in " + layout);
        }
        return result;
    }

    static Map<String, Object> profile(Map<String, Object> settings) {
        String layout = (String) settings.get("layout");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("layout", layout);
        result.put("detailsEnabled", settings.get("detailsEnabled"));
        result.put("powerMultiplier", settings.get("powerMultiplier"));
        result.put("cellCount", settings.get("cellCount"));
        for (String key : defaults(layout).keySet()) result.put(key, settings.get(layout + "." + key));
        return result;
    }

    private static Object legacyValue(Map<String, ?> stored, String key) {
        if (key.equals("slot1") && stored.containsKey("showLevel")) return Boolean.FALSE.equals(stored.get("showLevel")) ? "none" : "level";
        if (key.equals("slot2") && stored.containsKey("showTemperature")) return Boolean.FALSE.equals(stored.get("showTemperature")) ? "none" : "temperature";
        if (key.equals("showRing")) return stored.get("showLevel");
        return stored.get(key);
    }

    private static Map<String, Object> defaults(String layout) {
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("showPower", true);
        options.put("showStatus", true);
        options.put("showChart", true);
        options.put("showFull", true);
        options.put("showRing", true);
        for (String name : new String[]{"Current", "Voltage", "Peak", "Average", "Elapsed", "Eta"}) options.put("show" + name, true);
        options.put("slot1", layout.equals("ring") ? "temperature" : "level");
        options.put("slot2", layout.equals("ring") ? "elapsed" : "temperature");
        options.put("textSize", "normal");
        options.put("smoothing", "instant");
        options.put("background", "#0A0B10");
        options.put("powerColor", "#BD93F9");
        options.put("levelColor", "#50FA7B");
        options.put("temperatureColor", "#8BE9FD");
        options.put("detailColor", "#F8F8F2");
        options.put("chartColor", "#8BE9FD");
        return options;
    }

    private static boolean isLayout(Object value) {
        return "classic".equals(value) || "trend".equals(value) || "ring".equals(value);
    }

    private static Object normalize(String key, Object fallback, Object value) {
        if (fallback instanceof Boolean) return value instanceof Boolean ? value : null;
        if (!(value instanceof String)) return null;
        String text = (String) value;
        if (key.startsWith("slot")) return METRICS.contains(text) ? text : null;
        if (key.equals("textSize")) return Set.of("small", "normal", "large").contains(text) ? text : null;
        if (key.equals("smoothing")) return Set.of("instant", "3s", "5s").contains(text) ? text : null;
        return RGB.matcher(text).matches() ? text.toUpperCase(Locale.ROOT) : null;
    }

    private static boolean validMultiplier(Object value) {
        if (!(value instanceof String)) return false;
        try {
            double n = Double.parseDouble((String) value);
            return Double.isFinite(n) && n >= .1 && n <= 10;
        } catch (NumberFormatException error) { return false; }
    }
    private static boolean validCells(Object value) {
        return value instanceof String && Set.of("unknown", "1", "2", "3", "4").contains(value);
    }

    private static boolean hasData(String layout, Map<String, Object> p) {
        Map<String, Object> withLayout = new LinkedHashMap<>(p);
        withLayout.put("layout", layout);
        return !visibleMetrics(withLayout).isEmpty() || Boolean.TRUE.equals(p.get("showChart"));
    }
}
