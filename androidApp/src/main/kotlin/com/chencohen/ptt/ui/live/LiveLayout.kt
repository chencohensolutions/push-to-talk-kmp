package com.chencohen.ptt.ui.live

/**
 * The live overlay's layout moved to sharedLogic (talk/live/LiveLayout.kt, refactor step 8). This name stays only
 * until ConversationScreen.kt (being changed in the caption-box work) reads the shared one; then it goes.
 */
typealias LiveLayout = com.chencohen.ptt.talk.live.LiveLayout
