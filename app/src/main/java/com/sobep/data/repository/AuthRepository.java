package com.sobep.data.repository;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.credentials.ClearCredentialStateRequest;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.exceptions.ClearCredentialException;

import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.AuthResult;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GoogleAuthProvider;

/** CN13: Firebase Auth – đăng ký, đăng nhập (email / Google), quên mật khẩu, đăng xuất. Không đụng Room. */
public class AuthRepository {

    private static final String TAG = "AuthRepository";

    public interface Callback {
        void onSuccess(@NonNull FirebaseUser user);

        void onError(@NonNull Exception error);
    }

    public interface ResetCallback {
        void onSent();

        void onError(@NonNull Exception error);
    }

    private final FirebaseAuth auth;

    public AuthRepository() {
        auth = FirebaseAuth.getInstance();
    }

    /** Người đang đăng nhập; null = chưa đăng nhập. */
    @Nullable
    public FirebaseUser getCurrentUser() {
        return auth.getCurrentUser();
    }

    public boolean isSignedIn() {
        return auth.getCurrentUser() != null;
    }

    public void register(String email, String password, Callback callback) {
        handle(auth.createUserWithEmailAndPassword(email, password), callback);
    }

    public void signIn(String email, String password, Callback callback) {
        handle(auth.signInWithEmailAndPassword(email, password), callback);
    }

    /** Gửi thư đặt lại mật khẩu. Email chưa đăng ký vẫn báo thành công (Firebase chống dò email). */
    public void sendPasswordReset(String email, ResetCallback callback) {
        auth.setLanguageCode("vi");
        auth.sendPasswordResetEmail(email).addOnCompleteListener(task -> {
            if (task.isSuccessful()) {
                callback.onSent();
            } else {
                Exception error = task.getException();
                callback.onError(error != null ? error : new IllegalStateException("Không gửi được thư"));
            }
        });
    }

    /** Đăng nhập bằng idToken Google; lần đầu Firebase tự tạo tài khoản. */
    public void signInWithGoogle(String idToken, Callback callback) {
        AuthCredential credential = GoogleAuthProvider.getCredential(idToken, null);
        handle(auth.signInWithCredential(credential), callback);
    }

    /** Đăng xuất (không xoá món trong Room) và xoá trạng thái Credential Manager để lần sau chọn được tài khoản khác. */
    public void signOut(@NonNull Context context) {
        auth.signOut();
        CredentialManager.create(context).clearCredentialStateAsync(
                new ClearCredentialStateRequest(),
                null,
                ContextCompat.getMainExecutor(context),
                new CredentialManagerCallback<Void, ClearCredentialException>() {
                    @Override
                    public void onResult(Void result) {
                    }

                    @Override
                    public void onError(@NonNull ClearCredentialException e) {
                        Log.w(TAG, "Không xoá được trạng thái Credential Manager", e);
                    }
                });
    }

    private void handle(Task<AuthResult> task, Callback callback) {
        task.addOnCompleteListener(result -> {
            FirebaseUser user = result.isSuccessful() ? auth.getCurrentUser() : null;
            if (user != null) {
                callback.onSuccess(user);
            } else {
                Exception error = result.getException();
                callback.onError(error != null ? error : new IllegalStateException("Không có người dùng"));
            }
        });
    }
}
