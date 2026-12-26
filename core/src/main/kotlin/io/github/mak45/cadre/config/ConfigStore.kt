package io.github.mak45.cadre.config

import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList

/** Garde les réglages en mémoire et sur le disque. Utilisable depuis n'importe quel thread. */
class ConfigStore(private val file: File, private val schema: Schema, defaults: JSONObject) {
    private val listeners = CopyOnWriteArrayList<(Config) -> Unit>()

    @Volatile
    var current: Config = load(defaults)
        private set

    /** Prévenu après chaque changement, sur le thread qui a fait la modification. */
    fun addListener(listener: (Config) -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: (Config) -> Unit) {
        listeners -= listener
    }

    fun update(patch: JSONObject): Config = update { patch }

    /** [patch] est calculé à partir des réglages du moment : rien de ce que l'autre écran vient de changer n'est perdu. */
    fun update(patch: (Config) -> JSONObject): Config {
        val updated = synchronized(this) {
            val next = current.merge(patch(current))
            if (next === current) return next // rien de nouveau : ni écriture, ni écran relancé
            save(next)
            current = next
            next
        }
        listeners.forEach { it(updated) }
        return updated
    }

    private fun load(defaults: JSONObject): Config {
        val saved = try {
            if (file.exists()) JSONObject(file.readText()) else null
        } catch (_: JSONException) {
            file.renameTo(File(file.path + ".illisible"))
            null
        }
        val config = withPin(Config.parse(schema, saved ?: defaults))
        if (saved == null) save(config)
        return config
    }

    /** Le code de la télécommande n'est jamais vide : il est tiré au hasard à la première utilisation. */
    private fun withPin(config: Config): Config {
        if (config["remote"].text("pin").isNotEmpty()) return config
        val pin = SecureRandom().nextInt(900_000) + 100_000
        return config.merge(JSONObject().put("remote", JSONObject().put("pin", pin.toString())))
    }

    /**
     * Écrit à côté puis renomme : une coupure de courant ne peut pas laisser un fichier à moitié écrit.
     * Si la mémoire interne est pleine, les nouveaux réglages valent seulement jusqu'au prochain redémarrage.
     */
    private fun save(config: Config) {
        val temporary = File(file.path + ".tmp")
        try {
            FileOutputStream(temporary).use {
                it.write(config.toJson().toString(2).toByteArray())
                it.fd.sync()
            }
            temporary.renameTo(file)
        } catch (_: IOException) {
            temporary.delete()
        }
    }
}
