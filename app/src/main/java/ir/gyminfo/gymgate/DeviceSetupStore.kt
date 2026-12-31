package ir.gyminfo.gymgate

import android.content.Context

enum class DeviceRole(val storageValue: String, val title: String) {
    ENTRY_EXIT("entry_exit", "ورود و خروج"),
    ENTRY_ONLY("entry_only", "فقط ورود"),
    EXIT_ONLY("exit_only", "فقط خروج"),
    LOCKER("locker", "رختکن")
}

object DeviceSetupStore {
    private fun prefs(context: Context) = context.getSharedPreferences("gymgate_device_setup", Context.MODE_PRIVATE)
    fun isConfigured(context: Context) = prefs(context).getBoolean("configured", false)
    fun clear(context: Context) { prefs(context).edit().clear().apply() }

    fun saveWindows(context: Context, serverUrl: String, token: String, gymName: String, role: DeviceRole, lockerProtocolId: String?) {
        prefs(context).edit().putBoolean("configured", true)
            .putString("mode", "WINDOWS_CONNECTED").putString("server_url", serverUrl)
            .putString("pairing_token", token).putString("gym_name", gymName)
            .putString("device_role", role.storageValue).putString("locker_protocol_id", lockerProtocolId).apply()
    }

    fun saveStandalone(context: Context, role: DeviceRole, plannedPhones: Int, primary: Boolean) {
        prefs(context).edit().putBoolean("configured", true).putString("mode", "STANDALONE")
            .putString("device_role", role.storageValue).putInt("planned_phone_count", plannedPhones)
            .putBoolean("is_primary", primary).remove("server_url").remove("pairing_token")
            .remove("locker_protocol_id").apply()
    }
}
