package com.sobep.data.community;

import androidx.annotation.Nullable;

import com.sobep.data.sample.SampleRecipe;

/** CN15: một bài Cộng đồng; kế thừa SampleRecipe để màn Khám phá dùng lại danh sách và nút "Lưu vào sổ". */
public class CommunityRecipe extends SampleRecipe {

    /** Tiền tố phân biệt bài cộng đồng với món mẫu ("m01"). */
    public static final String ID_PREFIX = "c-";

    public String postId = "";      // mã document = "{uid tác giả}_{cloudId của món}"
    public String authorUid = "";
    public String authorName = "";
    public long postedAt;           // thời điểm đăng (mili giây), dùng để xếp bài mới nhất lên đầu
    // Ảnh nhỏ từ field "thumb"; null = không có ảnh. Ảnh lớn tải riêng khi cần
    @Nullable
    public byte[] thumb;

    public boolean isMine(String uid) {
        return uid != null && uid.equals(authorUid);
    }

    public boolean hasPhoto() {
        return thumb != null && thumb.length > 0;
    }

    /** Đăng lại cùng món → postedAt đổi → không dùng nhầm ảnh cũ. */
    public String photoKey() {
        return postId + "@" + postedAt;
    }
}
