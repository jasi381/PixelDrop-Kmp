package com.jasmeet.pixeldrop.ui.screens

import com.jasmeet.pixeldrop.ridgerunner.ObstacleKind
import com.jasmeet.pixeldrop.towerstack.TowerCause

internal data class GameOverHeadline(val top: String, val bottom: String?, val detail: String)

internal fun towerStackHeadline(cause: TowerCause?): GameOverHeadline = when (cause) {
    TowerCause.Tipped -> GameOverHeadline("TIPPED", null, "JUST A SLIVER SHORT")
    TowerCause.Toppled, null -> GameOverHeadline("TOPPLED", null, "NOTHING UNDER THE BLOCK")
}

internal fun ridgeRunnerHeadline(kind: ObstacleKind?): GameOverHeadline = when (kind) {
    ObstacleKind.Branch -> GameOverHeadline("SNARED", null, "DUCK NEXT TIME")
    ObstacleKind.Bat -> GameOverHeadline("SWOOPED", null, "THE BAT WAS HUNGRY")
    ObstacleKind.Pit -> GameOverHeadline("DROPPED", null, "THE GAP WANTED A GLIDE")
    ObstacleKind.Rock, null -> GameOverHeadline("ROCKED", null, "A BOULDER WON THIS ONE")
}
