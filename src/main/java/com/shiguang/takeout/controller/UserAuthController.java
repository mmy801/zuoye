package com.shiguang.takeout.controller;

import com.shiguang.takeout.common.BaseContext;
import com.shiguang.takeout.common.JwtUtil;
import com.shiguang.takeout.common.Result;
import com.shiguang.takeout.dto.UserLoginDTO;
import com.shiguang.takeout.entity.User;
import com.shiguang.takeout.service.UserAuthService;
import com.shiguang.takeout.vo.UserLoginVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 用户端认证接口（手机号 + 验证码，首次登录自动注册）
 */
@RestController
@RequestMapping("/user")
@RequiredArgsConstructor
public class UserAuthController {

    private final UserAuthService userAuthService;
    private final JwtUtil jwtUtil;

    /**
     * 发送验证码（练习 1 已完成）
     *
     * 响应里不再带验证码：服务端打印到控制台（模拟短信），
     * 学生看运行日志取码，再调用 /user/login。
     */
    @PostMapping("/sendCode")
    public Result<Void> sendCode(@RequestParam String phone) {
        userAuthService.sendCode(phone);
        return Result.success("验证码已发送，请查看服务端控制台", null);
    }

    /**
     * 登录 / 注册
     *
     * 一个接口两件事：
     *   老用户 → 登录成功
     *   新用户 → 自动注册后登录成功（isNewUser = true）
     */
    @PostMapping("/login")
    public Result<UserLoginVO> login(@RequestBody @Valid UserLoginDTO dto) {
        UserLoginVO vo = userAuthService.login(dto);
        return Result.success(vo.getIsNewUser() ? "欢迎新用户，已自动注册" : "登录成功", vo);
    }

    /**
     * 查当前登录用户
     *
     * 这个接口不在 excludePathPatterns 里，所以必须带令牌才能访问。
     * 它是验证「拦截器 + ThreadLocal」是否生效最简单的方式。
     */
    @GetMapping("/info")
    public Result<User> info() {
        return Result.success(userAuthService.getById(BaseContext.getCurrentId()));
    }

    /**
     * 根据 id 查询用户（REST 风格：路径参数）
     *
     * 请求示例：GET /user/1   →  id = 1
     *
     * 写一个查询接口，标准分层是这样的：
     *   ① Mapper 接口   UserMapper.getById(Long id)        —— 项目里已有
     *   ② SQL 映射      UserMapper.xml 的 <select id="getById">  —— 项目里已有
     *   ③ Service       UserAuthService.getById(Long id)   —— 项目里已有
     *   ④ Controller    ↓ 就是下面这个方法，把上面三步暴露成 HTTP 接口
     *
     * 所以这里只需要加一层 Controller，底层直接复用。
     * 注意：这个接口需要带令牌（不在 excludePathPatterns 里）。
     */
    @GetMapping("/{id}")
    public Result<User> getById(@PathVariable Long id) {
        if (id == null || id <= 0) {
            return Result.error("用户 id 不正确");
        }
        User user = userAuthService.getById(id);
        if (user == null) {
            return Result.error("用户不存在");
        }
        return Result.success(user);
    }

    /**
     * 退出登录（练习 3）
     *
     * 和原来的管理端 /admin/logout 不同：这里不是「什么都不做」，
     * 而是真的把令牌拉进黑名单，旧令牌立刻失效。
     *
     * 令牌从请求头取（token 或 Authorization: Bearer xxx），
     * 既然能走到 Controller，说明已经过拦截器验签，令牌一定是有效的。
     */
    @PostMapping("/logout")
    public Result<Void> logout(HttpServletRequest request) {
        String token = request.getHeader("token");
        if (token == null) {
            token = request.getHeader("Authorization");
            if (token != null && token.startsWith("Bearer ")) {
                token = token.substring(7);
            }
        }
        userAuthService.logout(token);
        return Result.success("已退出登录，该令牌立即失效", null);
    }
}
