package com.sobep.ui.shopping;

import androidx.annotation.Nullable;

import com.sobep.data.local.entity.ShoppingItem;
import com.sobep.data.local.model.MealPlanWithRecipe;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Một nhóm đi chợ: một ngày nấu, hoặc nhóm "Tự thêm" (date = null). */
public class ShoppingDay {

    // null = nhóm Tự thêm
    @Nullable
    public final String dateKey;
    @Nullable
    public final Calendar date;
    public final boolean today;
    public final List<MealPlanWithRecipe> meals = new ArrayList<>();
    public final List<ShoppingItem> items = new ArrayList<>();

    public ShoppingDay(@Nullable String dateKey, @Nullable Calendar date, boolean today) {
        this.dateKey = dateKey;
        this.date = date;
        this.today = today;
    }

    public boolean isManualGroup() {
        return dateKey == null;
    }

    public boolean hasSeveralRecipes() {
        Set<Long> recipeIds = new HashSet<>();
        for (MealPlanWithRecipe meal : meals) {
            recipeIds.add(meal.mealPlan.recipeId);
        }
        return recipeIds.size() > 1;
    }

    public int boughtCount() {
        int count = 0;
        for (ShoppingItem item : items) {
            if (item.bought) {
                count++;
            }
        }
        return count;
    }
}
