package com.sobep.util;

import androidx.annotation.Nullable;

import java.text.Normalizer;

/** Xử lý chữ tiếng Việt: tìm kiếm không dấu, nhận ra tiêu đề khi ML Kit đọc sai dấu. */
public final class VietnameseText {

    private VietnameseText() {
    }

    /** Bỏ dấu + chữ thường + trim: "Trứng gà " → "trung ga". */
    public static String normalize(@Nullable String text) {
        if (text == null) {
            return "";
        }
        return fold(toNfc(text)).trim();
    }

    /** Tìm không phân biệt dấu và hoa/thường; keyword trống → true. */
    public static boolean containsIgnoreAccents(@Nullable String text, @Nullable String keyword) {
        return containsNormalized(text, normalize(keyword));
    }

    /** Như trên nhưng keyword đã normalize sẵn (khi lọc cả danh sách). */
    public static boolean containsNormalized(@Nullable String text, String normalizedKeyword) {
        if (normalizedKeyword.isEmpty()) {
            return true;
        }
        return text != null && normalize(text).contains(normalizedKeyword);
    }

    /** Bỏ dấu + chữ thường, giữ nguyên độ dài chuỗi để tìm trên chuỗi không dấu rồi cắt trên chuỗi gốc. */
    public static String fold(String text) {
        StringBuilder builder = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            builder.append(foldChar(text.charAt(i)));
        }
        return builder.toString();
    }

    public static String toNfc(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFC);
    }

    /** NFD tách "ứ" thành "u" + dấu, giữ lại "u"; riêng "đ" đổi tay. */
    private static char foldChar(char c) {
        if (c == 'đ' || c == 'Đ') {
            return 'd';
        }
        String decomposed = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
        char base = decomposed.isEmpty() ? c : decomposed.charAt(0);
        return Character.toLowerCase(base);
    }
}
