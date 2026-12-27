package io.github.mak45.cadre

import io.github.mak45.cadre.config.Choice
import io.github.mak45.cadre.config.ConfigStore
import io.github.mak45.cadre.config.Folder
import io.github.mak45.cadre.config.GROUPS
import io.github.mak45.cadre.config.Option
import io.github.mak45.cadre.config.Schema
import io.github.mak45.cadre.config.Screen
import io.github.mak45.cadre.config.ScreenKind
import io.github.mak45.cadre.config.Text
import io.github.mak45.cadre.config.Toggle
import io.github.mak45.cadre.config.Url
import io.github.mak45.cadre.config.defaultConfig
import io.github.mak45.cadre.remote.HttpServer
import io.github.mak45.cadre.remote.RemoteApi
import io.github.mak45.cadre.trains.IdfMobilites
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

private val faces = listOf(
    "minimal" to "Épurée", "analog" to "Aiguilles", "flip" to "Volets", "words" to "En toutes lettres", "flaps" to "Volets 3D",
    "drums" to "Rouleaux 3D", "hands" to "Aiguilles 3D", "blocks" to "Blocs 3D", "nixie" to "Tubes Nixie",
).map { (id, label) -> Option(id, label, "cadran-$id.jpg") }

private val colors = listOf(
    "amber" to 0xFFB454, "ember" to 0xFF6A3D, "coral" to 0xFF8A7A, "pink" to 0xFF8FC7, "lilac" to 0xC4B5FD, "sky" to 0x7CC7FF,
    "mint" to 0x6EE7B7, "white" to 0xFFFFFF,
).map { (id, color) -> Option(id, id, color = color) }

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
            icon = "M5 5 L19 5 A2 2 0 0 1 21 7 L21 17 A2 2 0 0 1 19 19 L5 19 A2 2 0 0 1 3 17 L3 7 A2 2 0 0 1 5 5 Z M3 16 L8.5 10.5 L13.5 15.5 L16 13 L21 18",
            plays = true,
        ),
        ScreenKind(
            "clock", "Horloge", "Plusieurs cadrans au choix.",
            listOf(
                Choice("face", "Cadran", faces, "minimal"),
                Choice("accent", "Couleur", colors, "amber"),
                Choice("mood", "Ambiance", listOf(Option("dark", "Sombre"), Option("light", "Claire")), "dark")
                    .onlyIf("face", listOf("flaps", "drums", "hands", "blocks")),
                Toggle("showSeconds", "Secondes", false),
            ),
            icon = "M12 3 A9 9 0 0 1 12 21 A9 9 0 0 1 12 3 Z M12 7 L12 12 L15.5 14",
        ),
        ScreenKind(
            "weather", "Météo", "Temps actuel, prochaines heures et prochains jours.", emptyList(),
            icon = "M7.5 19 A4 4 0 0 1 7.2 11 A5.5 5.5 0 0 1 17.6 11.8 A3.7 3.7 0 0 1 17.3 19 Z",
        ),
        ScreenKind(
            "trains", "Trains", "Les prochains trains de la ligne J entre deux gares, en temps réel.",
            listOf(
                Choice("from", "Gare de départ", IdfMobilites.STATIONS, IdfMobilites.ARGENTEUIL),
                Choice("to", "Gare d'arrivée", IdfMobilites.STATIONS, IdfMobilites.PARIS_SAINT_LAZARE),
                Text(
                    "key", "Clé Île-de-France Mobilités", hint = "Colle ta clé",
                    help = "Gratuite, sur prim.iledefrance-mobilites.fr : « Mes jetons d'authentification », onglet API.",
                ),
            ) + Screen.PASSING,
            icon = "M9 3 L15 3 A4 4 0 0 1 19 7 L19 14 A3 3 0 0 1 16 17 L8 17 A3 3 0 0 1 5 14 L5 7 A4 4 0 0 1 9 3 Z M5 11 L19 11 M8.5 17 L6 21 M15.5 17 L18 21",
        ),
        ScreenKind(
            "web", "Page web", "Une page affichée par le cadre lui-même.",
            listOf(Url("url", "Adresse", hint = "http://192.168.1.20:3000")),
            icon = "M12 3 A9 9 0 0 1 12 21 A9 9 0 0 1 12 3 Z M3.4 9.5 L20.6 9.5 M3.4 14.5 L20.6 14.5",
        ),
    ),
)
