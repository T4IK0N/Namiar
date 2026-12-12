package app.namiar

import android.app.Application
import android.content.Context
import app.namiar.shared.KeyValueStore
import app.namiar.shared.NamiarClient
import app.namiar.shared.PointBuffer
import app.namiar.shared.Uploader

class PrefsStore(ctx: Context) : KeyValueStore {
    private val prefs = ctx.getSharedPreferences("namiar", Context.MODE_PRIVATE)
    override fun get(key: String): String? = prefs.getString(key, null)
    override fun put(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }
}

class NamiarApp : Application() {
    val store by lazy { PrefsStore(this) }
    val client by lazy { NamiarClient(store) }
    val buffer = PointBuffer()
    val uploader by lazy { Uploader(client, buffer) }
}
