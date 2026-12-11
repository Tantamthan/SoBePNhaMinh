package com.sobep.data.repository;

import android.app.Application;

import androidx.lifecycle.LiveData;

import com.sobep.data.local.AppDatabase;
import com.sobep.data.local.dao.MealPlanDao;
import com.sobep.data.local.dao.ShoppingItemDao;
import com.sobep.data.local.entity.ShoppingItem;
import com.sobep.data.local.model.MealPlanWithRecipe;

import java.util.List;
import java.util.concurrent.ExecutorService;

/** Lớp trung gian cho Danh sách đi chợ (CN11, CN12). */
public class ShoppingRepository {

    private final ShoppingItemDao shoppingItemDao;
    private final MealPlanDao mealPlanDao;
    private final ExecutorService executor;

    public ShoppingRepository(Application application) {
        AppDatabase db = AppDatabase.getInstance(application);
        shoppingItemDao = db.shoppingItemDao();
        mealPlanDao = db.mealPlanDao();
        executor = AppDatabase.databaseWriteExecutor;
    }

    public LiveData<List<ShoppingItem>> getAll() {
        return shoppingItemDao.getAll();
    }

    public LiveData<List<MealPlanWithRecipe>> getMealsBetween(String startDate, String endDate) {
        return mealPlanDao.getMealsBetween(startDate, endDate);
    }

    public void syncWithMealPlan(String startDate, String endDate) {
        executor.execute(() -> shoppingItemDao.syncWithMealPlan(startDate, endDate));
    }

    public void setBought(long id, boolean bought) {
        executor.execute(() -> shoppingItemDao.setBought(id, bought));
    }

    public void addManualItem(String name) {
        ShoppingItem item = new ShoppingItem();
        item.name = name;
        item.manual = true;
        executor.execute(() -> shoppingItemDao.insert(item));
    }

    public void clearBoughtManual() {
        executor.execute(shoppingItemDao::deleteBoughtManual);
    }
}
