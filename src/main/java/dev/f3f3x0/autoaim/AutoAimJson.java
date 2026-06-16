package dev.f3f3x0.autoaim;

import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.Locale;

final class AutoAimJson {
    private AutoAimJson() {
    }

    static String format(double value) {
        return String.format(Locale.ROOT, "%.6f", value);
    }

    static String vec(Vec3d vec) {
        return "[" + format(vec.x) + "," + format(vec.y) + "," + format(vec.z) + "]";
    }

    static String box(Box box) {
        return "{"
                + "\"min\":[" + format(box.minX) + "," + format(box.minY) + "," + format(box.minZ) + "],"
                + "\"max\":[" + format(box.maxX) + "," + format(box.maxY) + "," + format(box.maxZ) + "]"
                + "}";
    }

    static String escape(String text) {
        return text.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
