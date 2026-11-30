package com.jasmeet.pixeldrop.ui.screens

import com.jasmeet.pixeldrop.rallyduel.RD_MOOD_NEUTRAL
import com.jasmeet.pixeldrop.rallyduel.RD_MOOD_SMIRK
import com.jasmeet.pixeldrop.rallyduel.RD_MOOD_WINCE

/**
 * RALLY DUEL art tables in the shared [Sprite] format ('#' ink, 'o' detail,
 * '+' mid, '.' clear): eight 16 x 16 opponent portraits in three moods, the
 * 32 x 32 boss portraits (the 16 x 16 art at double size), HUD icons for the
 * five power-ups and the boss / arrow marks. Pure static data: the draw path
 * only indexes arrays.
 */
internal object RallySprites {
    /** Rows 0..10 of each head, ranks 1..8 (ROOKIE .. ZENITH). Chin, mouth and shoulders are shared per mood. */
    private val HEADS: Array<Array<String>> = arrayOf(
        // 1 ROOKIE: antenna, round head, big eyes
        arrayOf(
            ".......##.......",
            ".......##.......",
            "....########....",
            "..############..",
            ".##############.",
            ".##ooo####ooo##.",
            ".##o#o####o#o##.",
            ".##ooo####ooo##.",
            ".##############.",
            ".##############.",
            ".##############.",
        ),
        // 2 WALL: brick head, flat slit eyes
        arrayOf(
            "................",
            "................",
            "..############..",
            ".##############.",
            ".#+###+###+###+.",
            ".##############.",
            ".##oooo##oooo##.",
            ".##############.",
            ".###+###+###+##.",
            ".##############.",
            ".##############.",
        ),
        // 3 BOLT: spiked hair, narrowed eyes, lightning zigzag
        arrayOf(
            "..#...#...#...#.",
            "..##.###.###.##.",
            "..############..",
            ".##############.",
            ".##############.",
            ".#oo########oo#.",
            ".##oo######oo##.",
            ".##############.",
            ".##+#+#++#+#+##.",
            ".##############.",
            ".##############.",
        ),
        // 4 BULWARK: iron helmet with a glowing visor
        arrayOf(
            "....########....",
            "..############..",
            ".##############.",
            ".#++++++++++++#.",
            ".##############.",
            ".#oooooooooooo#.",
            ".#oo#oo##oo#oo#.",
            ".##############.",
            ".#+##########+#.",
            ".##############.",
            ".#+##########+#.",
        ),
        // 5 SPIN: spiral eyes and a swirl on the forehead
        arrayOf(
            ".....######.....",
            "...##+++++###...",
            "..##+######+##..",
            ".##############.",
            ".##############.",
            ".#o#oo####oo#o#.",
            ".#o#o#o##o#o#o#.",
            ".#oo##oo#oo##oo.",
            ".##############.",
            ".##############.",
            ".##############.",
        ),
        // 6 TRICK: jester hat
        arrayOf(
            "##............##",
            "###....##....###",
            ".###..####..###.",
            "..#+#+#+#+#+#+..",
            ".##+##########+#",
            ".##ooo####ooo##.",
            ".##o#o####o#o##.",
            ".##ooo####ooo##.",
            ".##############.",
            ".##############.",
            ".##############.",
        ),
        // 7 SAGE: hood, long brows, beard
        arrayOf(
            "....########....",
            "..############..",
            ".##############.",
            ".###+######+###.",
            ".##++######++##.",
            ".##ooo####ooo##.",
            ".##o#o####o#o##.",
            ".##############.",
            ".##############.",
            ".#+##########+#.",
            "..#+#+#++#+#+#..",
        ),
        // 8 ZENITH: crown and glowing eyes
        arrayOf(
            "..#..#.##.#..#..",
            "..##.########.##",
            "..############..",
            ".#+#+#+##+#+#+#.",
            ".##############.",
            ".###oo####oo###.",
            ".##oooo##oooo##.",
            ".###oo####oo###.",
            ".##############.",
            ".##############.",
            ".##############.",
        ),
    )

    /** Rows 11..12 per mood: neutral flat mouth, smirk with raised corners, wince zigzag. */
    private val MOUTH: Array<Array<String>> = arrayOf(
        arrayOf("..############..", "...###oooo###..."),
        arrayOf("..###o####o###..", "...###oooo###..."),
        arrayOf("..############..", "...##o#o#o#o##.."),
    )

