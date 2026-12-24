package com.example.webcast.ui.profile;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.webcast.R;
import com.example.webcast.data.api.ApiCallback;
import com.example.webcast.data.local.TokenStore;
import com.example.webcast.data.model.FollowResp;
import com.example.webcast.data.model.FollowUser;
import com.example.webcast.data.model.User;
import com.example.webcast.data.repo.UserRepository;
import com.example.webcast.databinding.DialogEditNameBinding;
import com.example.webcast.databinding.FragmentProfileBinding;
import com.example.webcast.ui.login.LoginActivity;
import com.example.webcast.util.UiUtil;

import java.util.Collections;
import java.util.List;

public class ProfileFragment extends Fragment {

    private FragmentProfileBinding binding;
    private final UserRepository userRepository = new UserRepository();
    private FollowAdapter followAdapter;
    private boolean loading;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentProfileBinding.inflate(inflater, container, false);
        followAdapter = new FollowAdapter(this::unfollow);
        binding.recyclerFollowing.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.recyclerFollowing.setAdapter(followAdapter);
        binding.btnLogout.setOnClickListener(v -> new AlertDialog.Builder(requireContext(), R.style.Theme_Webcast_LightDialog)
                .setTitle(R.string.logout_title)
                .setMessage(R.string.logout_confirm)
                .setPositiveButton(R.string.btn_confirm, (d, w) -> logout())
                .setNegativeButton(R.string.btn_cancel, null)
                .show());
        binding.btnEditName.setOnClickListener(v -> showEditDialog());
        User cached = TokenStore.getUser();
        if (cached != null) {
            bindUser(cached);
        }
        return binding.getRoot();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (binding != null && !isHidden()) {
            refresh();
        }
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hidden && binding != null) {
            refresh();
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }

    public void refresh() {
        if (binding == null || loading) {
            return;
        }
        loading = true;
        userRepository.me(new ApiCallback<User>() {
            @Override
            public void onSuccess(User data) {
                loading = false;
                if (binding == null) {
                    return;
                }
                TokenStore.updateUser(data);
                bindUser(data);
                loadFollowing();
            }

            @Override
            public void onError(int code, String msg) {
                loading = false;
                if (code == 40101) {
                    TokenStore.clear();
                    startActivity(new Intent(requireContext(), LoginActivity.class));
                    requireActivity().finish();
                }
            }
        });
    }

    private void loadFollowing() {
        userRepository.following(new ApiCallback<List<FollowUser>>() {
            @Override
            public void onSuccess(List<FollowUser> data) {
                if (binding == null) {
                    return;
                }
                List<FollowUser> list = data == null ? Collections.emptyList() : data;
                followAdapter.submitList(list);
                binding.tvFollowingEmpty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
            }

            @Override
            public void onError(int code, String msg) {
                // ignore
            }
        });
    }

    private void unfollow(FollowUser user) {
        userRepository.unfollow(user.id, new ApiCallback<FollowResp>() {
            @Override
            public void onSuccess(FollowResp data) {
                refresh();
            }

            @Override
            public void onError(int code, String msg) {
                // ignore
            }
        });
    }

    private void bindUser(User u) {
        if (binding == null) {
            return;
        }
        binding.tvNickname.setText(u.nickname);
        binding.tvUsername.setText("@" + u.username + " · ID " + u.id);
        boolean anchor = u.role == 1;
        binding.tvRoleBadge.setText(anchor ? R.string.role_anchor : R.string.role_viewer);
        binding.tvRoleBadge.setBackgroundResource(anchor ? R.drawable.bg_pill_brand : R.drawable.bg_pill_light);
        binding.tvRoleBadge.setTextColor(requireContext().getColor(
                anchor ? R.color.white : R.color.profile_text_secondary));
        binding.tvInfoUserId.setText(String.valueOf(u.id));
        binding.tvInfoUsername.setText(u.username);
        binding.tvInfoNickname.setText(u.nickname);
        binding.tvInfoRole.setText(anchor ? R.string.role_anchor : R.string.role_viewer);
        binding.tvBalance.setText(u.diamonds + " 钻石");
    }

    private void showEditDialog() {
        if (binding == null) {
            return;
        }
        DialogEditNameBinding db = DialogEditNameBinding.inflate(getLayoutInflater());
        User cached = TokenStore.getUser();
        if (cached != null) {
            db.etEditUsername.setText(cached.username);
            db.etEditNickname.setText(cached.nickname);
        }
        AlertDialog dialog = new AlertDialog.Builder(requireContext(), R.style.Theme_Webcast_LightDialog)
                .setTitle(R.string.edit_name)
                .setView(db.getRoot())
                .setPositiveButton(R.string.btn_save, null)
                .setNegativeButton(R.string.btn_cancel, null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String username = db.etEditUsername.getText().toString().trim();
            String nickname = db.etEditNickname.getText().toString().trim();
            if (username.length() < 3 || username.length() > 32) {
                UiUtil.toast(requireContext(), "用户名需要 3–32 位");
                return;
            }
            if (nickname.isEmpty()) {
                UiUtil.toast(requireContext(), "昵称不能为空");
                return;
            }
            userRepository.updateProfile(username, nickname, new ApiCallback<User>() {
                @Override
                public void onSuccess(User data) {
                    TokenStore.updateUser(data);
                    if (binding != null) {
                        bindUser(data);
                    }
                    dialog.dismiss();
                    UiUtil.toast(requireContext(), getString(R.string.save_success));
                    loadFollowing();
                }

                @Override
                public void onError(int code, String msg) {
                    UiUtil.toast(requireContext(), msg);
                }
            });
        });
    }

    private void logout() {
        TokenStore.clear();
        startActivity(new Intent(requireContext(), LoginActivity.class));
        requireActivity().finish();
    }
}
