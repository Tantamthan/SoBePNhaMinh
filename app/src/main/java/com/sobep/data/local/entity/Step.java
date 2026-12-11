package com.sobep.data.local.entity;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Bảng steps; xoá món thì các bước tự xoá theo (CASCADE). */
@Entity(tableName = "steps",
        foreignKeys = @ForeignKey(
                entity = Recipe.class,
                parentColumns = "id",
                childColumns = "recipeId",
                onDelete = ForeignKey.CASCADE),
        indices = @Index("recipeId"))
public class Step {

    @PrimaryKey(autoGenerate = true)
    public long id;

    public long recipeId;

    public int position;

    @NonNull
    public String content = "";

    // 0 = không hẹn giờ
    public int timerMinutes;
}
