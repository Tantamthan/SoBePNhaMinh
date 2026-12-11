package com.sobep.data.repository;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.Blob;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.Source;
import com.google.firebase.firestore.WriteBatch;
import com.sobep.data.local.AppDatabase;
import com.sobep.data.local.dao.RecipeDao;
import com.sobep.data.local.entity.Ingredient;
import com.sobep.data.local.entity.Recipe;
import com.sobep.data.local.entity.Step;
import com.sobep.util.CloudPhoto;
import com.sobep.util.ImageStorage;
import com.sobep.util.SyncMerge;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * CN14: đồng bộ món giữa Room và Firestore (users/{uid}/recipes/{cloudId}).
 * Xoá món thì ghi "bia mộ" { deleted: true } để máy khác cũng xoá. Ảnh lưu ở photo/main, ghi TRƯỚC document món.
 * Chạy ở luồng nền nên được chờ Firestore bằng Tasks.await.
 */
public class SyncRepository {

    private static final String TAG = "SyncRepository";

    private static final String COLLECTION_USERS = "users";
    private static final String COLLECTION_RECIPES = "recipes";
    private static final String F_NAME = "name";
    private static final String F_CATEGORY = "category";
    private static final String F_COOK_TIME = "cookTimeMinutes";
    private static final String F_SERVINGS = "servings";
    private static final String F_VIDEO_URL = "videoUrl";
    private static final String F_NOTE = "note";
    private static final String F_FAVORITE = "favorite";
    private static final String F_SOURCE_SAMPLE_ID = "sourceSampleId";
    private static final String F_CREATED_AT = "createdAt";
    private static final String F_UPDATED_AT = "updatedAt";
    private static final String F_DELETED = "deleted";
    private static final String F_INGREDIENTS = "ingredients";
    private static final String F_STEPS = "steps";
    private static final String F_UNIT = "unit";
    private static final String F_QUANTITY = "quantity";
    private static final String F_CONTENT = "content";
    private static final String F_TIMER = "timerMinutes";
    private static final String F_PHOTO_ID = "photoId";
    private static final String COLLECTION_PHOTO = "photo";
    private static final String DOC_PHOTO_MAIN = "main";
    private static final String F_PHOTO_DATA = "data";

    // Firestore không tự báo lỗi khi mất mạng lúc ghi → tự đặt giờ chờ
    private static final long TIMEOUT_SECONDS = 30;
    // WriteBatch tối đa 500 thao tác
    private static final int BATCH_LIMIT = 400;

    private static final String PREFS = "sync";
    private static final String KEY_LAST_SYNC = "lastSyncAt_";

    public static class SyncResult {
        public int uploaded;
        public int downloaded;
        public int deleted;

        public boolean nothingChanged() {
            return uploaded == 0 && downloaded == 0 && deleted == 0;
        }
    }

    /** Gọi ở LUỒNG NỀN, ViewModel phải dùng postValue. */
    public interface SyncCallback {
        void onSuccess(@NonNull SyncResult result);

        void onError(@NonNull Exception error);
    }

    private final Application application;
    private final RecipeDao recipeDao;
    private final ExecutorService executor;
    private final FirebaseAuth auth;
    private final FirebaseFirestore firestore;
    private final SharedPreferences prefs;

