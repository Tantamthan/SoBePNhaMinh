package com.sobep.ui.main;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.sobep.data.local.entity.Recipe;
import com.sobep.data.local.model.RecipeIngredientNames;
import com.sobep.data.repository.AuthRepository;
import com.sobep.data.repository.RecipeRepository;
import com.sobep.util.VietnameseText;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ViewModel màn chính. Lọc 2 tầng: switchMap chạy truy vấn Room theo chip,
 * rồi lọc từ khoá bằng Java không phân biệt dấu (LIKE của SQLite phân biệt dấu).
 */
public class MainViewModel extends AndroidViewModel {

    public static final int QUICK_MAX_MINUTES = 30;

    /** Bất biến: mỗi lần đổi tạo một bản mới. */
    public static final class RecipeFilter {
        public final String keyword;      // "" = không tìm
        public final String category;     // "" = mọi danh mục
        public final boolean favoriteOnly;
        public final int maxMinutes;      // 0 = không giới hạn thời gian nấu

        public RecipeFilter(String keyword, String category, boolean favoriteOnly, int maxMinutes) {
            this.keyword = keyword;
            this.category = category;
            this.favoriteOnly = favoriteOnly;
            this.maxMinutes = maxMinutes;
        }

        public static RecipeFilter none() {
            return new RecipeFilter("", "", false, 0);
        }
    }

    private final RecipeRepository repository;
    private final AuthRepository authRepository = new AuthRepository();
    private final MutableLiveData<RecipeFilter> filter = new MutableLiveData<>(RecipeFilter.none());
    private final LiveData<List<Recipe>> chipFilteredRecipes;
    private final MediatorLiveData<List<Recipe>> recipes = new MediatorLiveData<>();
    // Mã món → tên nguyên liệu đã bỏ dấu
    private Map<Long, String> normalizedIngredients = new HashMap<>();

    public MainViewModel(@NonNull Application application) {
        super(application);
        repository = new RecipeRepository(application);
        chipFilteredRecipes = Transformations.switchMap(filter, f ->
                repository.filterRecipes(f.category, f.favoriteOnly, f.maxMinutes));

        recipes.addSource(chipFilteredRecipes, list -> applyKeyword());
        recipes.addSource(repository.getIngredientNames(), rows -> {
            Map<Long, String> map = new HashMap<>();
            if (rows != null) {
                for (RecipeIngredientNames row : rows) {
                    map.put(row.recipeId, VietnameseText.normalize(row.names));
                }
            }
            normalizedIngredients = map;
            applyKeyword();
        });
    }

    /** CN07: giữ món có tên món hoặc tên nguyên liệu chứa từ khoá (bỏ dấu). */
    private void applyKeyword() {
        List<Recipe> list = chipFilteredRecipes.getValue();
        if (list == null) {
            return;
        }
        String keyword = VietnameseText.normalize(currentFilter().keyword);
        if (keyword.isEmpty()) {
            recipes.setValue(list);
            return;
        }
        List<Recipe> result = new ArrayList<>();
        for (Recipe recipe : list) {
            String ingredients = normalizedIngredients.get(recipe.id);
            if (VietnameseText.containsNormalized(recipe.name, keyword)
                    || (ingredients != null && ingredients.contains(keyword))) {
                result.add(recipe);
            }
        }
        recipes.setValue(result);
    }

    public LiveData<List<Recipe>> getRecipes() {
        return recipes;
    }

    public LiveData<RecipeFilter> getFilter() {
        return filter;
    }

    public void setKeyword(String keyword) {
        RecipeFilter f = currentFilter();
        filter.setValue(new RecipeFilter(keyword == null ? "" : keyword.trim(),
                f.category, f.favoriteOnly, f.maxMinutes));
    }

    public void setCategory(String category) {
        RecipeFilter f = currentFilter();
        filter.setValue(new RecipeFilter(f.keyword, category == null ? "" : category,
                f.favoriteOnly, f.maxMinutes));
    }

    public void setMaxMinutes(int maxMinutes) {
        RecipeFilter f = currentFilter();
        filter.setValue(new RecipeFilter(f.keyword, f.category, f.favoriteOnly, maxMinutes));
    }

    public void setFavoriteOnly(boolean favoriteOnly) {
        RecipeFilter f = currentFilter();
        filter.setValue(new RecipeFilter(f.keyword, f.category, favoriteOnly, f.maxMinutes));
    }

    /** Đổi cả bộ lọc chip cùng lúc (chạy truy vấn 1 lần), giữ từ khoá. */
    public void setChipFilter(String category, boolean favoriteOnly, int maxMinutes) {
        RecipeFilter f = currentFilter();
        filter.setValue(new RecipeFilter(f.keyword, category == null ? "" : category,
                favoriteOnly, maxMinutes));
    }

    public void clearFilter() {
        filter.setValue(RecipeFilter.none());
    }

    public boolean isSignedIn() {
        return authRepository.isSignedIn();
    }

    public void toggleFavorite(Recipe recipe) {
        repository.setFavorite(recipe.id, !recipe.favorite);
    }

    public void deleteRecipe(Recipe recipe) {
        repository.deleteRecipe(recipe);
    }

    private RecipeFilter currentFilter() {
        RecipeFilter f = filter.getValue();
        return f != null ? f : RecipeFilter.none();
    }
}
