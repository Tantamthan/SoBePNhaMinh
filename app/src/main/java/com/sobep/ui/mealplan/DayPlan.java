package com.sobep.ui.mealplan;

import com.sobep.data.local.model.MealPlanWithRecipe;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** Một ngày trong Thực đơn tuần để hiển thị (không phải bảng CSDL). */
public class DayPlan {

    // 0 = Thứ Hai … 6 = Chủ nhật
    public final int dayIndex;
    public final Calendar date;
    public final String dateKey;
    public final boolean today;
    public final List<MealPlanWithRecipe> meals = new ArrayList<>();

    public DayPlan(int dayIndex, Calendar date, String dateKey, boolean today) {
        this.dayIndex = dayIndex;
        this.date = date;
        this.dateKey = dateKey;
        this.today = today;
    }
}
