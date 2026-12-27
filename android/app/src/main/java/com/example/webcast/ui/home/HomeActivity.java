package com.example.webcast.ui.home;

import android.content.Intent;
import android.os.Bundle;
import android.view.Window;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.Fragment;

import com.example.webcast.R;
import com.example.webcast.data.local.TokenStore;
import com.example.webcast.databinding.ActivityHomeBinding;
import com.example.webcast.ui.login.LoginActivity;
import com.example.webcast.ui.profile.ProfileFragment;

public class HomeActivity extends AppCompatActivity {

    private ActivityHomeBinding binding;
    private LiveFeedFragment liveFeedFragment;
    private ProfileFragment profileFragment;
    private int currentTab = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!TokenStore.isLoggedIn()) {
            goLogin();
            return;
        }
        binding = ActivityHomeBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        if (savedInstanceState == null) {
            liveFeedFragment = new LiveFeedFragment();
            profileFragment = new ProfileFragment();
            getSupportFragmentManager().beginTransaction()
                    .add(R.id.fragmentContainer, profileFragment, "profile")
                    .add(R.id.fragmentContainer, liveFeedFragment, "home")
                    .hide(profileFragment)
                    .commit();
        } else {


               
            Fragment f1 = getSupportFragmentManager().findFragmentByTag("home");
            Fragment f2 = getSupportFragmentManager().findFragmentByTag("profile");
            if (f1 instanceof LiveFeedFragment) liveFeedFragment = (LiveFeedFragment) f1;
            if (f2 instanceof ProfileFragment) profileFragment = (ProfileFragment) f2;
        }

        binding.tabHome.setOnClickListener(v -> switchTab(0));
        binding.tabProfile.setOnClickListener(v -> switchTab(1));
        switchTab(0);
    }

    private void switchTab(int tab) {
        currentTab = tab;
        boolean homeSelected = tab == 0;
        if (liveFeedFragment != null && profileFragment != null) {
            getSupportFragmentManager().beginTransaction()
                    .show(homeSelected ? liveFeedFragment : profileFragment)
                    .hide(homeSelected ? profileFragment : liveFeedFragment)
                    .commit();
        }
        binding.tabHome.setTextColor(getColor(homeSelected ? R.color.text_primary : R.color.profile_text_secondary));
        binding.tabProfile.setTextColor(getColor(homeSelected ? R.color.text_secondary : R.color.profile_text_primary));
        binding.bottomNav.setBackgroundColor(getColor(homeSelected ? R.color.bg_dark_3 : R.color.profile_bg));
        binding.tabHome.setTypeface(null, homeSelected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        binding.tabProfile.setTypeface(null, homeSelected ? android.graphics.Typeface.NORMAL : android.graphics.Typeface.BOLD);
        applySystemBars(!homeSelected);
        if (!homeSelected && profileFragment != null) {
            profileFragment.refresh();
        }
    }

    /** 「我的」切到白色主题时，把状态栏/导航栏也切成白底深色图标；首页保持暗色。 */
    private void applySystemBars(boolean light) {
        Window window = getWindow();
        int barColor = getColor(light ? R.color.profile_bg : R.color.bar_dark);
        window.setStatusBarColor(barColor);
        window.setNavigationBarColor(barColor);
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(window, window.getDecorView());
        controller.setAppearanceLightStatusBars(light);
        controller.setAppearanceLightNavigationBars(light);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (binding != null && currentTab == 0 && liveFeedFragment != null) {
            liveFeedFragment.refresh();
        }
    }

    private void goLogin() {
        startActivity(new Intent(this, LoginActivity.class));
        finish();
    }
}
