/**
 * LiRead 交流服务 · Render 版（Node 18+，零依赖）
 *
 * 与仓库里的 server/index.js 接口完全一致，只把存储从 data.json 换成
 * Cloudflare D1（通过 REST API 读写），这样 Render 的免费实例重启也不会丢数据。
 *
 * 环境变量：
 *   CF_ACCOUNT_ID   Cloudflare 账户 ID
 *   CF_D1_ID        D1 数据库 ID
 *   CF_API_TOKEN    具备 D1 Edit 权限的 API Token
 *   TOKEN_SECRET    令牌签名密钥（32 位以上随机串）
 *   PORT            Render 会自动注入
 */
'use strict'

const http = require('node:http')
const crypto = require('node:crypto')

const PORT = Number(process.env.PORT || 8080)
const TTL_MS = 24 * 60 * 60 * 1000
const TTL_HOURS = 24
const MAX_BODY = 64 * 1024

const CF_ACCOUNT_ID = process.env.CF_ACCOUNT_ID || ''
const CF_D1_ID = process.env.CF_D1_ID || ''
const CF_API_TOKEN = process.env.CF_API_TOKEN || ''
const SECRET = process.env.TOKEN_SECRET || ''

// ---------- D1 访问层 ----------
async function d1(sql, params = []) {
  if (!CF_ACCOUNT_ID || !CF_D1_ID || !CF_API_TOKEN) {
    throw new Error('服务端未配置 D1（CF_ACCOUNT_ID / CF_D1_ID / CF_API_TOKEN）')
  }
  const url = `https://api.cloudflare.com/client/v4/accounts/${CF_ACCOUNT_ID}/d1/database/${CF_D1_ID}/query`
  const res = await fetch(url, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${CF_API_TOKEN}`,
      'Content-Type': 'application/json'
    },
    body: JSON.stringify({ sql, params })
  })
  const data = await res.json()
  if (!data.success) {
    const msg = (data.errors && data.errors[0] && data.errors[0].message) || 'D1 查询失败'
    throw new Error(msg)
  }
  const first = Array.isArray(data.result) ? data.result[0] : data.result
  return {
    rows: (first && first.results) || [],
    meta: (first && first.meta) || {}
  }
}

async function d1One(sql, params) {
  const { rows } = await d1(sql, params)
  return rows[0] || null
}

async function pruneExpired() {
  await d1('DELETE FROM posts WHERE expires_at <= ?', [Date.now()])
}

// ---------- 密码：scrypt 加盐 ----------
function hashPassword(password, salt) {
  return crypto.scryptSync(password, salt, 32).toString('hex')
}

function createUser(username, password) {
  const salt = crypto.randomBytes(16).toString('hex')
  return { username, salt, hash: hashPassword(password, salt) }
}

function verifyPassword(user, password) {
  const got = Buffer.from(hashPassword(password, user.salt), 'hex')
  const want = Buffer.from(user.hash, 'hex')
  if (got.length !== want.length) return false
  return crypto.timingSafeEqual(got, want)
}

// ---------- 令牌 ----------
function issueToken(username) {
  const payload = Buffer.from(JSON.stringify({ u: username, exp: Date.now() + 30 * TTL_MS })).toString('base64url')
  const sig = crypto.createHmac('sha256', SECRET).update(payload).digest('base64url')
  return payload + '.' + sig
}

function readToken(token) {
  if (!token || !token.includes('.') || !SECRET) return null
  const idx = token.lastIndexOf('.')
  const payload = token.slice(0, idx)
  const sig = token.slice(idx + 1)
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
      if (size > MAX_BODY) {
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
  return {
    id: p.id,
    author: p.author,
    content: p.content,
    createdAt: Number(p.created_at),
    expiresAt: Number(p.expires_at)
  }
}

// ---------- 路由 ----------
const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, 'http://localhost')
  const method = req.method || 'GET'
  const route = url.pathname.replace(/\/+$/, '') || '/'

  if (method === 'OPTIONS') return send(res, 204, {})

  try {
    if (route === '/' && method === 'GET') {
      return send(res, 200, { service: 'LiRead 交流服务', ok: true, ttlHours: TTL_HOURS })
    }

    if (route === '/api/health' && method === 'GET') {
      const row = await d1One('SELECT COUNT(*) AS n FROM posts WHERE expires_at > ?', [Date.now()])
      return send(res, 200, { ok: true, posts: row ? Number(row.n) : 0, ttlHours: TTL_HOURS })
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
      const key = name.toLowerCase()
      const exists = await d1One('SELECT 1 AS x FROM users WHERE username_key = ?', [key])
      if (exists) return send(res, 409, { error: '这个用户名已经被注册了，换一个或直接登录' })
      const user = createUser(name, password)
      await d1(
        'INSERT INTO users (username_key, username, salt, hash, iterations, created_at) VALUES (?, ?, ?, ?, ?, ?)',
        [key, user.username, user.salt, user.hash, 0, Date.now()]
      )
      return send(res, 200, { token: issueToken(name), username: name })
    }

    if (route === '/api/login' && method === 'POST') {
      const { username, password } = await readBody(req)
      const key = String(username || '').trim().toLowerCase()
      const user = await d1One('SELECT username, salt, hash FROM users WHERE username_key = ?', [key])
      if (!user || !verifyPassword(user, String(password || ''))) {
        return send(res, 401, { error: '用户名或密码不对' })
      }
      return send(res, 200, { token: issueToken(user.username), username: user.username })
    }

    if (route === '/api/posts' && method === 'GET') {
      await pruneExpired()
      const { rows } = await d1(
        'SELECT id, author, content, created_at, expires_at FROM posts ORDER BY created_at DESC LIMIT 100'
      )
      return send(res, 200, { posts: rows.map(publicPost), ttlHours: TTL_HOURS })
    }

    if (route === '/api/posts' && method === 'POST') {
      const who = readToken(bearer(req))
      if (!who) return send(res, 401, { error: '请先登录' })
      const { content } = await readBody(req)
      const text = String(content || '').trim()
      if (text.length === 0) return send(res, 400, { error: '内容不能为空' })
      if (text.length > 300) return send(res, 400, { error: '一条最多 300 字' })

      const now = Date.now()
      const recent = await d1One(
        'SELECT created_at FROM posts WHERE author = ? ORDER BY created_at DESC LIMIT 1',
        [who]
      )
      if (recent && now - Number(recent.created_at) < 10 * 1000) {
        return send(res, 429, { error: '发得有点快，歇 10 秒再发' })
      }

      await pruneExpired()
      const post = { id: crypto.randomUUID(), author: who, content: text, createdAt: now, expiresAt: now + TTL_MS }
      await d1('INSERT INTO posts (id, author, content, created_at, expires_at) VALUES (?, ?, ?, ?, ?)', [
        post.id,
        post.author,
        post.content,
        post.createdAt,
        post.expiresAt
      ])
      return send(res, 200, { post })
    }

    const del = route.match(/^\/api\/posts\/([^/]+)$/)
    if (del && method === 'DELETE') {
      const who = readToken(bearer(req))
      if (!who) return send(res, 401, { error: '请先登录' })
      const id = decodeURIComponent(del[1])
      const target = await d1One('SELECT author FROM posts WHERE id = ?', [id])
      if (!target) return send(res, 404, { error: '帖子已经不在了' })
      if (target.author !== who) return send(res, 403, { error: '只能删自己的帖子' })
      await d1('DELETE FROM posts WHERE id = ?', [id])
      return send(res, 200, { ok: true })
    }

    return send(res, 404, { error: '没有这个接口' })
  } catch (err) {
    return send(res, 400, { error: err.message || '请求处理失败' })
  }
})

server.listen(PORT, () => {
  console.log(`LiRead 交流服务（D1 存储）已启动：http://0.0.0.0:${PORT}`)
  console.log(`D1: account=${CF_ACCOUNT_ID || '(未配置)'} db=${CF_D1_ID || '(未配置)'}`)
})
