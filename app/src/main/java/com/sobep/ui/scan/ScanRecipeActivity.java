package com.sobep.ui.scan;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.ImageView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.sobep.R;
import com.sobep.databinding.ActivityScanRecipeBinding;
import com.sobep.ui.BaseActivity;
import com.sobep.util.ImageStorage;
import com.sobep.util.IntentKeys;

import java.io.IOException;

/** Màn 6 · Quét công thức: chụp / chọn ảnh → ML Kit đọc chữ → trả đoạn chữ về AddEditRecipe. */
public class ScanRecipeActivity extends BaseActivity {

    // Phòng khi hệ thống tạo lại màn này lúc đang ở app Camera
    private static final String STATE_PENDING_PHOTO_URI = "pending_photo_uri";

    private ActivityScanRecipeBinding binding;
    private ScanRecipeViewModel viewModel;

    private Uri pendingPhotoUri;

    // 1. Xin quyền CAMERA lúc chạy
    private final ActivityResultLauncher<String> cameraPermissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(),
            granted -> {
                if (granted) {
                    launchCamera();
                } else if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
                    showToast(R.string.permission_camera_denied);
                } else {
                    // Từ chối hẳn → chỉ đường vào Cài đặt
                    showPermissionBlockedDialog();
                }
            });

    // 2. Mở app Camera chụp
    private final ActivityResultLauncher<Uri> takePictureLauncher = registerForActivityResult(
            new ActivityResultContracts.TakePicture(),
            saved -> {
                if (Boolean.TRUE.equals(saved) && pendingPhotoUri != null) {
                    viewModel.setPhoto(pendingPhotoUri);
                }
                pendingPhotoUri = null;
            });

    // 3. Bộ chọn ảnh hệ thống (không cần quyền)
    private final ActivityResultLauncher<PickVisualMediaRequest> pickImageLauncher = registerForActivityResult(
            new ActivityResultContracts.PickVisualMedia(),
            uri -> {
                if (uri != null) {
                    viewModel.setPhoto(uri);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityScanRecipeBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        applySystemBarInsets(binding.getRoot());

        viewModel = new ViewModelProvider(this).get(ScanRecipeViewModel.class);

        binding.buttonBack.setOnClickListener(v -> finish());
        binding.buttonRetake.setOnClickListener(v -> takePhotoWithPermission());
        binding.buttonPickOther.setOnClickListener(v -> pickImageLauncher.launch(
                new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                        .build()));
        binding.buttonUseResult.setOnClickListener(v -> returnScannedText());

        observeViewModel();

        if (savedInstanceState == null) {
            takePhotoWithPermission();
        } else {
            String pending = savedInstanceState.getString(STATE_PENDING_PHOTO_URI);
            pendingPhotoUri = pending != null ? Uri.parse(pending) : null;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (pendingPhotoUri != null) {
            outState.putString(STATE_PENDING_PHOTO_URI, pendingPhotoUri.toString());
        }
    }

    private void observeViewModel() {
        viewModel.getPreview().observe(this, this::showPreview);
        viewModel.getStatus().observe(this, this::showStatus);
        viewModel.getRecognizedText().observe(this, text -> {
            // Chỉ điền một lần cho mỗi ảnh
            if (text != null && !viewModel.isTextShown()) {
                binding.editScannedText.setText(text);
                viewModel.markTextShown();
            }
        });
    }

    private void takePhotoWithPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            launchCamera();
        } else if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.permission_camera_title)
                    .setMessage(R.string.permission_camera_rationale)
                    .setPositiveButton(R.string.action_allow,
                            (dialog, which) -> cameraPermissionLauncher.launch(Manifest.permission.CAMERA))
                    .setNegativeButton(R.string.action_not_now, null)
                    .show();
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA);
        }
    }

    private void launchCamera() {
        try {
            pendingPhotoUri = ImageStorage.createCameraPhotoUri(this);
            takePictureLauncher.launch(pendingPhotoUri);
        } catch (IOException e) {
            pendingPhotoUri = null;
            showToast(R.string.scan_error);
        } catch (ActivityNotFoundException e) {
            pendingPhotoUri = null;
            showToast(R.string.msg_no_camera_app);
        }
    }

    private void showPermissionBlockedDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.permission_camera_title)
                .setMessage(R.string.permission_camera_blocked)
                .setPositiveButton(R.string.action_open_settings, (dialog, which) -> {
                    Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", getPackageName(), null));
                    startActivity(intent);
                })
                .setNegativeButton(R.string.action_not_now, null)
                .show();
    }

    private void showPreview(Bitmap bitmap) {
        if (bitmap == null) {
            return;
        }
        // Bỏ kiểu icon giữ chỗ → hiện trọn ảnh
        binding.imagePhoto.setImageTintList(null);
        binding.imagePhoto.setScaleType(ImageView.ScaleType.FIT_CENTER);
        binding.imagePhoto.setImageBitmap(bitmap);
        binding.textPhotoBadge.setVisibility(View.VISIBLE);
    }

    private void showStatus(ScanRecipeViewModel.Status status) {
        boolean reading = status == ScanRecipeViewModel.Status.READING;
        boolean warning = status == ScanRecipeViewModel.Status.NO_TEXT
                || status == ScanRecipeViewModel.Status.ERROR;

        binding.progressReading.setVisibility(reading ? View.VISIBLE : View.GONE);
        binding.imageStatusDone.setVisibility(
                status == ScanRecipeViewModel.Status.DONE ? View.VISIBLE : View.GONE);
        binding.layoutStatus.setBackgroundResource(
                warning ? R.drawable.bg_status_warning : R.drawable.bg_status_success);
        binding.textStatus.setTextColor(ContextCompat.getColor(this,
                warning ? R.color.timer_text : R.color.green_dark));
        binding.textStatus.setText(statusText(status));

        binding.buttonUseResult.setEnabled(!reading);
        boolean hasPhoto = viewModel.hasPhoto();
        binding.buttonRetake.setText(hasPhoto ? R.string.action_retake : R.string.action_take_photo);
        binding.buttonPickOther.setText(hasPhoto ? R.string.action_pick_other_photo : R.string.action_pick_photo);
    }

    private static int statusText(ScanRecipeViewModel.Status status) {
        if (status == ScanRecipeViewModel.Status.READING) {
            return R.string.scan_reading;
        } else if (status == ScanRecipeViewModel.Status.DONE) {
            return R.string.scan_done;
        } else if (status == ScanRecipeViewModel.Status.NO_TEXT) {
            return R.string.scan_no_text;
        } else if (status == ScanRecipeViewModel.Status.ERROR) {
            return R.string.scan_error;
        }
        return R.string.scan_idle;
    }

    private void returnScannedText() {
        String text = binding.editScannedText.getText().toString().trim();
        if (text.isEmpty()) {
            showToast(R.string.msg_scan_empty);
            return;
        }
        Intent data = new Intent();
        data.putExtra(IntentKeys.EXTRA_SCANNED_TEXT, text);
        setResult(Activity.RESULT_OK, data);
        finish();
    }
}
