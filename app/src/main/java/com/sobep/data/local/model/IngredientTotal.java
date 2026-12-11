package com.sobep.data.local.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Nguyên liệu đã gộp theo ngày + tên + đơn vị, dùng để sinh danh sách đi chợ. */
public class IngredientTotal {

    @NonNull
    public String date = "";

    @NonNull
    public String name = "";

    @NonNull
    public String unit = "";

    public double quantity;

    @Nullable
    public String forRecipes;
}
