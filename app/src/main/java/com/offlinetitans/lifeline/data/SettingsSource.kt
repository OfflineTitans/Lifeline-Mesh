package com.offlinetitans.lifeline.data

/** Read-only view of the settings, so the engine can be unit-tested without Android. */
interface SettingsSource {
    val value: AppSettings
}
