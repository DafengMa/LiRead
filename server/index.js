/**
 * LiRead 交流服务（零依赖，只需要 Node.js 18+）
 *
 * 功能：
 *   - 注册 / 登录（用户名 + 密码，scrypt 加盐散列，令牌用 HMAC 签名）
 *   - 书友交流帖子：所有人可读，登录后可发，只能删自己的
 *   - 帖子 24 小时过期：每分钟扫一次，到点直接删除
 *
 * 启动：
 *   node index.js                 # 默认 http://0.0.0.0:8080
 *   PORT=9000 node index.js
 *
 * 数据文件：同目录下的 data.json（首次运行自动创建）
 */
'use strict'

const http = require('node:http')
const fs = require('node:fs')
const path = require('node:path')
const crypto = require('node:crypto')

const PORT = Number(process.env.PORT || 8080)
const TTL_MS = 24 * 60 * 60 * 1000 // 帖子保留 24 小时
const DATA_FILE = path.join(__dirname, 'data.json')
const SECRET_FILE = path.join(__dirname, 'secret.txt')

// ---------- 密钥：首次启动随机生成并保存，重启后令牌依然有效 ----------
function loadSecret() {
  try {
    const text = fs.readFileSync(SECRET_FILE, 'utf8').trim()
    if (text.length >= 32) return text
  } catch (_) {}
  const fresh = crypto.randomBytes(32).toString('hex')
  fs.writeFileSync(SECRET_FILE, fresh, { mode: 0o600 })
  return fresh
}
const SECRET = loadSecret()

// ---------- 数据 ----------
let db = { users: {}, posts: [] }
function loadDb() {
  try {
    db = JSON.parse(fs.readFileSync(DATA_FILE, 'utf8'))
    db.users = db.users || {}
    db.posts = db.posts || []
  } catch (_) {
    db = { users: {}, posts: [] }
  }
}
function saveDb() {
  const tmp = DATA_FILE + '.tmp'
  fs.writeFileSync(tmp, JSON.stringify(db), 'utf8')
  fs.renameSync(tmp, DATA_FILE)
}
loadDb()

// ---------- 密码 ----------
function hashPassword(password, salt) {
  return crypto.scryptSync(password, salt, 32).toString('hex')
}
function createUser(username, password) {
  const salt = crypto.randomBytes(16).toString('hex')
  return { username, salt, hash: hashPassword(password, salt), createdAt: Date.now() }
}
function verifyPassword(user, password) {
  const got = Buffer.from(hashPassword(password, user.salt), 'hex')
  const want = Buffer.from(user.hash, 'hex')
  if (got.length !== want.length) return false
  return crypto.timingSafeEqual(got, want)
}

// ---------- 令牌：payload.signature ----------
function issueToken(username) {
  const payload = Buffer.from(JSON.stringify({ u: username, exp: Date.now() + 30 * TTL_MS })).toString('base64url')
  const sig = crypto.createHmac('sha256', SECRET).update(payload).digest('base64url')
  return payload + '.' + sig
}
function readToken(token) {
  if (!token || !token.includes('.')) return null
  const [payload, sig] = token.split('.')
  const expect = crypto.createHmac('sha256', SECRET).update(payload).digest('base64url')
  if (sig !== expect) return null
  try {
    const data = JSON.parse(Buffer.from(payload, 'base64url').toString('utf8'))
    if (!data.exp || data.exp < Date.now()) return null
    return data.u
  } catch (_) {
    return null
  }
}

// ---------- 过期清理 ----------
function pruneExpired() {
  const now = Date.now()
  const before = db.posts.length
  db.posts = db.posts.filter((p) => p.expiresAt > now)
  if (db.posts.length !== before) saveDb()
  return before - db.posts.length
}
const sweeper = setInterval(pruneExpired, 60 * 1000)
sweeper.unref()

// ---------- HTTP 工具 ----------
function send(res, code, body) {
  const text = JSON.stringify(body)
  res.writeHead(code, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(text),
    'Access-Control-Allow-Origin': '*',
    'Access-Control-Allow-Headers': 'Content-Type, Authorization',
    'Access-Control-Allow-Methods': 'GET, POST, DELETE, OPTIONS'
  })
  res.end(text)
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    let size = 0
    const chunks = []
    req.on('data', (chunk) => {
      size += chunk.length
      if (size > 64 * 1024) {
        reject(new Error('请求体过大'))
        req.destroy()
        return
      }
      chunks.push(chunk)
    })
    req.on('end', () => {
      const text = Buffer.concat(chunks).toString('utf8')
      if (!text) return resolve({})
      try {
        resolve(JSON.parse(text))
      } catch (_) {
        reject(new Error('请求体不是合法 JSON'))
      }
    })
    req.on('error', reject)
  })
}

