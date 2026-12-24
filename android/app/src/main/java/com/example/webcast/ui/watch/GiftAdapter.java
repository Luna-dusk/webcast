package com.example.webcast.ui.watch;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.webcast.R;
import com.example.webcast.data.model.GiftVo;
import com.example.webcast.databinding.ItemGiftBinding;

import java.util.ArrayList;
import java.util.List;

public class GiftAdapter extends RecyclerView.Adapter<GiftAdapter.VH> {

    public interface OnSelect {
        void onSelect(int position, GiftVo gift);
    }

    private final List<GiftVo> items = new ArrayList<>();
    private final OnSelect onSelect;
    private int selected = 0;

    public GiftAdapter(OnSelect onSelect) {
        this.onSelect = onSelect;
    }

    public void setGifts(List<GiftVo> gifts) {
        items.clear();
        if (gifts != null) {
            items.addAll(gifts);
        }
        if (selected >= items.size()) {
            selected = 0;
        }
        notifyDataSetChanged();
    }

    public GiftVo getSelectedGift() {
        if (items.isEmpty() || selected < 0 || selected >= items.size()) {
            return null;
        }
        return items.get(selected);
    }

    public void select(int position) {
        if (position < 0 || position >= items.size()) {
            return;
        }
        int old = selected;
        selected = position;
        notifyItemChanged(old);
        notifyItemChanged(selected);
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemGiftBinding b = ItemGiftBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        return new VH(b);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        GiftVo g = items.get(position);
        holder.b.tvGiftIcon.setText(g.icon);
        holder.b.tvGiftName.setText(g.name);
        holder.b.tvGiftPrice.setText(holder.b.getRoot().getContext()
                .getString(R.string.gift_price_fmt, g.price));
        holder.itemView.setSelected(position == selected);
        holder.itemView.setOnClickListener(v -> {
            select(position);
            onSelect.onSelect(position, g);
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final ItemGiftBinding b;

        VH(ItemGiftBinding b) {
            super(b.getRoot());
            this.b = b;
        }
    }
}
