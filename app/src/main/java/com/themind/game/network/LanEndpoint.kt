package com.themind.game.network

/**
 * A normalized host + port pair for the native LAN client.
 *
 * [parse] accepts anything a player might type or scan:
 * `192.168.1.42`, `192.168.1.42:8080`, `http://192.168.1.42:8080/?code=KIRA`,
 * `ws://192.168.1.42:8080/ws`, or bracketed IPv6 like `[fe80::1]:8080`.
 */
data class LanEndpoint(
    val host: String,
    val port: Int
) {
    val wsUrl: String
        get() = "ws://${hostForUrl()}:$port/ws"

    val httpUrl: String
        get() = "http://${hostForUrl()}:$port"

    private fun hostForUrl(): String = if (':' in host) "[$host]" else host

    companion object {
        private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")

        fun parse(raw: String, defaultPort: Int = DEFAULT_PORT): LanEndpoint {
            var text = raw.trim()
            require(text.isNotEmpty()) { "Host address is empty" }

            text = text.replace(SCHEME, "")
            // Drop credentials, path, query and fragment: only the authority matters.
            text = text.substringAfterLast('@')
            text = text.takeWhile { it != '/' && it != '?' && it != '#' }
            require(text.isNotEmpty()) { "Host address is empty" }

            val fallbackPort = defaultPort.takeIf { it in 1..65535 } ?: DEFAULT_PORT
            val host: String
            val portText: String?
            if (text.startsWith("[")) {
                val close = text.indexOf(']')
                require(close > 1) { "Malformed IPv6 address: $raw" }
                host = text.substring(1, close)
                portText = text.substring(close + 1).removePrefix(":").ifEmpty { null }
            } else if (text.count { it == ':' } == 1) {
                host = text.substringBefore(':')
                portText = text.substringAfter(':').ifEmpty { null }
            } else {
                // Plain host, or an unbracketed IPv6 literal (no port possible).
                host = text
                portText = null
            }

            require(host.isNotBlank()) { "Host address is empty" }
            require(host.none { it.isWhitespace() }) { "Host address contains spaces: $raw" }
            val port = portText?.toIntOrNull()?.takeIf { it in 1..65535 } ?: fallbackPort
            return LanEndpoint(host = host, port = port)
        }

        const val DEFAULT_PORT: Int = 8080
    }
}
