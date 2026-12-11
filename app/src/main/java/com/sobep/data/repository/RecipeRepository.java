package com.sobep.data.repository;

import android.app.Application;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;

import com.sobep.data.local.AppDatabase;
import com.sobep.data.local.dao.RecipeDao;
import com.sobep.data.local.entity.Ingredient;
import com.sobep.data.local.entity.Recipe;
import com.sobep.data.local.entity.Step;
import com.sobep.data.local.model.RecipeIngredientNames;
import com.sobep.data.local.model.SavedSample;
import com.sobep.util.ImageStorage;

import java.util.List;
import java.util.concurrent.ExecutorService;

/** Lớp trung gian giữa ViewModel và CSDL cho các chức năng Công thức (CN01–CN09). */
public class RecipeRepository {

    /** Gọi ở LUỒNG NỀN, ViewModel phải dùng postValue. */
    public interface OnSavedListener {
        void onSaved(long recipeId);
    }

    /** Gọi ở LUỒNG NỀN; recipe = null nếu không tìm thấy. */
    public interface OnRecipeLoadedListener {
        void onLoaded(@Nullable Recipe recipe, List<Ingredient> ingredients, List<Step> steps);
    }

    private final RecipeDao recipeDao;
    private final ExecutorService executor;
    private final SyncRepository syncRepository;

    public RecipeRepository(Application application) {
        AppDatabase db = AppDatabase.getInstance(application);
        recipeDao = db.recipeDao();
        executor = AppDatabase.databaseWriteExecutor;
        syncRepository = new SyncRepository(application);
    }

    public LiveData<List<Recipe>> getAllRecipes() {
        return recipeDao.getAll();
    }

    public LiveData<List<Recipe>> filterRecipes(String category, boolean favoriteOnly, int maxMinutes) {
        return recipeDao.filter(category, favoriteOnly, maxMinutes);
    }

    public LiveData<List<RecipeIngredientNames>> getIngredientNames() {
        return recipeDao.getIngredientNames();
    }

    public LiveData<Recipe> getRecipe(long recipeId) {
        return recipeDao.getById(recipeId);
    }

    public LiveData<List<Ingredient>> getIngredients(long recipeId) {
        return recipeDao.getIngredients(recipeId);
    }

    public LiveData<List<Step>> getSteps(long recipeId) {
        return recipeDao.getSteps(recipeId);
    }

    public LiveData<List<SavedSample>> getSavedSamples() {
        return recipeDao.getSavedSamples();
    }

    public void loadFullRecipe(long recipeId, OnRecipeLoadedListener listener) {
        executor.execute(() -> {
            Recipe recipe = recipeDao.getByIdNow(recipeId);
            List<Ingredient> ingredients = recipeDao.getIngredientsNow(recipeId);
            List<Step> steps = recipeDao.getStepsNow(recipeId);
            listener.onLoaded(recipe, ingredients, steps);
        });
    }

    /** CN03 + CN04: recipe.id == 0 → thêm mới; khác 0 → sửa. */
    public void saveRecipe(Recipe recipe, List<Ingredient> ingredients, List<Step> steps,
                           @Nullable OnSavedListener listener) {
        executor.execute(() -> {
            long recipeId;
            if (recipe.id == 0) {
                recipeId = recipeDao.insertFullRecipe(recipe, ingredients, steps);
            } else {
                recipeDao.updateFullRecipe(recipe, ingredients, steps);
                recipeId = recipe.id;
            }
            if (listener != null) {
                listener.onSaved(recipeId);
            }
        });
    }

    /** CN05: xoá món + file ảnh; đang đăng nhập thì ghi bia mộ lên Firestore (CN14). */
    public void deleteRecipe(Recipe recipe) {
        executor.execute(() -> {
            recipeDao.deleteRecipe(recipe);
            ImageStorage.deleteRecipePhoto(recipe.imagePath);
            syncRepository.markDeleted(recipe.cloudId);
        });
    }

    public void setFavorite(long recipeId, boolean favorite) {
        executor.execute(() ->
                recipeDao.setFavorite(recipeId, favorite, System.currentTimeMillis()));
    }
}
