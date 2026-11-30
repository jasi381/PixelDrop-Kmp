package com.jasmeet.pixeldrop.ui.screens

/**
 * Bitmap-style sprite: rows of characters, drawn by the renderer as merged
 * horizontal rect runs. '#' = ink, 'o' = detail (eyes, highlights), '+' = mid
 * tone (scarf, cape), '.' = transparent. Pure data (no framework imports) so
 * the shapes can be validated on the JVM.
 */
internal class Sprite(val rows: Array<String>) {
    val height: Int = rows.size
    val width: Int = rows[0].length
    /** Same rows as CharArrays: indexing in the draw path allocates nothing. */
    val cells: Array<CharArray> = Array(rows.size) { rows[it].toCharArray() }
}

internal object RidgeSprites {
    // ---- Runner: 10 wide. Top (head + torso, 10 rows) and legs (4 rows) compose the run cycle. ----
    val RUN_TOP_A = Sprite(arrayOf(
        "...####...",
        "..######..",
        "..#####o#.",
        "..######..",
        "+..####...",
        "++.######.",
        "+++#####.#",
        ".+.######.",
        "...#####..",
        "...##.##..",
    ))
    /** Scarf flaps to its second position on odd frames. */
    val RUN_TOP_B = Sprite(arrayOf(
        "...####...",
        "..######..",
        "..#####o#.",
        "..######..",
        ".+..####..",
        "++..#####.",
        "..+######.",
        "++.#####.#",
        "...#####..",
        "...##.##..",
    ))
    val RUN_LEGS = arrayOf(
        Sprite(arrayOf("..##..##..", ".##....##.", ".#......#.", "##......##")),
        Sprite(arrayOf("..###.##..", "...##.##..", "...##..#..", "..##..##..")),
        Sprite(arrayOf("..##..##..", "..##...##.", ".##.....#.", ".#......##")),
        Sprite(arrayOf("..##.###..", "..##.##...", "..#..##...", ".##..##...")),
    )

    val RISE = Sprite(arrayOf(
        "...####...",
        "..######..",
        "..#####o#.",
        "..######.#",
        "+..####..#",
        "++.#####.#",
        "+++#####..",
        ".+.######.",
        "...#####..",
        "..##..##..",
        "..##..##..",
        "..#....#..",
        "..#....#..",
        "..#....#..",
    ))
    val FALL = Sprite(arrayOf(
        "...####...",
        "..######..",
        "..#####o#.",
        "..######..",
        "+#.####.#.",
        "+#.#####..",
        "+++#####..",
        ".+.######.",
        "...#####..",
        "...##.##..",
        "..##..##..",
        "..##..##..",
        "..#....#..",
        "..#....#..",
    ))

    /** Glide: arms out, cape spread like wings. 16 wide. */
    val GLIDE = Sprite(arrayOf(
        "......####......",
        ".....######.....",
        ".....#####o#....",
        "+++..######..+++",
        "+++++######+++++",
        ".+++++####+++++.",
        "..+++++##+++++..",
        "....+..##..+....",
        ".......##.......",
        "......#..#......",
        "......#..#......",
    ))

    /** Duck: low slide, head down, scarf streaming. 12 wide x 8. */
    val DUCK = Sprite(arrayOf(
        "....####....",
        "...######...",
        "...#####o#..",
        "++.#######..",
        "+++#######.#",
        ".++#######..",
        "...##.####..",
        "..##....##..",
    ))

    /** Hit: arms thrown up. */
    val HIT = Sprite(arrayOf(
        "o..####..o",
        "#.######.#",
        "#.#####o##",
        "##.####.#.",
        ".#.####.#.",
        "..######..",
        "+.######.+",
        "++.#####++",
        "...#####..",
        "...##.##..",
        "..##..##..",
        "..##..##..",
        ".##....##.",
        ".#......#.",
    ))

    // ---- Hazards ----
    val ROCK = Sprite(arrayOf(
        "..#####..",
        ".#######.",
        ".##oo####",
        "#########",
        "###o#####",
        "#########",
        "#+#######",
        "#########",
    ))

    /** Hanging branch clump: attach at the top, thorns hang lowest. 14 wide. */
    val BRANCH = Sprite(arrayOf(
        "....######....",
        "..##########..",
        ".####o#####o#.",
        "##############",
        "#.##########.#",
        "#..###o####..#",
        "...#.####.#...",
        "...#..##..#...",
        "..#...##...#..",
        "..#........#..",
    ))

    val BAT_UP = Sprite(arrayOf(
        "#...oo...#",
        "##.####.##",
        "##########",
        ".########.",
        "..#.##.#..",
        "...#..#...",
    ))
    val BAT_DOWN = Sprite(arrayOf(
        "...oo.o...",
        "..######..",
        ".########.",
        "##########",
        "#..#..#..#",
        "#........#",
    ))

    // ---- Pickups (6x6) ----
    val SHARD = Sprite(arrayOf(
        "..##..",
        ".#oo#.",
        "#o##o#",
        "#o##o#",
        ".#oo#.",
        "..##..",
    ))
    val SHIELD = Sprite(arrayOf(
        "######",
        "#oooo#",
        "#o##o#",
        "#o##o#",
        ".#oo#.",
        "..##..",
    ))

    // ---- HUD / telegraph icons ----
    val HEART = Sprite(arrayOf(
        ".##.##.",
        "#######",
        "#######",
        ".#####.",
        "..###..",
        "...#...",
    ))
    val HEART_EMPTY = Sprite(arrayOf(
        ".##.##.",
        "#..#..#",
        "#.....#",
        ".#...#.",
        "..#.#..",
        "...#...",
    ))
    val WING = Sprite(arrayOf(
        "#....#.",
        "##..##.",
        ".####..",
        "..###..",
        "...#...",
    ))
    val WARN_JUMP = Sprite(arrayOf(
        "...#...",
        "..###..",
        ".#####.",
        "...#...",
        "...#...",
        "...#...",
        "#######",
    ))
    val WARN_DUCK = Sprite(arrayOf(
        "#######",
        "...#...",
        "...#...",
        "...#...",
        ".#####.",
        "..###..",
        "...#...",
    ))
    val WARN_GAP = Sprite(arrayOf(
        "..#..#.",
        ".##.##.",
        "##.##..",
        "#.##...",
        "##.##..",
        ".##.##.",
        "..#..#.",
    ))
}
