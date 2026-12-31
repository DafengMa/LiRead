# LiRead 交流服务（Railway + Cloudflare D1）

服务于 LiRead 的「书友交流」板块。接口与原 `server/index.js` 完全一致，数据存放在 Cloudflare D1，所以实例重启、休眠唤醒都不会丢数据。

**线上地址：https://liread-api-production.up.railway.app**（国内可直连，App 已内置，用户无需填写）

## 文件

| 文件 | 作用 |
| --- | --- |
| `index.js` | 全部服务端逻辑，零依赖，Node 原生 http + fetch |
| `package.json` | 只有一个 `start` 脚本，不需要 `npm install` |
| `render.yaml` | Render 蓝图（当前未使用，留作备用） |
| `.railwayignore` | 上传时排除 `bin/`、`.cf_token.txt` |

## 环境变量（已在 Railway 上配好）

| 变量 | 说明 |
| --- | --- |
| `CF_ACCOUNT_ID` | Cloudflare 账户 ID |
| `CF_D1_ID` | D1 数据库 ID |
| `CF_API_TOKEN` | 具备 **D1 / Edit** 权限的 API Token（面板里名为 `liread-render-d1`，无到期时间） |
| `TOKEN_SECRET` | 令牌签名密钥，随机 64 位 hex |

## 部署 / 更新

Railway CLI 已装在本机 `bin/railway.exe`（从 `api.github.com` 的资源接口下载，绕开被墙的 github.com）：

```powershell
cd liread-render
.\bin\railway.exe up --service liread-api --ci
```

不需要 `railway.json`：Nixpacks 认 `package.json` 的 `start` 脚本，端口取 `PORT` 环境变量。

## 接口

| 方法 | 路径 | 鉴权 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/health` | 否 | 健康检查 |
| POST | `/api/register` | 否 | `{username, password}` → `{token, username}` |
| POST | `/api/login` | 否 | 同上 |
| GET | `/api/posts` | 否 | 最新 100 条 |
| POST | `/api/posts` | 需 | `{content}`，1–300 字，10 秒防刷 |
| DELETE | `/api/posts/:id` | 需 | 只能删自己的 |

鉴权头 `Authorization: Bearer <token>`。用户名 2–20 字、密码 ≥6 位、帖子 24 小时过期。

## 自测

```powershell
python live_test.py    # 对线上地址跑 14 项，全部通过
```

## 已知特性

- 免费实例闲置约 5–10 分钟休眠，下一次请求需要十几秒冷启动，App 首次打开交流区会顿一下。
- Railway 免费计划每月 $5 额度，本项目用量极低，够用。
