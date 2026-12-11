package com.sobep.util;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * CN14: quyết định làm gì với một món khi đồng bộ máy ↔ Firestore.
 * Quy tắc "bản sửa sau cùng thắng" theo updatedAt; "bia mộ" (deleted) mới hơn thì xoá món trong máy.
 */
public final class SyncMerge {

    public enum Action {
        NONE,
        UPLOAD,
        DOWNLOAD,
        DELETE_LOCAL
    }

    /** Làm gì với ẢNH của món khi tải bản trên mây về máy. */
    public enum PhotoAction {
        KEEP,
        DOWNLOAD,
        REMOVE
    }

    private SyncMerge() {
    }

    /** remoteHasPhotoField = false: bản trên mây chưa có thông tin ảnh → giữ nguyên ảnh trong máy. */
    @NonNull
    public static PhotoAction decidePhoto(@Nullable String localPhotoId, boolean remoteHasPhotoField,
                                          @Nullable String remotePhotoId) {
        if (!remoteHasPhotoField) {
            return PhotoAction.KEEP;
        }
        if (remotePhotoId == null) {
            return localPhotoId == null ? PhotoAction.KEEP : PhotoAction.REMOVE;
        }
        if (remotePhotoId.equals(localPhotoId) || !CloudPhoto.isSafePhotoId(remotePhotoId)) {
            return PhotoAction.KEEP;
        }
        return PhotoAction.DOWNLOAD;
    }

    /** Trên mây đã có đúng ảnh này thì không gửi lại. */
    public static boolean needsPhotoUpload(@Nullable String localPhotoId, @Nullable String remotePhotoId) {
        return localPhotoId != null && !localPhotoId.equals(remotePhotoId);
    }

    @NonNull
    public static Action decide(@Nullable Long localUpdatedAt, @Nullable Long remoteUpdatedAt,
                                boolean remoteDeleted) {
        if (localUpdatedAt == null && remoteUpdatedAt == null) {
            return Action.NONE;
        }
        if (remoteUpdatedAt == null) {
            return Action.UPLOAD;
        }
        if (localUpdatedAt == null) {
            return remoteDeleted ? Action.NONE : Action.DOWNLOAD;
        }
        if (remoteDeleted) {
            return remoteUpdatedAt >= localUpdatedAt ? Action.DELETE_LOCAL : Action.UPLOAD;
        }
        if (localUpdatedAt > remoteUpdatedAt) {
            return Action.UPLOAD;
        }
        if (remoteUpdatedAt > localUpdatedAt) {
            return Action.DOWNLOAD;
        }
        return Action.NONE;
    }
}
