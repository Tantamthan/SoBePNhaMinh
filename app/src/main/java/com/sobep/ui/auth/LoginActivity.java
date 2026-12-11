package com.sobep.ui.auth;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.sobep.R;
import com.sobep.databinding.ActivityLoginBinding;
import com.sobep.ui.BaseActivity;
import com.sobep.util.IntentKeys;

/** Màn 10 · Đăng nhập (CN13): email + mật khẩu hoặc Google (Credential Manager), quên mật khẩu. */
public class LoginActivity extends BaseActivity {

    private static final String TAG = "LoginActivity";

    private ActivityLoginBinding binding;
    private LoginViewModel viewModel;

    private final ActivityResultLauncher<Intent> registerLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK) {
                    Intent data = result.getData();
                    finishSignedIn(data == null ? null : data.getStringExtra(IntentKeys.EXTRA_EMAIL));
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityLoginBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        applySystemBarInsets(binding.getRoot());

        viewModel = new ViewModelProvider(this).get(LoginViewModel.class);

        setupActions();
        observeViewModel();
    }

    private void setupActions() {
        binding.buttonBack.setOnClickListener(v -> finish());
        binding.buttonSignIn.setOnClickListener(v -> submit());
        binding.editPassword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit();
                return true;
            }
            return false;
        });
        binding.buttonGoogle.setOnClickListener(v -> startGoogleSignIn());
        binding.buttonForgotPassword.setOnClickListener(v ->
                viewModel.sendPasswordReset(binding.editEmail.getText().toString()));
        binding.buttonGoRegister.setOnClickListener(v -> {
            Intent intent = new Intent(this, RegisterActivity.class);
            intent.putExtra(IntentKeys.EXTRA_EMAIL, binding.editEmail.getText().toString().trim());
            registerLauncher.launch(intent);
        });
    }

    private void submit() {
        viewModel.signIn(binding.editEmail.getText().toString(), binding.editPassword.getText().toString());
    }

    /** Mở bảng chọn tài khoản Google của hệ thống. */
    private void startGoogleSignIn() {
        if (!viewModel.beginGoogleSignIn()) {
            return;
        }
        GetSignInWithGoogleOption googleOption =
                new GetSignInWithGoogleOption.Builder(getString(R.string.default_web_client_id)).build();
        GetCredentialRequest request = new GetCredentialRequest.Builder()
                .addCredentialOption(googleOption)
                .build();

        CredentialManager.create(this).getCredentialAsync(
                this,
                request,
                null,
                ContextCompat.getMainExecutor(this),
                new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                    @Override
                    public void onResult(GetCredentialResponse response) {
                        handleGoogleCredential(response.getCredential());
                    }

                    @Override
                    public void onError(@NonNull GetCredentialException e) {
                        if (e instanceof GetCredentialCancellationException) {
                            viewModel.onGoogleCancelled();
                        } else {
                            Log.w(TAG, "Không lấy được tài khoản Google", e);
                            viewModel.onGoogleError(AuthFormHelper.messageForGoogle(e));
                        }
                    }
                });
    }

    private void handleGoogleCredential(Credential credential) {
        if (credential instanceof CustomCredential
                && GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(credential.getType())) {
            GoogleIdTokenCredential googleCredential = GoogleIdTokenCredential.createFrom(credential.getData());
            viewModel.signInWithGoogle(googleCredential.getIdToken());
        } else {
            Log.w(TAG, "Kiểu credential không mong đợi: " + credential.getType());
            viewModel.onGoogleError(R.string.error_google_failed);
        }
    }

    private void observeViewModel() {
        viewModel.isLoading().observe(this, loading -> {
            boolean busy = Boolean.TRUE.equals(loading);
            binding.progress.setVisibility(busy ? View.VISIBLE : View.GONE);
            binding.buttonSignIn.setEnabled(!busy);
            binding.buttonGoogle.setEnabled(!busy);
            binding.buttonGoRegister.setEnabled(!busy);
            binding.buttonForgotPassword.setEnabled(!busy);
            binding.editEmail.setEnabled(!busy);
            binding.editPassword.setEnabled(!busy);
        });
        viewModel.getEmailError().observe(this, res -> showFieldError(binding.textEmailError, res));
        viewModel.getPasswordError().observe(this, res -> showFieldError(binding.textPasswordError, res));
        viewModel.getMessage().observe(this, res -> {
            binding.textError.setVisibility(res == null ? View.GONE : View.VISIBLE);
            if (res != null) {
                binding.textError.setText(res);
            }
        });
        viewModel.getResetSentEmail().observe(this, email -> {
            binding.textInfo.setVisibility(email == null ? View.GONE : View.VISIBLE);
            if (email != null) {
                binding.textInfo.setText(getString(R.string.reset_password_sent, email));
            }
        });
        viewModel.getSignedInEmail().observe(this, email -> {
            if (email != null) {
                finishSignedIn(email);
            }
        });
    }

    /** Lỗi hiện bằng dòng chữ dưới ô; 0 = hợp lệ → ẩn. */
    private void showFieldError(TextView errorView, Integer res) {
        boolean hasError = res != null && res != 0;
        errorView.setVisibility(hasError ? View.VISIBLE : View.GONE);
        if (hasError) {
            errorView.setText(res);
        }
    }

    private void finishSignedIn(@Nullable String email) {
        Intent data = new Intent();
        data.putExtra(IntentKeys.EXTRA_EMAIL, email);
        setResult(Activity.RESULT_OK, data);
        finish();
    }
}
