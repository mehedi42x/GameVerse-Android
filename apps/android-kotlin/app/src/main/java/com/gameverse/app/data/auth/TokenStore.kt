package com.gameverse.app.data.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Session-token storage boundary. The backend issues an opaque Bearer token
 * (POST /api/auth/login|register -> { token, user }); only its hash is kept
 * server-side, so the client copy must be protected at rest.
 *
 * Threading: KeyStore.load()/Cipher.doFinal are binder + crypto work and
 * must not run on the main thread. Prefer the suspend API ([loadAsync] /
 * [saveAsync] / [clearAsync]), which does crypto on Dispatchers.IO. The
 * synchronous [save]/[clear] are non-blocking (crypto is queued on a
 * background executor, in call order); synchronous [load] returns the
 * in-memory cache once warmed and only decrypts inline on a cold cache,
 * so callers that cannot suspend should warm it first via [loadAsync]
 * (MainActivity does this before AppState.start()).
 */
interface TokenStore {
    fun save(token: String)

    fun load(): String?

    fun clear()

    suspend fun saveAsync(token: String) = withContext(Dispatchers.IO) { save(token) }

    suspend fun loadAsync(): String? = withContext(Dispatchers.IO) { load() }

    suspend fun clearAsync() = withContext(Dispatchers.IO) { clear() }
}

/**
 * AES-256-GCM with a non-exportable Android Keystore key; only IV+ciphertext
 * (Base64) touch SharedPreferences. No plaintext token on disk, no backup
 * (manifest sets allowBackup=false). Swappable behind [TokenStore] if we
 * later move to EncryptedSharedPreferences / DataStore.
 *
 * The cache + write executor are process-wide (companion): several
 * instances exist (AppState's store, GameActivity's room/voice lookups)
 * over the same prefs file, and a token saved through one instance must
 * be visible to load() on another even while its encryption is still
 * queued. A generation counter stops a slow cold-cache decrypt from
 * overwriting a newer save/clear in the cache.
 */
class KeyStoreTokenStore(context: Context) : TokenStore {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun save(token: String) {
        // Update the cache first: the in-memory session works even if
        // persisting fails below, and other instances see it at once.
        synchronized(cacheLock) {
            cachedToken = token
            cacheReady = true
            generation++
        }
        writeExecutor.execute {
            // Keystore can fail on some devices (invalidated key, OEM
            // keystore bug). Persisting the session must never crash
            // sign-in: the in-memory session still works for this run,
            // the user just signs in again next launch.
            try {
                saveEncrypted(token)
            } catch (e: Exception) {
                clearPersisted()
            }
        }
    }

    override suspend fun saveAsync(token: String) {
        // Persisted (or failed-and-cleared) before returning, crypto
        // on the write executor — never the caller's thread.
        val done = writeExecutor.submit(Runnable { saveBlocking(token) })
        withContext(Dispatchers.IO) { runCatching { done.get() } }
    }

    private fun saveBlocking(token: String) {
        synchronized(cacheLock) {
            cachedToken = token
            cacheReady = true
            generation++
        }
        try {
            saveEncrypted(token)
        } catch (e: Exception) {
            clearPersisted()
        }
    }

    private fun saveEncrypted(token: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val ciphertext = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(KEY_CT, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
            .apply()
    }

    override fun load(): String? {
        synchronized(cacheLock) {
            if (cacheReady) return cachedToken
        }
        // Cold cache only: decrypt inline. Main-thread callers must
        // warm the cache with loadAsync() first (see interface doc).
        return decryptAndCache()
    }

    override suspend fun loadAsync(): String? {
        synchronized(cacheLock) {
            if (cacheReady) return cachedToken
        }
        return withContext(Dispatchers.IO) { decryptAndCache() }
    }

    private fun decryptAndCache(): String? {
        val genAtStart: Long
        synchronized(cacheLock) {
            if (cacheReady) return cachedToken
            genAtStart = generation
        }
        val decrypted = decryptPersisted()
        synchronized(cacheLock) {
            // A save/clear landed while decrypting: its cache wins.
            if (generation == genAtStart) {
                cachedToken = decrypted
                cacheReady = true
            }
            return cachedToken
        }
    }

    private fun decryptPersisted(): String? {
        val iv = prefs.getString(KEY_IV, null) ?: return null
        val ct = prefs.getString(KEY_CT, null) ?: return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                secretKey(),
                GCMParameterSpec(GCM_TAG_BITS, Base64.decode(iv, Base64.NO_WRAP)),
            )
            String(cipher.doFinal(Base64.decode(ct, Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (e: Exception) {
            // Key invalidated (lock-screen change, restore, tamper): fail
            // closed to signed-out instead of crashing or trusting bad data.
            clearPersisted()
            null
        }
    }

    override fun clear() {
        synchronized(cacheLock) {
            cachedToken = null
            cacheReady = true
            generation++
        }
        writeExecutor.execute { clearPersisted() }
    }

    override suspend fun clearAsync() {
        synchronized(cacheLock) {
            cachedToken = null
            cacheReady = true
            generation++
        }
        val done = writeExecutor.submit(Runnable { clearPersisted() })
        withContext(Dispatchers.IO) { runCatching { done.get() } }
    }

    private fun clearPersisted() {
        prefs.edit().remove(KEY_IV).remove(KEY_CT).apply()
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val PREFS = "gv_auth"
        const val KEY_IV = "token_iv"
        const val KEY_CT = "token_ct"
        const val ALIAS = "gv_session_token"
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128

        // Process-wide cache + ordered background writer (see class
        // doc). Daemon thread: never holds the process open.
        val cacheLock = Any()
        var cachedToken: String? = null
        var cacheReady = false
        var generation = 0L
        val writeExecutor =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "gv-token-store").apply { isDaemon = true }
            }
    }
}
