package mn.auto.responder

/**
 * Reply policy for a message already read from a registered ChatGPT conversation.
 * APK download messages must be skipped; ordinary non-empty messages may receive "3".
 *
 * This class does not read conversations or send replies.
 */
object MessageReplyPolicy {
    // Raw Kotlin strings use a single backslash for regex escapes.
    private val urlRegex = Regex("""https?://[^\s<>()"']+""", RegexOption.IGNORE_CASE)
    private val apkFileRegex = Regex(""".*\.apk(?:[?#].*)?$""", RegexOption.IGNORE_CASE)
    private val apkDownloadPathRegex = Regex(
        """.*(?:apk[-_/]?download|download[-_/]?apk|/apk/).*""",
        RegexOption.IGNORE_CASE
    )
    private val apkDownloadLabelRegex = Regex(
        """(?:apk.{0,35}(?:татах|download|скачать)|(?:татах|download|скачать).{0,35}apk)""",
        RegexOption.IGNORE_CASE
    )

    fun shouldSendAutomaticThree(message: String): Boolean {
        if (message.isBlank()) return false

        val urls = urlRegex.findAll(message)
        for (match in urls) {
            val url = match.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}')
            val normalized = url.lowercase()
            if (apkFileRegex.matches(normalized) || apkDownloadPathRegex.matches(normalized)) {
                return false
            }
        }

        // Some download pages do not expose ".apk" in the URL but label the link as an APK download.
        if (urlRegex.containsMatchIn(message) && apkDownloadLabelRegex.containsMatchIn(message)) {
            return false
        }

        return true
    }
}
