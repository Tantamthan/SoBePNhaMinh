package com.sobep.util;

/** Tên các key gửi dữ liệu giữa các Activity qua Intent. */
public final class IntentKeys {

    // Mã món; gửi sang AddEditRecipe nghĩa là chế độ Sửa
    public static final String EXTRA_RECIPE_ID = "com.sobep.extra.RECIPE_ID";

    public static final String EXTRA_SCANNED_TEXT = "com.sobep.extra.SCANNED_TEXT";

    // Thứ Hai của tuần "yyyy-MM-dd"; không gửi = tuần này
    public static final String EXTRA_WEEK_START = "com.sobep.extra.WEEK_START";

    public static final String EXTRA_EMAIL = "com.sobep.extra.EMAIL";

    public static final long NO_RECIPE_ID = -1L;

    private IntentKeys() {
    }
}
