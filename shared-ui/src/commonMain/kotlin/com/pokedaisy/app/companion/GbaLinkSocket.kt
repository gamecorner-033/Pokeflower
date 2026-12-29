package com.pokedaisy.app.companion

/** Lightweight binary WebSocket abstraction for the GBA Link Cable (MPK1) room relay. */
interface GbaLinkSocket {
    fun send(bytes: ByteArray): Boolean
    fun close()

    interface Listener {
        fun onOpen()
        fun onMessage(bytes: ByteArray)
        fun onClosed(code: Int, reason: String = "")
    }
}

expect fun openGbaLinkSocket(wsUrl: String, listener: GbaLinkSocket.Listener): GbaLinkSocket
