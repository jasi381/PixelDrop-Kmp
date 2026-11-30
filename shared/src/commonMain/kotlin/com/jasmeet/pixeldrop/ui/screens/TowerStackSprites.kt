package com.jasmeet.pixeldrop.ui.screens

import com.jasmeet.pixeldrop.towerstack.TowerPowerUp

/**
 * TOWER STACK art tables. Sprites reuse the shared [Sprite] format ('#' ink,
 * 'o' detail, '+' mid, '.' clear). Everything is static data so the draw path
 * only indexes arrays.
 */
internal object TowerSprites {
    /** 7x7 HUD icons, indexed by [TowerPowerUp.ordinal]. */
    val ICON7: Array<Sprite> = arrayOf(
        // SLOW: snowflake
        Sprite(arrayOf("...#...", ".#.#.#.", "..###..", "#######", "..###..", ".#.#.#.", "...#...")),
        // WIDE: outward arrows
        Sprite(arrayOf(".......", ".#...#.", "##...##", "#######", "##...##", ".#...#.", ".......")),
        // SNAP: crosshair
        Sprite(arrayOf("...#...", "...#...", "..###..", "###.###", "..###..", "...#...", "...#...")),
        // NET: mesh
        Sprite(arrayOf("#.#.#.#", ".#.#.#.", "#.#.#.#", ".#.#.#.", "#.#.#.#", ".#.#.#.", "#.#.#.#")),
    )

    /** 5x5 icons printed on the star block face. */
    val ICON5: Array<Sprite> = arrayOf(
        Sprite(arrayOf("..#..", "#.#.#", ".###.", "#.#.#", "..#..")),
        Sprite(arrayOf("#...#", "##.##", "#####", "##.##", "#...#")),
        Sprite(arrayOf("..#..", "..#..", "##.##", "..#..", "..#..")),
        Sprite(arrayOf("#.#.#", ".#.#.", "#.#.#", ".#.#.", "#.#.#")),
    )

    /** Bird, wings up and down (5x3). */
    val BIRD_UP = Sprite(arrayOf("#...#", ".#.#.", "..#.."))
    val BIRD_DOWN = Sprite(arrayOf("..#..", ".#.#.", "#...#"))

    /** Small propeller plane facing right (11x5). */
    val PLANE = Sprite(arrayOf(
        "......#....",
        ".....###...",
        "###########",
        "..#.###.#..",
        "....#.#....",
    ))

    /** Flying saucer (11x5). */
    val UFO = Sprite(arrayOf(
        "....###....",
        "..#######..",
        "###########",
        ".#o#o#o#o#.",
        "..#.....#..",
    ))

    /** Crane-free distant skyline: building widths and heights (vpx), one 96 px period. */
    val SKY_W = intArrayOf(9, 6, 11, 7, 10, 8, 12, 9, 7, 6, 11)
    val SKY_H = intArrayOf(14, 22, 10, 26, 16, 20, 12, 24, 18, 28, 13)

    /** Cloud anchors: x (vpx) and height in a 260 px vertical period, two parallax layers. */
    val CLOUD_X = intArrayOf(8, 52, 30, 76, 14, 60, 40, 84)
    val CLOUD_H = intArrayOf(20, 55, 90, 120, 150, 185, 215, 240)

    /** Star field (x, y in a 96 x 160 tile) for the night and space bands. */
    val STAR_X = intArrayOf(6, 19, 33, 47, 58, 71, 85, 12, 26, 40, 54, 68, 90, 3, 78, 63)
    val STAR_Y = intArrayOf(10, 34, 6, 52, 24, 44, 14, 76, 66, 88, 102, 84, 120, 132, 148, 118)

    /** Moon disc row widths. */
    val MOON_ROWS = intArrayOf(3, 5, 7, 7, 7, 7, 5, 3)
}
