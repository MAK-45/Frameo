package io.github.mak45.cadre.engine

import io.github.mak45.cadre.scenes.ClockType
import io.github.mak45.cadre.scenes.PhotosType
import io.github.mak45.cadre.scenes.StreamType
import io.github.mak45.cadre.scenes.TrainsType
import io.github.mak45.cadre.scenes.WeatherType
import io.github.mak45.cadre.scenes.WebType

/** Tous les types d'écran. Pour en ajouter un : une classe dans `scenes/`, et une ligne ici. */
val SCREEN_TYPES: List<ScreenType> = listOf(PhotosType, ClockType, WeatherType, TrainsType, WebType, StreamType)
