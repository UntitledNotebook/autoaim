package dev.f3f3x0.autoaim;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

record CvDetectionResult(
        String frameId,
        long clientTick,
        long worldTick,
        long captureNanoTime,
        double inferenceMs,
        Optional<CvDetectionBox> bestBox,
        String rawJson
) {
    private static final Pattern STRING_FIELD = Pattern.compile("\"%s\"\\s*:\\s*\"([^\"]*)\"");
    private static final Pattern LONG_FIELD = Pattern.compile("\"%s\"\\s*:\\s*(-?\\d+)");
    private static final Pattern DOUBLE_FIELD = Pattern.compile("\"%s\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)");
    private static final Pattern XYXY_FIELD = Pattern.compile(
            "\"xyxy\"\\s*:\\s*\\[\\s*(-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)\\s*,\\s*"
                    + "(-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)\\s*,\\s*"
                    + "(-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)\\s*,\\s*"
                    + "(-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)\\s*\\]");

    static CvDetectionResult parse(String json) {
        String frameId = stringField(json, "frame_id", "");
        long clientTick = longField(json, "client_tick", -1L);
        long worldTick = longField(json, "world_tick", -1L);
        long captureNanoTime = longField(json, "capture_nano_time", -1L);
        double inferenceMs = doubleField(json, "inference_ms", -1.0);
        Optional<CvDetectionBox> box = bestBox(json);
        return new CvDetectionResult(frameId, clientTick, worldTick, captureNanoTime, inferenceMs, box, json);
    }

    private static Optional<CvDetectionBox> bestBox(String json) {
        String boxes = arrayBody(json, "boxes");
        if (boxes == null || boxes.isBlank()) {
            return Optional.empty();
        }

        CvDetectionBox best = null;
        int index = 0;
        while (index < boxes.length()) {
            int start = boxes.indexOf('{', index);
            if (start < 0) {
                break;
            }
            int end = boxes.indexOf('}', start);
            if (end < 0) {
                break;
            }
            String body = boxes.substring(start, end + 1);
            Optional<CvDetectionBox> parsed = parseBox(body);
            if (parsed.isPresent() && (best == null || parsed.get().confidence() > best.confidence())) {
                best = parsed.get();
            }
            index = end + 1;
        }
        return Optional.ofNullable(best);
    }

    private static Optional<CvDetectionBox> parseBox(String body) {
        Matcher matcher = XYXY_FIELD.matcher(body);
        if (!matcher.find()) {
            return Optional.empty();
        }
        double xMin = Double.parseDouble(matcher.group(1));
        double yMin = Double.parseDouble(matcher.group(2));
        double xMax = Double.parseDouble(matcher.group(3));
        double yMax = Double.parseDouble(matcher.group(4));
        double confidence = doubleField(body, "confidence", doubleField(body, "conf", 0.0));
        String className = stringField(body, "class_name", stringField(body, "label", "player_body"));
        return Optional.of(new CvDetectionBox(xMin, yMin, xMax, yMax, confidence, className));
    }

    private static String arrayBody(String json, String field) {
        String marker = "\"" + field + "\"";
        int fieldIndex = json.indexOf(marker);
        if (fieldIndex < 0) {
            return null;
        }
        int start = json.indexOf('[', fieldIndex);
        if (start < 0) {
            return null;
        }
        int depth = 0;
        for (int i = start; i < json.length(); i++) {
            char ch = json.charAt(i);
            if (ch == '[') {
                depth++;
            } else if (ch == ']') {
                depth--;
                if (depth == 0) {
                    return json.substring(start + 1, i);
                }
            }
        }
        return null;
    }

    private static String stringField(String json, String field, String defaultValue) {
        Matcher matcher = Pattern.compile(STRING_FIELD.pattern().formatted(Pattern.quote(field))).matcher(json);
        return matcher.find() ? matcher.group(1) : defaultValue;
    }

    private static long longField(String json, String field, long defaultValue) {
        Matcher matcher = Pattern.compile(LONG_FIELD.pattern().formatted(Pattern.quote(field))).matcher(json);
        return matcher.find() ? Long.parseLong(matcher.group(1)) : defaultValue;
    }

    private static double doubleField(String json, String field, double defaultValue) {
        Matcher matcher = Pattern.compile(DOUBLE_FIELD.pattern().formatted(Pattern.quote(field))).matcher(json);
        return matcher.find() ? Double.parseDouble(matcher.group(1)) : defaultValue;
    }
}
