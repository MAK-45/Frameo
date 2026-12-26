package io.github.mak45.cadre.clock

/** L'heure en toutes lettres, arrondie aux cinq minutes : « il est dix heures et quart ». */
object FrenchTime {
    private val HOURS = arrayOf(
        "minuit", "une", "deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf", "dix", "onze", "midi",
    )

    /** Fin de phrase pour chaque tranche de cinq minutes. À partir de 35, on compte depuis l'heure suivante. */
    private val MINUTES = arrayOf(
        "", "cinq", "dix", "et quart", "vingt", "vingt-cinq", "et demie",
        "moins vingt-cinq", "moins vingt", "moins le quart", "moins dix", "moins cinq",
    )

    /** Mots de la phrase, dans l'ordre. */
    fun words(hour: Int, minute: Int): List<String> {
        val step = minute / 5
        val spokenHour = (if (step >= 7) hour + 1 else hour) % 24
        val name = if (spokenHour > 12) HOURS[spokenHour - 12] else HOURS[spokenHour]
        val words = mutableListOf("il", "est", name)
        if (name != "minuit" && name != "midi") words += if (name == "une") "heure" else "heures"
        // « midi et demi » : midi et minuit sont masculins, contrairement à « une heure et demie ».
        val ending = if (step == 6 && (name == "midi" || name == "minuit")) "et demi" else MINUTES[step]
        if (ending.isNotEmpty()) words += ending.split(' ')
        return words
    }
}
