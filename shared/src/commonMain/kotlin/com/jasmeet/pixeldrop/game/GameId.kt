package com.jasmeet.pixeldrop.game

/** Every slot in the CANVAS CLASSICS menu. A slot marked `comingSoon` opens the
 *  COMING SOON screen instead of a game (see [isPlayable]); all ten are playable now. */
enum class GameId {
    PixelDrop, PixelTrail, BrickPulse, OrbitBlaster, MeteorDodge, PixelRacer, BombGrid,
    RidgeRunner, TowerStack, RallyDuel,
}

data class GameInfo(val id: GameId, val title: String, val comingSoon: Boolean = false)

/** Menu list order, top to bottom. */
val GAMES: List<GameInfo> = listOf(
    GameInfo(GameId.PixelDrop, "PIXEL DROP"),
    GameInfo(GameId.PixelTrail, "PIXEL TRAIL"),
    GameInfo(GameId.BrickPulse, "BRICK PULSE"),
    GameInfo(GameId.OrbitBlaster, "ORBIT BLASTER"),
    GameInfo(GameId.MeteorDodge, "METEOR DODGE"),
    GameInfo(GameId.PixelRacer, "PIXEL RACER"),
    GameInfo(GameId.BombGrid, "BOMB GRID"),
    GameInfo(GameId.RidgeRunner, "RIDGE RUNNER"),
    GameInfo(GameId.TowerStack, "TOWER STACK"),
    GameInfo(GameId.RallyDuel, "RALLY DUEL"),
)

val GameId.isPlayable: Boolean get() = GAMES.none { it.id == this && it.comingSoon }

fun GameId.next(): GameId {
    val ids = GAMES.map { it.id }
    return ids[(ids.indexOf(this) + 1) % ids.size]
}

fun GameId.previous(): GameId {
    val ids = GAMES.map { it.id }
    return ids[(ids.indexOf(this) - 1 + ids.size) % ids.size]
}
