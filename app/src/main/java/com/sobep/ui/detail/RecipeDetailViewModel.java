package com.sobep.ui.detail;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.sobep.data.local.entity.Ingredient;
import com.sobep.data.local.entity.Recipe;
import com.sobep.R;
import com.sobep.data.local.entity.Step;
import com.sobep.data.repository.CommunityRepository;
import com.sobep.data.repository.RecipeRepository;
import com.sobep.util.FirestoreErrors;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeoutException;

/** ViewModel màn Chi tiết món (CN02): quy đổi khẩu phần, yêu thích, xoá, đăng lên Cộng đồng (CN15). */
public class RecipeDetailViewModel extends AndroidViewModel {

    public static final int MIN_SERVINGS = 1;
    public static final int MAX_SERVINGS = 20;

    private final RecipeRepository repository;
    private final CommunityRepository communityRepository;

    private final MutableLiveData<Boolean> publishing = new MutableLiveData<>(false);
    private final MutableLiveData<Integer> publishMessage = new MutableLiveData<>(null);

    private final MutableLiveData<Long> recipeId = new MutableLiveData<>();

    private final LiveData<Recipe> recipe;
    private final LiveData<List<Ingredient>> baseIngredients; // số lượng gốc trong CSDL
    private final LiveData<List<Step>> steps;

    // null = chưa có, lấy theo số người gốc khi món vừa đọc xong
    private final MutableLiveData<Integer> servings = new MutableLiveData<>();

    // Kết hợp 3 nguồn: món, nguyên liệu gốc, số người
    private final MediatorLiveData<List<Ingredient>> scaledIngredients = new MediatorLiveData<>();

    public RecipeDetailViewModel(@NonNull Application application) {
        super(application);
        repository = new RecipeRepository(application);
        communityRepository = new CommunityRepository(application);

        recipe = Transformations.switchMap(recipeId, repository::getRecipe);
        baseIngredients = Transformations.switchMap(recipeId, repository::getIngredients);
        steps = Transformations.switchMap(recipeId, repository::getSteps);

        scaledIngredients.addSource(recipe, r -> {
            if (r != null && servings.getValue() == null) {
                servings.setValue(clampServings(r.servings));
            }
            recalculateIngredients();
        });
        scaledIngredients.addSource(baseIngredients, list -> recalculateIngredients());
        scaledIngredients.addSource(servings, s -> recalculateIngredients());
    }

    /** Xoay màn hình gọi lại với cùng mã thì bỏ qua. */
    public void setRecipeId(long id) {
        Long current = recipeId.getValue();
        if (current == null || current != id) {
            recipeId.setValue(id);
        }
    }

    public LiveData<Recipe> getRecipe() {
        return recipe;
    }

    public LiveData<List<Ingredient>> getIngredients() {
        return scaledIngredients;
    }

    public LiveData<List<Step>> getSteps() {
        return steps;
    }

    public LiveData<Integer> getServings() {
        return servings;
    }

    public void increaseServings() {
        Integer s = servings.getValue();
        if (s != null && s < MAX_SERVINGS) {
            servings.setValue(s + 1);
        }
    }

    public void decreaseServings() {
        Integer s = servings.getValue();
        if (s != null && s > MIN_SERVINGS) {
            servings.setValue(s - 1);
        }
    }

    /** Số lượng mới = gốc × (số người chọn / số người gốc); tạo bản sao để không sửa đối tượng gốc. */
    private void recalculateIngredients() {
        Recipe r = recipe.getValue();
        List<Ingredient> base = baseIngredients.getValue();
        Integer s = servings.getValue();
        if (r == null || base == null || s == null) {
            return;
        }
        double factor = r.servings > 0 ? (double) s / r.servings : 1.0;

        List<Ingredient> result = new ArrayList<>(base.size());
        for (Ingredient original : base) {
            Ingredient copy = new Ingredient();
            copy.id = original.id;
            copy.recipeId = original.recipeId;
            copy.name = original.name;
            copy.unit = original.unit;
            copy.position = original.position;
            copy.quantity = original.quantity * factor;
            result.add(copy);
        }
        scaledIngredients.setValue(result);
    }

    private int clampServings(int value) {
        return Math.max(MIN_SERVINGS, Math.min(MAX_SERVINGS, value));
    }

    public void toggleFavorite() {
        Recipe r = recipe.getValue();
        if (r != null) {
            repository.setFavorite(r.id, !r.favorite);
        }
    }

    public void deleteRecipe() {
        Recipe r = recipe.getValue();
        if (r != null) {
            repository.deleteRecipe(r);
        }
    }

    public boolean isSignedIn() {
        return communityRepository.getCurrentUid() != null;
    }

    public String getAuthorName() {
        return communityRepository.getAuthorName();
    }

    public LiveData<Boolean> isPublishing() {
        return publishing;
    }

    public LiveData<Integer> getPublishMessage() {
        return publishMessage;
    }

    public void consumePublishMessage() {
        publishMessage.setValue(null);
    }

    /** Dùng nguyên liệu GỐC (không phải số đã nhân theo số người). */
    public void publishToCommunity() {
        Recipe r = recipe.getValue();
        List<Ingredient> ingredients = baseIngredients.getValue();
        List<Step> stepList = steps.getValue();
        if (r == null || ingredients == null || stepList == null || Boolean.TRUE.equals(publishing.getValue())) {
            return;
        }
        publishing.setValue(true);
        communityRepository.publish(r, ingredients, stepList, new CommunityRepository.Callback<Void>() {
            @Override
            public void onSuccess(@Nullable Void result) {
                publishing.setValue(false);
                publishMessage.setValue(R.string.msg_community_published);
            }

            @Override
            public void onError(@NonNull Exception error) {
                publishing.setValue(false);
                // Hết giờ chờ = mạng chậm: Firestore tự gửi khi có mạng
                publishMessage.setValue(error instanceof TimeoutException
                        ? R.string.msg_community_queued
                        : FirestoreErrors.messageFor(error, R.string.error_community_unknown));
            }
        });
    }
}
