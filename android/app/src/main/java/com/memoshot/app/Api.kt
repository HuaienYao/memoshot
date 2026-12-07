package com.memoshot.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

// 与 MemoShot 服务器通信的 API 客户端：HttpURLConnection + 会话 Cookie（存 SharedPreferences）
object Api {
    private val executor = Executors.newCachedThreadPool()
    private val imgCache = LruCache<String, Bitmap>(24 * 1024) // ~24MB
    @Volatile var server: String = ""
    @Volatile var cookie: String = ""

    fun init(ctx: Context) {
        val p = ctx.getSharedPreferences("memoshot", Context.MODE_PRIVATE)
        server = p.getString("server_url", "") ?: ""
        cookie = p.getString("session_cookie", "") ?: ""
    }

    fun saveSession(ctx: Context) {
        val p = ctx.getSharedPreferences("memoshot", Context.MODE_PRIVATE)
        p.edit().putString("server_url", server).putString("session_cookie", cookie).apply()
    }

    fun clearSession(ctx: Context) {
        cookie = ""
        ctx.getSharedPreferences("memoshot", Context.MODE_PRIVATE).edit().remove("session_cookie").apply()
    }

    fun <T> io(block: () -> T, done: (T?, Exception?) -> Unit) {
        executor.execute {
            try {
                val r = block()
                android.os.Handler(android.os.Looper.getMainLooper()).post { done(r, null) }
            } catch (e: Exception) {
                android.os.Handler(android.os.Looper.getMainLooper()).post { done(null, e) }
            }
        }
    }

    class SessionExpired : Exception("session expired")
    class HttpError(val code: Int, msg: String) : Exception("HTTP $code $msg")

    private fun open(path: String, method: String): HttpURLConnection {
        val c = URL(server + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15000
        c.readTimeout = 30000
        c.instanceFollowRedirects = false
        if (cookie.isNotEmpty()) c.setRequestProperty("Cookie", cookie)
        c.setRequestProperty("User-Agent", "MemoShotApp/2.0 Android")
        return c
    }

    private fun readBody(c: HttpURLConnection): String {
        val stream = try { c.inputStream } catch (e: Exception) { c.errorStream }
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }

    private fun handle(c: HttpURLConnection): String {
        val code = c.responseCode
        if (code == 302 || code == 301) {
            val loc = c.getHeaderField("Location") ?: ""
            if (loc.contains("/login")) throw SessionExpired()
            throw HttpError(code, "redirect $loc")
        }
        val body = readBody(c)
        if (code == 401) throw SessionExpired()
        if (code !in 200..299) throw HttpError(code, body.take(200))
        return body
    }

    /** 登录：POST /login 表单，成功后保存 session cookie。返回 /api/me 的用户信息。 */
    fun login(serverUrl: String, username: String, password: String): JSONObject {
        server = serverUrl
        cookie = ""
        val c = open("/login", "POST")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        val form = "username=${URLEncoder.encode(username, "UTF-8")}&password=${URLEncoder.encode(password, "UTF-8")}"
        c.outputStream.use { it.write(form.toByteArray(Charsets.UTF_8)) }
        val code = c.responseCode
        if (code == 401) throw HttpError(401, "用户名或密码错误")
        if (code != 302 && code !in 200..299) throw HttpError(code, "")
        // 收集 Set-Cookie（可能有多个头）
        var found = ""
        var i = 1
        while (true) {
            val key = c.getHeaderFieldKey(i) ?: break
            val value = c.getHeaderField(i) ?: ""
            if (key.equals("Set-Cookie", ignoreCase = true)) {
                val first = value.substringBefore(";")
                if (first.startsWith("session=")) found = first
            }
            i++
        }
        if (found.isEmpty()) throw HttpError(code, "没有拿到登录会话")
        cookie = found
        return me()
    }

    fun me(): JSONObject = JSONObject(handle(open("/api/me", "GET")))

    fun items(q: String = "", type: String = "", status: String = "", tag: String = ""): JSONArray {
        val enc = { s: String -> URLEncoder.encode(s, "UTF-8") }
        val path = "/api/items?q=${enc(q)}&type=${enc(type)}&status=${enc(status)}&tag=${enc(tag)}"
        return JSONArray(handle(open(path, "GET")))
    }

    fun create(body: JSONObject): JSONObject {
        val c = open("/api/items", "POST")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        return JSONObject(handle(c))
    }

    fun patch(id: Int, body: JSONObject): JSONObject {
        val c = open("/api/items/$id", "PATCH")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        return JSONObject(handle(c))
    }

    fun delete(id: Int) {
        handle(open("/api/items/$id", "DELETE"))
    }

    fun attachments(): JSONArray = JSONArray(handle(open("/api/attachments?scope=all", "GET")))

    fun links(): JSONArray = JSONArray(handle(open("/api/links?scope=all", "GET")))

    fun deleteAttachment(itemId: Int, filename: String) {
        val c = open("/api/attachments/delete", "POST")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        val body = JSONObject().put("item_id", itemId).put("filename", filename)
        c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        handle(c)
    }

    fun refetch(id: Int): JSONObject {
        val c = open("/api/items/$id/refetch", "POST")
        c.doOutput = true
        c.setRequestProperty("Content-Length", "0")
        return JSONObject(handle(c))
    }

    /** 上传一个文件（content Uri），返回服务器给的附件 JSON（filename/url/name/is_image/size） */
    fun upload(ctx: Context, uri: Uri): JSONObject {
        val resolver = ctx.contentResolver
        var name = "file"
        resolver.query(uri, null, null, null, null)?.use { cur ->
            val idx = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cur.moveToFirst()) name = cur.getString(idx) ?: "file"
        }
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw HttpError(0, "读不到这个文件")
        val boundary = "----MemoShotBoundary" + System.currentTimeMillis()
        val c = open("/api/upload", "POST")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        val out = DataOutputStream(c.outputStream)
        out.writeBytes("--$boundary\r\n")
        out.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"${name.replace("\"", "_")}\"\r\n")
        out.writeBytes("Content-Type: application/octet-stream\r\n\r\n")
        out.write(bytes)
        out.writeBytes("\r\n--$boundary--\r\n")
        out.flush()
        out.close()
        return JSONObject(handle(c))
    }

    /** 带 Cookie 拉图片（缩略图 /thumb/<id>、附件 /uploads/<name>），带内存缓存 */
    fun loadBitmap(path: String, done: (Bitmap?) -> Unit) {
        val key = server + path
        imgCache.get(key)?.let { done(it); return }
        io({
            val c = open(path, "GET")
            c.instanceFollowRedirects = true
            if (c.responseCode !in 200..299) throw HttpError(c.responseCode, "")
            c.inputStream.use { BitmapFactory.decodeStream(it) }
        }, { bmp, _ ->
            if (bmp != null) imgCache.put(key, bmp)
            done(bmp)
        })
    }
}
