package com.example.webcast.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.webcast.common.BizException;
import com.example.webcast.common.ErrorCodes;
import com.example.webcast.dto.LoginReq;
import com.example.webcast.dto.LoginResp;
import com.example.webcast.dto.RegisterReq;
import com.example.webcast.dto.UpdateProfileReq;
import com.example.webcast.dto.UserVo;
import com.example.webcast.entity.User;
import com.example.webcast.mapper.UserMapper;
import com.example.webcast.util.JwtUtil;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * 用户认证业务服务：负责注册、登录、查询/修改个人资料。
 * 密码使用 BCrypt 加盐哈希存储，登录成功后签发 JWT 返回给客户端。
 */
@Service
public class AuthService {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    public AuthService(UserMapper userMapper, PasswordEncoder passwordEncoder, JwtUtil jwtUtil) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
    }

    /**
     * 用户注册：查重 -> BCrypt 加密密码 -> 落库 t_user -> 立即签发 JWT 完成自动登录。
     */
    public LoginResp register(RegisterReq req) {
        String username = req.username().trim();
        // 1. 用户名查重（数据库 t_user.username 上还有唯一索引 uk_username 兜底并发）
        Long count = userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getUsername, username));
        if (count != null && count > 0) {
            throw new BizException(ErrorCodes.BAD_REQUEST, "用户名已存在");
        }
        // 2. 角色归一化：只有明确传 1 才是主播，其余（null 或 0）一律为观众
        int role = (req.role() != null && req.role() == 1) ? 1 : 0;
        User u = new User();
        u.setUsername(username);
        // 3. 密码不存明文！使用 BCryptPasswordEncoder 生成带随机盐的哈希（长度约 60 位）
        u.setPasswordHash(passwordEncoder.encode(req.password()));
        u.setNickname(req.nickname().trim());
        u.setRole(role);
        // avatar_url、diamonds 不在这里赋值，留 null 让数据库用 DEFAULT（如初始钻石数）填充
        // insert 后 MyBatis-Plus 会把数据库自增主键 id 自动回填到 u.id
        userMapper.insert(u);
        // 回查一次拿到数据库填好的默认值（diamonds、avatarUrl 等），避免响应里返回 null
        u = userMapper.selectById(u.getId());
        // 注册成功直接签发 JWT，前端无需再跳登录页
        return new LoginResp(jwtUtil.generate(u.getId(), u.getRole()), UserVo.from(u));
    }

    /**
     * 用户登录：按用户名查出记录，用 BCrypt 比对密码哈希，通过后签发 JWT。
     */
    public LoginResp login(LoginReq req) {
        User u = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, req.username().trim()));
        // passwordEncoder.matches(明文, 哈希)：BCrypt 内部从哈希中取出盐重新计算并常量时间比对
        if (u == null || !passwordEncoder.matches(req.password(), u.getPasswordHash())) {
            // 统一提示「用户名或密码错误」，避免暴露某个用户名是否已经注册（防枚举攻击）
            throw new BizException(ErrorCodes.BAD_REQUEST, "用户名或密码错误");
        }
        return new LoginResp(jwtUtil.generate(u.getId(), u.getRole()), UserVo.from(u));
    }

    public UserVo me(Long userId) {
        User u = userMapper.selectById(userId);
        if (u == null) {
            throw new BizException(ErrorCodes.USER_NOT_FOUND, "用户不存在");
        }
        return UserVo.from(u);
    }

    public UserVo updateProfile(Long userId, UpdateProfileReq req) {
        User u = userMapper.selectById(userId);
        if (u == null) {
            throw new BizException(ErrorCodes.USER_NOT_FOUND, "用户不存在");
        }
        // 「我的」页修改账户名：只校验并更新非空字段；用户名需全局唯一（排除自己）
        String newUsername = req.username() == null ? null : req.username().trim();
        String newNickname = req.nickname() == null ? null : req.nickname().trim();
        if (newUsername != null) {
            if (newUsername.length() < 3 || newUsername.length() > 32) {
                throw new BizException(ErrorCodes.BAD_REQUEST, "用户名需要 3–32 位");
            }
            if (!newUsername.equals(u.getUsername())) {
                Long count = userMapper.selectCount(new LambdaQueryWrapper<User>()
                        .eq(User::getUsername, newUsername)
                        .ne(User::getId, userId));
                if (count != null && count > 0) {
                    throw new BizException(ErrorCodes.BAD_REQUEST, "用户名已存在");
                }
                u.setUsername(newUsername);
            }
        }
        if (newNickname != null) {
            if (newNickname.isEmpty()) {
                throw new BizException(ErrorCodes.BAD_REQUEST, "昵称不能为空");
            }
            u.setNickname(newNickname);
        }
        userMapper.updateById(u);
        return UserVo.from(userMapper.selectById(userId));
    }
}
