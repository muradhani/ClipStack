package com.example.clipstack.domain.editor

data class TrimState(
    val main: TrackTrimState = TrackTrimState(),
    val gameplay: TrackTrimState = TrackTrimState(),
    val subtitles: TrackTrimState = TrackTrimState(),
) {
    fun track(track: TrackType): TrackTrimState =
        when (track) {
            TrackType.MAIN -> main
            TrackType.GAME -> gameplay
            TrackType.SUB -> subtitles
        }

    fun update(track: TrackType, trim: TrackTrimState): TrimState =
        when (track) {
            TrackType.MAIN -> copy(main = trim)
            TrackType.GAME -> copy(gameplay = trim)
            TrackType.SUB -> copy(subtitles = trim)
        }

    fun toSnapshot() = TrimSnapshot(
        mainStart = main.start,
        mainEnd = main.end,
        gameStart = gameplay.start,
        gameEnd = gameplay.end,
        subStart = subtitles.start,
        subEnd = subtitles.end,
    )

    companion object {
        fun fromSnapshot(snapshot: TrimSnapshot) = TrimState(
            main = TrackTrimState(snapshot.mainStart, snapshot.mainEnd),
            gameplay = TrackTrimState(snapshot.gameStart, snapshot.gameEnd),
            subtitles = TrackTrimState(snapshot.subStart, snapshot.subEnd),
        )
    }
}
