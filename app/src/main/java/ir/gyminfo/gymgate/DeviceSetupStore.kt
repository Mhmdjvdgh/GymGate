package ir.gyminfo.gymgate

import android.content.Context
import java.util.UUID

enum class DeviceRole(val storageValue: String, val title: String) {
    ENTRY_EXIT("entry_exit", "ورود و خروج"),
    ENTRY_ONLY("entry_only", "فقط ورود"),
    EXIT_ONLY("exit_only", "فقط خروج"),
    LOCKER("locker", "رختکن")
}

enum class SetupMode { WINDOWS_CONNECTED, STANDALONE }

data class DeviceConfig(
    val mode: SetupMode,
    val role: DeviceRole,
    val gymName: String,
    val serverUrl: String?,
    val pairingToken: String?,
    val deviceId: String,
    val deviceToken: String?,
    val paired: Boolean,
    val plannedPhones: Int,
    val isPrimary: Boolean
) {
    val isWindowsConnected: Boolean get() = mode == SetupMode.WINDOWS_CONNECTED
}

object DeviceSetupStore {
    private fun prefs(context: Context) = context.getSharedPreferences("gymgate_device_setup", Context.MODE_PRIVATE)
    private fun roleFrom(value: String?): DeviceRole =
        DeviceRole.values().firstOrNull { it.storageValue == value } ?: DeviceRole.ENTRY_EXIT

    fun isConfigured(context: Context) = prefs(context).getBoolean("configured", false)

    fun clear(context: Context) {
        val p = prefs(context)
        val deviceId = p.getString("device_id", null)
        p.edit().clear().apply()
        if (deviceId != null) p.edit().putString("device_id", deviceId).apply()
    }

    fun deviceId(context: Context): String {
        val p = prefs(context)
        p.getString("device_id", null)?.takeIf { it.isNotBlank() }?.let { return it }
        val created = UUID.randomUUID().toString()
        p.edit().putString("device_id", created).apply()
        return created
    }

    fun saveWindows(
        context: Context,
        serverUrl: String,
        token: String,
        gymName: String,
        role: DeviceRole,
        lockerProtocolId: String?,
        deviceToken: String?,
        paired: Boolean
    ) {
        prefs(context).edit()
            .putBoolean("configured", true)
            .putString("mode", SetupMode.WINDOWS_CONNECTED.name)
            .putString("server_url", serverUrl)
            .putString("pairing_token", token)
            .putString("gym_name", gymName)
            .putString("device_role", role.storageValue)
            .putString("locker_protocol_id", lockerProtocolId)
            .putString("device_id", deviceId(context))
            .putBoolean("paired", paired)
            .apply {
                if (deviceToken.isNullOrBlank()) remove("device_token") else putString("device_token", deviceToken)
            }
            .apply()
    }

    fun saveStandalone(context: Context, role: DeviceRole, plannedPhones: Int, primary: Boolean) {
        prefs(context).edit()
            .putBoolean("configured", true)
            .putString("mode", SetupMode.STANDALONE.name)
            .putString("device_role", role.storageValue)
            .putInt("planned_phone_count", plannedPhones)
            .putBoolean("is_primary", primary)
            .putString("device_id", deviceId(context))
            .putBoolean("paired", false)
            .remove("server_url")
            .remove("pairing_token")
            .remove("device_token")
            .remove("locker_protocol_id")
            .apply()
    }

    fun get(context: Context): DeviceConfig {
        val p = prefs(context)
        val mode = runCatching { SetupMode.valueOf(p.getString("mode", null) ?: "") }
            .getOrDefault(SetupMode.STANDALONE)
        return DeviceConfig(
            mode = mode,
            role = roleFrom(p.getString("device_role", null)),
            gymName = p.getString("gym_name", null)?.takeIf { it.isNotBlank() } ?: "باشگاه من",
            serverUrl = p.getString("server_url", null)?.takeIf { it.isNotBlank() },
            pairingToken = p.getString("pairing_token", null)?.takeIf { it.isNotBlank() },
            deviceId = deviceId(context),
            deviceToken = p.getString("device_token", null)?.takeIf { it.isNotBlank() },
            paired = p.getBoolean("paired", false),
            plannedPhones = p.getInt("planned_phone_count", 1),
            isPrimary = p.getBoolean("is_primary", true)
        )
    }
}
