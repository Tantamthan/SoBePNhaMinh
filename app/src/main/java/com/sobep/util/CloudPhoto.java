package com.sobep.util;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * CN15: quy định nén ảnh món trước khi đưa lên Firestore (không dùng Storage vì cần gói Blaze).
 * Ảnh nhỏ 240 px ≤ 30 KB nằm trong document bài; ảnh lớn 800 px ≤ 300 KB ở photo/main. Giới hạn khớp firestore.rules.
 */
public final class CloudPhoto {

    public static final int PHOTO_MAX_SIZE = 800;
    public static final int PHOTO_QUALITY = 70;
    public static final int PHOTO_MAX_BYTES = 300 * 1024;

    public static final int THUMB_MAX_SIZE = 240;
    public static final int THUMB_QUALITY = 60;
    public static final int THUMB_MAX_BYTES = 30 * 1024;

    /** Chất lượng JPEG thấp nhất chấp nhận. */
    public static final int MIN_QUALITY = 40;
    public static final int QUALITY_STEP = 10;

    private CloudPhoto() {
    }

    /** Kích thước mới để cạnh dài không quá maxSize, giữ tỉ lệ, không phóng to. */
    public static int[] fitInside(int width, int height, int maxSize) {
        int longSide = Math.max(width, height);
        if (longSide <= maxSize || longSide <= 0) {
            return new int[]{width, height};
        }
        float scale = (float) maxSize / longSide;
        return new int[]{
                Math.max(1, Math.round(width * scale)),
                Math.max(1, Math.round(height * scale))
        };
    }

    /** CN14: mã ảnh = tên file ảnh trong máy; hai máy cùng mã = cùng ảnh. Không có ảnh / tên lạ → null. */
    @Nullable
    public static String photoIdOf(@Nullable String path) {
        if (path == null) {
            return null;
        }
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        String name = path.substring(slash + 1);
        return isSafePhotoId(name) ? name : null;
    }

    /** Mã ảnh dùng làm tên file → chỉ nhận chữ, số, "_", "-" và ".jpg" (chặn "../"). */
    public static boolean isSafePhotoId(@Nullable String photoId) {
        return photoId != null && photoId.matches("[A-Za-z0-9_-]{1,64}\\.jpg");
    }

    /** Các mức chất lượng sẽ thử lần lượt, vd 70 → [70, 60, 50, 40]. */
    public static List<Integer> qualitySteps(int startQuality) {
        List<Integer> steps = new ArrayList<>();
        int quality = Math.min(100, startQuality);
        steps.add(quality);
        while (quality - QUALITY_STEP >= MIN_QUALITY) {
            quality -= QUALITY_STEP;
            steps.add(quality);
        }
        return steps;
    }
}
