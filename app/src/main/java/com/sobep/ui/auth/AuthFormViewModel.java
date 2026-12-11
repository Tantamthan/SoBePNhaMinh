package com.sobep.ui.auth;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.firebase.auth.FirebaseUser;
import com.sobep.data.repository.AuthRepository;

/** Phần chung của Login/RegisterViewModel: trạng thái đang gửi, lỗi từng ô, kết quả. */
public abstract class AuthFormViewModel extends AndroidViewModel {

    protected final AuthRepository repository = new AuthRepository();

    private final MutableLiveData<Boolean> loading = new MutableLiveData<>(false);
    // Mã chuỗi, 0 = không lỗi
    protected final MutableLiveData<Integer> emailError = new MutableLiveData<>(0);
    protected final MutableLiveData<Integer> passwordError = new MutableLiveData<>(0);
    private final MutableLiveData<Integer> message = new MutableLiveData<>(null);
    private final MutableLiveData<String> signedInEmail = new MutableLiveData<>(null);

    protected AuthFormViewModel(@NonNull Application application) {
        super(application);
    }

    public LiveData<Boolean> isLoading() {
        return loading;
    }

    public LiveData<Integer> getEmailError() {
        return emailError;
    }

    public LiveData<Integer> getPasswordError() {
        return passwordError;
    }

    public LiveData<Integer> getMessage() {
        return message;
    }

    public LiveData<String> getSignedInEmail() {
        return signedInEmail;
    }

    protected boolean isBusy() {
        return Boolean.TRUE.equals(loading.getValue());
    }

    protected void startLoading() {
        message.setValue(null);
        loading.setValue(true);
    }

    protected void stopLoading() {
        loading.setValue(false);
    }

    protected void showError(@StringRes int messageRes) {
        loading.setValue(false);
        message.setValue(messageRes);
    }

    protected AuthRepository.Callback resultCallback() {
        return new AuthRepository.Callback() {
            @Override
            public void onSuccess(@NonNull FirebaseUser user) {
                loading.setValue(false);
                signedInEmail.setValue(user.getEmail());
            }

            @Override
            public void onError(@NonNull Exception error) {
                showError(AuthFormHelper.messageFor(error));
            }
        };
    }

    protected static String cleanEmail(@Nullable String email) {
        return email == null ? "" : email.trim();
    }

    protected static boolean check(MutableLiveData<Integer> field, @StringRes int error) {
        field.setValue(error);
        return error == 0;
    }
}
