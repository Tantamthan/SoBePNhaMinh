package com.sobep.data.repository;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.TaskCompletionSource;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.Blob;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.Source;
import com.google.firebase.firestore.WriteBatch;
import com.sobep.data.community.CommunityRecipe;
import com.sobep.data.local.entity.Ingredient;
import com.sobep.data.local.entity.Recipe;
import com.sobep.data.local.entity.Step;
import com.sobep.util.CloudPhoto;
import com.sobep.util.CommunityMapper;
import com.sobep.util.ImageStorage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * CN15: tab Cộng đồng – đăng món, tải bài mới nhất, gỡ bài, báo cáo bài.
 * Ảnh nén nhỏ lưu thẳng vào Firestore (Blob), không dùng Storage. Quyền do firestore.rules kiểm tra.
 */
public class CommunityRepository {

    private static final String TAG = "CommunityRepository";

    private static final String COLLECTION_COMMUNITY = "community_recipes";
    private static final String COLLECTION_REPORTS = "reports";
    private static final String COLLECTION_PHOTO = "photo";
    private static final String DOC_PHOTO_MAIN = "main";
    private static final String F_REASON = "reason";
    private static final String F_REPORTED_AT = "reportedAt";

    /** Phải khớp danh sách trong firestore.rules. */
    public static final String REASON_INAPPROPRIATE = "inappropriate";
    public static final String REASON_SPAM = "spam";
    public static final String REASON_OTHER = "other";

    // 50 bài mới nhất: đỡ tốn lượt đọc miễn phí
    private static final int PAGE_SIZE = 50;
    // Mất mạng thì lệnh GHI của Firestore không báo lỗi mà chờ mãi → tự đặt giờ chờ
    private static final long TIMEOUT_SECONDS = 15;

    // Bài đã báo cáo → ẩn trên máy này
    private static final String PREFS = "community";
    private static final String KEY_HIDDEN = "hidden_";

    private static final ExecutorService PHOTO_EXECUTOR = Executors.newSingleThreadExecutor();

    public interface Callback<T> {
        void onSuccess(T result);

        void onError(@NonNull Exception error);
    }

    public static final class LatestPosts {
        public final List<CommunityRecipe> posts;
        public final int hiddenCount;

        public LatestPosts(List<CommunityRecipe> posts, int hiddenCount) {
            this.posts = posts;
            this.hiddenCount = hiddenCount;
        }
    }

    private final Application application;
    private final FirebaseAuth auth;
    private final FirebaseFirestore firestore;
    private final SharedPreferences prefs;

