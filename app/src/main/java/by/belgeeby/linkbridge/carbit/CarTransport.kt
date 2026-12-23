// Derived from AuroLink, GPL-3.0. Modified 2026-12-19 for AA-FreeTUGA USB projection.
package by.belgeeby.linkbridge.carbit

/**
 * Common transport handle used by [CarSession] for both USB-AOA ([AdbTransport])
 * and Wi-Fi Direct / TCP ([SocketTransport]) links.
 */
interface CarTransport {
    fun stop(reason: String = "stopped")
}
