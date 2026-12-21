package com.wired.scripture

data class TerminalCommand(val route: String? = null, val query: String = "", val message: String)

/** Intentionally allowlisted command grammar; it never invokes Android or OS shell commands. */
object TerminalCommands {
    private val routes = mapOf(
        "read" to "READ", "journal" to "chemandu.exe", "chemandu'a.exe" to "chemandu.exe",
        "library" to "LIBRARY", "biblioteca" to "LIBRARY", "archive" to "ARCHIVE",
        "memory" to "MEMORY", "settings" to "SETTINGS", "terminal" to "TERMINAL"
    )

    fun dispatch(raw: String): TerminalCommand {
        val input = raw.trim().replace(Regex("\\s+"), " ")
        val normalized = input.lowercase()
        if (normalized.isBlank()) return TerminalCommand(message = "Escribí help para ver los comandos disponibles.")
        if (normalized == "help") return TerminalCommand(message = "COMANDOS\nopen read|journal|library|archive|memory|settings|terminal\nsearch <texto>\nrandom memory\nsound archive\nresearch search <texto>\nletterboxd stats\nweather\nsystem status")
        if (normalized == "system status") return TerminalCommand(route = "STATUS", message = "Estado local disponible.")
        if (normalized == "weather") return TerminalCommand(route = "WEATHER", message = "Clima guardado en este dispositivo.")
        if (normalized == "letterboxd stats") return TerminalCommand(route = "LETTERBOXD", message = "Resumen del archivo de cine local.")
        if (normalized == "random memory") return TerminalCommand(route = "RANDOM_MEMORY", message = "Recuperando un recuerdo local.")
        if (normalized == "sound archive") return TerminalCommand(route = "SOUND", message = "Abriendo el archivo de sonido.")
        if (normalized.startsWith("research search ")) {
            val query = input.substringAfter("research search ", "", ignoreCase = true).trim()
            return if (query.isBlank()) TerminalCommand(message = "Uso: research search <texto>") else TerminalCommand(route = "RESEARCH", query = query, message = "Búsqueda académica: $query")
        }
        if (normalized.startsWith("search ")) {
            val query = input.substringAfter(' ').trim()
            return if (query.isBlank()) TerminalCommand(message = "Uso: search <texto>") else TerminalCommand(route = "SEARCH", query = query, message = "Buscando en el archivo local: $query")
        }
        if (normalized.startsWith("open ")) {
            val target = normalized.removePrefix("open ").trim()
            return routes[target]?.let { TerminalCommand(route = it, message = "Abriendo ${target.uppercase()}.") }
                ?: TerminalCommand(message = "No reconozco ese destino. Escribí help para ver los destinos disponibles.")
        }
        return TerminalCommand(message = "Comando desconocido. No se ejecutó nada. Escribí help para ver opciones.")
    }
}

