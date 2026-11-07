package com.umar.tailly.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Turns a PIN into a "hash" so we never have to save the PIN itself.
 *
 * A hash is a one-way scramble: "1234" always gives the same hash, but you can't turn
 * the hash back into "1234". To check a PIN later, we hash what the user typed and
 * compare the two hashes.
 *
 * SALT: random bytes mixed in before hashing, different for every profile. Without it,
 * everyone with PIN 1234 would have the same hash, and an attacker could pre-compute
 * the hash of every PIN once and look them up.
 *
 * PBKDF2 runs the scramble thousands of times on purpose, so guessing is slow.
 */
object PinHasher {

    private const val ITERATIONS = 60_000
    private const val HASH_BITS = 256
    private const val SALT_BYTES = 16

    /** Makes a new random salt, as text so it can be saved. */
    fun newSalt(): String {
        val bytes = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(bytes)
        return Base64.getEncoder().encodeToString(bytes)
    }

    fun hash(pin: String, salt: String): String {
        val spec = PBEKeySpec(pin.toCharArray(), Base64.getDecoder().decode(salt), ITERATIONS, HASH_BITS)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return Base64.getEncoder().encodeToString(bytes)
    }

    /** True when [pin] is the PIN that produced [expectedHash]. */
    fun verify(pin: String, salt: String, expectedHash: String): Boolean {
        val actual = hash(pin, salt).toByteArray()
        // isEqual takes the same time whether the first or last character differs,
        // so timing can't leak how "close" a guess was.
        return MessageDigest.isEqual(actual, expectedHash.toByteArray())
    }
}
