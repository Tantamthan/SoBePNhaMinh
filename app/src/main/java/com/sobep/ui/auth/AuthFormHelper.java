package com.sobep.ui.auth;

import android.util.Patterns;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.exceptions.GetCredentialInterruptedException;
import androidx.credentials.exceptions.NoCredentialException;

import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.FirebaseTooManyRequestsException;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseAuthInvalidUserException;
import com.google.firebase.auth.FirebaseAuthUserCollisionException;
import com.google.firebase.auth.FirebaseAuthWeakPasswordException;
import com.sobep.R;

/** Kiểm tra ô nhập và đổi lỗi Firebase thành câu tiếng Việt (mã chuỗi, 0 = không lỗi). */
public final class AuthFormHelper {

    public static final int MIN_PASSWORD_LENGTH = 6;

    private AuthFormHelper() {
    }

    @StringRes
    public static int validateEmail(@Nullable String email) {
        if (email == null || email.isEmpty()) {
            return R.string.error_email_required;
        }
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            return R.string.error_email_invalid;
        }
        return 0;
    }

    @StringRes
    public static int validatePassword(@Nullable String password) {
        if (password == null || password.isEmpty()) {
            return R.string.error_password_required;
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            return R.string.error_password_short;
        }
        return 0;
    }

    /** WeakPassword là lớp con của InvalidCredentials nên phải xét trước. */
    @StringRes
    public static int messageFor(Exception error) {
        if (error instanceof FirebaseNetworkException) {
            return R.string.error_auth_network;
        }
        if (error instanceof FirebaseTooManyRequestsException) {
            return R.string.error_auth_too_many;
        }
        if (error instanceof FirebaseAuthWeakPasswordException) {
            return R.string.error_password_short;
        }
        if (error instanceof FirebaseAuthUserCollisionException) {
            return R.string.error_auth_email_in_use;
        }
        if (error instanceof FirebaseAuthInvalidUserException) {
            String code = ((FirebaseAuthInvalidUserException) error).getErrorCode();
            return "ERROR_USER_DISABLED".equals(code)
                    ? R.string.error_auth_user_disabled : R.string.error_auth_wrong_credentials;
        }
        if (error instanceof FirebaseAuthInvalidCredentialsException) {
            String code = ((FirebaseAuthInvalidCredentialsException) error).getErrorCode();
            return "ERROR_INVALID_EMAIL".equals(code)
                    ? R.string.error_email_invalid : R.string.error_auth_wrong_credentials;
        }
        if (isProviderDisabled(error)) {
            return R.string.error_auth_not_enabled;
        }
        return R.string.error_auth_unknown;
    }

    /** Lỗi gửi thư quên mật khẩu (không báo "sai mật khẩu"). */
    @StringRes
    public static int messageForPasswordReset(Exception error) {
        if (error instanceof FirebaseAuthInvalidUserException) {
            String code = ((FirebaseAuthInvalidUserException) error).getErrorCode();
            return "ERROR_USER_DISABLED".equals(code)
                    ? R.string.error_auth_user_disabled : R.string.error_reset_no_account;
        }
        int res = messageFor(error);
        return res == R.string.error_auth_wrong_credentials ? R.string.error_auth_unknown : res;
    }

    /** Lỗi lấy tài khoản Google từ Credential Manager. */
    @StringRes
    public static int messageForGoogle(GetCredentialException error) {
        if (error instanceof NoCredentialException) {
            return R.string.error_google_no_account;
        }
        if (error instanceof GetCredentialInterruptedException) {
            return R.string.error_auth_network;
        }
        // Thường do cấu hình (thiếu SHA-1, sai Web client ID)
        return R.string.error_google_failed;
    }

    /** Chưa bật Email/Password trong Firebase Console. */
    private static boolean isProviderDisabled(Exception error) {
        if (error instanceof FirebaseAuthException
                && "ERROR_OPERATION_NOT_ALLOWED".equals(((FirebaseAuthException) error).getErrorCode())) {
            return true;
        }
        String message = error.getMessage();
        return message != null && message.contains("CONFIGURATION_NOT_FOUND");
    }
}
