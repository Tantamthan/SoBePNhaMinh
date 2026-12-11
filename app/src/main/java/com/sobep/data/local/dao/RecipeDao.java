package com.sobep.data.local.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Transaction;
import androidx.room.Update;

import com.sobep.data.local.entity.Ingredient;
import com.sobep.data.local.entity.Recipe;
import com.sobep.data.local.entity.Step;
import com.sobep.data.local.model.RecipeIngredientNames;
import com.sobep.data.local.model.SavedSample;

import java.util.List;

/** Truy cập bảng recipes, ingredients, steps. Hàm ghi phải gọi qua databaseWriteExecutor. */
@Dao
public abstract class RecipeDao {

    // ---------- Đọc ----------

    @Query("SELECT * FROM recipes ORDER BY updatedAt DESC")
    public abstract LiveData<List<Recipe>> getAll();

    @Query("SELECT * FROM recipes WHERE id = :id")
    public abstract LiveData<Recipe> getById(long id);

    @Query("SELECT * FROM ingredients WHERE recipeId = :recipeId ORDER BY position")
    public abstract LiveData<List<Ingredient>> getIngredients(long recipeId);

    @Query("SELECT * FROM steps WHERE recipeId = :recipeId ORDER BY position")
    public abstract LiveData<List<Step>> getSteps(long recipeId);

    /** Lọc món theo chip (CN08, CN09); từ khoá lọc ở MainViewModel vì LIKE phân biệt dấu. */
    @Query("SELECT * FROM recipes"
            + " WHERE (:category = '' OR category = :category)"
            + " AND (:favoriteOnly = 0 OR favorite = 1)"
            + " AND (:maxMinutes <= 0 OR cookTimeMinutes <= :maxMinutes)"
            + " ORDER BY updatedAt DESC")
    public abstract LiveData<List<Recipe>> filter(String category, boolean favoriteOnly, int maxMinutes);

    /** CN07: tên nguyên liệu của từng món, gộp thành một chuỗi. */
    @Query("SELECT recipeId, GROUP_CONCAT(name, ' ') AS names FROM ingredients GROUP BY recipeId")
    public abstract LiveData<List<RecipeIngredientNames>> getIngredientNames();

    /** CN06: các món trong sổ chép từ món mẫu (để biết món mẫu nào đã lưu). */
    @Query("SELECT id, sourceSampleId FROM recipes WHERE sourceSampleId IS NOT NULL")
    public abstract LiveData<List<SavedSample>> getSavedSamples();

    // ---------- Đọc một lần (không LiveData) ----------

    @Query("SELECT * FROM recipes WHERE id = :id")
    public abstract Recipe getByIdNow(long id);

    @Query("SELECT * FROM ingredients WHERE recipeId = :recipeId ORDER BY position")
    public abstract List<Ingredient> getIngredientsNow(long recipeId);

    @Query("SELECT * FROM steps WHERE recipeId = :recipeId ORDER BY position")
    public abstract List<Step> getStepsNow(long recipeId);

    /** CN14: toàn bộ món trong máy, để so với Firestore khi đồng bộ. */
    @Query("SELECT * FROM recipes")
    public abstract List<Recipe> getAllNow();

    // ---------- Ghi (gọi qua databaseWriteExecutor) ----------

    @Insert
    public abstract long insertRecipe(Recipe recipe);

    @Update
    public abstract void updateRecipe(Recipe recipe);

    // Nguyên liệu, bước nấu, thực đơn của món tự xoá theo (CASCADE)
    @Delete
    public abstract void deleteRecipe(Recipe recipe);

    @Insert
    public abstract void insertIngredients(List<Ingredient> ingredients);

    @Insert
    public abstract void insertSteps(List<Step> steps);

    @Query("DELETE FROM ingredients WHERE recipeId = :recipeId")
    public abstract void deleteIngredientsOf(long recipeId);

    @Query("DELETE FROM steps WHERE recipeId = :recipeId")
    public abstract void deleteStepsOf(long recipeId);

    @Query("UPDATE recipes SET favorite = :favorite, updatedAt = :updatedAt WHERE id = :id")
    public abstract void setFavorite(long id, boolean favorite, long updatedAt);

    /** Thêm món + nguyên liệu + các bước trong MỘT giao dịch. Trả về id món. */
    @Transaction
    public long insertFullRecipe(Recipe recipe, List<Ingredient> ingredients, List<Step> steps) {
        long now = System.currentTimeMillis();
        recipe.createdAt = now;
        recipe.updatedAt = now;
        if (recipe.cloudId == null) {
            recipe.cloudId = Recipe.newCloudId(recipe.sourceSampleId);
        }
        long recipeId = insertRecipe(recipe);
        saveChildren(recipeId, ingredients, steps);
        return recipeId;
    }

    /** Sửa món: cập nhật recipes, xoá nguyên liệu/bước cũ rồi chèn lại. */
    @Transaction
    public void updateFullRecipe(Recipe recipe, List<Ingredient> ingredients, List<Step> steps) {
        recipe.updatedAt = System.currentTimeMillis();
        // Không được đổi cloudId của món
        if (recipe.cloudId == null) {
            Recipe stored = getByIdNow(recipe.id);
            recipe.cloudId = stored != null && stored.cloudId != null
                    ? stored.cloudId : Recipe.newCloudId(recipe.sourceSampleId);
        }
        replaceChildren(recipe, ingredients, steps);
    }

    // ---------- CN14: ghi món tải về, giữ nguyên createdAt / updatedAt của bản trên mây ----------

    @Transaction
    public long insertSyncedRecipe(Recipe recipe, List<Ingredient> ingredients, List<Step> steps) {
        recipe.id = 0;
        long recipeId = insertRecipe(recipe);
        saveChildren(recipeId, ingredients, steps);
        return recipeId;
    }

    @Transaction
    public void replaceSyncedRecipe(Recipe recipe, List<Ingredient> ingredients, List<Step> steps) {
        replaceChildren(recipe, ingredients, steps);
    }

    private void replaceChildren(Recipe recipe, List<Ingredient> ingredients, List<Step> steps) {
        updateRecipe(recipe);
        deleteIngredientsOf(recipe.id);
        deleteStepsOf(recipe.id);
        saveChildren(recipe.id, ingredients, steps);
    }

    private void saveChildren(long recipeId, List<Ingredient> ingredients, List<Step> steps) {
        for (int i = 0; i < ingredients.size(); i++) {
            Ingredient ingredient = ingredients.get(i);
            ingredient.id = 0; // 0 = để Room tự cấp id mới
            ingredient.recipeId = recipeId;
            ingredient.position = i;
        }
        for (int i = 0; i < steps.size(); i++) {
            Step step = steps.get(i);
            step.id = 0;
            step.recipeId = recipeId;
            step.position = i;
        }
        insertIngredients(ingredients);
        insertSteps(steps);
    }
}
