package com.keylink.app.data

import android.content.Context
import com.keylink.app.settings.Mode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A Bluetooth host (address = MAC) or a paired Wi-Fi receiver (address = comma separated IPs). */
data class SavedDevice(
    val mode: Mode,
    val name: String,
    val address: String,
    val port: Int = 0,
    val fingerprint: String = "",
    val token: String = "",
) {
    val id get() = if (mode == Mode.BLUETOOTH) "bt:$address" else "wifi:$fingerprint"
}

/** Kept in app-private storage; backups are disabled in the manifest. Most recent first. */
class DeviceStore(context: Context) {
    private val prefs = context.getSharedPreferences("devices", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(load())
    val devices = state.asStateFlow()

    private fun load(): List<SavedDevice> = try {
        val array = JSONArray(prefs.getString("list", "[]"))
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            SavedDevice(
                Mode.valueOf(o.getString("mode")), o.getString("name"), o.getString("address"),
                o.optInt("port"), o.optString("fp"), o.optString("token"),
            )
        }
    } catch (e: Exception) {
        emptyList()
    }

    @Synchronized private fun save(list: List<SavedDevice>) {
        state.value = list
        val array = JSONArray()
        list.forEach {
            array.put(
                JSONObject().put("mode", it.mode.name).put("name", it.name).put("address", it.address)
                    .put("port", it.port).put("fp", it.fingerprint).put("token", it.token)
            )
        }
        prefs.edit().putString("list", array.toString()).apply()
    }

    @Synchronized fun remember(device: SavedDevice) =
        save((listOf(device) + state.value.filter { it.id != device.id }).take(20))

    @Synchronized fun forget(id: String) = save(state.value.filter { it.id != id })
}
