package dev.couchtv.ontv

import android.content.Context

/**
 * Passwords and keys the TV keeps for a service (the Immich API key today; Plex links next), encrypted.
 *
 * Each value is sealed with AES-256-GCM under a key that lives in Android's own key store ("AndroidKeyStore",
 * alias [ALIAS]): the key never leaves it, so a copy of the app's files is no use without this very TV. The
 * sealed values sit in their own preferences file, "secrets", apart from the plain settings in "couchtv".
 * This app has allowBackup="false" and data_extraction_rules.xml leaves every file out of a device transfer.
 *
 * If the key store fails (seen on some makers' TVs), nothing is written in plain text instead: [get] answers
 * null, [broken] turns true, and the service asks to be linked again ("relink"). A value that cannot be opened
 * any more (the key store was reset) is dropped the same way.
 *
 * The crypto sits behind [Crypto], so the JVM tests use a fake and never need Android's key store.
 */
class Secrets(private val kv: AccountLink.Kv, private val crypto: () -> Crypto) {

    /** Seals and opens bytes. Throws when it cannot (a key store failure). */
    interface Crypto {
        fun seal(plain: ByteArray): ByteArray
        fun open(sealed: ByteArray): ByteArray
    }

    class Unavailable(msg: String) : Exception(msg)

    /** True after the key store failed on this run: every caller treats its secret as gone and asks to link again. */
    @Volatile var broken = false
        private set

    /** Whether a sealed value is kept under [name], without opening it. */
    fun has(name: String): Boolean = kv.get(name) != null

    /**
     * The value kept under [name], or null (none kept, or it cannot be opened: then [broken] is true). A value that
     * can never be opened again (not ours, or the key that sealed it is gone) is dropped; when the key store only
     * failed this time (it was not ready, say), the sealed value stays for the next run.
     */
    fun get(name: String): String? {
        val stored = kv.get(name) ?: return null
        return try {
            if (!stored.startsWith(V1)) throw Unavailable("unknown format")
            String(crypto().open(unhex(stored.removePrefix(V1))), Charsets.UTF_8)
        } catch (e: Exception) {
            broken = true
            if (lost(e)) kv.put(name, null)   // the service links anew
            null
        }
    }

    /** Whether [e] says the value itself can never be opened (not just that the key store failed this time). */
    private fun lost(e: Exception): Boolean = e is Unavailable || e is NumberFormatException ||
        e is javax.crypto.AEADBadTagException || e.javaClass.simpleName == "KeyPermanentlyInvalidatedException"

    /** Keeps [value] sealed under [name] (null removes it). Throws [Unavailable] when it cannot be sealed: never plain text. */
    fun put(name: String, value: String?) {
        if (value == null) { kv.put(name, null); return }
        val sealed = try { crypto().seal(value.toByteArray(Charsets.UTF_8)) } catch (e: Exception) {
            broken = true
            throw Unavailable("This TV could not keep the key safely. Link it again.")
        }
        kv.put(name, V1 + hex(sealed))
    }

    companion object {
        const val ALIAS = "couchtv.secrets"
        private const val V1 = "v1:"
        private const val GCM_IV = 12
        private const val GCM_TAG_BITS = 128

        // Hex, not Base64: java.util.Base64 is Android 8+ only and android.util.Base64 is a stub on a computer.
        private fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }
        private fun unhex(s: String): ByteArray {
            if (s.length % 2 != 0) throw Unavailable("bad value")
            return ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }

        @Volatile private var shared: Secrets? = null

        /** The TV's own store: the "secrets" preferences file and the key store's AES key. */
        fun of(ctx: Context): Secrets = shared ?: synchronized(this) {
            shared ?: run {
                val sp = ctx.applicationContext.getSharedPreferences("secrets", Context.MODE_PRIVATE)
                val kv = object : AccountLink.Kv {
                    override fun get(k: String): String? = sp.getString(k, null)
                    override fun put(k: String, v: String?) { sp.edit().apply { if (v == null) remove(k) else putString(k, v) }.commit() }
                }
                Secrets(kv) { keystore }.also { shared = it }
            }
        }

        /** AES-256-GCM with a random 12 byte IV in front of each sealed value; the key made once in AndroidKeyStore. */
        private val keystore: Crypto by lazy {
            object : Crypto {
                private fun key(): javax.crypto.SecretKey {
                    val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                    (ks.getKey(ALIAS, null) as? javax.crypto.SecretKey)?.let { return it }
                    val gen = javax.crypto.KeyGenerator.getInstance(android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                    gen.init(android.security.keystore.KeyGenParameterSpec.Builder(ALIAS,
                        android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build())
                    return gen.generateKey()
                }
                override fun seal(plain: ByteArray): ByteArray {
                    val c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
                    c.init(javax.crypto.Cipher.ENCRYPT_MODE, key())   // the key store picks the IV
                    val iv = c.iv
                    if (iv.size != GCM_IV) throw Unavailable("unexpected IV")
                    return iv + c.doFinal(plain)
                }
                override fun open(sealed: ByteArray): ByteArray {
                    if (sealed.size <= GCM_IV) throw Unavailable("too short")
                    val c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
                    c.init(javax.crypto.Cipher.DECRYPT_MODE, key(), javax.crypto.spec.GCMParameterSpec(GCM_TAG_BITS, sealed, 0, GCM_IV))
                    return c.doFinal(sealed, GCM_IV, sealed.size - GCM_IV)
                }
            }
        }
    }
}
