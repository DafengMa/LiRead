# LiRead 交流服务 · Render 部署

服务于 LiRead v1.5.0 的「书友交流」板块。接口与原 `server/index.js` 完全一致，只是数据存放在 Cloudflare D1，所以 Render 免费实例休眠重启也不会丢数据。

## 文件

| 文件 | 作用 |
| --- | --- |
| `index.js` | 全部服务端逻辑，零依赖，直接用 Node 原生 http |
| `package.json` | 只有一个 `start` 脚本，不需要 `npm install` |

## 环境变量

| 变量 | 说明 |
| --- | --- |
| `CF_ACCOUNT_ID` | Cloudflare 账户 ID |
| `CF_D1_ID` | D1 数据库 ID |
| `CF_API_TOKEN` | 具备 **D1 / Edit** 权限的 API Token |
| `TOKEN_SECRET` | 令牌签名密钥，32 位以上随机串，设一次不要改 |

## Render 上的配置

- 类型：Web Service，环境 Node
- Build Command：留空（没有依赖）
- Start Command：`node index.js`
- 计划：Free
- 健康检查路径：`/api/health`

免费实例闲置 15 分钟会休眠，下次请求需要约 30 秒冷启动，App 端首次打开交流区会慢一点，属正常。

## 本地自测

```powershell
$env:CF_ACCOUNT_ID="..."; $env:CF_D1_ID="..."; $env:CF_API_TOKEN="..."; $env:TOKEN_SECRET="..."
node index.js
# 另开一个终端
curl http://127.0.0.1:8080/api/health
```

## 接口

| 方法 | 路径 | 鉴权 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/health` | 否 | 健康检查 |
| POST | `/api/register` | 否 | `{username, password}` → `{token, username}` |
| POST | `/api/login` | 否 | 同上 |
| GET | `/api/posts` | 否 | 最新 100 条 |
| POST | `/api/posts` | 需 | `{content}`，1–300 字，10 秒防刷 |
| DELETE | `/api/posts/:id` | 需 | 只能删自己的 |

鉴权头：`Authorization: Bearer <token>`。用户名 2–20 字、密码 ≥6 位、帖子 24 小时过期，规则与原版一致。
