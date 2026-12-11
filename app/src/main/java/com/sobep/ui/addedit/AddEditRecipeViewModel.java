package com.sobep.ui.addedit;

import android.app.Application;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.sobep.data.local.entity.Ingredient;
import com.sobep.data.local.entity.Recipe;
import com.sobep.data.local.entity.Step;
import com.sobep.data.repository.RecipeRepository;
import com.sobep.util.ImageStorage;
import com.sobep.util.IntentKeys;
import com.sobep.util.RecipeTextParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** ViewModel màn Thêm / Sửa món; giữ bản nháp nên xoay màn hình không mất dữ liệu đang nhập. */
public class AddEditRecipeViewModel extends AndroidViewModel {

    private final RecipeRepository repository;

    private long recipeId = IntentKeys.NO_RECIPE_ID;
    // Tránh đọc lại CSDL và ghi đè chữ đang gõ khi xoay màn hình
    private boolean loaded;
    private boolean formFilled;
    private boolean saving;

    private final MutableLiveData<Recipe> recipe = new MutableLiveData<>();
    private final MutableLiveData<List<Ingredient>> ingredients = new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<List<Step>> steps = new MutableLiveData<>(new ArrayList<>());

    private final MutableLiveData<Long> savedRecipeId = new MutableLiveData<>();
    private final MutableLiveData<Boolean> notFound = new MutableLiveData<>(false);

    // Một luồng duy nhất nên các ảnh xử lý lần lượt
    private final ExecutorService imageExecutor = Executors.newSingleThreadExecutor();
    private final MutableLiveData<String> photoPath = new MutableLiveData<>();
    private final MutableLiveData<Boolean> photoProcessing = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> photoError = new MutableLiveData<>(false);
    // Ảnh lúc mở màn Sửa; lưu với ảnh khác (hoặc xoá ảnh) thì file này bị xoá
    private volatile String originalPhotoPath;
    // File ảnh tạo ra lần này: không lưu món → xoá hết; lưu → chỉ giữ ảnh đang chọn
    private final List<String> createdPhotoPaths = Collections.synchronizedList(new ArrayList<>());
    // Ảnh cũ xử lý xong muộn (đã đổi ảnh khác) thì bỏ đi
    private volatile int photoVersion;

    public AddEditRecipeViewModel(@NonNull Application application) {
        super(application);
        repository = new RecipeRepository(application);
    }

    /** NO_RECIPE_ID → chế độ Thêm; ngược lại đọc món từ CSDL. */
    public void start(long id) {
        if (loaded) {
            return;
        }
        loaded = true;
        recipeId = id;

        if (id == IntentKeys.NO_RECIPE_ID) {
            recipe.setValue(new Recipe());
            return;
        }
        repository.loadFullRecipe(id, (r, ingredientList, stepList) -> {
            if (r == null) {
                notFound.postValue(true);
                return;
            }
            originalPhotoPath = r.imagePath;
            photoPath.postValue(r.imagePath);
            recipe.postValue(r);
            ingredients.postValue(new ArrayList<>(ingredientList));
            steps.postValue(new ArrayList<>(stepList));
        });
    }

    public boolean isEditMode() {
        return recipeId != IntentKeys.NO_RECIPE_ID;
    }

    public LiveData<Recipe> getRecipe() {
        return recipe;
    }

    public LiveData<List<Ingredient>> getIngredients() {
        return ingredients;
    }

    public LiveData<List<Step>> getSteps() {
        return steps;
    }

    public LiveData<Long> getSavedRecipeId() {
        return savedRecipeId;
    }

    public LiveData<Boolean> getNotFound() {
        return notFound;
    }

    public LiveData<String> getPhotoPath() {
        return photoPath;
    }

    public LiveData<Boolean> getPhotoError() {
        return photoError;
    }

    public void clearPhotoError() {
        photoError.setValue(false);
    }

    public boolean isPhotoProcessing() {
        return Boolean.TRUE.equals(photoProcessing.getValue());
    }

    public void addIngredient(Ingredient ingredient) {
        List<Ingredient> list = new ArrayList<>(currentList(ingredients));
        list.add(ingredient);
        ingredients.setValue(list);
    }

    public void removeIngredient(int index) {
        List<Ingredient> list = new ArrayList<>(currentList(ingredients));
        if (index >= 0 && index < list.size()) {
            list.remove(index);
            ingredients.setValue(list);
        }
    }

    public void addStep(Step step) {
        List<Step> list = new ArrayList<>(currentList(steps));
        list.add(step);
        steps.setValue(list);
    }

