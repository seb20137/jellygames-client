package org.jellygames.core.api

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Une personne connue de cette TV : son serveur, son compte, son jeton (chiffré par le Keystore)
 * et ses manettes (type choisi par modèle de manette : xbox, playstation, nintendo, keyboard).
 */
@kotlinx.serialization.Serializable
data class Profile(
    val server: String,
    val userId: String,
    val userName: String,
    val token: String,                  // chiffré
    val lastUsed: Long = 0,
    val pads: Map<String, String> = emptyMap(),
) {
    val key get() = "$server|$userId"
    val host: String get() = server.substringAfter("://").substringBefore('/')
}

/** Réglages de l'app (SharedPreferences) et jetons chiffrés par une clé du Keystore Android. */
class Prefs(context: Context) {
    private val p: SharedPreferences = context.applicationContext.getSharedPreferences("jellygames", Context.MODE_PRIVATE)

    var server: String
        get() = p.getString("server", "") ?: ""
        set(v) = p.edit().putString("server", v).apply()

    var userName: String?
        get() = p.getString("userName", null)
        set(v) = p.edit().putString("userName", v).apply()

    val deviceId: String
        get() = p.getString("deviceId", null) ?: UUID.randomUUID().toString().also { p.edit().putString("deviceId", it).apply() }

    var token: String?
        get() = p.getString("token", null)?.let { runCatching { decrypt(it) }.getOrNull() }
        set(v) = p.edit().apply { if (v == null) remove("token") else putString("token", encrypt(v)) }.apply()

    /** Jeux lancés, du plus récent au plus ancien (12 au plus). */
    var launchedGames: List<String>
        get() = p.getString("launchedGames", "")!!.split('\n').filter { it.isNotEmpty() }
        set(v) = p.edit().putString("launchedGames", v.take(12).joinToString("\n")).apply()

    // ---- Profils (les personnes qui se sont connectées sur cette TV) ----

    fun profiles(): List<Profile> {
        val raw = p.getString("profiles", null)
        val list = raw?.let { runCatching { JsonConfig.decodeFromString<List<Profile>>(it) }.getOrNull() } ?: emptyList()
        if (list.isNotEmpty() || raw != null) return list.sortedByDescending { it.lastUsed }
        // ancienne version : un seul compte (serveur + jeton) → premier profil
        val t = p.getString("token", null) ?: return emptyList()
        val server = this.server.takeIf { it.isNotEmpty() } ?: return emptyList()
        val migrated = Profile(server, "", userName ?: "Moi", t, System.currentTimeMillis())
        saveProfiles(listOf(migrated))
        currentProfile = migrated.key
        p.edit().remove("token").apply()
        return listOf(migrated)
    }

    fun saveProfiles(list: List<Profile>) = p.edit().putString("profiles", JsonConfig.encodeToString(list)).apply()

    fun upsertProfile(pr: Profile) = saveProfiles(listOf(pr) + profiles().filter { it.key != pr.key })

    fun removeProfile(key: String) {
        saveProfiles(profiles().filter { it.key != key })
        if (currentProfile == key) currentProfile = null
    }

    var currentProfile: String?
        get() = p.getString("currentProfile", null)
        set(v) = p.edit().apply { if (v == null) remove("currentProfile") else putString("currentProfile", v) }.apply()

    fun tokenOf(pr: Profile): String? = runCatching { decrypt(pr.token) }.getOrNull()
    fun sealToken(token: String): String = encrypt(token)

    /** Résultat de « Appuie sur le bouton A » par modèle de manette (propre à l'appareil). */
    fun nintendoMeasure(model: String): String? = p.getString("nintendo:$model", null)
    fun setNintendoMeasure(model: String, type: String) = p.edit().putString("nintendo:$model", type).apply()

    // Stream (réglages de départ ; le menu en jeu propose ensuite les choix du serveur)
    fun resolution(default: String) = p.getString("resolution", null) ?: default
    fun setResolution(v: String) = p.edit().putString("resolution", v).apply()
    fun fps(default: Int) = p.getInt("fps", default)
    fun setFps(v: Int) = p.edit().putInt("fps", v).apply()
    /** 0 = automatique. */
    fun bitrate(default: Int) = p.getInt("bitrate", default)
    fun setBitrate(v: Int) = p.edit().putInt("bitrate", v).apply()
    fun hasBitrate() = p.contains("bitrate")

    fun getString(key: String): String? = p.getString(key, null)
    fun putString(key: String, v: String) = p.edit().putString(key, v).apply()
    fun remove(key: String) = p.edit().remove(key).apply()
    fun getBool(key: String, def: Boolean) = p.getBoolean(key, def)
    fun putBool(key: String, v: Boolean) = p.edit().putBoolean(key, v).apply()

    // ---- Keystore ----
    private val alias = "jellygames-token"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val out = c.iv + c.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val raw = Base64.decode(stored, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
        return String(c.doFinal(raw, 12, raw.size - 12))
    }
}
