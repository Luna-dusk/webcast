package com.example.webcast.ui.home;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.webcast.R;
import com.example.webcast.data.api.ApiCallback;
import com.example.webcast.data.local.TokenStore;
import com.example.webcast.data.model.PageResp;
import com.example.webcast.data.model.RoomItem;
import com.example.webcast.data.model.User;
import com.example.webcast.data.repo.RoomRepository;
import com.example.webcast.databinding.FragmentLiveFeedBinding;
import com.example.webcast.ui.live.GoLiveActivity;
import com.example.webcast.ui.login.LoginActivity;
import com.example.webcast.ui.watch.WatchActivity;

import java.util.Collections;
import java.util.List;

/**
 * 首页「直播 / 关注」列表 Fragment（直播间列表页核心实现）。
 * <p>
 * 使用 RecyclerView 渲染正在直播的房间列表，数据通过 GET /api/rooms 从后端实时拉取；
 * 支持 SwipeRefreshLayout 下拉刷新、关注 Tab 过滤、空列表与网络异常重试提示、401 跳登录；
 * 卡片内嵌静音 ExoPlayer 实时预览，在页面不可见时统一释放播放器防止资源泄漏。
 */
public class LiveFeedFragment extends Fragment {

    private FragmentLiveFeedBinding binding;
    private LiveRoomAdapter adapter;
    private final RoomRepository repository = new RoomRepository();
    private boolean followingOnly;
    private boolean loading;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentLiveFeedBinding.inflate(inflater, container, false);
        adapter = new LiveRoomAdapter(room -> WatchActivity.start(requireContext(), room.id));
        binding.recyclerRooms.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.recyclerRooms.setAdapter(adapter);
        binding.swipeRefresh.setOnRefreshListener(this::refresh);
        binding.btnRetry.setOnClickListener(v -> refresh());
        binding.tvTabLive.setOnClickListener(v -> selectTab(false));
        binding.tvTabFollowing.setOnClickListener(v -> selectTab(true));
        binding.btnGoLive.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), GoLiveActivity.class)));
        updateTabStyle();
        return binding.getRoot();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (binding != null && !isHidden()) {
            if (adapter != null) adapter.restartPreviews();
            updateGoLiveVisibility();
            refresh();
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        // 页面退到后台时立刻释放所有卡片预览播放器，避免后台继续拉流/出声
        if (adapter != null) {
            adapter.releasePlayers();
        }
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        // 切到底部「我的」Tab 时（hide/show 方式切换 Fragment），隐藏即释放播放器，显示时重建预览
        if (adapter != null) {
            if (hidden) {
                adapter.releasePlayers();
            } else if (binding != null) {
                adapter.restartPreviews();
                updateGoLiveVisibility();
                refresh();
            }
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (adapter != null) {
            adapter.releasePlayers();
        }
        binding = null;
    }

    /** 根据当前登录用户角色控制「开播」入口：仅 role=1（主播）可见（后端也会二次校验角色权限）。 */
    private void updateGoLiveVisibility() {
        User user = TokenStore.getUser();
        binding.btnGoLive.setVisibility(user != null && user.role == 1 ? View.VISIBLE : View.GONE);
    }

    private void selectTab(boolean following) {
        if (followingOnly == following) {
            return;
        }
        followingOnly = following;
        updateTabStyle();
        refresh();
    }

    private void updateTabStyle() {
        if (binding == null) {
            return;
        }
        binding.tvTabLive.setTextColor(requireContext().getColor(
                followingOnly ? R.color.text_secondary : R.color.text_primary));
        binding.tvTabFollowing.setTextColor(requireContext().getColor(
                followingOnly ? R.color.text_primary : R.color.text_secondary));
        binding.tvTabLive.setTextSize(followingOnly ? 16 : 20);
        binding.tvTabFollowing.setTextSize(followingOnly ? 20 : 16);
        binding.tvTabLive.setTypeface(null, followingOnly ? Typeface.NORMAL : Typeface.BOLD);
        binding.tvTabFollowing.setTypeface(null, followingOnly ? Typeface.BOLD : Typeface.NORMAL);
    }

    /** 拉取第一页正在直播的房间列表（带 loading 防重入，避免下拉刷新与自动刷新并发重复请求）。 */
    public void refresh() {
        if (binding == null || loading) {
            return;
        }
        loading = true;
        binding.swipeRefresh.setRefreshing(true);
        repository.listLive(followingOnly, 1, 20, new ApiCallback<PageResp<RoomItem>>() {
            @Override
            public void onSuccess(PageResp<RoomItem> data) {
                loading = false;
                if (binding == null) {
                    return;
                }
                binding.swipeRefresh.setRefreshing(false);
                List<RoomItem> list = data == null || data.list == null ? Collections.emptyList() : data.list;
                // ListAdapter 通过 DiffUtil 计算新旧列表差异，只刷新有变化的卡片，不闪屏
                adapter.submitList(list);
                boolean empty = list.isEmpty();
                // 空数据时显示「暂无直播，去开播吧」占位提示；有数据时显示 RecyclerView
                binding.emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
                binding.recyclerRooms.setVisibility(empty ? View.GONE : View.VISIBLE);
                binding.tvEmpty.setText(followingOnly ? R.string.empty_following_rooms : R.string.empty_rooms);
                binding.btnRetry.setVisibility(View.GONE);
            }

            @Override
            public void onError(int code, String msg) {
                loading = false;
                if (binding == null) {
                    return;
                }
                binding.swipeRefresh.setRefreshing(false);
                // 登录态失效（40101）：清除本地过期 token，跳回登录页重新登录
                if (code == 40101) {
                    TokenStore.clear();
                    startActivity(new Intent(requireContext(), LoginActivity.class));
                    requireActivity().finish();
                    return;
                }
                // 普通网络/接口异常：隐藏列表，显示具体错误原因和「重试」按钮，避免页面空白无反馈
                adapter.submitList(Collections.emptyList());
                binding.emptyView.setVisibility(View.VISIBLE);
                binding.recyclerRooms.setVisibility(View.GONE);
                binding.tvEmpty.setText(getString(R.string.error_load_rooms) + "：" + msg);
                binding.btnRetry.setVisibility(View.VISIBLE);
            }
        });
    }
}
