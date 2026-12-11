package com.sobep.ui.auth;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.sobep.R;
import com.sobep.data.repository.AuthRepository;

/** ViewModel màn Đăng nhập (CN13): email + mật khẩu, Google, quên mật khẩu. */
public class LoginViewModel extends AuthFormViewModel {

    private final MutableLiveData<String> resetSentEmail = new MutableLiveData<>(null);

    public LoginViewModel(@NonNull Application application) {
        super(application);
    }

    public LiveData<String> getResetSentEmail() {
        return resetSentEmail;
    }

    public void signIn(String email, String password) {
        if (isBusy()) {
            return;
        }
        resetSentEmail.setValue(null);
        String cleanEmail = cleanEmail(email);
        // Kiểm tra cả 2 ô để báo hết lỗi một lượt
        boolean emailOk = check(emailError, AuthFormHelper.validateEmail(cleanEmail));
        boolean passwordOk = check(passwordError, password == null || password.isEmpty()
                ? R.string.error_password_required : 0);
        if (!emailOk || !passwordOk) {
            return;
        }
        startLoading();
        repository.signIn(cleanEmail, password, resultCallback());
    }

    /** Trả về false nếu đang bận. */
    public boolean beginGoogleSignIn() {
        if (isBusy()) {
            return false;
        }
        emailError.setValue(0);
        passwordError.setValue(0);
        resetSentEmail.setValue(null);
        startLoading();
        return true;
    }

    public void sendPasswordReset(String email) {
        if (isBusy()) {
            return;
        }
        resetSentEmail.setValue(null);
        passwordError.setValue(0);
        String cleanEmail = cleanEmail(email);
        int error = AuthFormHelper.validateEmail(cleanEmail);
        if (error == R.string.error_email_required) {
            error = R.string.error_email_required_for_reset;
        }
        if (!check(emailError, error)) {
            return;
        }
        startLoading();
        repository.sendPasswordReset(cleanEmail, new AuthRepository.ResetCallback() {
            @Override
            public void onSent() {
                stopLoading();
                resetSentEmail.setValue(cleanEmail);
            }

            @Override
            public void onError(@NonNull Exception error) {
                showError(AuthFormHelper.messageForPasswordReset(error));
            }
        });
    }

    public void signInWithGoogle(String idToken) {
        repository.signInWithGoogle(idToken, resultCallback());
    }

    public void onGoogleCancelled() {
        stopLoading();
    }

    public void onGoogleError(@StringRes int messageRes) {
        showError(messageRes);
    }
}
