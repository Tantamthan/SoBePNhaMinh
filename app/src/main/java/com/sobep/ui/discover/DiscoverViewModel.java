package com.sobep.ui.discover;

import android.app.Application;
import android.graphics.Bitmap;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.sobep.R;
import com.sobep.data.community.CommunityRecipe;
import com.sobep.data.local.entity.Ingredient;
import com.sobep.data.local.model.SavedSample;
import com.sobep.data.repository.CommunityRepository;
import com.sobep.data.repository.RecipeRepository;
import com.sobep.data.sample.SampleRecipe;
import com.sobep.data.sample.SampleRecipeLoader;
import com.sobep.data.local.entity.Recipe;
import com.sobep.util.CloudPhoto;
import com.sobep.util.FirestoreErrors;
import com.sobep.util.ImageStorage;
import com.sobep.util.VietnameseText;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeoutException;

/** ViewModel màn Khám phá: tab Món mẫu (CN06) và tab Cộng đồng (CN15). */
public class DiscoverViewModel extends AndroidViewModel {

    public static final int TAB_SAMPLES = 0;
    public static final int TAB_COMMUNITY = 1;

    public static final class SavedEvent {
        public final String sampleName;

        SavedEvent(String sampleName) {
            this.sampleName = sampleName;
        }
    }

    public static final class PreviewPhoto {
        public final String photoKey;
        public final Bitmap bitmap;

        PreviewPhoto(String photoKey, Bitmap bitmap) {
            this.photoKey = photoKey;
            this.bitmap = bitmap;
        }
    }

    private interface PhotoBytesListener {
        void onPhoto(@Nullable byte[] bytes);
    }

    private final RecipeRepository repository;
    private final CommunityRepository communityRepository;
    private final ExecutorService fileExecutor = Executors.newSingleThreadExecutor();

    private final MutableLiveData<List<SampleRecipe>> samples = new MutableLiveData<>();
    private final MutableLiveData<Boolean> loadError = new MutableLiveData<>(false);
    private final MutableLiveData<String> keyword = new MutableLiveData<>("");
    // null = không chọn ô nào
    private final MutableLiveData<String> selectedTile = new MutableLiveData<>(null);

    // ---- Tab Cộng đồng ----
    private final MutableLiveData<Integer> tab = new MutableLiveData<>(TAB_SAMPLES);
    // Chưa đăng nhập → ẩn tab Cộng đồng
    private final MutableLiveData<Boolean> signedIn = new MutableLiveData<>(false);
    private final MutableLiveData<List<SampleRecipe>> communityPosts = new MutableLiveData<>(null);
    private final MutableLiveData<Boolean> communityLoading = new MutableLiveData<>(false);
    // Đổi tài khoản → tải lại
    private String loadedForUid;
    private final MutableLiveData<Integer> communityEmptyText = new MutableLiveData<>(R.string.community_empty);
    private boolean communityLoadFailed;
    // Số bài bị ẩn vì đã báo cáo
    private int communityHiddenCount;
    private final MutableLiveData<Integer> message = new MutableLiveData<>(null);
    private final MutableLiveData<PreviewPhoto> previewPhoto = new MutableLiveData<>(null);
    // Ảnh lớn vừa tải: bấm "Lưu vào sổ" thì không phải tải lại
    private String lastPhotoKey;
    private byte[] lastPhotoBytes;

    private final MediatorLiveData<List<SampleRecipe>> results = new MediatorLiveData<>();
    private final LiveData<Map<String, Integer>> tileCounts;
    // Mã món mẫu / "c-" + mã bài → mã món trong sổ
    private final LiveData<Map<String, Long>> savedSamples;

    private final MutableLiveData<SavedEvent> savedEvent = new MutableLiveData<>();
    // Chặn bấm lưu 2 lần thành 2 món trùng
    private final Set<String> savingIds = new HashSet<>();

