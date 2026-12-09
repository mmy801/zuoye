# -*- coding: utf-8 -*-
"""
练习 3 / 4 一键验证脚本
用法：在 PowerShell 里执行  python test34.py
前提：IDEA 里的 AuthApplication 已用最新代码重新启动（端口 8090）
"""
import json
import sys
import urllib.request
import urllib.error

# 让中文输出在 PowerShell 里正常显示（兼容不同 Python 版本）
try:
    sys.stdout.reconfigure(encoding='utf-8')
except AttributeError:
    pass

BASE = 'http://localhost:8090'


def call(method, path, body=None, token=None):
    headers = {'Content-Type': 'application/json'}
    if token:
        headers['token'] = token
    data = json.dumps(body, ensure_ascii=False).encode('utf-8') if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=10) as resp:
            return json.loads(resp.read().decode('utf-8'))
    except urllib.error.HTTPError as e:
        return json.loads(e.read().decode('utf-8'))


def show(label, res):
    code = res.get('code')
    msg = res.get('msg')
    print('%-42s code=%-4s msg=%s' % (label, code, msg))
    return code


print('=' * 60)
print('练习 3：用户端退出登录，旧令牌立即失效')
print('=' * 60)

phone = '13800009999'
call('POST', '/user/sendCode?phone=' + phone)
print('验证码已发送。请按 Alt+4 切到 IDEA 的 Run 控制台，')
print('找到【模拟短信】...验证码为 XXXXXX 那一行。')
code = input('请输入看到的 6 位验证码: ').strip()

login = call('POST', '/user/login', {'phone': phone, 'code': code})
if show('1. 用户登录', login) != 200:
    print('登录失败，请检查验证码。')
    sys.exit(1)
utoken = login['data']['token']

show('2. 退出前访问 /user/info', call('GET', '/user/info', token=utoken))
show('3. 调用 /user/logout', call('POST', '/user/logout', token=utoken))
r = call('GET', '/user/info', token=utoken)
show('4. 退出后用旧令牌访问 /user/info (期望400)', r)
print('   >>> 练习3 %s' % ('验证通过！' if r.get('code') == 400 else '验证失败'))

print()
print('=' * 60)
print('练习 4：改密码后旧令牌失效（用 manager 账号，不动 admin）')
print('=' * 60)

login = call('POST', '/admin/login', {'username': 'manager', 'password': '123456'})
if show('1. manager 登录', login) != 200:
    print('manager 登录失败，退出。')
    sys.exit(1)
atoken = login['data']['token']

show('2. 改密前访问 /admin/info', call('GET', '/admin/info', token=atoken))
show('3. 修改密码 123456 -> 654321',
     call('PUT', '/admin/password', {'oldPassword': '123456', 'newPassword': '654321'}, token=atoken))
r = call('GET', '/admin/info', token=atoken)
show('4. 改密后用旧令牌访问 /admin/info (期望400)', r)
print('   >>> 练习4 旧令牌失效 %s' % ('验证通过！' if r.get('code') == 400 else '验证失败'))

newlogin = call('POST', '/admin/login', {'username': 'manager', 'password': '654321'})
show('5. 用新密码 654321 登录', newlogin)
if newlogin.get('code') == 200:
    show('6. 用新令牌访问 /admin/info',
         call('GET', '/admin/info', token=newlogin['data']['token']))
    show('7. 还原 manager 密码为 123456',
         call('PUT', '/admin/password', {'oldPassword': '654321', 'newPassword': '123456'},
              token=newlogin['data']['token']))

print()
print('全部完成。manager 密码已还原为 123456，可继续正常使用。')
