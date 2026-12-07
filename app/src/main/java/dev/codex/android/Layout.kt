package dev.codex.android

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Shared spacing keeps the phone UI aligned across pages, lists and dialogs. */
internal object AppLayout {
    val gutter = 12.dp
    val gap = 6.dp
    val tight = 3.dp
    val section = 12.dp
    val toolbar = 52.dp
    /** Chat timeline spacing: replies and activity lines sit close together like the desktop transcript. */
    val timelineGap = 6.dp
    val activityGap = 1.dp
    val inputShape = ContinuousRoundedShape(18.dp)
    val composerShape = ContinuousRoundedShape(26.dp)
    val cardShape = ContinuousRoundedShape(22.dp)
    val bubbleShape = ContinuousRoundedShape(20.dp)
    val sheetShape = ContinuousRoundedShape(30.dp, bottom = false)
    val modelListShape = ContinuousRoundedShape(20.dp)
    val modelItemShape = ContinuousRoundedShape(16.dp)
    /** Minimum height for tappable list rows: dense, still a comfortable touch target. */
    val row = 44.dp
    val rowPadding = 10.dp
}

/** One text scale for the transcript so replies, tool lines and metrics stay visually consistent. */
internal object ChatText {
    val body = 15.sp
    val bodyLine = 22.sp
    val code = 13.sp
    val codeLine = 19.sp
    /** Single-line tool/activity rows: small, muted, never wrapped. */
    val activity = 13.sp
    val activityLine = 18.sp
    val metric = 11.sp
}
