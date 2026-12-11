package com.sobep.ui.account;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.firebase.auth.FirebaseUser;
import com.sobep.R;
import com.sobep.data.repository.AuthRepository;
import com.sobep.data.repository.SyncRepository;
import com.sobep.util.FirestoreErrors;

/** ViewModel màn Tài khoản; giữ trạng thái đồng bộ nên xoay màn hình không gửi lại 2 lần. */
public class AccountViewModel extends AndroidViewModel {

    private final AuthRepository authRepository = new AuthRepository();
    private final SyncRepository syncRepository;

    private final MutableLiveData<Boolean> syncing = new MutableLiveData<>(false);
    private final MutableLiveData<SyncRepository.SyncResult> syncResult = new MutableLiveData<>(null);
    private final MutableLiveData<Integer> syncError = new MutableLiveData<>(null);
    private final MutableLiveData<Long> lastSyncAt = new MutableLiveData<>(0L);

    public AccountViewModel(@NonNull Application application) {
        super(application);
        syncRepository = new SyncRepository(application);
        lastSyncAt.setValue(syncRepository.getLastSyncAt());
    }

    public boolean isSignedIn() {
        return authRepository.isSignedIn();
    }

    @Nullable
    public String getEmail() {
        FirebaseUser user = authRepository.getCurrentUser();
        return user == null ? null : user.getEmail();
    }

    public LiveData<Boolean> isSyncing() {
        return syncing;
    }

    public LiveData<SyncRepository.SyncResult> getSyncResult() {
        return syncResult;
    }

    public LiveData<Integer> getSyncError() {
        return syncError;
    }

    public LiveData<Long> getLastSyncAt() {
        return lastSyncAt;
    }

    /** CN14: đang đồng bộ thì bỏ qua lần bấm tiếp. */
    public void syncNow() {
        if (Boolean.TRUE.equals(syncing.getValue())) {
            return;
        }
        syncing.setValue(true);
        syncError.setValue(null);
        syncRepository.syncNow(new SyncRepository.SyncCallback() {
            // Chạy ở LUỒNG NỀN → dùng postValue
            @Override
            public void onSuccess(@NonNull SyncRepository.SyncResult result) {
                syncResult.postValue(result);
                lastSyncAt.postValue(syncRepository.getLastSyncAt());
                syncing.postValue(false);
            }

            @Override
            public void onError(@NonNull Exception error) {
                syncError.postValue(messageForSyncError(error));
                syncing.postValue(false);
            }
        });
    }

    public void signOut() {
        authRepository.signOut(getApplication());
    }

    @StringRes
    static int messageForSyncError(Exception error) {
        return FirestoreErrors.messageFor(error, R.string.error_sync_unknown);
    }
}
