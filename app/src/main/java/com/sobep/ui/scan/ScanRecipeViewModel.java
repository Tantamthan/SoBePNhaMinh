package com.sobep.ui.scan;

import android.app.Application;
import android.graphics.Bitmap;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import com.sobep.util.ImageStorage;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** ViewModel màn Quét: đọc ảnh và nhận dạng chữ bằng ML Kit (chạy trên máy). */
public class ScanRecipeViewModel extends AndroidViewModel {

    public enum Status {
        IDLE,       // chưa có ảnh
        READING,    // đang đọc chữ
        DONE,       // đọc xong, có chữ
        NO_TEXT,    // đọc xong nhưng ảnh không có chữ
        ERROR       // không mở được ảnh / ML Kit báo lỗi
    }

    private static final int PREVIEW_MAX_SIZE = 1280;

    private final ExecutorService imageExecutor = Executors.newSingleThreadExecutor();
    private final TextRecognizer recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);

    private final MutableLiveData<Status> status = new MutableLiveData<>(Status.IDLE);
    private final MutableLiveData<Bitmap> preview = new MutableLiveData<>();
    private final MutableLiveData<String> recognizedText = new MutableLiveData<>();

    // Kết quả của ảnh cũ về muộn thì bỏ qua
    private volatile int photoVersion;
    // Xoay màn hình thì không điền đè chữ người dùng đã sửa
    private boolean textShown;

    public ScanRecipeViewModel(@NonNull Application application) {
        super(application);
    }

    public LiveData<Status> getStatus() {
        return status;
    }

    public LiveData<Bitmap> getPreview() {
        return preview;
    }

    public LiveData<String> getRecognizedText() {
        return recognizedText;
    }

    public boolean hasPhoto() {
        return photoVersion > 0;
    }

    public boolean isTextShown() {
        return textShown;
    }

    public void markTextShown() {
        textShown = true;
    }

    public void setPhoto(Uri uri) {
        final int version = ++photoVersion;
        textShown = false;
        recognizedText.setValue(null);
        status.setValue(Status.READING);

        Application app = getApplication();
        imageExecutor.execute(() -> {
            Bitmap bitmap = ImageStorage.decodePreview(app, uri, PREVIEW_MAX_SIZE);
            if (bitmap == null) {
                postError(version);
                return;
            }
            preview.postValue(bitmap);

            // 2. Ảnh cho ML Kit: đọc từ file gốc cho đủ nét
            InputImage image;
            try {
                image = InputImage.fromFilePath(app, uri);
            } catch (IOException | SecurityException e) {
                postError(version);
                return;
            }
            recognizer.process(image)
                    .addOnSuccessListener(result -> {
                        if (version != photoVersion) {
                            return;
                        }
                        String text = result.getText().trim();
                        recognizedText.setValue(text);
                        status.setValue(text.isEmpty() ? Status.NO_TEXT : Status.DONE);
                    })
                    .addOnFailureListener(e -> {
                        if (version == photoVersion) {
                            status.setValue(Status.ERROR);
                        }
                    });
        });
    }

    private void postError(int version) {
        if (version == photoVersion) {
            status.postValue(Status.ERROR);
        }
    }

    @Override
    protected void onCleared() {
        recognizer.close();
        // Rời màn Quét: xoá ảnh chụp tạm
        Application app = getApplication();
        imageExecutor.execute(() -> ImageStorage.clearCameraPhotos(app));
        imageExecutor.shutdown();
        super.onCleared();
    }
}