    public void removeStep(int index) {
        List<Step> list = new ArrayList<>(currentList(steps));
        if (index >= 0 && index < list.size()) {
            list.remove(index);
            steps.setValue(list);
        }
    }

    /** Lưu ảnh mới vào files/recipe_photos ở luồng nền; fromCamera = true thì xoá file chụp tạm. */
    public void setPhoto(Uri uri, boolean fromCamera) {
        if (saving) {
            return;
        }
        final int version = ++photoVersion;
        photoProcessing.setValue(true);

        Application app = getApplication();
        imageExecutor.execute(() -> {
            String path = ImageStorage.saveRecipePhoto(app, uri);
            if (fromCamera) {
                ImageStorage.deleteCameraPhoto(app, uri);
            }
            if (path != null) {
                createdPhotoPaths.add(path);
            }
            if (version != photoVersion) {
                ImageStorage.deleteRecipePhoto(path);
                return;
            }
            if (path != null) {
                photoPath.postValue(path);
            } else {
                photoError.postValue(true);
            }
            photoProcessing.postValue(false);
        });
    }

    /** File chỉ bị xoá khi bấm Lưu món. */
    public void removePhoto() {
        photoVersion++;
        photoProcessing.setValue(false);
        photoPath.setValue(null);
    }

    /** Tách chữ quét được rồi THÊM nguyên liệu, các bước vào cuối bản nháp. */
    public RecipeTextParser.Result applyScannedText(String scannedText) {
        RecipeTextParser.Result result = RecipeTextParser.parse(scannedText);

        List<Ingredient> ingredientList = new ArrayList<>();
        for (Ingredient ingredient : currentList(ingredients)) {
            if (!ingredient.name.trim().isEmpty()) {
                ingredientList.add(ingredient);
            }
        }
        ingredientList.addAll(result.ingredients);
        ingredients.setValue(ingredientList);

        List<Step> stepList = new ArrayList<>();
        for (Step step : currentList(steps)) {
            if (!step.content.trim().isEmpty()) {
                stepList.add(step);
            }
        }
        stepList.addAll(result.steps);
        steps.setValue(stepList);
        return result;
    }

    /** Lưu món (bỏ dòng trống); lưu xong mới xoá các file ảnh không dùng. */
    public void save(Recipe formRecipe) {
        // Bấm Lưu 2 lần → chỉ lưu 1 lần
        if (saving) {
            return;
        }
        saving = true;

        String keptPhoto = photoPath.getValue();
        formRecipe.imagePath = keptPhoto;
        List<String> unusedPhotos = new ArrayList<>();
        synchronized (createdPhotoPaths) {
            for (String path : createdPhotoPaths) {
                if (!path.equals(keptPhoto)) {
                    unusedPhotos.add(path);
                }
            }
        }
        String original = originalPhotoPath;
        if (original != null && !original.equals(keptPhoto)) {
            unusedPhotos.add(original);
        }

        List<Ingredient> ingredientsToSave = new ArrayList<>();
        for (Ingredient ingredient : currentList(ingredients)) {
            ingredient.name = ingredient.name.trim();
            ingredient.unit = ingredient.unit.trim();
            if (!ingredient.name.isEmpty()) {
                ingredientsToSave.add(ingredient);
            }
        }
        List<Step> stepsToSave = new ArrayList<>();
        for (Step step : currentList(steps)) {
            step.content = step.content.trim();
            if (!step.content.isEmpty()) {
                stepsToSave.add(step);
            }
        }
        // Chạy ở luồng nền của CSDL sau khi ghi xong
        repository.saveRecipe(formRecipe, ingredientsToSave, stepsToSave, savedId -> {
            for (String path : unusedPhotos) {
                ImageStorage.deleteRecipePhoto(path);
            }
            savedRecipeId.postValue(savedId);
        });
    }

    public boolean isFormFilled() {
        return formFilled;
    }

    public void markFormFilled() {
        formFilled = true;
    }

    @Override
    protected void onCleared() {
        // Rời màn mà không lưu → xoá các ảnh vừa tạo
        if (!saving) {
            imageExecutor.execute(() -> {
                synchronized (createdPhotoPaths) {
                    for (String path : createdPhotoPaths) {
                        ImageStorage.deleteRecipePhoto(path);
                    }
                }
            });
        }
        // shutdown vẫn chạy hết việc đang chờ
        imageExecutor.shutdown();
        super.onCleared();
    }

    private static <T> List<T> currentList(LiveData<List<T>> liveData) {
        List<T> list = liveData.getValue();
        return list != null ? list : new ArrayList<>();
    }
}
