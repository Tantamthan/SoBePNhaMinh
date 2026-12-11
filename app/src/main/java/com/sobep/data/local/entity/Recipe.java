package com.sobep.data.local.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Bảng recipes: một món trong sổ; nguyên liệu và bước nấu ở bảng riêng. */
@Entity(tableName = "recipes",
        indices = @Index(value = "cloudId", unique = true))
public class Recipe {

    // Thứ tự trùng với string-array recipe_categories
    public static final String CATEGORY_MAIN = "main";
    public static final String CATEGORY_SOUP = "soup";
    public static final String CATEGORY_STIR_FRY = "stir_fry";
    public static final String CATEGORY_DESSERT = "dessert";
    public static final String CATEGORY_DRINK = "drink";
    public static final String[] CATEGORIES = {
            CATEGORY_MAIN, CATEGORY_SOUP, CATEGORY_STIR_FRY, CATEGORY_DESSERT, CATEGORY_DRINK
    };

    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    public String name = "";

    @NonNull
    public String category = CATEGORY_MAIN;

    public int cookTimeMinutes;

    // Số người ăn gốc, dùng để quy đổi khẩu phần
    public int servings = 2;

    // null = chưa có ảnh
    @Nullable
    public String imagePath;

    @Nullable
    public String videoUrl;

    @Nullable
    public String note;

    public boolean favorite;

    // Mã món mẫu nếu chép từ màn Khám phá; null = tự nhập
    @Nullable
    public String sourceSampleId;

    /** CN14: mã món dùng chung giữa máy và Firestore (id do Room tự tăng nên mỗi máy khác nhau). */
    @Nullable
    public String cloudId;

    // updatedAt dùng để sắp xếp và đồng bộ: bản sửa sau thì thắng
    public long createdAt;
    public long updatedAt;

    @NonNull
    public static String newCloudId(@Nullable String sourceSampleId) {
        return sourceSampleId != null ? "sample-" + sourceSampleId : java.util.UUID.randomUUID().toString();
    }
}
