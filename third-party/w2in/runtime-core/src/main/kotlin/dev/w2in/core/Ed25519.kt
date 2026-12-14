package dev.w2in.core

import net.i2p.crypto.eddsa.EdDSAPublicKey
import net.i2p.crypto.eddsa.spec.EdDSAPublicKeySpec
import net.i2p.crypto.eddsa.spec.EdDSANamedCurveSpec
import net.i2p.crypto.eddsa.spec.EdDSANamedCurveTable
import net.i2p.crypto.eddsa.EdDSAEngine
import java.util.Base64

/**
 * パッケージ署名 (Ed25519) の検証。
 *
 * 署名対象は ZIP 内の manifest.json の「格納バイト列そのもの」。
 * 正規化は行わない。ビルドツールが同じバイト列を署名する。
 */
object Ed25519 {
    private val spec: EdDSANamedCurveSpec = EdDSANamedCurveTable.getByName("Ed25519")

    fun verify(rawPublicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean {
        if (rawPublicKey.size != 32 || signature.size != 64) return false
        return try {
            val publicKey = EdDSAPublicKey(EdDSAPublicKeySpec(rawPublicKey, spec))
            val engine = EdDSAEngine()
            engine.initVerify(publicKey)
            engine.update(message)
            engine.verify(signature)
        } catch (_: Exception) {
            false
        }
    }

    fun decodeBase64(value: String): ByteArray? = try {
        Base64.getDecoder().decode(value)
    } catch (_: IllegalArgumentException) {
        null
    }
}
