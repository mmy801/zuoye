package com.shiguang.takeout.service;

import com.shiguang.takeout.common.BusinessException;
import com.shiguang.takeout.common.JwtUtil;
import com.shiguang.takeout.dto.AdminLoginDTO;
import com.shiguang.takeout.dto.PasswordDTO;
import com.shiguang.takeout.entity.Employee;
import com.shiguang.takeout.mapper.EmployeeMapper;
import com.shiguang.takeout.vo.AdminLoginVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 管理端账号业务：登录、新增账号、改密码
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmployeeService {

    /** 新增账号时的默认密码 */
    private static final String DEFAULT_PASSWORD = "123456";

    /** 练习 2：5 分钟内最多失败 5 次 */
    private static final int MAX_FAILURES = 5;
    private static final long LOCK_WINDOW_MS = 5 * 60 * 1000L;

    private final EmployeeMapper employeeMapper;
    private final BCryptPasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    /** key = 登录账号，value = 最近 5 分钟内的失败时间点（毫秒） */
    private final ConcurrentMap<String, Deque<Long>> failures = new ConcurrentHashMap<>();

    /**
     * 登录：四道关卡，缺一不可
     *
     * ① 账号存在吗
     * ② 密码对得上吗
     * ③ 账号被停用了吗
     * ④ 签发令牌
     *
     * 注意 ① 和 ② 的报错文案完全一样 —— 这是刻意的。
     * 如果 ① 提示「账号不存在」、② 提示「密码错误」，攻击者就能靠报错差异
     * 一个个试出哪些账号是真实存在的（这叫「账号枚举」）。
     */
    public AdminLoginVO login(AdminLoginDTO dto) {
        // ⓪ 练习 2：先看这个账号是不是处于锁定期
        String username = dto.getUsername().trim();
        checkLocked(username);

        // ① 查账号。trim() 去掉用户误输入的首尾空格
        Employee employee = employeeMapper.getByUsername(username);
        if (employee == null) {
            recordFailure(username);
            throw new BusinessException("账号或密码错误");
        }

        // ② 校验密码：不是解密比对，而是把明文再算一遍哈希，比较结果
        if (!passwordEncoder.matches(dto.getPassword(), employee.getPassword())) {
            recordFailure(username);
            throw new BusinessException("账号或密码错误");
        }

        // ③ 校验状态：密码对了，但账号可能已被管理员停用
        if (employee.getStatus() != null && employee.getStatus() == 0) {
            throw new BusinessException("该账号已被禁用，请联系管理员");
        }

        // ④ 签发令牌。用管理端密钥签名，用户端接口验不过
        //    练习 4：把当前的令牌版本一起写进载荷，改密码后拦截器就能认出旧令牌
        int version = employee.getTokenVersion() == null ? 0 : employee.getTokenVersion();
        String token = jwtUtil.createAdminToken(employee.getId(), employee.getUsername(), employee.getName(), version);
        // 登录成功：把该账号之前的失败记录清掉
        failures.remove(username);
        return new AdminLoginVO(token, employee.getId(), employee.getUsername(), employee.getName(), employee.getRole());
    }

    /**
     * 练习 2：检查账号是否被锁定。
     *
     * 用「滑窗」而不是简单计数器：只统计最近 5 分钟内的失败次数，
     * 超过 5 分钟的记录会被剔除，所以锁定会自动解除，不需要定时任务。
     * Deque 本身在 synchronized 块里操作，保证并发请求下计数准确。
     */
    private void checkLocked(String username) {
        Deque<Long> times = failures.get(username);
        if (times == null) {
            return;
        }
        synchronized (times) {
            long now = System.currentTimeMillis();
            purgeExpired(times, now);
            if (times.size() >= MAX_FAILURES) {
                long waitSeconds = (times.peekFirst() + LOCK_WINDOW_MS - now) / 1000 + 1;
                throw new BusinessException("登录失败次数过多，账号已锁定，请 " + waitSeconds + " 秒后再试");
            }
        }
    }

    /** 记录一次失败。账号不存在也计数，避免被人用字典批量试探账号。 */
    private void recordFailure(String username) {
        Deque<Long> times = failures.computeIfAbsent(username, k -> new ArrayDeque<>());
        synchronized (times) {
            long now = System.currentTimeMillis();
            purgeExpired(times, now);
            times.addLast(now);
        }
    }

    /** 丢弃窗口之外的旧记录 */
    private void purgeExpired(Deque<Long> times, long now) {
        while (!times.isEmpty() && now - times.peekFirst() >= LOCK_WINDOW_MS) {
            times.pollFirst();
        }
    }

    /** 查当前登录人。返回前把密码哈希抹掉，避免跟着响应泄露出去 */
    public Employee getById(Long id) {
        Employee e = employeeMapper.getById(id);
        if (e != null) {
            e.setPassword(null);
        }
        return e;
    }

    /**
     * 多条件查询员工：姓名（模糊）+ 状态（精确），四种组合都支持。
     * 姓名传空串当没传处理；返回前抹掉 password，防止哈希泄露。
     */
    public List<Employee> queryByNameAndStatus(String name, Integer status) {
        String keyword = StringUtils.hasText(name) ? name.trim() : null;
        List<Employee> list = employeeMapper.queryByNameAndStatus(keyword, status);
        for (Employee e : list) {
            e.setPassword(null);
        }
        return list;
    }

    /**
     * 新增账号（管理端的「注册」）
     *
     * 三个关键动作：
     *   1. 查重 —— 应用层先挡一次
     *   2. encode —— 明文转哈希，绝不明文入库
     *   3. 兜底 —— 数据库唯一索引 uk_employee_username 挡住并发插入
     */
    public void save(Employee employee) {
        if (!StringUtils.hasText(employee.getUsername())) {
            throw new BusinessException("请输入登录账号");
        }
        if (!StringUtils.hasText(employee.getName())) {
            throw new BusinessException("请输入姓名");
        }
        if (employeeMapper.countByUsername(employee.getUsername().trim(), null) > 0) {
            throw new BusinessException("账号已存在，请更换");
        }

        // 没填密码就用默认密码
        String raw = StringUtils.hasText(employee.getPassword()) ? employee.getPassword() : DEFAULT_PASSWORD;

        employee.setUsername(employee.getUsername().trim());
        // ★ 核心：明文 → BCrypt 哈希。同一个密码每次 encode 结果都不同（因为盐随机）
        employee.setPassword(passwordEncoder.encode(raw));
        employee.setRole(StringUtils.hasText(employee.getRole()) ? employee.getRole() : "EMPLOYEE");
        employee.setStatus(employee.getStatus() == null ? 1 : employee.getStatus());

        employeeMapper.insert(employee);
    }

    /**
     * 一键封号
     *
     * 做两件事：
     *   1. status = 0 —— 账号被禁用，之后登录会卡在「该账号已被禁用」这一关
     *   2. token_version + 1 —— 这个账号之前已经签发的 JWT 里的 ver 就对不上了，
     *      AdminTokenInterceptor 下一请求就会返回 400，不用等 7 天自然过期
     *
     * 三道保护，防止把系统锁死：
     *   - 不能封当前登录的自己
     *   - 不能封 ADMIN 超级管理员（否则最后没人能解封）
     *   - 已经封过的账号不重复操作
     *
     * 注意：直接复用 EmployeeMapper.xml 里已有的 <update id="update">，
     * 它支持动态更新 status 和 token_version，不需要新写 SQL。
     *
     * @param operatorId 当前操作人（从 BaseContext 取，不信任前端）
     * @param targetId   要封禁的账号 id
     */
    public void ban(Long operatorId, Long targetId) {
        if (targetId == null || targetId <= 0) {
            throw new BusinessException("账号 id 不正确");
        }
        if (targetId.equals(operatorId)) {
            throw new BusinessException("不能封禁当前登录的账号");
        }

        Employee target = employeeMapper.getById(targetId);
        if (target == null) {
            throw new BusinessException("账号不存在");
        }
        if ("ADMIN".equals(target.getRole())) {
            throw new BusinessException("超级管理员账号不可封禁");
        }
        if (target.getStatus() != null && target.getStatus() == 0) {
            throw new BusinessException("该账号已处于封禁状态");
        }

        int version = target.getTokenVersion() == null ? 0 : target.getTokenVersion();
        Employee update = new Employee();
        update.setId(targetId);
        update.setStatus(0);
        update.setTokenVersion(version + 1);
        employeeMapper.update(update);
        log.info("管理员 {} 封禁了账号 {}（{}）", operatorId, targetId, target.getUsername());
    }

    /**
     * 修改密码
     *
     * 必须先验原密码，否则令牌被盗后攻击者可以直接改密占号。
     */
    public void changePassword(Long id, PasswordDTO dto) {
        Employee employee = employeeMapper.getById(id);
        if (employee == null) {
            throw new BusinessException("账号不存在");
        }
        if (!passwordEncoder.matches(dto.getOldPassword(), employee.getPassword())) {
            throw new BusinessException("原密码不正确");
        }
        if (dto.getNewPassword().length() < 6) {
            throw new BusinessException("新密码至少 6 位");
        }

        // 练习 4：改密码时把令牌版本 +1。
        // 之前签发的令牌里 ver 还是旧值，拦截器一比对就会拒绝，
        // 所以「改完密码，旧令牌立刻失效」不需要等 7 天。
        int version = employee.getTokenVersion() == null ? 0 : employee.getTokenVersion();
        Employee update = new Employee();
        update.setId(id);
        update.setPassword(passwordEncoder.encode(dto.getNewPassword()));
        update.setTokenVersion(version + 1);
        employeeMapper.update(update);
    }
}
