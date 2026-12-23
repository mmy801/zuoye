package com.shiguang.takeout.controller;

import com.shiguang.takeout.common.BaseContext;
import com.shiguang.takeout.common.Result;
import com.shiguang.takeout.entity.Employee;
import com.shiguang.takeout.service.EmployeeService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理端账号创建接口
 *
 * 这就是管理端的「注册」入口：由已登录的管理员在后台新增一个员工账号。
 * 和用户端的自助注册不同 —— 管理端不允许自己注册自己，
 * 只能由已有管理员开通，这是权限上的基本要求。
 *
 * 这个接口需要令牌（不在 excludePathPatterns 里），
 * 所以它也顺带演示了「带令牌才能调用受保护接口」。
 */
@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
public class EmployeeController {

    private final EmployeeService employeeService;

    /**
     * 新增员工账号
     *
     * 请求体示例：
     * {
     *   "username": "wangwu",
     *   "password": "123456",
     *   "name": "王五",
     *   "phone": "13800000002",
     *   "role": "EMPLOYEE"
     * }
     */
    @PostMapping("/employee")
    public Result<Void> save(@RequestBody Employee employee) {
        employeeService.save(employee);
        return Result.success("账号创建成功", null);
    }

    /**
     * 按姓名 + 状态多条件查询员工（都支持不传）
     *
     * 四种组合：
     *   GET /admin/employees?name=店长          → 只按姓名查
     *   GET /admin/employees?status=0           → 只按状态查
     *   GET /admin/employees?name=店长&status=1  → 两个条件一起查
     *   GET /admin/employees                    → 都不传，查全部
     *
     * required=false 让参数可以不传，不传时 Spring 给 null，
     * 传到 Service 后由 MyBatis 的 <if> 决定要不要拼这个条件。
     */
    @GetMapping("/employees")
    public Result<List<Employee>> queryByNameAndStatus(
            @RequestParam(required = false) String name,
            @RequestParam(required = false) Integer status) {
        return Result.success(employeeService.queryByNameAndStatus(name, status));
    }

    /**
     * 一键封号：把指定员工账号 status 置 0，并递增 token_version。
     *
     * 请求示例：PUT /admin/employee/2/ban
     *   - 2 是目标账号 id（可在 GET /admin/employees 里先查出来）
     *   - 当前操作人 id 从 BaseContext 取，不信任前端传来的「操作人」
     *
     * 为什么不用 @PathVariable 直接改数据库？
     *   封号不只是改一个字段，还要防止封自己、防止封超管、让旧令牌立即失效，
     *   这些业务规则都放在 Service 里。
     */
    @PutMapping("/employee/{id}/ban")
    public Result<Void> ban(@PathVariable Long id) {
        employeeService.ban(BaseContext.getCurrentId(), id);
        return Result.success("封号成功，该账号已禁用且旧令牌立即失效", null);
    }
}
