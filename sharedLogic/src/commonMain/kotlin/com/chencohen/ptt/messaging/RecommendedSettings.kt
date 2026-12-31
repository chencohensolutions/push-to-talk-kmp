package com.chencohen.ptt.messaging

/**
 * Settings › Advanced › Use recommended settings (2026-12-06, hen: the settings reorganization). A changed default
 * reaches only phones that never saved the setting ([Messaging.setTalkSettings] writes most of them on any change), so
 * this puts every switch and choice of Settings' pages back to today's default. Each chat's own choices stay, and so do
 * what names something of this user's: the chat the buttons talk in, the home Wi-Fi, the chat colours, kept calls.
 */
object RecommendedSettings {
    /** [talk] with Settings' switches and choices at their defaults. */
    fun of(talk: TalkSettings): TalkSettings {
        val d = TalkSettings()
        return talk.copy(
            catchUp = d.catchUp,
            stayConnected = d.stayConnected,
            hardwareButtons = d.hardwareButtons,
            urgentLoudLevel = d.urgentLoudLevel,
            saveCalls = d.saveCalls,
            autoDownloadCalls = d.autoDownloadCalls,
            autoDownloadWifiOnly = d.autoDownloadWifiOnly,
            autoDownloadChargingOnly = d.autoDownloadChargingOnly,
            openOnTalk = d.openOnTalk,
            replyBubble = d.replyBubble,
            callVideo = d.callVideo,
            pushVideo = d.pushVideo,
            bubbleVideo = d.bubbleVideo,
            unmuteForTalk = d.unmuteForTalk,
            talkVolume = d.talkVolume,
            urgentFullVolume = d.urgentFullVolume,
            urgentVolume = d.urgentVolume,
            shareTalkVolume = d.shareTalkVolume,
            shareTalkOutput = d.shareTalkOutput,
            boostVoice = d.boostVoice,
            talkOutput = d.talkOutput,
            keepMicReady = d.keepMicReady,
            lowerOthersForTalk = d.lowerOthersForTalk,
            writeOutPushes = d.writeOutPushes,
            pushWords = d.pushWords,
            enterSends = d.enterSends,
            squares = d.squares,
            speechLanguage = d.speechLanguage,
            softRing = d.softRing,
            softMessage = d.softMessage,
            videoStats = d.videoStats,
            quickReply = d.quickReply,
            lowBatteryNoWake = d.lowBatteryNoWake,
            saveOwnBattery = d.saveOwnBattery,
            connectAnyway = d.connectAnyway,
            liveTyping = d.liveTyping,
            showReadNew = d.showReadNew,
            mediaCacheGb = d.mediaCacheGb,
            clearCacheWhenLow = d.clearCacheWhenLow,
            streamVideos = d.streamVideos,
            uploadOriginals = d.uploadOriginals,
            uploadPictures = d.uploadPictures,
            uploadWifiCharging = d.uploadWifiCharging,
            requestedOriginals = d.requestedOriginals,
            originalVideosAtOnce = d.originalVideosAtOnce,
            tellMuted = d.tellMuted,
            locationStopsMet = d.locationStopsMet,
            locationStopsHome = d.locationStopsHome,
        )
    }

    /** Whether [talk] already has every recommended setting. */
    fun isRecommended(talk: TalkSettings): Boolean = of(talk) == talk
}
