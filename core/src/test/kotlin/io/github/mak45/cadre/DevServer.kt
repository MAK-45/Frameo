package io.github.mak45.cadre

import io.github.mak45.cadre.config.Choice
import io.github.mak45.cadre.config.ConfigStore
import io.github.mak45.cadre.config.Folder
import io.github.mak45.cadre.config.GROUPS
import io.github.mak45.cadre.config.Option
import io.github.mak45.cadre.config.Schema
import io.github.mak45.cadre.config.ScreenKind
import io.github.mak45.cadre.config.Toggle
import io.github.mak45.cadre.config.Url
import io.github.mak45.cadre.config.defaultConfig
import io.github.mak45.cadre.remote.HttpServer
import io.github.mak45.cadre.remote.RemoteApi
import java.io.File

/**
 * Sert la télécommande sur ce PC, avec le vrai serveur et un faux cadre : `./gradlew :core:devServer`.
 *
 * Les fichiers de `app/src/main/assets/remote` sont relus à chaque requête : modifie, recharge la page, c'est tout.
 */
fun main(arguments: Array<String>) {
    val folder = File(arguments.getOrElse(1) { "build/dev-server" }).apply { mkdirs() }
    val store = ConfigStore(File(folder, "reglages.json"), demoSchema, defaultConfig())
    val assets = File("../app/src/main/assets/remote")
    val api = RemoteApi(store, demoSchema, FakeFrame(), { File(assets, it).takeIf(File::isFile)?.readBytes() })
    val server = HttpServer(api::handle)
    server.start(arguments.firstOrNull()?.toInt() ?: 8080)
    println("Télécommande : http://localhost:${server.port}/#code=${store.current["remote"].text("pin")}")
    Thread.currentThread().join()
}

/** Types d'écran de démonstration, qui couvrent tous les types de champ que la page doit savoir afficher. */
private val demoSchema = Schema(
    GROUPS,
    listOf(
        ScreenKind(
            "photos", "Photos", "Diaporama de la carte SD.",
            listOf(
                Folder("folder", "Dossier", help = "Vide : toute la carte."),
                Choice(
                    "interval", "Changer de photo toutes les", listOf(Option("30", "30 s"), Option("60", "1 min")), "30",
                ),
                Toggle("shuffle", "Ordre aléatoire", true),
            ),
        ),
        ScreenKind(
            "clock", "Horloge", "Plusieurs cadrans au choix.",
            listOf(Choice("face", "Cadran", listOf(Option("minimal", "Épurée"), Option("flip", "Volets")), "minimal")),
        ),
        ScreenKind("weather", "Météo", "Temps actuel, prochaines heures et prochains jours.", emptyList()),
        ScreenKind(
            "web", "Page web", "Une page affichée par le cadre lui-même.",
            listOf(Url("url", "Adresse", hint = "http://192.168.1.20:3000")),
        ),
    ),
)
