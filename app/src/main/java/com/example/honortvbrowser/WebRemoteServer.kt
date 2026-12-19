package com.example.honortvbrowser

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

class WebRemoteServer(
    private val port: Int = 8899,
    private val getCurrentUrl: () -> String,
    private val onNavigate: (String) -> Unit
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        Thread {
            try {
                val server = ServerSocket(port)
                serverSocket = server
                while (running.get()) {
                    val client = server.accept()
                    Thread { handleClient(client) }.start()
                }
            } catch (_: Throwable) {}
        }.start()
    }

    fun stop() {
        running.set(false)
        try { serverSocket?.close() } catch (_: Throwable) {}
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 10000
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()

            val headerBytes = ArrayList<Byte>()
            var b: Int
            var endSeq = 0
            while (input.read().also { b = it } != -1) {
                headerBytes.add(b.toByte())
                endSeq = when {
                    endSeq == 0 && b == 13 -> 1
                    endSeq == 1 && b == 10 -> 2
                    endSeq == 2 && b == 13 -> 3
                    endSeq == 3 && b == 10 -> 4
                    else -> 0
                }
                if (endSeq == 4) break
            }
            if (headerBytes.isEmpty()) return

            val lines = String(headerBytes.toByteArray(), Charsets.UTF_8).split("\r\n")
            val parts = (lines.firstOrNull() ?: return).split(" ")
            val method = parts.getOrNull(0) ?: "GET"
            val path = parts.getOrNull(1) ?: "/"

            var contentLength = 0
            for (line in lines.drop(1)) {
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                }
            }

            val body = if (contentLength > 0) {
                val buf = ByteArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    val n = input.read(buf, read, contentLength - read)
                    if (n <= 0) break
                    read += n
                }
                String(buf, 0, read, Charsets.UTF_8)
            } else ""

            when {
                method == "GET" && path == "/" -> sendResp(output, "text/html; charset=utf-8", buildHtml())
                method == "POST" && path == "/api/open" -> {
                    val target = JSONObject(body).optString("target").trim()
                    if (target.isNotEmpty()) {
                        onNavigate(target)
                        sendResp(output, "application/json; charset=utf-8", JSONObject().put("ok", true).toString())
                    } else {
                        sendResp(output, "application/json; charset=utf-8", JSONObject().put("ok", false).toString())
                    }
                }
                else -> sendResp(output, "text/plain; charset=utf-8", "Not Found", "404 Not Found")
            }
        } catch (_: Throwable) {
        } finally {
            try { socket.close() } catch (_: Throwable) {}
        }
    }

    private fun sendResp(output: OutputStream, type: String, body: String, status: String = "200 OK") {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.UTF_8))
        output.write(bytes)
        output.flush()
    }

    private fun buildHtml(): String {
        val cur = getCurrentUrl()
        return """<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>荣耀大屏浏览器 · 手机输入助手</title>
<style>
  body { font-family: -apple-system, sans-serif; background: #0d1117; color: #e6edf3; margin: 0; padding: 20px; }
  .card { max-width: 560px; margin: 0 auto; background: #161b22; border-radius: 12px; padding: 20px; }
  input { width: 100%; box-sizing: border-box; background: #0d1117; color: #fff; border: 1px solid #30363d; border-radius: 8px; padding: 14px; font-size: 16px; margin-top: 10px; }
  button { width: 100%; margin-top: 12px; padding: 14px; background: #2563eb; color: #fff; border: none; border-radius: 8px; font-size: 16px; font-weight: bold; cursor: pointer; }
  .quick { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 14px; }
  .qbtn { flex: 1; min-width: 120px; padding: 10px; background: #21262d; font-size: 13px; margin-top: 0; }
</style>
</head>
<body>
<div class="card">
  <h2 style="margin-top:0;">荣耀大屏浏览器 · 手机推网址</h2>
  <div style="font-size:13px;color:#8b949e;">当前电视页面：<span style="word-break:break-all;">$cur</span></div>
  <input id="target" type="text" placeholder="输入网址（如 github.com）或搜索词...">
  <button onclick="sendTarget()">在电视浏览器中打开</button>
  <div class="quick">
    <button class="qbtn" onclick="go('https://www.baidu.com')">百度</button>
    <button class="qbtn" onclick="go('https://www.bing.com')">必应</button>
    <button class="qbtn" onclick="go('https://www.bilibili.com')">B站</button>
    <button class="qbtn" onclick="go('https://github.com')">GitHub</button>
  </div>
</div>
<script>
async function go(u) {
  document.getElementById('target').value = u;
  await sendTarget();
}
async function sendTarget() {
  const val = document.getElementById('target').value.trim();
  if (!val) return;
  await fetch('/api/open', {
    method: 'POST',
    headers: {'Content-Type': 'application/json'},
    body: JSON.stringify({ target: val })
  });
}
</script>
</body>
</html>"""
    }
}
