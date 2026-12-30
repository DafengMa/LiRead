# LiRead 交流服务

LiRead v1.5.0 的「交流」板块和「注册 / 登录」依赖这个小服务。它只做三件事：

1. 注册 / 登录（用户名 + 密码）
2. 书友发帖、读帖、删自己的帖子
3. **帖子保留 24 小时**：每分钟扫一次，到点直接从数据里删掉

没有第三方依赖，不需要 `npm install`，一个文件就能跑，数据存在同目录的 `data.json`。

---

## 一、运行

```bash
cd server
node index.js                 # 默认 0.0.0.0:8080
PORT=9000 node index.js       # 换端口
```

要求 **Node.js 18 或更高版本**。启动后浏览器打开 `http://127.0.0.1:8080/api/health`，
返回 `{"ok":true,"posts":0,"ttlHours":24}` 就说明服务正常。

首次启动会自动生成：

| 文件 | 作用 |
| --- | --- |
| `data.json` | 用户（用户名 + 加盐散列）与帖子 |
| `secret.txt` | 令牌签名密钥，**不要泄露、不要删**（删了所有人需要重新登录） |

这两个文件请**不要提交到 Git**，也建议定期备份或把整个目录挂到持久盘上。

---

## 二、让手机连上

- **局域网自测**：手机和电脑连同一个 Wi-Fi，电脑上 `ipconfig` 查内网 IP（如 `192.168.1.10`），
  App 里「设置 → 书友交流与账号 → 交流服务器」填 `http://192.168.1.10:8080`。
  Windows 防火墙可能要放行 8080 端口。
- **公网**：放到有域名的服务器上，用 Nginx 反向代理并上 HTTPS，App 里填 `https://你的域名`。
  App 允许 http 明文（`usesCleartextTraffic`），但公网仍建议 https。

### systemd 常驻

```ini
[Unit]
Description=LiRead community server
After=network.target

[Service]
WorkingDirectory=/opt/liread/server
ExecStart=/usr/bin/node index.js
Environment=PORT=8080
Restart=always

[Install]
WantedBy=multi-user.target
```

保存为 `/etc/systemd/system/liread.service`，然后：

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now liread
```

### Nginx 反代示例

```nginx
server {
    listen 443 ssl;
    server_name liread.example.com;

    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
    }
}
```

---

## 三、接口

| 方法 | 路径 | 鉴权 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/health` | 否 | 健康检查 |
| POST | `/api/register` | 否 | `{username, password}` → `{token, username}` |
| POST | `/api/login` | 否 | 同上 |
| GET | `/api/posts` | 否 | `{posts:[{id,author,content,createdAt,expiresAt}], ttlHours}` |
| POST | `/api/posts` | 需 | `{content}` → `{post:{...}}` |
| DELETE | `/api/posts/:id` | 需 | 只能删自己的，返回 `{ok:true}` |

鉴权用请求头 `Authorization: Bearer <token>`。令牌是 HMAC-SHA256 签名，30 天有效。

### 规则

- 用户名：2–20 字，中英文、数字、下划线、点、短横线；不区分大小写查重。
- 密码：至少 6 位，存储用 `scrypt` 加盐散列，不保存明文。
- 帖子：1–300 字；同一账号 10 秒内只能发一条。
- 过期：`expiresAt = createdAt + 24h`，`GET /api/posts` 每次都会先清理一遍，后台每分钟也扫一次。

---

## 四、隐私

服务只存「用户名 + 帖子内容」。LiRead 客户端不会把书籍文件、阅读进度、划重点和感想上传到服务器，
服务端也没有任何埋点或第三方统计。想彻底清空，停服务后删掉 `data.json` 再启动即可。
