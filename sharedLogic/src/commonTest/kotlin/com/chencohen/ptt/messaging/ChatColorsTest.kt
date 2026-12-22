package com.chencohen.ptt.messaging

import kotlin.test.Test
import kotlin.test.assertEquals

class ChatColorsTest {
    @Test
    fun colorsPerChatAndBackToDefault() {
        var s = TalkSettings()
        assertEquals(-1 to -1, s.colorsOf("testbot"))
        s = s.withColors("testbot", 3, -1)
        assertEquals(3 to -1, s.colorsOf("testbot"))
        assertEquals(-1 to -1, s.colorsOf("testbot2"))
        s = s.withColors("testbot", 3, 5)
        assertEquals(3 to 5, s.colorsOf("testbot"))
        // Both default: nothing kept for it.
        s = s.withColors("testbot", -1, -1)
        assertEquals(emptyMap(), s.colorsFor)
    }

    @Test
    fun everyChatTakesTheGlobalColoursUnlessItHasItsOwn() {
        var s = TalkSettings().withColors(GLOBAL_COLORS, 2, 7)
        assertEquals(2 to 7, s.colorsOf("testbot"))
        s = s.withColors("testbot", 4, -1)
        // Its own for mine, everyone's for theirs.
        assertEquals(4 to 7, s.colorsOf("testbot"))
        assertEquals(4 to -1, s.ownColorsOf("testbot"))
        assertEquals(2 to 7, s.colorsOf("testbot2"))
        s = s.withColors(GLOBAL_COLORS, -1, -1)
        assertEquals(4 to -1, s.colorsOf("testbot"))
    }

    @Test
    fun everyGroupMemberHasAColour() {
        val members = listOf("hen", "testbot", "testbot2", "testbot3")
        val auto = TalkSettings().memberHues("g:test", members.filter { it != "hen" }, "hen")
        // Each its own, never my green (hue 2), and the same each time, whatever the order.
        assertEquals(4, auto.values.toSet().size)
        kotlin.test.assertTrue(DEFAULT_MINE_HUE !in auto.values)
        assertEquals(auto, TalkSettings().memberHues("g:test", members.reversed(), "hen"))
    }

    @Test
    fun aMemberHasTheSameColourOnEveryPhone() {
        // 2026-12-04, hen: "doesn't all members are with different colors? and that it synced with all members?"
        val members = listOf("hen", "dana", "sharon", "testbot", "testbot2")
        val g = Group.chatOf("g7")
        val phones = members.associateWith { me -> TalkSettings().memberHues(g, members.filter { it != me }, me) }
        for (m in members) assertEquals(1, phones.values.map { it.getValue(m) }.toSet().size, "$m differs between phones")
        // Five members, five hues besides green: all different.
        assertEquals(5, phones.getValue("hen").values.toSet().size)
    }

    @Test
    fun aColourChosenInTheGroupIsKeptEverywhereAndTakenFromNobodyElse() {
        val g = Group.chatOf("g8")
        val members = listOf("hen", "dana", "sharon")
        // Dana chose violet (4) for her messages in the group: on hen's phone it came synced, on hers it is her choice.
        val hen = TalkSettings().withGroupSynced(g, "dana", ColorsContent(4, -1, at = 10))
        val dana = TalkSettings().withColors(g, 4, -1, at = 10)
        val sharon = TalkSettings().withGroupSynced(g, "dana", ColorsContent(4, -1, at = 10))
        val all = listOf(hen.memberHues(g, members, "hen"), dana.memberHues(g, members, "dana"), sharon.memberHues(g, members, "sharon"))
        assertEquals(1, all.toSet().size)
        assertEquals(4, all[0]["dana"])
        assertEquals(1, all[0].values.count { it == 4 })
        // Chosen on a contact's page, or the group's "their messages": not a member's colour in the group.
        val picked = hen.withColors("sharon", -1, 0).withColors(g, -1, 0)
        assertEquals(all[0], picked.memberHues(g, members, "hen"))
    }

    @Test
    fun versionsAsSaved() {
        val saved = mapOf("testbot" to mapOf("1" to listOf("1.4.28", "1000"), "2" to listOf("1.4.27"), "x" to listOf("1.0")))
        val v = versionsOf(saved)
        assertEquals(DeviceVersion("1.4.28", 1000), v["testbot"]?.get(1))
        assertEquals(DeviceVersion("1.4.27", 0), v["testbot"]?.get(2))
        assertEquals(2, v["testbot"]?.size)
    }

