package mn.auto.responder

/**
 * Reply policy for a message already read from a registered ChatGPT conversation.
 * APK download messages must be skipped; ordinary messages may receive "3".
 *
 * This class deliberately does not read notifications, open conversations, or send replies.
 * The conversation reader/sender must pass the actual message body to this policy.
 */
object MessageReplyPolicy {
    private val urlRegex = Regex("""https?://[^\\s<>()"']+""", RegexOption.IGNORE_CASE)
    private val apkFileRegex = Regex(""".*\\.apk(?:[?#].*)?$""", RegexOption.IGNORE_CASE)
    private val apkDownloadPathRegex = Regex(""".*(?:apk[-_/]?download|download[-_/]?apk|/apk/).*""", RegexOption.IGNORE_CASE)

    fun shouldSendAutomaticThree(message: String): Boolean {
        if (message.isBlank()) return false

        val urls = urlRegex.findAll(message).map { it.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}') }
        for (url in urls) {
            val normalized = url.lowercase()
            if (apkFileRegex.matches(normalized) || apkDownloadPathRegex.matches(normalized)) {
                return false
            }
        }

        // Some download pages do not expose ".apk" in the URL, but explicitly label the link.
        val hasUrl = urlRegex.containsMatchIn(message)
        val mentionsApkDownload = Regex(
            """(?:apk.{0,35}(?:татах|download|скачать)|(?:татах|download|скачать).{0,35}apk)""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(message)
        if (hasUrl && mentionsApkDownload) return false

        return true
    }
}
