package com.example.webcast.ui.login;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;

import androidx.appcompat.app.AppCompatActivity;

import com.example.webcast.data.api.ApiCallback;
import com.example.webcast.data.local.TokenStore;
import com.example.webcast.data.model.LoginResp;
import com.example.webcast.data.repo.AuthRepository;
import com.example.webcast.databinding.ActivityLoginBinding;
import com.example.webcast.ui.home.HomeActivity;
import com.example.webcast.util.UiUtil;

/**
 * 用户登录页。
 * 校验账号密码非空 -> 调用后端 POST /api/auth/login -> 保存 token 与用户信息到 TokenStore -> 进入首页。
 * 若本地已有登录 token 则跳过登录页直接进入首页（自动登录）。
 */
public class LoginActivity extends AppCompatActivity {

    private ActivityLoginBinding binding;
    private final AuthRepository authRepository = new AuthRepository();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 本地已有 token 说明之前登录过，直接进首页；若 token 已过期，后续接口返回 401 会再跳回登录页
        if (TokenStore.isLoggedIn()) {
            goHome();
            return;
        }
        binding = ActivityLoginBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        binding.btnLogin.setOnClickListener(v -> doLogin());
        binding.tvGoRegister.setOnClickListener(v -> startActivity(new Intent(this, RegisterActivity.class)));
    }

    private void doLogin() {
        String username = binding.etUsername.getText().toString().trim();
        String password = binding.etPassword.getText().toString();
        if (TextUtils.isEmpty(username) || TextUtils.isEmpty(password)) {
            UiUtil.toast(this, "请输入用户名和密码");
            return;
        }
        // 禁用登录按钮防止用户连点导致重复请求
        binding.btnLogin.setEnabled(false);
        authRepository.login(username, password, new ApiCallback<LoginResp>() {
            @Override
            public void onSuccess(LoginResp data) {
                binding.btnLogin.setEnabled(true);
                // 保存服务端签发的 JWT（内含唯一 userId 和 role）与用户资料，后续接口自动携带
                TokenStore.save(data.token, data.user);
                goHome();
            }

            @Override
            public void onError(int code, String msg) {
                binding.btnLogin.setEnabled(true);
                UiUtil.toast(LoginActivity.this, msg);
            }
        });
    }

    private void goHome() {
        startActivity(new Intent(this, HomeActivity.class));
        finish();
    }
}