    @Test
    fun syncedColoursArriveSwappedAndTheNewerChoiceWins() {
        // I chose at 100: green for me, blue for them.
        var s = TalkSettings().withColors("testbot", 2, 3, at = 100)
        // testbot chose at 200: orange for themselves, pink for me. Here that's pink for mine, orange for theirs.
        s = s.withSynced("testbot", ColorsContent(0, 5, at = 200))
        assertEquals(5 to 0, s.ownColorsOf("testbot"))
        assertEquals(5 to 0, s.colorsOf("testbot"))
        // What I chose is kept underneath.
        assertEquals(2 to 3, s.chosenColorsOf("testbot"))
        // An older sync doesn't replace a newer one.
        s = s.withSynced("testbot", ColorsContent(1, 1, at = 150))
        assertEquals(5 to 0, s.ownColorsOf("testbot"))
        // I choose again after: mine wins.
        s = s.withColors("testbot", 4, 0, at = 300)
        assertEquals(4 to 0, s.ownColorsOf("testbot"))
        // "Like everyone" synced as cleared.
        s = s.withSynced("testbot", ColorsContent(-1, -1, at = 400))
        assertEquals(-1 to -1, s.ownColorsOf("testbot"))
    }

    @Test
    fun syncedColoursCanBeIgnored() {
        var s = TalkSettings().withColors("testbot", 2, 3, at = 100).withSynced("testbot", ColorsContent(0, 5, at = 200))
        s = s.withSynced("testbot2", ColorsContent(1, 4, at = 200))
        // Off for testbot only: testbot's are ignored, testbot2's still show.
        s = s.copy(ignoreSyncedFrom = setOf("testbot"))
        assertEquals(2 to 3, s.ownColorsOf("testbot"))
        assertEquals(4 to 1, s.ownColorsOf("testbot2"))
        // Turned on again, theirs show again.
        assertEquals(5 to 0, s.copy(ignoreSyncedFrom = emptySet()).ownColorsOf("testbot"))
    }

    @Test
    fun aChatsOwnBrightness() {
        var s = TalkSettings()
        assertEquals(null, s.brightOf("testbot"))
        s = s.withBright("testbot", 30, -1)
        assertEquals(listOf(30, -1), s.brightOf("testbot"))
        assertEquals(null, s.brightOf(GLOBAL_COLORS))
        assertEquals("*bright", brightKey(GLOBAL_COLORS))
        s = s.withBright("testbot", -1, -1)
        assertEquals(null, s.brightOf("testbot"))
        // A brightness key isn't a chat's colours.
        assertEquals(-1 to -1, s.ownColorsOf("testbot"))
    }

    @Test
    fun groupColoursSyncPerMember() {
        val g = Group.chatOf("g1")
        var s = TalkSettings().withColors(g, 2, 3, at = 100)
        // testbot2 chose violet for their own messages there, and pink for the others, later.
        s = s.withGroupSynced(g, "testbot2", ColorsContent(4, 5, at = 200))
        assertEquals(4, s.memberOwnColor(g, "testbot2"))
        assertEquals(2 to 5, s.ownColorsOf(g))
        val hues = s.memberHues(g, listOf("testbot2", "testbot3"), "hen")
        assertEquals(4, hues["testbot2"])
        // Mine as I chose them there; testbot3 one of the others, not testbot2's.
        assertEquals(2, hues["hen"])
        kotlin.test.assertTrue(hues["testbot3"] !in setOf(2, 4))
        // An older one from testbot2 changes nothing; a member's "like everyone" for the others is no choice.
        s = s.withGroupSynced(g, "testbot2", ColorsContent(0, 0, at = 150))
        assertEquals(4, s.memberOwnColor(g, "testbot2"))
        s = s.withGroupSynced(g, "testbot3", ColorsContent(-1, -1, at = 300))
        assertEquals(2 to 5, s.ownColorsOf(g))
        // I choose again: mine win for the others.
        s = s.withColors(g, 2, 1, at = 400)
        assertEquals(2 to 1, s.ownColorsOf(g))
        // Respect off for the group: its members' synced colours are ignored there.
        s = s.copy(ignoreSyncedFrom = setOf(g))
        assertEquals(-1, s.memberOwnColor(g, "testbot2"))
        kotlin.test.assertTrue(s.memberHues(g, listOf("testbot2"), "hen")["testbot2"] != 4)
    }

    /** [a]'s and [b]'s one-to-one chat after both told each other: the same person's colour and the same brightness on both. */
    private fun sameOnBoth(a: TalkSettings, b: TalkSettings): Pair<TalkSettings, TalkSettings> {
        val onA = b.colorsSaid("a")?.let { a.withSynced("b", it) } ?: a
        val onB = a.colorsSaid("b")?.let { b.withSynced("a", it) } ?: b
        val (mineA, theirsA) = onA.colorsOf("b")
        assertEquals(theirsA to mineA, onB.colorsOf("a"))
        assertEquals(onA.brightOf("b"), onB.brightOf("a"))
        return onA to onB
    }

