package com.dresskit.wardrobe

import android.content.SharedPreferences
import com.dresskit.wardrobe.data.SecretCipher
import com.dresskit.wardrobe.data.SessionTokenStore
import java.lang.reflect.Proxy
import java.security.KeyStoreException
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Test

class SessionTokenStoreTest {
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private var keyAvailable = true
    private val cipher = SecretCipher { if (keyAvailable) key else throw KeyStoreException() }
    private val store = SessionTokenStore(cipher)
    private val disk = mutableMapOf<String, String>()
    private val prefs = fake<SharedPreferences> { name, args ->
        when (name) {
            "edit" -> editor()
            "contains" -> disk.containsKey(args[0] as String)
            "getString" -> disk[args[0] as String] ?: args[1]
            else -> error(name)
        }
    }

    @Test fun firstReadMigratesBothTokensAndRestartReadsCiphertext() {
        disk["auth_id_token"] = "old-id"
        disk["auth_refresh_token"] = "old-refresh"
        val first = store.read(prefs)!!
        assertEquals("old-id", first.idToken)
        assertEquals("old-refresh", first.refreshToken)
        assertEquals(setOf("secure_auth_id_token", "secure_auth_refresh_token"), disk.keys)
        assertTrue(disk.values.all { it.startsWith("enc_v1:") })
        assertEquals("old-refresh", cipher.decrypt(disk.getValue("secure_auth_refresh_token")))

        val persisted = disk.toMap()
        disk["auth_refresh_token"] = "stale"
        val reopened = SessionTokenStore(SecretCipher { key }).read(prefs)!!
        assertEquals("old-id", reopened.idToken)
        assertEquals("old-refresh", reopened.refreshToken)
        assertEquals(persisted, disk)
    }

    @Test fun writesRotateBothTokensAndRestoreInvalidatesTheOldIdToken() {
        assertTrue(store.write(prefs.edit(), "id", "refresh"))
        val original = disk.toMap()
        assertTrue(store.write(prefs.edit(), "id", "refresh"))
        assertTrue(original.all { (k, v) -> disk[k] != v })
        assertTrue(store.write(prefs.edit(), "id2", "refresh2"))
        assertEquals("id2", store.read(prefs)!!.idToken)
        assertEquals("refresh2", store.read(prefs)!!.refreshToken)
        assertTrue(store.write(prefs.edit(), "", "backup-refresh"))
        assertEquals("", store.read(prefs)!!.idToken)
        assertEquals("backup-refresh", store.read(prefs)!!.refreshToken)
        assertEquals(setOf("secure_auth_refresh_token"), disk.keys)
    }

    @Test fun failedMigrationRetainsLegacySessionUntilRetry() {
        disk["auth_refresh_token"] = "original"
        keyAvailable = false
        assertEquals("original", store.read(prefs)!!.refreshToken)
        assertEquals(mapOf("auth_refresh_token" to "original"), disk)
        keyAvailable = true
        assertEquals("original", store.read(prefs)!!.refreshToken)
        assertFalse(disk.containsKey("auth_refresh_token"))
        assertEquals("original", cipher.decrypt(disk.getValue("secure_auth_refresh_token")))
    }

    @Test fun failedEncryptionCannotPartlySwitchAccounts() {
        assertTrue(store.write(prefs.edit().putString("auth_uid", "one"), "a", "b"))
        val before = disk.toMap()
        var requests = 0
        val failing = SessionTokenStore(SecretCipher { if (++requests == 2) throw KeyStoreException() else key })
        assertFalse(failing.write(prefs.edit().putString("auth_uid", "two"), "new-a", "new-b"))
        assertEquals(before, disk)
        keyAvailable = false
        assertNull(store.read(prefs))
        assertEquals(before, disk)
        keyAvailable = true
        assertEquals("b", store.read(prefs)!!.refreshToken)
    }

    @Test fun signOutClearsAllCopiesEvenWhenKeyIsUnavailable() {
        assertTrue(store.write(prefs.edit().putString("auth_uid", "one"), "id", "refresh"))
        disk["auth_id_token"] = "legacy-id"
        disk["auth_refresh_token"] = "legacy-refresh"
        disk["theme"] = "dark"
        keyAvailable = false
        assertTrue(store.clear(prefs.edit().remove("auth_uid")))
        assertEquals(mapOf("theme" to "dark"), disk)
        assertEquals("", store.read(prefs)!!.refreshToken)
    }

    // Model Android editor batches, including putString(key, null) removing a key.
    private fun editor(): SharedPreferences.Editor {
        val pending = mutableMapOf<String, String?>()
        lateinit var editor: SharedPreferences.Editor
        editor = fake { name, args ->
            when (name) {
                "remove", "putString" -> {
                    pending[args[0] as String] = args.getOrNull(1) as String?
                    editor
                }
                "apply", "commit" -> {
                    for ((k, v) in pending) if (v == null) disk.remove(k) else disk[k] = v
                    true
                }
                else -> error(name)
            }
        }
        return editor
    }

    private inline fun <reified T> fake(crossinline call: (String, Array<out Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            call(method.name, args ?: emptyArray())
        } as T
}
