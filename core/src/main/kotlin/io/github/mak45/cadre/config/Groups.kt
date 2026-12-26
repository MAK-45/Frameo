package io.github.mak45.cadre.config

import org.json.JSONArray
import org.json.JSONObject

/** Réglages généraux, communs à tous les écrans. */
val GROUPS: List<Group> = listOf(
    Group(
        "display", "Affichage",
        listOf(
            Slider("brightness", "Luminosité", 5, 100, 5, "%", 80),
            Choice(
                "orientation", "Orientation",
                listOf(
                    Option("auto", "Automatique"), Option("landscape", "Paysage"), Option("portrait", "Portrait"),
                ),
                default = "auto",
            ),
            Choice(
                "timezone", "Fuseau horaire",
                listOf(
                    Option("", "Celui du cadre"), Option("Europe/Paris", "Paris"), Option("Europe/Brussels", "Bruxelles"),
                    Option("Europe/Zurich", "Genève, Zurich"), Option("America/Toronto", "Montréal"),
                    Option("America/Guadeloupe", "Guadeloupe"), Option("America/Martinique", "Martinique"),
                    Option("America/Cayenne", "Cayenne"), Option("Indian/Reunion", "La Réunion"),
                    Option("Pacific/Noumea", "Nouméa"), Option("Pacific/Tahiti", "Tahiti"),
                ),
                default = "",
                help = "À changer seulement si l'heure affichée est décalée.",
            ),
        ),
    ),
    Group(
        "overlay", "Infos sur les photos",
        listOf(
            Toggle("clock", "Heure", true),
            Toggle("weather", "Météo", true),
            Choice(
                "position", "Position",
                listOf(
                    Option("bottom-left", "Bas gauche"), Option("bottom-right", "Bas droite"),
                    Option("top-left", "Haut gauche"), Option("top-right", "Haut droite"),
                ),
                default = "bottom-left",
            ),
        ),
    ),
    Group(
        "night", "Nuit",
        listOf(
            Toggle("enabled", "Mode nuit", false),
            Time("from", "Début", "23:00"),
            Time("to", "Fin", "07:00"),
            Choice(
                "mode", "Pendant la nuit",
                listOf(Option("off", "Écran éteint"), Option("clock", "Horloge discrète")),
                default = "off",
            ),
        ),
    ),
    Group(
        "weather", "Météo",
        listOf(PlaceField("place", "Ville", help = "Données Open-Meteo, sans compte ni clé.")),
    ),
    Group(
        "remote", "Téléphone",
        listOf(
            Toggle("enabled", "Télécommande par téléphone", true, help = "Sur le même Wi-Fi, sans passer par Internet."),
            Pin("pin", "Code", help = "De 4 à 8 chiffres."),
        ),
    ),
)

/** Réglages au tout premier démarrage : photos, horloge et météo défilent. */
fun defaultConfig(): JSONObject = JSONObject().put(
    "screens",
    JSONArray()
        .put(JSONObject().put("id", "photos-1").put("type", "photos").put("seconds", "600"))
        .put(JSONObject().put("id", "clock-1").put("type", "clock").put("seconds", "60").put("face", "flaps"))
        .put(JSONObject().put("id", "weather-1").put("type", "weather").put("seconds", "30")),
)
