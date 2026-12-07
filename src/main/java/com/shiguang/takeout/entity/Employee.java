package com.shiguang.takeout.entity;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 管理端员工账号（对应 employee 表）
 *
 * 注意 password 字段：数据库里存的是 BCrypt 哈希，不是明文。
 * 形如 $2a$10$sYWRqiynSNyM.w9EYZMxqO...
 */
@Data
public class Employee implements Serializable {

    private Long id;

    /** 登录账号，数据库上有唯一索引 */
    private String username;

    /** BCrypt 哈希值，长度 60 */
    private String password;

    private String name;

    private String phone;

    /** ADMIN 超级管理员 / EMPLOYEE 普通员工 —— 这是「授权」用的，不是「认证」 */
    private String role;

    /** 1 启用 0 禁用 */
    private Integer status;

    /**
     * 令牌版本（练习 4）
     * 每次改密码 +1，签发令牌时写进 JWT 的 ver 字段。
     * 拦截器比对令牌里的 ver 和数据库里的值，不一致就是改密码前的旧令牌。
     */
    private Integer tokenVersion;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
