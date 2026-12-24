package com.example.webcast.ui.login;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;

import androidx.appcompat.app.AppCompatActivity;

import com.example.webcast.data.api.ApiCallback;
import com.example.webcast.data.local.TokenStore;
import com.example.webcast.data.model.LoginResp;
import com.example.webcast.data.repo.AuthRepository;
import com.example.webcast.databinding.ActivityRegisterBinding;
import com.example.webcast.ui.home.HomeActivity;
import com.example.webcast.util.UiUtil;

/**
 * 用户注册页。
 * 支持勾选「我是主播（可开播）」复选框选择角色：勾选提交 role=1，否则 role=0（默认观众）。
 * 注册成功后端直接返回 JWT 完成自动登录。
 */
public class RegisterActivity extends AppCompatActivity {

    private ActivityRegisterBinding binding;
    private final AuthRepository authRepository = new AuthRepository();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityRegisterBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        binding.btnRegister.setOnClickListener(v -> doRegister());
        binding.tvGoLogin.setOnClickListener(v -> finish());
    }

    private void doRegister() {
        String username = binding.etUsername.getText().toString().trim();
        String password = binding.etPassword.getText().toString();
        String nickname = binding.etNickname.getText().toString().trim();
        if (username.length() < 3 || username.length() > 32) {
            UiUtil.toast(this, "用户名需要 3–32 位");
            return;
        }
        if (password.length() < 6 || password.length() > 32) {
            UiUtil.toast(this, "密码需要 6–32 位");
            return;
        }
        if (TextUtils.isEmpty(nickname)) {
            UiUtil.toast(this, "请输入昵称");
            return;
        }
        // 角色选择：勾选「我是主播」-> role=1，否则 -> role=0（观众）
        int role = binding.cbAnchor.isChecked() ? 1 : 0;
        binding.btnRegister.setEnabled(false);
        authRepository.register(username, password, nickname, role, new ApiCallback<LoginResp>() {
            @Override
            public void onSuccess(LoginResp data) {
                binding.btnRegister.setEnabled(true);
                // 注册即登录：保存 JWT 后直接跳转首页
                TokenStore.save(data.token, data.user);
                startActivity(new Intent(RegisterActivity.this, HomeActivity.class));
                finish();
            }

            @Override
            public void onError(int code, String msg) {
                binding.btnRegister.setEnabled(true);
                UiUtil.toast(RegisterActivity.this, msg);
            }
        });
    }
}
