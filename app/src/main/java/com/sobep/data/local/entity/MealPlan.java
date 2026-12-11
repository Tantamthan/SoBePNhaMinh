package com.sobep.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Bảng meal_plans: một món trong một bữa của một ngày (unique date + mealType + recipeId). */
@Entity(tableName = "meal_plans",
        foreignKeys = @ForeignKey(
                entity = Recipe.class,
                parentColumns = "id",
                childColumns = "recipeId",
                onDelete = ForeignKey.CASCADE),
        indices = {
                @Index("recipeId"),
                @Index(value = {"date", "mealType", "recipeId"}, unique = true)
        })
public class MealPlan {

    public static final int MEAL_BREAKFAST = 0;
    public static final int MEAL_LUNCH = 1;
    public static final int MEAL_DINNER = 2;

    @PrimaryKey(autoGenerate = true)
    public long id;

    // "yyyy-MM-dd" (DateUtils.toDateKey)
    @NonNull
    public String date = "";

    public int mealType;

    public long recipeId;
}
