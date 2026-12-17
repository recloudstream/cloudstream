package com.lagradost.cloudstream4.compose

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * We have this here to make it easier to access the configuration of how *many* items
 * should be displayed, to prevent each item from having a collection of settings.
 * */
@Immutable
data class ItemConfiguration(
    val hd : Boolean,
    val dub : Boolean,
    val sub : Boolean,
    val rating : Boolean,
    val title : Boolean,
    val episode : Boolean,
    val bottomTitle : Boolean,
    val posterSize : Int,
)

val LocalItemConfiguration: ProvidableCompositionLocal<ItemConfiguration> = staticCompositionLocalOf { throw IllegalStateException("ItemConfiguration must be initialized") }