package com.sobep.ui.addedit;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.sobep.data.local.entity.Ingredient;
import com.sobep.databinding.ItemIngredientEditBinding;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Adapter dòng nhập nguyên liệu; chữ gõ ghi thẳng vào danh sách nháp của ViewModel qua TextWatcher. */
public class IngredientEditAdapter extends RecyclerView.Adapter<IngredientEditAdapter.IngredientEditViewHolder> {

    public interface OnDeleteListener {
        void onDelete(int position);
    }

    // Dấu chấm, bỏ số 0 thừa (250.0 → 250)
    private static final DecimalFormat QUANTITY_FORMAT =
            new DecimalFormat("#.##", DecimalFormatSymbols.getInstance(Locale.US));

    private final OnDeleteListener deleteListener;
    private List<Ingredient> items = new ArrayList<>();

    public IngredientEditAdapter(OnDeleteListener deleteListener) {
        this.deleteListener = deleteListener;
    }

    public void setItems(List<Ingredient> newItems) {
        items = newItems != null ? newItems : new ArrayList<>();
        notifyDataSetChanged();
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public IngredientEditViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemIngredientEditBinding binding = ItemIngredientEditBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new IngredientEditViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull IngredientEditViewHolder holder, int position) {
        holder.bind(items.get(position));
    }

    /** "2.5" hoặc "2,5" → 2.5; trống / sai → 0. */
    static double parseQuantity(String text) {
        try {
            return Double.parseDouble(text.trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    class IngredientEditViewHolder extends RecyclerView.ViewHolder {

        final ItemIngredientEditBinding binding;
        // null trong lúc bind để TextWatcher không ghi nhầm
        private Ingredient current;

        IngredientEditViewHolder(ItemIngredientEditBinding binding) {
            super(binding.getRoot());
            this.binding = binding;

            // Gắn TextWatcher MỘT lần khi tạo dòng
            binding.editName.addTextChangedListener(new SimpleWatcher() {
                @Override
                public void afterTextChanged(Editable s) {
                    if (current != null) current.name = s.toString();
                }
            });
            binding.editQuantity.addTextChangedListener(new SimpleWatcher() {
                @Override
                public void afterTextChanged(Editable s) {
                    if (current != null) current.quantity = parseQuantity(s.toString());
                }
            });
            binding.editUnit.addTextChangedListener(new SimpleWatcher() {
                @Override
                public void afterTextChanged(Editable s) {
                    if (current != null) current.unit = s.toString();
                }
            });

            binding.buttonDelete.setOnClickListener(v -> {
                int position = getBindingAdapterPosition();
                if (position != RecyclerView.NO_POSITION) {
                    deleteListener.onDelete(position);
                }
            });
        }

        void bind(Ingredient ingredient) {
            current = null;
            binding.editName.setText(ingredient.name);
            binding.editQuantity.setText(ingredient.quantity > 0 ? QUANTITY_FORMAT.format(ingredient.quantity) : "");
            binding.editUnit.setText(ingredient.unit);
            current = ingredient;
        }
    }

    abstract static class SimpleWatcher implements TextWatcher {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }
    }
}
