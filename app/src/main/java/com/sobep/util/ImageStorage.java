package com.sobep.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;
import androidx.exifinterface.media.ExifInterface;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Các việc với file ảnh: ảnh chụp tạm cho Camera, đọc ảnh thu nhỏ, lưu / xoá ảnh món, nén ảnh lên mây. */
public final class ImageStorage {

    // Trùng với <cache-path path="scan/"> trong res/xml/file_paths.xml
    private static final String CAMERA_DIR = "scan";
    private static final String RECIPE_PHOTO_DIR = "recipe_photos";
    private static final int RECIPE_PHOTO_MAX_SIZE = 1280;
    private static final int RECIPE_PHOTO_QUALITY = 85;

    private ImageStorage() {
    }

    /** Phải khớp với <provider> trong AndroidManifest.xml. */
    private static String authority(Context context) {
        return context.getPackageName() + ".fileprovider";
    }

    /** Tạo file rỗng trong cache/scan, trả về content:// Uri (qua FileProvider) cho app Camera ghi vào. */
    @NonNull
    public static Uri createCameraPhotoUri(Context context) throws IOException {
        File dir = new File(context.getCacheDir(), CAMERA_DIR);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Không tạo được thư mục " + dir);
        }
        File file = new File(dir, "camera_" + System.currentTimeMillis() + ".jpg");
        if (!file.exists() && !file.createNewFile()) {
            throw new IOException("Không tạo được file " + file);
        }
        return FileProvider.getUriForFile(context, authority(context), file);
    }

    /** Xoá một ảnh chụp tạm sau khi đã lưu thành ảnh món. Chạy ở luồng nền. */
    public static void deleteCameraPhoto(Context context, Uri uri) {
        try {
            context.getContentResolver().delete(uri, null, null);
        } catch (IllegalArgumentException | SecurityException e) {
            // Uri không thuộc FileProvider của app (vd ảnh từ bộ chọn ảnh) → không xoá
        }
    }

    /** Xoá hết ảnh chụp tạm trong cache/scan. Chạy ở luồng nền. */
    public static void clearCameraPhotos(Context context) {
        File[] files = new File(context.getCacheDir(), CAMERA_DIR).listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    /** Lưu ảnh món thành JPEG trong files/recipe_photos (thu nhỏ, xoay đúng chiều). Lỗi → null. Chạy ở luồng nền. */
    @Nullable
    public static String saveRecipePhoto(Context context, Uri uri) {
        Bitmap bitmap = decodePreview(context, uri, RECIPE_PHOTO_MAX_SIZE);
        if (bitmap == null) {
            return null;
        }
        bitmap = scaleDown(bitmap, RECIPE_PHOTO_MAX_SIZE);

        File file = newRecipePhotoFile(context);
        if (file == null) {
            bitmap.recycle();
            return null;
        }
        try (OutputStream out = new FileOutputStream(file)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, RECIPE_PHOTO_QUALITY, out)) {
                throw new IOException("Không nén được ảnh");
            }
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            return null;
        } finally {
            bitmap.recycle();
        }
        return file.getAbsolutePath();
    }

    /** Nén ảnh món thành byte JPEG nhỏ để gửi lên Firestore; giảm dần chất lượng nếu còn quá maxBytes. Lỗi → null. */
    @Nullable
    public static byte[] compressForUpload(Context context, @Nullable String path, int maxSize,
                                           int startQuality, int maxBytes) {
        if (path == null || path.isEmpty() || !new File(path).exists()) {
            return null;
        }
        Bitmap bitmap = decodePreview(context, Uri.fromFile(new File(path)), maxSize);
        if (bitmap == null) {
            return null;
        }
        bitmap = scaleDown(bitmap, maxSize);
        try {
            for (int quality : CloudPhoto.qualitySteps(startQuality)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                if (bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out) && out.size() <= maxBytes) {
                    return out.toByteArray();
                }
            }
            return null;
        } finally {
            bitmap.recycle();
        }
    }

    /** Ghi ảnh tải từ Cộng đồng thành file ảnh món. Lỗi → null. Chạy ở luồng nền. */
    @Nullable
    public static String saveRecipePhotoBytes(Context context, @Nullable byte[] data) {
        return saveRecipePhotoBytes(context, data, null);
    }

    /** CN14: như trên nhưng lưu đúng tên fileName để hai máy nhận ra cùng một ảnh. */
    @Nullable
    public static String saveRecipePhotoBytes(Context context, @Nullable byte[] data, @Nullable String fileName) {
        if (data == null || data.length == 0) {
            return null;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (options.outWidth <= 0 || options.outHeight <= 0) {
            return null;
        }
        File file = newRecipePhotoFile(context);
        if (file != null && CloudPhoto.isSafePhotoId(fileName)) {
            file = new File(file.getParentFile(), fileName);
        }
        if (file == null) {
            return null;
        }
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(data);
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            return null;
        }
        return file.getAbsolutePath();
    }

    /** Giải mã byte JPEG thành Bitmap, cạnh dài không quá maxSize. Dữ liệu hỏng → null. */
    @Nullable
    public static Bitmap decodeBytes(@Nullable byte[] data, int maxSize) {
        if (data == null || data.length == 0) {
            return null;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (options.outWidth <= 0 || options.outHeight <= 0) {
            return null;
        }
        int sample = 1;
        while (Math.max(options.outWidth, options.outHeight) / (sample * 2) >= maxSize) {
            sample *= 2;
        }
        options.inJustDecodeBounds = false;
        options.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(data, 0, data.length, options);
    }

    private static Bitmap scaleDown(Bitmap bitmap, int maxSize) {
        int[] size = CloudPhoto.fitInside(bitmap.getWidth(), bitmap.getHeight(), maxSize);
        if (size[0] == bitmap.getWidth() && size[1] == bitmap.getHeight()) {
            return bitmap;
        }
        Bitmap scaled = Bitmap.createScaledBitmap(bitmap, size[0], size[1], true);
        if (scaled != bitmap) {
            bitmap.recycle();
        }
        return scaled;
    }

    @Nullable
    private static File newRecipePhotoFile(Context context) {
        File dir = new File(context.getFilesDir(), RECIPE_PHOTO_DIR);
        if (!dir.exists() && !dir.mkdirs()) {
            return null;
        }
        return new File(dir, "recipe_" + System.currentTimeMillis() + ".jpg");
    }

    /** Xoá file ảnh món (chỉ xoá file trong thư mục recipe_photos). Chạy ở luồng nền. */
    public static void deleteRecipePhoto(@Nullable String path) {
        if (path == null || path.isEmpty()) {
            return;
        }
        File file = new File(path);
        File parent = file.getParentFile();
        if (parent != null && RECIPE_PHOTO_DIR.equals(parent.getName())) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    /** Đọc ảnh thu nhỏ (cạnh dài ≤ maxSize), xoay đúng chiều theo EXIF. Lỗi → null. Chạy ở luồng nền. */
    @Nullable
    public static Bitmap decodePreview(Context context, Uri uri, int maxSize) {
        try {
            // Lần 1: chỉ đọc kích thước
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(in, null, options);
            }
            if (options.outWidth <= 0 || options.outHeight <= 0) {
                return null;
            }

            // Lần 2: đọc ảnh đã thu nhỏ
            int sample = 1;
            while (Math.max(options.outWidth, options.outHeight) / (sample * 2) >= maxSize) {
                sample *= 2;
            }
            options.inJustDecodeBounds = false;
            options.inSampleSize = sample;
            Bitmap bitmap;
            try (InputStream in = context.getContentResolver().openInputStream(uri)) {
                bitmap = BitmapFactory.decodeStream(in, null, options);
            }
            if (bitmap == null) {
                return null;
            }
            return rotateByExif(context, uri, bitmap);
        } catch (IOException | SecurityException e) {
            return null;
        }
    }

    private static Bitmap rotateByExif(Context context, Uri uri, Bitmap bitmap) throws IOException {
        int orientation;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) {
                return bitmap;
            }
            orientation = new ExifInterface(in).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        }
        int degrees;
        if (orientation == ExifInterface.ORIENTATION_ROTATE_90) {
            degrees = 90;
        } else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) {
            degrees = 180;
        } else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) {
            degrees = 270;
        } else {
            return bitmap;
        }
        Matrix matrix = new Matrix();
        matrix.postRotate(degrees);
        Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
        if (rotated != bitmap) {
            bitmap.recycle();
        }
        return rotated;
    }
}
