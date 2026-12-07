package com.jarvis.assistant.core

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * High-level FlixPlay operations built on top of the accessibility helper.
 */
object FlixController {

    const val PACKAGE = FlixAccessibilityService.FLIX_PACKAGE

    fun isInstalled(context: Context): Boolean =
        context.packageManager.getLaunchIntentForPackage(PACKAGE) != null

    fun isAccessibilityEnabled(context: Context): Boolean =
        FlixAccessibilityService.isEnabled(context)

    fun launch(context: Context): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(PACKAGE) ?: return false
        intent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        )
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /**
     * Opens FlixPlay, switches to its Search tab and types [query].
     * Returns true only if the query was actually entered.
     */
    suspend fun search(context: Context, query: String): Boolean = withContext(Dispatchers.Main) {
        val service = FlixAccessibilityService.instance ?: return@withContext false
        launch(context)
        delay(1300)
        if (!service.isFlixForeground()) delay(900)
        if (!service.isFlixForeground()) return@withContext false

        var attempts = 0
        while (service.findEditable() == null && attempts < 3) {
            service.clickByDescription("Search")
            delay(650)
            if (service.findEditable() == null) {
                service.back()
                delay(550)
            }
            attempts++
        }
        if (service.findEditable() == null) return@withContext false
        val typed = service.setTextInEditable(query)
        delay(350)
        typed
    }

    /**
     * Presses a FlixPlay player button by its Android view id.
     * If the auto-hiding controls are hidden, a tap in the middle reveals them first.
     */
    suspend fun pressPlayerButton(context: Context, id: String): Boolean =
        withContext(Dispatchers.Main) {
            val service = FlixAccessibilityService.instance ?: return@withContext false
            if (!service.isFlixForeground()) return@withContext false
            if (service.clickById(id)) return@withContext true
            service.tapCenter()
            delay(450)
            service.clickById(id)
        }

    suspend fun back(context: Context): Boolean = withContext(Dispatchers.Main) {
        FlixAccessibilityService.instance?.back() ?: false
    }

    fun isForeground(): Boolean =
        FlixAccessibilityService.instance?.isFlixForeground() == true
}
