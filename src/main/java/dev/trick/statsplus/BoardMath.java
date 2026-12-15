package dev.trick.statsplus;

import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class BoardMath {

    static final float WING_PIVOT = 1.0f;
    static final float WING_ANGLE = (float) Math.toRadians(24);
    private static final float AVG_CHAR_WIDTH = 0.15f;

    private BoardMath() {
    }

    static Transformation box(float scale, float x, float y, float z, float width, float height, float depth) {
        return new Transformation(
                new Vector3f(x, y, z).mul(scale),
                new Quaternionf(),
                new Vector3f(width, height, depth).mul(scale),
                new Quaternionf()
        );
    }

    static Transformation plate(float scale, float width, float y, float height, float angle) {
        return new Transformation(
                new Vector3f(0f, y + height / 2f, 0f).mul(scale),
                new Quaternionf().rotationY(angle),
                new Vector3f(width, height, width).mul(scale),
                new Quaternionf()
        );
    }

    static Transformation text(float scale, float x, float y, float z, float textScale) {
        return new Transformation(
                new Vector3f(x, y, z).mul(scale),
                new Quaternionf(),
                new Vector3f(textScale * scale),
                new Quaternionf()
        );
    }

    static Transformation wingBox(float scale, float side, float x, float y, float z, float width, float height, float depth) {
        Quaternionf rotation = wingRotation(side);
        Vector3f translation = wingPivot(side).add(rotation.transform(new Vector3f(x, y, z))).mul(scale);
        return new Transformation(
                translation,
                rotation,
                new Vector3f(width, height, depth).mul(scale),
                new Quaternionf()
        );
    }

    static Transformation wingText(float scale, float side, float x, float y, float z, float textScale) {
        Quaternionf rotation = wingRotation(side);
        Vector3f translation = wingPivot(side).add(rotation.transform(new Vector3f(x, y, z))).mul(scale);
        return new Transformation(
                translation,
                rotation,
                new Vector3f(textScale * scale),
                new Quaternionf()
        );
    }

    static Transformation wingItem(float scale, float side, float x, float y, float z, float itemScale, boolean flipIcon) {
        Quaternionf rotation = wingRotation(side);
        Vector3f translation = wingPivot(side).add(rotation.transform(new Vector3f(x, y, z))).mul(scale);
        Quaternionf itemRotation = new Quaternionf(rotation);
        if (flipIcon) {
            itemRotation.rotateY((float) Math.PI);
        }
        return new Transformation(
                translation,
                itemRotation,
                new Vector3f(itemScale * scale),
                new Quaternionf()
        );
    }

    static Transformation zero() {
        return new Transformation(
                new Vector3f(),
                new Quaternionf(),
                new Vector3f(0.0001f),
                new Quaternionf()
        );
    }

    static Transformation shrink(Transformation base) {
        return new Transformation(
                base.getTranslation(),
                base.getLeftRotation(),
                new Vector3f(base.getScale()).mul(0.001f),
                base.getRightRotation()
        );
    }

    static Transformation flattenY(Transformation base) {
        return new Transformation(
                base.getTranslation(),
                base.getLeftRotation(),
                new Vector3f(base.getScale()).mul(1f, 0.001f, 1f),
                base.getRightRotation()
        );
    }

    static float arcZ(float x) {
        return 0.3f + Math.max(0f, Math.abs(x) - WING_PIVOT) * (float) Math.tan(WING_ANGLE);
    }

    static float tabX(int index, int count) {
        int leftCount = (count + 1) / 2;
        boolean onLeft = index < leftCount;
        int sideCount = onLeft ? leftCount : count - leftCount;
        int offset = onLeft ? leftCount - 1 - index : index - leftCount;
        float span = Math.min(1.1f, 0.55f * (sideCount - 1));
        float x = 1.95f - span / 2f + (sideCount > 1 ? offset * span / (sideCount - 1) : 0f);
        return onLeft ? -x : x;
    }

    static float fitTextScale(String plainText, float maxWidth, float maxScale) {
        return Math.min(maxScale, maxWidth / Math.max(1f, plainText.length() * AVG_CHAR_WIDTH));
    }

    static float wrapDegrees(float degrees) {
        degrees %= 360f;
        if (degrees >= 180f) {
            degrees -= 360f;
        }
        if (degrees < -180f) {
            degrees += 360f;
        }
        return degrees;
    }

    private static Vector3f wingPivot(float side) {
        return new Vector3f(side * WING_PIVOT, 0f, 0f);
    }

    private static Quaternionf wingRotation(float side) {
        return new Quaternionf().rotationY(side < 0 ? WING_ANGLE : -WING_ANGLE);
    }
}
