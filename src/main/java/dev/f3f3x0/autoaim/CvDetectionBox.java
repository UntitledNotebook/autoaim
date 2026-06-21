package dev.f3f3x0.autoaim;

record CvDetectionBox(
        double xMin,
        double yMin,
        double xMax,
        double yMax,
        double confidence,
        String className
) {
    double centerX() {
        return (xMin + xMax) * 0.5;
    }

    double centerY() {
        return (yMin + yMax) * 0.5;
    }

    double width() {
        return Math.max(0.0, xMax - xMin);
    }

    double height() {
        return Math.max(0.0, yMax - yMin);
    }

    CvDetectionBox clamped(int imageWidth, int imageHeight) {
        double left = Math.min(xMin, xMax);
        double right = Math.max(xMin, xMax);
        double top = Math.min(yMin, yMax);
        double bottom = Math.max(yMin, yMax);
        return new CvDetectionBox(
                AutoAimMath.clamp(left, 0.0, imageWidth - 1.0),
                AutoAimMath.clamp(top, 0.0, imageHeight - 1.0),
                AutoAimMath.clamp(right, 0.0, imageWidth - 1.0),
                AutoAimMath.clamp(bottom, 0.0, imageHeight - 1.0),
                confidence,
                className
        );
    }

    String toJson() {
        return "{"
                + "\"bbox_xyxy\":[" + AutoAimJson.format(xMin) + "," + AutoAimJson.format(yMin) + ","
                + AutoAimJson.format(xMax) + "," + AutoAimJson.format(yMax) + "],"
                + "\"confidence\":" + AutoAimJson.format(confidence) + ","
                + "\"class_name\":\"" + AutoAimJson.escape(className) + "\""
                + "}";
    }
}
