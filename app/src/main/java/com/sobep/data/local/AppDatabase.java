package com.sobep.data.local;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.sobep.data.local.dao.MealPlanDao;
import com.sobep.data.local.dao.RecipeDao;
import com.sobep.data.local.dao.ShoppingItemDao;
import com.sobep.data.local.entity.Ingredient;
import com.sobep.data.local.entity.MealPlan;
import com.sobep.data.local.entity.Recipe;
import com.sobep.data.local.entity.ShoppingItem;
import com.sobep.data.local.entity.Step;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** CSDL Room (sobep.db), 5 bảng, Singleton. v2: shopping_items thêm date, forRecipes; v3: recipes thêm cloudId. */
@Database(
        entities = {Recipe.class, Ingredient.class, Step.class, MealPlan.class, ShoppingItem.class},
        version = 3,
        exportSchema = false)
public abstract class AppDatabase extends RoomDatabase {

    private static final String DATABASE_NAME = "sobep.db";

    /** v1 → v2: thêm 2 cột (cho phép null), không mất dữ liệu. */
    static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE shopping_items ADD COLUMN date TEXT");
            db.execSQL("ALTER TABLE shopping_items ADD COLUMN forRecipes TEXT");
        }
    };

    /** v2 → v3: thêm cột cloudId và cấp cloudId cho các món đang có. Tên index phải khớp với Room. */
    static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE recipes ADD COLUMN cloudId TEXT");
            db.execSQL("UPDATE recipes SET cloudId = 'sample-' || sourceSampleId WHERE sourceSampleId IS NOT NULL");
            // 2 món tạo sẵn: dùng mã cố định như bản cài mới, tránh trùng khi đồng bộ
            db.execSQL("UPDATE recipes SET cloudId = 'seed-canh-chua' WHERE id = (SELECT MIN(id) FROM recipes"
                    + " WHERE name = 'Canh chua cá lóc' AND sourceSampleId IS NULL)");
            db.execSQL("UPDATE recipes SET cloudId = 'seed-thit-kho' WHERE id = (SELECT MIN(id) FROM recipes"
                    + " WHERE name = 'Thịt kho trứng' AND sourceSampleId IS NULL)");
            // Món tạo sẵn chưa sửa → về thời điểm cũ nhất để bản trên mây luôn thắng
            db.execSQL("UPDATE recipes SET createdAt = 1, updatedAt = 1"
                    + " WHERE cloudId IN ('seed-canh-chua', 'seed-thit-kho') AND updatedAt = createdAt");
            db.execSQL("UPDATE recipes SET cloudId = lower(hex(randomblob(16))) WHERE cloudId IS NULL");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_recipes_cloudId ON recipes (cloudId)");
        }
    };

    public static final ExecutorService databaseWriteExecutor = Executors.newFixedThreadPool(4);

    private static volatile AppDatabase INSTANCE;

    public abstract RecipeDao recipeDao();

    public abstract MealPlanDao mealPlanDao();

    public abstract ShoppingItemDao shoppingItemDao();

    public static AppDatabase getInstance(Context context) {
        if (INSTANCE == null) {
            synchronized (AppDatabase.class) {
                if (INSTANCE == null) {
                    INSTANCE = Room.databaseBuilder(context.getApplicationContext(),
                                    AppDatabase.class, DATABASE_NAME)
                            .addCallback(seedCallback)
                            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                            .fallbackToDestructiveMigration(true)
                            .build();
                }
            }
        }
        return INSTANCE;
    }

    // Chạy một lần khi tạo CSDL: chèn món mẫu để sổ không trống
    private static final RoomDatabase.Callback seedCallback = new RoomDatabase.Callback() {
        @Override
        public void onCreate(@NonNull SupportSQLiteDatabase db) {
            super.onCreate(db);
            databaseWriteExecutor.execute(() -> SampleData.insertInto(INSTANCE.recipeDao()));
        }
    };
}