    /** Rows 13..15 shared by every bust. */
    private val SHOULDERS = arrayOf("....########....", "..############..", ".##############.")

    private fun build(rank: Int, mood: Int): Sprite {
        val rows = ArrayList<String>(16)
        for (r in HEADS[rank - 1]) rows.add(r)
        val m = MOUTH[mood.coerceIn(0, MOUTH.size - 1)]
        rows.add(m[0]); rows.add(m[1])
        for (r in SHOULDERS) rows.add(r)
        return Sprite(rows.toTypedArray())
    }

    private fun scale2(sp: Sprite): Sprite {
        val out = ArrayList<String>(sp.height * 2)
        for (row in sp.rows) {
            val sb = StringBuilder(row.length * 2)
            for (ch in row) { sb.append(ch); sb.append(ch) }
            out.add(sb.toString()); out.add(sb.toString())
        }
        return Sprite(out.toTypedArray())
    }

    /** [rank - 1][mood], 16 x 16. */
    val PORTRAIT: Array<Array<Sprite>> = Array(8) { i ->
        arrayOf(build(i + 1, RD_MOOD_NEUTRAL), build(i + 1, RD_MOOD_SMIRK), build(i + 1, RD_MOOD_WINCE))
    }

    /** Boss portraits at 32 x 32, [mood] indexed like [PORTRAIT]; only ranks 4 and 8 are used. */
    val BOSS_PORTRAIT: Array<Array<Sprite>> = Array(8) { i -> Array(3) { m -> scale2(PORTRAIT[i][m]) } }

    /** Portrait for a ladder rank; the Endless Cup reuses BULWARK / ZENITH art. */
    fun portrait(rank: Int, mood: Int): Sprite = PORTRAIT[portraitIndex(rank)][mood.coerceIn(0, 2)]

    fun bossPortrait(rank: Int, mood: Int): Sprite = BOSS_PORTRAIT[portraitIndex(rank)][mood.coerceIn(0, 2)]

    fun portraitIndex(rank: Int): Int = when {
        rank <= 8 -> (rank - 1).coerceAtLeast(0)
        (rank - 8) % 2 == 1 -> 3
        else -> 7
    }

    /** 7 x 7 HUD icons indexed by `RallyPowerUp.ordinal`: BIG, MULTI, SHRINK, SLOW, FREEZE. */
    val ICON7: Array<Sprite> = arrayOf(
        Sprite(arrayOf("...#...", "..###..", "...#...", ".......", "...#...", "..###..", "...#...")),
        Sprite(arrayOf(".##....", ".##....", ".......", "...##..", "...##..", ".......", "....##.")),
        Sprite(arrayOf("...#...", "...#...", "..###..", ".......", "..###..", "...#...", "...#...")),
        Sprite(arrayOf("#######", ".#####.", "..###..", "...#...", "..###..", ".#####.", "#######")),
        Sprite(arrayOf("...#...", ".#.#.#.", "..###..", "#######", "..###..", ".#.#.#.", "...#...")),
    )

    val ARROW_UP = Sprite(arrayOf("..#..", ".###.", "#####", "..#..", "..#.."))
    val ARROW_DOWN = Sprite(arrayOf("..#..", "..#..", "#####", ".###.", "..#.."))

    /** Boss crown for the ladder strip (7 x 5). */
    val CROWN = Sprite(arrayOf("#.#.#.#", "#######", "#######", ".#####.", "......."))

    /** Skull-ish boss mark for the mid boss (7 x 5). */
    val SHIELD = Sprite(arrayOf("#######", "#######", ".#####.", "..###..", "...#..."))

    /** Lock silhouette for ladder slots not reached yet (16 x 16, outline only). */
    val UNKNOWN = Sprite(arrayOf(
        "................",
        "....########....",
        "...#........#...",
        "..#..........#..",
        "..#...####...#..",
        "..#..#....#..#..",
        "..#.......#..#..",
        "..#......#...#..",
        "..#.....#....#..",
        "..#.....#....#..",
        "..#..........#..",
        "..#.....#....#..",
        "...#........#...",
        "....########....",
        "................",
        "................",
    ))
}
