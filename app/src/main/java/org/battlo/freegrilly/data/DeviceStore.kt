package org.battlo.freegrilly.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.battlo.freegrilly.domain.CookingNoticeKind
import org.battlo.freegrilly.service.monitoringOnOpen
import org.battlo.freegrilly.widget.WIDGET_DEMO_DEVICE
import org.battlo.freegrilly.widget.WidgetCache
import org.battlo.freegrilly.widget.WidgetSnapshot
import java.io.IOException
import org.battlo.freegrilly.data.update.DeviceFirmwareInfo
import org.battlo.freegrilly.data.update.firmwareCheckDue
import javax.inject.Inject
import javax.inject.Singleton

private val Context.deviceDataStore: DataStore<Preferences> by preferencesDataStore("device_prefs")

@Singleton
class DeviceStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val dataStore = context.deviceDataStore

    companion object {
        val KEY_SELECTED_UUID = stringPreferencesKey("selected_device_uuid")
        val KEY_SELECTED_IP = stringPreferencesKey("selected_device_ip")
        val KEY_KNOWN_DEVICES = stringPreferencesKey("known_devices_json")
        val KEY_UNIT = stringPreferencesKey("temperature_unit")
        val KEY_THEME = stringPreferencesKey("app_theme")
        val KEY_LANGUAGE = stringPreferencesKey("app_language")
        val KEY_BACKGROUND_MONITORING = booleanPreferencesKey("background_monitoring")
        private val KEY_MONITORING_DEVICE = stringPreferencesKey("monitoring_device_uuid")
        private val KEY_MONITORING_RUNNING = booleanPreferencesKey("monitoring_was_running")
        private val KEY_WIDGET_READING = stringPreferencesKey("widget_reading")
        val KEY_DEMO_MODE = booleanPreferencesKey("is_demo_mode")
        private val KEY_DISABLED_NOTICES = stringSetPreferencesKey("disabled_cooking_notices")
    }

    val selectedDeviceIp: Flow<String?> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[KEY_SELECTED_IP] }

    val selectedDeviceUuid: Flow<String?> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[KEY_SELECTED_UUID] }

    val temperatureUnit: Flow<String> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[KEY_UNIT] ?: "celcius" }

    val appTheme: Flow<AppTheme> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> AppTheme.entries.firstOrNull { it.name == prefs[KEY_THEME] } ?: AppTheme.DARK }
        .distinctUntilChanged()

    val appLanguage: Flow<String> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[KEY_LANGUAGE] ?: "system" }

    val isDemoMode: Flow<Boolean> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[KEY_DEMO_MODE] ?: false }

    val backgroundMonitoring: Flow<Boolean> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[KEY_BACKGROUND_MONITORING] ?: true }

    val disabledCookingNotices: Flow<Set<CookingNoticeKind>> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val disabled = prefs[KEY_DISABLED_NOTICES].orEmpty()
            CookingNoticeKind.entries.filter { it.name in disabled }.toSet()
        }
        .distinctUntilChanged()

    suspend fun setCookingNoticeEnabled(kind: CookingNoticeKind, enabled: Boolean) = dataStore.edit { prefs ->
        val disabled = prefs[KEY_DISABLED_NOTICES].orEmpty()
        prefs[KEY_DISABLED_NOTICES] = if (enabled) disabled - kind.name else disabled + kind.name
    }

    val knownDevices: Flow<List<KnownDevice>> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it.readKnownDevices() }

    suspend fun claimFirmwareCheck(uuid: String, now: Long): Boolean {
        val key = longPreferencesKey("firmware_check_" + uuid)
        var claimed = false
        dataStore.edit { prefs ->
            claimed = firmwareCheckDue(prefs[key], now)
            if (claimed) prefs[key] = now
        }
        return claimed
    }

    private fun firmwareOfferKey(uuid: String) = stringPreferencesKey("firmware_offer_" + uuid)

    fun firmwareOffer(uuid: String): Flow<DeviceFirmwareInfo?> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            prefs[firmwareOfferKey(uuid)]?.let { raw ->
                runCatching { Json.decodeFromString<DeviceFirmwareInfo>(raw) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
            }
        }

    suspend fun saveFirmwareOffer(uuid: String, info: DeviceFirmwareInfo?) {
        val key = firmwareOfferKey(uuid)
        dataStore.edit { prefs ->
            if (info == null) prefs.remove(key) else prefs[key] = Json.encodeToString(info)
        }
    }

    private fun dismissedFirmwareKey(uuid: String, version: String) =
        booleanPreferencesKey("firmware_dismissed_${uuid}_${version}")

    fun isFirmwareDismissed(uuid: String, version: String): Flow<Boolean> =
        dataStore.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }
            .map { it[dismissedFirmwareKey(uuid, version)] == true }

    suspend fun dismissFirmware(uuid: String, version: String) {
        dataStore.edit { it[dismissedFirmwareKey(uuid, version)] = true }
    }

    suspend fun saveAndSelectDevice(device: KnownDevice) {
        dataStore.edit { prefs ->
            val existing = prefs[KEY_KNOWN_DEVICES]?.let {
                runCatching { Json.decodeFromString<List<KnownDevice>>(it) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrDefault(emptyList())
            } ?: emptyList()
            if (prefs.widgetDeviceId() != device.uuid) prefs.remove(KEY_WIDGET_READING)
            val updated = existing.filter { it.uuid != device.uuid } + device
            prefs[KEY_KNOWN_DEVICES] = Json.encodeToString(updated)
            prefs[KEY_SELECTED_UUID] = device.uuid
            prefs[KEY_SELECTED_IP] = device.ip
            prefs[KEY_DEMO_MODE] = false
        }
    }

    suspend fun removeDevice(uuid: String) {
        dataStore.edit { prefs ->
            val existing = prefs[KEY_KNOWN_DEVICES]?.let {
                runCatching { Json.decodeFromString<List<KnownDevice>>(it) }.getOrDefault(emptyList())
            } ?: emptyList()
            if (prefs.widgetDeviceId() == uuid) prefs.remove(KEY_WIDGET_READING)
            prefs[KEY_KNOWN_DEVICES] = Json.encodeToString(existing.filter { it.uuid != uuid })
        }
    }

    internal suspend fun monitoringOnAppOpen(runningOrStarting: Boolean, allowFirstStart: Boolean) =
        dataStore.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }.first().let { prefs ->
            val selected = prefs[KEY_SELECTED_UUID]?.takeIf { uuid -> prefs.readKnownDevices().any { it.uuid == uuid } }
            monitoringOnOpen(
                enabled = prefs[KEY_BACKGROUND_MONITORING] ?: true,
                selectedDevice = selected,
                demo = prefs[KEY_DEMO_MODE] == true || selected == "demo",
                recordedDevice = prefs[KEY_MONITORING_DEVICE],
                wasRunning = prefs[KEY_MONITORING_RUNNING] == true,
                runningOrStarting = runningOrStarting,
                allowFirstStart = allowFirstStart,
            )
        }

    internal suspend fun markMonitoringRunning(): Boolean {
        var recorded = false
        dataStore.edit { prefs ->
            val uuid = prefs[KEY_SELECTED_UUID]
            if (!uuid.isNullOrBlank() && uuid != "demo" && prefs[KEY_DEMO_MODE] != true &&
                prefs[KEY_BACKGROUND_MONITORING] != false && prefs.readKnownDevices().any { it.uuid == uuid }
            ) {
                prefs[KEY_MONITORING_DEVICE] = uuid
                prefs[KEY_MONITORING_RUNNING] = true
                recorded = true
            }
        }
        return recorded
    }

    internal suspend fun markMonitoringEnded() {
        dataStore.edit { prefs ->
            val uuid = prefs[KEY_SELECTED_UUID]
            if (!uuid.isNullOrBlank() && uuid != "demo") {
                prefs[KEY_MONITORING_DEVICE] = uuid
                prefs[KEY_MONITORING_RUNNING] = false
            }
        }
    }

    private fun Preferences.readKnownDevices(): List<KnownDevice> {
        val raw = this[KEY_KNOWN_DEVICES] ?: return emptyList()
        return runCatching { Json.decodeFromString<List<KnownDevice>>(raw) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrDefault(emptyList())
    }

    internal val widgetCache: Flow<WidgetCache> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val deviceId = prefs.widgetDeviceId()
            val snapshot = prefs[KEY_WIDGET_READING]?.let { raw ->
                try {
                    Json.decodeFromString<WidgetSnapshot>(raw)
                } catch (_: IllegalArgumentException) {
                    null
                }
            }
            WidgetCache(deviceId, snapshot?.takeIf { it.deviceId == deviceId })
        }
        .distinctUntilChanged()

    internal suspend fun saveWidgetReading(snapshot: WidgetSnapshot) {
        dataStore.edit { prefs ->
            if (prefs.widgetDeviceId() == snapshot.deviceId) {
                prefs[KEY_WIDGET_READING] = Json.encodeToString(snapshot)
            }
        }
    }

    private fun Preferences.widgetDeviceId(): String? {
        val uuid = this[KEY_SELECTED_UUID]
        if (this[KEY_DEMO_MODE] == true || uuid == WIDGET_DEMO_DEVICE) return WIDGET_DEMO_DEVICE
        return uuid?.takeIf { id -> readKnownDevices().any { it.uuid == id } }
    }

    suspend fun setTemperatureUnit(unit: String) = dataStore.edit { it[KEY_UNIT] = unit }
    suspend fun setAppTheme(theme: AppTheme) = dataStore.edit { it[KEY_THEME] = theme.name }
    suspend fun setAppLanguage(lang: String) = dataStore.edit { it[KEY_LANGUAGE] = lang }
    suspend fun setBackgroundMonitoring(enabled: Boolean) = dataStore.edit { it[KEY_BACKGROUND_MONITORING] = enabled }
    suspend fun setDemoMode(enabled: Boolean) = dataStore.edit {
        val previousDevice = it.widgetDeviceId()
        it[KEY_DEMO_MODE] = enabled
        if (enabled) {
            it[KEY_SELECTED_UUID] = "demo"
            it[KEY_SELECTED_IP] = "demo"
        } else if (it[KEY_SELECTED_UUID] == "demo") {
            it.remove(KEY_SELECTED_UUID)
            it.remove(KEY_SELECTED_IP)
        }
        if (it.widgetDeviceId() != previousDevice) it.remove(KEY_WIDGET_READING)
    }
}
