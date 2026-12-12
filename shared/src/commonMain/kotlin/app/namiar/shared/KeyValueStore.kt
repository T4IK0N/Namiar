package app.namiar.shared

interface KeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}