    public SyncRepository(Application application) {
        this.application = application;
        recipeDao = AppDatabase.getInstance(application).recipeDao();
        executor = AppDatabase.databaseWriteExecutor;
        auth = FirebaseAuth.getInstance();
        firestore = FirebaseFirestore.getInstance();
        prefs = application.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 0 = chưa từng đồng bộ. */
    public long getLastSyncAt() {
        FirebaseUser user = auth.getCurrentUser();
        return user == null ? 0 : prefs.getLong(KEY_LAST_SYNC + user.getUid(), 0);
    }

    public void syncNow(@NonNull SyncCallback callback) {
        FirebaseUser user = auth.getCurrentUser();
        if (user == null) {
            callback.onError(new IllegalStateException("Chưa đăng nhập"));
            return;
        }
        String uid = user.getUid();
        executor.execute(() -> {
            try {
                SyncResult result = runSync(uid);
                prefs.edit().putLong(KEY_LAST_SYNC + uid, System.currentTimeMillis()).apply();
                callback.onSuccess(result);
            } catch (Exception e) {
                Log.w(TAG, "Đồng bộ thất bại", e);
                callback.onError(unwrap(e));
            }
        });
    }

    /** Ghi bia mộ lên mây (nếu đang đăng nhập); không chờ, mất mạng thì Firestore tự gửi sau. */
    public void markDeleted(@Nullable String cloudId) {
        FirebaseUser user = auth.getCurrentUser();
        if (user == null || cloudId == null) {
            return;
        }
        Map<String, Object> tombstone = new HashMap<>();
        tombstone.put(F_DELETED, true);
        tombstone.put(F_UPDATED_AT, System.currentTimeMillis());
        WriteBatch batch = firestore.batch();
        batch.set(recipesOf(user.getUid()).document(cloudId), tombstone);
        batch.delete(photoOf(user.getUid(), cloudId));
        batch.commit()
                .addOnFailureListener(e -> Log.w(TAG, "Không ghi được bia mộ cho " + cloudId, e));
    }

    private SyncResult runSync(String uid) throws Exception {
        CollectionReference recipes = recipesOf(uid);
        // Bắt buộc hỏi máy chủ: đọc bộ nhớ đệm có thể cũ → gộp sai
        QuerySnapshot snapshot = Tasks.await(recipes.get(Source.SERVER), TIMEOUT_SECONDS, TimeUnit.SECONDS);
        Map<String, DocumentSnapshot> remoteById = new HashMap<>();
        for (DocumentSnapshot doc : snapshot.getDocuments()) {
            remoteById.put(doc.getId(), doc);
        }

        SyncResult result = new SyncResult();
        Map<String, Map<String, Object>> uploads = new HashMap<>();
        List<String> photoDeletes = new ArrayList<>();

        // 1. Duyệt từng món trong máy, so với bản trên mây
        for (Recipe local : recipeDao.getAllNow()) {
            if (local.cloudId == null) {
                local.cloudId = Recipe.newCloudId(local.sourceSampleId);
                recipeDao.updateRecipe(local);
            }
            DocumentSnapshot remote = remoteById.remove(local.cloudId);
            Long remoteUpdatedAt = remote == null ? null : remote.getLong(F_UPDATED_AT);
            boolean remoteDeleted = remote != null && Boolean.TRUE.equals(remote.getBoolean(F_DELETED));
            String localPhotoId = localPhotoIdOf(local);
            boolean remoteHasPhotoField = remote != null && remote.contains(F_PHOTO_ID);
            String remotePhotoId = remote == null ? null : stringOr(remote.get(F_PHOTO_ID), null);

            SyncMerge.Action action = SyncMerge.decide(local.updatedAt, remoteUpdatedAt, remoteDeleted);
            if (action == SyncMerge.Action.NONE && remote != null && !remoteDeleted
                    && !remoteHasPhotoField && localPhotoId != null) {
                // Trên mây chưa có photoId → gửi lên lại kèm ảnh
                action = SyncMerge.Action.UPLOAD;
            }

            if (action == SyncMerge.Action.UPLOAD) {
                Map<String, Object> doc = toDocument(local,
                        recipeDao.getIngredientsNow(local.id), recipeDao.getStepsNow(local.id));
                putPhoto(uid, local, localPhotoId, remotePhotoId, doc, photoDeletes);
                uploads.put(local.cloudId, doc);
                result.uploaded++;
            } else if (action == SyncMerge.Action.DOWNLOAD && remote != null) {
                Recipe fromCloud = toRecipe(remote);
                fromCloud.id = local.id;
                fromCloud.imagePath = photoForDownload(uid, remote, local.imagePath, localPhotoId);
                recipeDao.replaceSyncedRecipe(fromCloud, toIngredients(remote), toSteps(remote));
                if (local.imagePath != null && !local.imagePath.equals(fromCloud.imagePath)) {
                    ImageStorage.deleteRecipePhoto(local.imagePath);
                }
                result.downloaded++;
            } else if (action == SyncMerge.Action.DELETE_LOCAL) {
                recipeDao.deleteRecipe(local);
                ImageStorage.deleteRecipePhoto(local.imagePath);
                result.deleted++;
            }
        }

        // 2. Món chỉ có trên mây → tải về (trừ bia mộ)
        for (DocumentSnapshot remote : remoteById.values()) {
            boolean remoteDeleted = Boolean.TRUE.equals(remote.getBoolean(F_DELETED));
            if (SyncMerge.decide(null, remote.getLong(F_UPDATED_AT), remoteDeleted) == SyncMerge.Action.DOWNLOAD) {
                Recipe fromCloud = toRecipe(remote);
                fromCloud.imagePath = photoForDownload(uid, remote, null, null);
                recipeDao.insertSyncedRecipe(fromCloud, toIngredients(remote), toSteps(remote));
                result.downloaded++;
            }
        }

        // 3. Gửi các món cần gửi lên, mỗi batch tối đa BATCH_LIMIT thao tác
        WriteBatch batch = firestore.batch();
        int count = 0;
        for (Map.Entry<String, Map<String, Object>> entry : uploads.entrySet()) {
            batch.set(recipes.document(entry.getKey()), entry.getValue());
            count++;
            if (count == BATCH_LIMIT) {
                Tasks.await(batch.commit(), TIMEOUT_SECONDS, TimeUnit.SECONDS);
                batch = firestore.batch();
                count = 0;
            }
        }
        for (String cloudId : photoDeletes) {
            batch.delete(photoOf(uid, cloudId));
            count++;
            if (count == BATCH_LIMIT) {
                Tasks.await(batch.commit(), TIMEOUT_SECONDS, TimeUnit.SECONDS);
                batch = firestore.batch();
                count = 0;
            }
        }
        if (count > 0) {
            Tasks.await(batch.commit(), TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
        return result;
    }

    @Nullable
    private static String localPhotoIdOf(Recipe recipe) {
        if (recipe.imagePath == null || !new File(recipe.imagePath).exists()) {
            return null;
        }
        return CloudPhoto.photoIdOf(recipe.imagePath);
    }

    /** Ghi photoId; trên mây chưa có ảnh này thì nén rồi ghi photo/main trước document món. */
    private void putPhoto(String uid, Recipe local, @Nullable String localPhotoId, @Nullable String remotePhotoId,
                          Map<String, Object> doc, List<String> photoDeletes) throws Exception {
        if (localPhotoId == null) {
            doc.put(F_PHOTO_ID, null);
            if (remotePhotoId != null) {
                photoDeletes.add(local.cloudId);
            }
            return;
        }
        if (SyncMerge.needsPhotoUpload(localPhotoId, remotePhotoId)) {
            byte[] bytes = ImageStorage.compressForUpload(application, local.imagePath,
                    CloudPhoto.PHOTO_MAX_SIZE, CloudPhoto.PHOTO_QUALITY, CloudPhoto.PHOTO_MAX_BYTES);
            if (bytes == null) {
                Log.w(TAG, "Không nén được ảnh của món " + local.cloudId);
                return;
            }
            Map<String, Object> photoDoc = new HashMap<>();
            photoDoc.put(F_PHOTO_DATA, Blob.fromBytes(bytes));
            Tasks.await(photoOf(uid, local.cloudId).set(photoDoc), TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
        doc.put(F_PHOTO_ID, localPhotoId);
    }

    /** Trả về đường dẫn ảnh sẽ ghi vào CSDL (giữ / tải / bỏ theo SyncMerge.decidePhoto). */
    @Nullable
    private String photoForDownload(String uid, DocumentSnapshot remote, @Nullable String currentPath,
                                    @Nullable String localPhotoId) throws Exception {
        String remotePhotoId = stringOr(remote.get(F_PHOTO_ID), null);
        SyncMerge.PhotoAction action = SyncMerge.decidePhoto(localPhotoId, remote.contains(F_PHOTO_ID), remotePhotoId);
        if (action == SyncMerge.PhotoAction.REMOVE) {
            return null;
        }
        if (action == SyncMerge.PhotoAction.KEEP) {
            return currentPath;
        }
        DocumentSnapshot photo = Tasks.await(photoOf(uid, remote.getId()).get(Source.SERVER),
                TIMEOUT_SECONDS, TimeUnit.SECONDS);
        Object data = photo.get(F_PHOTO_DATA);
        if (!(data instanceof Blob)) {
            return currentPath;
        }
        String saved = ImageStorage.saveRecipePhotoBytes(application, ((Blob) data).toBytes(), remotePhotoId);
        return saved != null ? saved : currentPath;
    }

    private CollectionReference recipesOf(String uid) {
        return firestore.collection(COLLECTION_USERS).document(uid).collection(COLLECTION_RECIPES);
    }

    private DocumentReference photoOf(String uid, String cloudId) {
        return recipesOf(uid).document(cloudId).collection(COLLECTION_PHOTO).document(DOC_PHOTO_MAIN);
    }

    /** Lấy lỗi gốc trong ExecutionException. */
    private static Exception unwrap(Exception e) {
        if (e instanceof ExecutionException && e.getCause() instanceof Exception) {
            return (Exception) e.getCause();
        }
        return e;
    }

    // ---------- Chuyển đổi Room ↔ Firestore (không gửi id / imagePath của máy) ----------

    private static Map<String, Object> toDocument(Recipe recipe, List<Ingredient> ingredients, List<Step> steps) {
        Map<String, Object> doc = new HashMap<>();
        doc.put(F_NAME, recipe.name);
        doc.put(F_CATEGORY, recipe.category);
        doc.put(F_COOK_TIME, recipe.cookTimeMinutes);
        doc.put(F_SERVINGS, recipe.servings);
        doc.put(F_VIDEO_URL, recipe.videoUrl);
        doc.put(F_NOTE, recipe.note);
        doc.put(F_FAVORITE, recipe.favorite);
        doc.put(F_SOURCE_SAMPLE_ID, recipe.sourceSampleId);
        doc.put(F_CREATED_AT, recipe.createdAt);
        doc.put(F_UPDATED_AT, recipe.updatedAt);
        doc.put(F_DELETED, false);

        List<Map<String, Object>> ingredientList = new ArrayList<>();
        for (Ingredient ingredient : ingredients) {
            Map<String, Object> item = new HashMap<>();
            item.put(F_NAME, ingredient.name);
            item.put(F_QUANTITY, ingredient.quantity);
            item.put(F_UNIT, ingredient.unit);
            ingredientList.add(item);
        }
        doc.put(F_INGREDIENTS, ingredientList);

        List<Map<String, Object>> stepList = new ArrayList<>();
        for (Step step : steps) {
            Map<String, Object> item = new HashMap<>();
            item.put(F_CONTENT, step.content);
            item.put(F_TIMER, step.timerMinutes);
            stepList.add(item);
        }
        doc.put(F_STEPS, stepList);
        return doc;
    }

    private static Recipe toRecipe(DocumentSnapshot doc) {
        Recipe recipe = new Recipe();
        recipe.cloudId = doc.getId();
        recipe.name = stringOr(doc.getString(F_NAME), "");
        recipe.category = stringOr(doc.getString(F_CATEGORY), Recipe.CATEGORY_MAIN);
        recipe.cookTimeMinutes = (int) longOr(doc.getLong(F_COOK_TIME), 0);
        recipe.servings = (int) longOr(doc.getLong(F_SERVINGS), 2);
        recipe.videoUrl = doc.getString(F_VIDEO_URL);
        recipe.note = doc.getString(F_NOTE);
        recipe.favorite = Boolean.TRUE.equals(doc.getBoolean(F_FAVORITE));
        recipe.sourceSampleId = doc.getString(F_SOURCE_SAMPLE_ID);
        recipe.createdAt = longOr(doc.getLong(F_CREATED_AT), 0);
        recipe.updatedAt = longOr(doc.getLong(F_UPDATED_AT), 0);
        return recipe;
    }

    private static List<Ingredient> toIngredients(DocumentSnapshot doc) {
        List<Ingredient> result = new ArrayList<>();
        for (Map<?, ?> item : mapList(doc.get(F_INGREDIENTS))) {
            Ingredient ingredient = new Ingredient();
            ingredient.name = stringOr(item.get(F_NAME), "");
            ingredient.quantity = numberOr(item.get(F_QUANTITY)).doubleValue();
            ingredient.unit = stringOr(item.get(F_UNIT), "");
            result.add(ingredient);
        }
        return result;
    }

    private static List<Step> toSteps(DocumentSnapshot doc) {
        List<Step> result = new ArrayList<>();
        for (Map<?, ?> item : mapList(doc.get(F_STEPS))) {
            Step step = new Step();
            step.content = stringOr(item.get(F_CONTENT), "");
            step.timerMinutes = numberOr(item.get(F_TIMER)).intValue();
            result.add(step);
        }
        return result;
    }

    private static List<Map<?, ?>> mapList(@Nullable Object value) {
        List<Map<?, ?>> result = new ArrayList<>();
        if (value instanceof List) {
            for (Object item : (List<?>) value) {
                if (item instanceof Map) {
                    result.add((Map<?, ?>) item);
                }
            }
        }
        return result;
    }

    private static String stringOr(@Nullable Object value, String fallback) {
        return value instanceof String ? (String) value : fallback;
    }

    private static long longOr(@Nullable Long value, long fallback) {
        return value != null ? value : fallback;
    }

    // Firestore trả số dạng Long hoặc Double → đọc chung qua Number
    private static Number numberOr(@Nullable Object value) {
        return value instanceof Number ? (Number) value : 0;
    }
}
