package com.sobep.data.local.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/** Bảng shopping_items: một dòng đi chợ (không có khoá ngoại vì có thể gộp từ nhiều món). */
@Entity(tableName = "shopping_items")
public class ShoppingItem {

    @PrimaryKey(autoGenerate = true)
    public long id;

    @NonNull
    public String name = "";

    public double quantity;

    @NonNull
    public String unit = "";

    public boolean bought;

    // true = tự gõ; false = sinh từ thực đơn
    public boolean manual;

    // null = dòng tự gõ
    @Nullable
    public String date;

    // Tên các món dùng nguyên liệu này; null = dòng tự gõ
    @Nullable
    public String forRecipes;
}