    public DiscoverViewModel(@NonNull Application application) {
        super(application);
        repository = new RecipeRepository(application);
        communityRepository = new CommunityRepository(application);

        results.addSource(samples, list -> filter());
        results.addSource(communityPosts, list -> filter());
        results.addSource(tab, t -> filter());
        results.addSource(keyword, k -> filter());
        results.addSource(selectedTile, key -> filter());

        tileCounts = Transformations.map(samples, DiscoverViewModel::countTiles);
        savedSamples = Transformations.map(repository.getSavedSamples(), list -> {
            Map<String, Long> map = new HashMap<>();
            for (SavedSample saved : list) {
                map.put(saved.sourceSampleId, saved.id);
                savingIds.remove(saved.sourceSampleId);
            }
            return map;
        });

        loadSamples();
    }

    private void loadSamples() {
        fileExecutor.execute(() -> {
            try {
                samples.postValue(SampleRecipeLoader.load(getApplication()));
            } catch (Exception e) {
                // File hỏng hoặc thiếu → danh sách trống, không crash
                loadError.postValue(true);
                samples.postValue(new ArrayList<>());
            }
        });
    }

    public LiveData<List<SampleRecipe>> getResults() {
        return results;
    }

    public LiveData<Map<String, Integer>> getTileCounts() {
        return tileCounts;
    }

    public LiveData<Map<String, Long>> getSavedSamples() {
        return savedSamples;
    }

    public LiveData<String> getSelectedTile() {
        return selectedTile;
    }

    public LiveData<String> getKeyword() {
        return keyword;
    }

    public LiveData<Boolean> getLoadError() {
        return loadError;
    }

    public LiveData<SavedEvent> getSavedEvent() {
        return savedEvent;
    }

    public void consumeSavedEvent() {
        savedEvent.setValue(null);
    }

    public LiveData<Integer> getTab() {
        return tab;
    }

    public LiveData<Boolean> isSignedIn() {
        return signedIn;
    }

    public LiveData<Boolean> isCommunityLoading() {
        return communityLoading;
    }

    public LiveData<Integer> getMessage() {
        return message;
    }

    public LiveData<Integer> getCommunityEmptyText() {
        return communityEmptyText;
    }

    public void consumeMessage() {
        message.setValue(null);
    }

    @Nullable
    public String getCurrentUid() {
        return communityRepository.getCurrentUid();
    }

    /** Gọi trong onResume: đăng xuất → ẩn tab Cộng đồng, xoá bài đã tải. */
    public void refreshSignIn() {
        String uid = communityRepository.getCurrentUid();
        signedIn.setValue(uid != null);
        if (uid == null) {
            loadedForUid = null;
            communityLoadFailed = false;
            communityHiddenCount = 0;
            updateCommunityEmptyText();
            communityPosts.setValue(null);
            if (Integer.valueOf(TAB_COMMUNITY).equals(tab.getValue())) {
                tab.setValue(TAB_SAMPLES);
            }
        } else if (Integer.valueOf(TAB_COMMUNITY).equals(tab.getValue()) && !uid.equals(loadedForUid)) {
            loadCommunity();
        }
    }

    public void selectTab(int newTab) {
        if (newTab == TAB_COMMUNITY && !Boolean.TRUE.equals(signedIn.getValue())) {
            return;
        }
        if (Integer.valueOf(newTab).equals(tab.getValue())) {
            return;
        }
        tab.setValue(newTab);
        String uid = communityRepository.getCurrentUid();
        if (newTab == TAB_COMMUNITY && (communityPosts.getValue() == null || uid == null || !uid.equals(loadedForUid))) {
            loadCommunity();
        }
    }

    /** Đang tải thì bỏ qua lần bấm tiếp. */
    public void loadCommunity() {
        if (Boolean.TRUE.equals(communityLoading.getValue())) {
            return;
        }
        communityLoading.setValue(true);
        String uid = communityRepository.getCurrentUid();
        communityRepository.loadLatest(new CommunityRepository.Callback<CommunityRepository.LatestPosts>() {
            @Override
            public void onSuccess(CommunityRepository.LatestPosts result) {
                loadedForUid = uid;
                communityLoadFailed = false;
                communityHiddenCount = result.hiddenCount;
                updateCommunityEmptyText();
                communityPosts.setValue(new ArrayList<>(result.posts));
                communityLoading.setValue(false);
            }

            @Override
            public void onError(@NonNull Exception error) {
                List<SampleRecipe> current = communityPosts.getValue();
                // Còn danh sách cũ thì giữ để xem
                if (current == null || current.isEmpty()) {
                    communityLoadFailed = true;
                    updateCommunityEmptyText();
                }
                if (current == null) {
                    communityPosts.setValue(new ArrayList<>());
                }
                communityLoading.setValue(false);
                message.setValue(FirestoreErrors.messageFor(error, R.string.error_community_unknown));
            }
        });
    }

