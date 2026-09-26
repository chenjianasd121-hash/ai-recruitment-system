package com.example.aimatch.service;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.example.aimatch.common.AppException;
import com.example.aimatch.mapper.UserMapper;
import com.example.aimatch.pojo.entity.User;
import com.example.aimatch.security.AuthSupport;
import java.io.IOException;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class UserService {
    private static final long MAX_AVATAR_SIZE = 2 * 1024 * 1024;
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^1[3-9]\\d{9}$");
    private static final Pattern DISPLAY_NAME_PATTERN = Pattern.compile("^[\\u4e00-\\u9fa5A-Za-z0-9·\\-\\s]+$");

    private final UserMapper users;
    private final AuthService authService;
    private final PasswordEncoder passwordEncoder;
    private final AliyunOssOperator aliyunOssOperator;
    private final UserLifecycleService userLifecycle;

    public UserService(UserMapper users, AuthService authService, PasswordEncoder passwordEncoder,
                       AliyunOssOperator aliyunOssOperator, UserLifecycleService userLifecycle) {
        this.users = users;
        this.authService = authService;
        this.passwordEncoder = passwordEncoder;
        this.aliyunOssOperator = aliyunOssOperator;
        this.userLifecycle = userLifecycle;
    }

    public Map<String, Object> currentUser(String auth) {
        return authService.userMap(AuthSupport.requireUser(auth, users));
    }

    @Transactional
    public boolean updateCurrentUser(String auth, Map<String, Object> body) {
        User u = AuthSupport.requireUser(auth, users);
        if (body.containsKey("username")) {
            String username = clean(AuthService.str(body, "username"));
            if (username == null) throw new AppException(400, "用户名不能为空");
            userLifecycle.ensureUsernameAvailable(username, u.id);
            u.username = username;
        }
        if (body.containsKey("displayName")) u.displayName = validateDisplayName(clean(AuthService.str(body, "displayName")));
        if (body.containsKey("phone")) u.phone = validatePhone(clean(AuthService.str(body, "phone")));
        if (body.containsKey("email")) u.email = validateEmail(clean(AuthService.str(body, "email")));
        if (body.containsKey("avatarUrl")) u.avatarUrl = clean(AuthService.str(body, "avatarUrl"));
        users.save(u);
        return true;
    }

    public Map<String, Object> uploadAvatar(String auth, MultipartFile file) throws Exception {
        User u = AuthSupport.requireUser(auth, users);
        validateAvatar(file);
        String originalFilename = Paths.get(file.getOriginalFilename() == null ? "avatar" : file.getOriginalFilename())
                .getFileName()
                .toString();
        String avatarUrl = aliyunOssOperator.upload(file.getBytes(), originalFilename);
        u.avatarUrl = avatarUrl;
        users.save(u);
        return authService.userMap(u);
    }

    public Map<String, Object> removeAvatar(String auth) {
        User u = AuthSupport.requireUser(auth, users);
        users.update(null, new UpdateWrapper<User>().eq("id", u.id).set("avatar_url", ""));
        u.avatarUrl = "";
        return authService.userMap(u);
    }

    public boolean updatePassword(String auth, Map<String, Object> body) {
        User u = AuthSupport.requireUser(auth, users);
        if (!passwordEncoder.matches(AuthService.str(body, "oldPassword"), u.password)) {
            throw new AppException(400, "旧密码不正确");
        }
        u.password = passwordEncoder.encode(AuthService.str(body, "newPassword"));
        users.save(u);
        return true;
    }

    private static void validateAvatar(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new AppException(400, "头像文件不能为空");
        }
        if (file.getSize() > MAX_AVATAR_SIZE) {
            throw new AppException(400, "头像不能超过 2MB");
        }
        String filename = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        boolean imageType = contentType.startsWith("image/");
        boolean allowedExtension = filename.endsWith(".jpg") || filename.endsWith(".jpeg")
                || filename.endsWith(".png") || filename.endsWith(".webp");
        if (!imageType || !allowedExtension) {
            throw new AppException(400, "仅支持 JPG、PNG、WEBP 头像");
        }
    }

    private static String clean(String value) {
        String text = value == null ? "" : value.trim();
        return text.isEmpty() ? null : text;
    }

    private static String validatePhone(String phone) {
        if (phone != null && !PHONE_PATTERN.matcher(phone).matches()) {
            throw new AppException(400, "手机号格式不正确");
        }
        return phone;
    }

    private static String validateEmail(String email) {
        if (email != null && !EMAIL_PATTERN.matcher(email).matches()) {
            throw new AppException(400, "邮箱格式不正确");
        }
        return email;
    }

    private static String validateDisplayName(String displayName) {
        if (displayName != null
                && (displayName.length() < 2 || displayName.length() > 30 || !DISPLAY_NAME_PATTERN.matcher(displayName).matches())) {
            throw new AppException(400, "姓名格式不正确");
        }
        return displayName;
    }
}
