package com.sobep.ui.shopping;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.sobep.data.local.entity.ShoppingItem;
import com.sobep.data.local.model.MealPlanWithRecipe;
import com.sobep.data.repository.ShoppingRepository;
import com.sobep.util.DateUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** ViewModel màn Đi chợ (CN11, CN12): ghép shopping_items với meal_plans thành các nhóm theo ngày. */
public class ShoppingListViewModel extends AndroidViewModel {

    private static final int DAYS_IN_WEEK = 7;

    private final ShoppingRepository repository;

    private final MutableLiveData<String> weekStart = new MutableLiveData<>();
    private final LiveData<List<ShoppingItem>> allItems;
    private final LiveData<List<MealPlanWithRecipe>> meals;
    private final MediatorLiveData<List<ShoppingDay>> days = new MediatorLiveData<>();
    private boolean started;

    public ShoppingListViewModel(@NonNull Application application) {
        super(application);
        repository = new ShoppingRepository(application);
        allItems = repository.getAll();
        meals = Transformations.switchMap(weekStart,
                start -> repository.getMealsBetween(start, weekEnd(start)));

        days.addSource(allItems, list -> buildDays());
        days.addSource(meals, list -> buildDays());
    }

    /** Lần đầu: cập nhật nguyên liệu theo thực đơn; xoay màn hình gọi lại thì bỏ qua. */
    public void start(String mondayKey) {
        if (started) {
            return;
        }
        started = true;
        weekStart.setValue(mondayKey);
        repository.syncWithMealPlan(mondayKey, weekEnd(mondayKey));
    }

    private static String weekEnd(String mondayKey) {
        return DateUtils.addDays(mondayKey, DAYS_IN_WEEK - 1);
    }

    public LiveData<List<ShoppingDay>> getDays() {
        return days;
    }

    public LiveData<String> getWeekStart() {
        return weekStart;
    }

    /** Gom nguyên liệu theo ngày; dòng tự gõ vào nhóm "Tự thêm" ở cuối. */
    private void buildDays() {
        List<ShoppingItem> items = allItems.getValue();
        String start = weekStart.getValue();
        if (items == null || start == null) {
            return;
        }
        String end = weekEnd(start);
        String today = DateUtils.todayKey();

        Map<String, ShoppingDay> byDate = new TreeMap<>();
        ShoppingDay manualGroup = new ShoppingDay(null, null, false);
        for (ShoppingItem item : items) {
            if (item.date == null) {
                manualGroup.items.add(item);
            } else if (item.date.compareTo(start) >= 0 && item.date.compareTo(end) <= 0) {
                ShoppingDay day = byDate.get(item.date);
                if (day == null) {
                    day = new ShoppingDay(item.date, DateUtils.fromDateKey(item.date), item.date.equals(today));
                    byDate.put(item.date, day);
                }
                day.items.add(item);
            }
        }

        List<MealPlanWithRecipe> mealList = meals.getValue();
        if (mealList != null) {
            for (MealPlanWithRecipe meal : mealList) {
                ShoppingDay day = byDate.get(meal.mealPlan.date);
                if (day != null) {
                    day.meals.add(meal);
                }
            }
        }

        List<ShoppingDay> result = new ArrayList<>(byDate.values());
        if (!manualGroup.items.isEmpty()) {
            result.add(manualGroup);
        }
        days.setValue(result);
    }

    public void toggleBought(ShoppingItem item) {
        repository.setBought(item.id, !item.bought);
    }

    /** false nếu ô trống. */
    public boolean addItem(String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        repository.addManualItem(trimmed);
        return true;
    }

    public void clearBoughtManual() {
        repository.clearBoughtManual();
    }
}
