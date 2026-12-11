package com.sobep.util;

import android.content.Context;

import com.sobep.R;
import com.sobep.data.local.entity.Recipe;

/** Đổi mã danh mục (vd "soup") thành tên hiển thị (vd "Canh"), theo string-array recipe_categories. */
public final class CategoryNames {

    private CategoryNames() {
    }

    public static String of(Context context, String category) {
        String[] names = context.getResources().getStringArray(R.array.recipe_categories);
        for (int i = 0; i < Recipe.CATEGORIES.length; i++) {
            if (Recipe.CATEGORIES[i].equals(category)) {
                return names[i];
            }
        }
        return names[0];
    }
}
