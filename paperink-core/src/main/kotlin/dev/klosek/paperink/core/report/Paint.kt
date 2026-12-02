package dev.klosek.paperink.core.report

/** ANSI styles from the 16 basic colors, which every console that shows color has; [enabled] false gives plain text. */
internal class Paint(private val enabled: Boolean) {
    fun bold(text: String): String = styled(code = "1", text = text)

    fun cyan(text: String): String = styled(code = "36", text = text)

    fun gray(text: String): String = styled(code = "90", text = text)

    fun boldBlue(text: String): String = styled(code = "1;94", text = text)

    fun boldGreen(text: String): String = styled(code = "1;32", text = text)

    fun boldMagenta(text: String): String = styled(code = "1;35", text = text)

    fun of(severity: Severity, text: String): String = styled(code = severity.style, text = text)

    private fun styled(code: String, text: String): String = if (enabled) "\u001B[${code}m$text\u001B[0m" else text

    companion object {
        /** Colors unless the environment asks for none: NO_COLOR (no-color.org) or a dumb terminal. */
        fun fromEnvironment(): Paint = Paint(enabled = System.getenv("NO_COLOR") == null && System.getenv("TERM") != "dumb")
    }
}
