package com.mcarplay.app.iap2

import java.io.IOException
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.X509Certificate
import java.security.cert.CertificateFactory
import java.io.ByteArrayInputStream

/** Host-supplied, explicitly provisioned trust. No discovery-key trust or success fallback. */
interface AccessoryAuthenticator {
    fun validateCertificate(certificate: ByteArray): VerifiedAccessory
    fun interface VerifiedAccessory {
        fun verifyChallenge(challenge: ByteArray, signature: ByteArray): Boolean
    }
}

/** A provisioned certificate pin and signature profile, for authorized laboratory integration.
 * The pin and algorithm must come from an authenticated out-of-band source. No trust-on-first-use.
 * Does not claim to implement every MFi certificate or legacy challenge format.
 */
class PinnedAccessoryAuthenticator(pin: ByteArray, private val algorithm: String) : AccessoryAuthenticator {
    private val fingerprint = pin.copyOf()
    init {
        require(fingerprint.size == 32)
        require(algorithm in setOf("SHA256withRSA", "SHA256withECDSA", "SHA384withECDSA"))
    }
    override fun validateCertificate(certificate: ByteArray): AccessoryAuthenticator.VerifiedAccessory {
        if (certificate.isEmpty() || certificate.size > 32768) throw IOException("invalid accessory certificate")
        val stream = ByteArrayInputStream(certificate)
        val cert = CertificateFactory.getInstance("X.509").generateCertificate(stream) as X509Certificate
        if (stream.available() != 0 || !MessageDigest.isEqual(fingerprint, MessageDigest.getInstance("SHA-256").digest(cert.encoded)))
            throw IOException("accessory certificate pin mismatch")
        cert.checkValidity()
        val usage = cert.keyUsage
        if (usage != null && (usage.isEmpty() || !usage[0])) throw IOException("certificate does not authorize signatures")
        return AccessoryAuthenticator.VerifiedAccessory { challenge, proof ->
            if (challenge.isEmpty() || proof.isEmpty() || proof.size > 1024) false
            else try {
                Signature.getInstance(algorithm).run { initVerify(cert.publicKey); update(challenge); verify(proof) }
            } catch (_: java.security.GeneralSecurityException) { false }
        }
    }
}

internal fun verifiedParameter(frame: Iap2Csm.Frame): ByteArray {
    val parameters = Iap2Csm.parseParams(frame.body)
    if (parameters.size != 1 || parameters[0].id != 0 || parameters[0].value.isEmpty() ||
        parameters[0].value.size + 4 != frame.body.size) throw IOException("invalid authentication payload")
    return parameters[0].value
}
