/*
 * Host/port and DOMAIN\user handling adapted from WingRDP MainActivity.collectForm,
 * KAKURITU-P/WingRDP at f2656aa0c01b873eceffe755f3270c03134f9019.
 * SPDX-License-Identifier: Apache-2.0
 */
package dev.swingrdp.integration

internal object ConnectionFields {
    fun parse(rawHost: String, rawPort: String, rawUser: String, rawDomain: String): RdpController.Address {
        var host = rawHost.trim()
        var port = rawPort.trim().ifEmpty { ProfileStore.DEFAULT_PORT.toString() }
        if (host.startsWith("[")) {
            val end = host.indexOf(']')
            require(end > 1 && (host.length == end + 1 || host[end + 1] == ':')) { "IPv6 の形式を確認してください" }
            if (host.length > end + 1) port = host.substring(end + 2)
            host = host.substring(1, end)
        } else if (host.count { it == ':' } == 1) {
            port = host.substringAfter(':')
            host = host.substringBefore(':')
        }
        require(host.isNotEmpty() && host.length <= 253 && host.none {
            it.isWhitespace() || it.isISOControl() || it in "/\\[]@"
        }) { "接続先のホスト名または IP アドレスを確認してください" }
        val number = port.toIntOrNull()
        require(number != null && number in 1..65535) { "ポート番号は 1〜65535 を指定してください" }
        val user = rawUser.trim()
        val domain = if ('\\' in user) user.substringBefore('\\') else rawDomain.trim()
        val account = user.substringAfter('\\')
        require(account.isNotBlank() && '\\' !in account) { "ユーザー名を入力してください" }
        require(domain.none { it.isISOControl() } && account.none { it.isISOControl() }) { "ユーザー名またはドメインが無効です" }
        return RdpController.Address(host, number, account, domain)
    }
}