    @Test
    fun aChatLooksTheSameOnBothPhones() {
        // 2026-12-22, hen: "every chat screen of every user will look the same".
        val none = TalkSettings()
        assertEquals(null, none.colorsSaid("b"))
        // Only Settings' on one side: both take them.
        val a = none.withColors(GLOBAL_COLORS, 1, 4, at = 100).withBright(GLOBAL_COLORS, 30, 60, at = 100)
        val (onA, onB) = sameOnBoth(a, none)
        assertEquals(1 to 4, onA.colorsOf("b"))
        assertEquals(4 to 1, onB.colorsOf("a"))
        assertEquals(listOf(30, 60), onB.brightOf("a"))
        // The other phone's own chats with others don't change.
        assertEquals(-1 to -1, onB.colorsOf("c"))
        assertEquals(null, onB.brightOf("c"))
        // Settings' on both: the newest; one that chose only one colour leaves the other's.
        val (_, newer) = sameOnBoth(a, none.withColors(GLOBAL_COLORS, 3, -1, at = 200))
        assertEquals(3 to 1, newer.colorsOf("a"))
        // The chat's own before Settings', whoever chose later; each theme's brightness on its own.
        val (own, _) = sameOnBoth(a.withBright("b", 10, -1, at = 50), none.withColors("a", 5, -1, at = 20).withBright(GLOBAL_COLORS, 80, 90, at = 300))
        assertEquals(1 to 5, own.colorsOf("b"))
        assertEquals(listOf(10, 90), own.brightOf("b"))
        // Chosen before the times were kept, on both: still the same on both.
        fun old(m: Int, t: Int) = TalkSettings(colorsFor = mapOf(GLOBAL_COLORS to listOf(m, t), brightKey(GLOBAL_COLORS) to listOf(m, t)))
        sameOnBoth(old(1, 4), old(3, 2))
    }

    @Test
    fun likeEveryoneTakesABrightnessBackOnBothPhones() {
        val a = TalkSettings().withBright("b", 20, 20, at = 100)
        val b = TalkSettings().withSynced("a", a.colorsSaid("b")!!)
        assertEquals(listOf(20, 20), b.brightOf("a"))
        val back = b.withBright("a", -1, -1, at = 200)
        assertEquals(null, back.brightOf("a"))
        sameOnBoth(a, back)
        // Chosen again with nothing changed here is still a choice, stamped as any.
        assertEquals(setOf(brightKey("a")), b.withBright("a", -1, -1).colorsChosenSince(b))
        // Not respected: mine alone.
        assertEquals(null, b.copy(ignoreSyncedFrom = setOf("a")).brightOf("a"))
    }

    @Test
    fun aGroupLooksTheSameOnEveryPhone() {
        val g = Group.chatOf("g9")
        val said = mapOf(
            "hen" to TalkSettings().withColors(GLOBAL_COLORS, 3, -1, at = 10).withBright(GLOBAL_COLORS, 40, 70, at = 10),
            "dana" to TalkSettings().withColors(g, 4, -1, at = 5).withBright(GLOBAL_COLORS, 55, -1, at = 30),
            "sharon" to TalkSettings().withBright(g, -1, 25, at = 20),
        )
        val phones = said.mapValues { (me, own) -> said.filterKeys { it != me }.entries.fold(own) { s, (who, theirs) -> s.withGroupSynced(g, who, theirs.colorsSaid(g)!!) } }
        assertEquals(1, phones.map { (me, s) -> s.memberHues(g, said.keys.toList(), me) }.toSet().size)
        assertEquals(3, phones.getValue("dana").memberHues(g, said.keys.toList(), "dana")["hen"])
        for (s in phones.values) assertEquals(listOf(55, 25), s.brightOf(g))
        // Only in this group: a member's Settings aren't every chat's here.
        assertEquals(null, phones.getValue("sharon").brightOf("hen"))
    }

    @Test
    fun whatAnOlderAppSaysSetsNothingElse() {
        val s = TalkSettings().withSynced("b", ColorsContent(2, 3, at = 10))
        assertEquals(setOf("b"), s.colorsSynced.keys)
        assertEquals(TalkSettings(), TalkSettings().withSynced("b", ColorsContent()))
        // Out of range is brought back in.
        assertEquals(listOf(100, -1), TalkSettings().withSynced("b", ColorsContent(light = 900, dark = -7, brightAt = 1)).brightOf("b"))
    }
}
