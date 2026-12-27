package io.github.keshavgehlot.nullroute.core

import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Verifies detached ECDSA P-256 (`SHA256withECDSA`) signatures over compiled blocklist `report.json`.
 * Uses standard JCA APIs available on Android API 26+ without external dependencies.
 */
object ReportSignatureVerifier {
    fun verifyEcdsaP256(data: ByteArray, signatureBase64: String, publicKeyPem: String): Boolean =
        runCatching {
            val cleanPem = publicKeyPem.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("-----") }
                .joinToString("")
            val keyBytes = Base64.getDecoder().decode(cleanPem)
            val pubKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(keyBytes))
            val sigBytes = Base64.getDecoder().decode(signatureBase64.trim())
            val sig = Signature.getInstance("SHA256withECDSA")
            sig.initVerify(pubKey)
            sig.update(data)
            sig.verify(sigBytes)
        }.getOrDefault(false)
}
