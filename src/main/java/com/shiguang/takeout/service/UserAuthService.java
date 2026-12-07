package com.shiguang.takeout.service;

import com.shiguang.takeout.common.BusinessException;
import com.shiguang.takeout.common.JwtUtil;
import com.shiguang.takeout.common.TokenBlacklist;
import com.shiguang.takeout.dto.UserLoginDTO;
import com.shiguang.takeout.entity.User;
import com.shiguang.takeout.mapper.UserMapper;
import com.shiguang.takeout.vo.UserLoginVO;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 用户端登录：手机号 + 短信验证码
 *
 * 这个类是全篇最值得看的一段代码：注册和登录被合并成了同一个方法。
 *
 * 为什么可以合并？
 *   手机号 + 验证码的方式里，「能不能证明这个手机号是你的」这一步，
 *   登录和注册是完全一样的。既然已经验证过了，就没必要再让用户填一次表单。
 *
 * 流程：
 *   验证码对不对 → 按手机号查人 → 查不到就插入 → 签发令牌
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserAuthService {

    /** 验证码有效期：5 分钟 */
    private static final long CODE_TTL_MS = 5 * 60 * 1000L;

    private final UserMapper userMapper;
    private final JwtUtil jwtUtil;
    private final TokenBlacklist tokenBlacklist;

    /**
     * 练习 1：验证码不再写死、也不返回给前端，而是暂存在服务端。
     * 真实项目这里应该用 Redis（天然支持过期和分布式），教学示例用
     * ConcurrentHashMap 就能把「验证码留在服务端」这件事讲清楚。
     */
    private final ConcurrentMap<String, SmsCode> smsCodes = new ConcurrentHashMap<>();

    /** 一条验证码记录：值 + 过期时间点 */
    private static class SmsCode {
        final String code;
        final long expireAt;

        SmsCode(String code, long expireAt) {
            this.code = code;
            this.expireAt = expireAt;
        }

        boolean expired(long now) {
            return now >= expireAt;
        }
    }

    /**
     * 发送验证码（练习 1 已完成）
     *
     * 真实项目这里应该：
     *   1. 生成 6 位随机数
     *   2. 调用短信服务商接口发出去
     *   3. 存进 Redis，设 5 分钟过期
     *   4. 做频率限制（同一手机号 60 秒一次、一天 10 次）
     *
     * 本示例把第 2 步换成「打印到控制台」：验证码只留在服务端，
     * 响应里不再返回，学生从运行日志里读取即可继续登录流程。
     */
    public void sendCode(String phone) {
        if (phone == null || !phone.matches("^1[3-9]\\d{9}$")) {
            throw new BusinessException("手机号格式不正确");
        }

        // 6 位随机数，补零到 6 位（例如 000037）
        String code = String.format("%06d", new Random().nextInt(1_000_000));
        smsCodes.put(phone, new SmsCode(code, System.currentTimeMillis() + CODE_TTL_MS));

        // 模拟短信网关：真实项目这里调用短信服务商，绝不打印到日志
        log.info("【模拟短信】手机号 {} 的验证码为 {}，5 分钟内有效", phone, code);
    }

    /**
     * 登录 / 注册
     */
    public UserLoginVO login(UserLoginDTO dto) {
        // ① 校验验证码：从服务端取，不再相信前端传来的固定值
        SmsCode smsCode = smsCodes.get(dto.getPhone());
        long now = System.currentTimeMillis();
        if (smsCode == null || smsCode.expired(now)) {
            smsCodes.remove(dto.getPhone());
            throw new BusinessException("验证码不正确或已过期，请重新发送");
        }
        if (!smsCode.code.equals(dto.getCode())) {
            throw new BusinessException("验证码不正确");
        }
        // 验证码一次性使用：通过校验后立即作废，防止同一个码重复登录
        smsCodes.remove(dto.getPhone());

        // ② 按手机号查人
        User user = userMapper.getByPhone(dto.getPhone());
        boolean isNew = false;

        // ③ 查不到 —— 这就是新用户，就地完成注册
        if (user == null) {
            user = new User();
            user.setPhone(dto.getPhone());
            // 昵称自动生成：食光用户 + 手机后四位，例如「食光用户1111」
            user.setName("食光用户" + dto.getPhone().substring(7));
            userMapper.insert(user);
            isNew = true;
        }

        // ④ 签发用户端令牌（用 user-secret，管理端接口验不过）
        String token = jwtUtil.createUserToken(user.getId());
        return new UserLoginVO(token, user.getId(), user.getPhone(), user.getName(), isNew);
    }

    public User getById(Long id) {
        return userMapper.getById(id);
    }

    /**
     * 退出登录（练习 3）
     *
     * JWT 无状态，服务端默认「记不住」谁退出了。要立刻失效，就得自己存状态：
     *   解析出令牌的 jti → 连它的过期时间一起放进黑名单。
     * 这样即使令牌还没到 7 天，下次请求也会被拦截器拦下。
     *
     * 过期时间必须一起存：等令牌自然过期后，黑名单条目就能清理掉，
     * 否则黑名单会一直膨胀。
     */
    public void logout(String token) {
        Claims claims = jwtUtil.parseUserToken(token);
        if (claims == null) {
            throw new BusinessException("令牌无效");
        }
        String jti = claims.get("jti", String.class);
        long expireAt = claims.getExpiration().getTime();
        tokenBlacklist.add(jti, expireAt);
    }
}
