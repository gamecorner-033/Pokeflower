@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.pokedaisy.app.companion

import kotlin.coroutines.resume
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionWebSocketCloseCode
import platform.Foundation.NSURLSessionWebSocketCloseCodeInvalid
import platform.Foundation.NSURLSessionWebSocketCloseCodeNormalClosure
import platform.Foundation.NSURLSessionWebSocketDelegateProtocol
import platform.Foundation.NSURLSessionWebSocketMessage
import platform.Foundation.NSURLSessionWebSocketTask
import platform.Foundation.dataWithBytes
import platform.darwin.NSObject
import platform.posix.memcpy

private fun ByteArray.toNsData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.dataWithBytes(it.addressOf(0), size.toULong()) }

private fun NSData.toByteArray(): ByteArray {
    val n = length.toInt()
    if (n <= 0) return ByteArray(0)
    val out = ByteArray(n)
    out.usePinned { memcpy(it.addressOf(0), bytes, n.toULong()) }
    return out
}

actual fun openGbaLinkSocket(wsUrl: String, listener: GbaLinkSocket.Listener): GbaLinkSocket {
    val url = NSURL.URLWithString(wsUrl)
    if (url == null) {
        listener.onClosed(1006, "Invalid URL")
        return object : GbaLinkSocket {
            override fun send(bytes: ByteArray) = false
            override fun close() {}
        }
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val opened = CompletableDeferred<Boolean>()
    val terminal = CompletableDeferred<Int>()
    val outbound = Channel<ByteArray>(256)

    val delegate = object : NSObject(), NSURLSessionWebSocketDelegateProtocol {
        override fun URLSession(
            session: NSURLSession,
            webSocketTask: NSURLSessionWebSocketTask,
            didOpenWithProtocol: String?,
        ) {
            opened.complete(true)
        }

        override fun URLSession(
            session: NSURLSession,
            webSocketTask: NSURLSessionWebSocketTask,
            didCloseWithCode: NSURLSessionWebSocketCloseCode,
            reason: NSData?,
        ) {
            terminal.complete(didCloseWithCode.toInt())
            opened.complete(false)
        }

        override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
            val code = (task as? NSURLSessionWebSocketTask)?.closeCode
            val c = if (code == null || code == NSURLSessionWebSocketCloseCodeInvalid) 1006 else code.toInt()
            terminal.complete(c)
            opened.complete(false)
        }
    }

    val session = NSURLSession.sessionWithConfiguration(
        NSURLSessionConfiguration.ephemeralSessionConfiguration,
        delegate,
        null,
    )
    val task = session.webSocketTaskWithURL(url)
    task.maximumMessageSize = 65_536L
    task.resume()

    scope.launch {
        var code = 1006
        try {
            val ok = withTimeoutOrNull(10_000) { opened.await() }
            if (ok == true) coroutineScope {
                listener.onOpen()
                launch {
                    for (bytes in outbound) {
                        val sent = suspendCancellableCoroutine { cont ->
                            task.sendMessage(NSURLSessionWebSocketMessage(bytes.toNsData())) { err ->
                                cont.resume(err == null)
                            }
                        }
                        if (!sent) {
                            task.cancel()
                            return@launch
                        }
                    }
                    task.cancelWithCloseCode(NSURLSessionWebSocketCloseCodeNormalClosure, null)
                }
                launch {
                    while (!terminal.isCompleted) {
                        val msg = suspendCancellableCoroutine<NSURLSessionWebSocketMessage?> { cont ->
                            task.receiveMessageWithCompletionHandler { value, _ -> cont.resume(value) }
                        } ?: return@launch
                        msg.data()?.toByteArray()?.let(listener::onMessage)
                    }
                }
                code = terminal.await()
                coroutineContext.cancelChildren()
            } else if (ok == false) {
                code = terminal.await()
            }
        } finally {
            outbound.cancel()
            task.cancel()
            session.invalidateAndCancel()
            listener.onClosed(code, "")
        }
    }

    return object : GbaLinkSocket {
        override fun send(bytes: ByteArray): Boolean {
            if (terminal.isCompleted) return false
            return outbound.trySend(bytes.copyOf()).isSuccess
        }

        override fun close() {
            outbound.close()
            terminal.complete(1000)
            task.cancelWithCloseCode(NSURLSessionWebSocketCloseCodeNormalClosure, null)
        }
    }
}
