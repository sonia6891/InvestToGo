package com.sonia.etftogo.data.market

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * 富果's stream over OkHttp's WebSocket (iPhone `URLSessionWebSocketTask`). Only `wss://api.fugle.tw` is opened, and the
 * address never carries the key: [LiveFeed] sends it in the auth message. Callbacks arrive on OkHttp's thread;
 * [LiveFeed] posts them onto its own scope.
 */
class OkHttpLiveSockets(
    private val client: OkHttpClient = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).build(),
) : LiveSockets {
    override fun open(url: String, listener: LiveSocketListener): LiveSocket {
        val uri = URI(url)
        require(uri.scheme == "wss" && uri.host == PublicHttp.FUGLE_HOST && uri.port == -1 && uri.query == null && uri.userInfo == null) {
            "Only 富果's stream may be opened."
        }
        val socket = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) = listener.onText(text)
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) = listener.onText(bytes.utf8())
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = listener.onEnded(code, reason)
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = listener.onEnded(null, t.message ?: "")
        })
        return object : LiveSocket {
            override fun send(text: String) { socket.send(text) }
            // 1001 "going away", as iPhone's cancel(with: .goingAway).
            override fun close() { socket.close(1001, null) }
        }
    }
}
