package com.sobep.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Bảng ingredients; xoá món thì nguyên liệu tự xoá theo (CASCADE). */
@Entity(tableName = "ingredients",
        foreignKeys = @ForeignKey(
                entity = Recipe.class,
                parentColumns = "id",
                childColumns = "recipeId",
                onDelete = ForeignKey.CASCADE),
        indices = @Index("recipeId"))
public class Ingredient {

    @PrimaryKey(autoGenerate = true)
    public long id;

    public long recipeId;

    @NonNull
    public String name = "";

    // 0 = không ghi số lượng (vd "muối vừa ăn")
    public double quantity;

    @NonNull
    public String unit = "";

    public int position;
}
