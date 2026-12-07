package com.shiguang.takeout.common;

import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 令牌黑名单（练习 3）
 *
 * JWT 是无状态的：服务端签发后不保存任何东西，令牌在有效期内一直有效。
 * 所以「点了退出，旧令牌立刻失效」这件事，光靠 JWT 本身做不到 ——
 * 必须引入【服务端状态】。这里用最直观的一种：黑名单。
 *
 * 做法：
 *   退出时把令牌（准确说是它的 jti）记进黑名单，并记录它本来的过期时间；
 *   拦截器每次验签后再查一次黑名单，命中就拒绝。
 *   等令牌本来就该过期时，把黑名单条目也清掉，避免无限增长。
 *
 * 教学环境没有 Redis，所以用内存 ConcurrentHashMap 演示原理。
 * 真实项目必须换成 Redis：
 *   1. 应用重启内存就没了，用户会被「意外登录回来」；
 *   2. 多台机器部署时，A 机器拉黑的令牌 B 机器不知道。
 */
@Component
public class TokenBlacklist {

    /** key = 令牌 jti，value = 该令牌的过期时间点（毫秒） */
    private final ConcurrentMap<String, Long> blacklist = new ConcurrentHashMap<>();

    /** 把令牌加入黑名单，expireAt 是令牌自己的过期时间 */
    public void add(String jti, long expireAt) {
        if (jti == null || jti.isBlank()) {
            return;
        }
        blacklist.put(jti, expireAt);
        cleanup();
    }

    /** 判断令牌是否已被拉黑；命中过期的令牌会顺手清掉 */
    public boolean contains(String jti) {
        if (jti == null) {
            return false;
        }
        Long expireAt = blacklist.get(jti);
        if (expireAt == null) {
            return false;
        }
        if (expireAt <= System.currentTimeMillis()) {
            blacklist.remove(jti, expireAt);
            return false;
        }
        return true;
    }

    /** 惰性清理：每次加入时扫一遍，删掉已经过期的条目 */
    private void cleanup() {
        long now = System.currentTimeMillis();
        blacklist.forEach((k, v) -> {
            if (v <= now) {
                blacklist.remove(k, v);
            }
        });
    }

    /** 当前黑名单大小，便于测试观察 */
    public int size() {
        cleanup();
        return blacklist.size();
    }
}
