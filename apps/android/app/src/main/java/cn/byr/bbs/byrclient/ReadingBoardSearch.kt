package cn.byr.bbs.byrclient

import org.json.JSONObject

/**
 * One board a user can search in, as the board picker shows it. [name] is the
 * canonical code the article search accepts (`board.Name`); [title] is the
 * forum display name (`description`) shown to the reader.
 */
internal data class ReadingBoardPick(val name: String, val title: String, val section: String = "") {
    val label: String get() = if (title.isBlank() || title == name) name else "$title（$name）"
}

internal enum class ReadingBoardStatus {
    /** Exactly one canonical board matched; the input can be sent as [ReadingBoardPick.name]. */
    Resolved,

    /** The input is a real board name but several boards matched; the user must choose. */
    Ambiguous,

    /** Nothing matched; the input is not a board the search can be scoped to. */
    Missing,
}

internal data class ReadingBoardResolution(
    val status: ReadingBoardStatus,
    val input: String,
    val matches: List<ReadingBoardPick>,
) {
    val board: ReadingBoardPick? get() = matches.singleOrNull().takeIf { status == ReadingBoardStatus.Resolved }
}

/**
 * Resolves what the user typed in the board field to canonical board codes.
 *
 * The article search only accepts `board.Name`, so a display name such as
 * 「谈天说地」must first be mapped back to its code. [boards] is the raw
 * `board` array from the shared `SearchBoards` response.
 *
 * An exact match on the canonical code wins first so the previous flow of
 * typing a code (for example `Test`) keeps working even when the search
 * endpoint returns neighbours whose description also contains the input. A
 * status of [ReadingBoardStatus.Missing] never means "send it anyway": the
 * caller shows a message instead of silently searching the whole site.
 */
internal fun resolveReadingBoard(input: String, boards: List<JSONObject>): ReadingBoardResolution {
    val text = input.trim()
    if (text.isEmpty()) return ReadingBoardResolution(ReadingBoardStatus.Missing, text, emptyList())

    val picks = LinkedHashMap<String, ReadingBoardPick>()
    for (board in boards) {
        val name = board.readingText("name")
        if (name.isEmpty() || picks.containsKey(name.lowercase())) continue
        picks[name.lowercase()] = ReadingBoardPick(
            name = name,
            title = board.readingText("description"),
            section = board.readingText("section"),
        )
    }
    val all = picks.values.toList()
    if (all.isEmpty()) return ReadingBoardResolution(ReadingBoardStatus.Missing, text, emptyList())

    val code = picks[text.lowercase()]
    if (code != null) return ReadingBoardResolution(ReadingBoardStatus.Resolved, text, listOf(code))

    fun exactTitle(pick: ReadingBoardPick) = pick.title.trim().equals(text, ignoreCase = true)
    val titleMatches = all.filter(::exactTitle)
    if (titleMatches.isNotEmpty()) return classify(text, titleMatches)

    val contains = all.filter {
        it.name.contains(text, ignoreCase = true) || it.title.contains(text, ignoreCase = true)
    }
    if (contains.isNotEmpty()) return classify(text, contains)
    return ReadingBoardResolution(ReadingBoardStatus.Missing, text, emptyList())
}

private fun classify(input: String, matches: List<ReadingBoardPick>): ReadingBoardResolution =
    ReadingBoardResolution(
        status = if (matches.size == 1) ReadingBoardStatus.Resolved else ReadingBoardStatus.Ambiguous,
        input = input,
        matches = matches,
    )