    public void reportPost(CommunityRecipe post, String reason) {
        communityHiddenCount++;
        updateCommunityEmptyText();
        removeFromList(post);
        communityRepository.report(post, reason, new CommunityRepository.Callback<Void>() {
            @Override
            public void onSuccess(Void result) {
                message.setValue(R.string.msg_community_reported);
            }

            @Override
            public void onError(@NonNull Exception error) {
                message.setValue(error instanceof TimeoutException
                        ? R.string.msg_community_reported
                        : FirestoreErrors.messageFor(error, R.string.error_community_unknown));
            }
        });
    }

    public void deletePost(CommunityRecipe post) {
        communityRepository.delete(post, new CommunityRepository.Callback<Void>() {
            @Override
            public void onSuccess(Void result) {
                removeFromList(post);
                message.setValue(R.string.msg_community_deleted);
            }

            @Override
            public void onError(@NonNull Exception error) {
                message.setValue(errorMessageForWrite(error));
            }
        });
    }

    private void updateCommunityEmptyText() {
        communityEmptyText.setValue(communityEmptyTextFor(communityLoadFailed, communityHiddenCount));
    }

    /** Tab Cộng đồng trống vì đâu: tải lỗi / đã ẩn hết vì báo cáo / chưa có bài. */
    static int communityEmptyTextFor(boolean loadFailed, int hiddenCount) {
        if (loadFailed) {
            return R.string.community_empty_load_failed;
        }
        if (hiddenCount > 0) {
            return R.string.community_empty_all_hidden;
        }
        return R.string.community_empty;
    }

    private void removeFromList(CommunityRecipe post) {
        List<SampleRecipe> current = communityPosts.getValue();
        if (current == null) {
            return;
        }
        List<SampleRecipe> updated = new ArrayList<>();
        for (SampleRecipe item : current) {
            if (!(item instanceof CommunityRecipe) || !((CommunityRecipe) item).postId.equals(post.postId)) {
                updated.add(item);
            }
        }
        communityPosts.setValue(updated);
    }

    public LiveData<PreviewPhoto> getPreviewPhoto() {
        return previewPhoto;
    }

    /** Tải ảnh lớn cho bảng xem trước; lỗi thì giữ ảnh nhỏ, không báo. */
    public void loadPreviewPhoto(CommunityRecipe post) {
        if (!post.hasPhoto()) {
            return;
        }
        PreviewPhoto current = previewPhoto.getValue();
        if (current != null && current.photoKey.equals(post.photoKey())) {
            return;
        }
        fetchPhoto(post, bytes -> {
            if (bytes == null) {
                return;
            }
            runInBackground(() -> {
                Bitmap bitmap = ImageStorage.decodeBytes(bytes, CloudPhoto.PHOTO_MAX_SIZE);
                if (bitmap != null) {
                    previewPhoto.postValue(new PreviewPhoto(post.photoKey(), bitmap));
                }
            });
        });
    }

    /** Dùng lại ảnh vừa tải nếu đúng bài đó, không thì hỏi Firestore. */
    private void fetchPhoto(CommunityRecipe post, PhotoBytesListener listener) {
        String key = post.photoKey();
        if (key.equals(lastPhotoKey) && lastPhotoBytes != null) {
            listener.onPhoto(lastPhotoBytes);
            return;
        }
        communityRepository.loadPhoto(post.postId, new CommunityRepository.Callback<byte[]>() {
            @Override
            public void onSuccess(@Nullable byte[] result) {
                if (result != null) {
                    lastPhotoKey = key;
                    lastPhotoBytes = result;
                }
                listener.onPhoto(result);
            }

            @Override
            public void onError(@NonNull Exception error) {
                listener.onPhoto(null);
            }
        });
    }

