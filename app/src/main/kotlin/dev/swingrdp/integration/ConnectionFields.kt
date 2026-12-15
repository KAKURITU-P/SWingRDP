/*
 * Host/port and DOMAIN\user handling adapted from WingRDP MainActivity.collectForm,
 * KAKURITU-P/WingRDP at f2656aa0c01b873eceffe755f3270c03134f9019.
 * SPDX-License-Identifier: Apache-2.0
 */
package dev.swingrdp.integration

import dev.swingrdp.app.R

internal object ConnectionFields {
    /** Validation failure carrying a localized message resource. */
    internal class Invalid(val messageRes: Int) : IllegalArgumentException()

    fun parse(rawHost: String, rawPort: String, rawUser: String, rawDomain: String): RdpController.Address {
        var host = rawHost.trim()
        var port = rawPort.trim().ifEmpty { ProfileStore.DEFAULT_PORT.toString() }
        if (host.startsWith("[")) {
            val end = host.indexOf(']')
            if (end <= 1 || (host.length != end + 1 && host[end + 1] != ':')) {
                throw Invalid(R.string.ux_error_ipv6)
            }
            if (host.length > end + 1) port = host.substring(end + 2)
            host = host.substring(1, end)
        } else if (host.count { it == ':' } == 1) {
            port = host.substringAfter(':')
            host = host.substringBefore(':')
        }
        if (host.isEmpty() || host.length > 253 || host.any {
                it.isWhitespace() || it.isISOControl() || it in "/\\[]@"
            }) {
            throw Invalid(R.string.ux_error_host)
        }
        val number = port.toIntOrNull()
        if (number == null || number !in 1..65535) throw Invalid(R.string.ux_error_port)
        val user = rawUser.trim()
        val domain = if ('\\' in user) user.substringBefore('\\') else rawDomain.trim()
        val account = user.substringAfter('\\')
        if (account.isBlank() || '\\' in account) throw Invalid(R.string.ux_error_user)
        if (domain.any { it.isISOControl() } || account.any { it.isISOControl() }) {
            throw Invalid(R.string.ux_error_user_domain)
        }
        return RdpController.Address(host, number, account, domain)
    }
}
