package io.github.keshavgehlot.nullroute.core

import org.junit.jupiter.api.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReportSignatureVerifierTest {
    @Test
    fun verifiesValidSignatureAndRejectsTamperingOrWrongKey() {
        val kpg = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }
        val kp = kpg.generateKeyPair()
        val other = kpg.generateKeyPair()
        val payload = """{"generatedAt":"2026-12-24T00:00:00Z","files":{}}""".toByteArray(Charsets.UTF_8)

        val sig = Signature.getInstance("SHA256withECDSA").apply {
            initSign(kp.private)
            update(payload)
        }.sign()
        val sigB64 = Base64.getEncoder().encodeToString(sig)

        fun toPem(bytes: ByteArray): String =
            "-----BEGIN PUBLIC KEY-----\n" +
                Base64.getEncoder().encodeToString(bytes).chunked(64).joinToString("\n") +
                "\n-----END PUBLIC KEY-----"

        val pubPem = toPem(kp.public.encoded)
        val otherPem = toPem(other.public.encoded)
        val tampered = """{"generatedAt":"2026-12-24T00:00:01Z","files":{}}""".toByteArray(Charsets.UTF_8)

        assertTrue(ReportSignatureVerifier.verifyEcdsaP256(payload, sigB64, pubPem))
        assertFalse(ReportSignatureVerifier.verifyEcdsaP256(tampered, sigB64, pubPem))
        assertFalse(ReportSignatureVerifier.verifyEcdsaP256(payload, sigB64, otherPem))
        assertFalse(ReportSignatureVerifier.verifyEcdsaP256(payload, "not-valid-base64!!!", pubPem))
    }
}
