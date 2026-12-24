package com.example.webcast.ui.profile;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.example.webcast.R;
import com.example.webcast.data.model.FollowUser;
import com.example.webcast.databinding.ItemFollowBinding;
import com.example.webcast.ui.watch.WatchActivity;

import java.util.Objects;

public class FollowAdapter extends ListAdapter<FollowUser, FollowAdapter.VH> {

    public interface OnUnfollow {
        void onUnfollow(FollowUser user);
    }

    private static final DiffUtil.ItemCallback<FollowUser> DIFF = new DiffUtil.ItemCallback<FollowUser>() {
        @Override
        public boolean areItemsTheSame(@NonNull FollowUser a, @NonNull FollowUser b) {
            return a.id == b.id;
        }

        @Override
        public boolean areContentsTheSame(@NonNull FollowUser a, @NonNull FollowUser b) {
            return Objects.equals(a.nickname, b.nickname)
                    && Objects.equals(a.avatarUrl, b.avatarUrl)
                    && Objects.equals(a.liveRoomId, b.liveRoomId);
        }
    };

    private final OnUnfollow onUnfollow;

    public FollowAdapter(OnUnfollow onUnfollow) {
        super(DIFF);
        this.onUnfollow = onUnfollow;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemFollowBinding b = ItemFollowBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        return new VH(b);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        FollowUser u = getItem(position);
        holder.b.tvFollowName.setText(u.nickname);
        boolean live = u.liveRoomId != null;
        if (live) {
            holder.b.tvFollowSub.setText(R.string.following_live);
            holder.b.tvFollowSub.setTextColor(holder.b.getRoot().getContext().getColor(R.color.brand));
        } else {
            holder.b.tvFollowSub.setText(u.role == 1 ? R.string.role_anchor : R.string.role_viewer);
            holder.b.tvFollowSub.setTextColor(holder.b.getRoot().getContext().getColor(R.color.profile_text_secondary));
        }
        Glide.with(holder.b.ivFollowAvatar)
                .load(u.avatarUrl)
                .placeholder(R.drawable.ic_avatar_default)
                .error(R.drawable.ic_avatar_default)
                .circleCrop()
                .into(holder.b.ivFollowAvatar);
        holder.b.btnUnfollow.setOnClickListener(v -> onUnfollow.onUnfollow(u));
        holder.itemView.setOnClickListener(v -> {
            if (live) {
                WatchActivity.start(holder.b.getRoot().getContext(), u.liveRoomId);
            }
        });
    }

    static class VH extends RecyclerView.ViewHolder {
        final ItemFollowBinding b;

        VH(ItemFollowBinding b) {
            super(b.getRoot());
            this.b = b;
        }
    }
}