function bearer(req) {
  const raw = req.headers['authorization'] || ''
  return raw.startsWith('Bearer ') ? raw.slice(7) : ''
}

function publicPost(p) {
  return { id: p.id, author: p.author, content: p.content, createdAt: p.createdAt, expiresAt: p.expiresAt }
}

// ---------- 路由 ----------
const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, 'http://localhost')
  const method = req.method || 'GET'
  const route = url.pathname.replace(/\/+$/, '') || '/'

  if (method === 'OPTIONS') return send(res, 204, {})

  try {
    // 健康检查：部署后用浏览器打开确认服务是否起来
    if (route === '/api/health' && method === 'GET') {
      return send(res, 200, { ok: true, posts: db.posts.length, ttlHours: TTL_MS / 3600000 })
    }

    if (route === '/api/register' && method === 'POST') {
      const { username, password } = await readBody(req)
      const name = String(username || '').trim()
      if (!/^[\w\u4e00-\u9fa5.-]{2,20}$/.test(name)) {
        return send(res, 400, { error: '用户名需 2-20 个字，可用中英文、数字、下划线' })
      }
      if (typeof password !== 'string' || password.length < 6) {
        return send(res, 400, { error: '密码至少 6 位' })
      }
      if (db.users[name.toLowerCase()]) {
        return send(res, 409, { error: '这个用户名已经被注册了，换一个或直接登录' })
      }
      db.users[name.toLowerCase()] = createUser(name, password)
      saveDb()
      return send(res, 200, { token: issueToken(name), username: name })
    }

    if (route === '/api/login' && method === 'POST') {
      const { username, password } = await readBody(req)
      const name = String(username || '').trim()
      const user = db.users[name.toLowerCase()]
      if (!user || !verifyPassword(user, String(password || ''))) {
        return send(res, 401, { error: '用户名或密码不对' })
      }
      return send(res, 200, { token: issueToken(user.username), username: user.username })
    }

    if (route === '/api/posts' && method === 'GET') {
      pruneExpired()
      const posts = db.posts.slice().sort((a, b) => b.createdAt - a.createdAt).slice(0, 100)
      return send(res, 200, { posts: posts.map(publicPost), ttlHours: TTL_MS / 3600000 })
    }

    if (route === '/api/posts' && method === 'POST') {
      const who = readToken(bearer(req))
      if (!who) return send(res, 401, { error: '请先登录' })
      const { content } = await readBody(req)
      const text = String(content || '').trim()
      if (text.length === 0) return send(res, 400, { error: '内容不能为空' })
      if (text.length > 300) return send(res, 400, { error: '一条最多 300 字' })
      const now = Date.now()
      // 简单防刷：同一账号 10 秒内只能发一条
      const recent = db.posts.find((p) => p.author === who && now - p.createdAt < 10 * 1000)
      if (recent) return send(res, 429, { error: '发得有点快，歇 10 秒再发' })
      const post = {
        id: crypto.randomUUID(),
        author: who,
        content: text,
        createdAt: now,
        expiresAt: now + TTL_MS
      }
      db.posts.push(post)
      saveDb()
      return send(res, 200, { post: publicPost(post) })
    }

    const del = route.match(/^\/api\/posts\/([^/]+)$/)
    if (del && method === 'DELETE') {
      const who = readToken(bearer(req))
      if (!who) return send(res, 401, { error: '请先登录' })
      const id = del[1]
      const target = db.posts.find((p) => p.id === id)
      if (!target) return send(res, 404, { error: '帖子已经不在了' })
      if (target.author !== who) return send(res, 403, { error: '只能删自己的帖子' })
      db.posts = db.posts.filter((p) => p.id !== id)
      saveDb()
      return send(res, 200, { ok: true })
    }

    return send(res, 404, { error: '没有这个接口' })
  } catch (err) {
    return send(res, 400, { error: err.message || '请求处理失败' })
  }
})

server.listen(PORT, () => {
  console.log(`LiRead 交流服务已启动：http://0.0.0.0:${PORT}`)
  console.log(`数据文件：${DATA_FILE}`)
  console.log(`帖子有效期：24 小时（每分钟清理一次）`)
  pruneExpired()
})
