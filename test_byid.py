# -*- coding: utf-8 -*-
"""测试「根据 id 查询用户」接口：GET /user/{id}"""
import sys, json, urllib.request, urllib.error

sys.stdout.reconfigure(encoding='utf-8')
BASE = 'http://localhost:8090'


def req(url, body=None, token=None, method='POST'):
    h = {'Content-Type': 'application/json'}
    if token:
        h['token'] = token
    data = json.dumps(body, ensure_ascii=False).encode() if body is not None else b''
    r = urllib.request.Request(BASE + url, data=data, headers=h, method=method)
    try:
        return json.loads(urllib.request.urlopen(r).read().decode('utf-8'))
    except urllib.error.HTTPError as e:
        return json.loads(e.read().decode('utf-8'))


# 1. 发验证码
phone = '13800001111'
req(f'/user/sendCode?phone={phone}')
print('验证码已发送。请按 Alt+4 切到 IDEA 的 Run 控制台，')
print('找到【模拟短信】...验证码为 XXXXXX 那一行。')
code = input('请输入看到的 6 位验证码: ').strip()

# 2. 登录拿 token
login = req('/user/login', {'phone': phone, 'code': code})
print(f'\n登录: code={login["code"]} {login["msg"]}')
if login['code'] != 200:
    print('登录失败，检查验证码是否正确/过期。')
    sys.exit(1)
token = login['data']['token']

# 3. 测各种情况
print('\n=== 根据 id 查询测试（GET /user/{id}）===')
r1 = req('/user/1', None, token, 'GET')
print(f'1. 查存在的用户 GET /user/1     -> code={r1["code"]}  数据={r1.get("data")}')

r2 = req('/user/99999', None, token, 'GET')
print(f'2. 查不存在的用户 GET /user/99999 -> code={r2["code"]} {r2["msg"]}')

r3 = req('/user/1', None, None, 'GET')
print(f'3. 不带令牌 GET /user/1          -> code={r3["code"]} {r3["msg"]}')

print('\n判断标准：第1条 code=200 且返回用户信息、第2条 code=4001、第3条 code=400，即为成功。')