    private void runInBackground(Runnable task) {
        try {
            fileExecutor.execute(task);
        } catch (RejectedExecutionException e) {
            // ViewModel đã huỷ → bỏ qua
        }
    }

    @StringRes
    private static int errorMessageForWrite(Exception error) {
        if (error instanceof TimeoutException) {
            return R.string.msg_community_queued;
        }
        return FirestoreErrors.messageFor(error, R.string.error_community_unknown);
    }

    public void setKeyword(String text) {
        String value = text == null ? "" : text.trim();
        if (!value.equals(keyword.getValue())) {
            keyword.setValue(value);
        }
    }

    /** Bấm lại ô đang chọn thì bỏ chọn. */
    public void toggleTile(String key) {
        selectedTile.setValue(key.equals(selectedTile.getValue()) ? null : key);
    }

    private void filter() {
        boolean community = Integer.valueOf(TAB_COMMUNITY).equals(tab.getValue());
        List<SampleRecipe> all = community ? communityPosts.getValue() : samples.getValue();
        if (all == null) {
            if (community) {
                results.setValue(new ArrayList<>());
            }
            return;
        }
        String query = VietnameseText.normalize(keyword.getValue());
        KeywordTile tile = community || selectedTile.getValue() == null
                ? null : KeywordTile.find(selectedTile.getValue());

        List<SampleRecipe> filtered = new ArrayList<>();
        for (SampleRecipe recipe : all) {
            boolean matchTile = tile == null || tile.matches(recipe);
            boolean matchKeyword = query.isEmpty() || matchesKeyword(recipe, query);
            if (matchTile && matchKeyword) {
                filtered.add(recipe);
            }
        }
        results.setValue(filtered);
    }

    private static boolean matchesKeyword(SampleRecipe recipe, String query) {
        if (VietnameseText.normalize(recipe.name).contains(query)) {
            return true;
        }
        for (Ingredient ingredient : recipe.ingredients) {
            if (VietnameseText.normalize(ingredient.name).contains(query)) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, Integer> countTiles(List<SampleRecipe> list) {
        Map<String, Integer> counts = new HashMap<>();
        for (KeywordTile tile : KeywordTile.ALL) {
            int count = 0;
            for (SampleRecipe recipe : list) {
                if (tile.matches(recipe)) {
                    count++;
                }
            }
            counts.put(tile.key, count);
        }
        return counts;
    }

    public boolean isSaved(SampleRecipe sample) {
        Map<String, Long> saved = savedSamples.getValue();
        return saved != null && saved.containsKey(sample.id);
    }

    @Nullable
    public Long getSavedRecipeId(SampleRecipe sample) {
        Map<String, Long> saved = savedSamples.getValue();
        return saved == null ? null : saved.get(sample.id);
    }

    /** CN06 / CN15: chép món mẫu / bài cộng đồng vào sổ (kèm ảnh nếu có; tải ảnh lỗi vẫn lưu món). */
    public void saveToBook(SampleRecipe sample) {
        if (isSaved(sample) || savingIds.contains(sample.id)) {
            return;
        }
        savingIds.add(sample.id);
        Recipe recipe = sample.toRecipe();
        if (sample instanceof CommunityRecipe && ((CommunityRecipe) sample).hasPhoto()) {
            fetchPhoto((CommunityRecipe) sample, bytes -> runInBackground(() -> {
                recipe.imagePath = ImageStorage.saveRecipePhotoBytes(getApplication(), bytes);
                insertRecipe(sample, recipe);
            }));
        } else {
            insertRecipe(sample, recipe);
        }
    }

    private void insertRecipe(SampleRecipe sample, Recipe recipe) {
        repository.saveRecipe(recipe, sample.copyIngredients(), sample.copySteps(),
                // Luồng nền → postValue
                recipeId -> savedEvent.postValue(new SavedEvent(sample.name)));
    }

    @Override
    protected void onCleared() {
        fileExecutor.shutdown();
        super.onCleared();
    }
}
