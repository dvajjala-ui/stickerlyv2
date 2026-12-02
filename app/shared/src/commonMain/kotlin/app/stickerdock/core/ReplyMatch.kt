package app.stickerdock.core

internal enum class ReplyTone(val title: String, val keywords: List<String>) {
    PLAYFUL("Playful", listOf("funny", "laugh", "haha", "meme")),
    WARM("Warm", listOf("love", "hug", "thank", "dil", "heart")),
    SURPRISED("Surprised", listOf("surprise", "shock", "arre", "really")),
}

internal enum class ReplyIntent(
    val cues: List<String>,
    val stickerWords: List<String>,
    private val replies: List<String>,
) {
    CELEBRATE(
        listOf("congrats", "congratulations", "birthday", "promotion", "got the job", "pass ho gaya", "badhaai", "बधाई", "जन्मदिन"),
        listOf("congrats", "party", "celebrate", "badhaai"),
        listOf("Ayy, this calls for a celebration!", "That’s wonderful. So happy for you!", "Wait, really? That’s amazing!"),
    ),
    THANKS(
        listOf("thanks", "thank you", "shukriya", "dhanyavaad", "शुक्रिया", "धन्यवाद"),
        listOf("welcome", "hug", "heart"),
        listOf("Anytime 😄", "You’re very welcome!", "Aww, you’re welcome!"),
    ),
    PLANS(
        listOf("tomorrow", "reschedule", "what time", "kab", "kal milte", "move the call", "कल", "कब"),
        listOf("okay", "haan", "calendar", "thumbs up"),
        listOf("What time are we thinking? 😄", "What time works for you?", "Oh, what time are you thinking?"),
    ),
    COMFORT(
        listOf("rough day", "i am sad", "i feel sad", "bad day", "feeling low", "stressed", "udaas", "उदास"),
        listOf("hug", "comfort", "take care", "heart"),
        listOf("That sounds rough. Want to talk?", "I’m here if you want to talk.", "Oh no. How are you holding up?"),
    ),
    DISBELIEF(
        listOf("guess what", "you won't believe", "you won’t believe", "sach me", "सच में", "no way", "can you believe"),
        listOf("wow", "shock", "arre", "surprise"),
        listOf("Okay, now I need to know 😄", "Tell me what happened!", "Wait, what happened?"),
    );

    fun draft(tone: ReplyTone): String = replies[tone.ordinal]

    companion object {
        private val separators = Regex("[^\\p{L}\\p{M}\\p{N}]+")

        fun detect(message: String): ReplyIntent? {
            val normalized = " ${separators.replace(message.lowercase(), " ").trim()} "
            return entries.firstOrNull { intent ->
                intent.cues.any { cue -> " ${separators.replace(cue, " ")} " in normalized }
            }
        }
    }
}
