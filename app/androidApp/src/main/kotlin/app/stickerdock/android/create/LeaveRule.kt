package app.stickerdock.android.create

/** What the creators do when the user asks to leave (on-screen back or the system back gesture). */
enum class Leave {
    /** Nothing to lose: close straight away. */
    NOW,
    /** Edits exist: ask "Leave without saving?" first. */
    ASK,
    /** A sticker is being made (not yet written): ask whether to stop it. */
    ASK_STOP,
    /** The sticker is being written to the library right now: stay until it is done (a moment). */
    WAIT,
}

/** Pure rule behind both creators' exit, so it is unit-tested in [LeaveRuleTest]. Saving outranks everything else. */
fun leaveRule(edited: Boolean, making: Boolean, saving: Boolean): Leave = when {
    saving -> Leave.WAIT
    making -> Leave.ASK_STOP
    edited -> Leave.ASK
    else -> Leave.NOW
}
