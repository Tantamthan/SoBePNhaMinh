package com.sobep.data.local.model;

import androidx.annotation.NonNull;
import androidx.room.Embedded;

import com.sobep.data.local.entity.MealPlan;

/** Kết quả JOIN meal_plans với recipes: món trong thực đơn kèm tên món. */
public class MealPlanWithRecipe {

    @Embedded
    @NonNull
    public MealPlan mealPlan = new MealPlan();

    @NonNull
    public String recipeName = "";
}
