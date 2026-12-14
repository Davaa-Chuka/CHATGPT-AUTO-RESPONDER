package mn.auto.responder

/**
 * Reply policy for a completed assistant message in a registered ChatGPT conversation.
 * APK downloads and messages requiring a real person/device action are skipped.
 */
object MessageReplyPolicy {
    private val urlRegex = Regex("""(?:https?://|sandbox:/)[^\s<>()"']+""", RegexOption.IGNORE_CASE)
    private val apkFileRegex = Regex(""".*\.apk(?:[?#].*)?$""", RegexOption.IGNORE_CASE)
    private val apkDownloadPathRegex = Regex(
        """.*(?:apk[-_/]?download|download[-_/]?apk|/apk/).*""",
        RegexOption.IGNORE_CASE
    )
    private val apkDownloadLabelRegex = Regex(
        """(?:apk.{0,35}(?:татах|download|скачать)|(?:татах|download|скачать).{0,35}apk)""",
        RegexOption.IGNORE_CASE
    )

    private val humanActionPhrases = listOf(
        "apk татаж аваад",
        "apk татаж ав",
        "apk татаж авах",
        "apk download",
        "download apk",
        "apk татах",
        "apk суулга",
        "apk суулгаад",
        "apk-г суулга",
        "суулгаж шалга",
        "суулгаж турш",
        "утсан дээрээ турш",
        "утсан дээр турш",
        "утсан дээрээ шалга",
        "утсан дээр шалгаж",
        "утсан дээр шалга",
        "утсандаа суулга",
        "утсандаа суулгаж",
        "утсаараа шалга",
        "гар утсан дээр турш",
        "зураг илгээ",
        "зураг явуул",
        "дэлгэцийн зураг илгээ",
        "screenshot илгээ",
        "screenshot явуул",
        "upload a screenshot",
        "send a screenshot",
        "please upload the image",
        "please send the image",
        "test it on your phone",
        "test the app on your phone",
        "test it on your device",
        "please test on your phone",
        "try it on your phone",
        "install it on your phone",
        "install the app on your phone",
        "please install the app",
        "install the app",
        "download and install",
        "install the apk",
        "install apk",
        "apk download link",
        "download the apk",
        "run it on your device",
        "grant notification access",
        "enable notification access",
        "log in to the webview",
        "sign in to the webview"
    )

    // Stop on concrete access, budget, quota or approval blockers. Do not
    // treat ordinary mentions of limits or a successful build as blockers.
    private val blockerPhrases = listOf(
        "usage limit reached", "you've reached your limit", "you have reached your limit",
        "you've hit your limit", "you have hit your limit", "message limit reached",
        "rate limit exceeded", "quota exceeded", "insufficient quota", "too many requests",
        "budget exceeded", "spending limit reached", "billing limit reached",
        "payment required", "account is suspended", "access denied",
        "sign in to continue", "log in to continue", "authentication required",
        "human verification required", "approval required", "please approve",
        "please confirm before proceeding", "please reconnect",
        "хэрэглээний хязгаарт хүрсэн", "хэрэглээний хязгаар дууссан",
        "лимит хэтэрсэн", "лимит дууссан", "төсвийн хязгаарт хүрсэн",
        "төлбөрийн хязгаарт хүрсэн", "нэмэлт төлбөр шаардлагатай",
        "дахин нэвтрэх шаардлагатай", "таны зөвшөөрөл шаардлагатай",
        "зөвшөөрөл өгөх шаардлагатай", "таны баталгаажуулалт шаардлагатай",
        "гараар баталгаажуулна уу"
    )

    fun hasBlockingNotice(message: String): Boolean {
        val normalized = message.lowercase().replace('’', '\'').replace(Regex("""\s+"""), " ")
        return blockerPhrases.any { normalized.contains(it) }
    }

    fun shouldSendAutomaticThree(message: String): Boolean {
        if (message.isBlank() || hasBlockingNotice(message)) return false

        val urls = urlRegex.findAll(message)
        for (match in urls) {
            val url = match.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}')
            val normalized = url.lowercase()
            if (apkFileRegex.matches(normalized) || apkDownloadPathRegex.matches(normalized)) {
                return false
            }
        }

        // APK attachments can appear as a filename or a sandbox link, not only HTTPS.
        if (Regex("""(?i)\b[^\s/<>]+\.apk\b""").containsMatchIn(message) &&
            apkDownloadLabelRegex.containsMatchIn(message)) return false
        if (urlRegex.containsMatchIn(message) && apkDownloadLabelRegex.containsMatchIn(message)) {
            return false
        }

        // An explicit statement that installation is unnecessary is not an install request.
        // Actual APK URLs, download labels, blockers and other requests were checked separately.
        val normalizedMessage = message.lowercase()
            .replace("apk суулгах шаардлагагүй", "")
            .replace("apk суулгах хэрэггүй", "")
            .replace("apk суулгах шаардлага байхгүй", "")
        if (humanActionPhrases.any { normalizedMessage.contains(it) }) return false

        return true
    }
}