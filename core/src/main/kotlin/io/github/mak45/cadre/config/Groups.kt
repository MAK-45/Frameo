package io.github.mak45.cadre.config

import org.json.JSONArray
import org.json.JSONObject

/** Réglages généraux, communs à tous les écrans. */
val GROUPS: List<Group> = listOf(
    Group(
        "night", "Allumage",
        listOf(
            Choice(
                "idle", "Si personne n'y touche",
                listOf(
                    Option("0", "Reste allumé"), Option("30", "S'éteint après 30 min"), Option("60", "S'éteint après 1 h"),
                    Option("120", "S'éteint après 2 h"), Option("240", "S'éteint après 4 h"),
                ),
                default = "0",
                help = "Pose un doigt sur l'écran pour le rallumer.",
            ),
            Toggle("enabled", "S'éteint à heures fixes", false),
            Time("from", "S'éteint à", "23:00").onlyIf("enabled"),
            Time("to", "Se rallume à", "07:00").onlyIf("enabled"),
            Choice(
                "weekend", "Le week-end", listOf(Option("same", "Mêmes heures"), Option("other", "Autres heures")), default = "same",
                help = "Les nuits de vendredi à samedi et de samedi à dimanche.",
            ).onlyIf("enabled"),
            Time("fromWeekend", "Week-end : s'éteint à", "00:00").onlyIf("weekend", listOf("other")),
            Time("toWeekend", "Week-end : se rallume à", "09:00").onlyIf("weekend", listOf("other")),
            Choice(
                "mode", "Pendant ces heures",
                listOf(Option("off", "Écran noir"), Option("clock", "Horloge discrète"), Option("deep", "Écran coupé")),
                default = "off",
                help = "Un doigt rallume l'écran pour 2 minutes. Coupé, il n'éclaire plus du tout, mais certains cadres ne " +
                    "réagissent alors plus au doigt : rallume-le depuis le téléphone.",
            ).onlyIf("enabled"),
        ),
    ),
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
    Group(
        "update", "Mises à jour",
        listOf(
            Choice(
                "mode", "Nouvelles versions",
                listOf(Option("auto", "Les installer"), Option("ask", "Me prévenir"), Option("off", "Ne pas chercher")),
                default = "auto",
                help = "Le cadre les cherche sur GitHub, où le projet est publié.",
            ),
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