    public CommunityRepository(Application application) {
        this.application = application;
        auth = FirebaseAuth.getInstance();
        firestore = FirebaseFirestore.getInstance();
        prefs = application.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    @Nullable
    public String getCurrentUid() {
        FirebaseUser user = auth.getCurrentUser();
        return user == null ? null : user.getUid();
    }

    public String getAuthorName() {
        FirebaseUser user = auth.getCurrentUser();
        return user == null ? "" : CommunityMapper.authorNameFor(user.getDisplayName(), user.getEmail());
    }

    public void loadLatest(@NonNull Callback<LatestPosts> callback) {
        String uid = getCurrentUid();
        if (uid == null) {
            callback.onError(new IllegalStateException("Chưa đăng nhập"));
            return;
        }
        Set<String> hidden = getHiddenPostIds(uid);
        Task<QuerySnapshot> task = community()
                .orderBy(CommunityMapper.F_POSTED_AT, Query.Direction.DESCENDING)
                .limit(PAGE_SIZE)
                // Bắt buộc hỏi máy chủ: mất mạng thì báo lỗi
                .get(Source.SERVER);
        withTimeout(task).addOnCompleteListener(result -> {
            if (!result.isSuccessful() || result.getResult() == null) {
                callback.onError(errorOf(result));
                return;
            }
            List<CommunityRecipe> posts = new ArrayList<>();
            int hiddenCount = 0;
            for (DocumentSnapshot doc : result.getResult().getDocuments()) {
                if (hidden.contains(doc.getId())) {
                    hiddenCount++;
                    continue;
                }
                CommunityRecipe post = CommunityMapper.fromDocument(doc.getId(), doc.getData());
                Object thumb = doc.get(CommunityMapper.F_THUMB);
                if (thumb instanceof Blob) {
                    post.thumb = ((Blob) thumb).toBytes();
                }
                posts.add(post);
            }
            callback.onSuccess(new LatestPosts(posts, hiddenCount));
        });
    }

    /** Tải ảnh lớn của một bài; không có ảnh → onSuccess(null). */
    public void loadPhoto(@NonNull String postId, @NonNull Callback<byte[]> callback) {
        withTimeout(photoOf(postId).get()).addOnCompleteListener(result -> {
            if (!result.isSuccessful() || result.getResult() == null) {
                callback.onError(errorOf(result));
                return;
            }
            Object data = result.getResult().get(CommunityMapper.F_PHOTO_DATA);
            callback.onSuccess(data instanceof Blob ? ((Blob) data).toBytes() : null);
        });
    }

    /** Đăng món (đăng lại cùng món thì cập nhật bài cũ). Nén ảnh ở luồng nền rồi ghi bài + ảnh chung một WriteBatch. */
    public void publish(@NonNull Recipe recipe, @NonNull List<Ingredient> ingredients, @NonNull List<Step> steps,
                        @NonNull Callback<Void> callback) {
        String uid = getCurrentUid();
        if (uid == null || recipe.cloudId == null) {
            callback.onError(new IllegalStateException("Chưa đăng nhập"));
            return;
        }
        Map<String, Object> doc = CommunityMapper.toDocument(uid, getAuthorName(), recipe, ingredients, steps,
                System.currentTimeMillis());
        String postId = CommunityMapper.postIdFor(uid, recipe.cloudId);
        String photoPath = recipe.imagePath;

        // Bước 1: nén ảnh ở luồng nền
        TaskCompletionSource<EncodedPhotos> encoding = new TaskCompletionSource<>();
        PHOTO_EXECUTOR.execute(() -> {
            try {
                encoding.setResult(encodePhotos(photoPath));
            } catch (RuntimeException e) {
                encoding.setException(e);
            }
        });
        encoding.getTask()
                // Bước 2: chạy tiếp trên main thread
                .continueWithTask(encoded -> {
                    EncodedPhotos photos = null;
                    if (encoded.isSuccessful()) {
                        photos = encoded.getResult();
                    } else {
                        Log.w(TAG, "Không nén được ảnh, đăng không kèm ảnh", encoded.getException());
                    }
                    WriteBatch batch = firestore.batch();
                    if (photos != null) {
                        doc.put(CommunityMapper.F_THUMB, Blob.fromBytes(photos.thumb));
                        Map<String, Object> photoDoc = new HashMap<>();
                        photoDoc.put(CommunityMapper.F_PHOTO_DATA, Blob.fromBytes(photos.full));
                        batch.set(photoOf(postId), photoDoc);
                    } else {
                        batch.delete(photoOf(postId));
                    }
                    batch.set(community().document(postId), doc);
                    return withTimeout(batch.commit());
                })
                .addOnCompleteListener(result -> {
                    if (result.isSuccessful()) {
                        callback.onSuccess(null);
                    } else {
                        callback.onError(errorOf(result));
                    }
                });
    }

    private static final class EncodedPhotos {
        final byte[] full;
        final byte[] thumb;

        EncodedPhotos(byte[] full, byte[] thumb) {
            this.full = full;
            this.thumb = thumb;
        }
    }

    /** Chạy ở luồng nền. Không có ảnh / nén không đạt → null. */
    @Nullable
    private EncodedPhotos encodePhotos(@Nullable String path) {
        byte[] full = ImageStorage.compressForUpload(application, path,
                CloudPhoto.PHOTO_MAX_SIZE, CloudPhoto.PHOTO_QUALITY, CloudPhoto.PHOTO_MAX_BYTES);
        if (full == null) {
            return null;
        }
        byte[] thumb = ImageStorage.compressForUpload(application, path,
                CloudPhoto.THUMB_MAX_SIZE, CloudPhoto.THUMB_QUALITY, CloudPhoto.THUMB_MAX_BYTES);
        return thumb == null ? null : new EncodedPhotos(full, thumb);
    }

    /** Gỡ bài của mình; xoá luôn ảnh photo/main (Firestore không tự xoá document con). */
    public void delete(@NonNull CommunityRecipe post, @NonNull Callback<Void> callback) {
        WriteBatch batch = firestore.batch();
        batch.delete(photoOf(post.postId));
        batch.delete(community().document(post.postId));
        withTimeout(batch.commit()).addOnCompleteListener(result -> {
            if (result.isSuccessful()) {
                callback.onSuccess(null);
            } else {
                callback.onError(errorOf(result));
            }
        });
    }

    /** Báo cáo bài của người khác và ẩn bài trên máy này ngay. */
    public void report(@NonNull CommunityRecipe post, @NonNull String reason, @NonNull Callback<Void> callback) {
        String uid = getCurrentUid();
        if (uid == null) {
            callback.onError(new IllegalStateException("Chưa đăng nhập"));
            return;
        }
        hidePost(uid, post.postId);
        Map<String, Object> data = new HashMap<>();
        data.put(F_REASON, reason);
        data.put(F_REPORTED_AT, System.currentTimeMillis());
        withTimeout(community().document(post.postId).collection(COLLECTION_REPORTS).document(uid).set(data))
                .addOnCompleteListener(result -> {
                    if (result.isSuccessful()) {
                        callback.onSuccess(null);
                    } else {
                        Log.w(TAG, "Không gửi được báo cáo " + post.postId, result.getException());
                        callback.onError(errorOf(result));
                    }
                });
    }

    public Set<String> getHiddenPostIds(@NonNull String uid) {
        // Trả bản sao: không được sửa Set của SharedPreferences
        return new HashSet<>(prefs.getStringSet(KEY_HIDDEN + uid, new HashSet<>()));
    }

    private void hidePost(String uid, String postId) {
        Set<String> hidden = getHiddenPostIds(uid);
        hidden.add(postId);
        prefs.edit().putStringSet(KEY_HIDDEN + uid, hidden).apply();
    }

    private CollectionReference community() {
        return firestore.collection(COLLECTION_COMMUNITY);
    }

    private DocumentReference photoOf(String postId) {
        return community().document(postId).collection(COLLECTION_PHOTO).document(DOC_PHOTO_MAIN);
    }

    private static <T> Task<T> withTimeout(Task<T> task) {
        return Tasks.withTimeout(task, TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    private static Exception errorOf(Task<?> task) {
        Exception error = task.getException();
        return error != null ? error : new IllegalStateException("Không có kết quả");
    }
}
